package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.softwall.SoftFloor;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Damage and destruction of the hostage map's breakable blocks (wood, concrete, barricades, steel, shields).
 * A barricade (R6) comes down board by board: each board has its own {@link #BOARD_HP} (bullets on the board they
 * hit, a shotgun's pellets hard). 근접은 맞은 판자 한 장, 세 번째 근접과 폭발은 전체 파괴.
 * 판자가 30% 이상 없어지면 넘기 가능, 50% 이상이면 나머지도 전부 떨어짐.
 * Its cells stay as the straps on the frame.
 */
public final class Breakables {
    public static final TagKey<Block> BULLET_IGNORE = TagKey.create(Registries.BLOCK, new ResourceLocation("tacz", "bullet_ignore"));
    /** a barricade board's hit points (wall units): a pistol round is 1, so about 20 take a door's or window's 7 or 8 */
    public static final float BOARD_HP = BreakableBlock.Kind.BARRICADE.hp / 4;
    /** the pack's median pistol round: one wall unit */
    private static final float PISTOL = 8.6f;
    /**
     * A shotgun's shell (walls2, 2026-11-17): its wall units are its damage / SHELL_UNIT clamped to SHELL_MIN..SHELL_MAX,
     * shared out over its pellets (each pellet carries units / pellets: the shell's total only when every pellet hits
     * the same block, never more); on a barricade's boards a shell is BARRICADE_SHELL times that (an M870's 36: 6 units
     * on a wall, 10 on boards, about as a shell of 8 at 1.25 a pellet was before).
     */
    private static final float SHELL_UNIT = 6f, SHELL_MIN = 3f, SHELL_MAX = 10f, BARRICADE_SHELL = 10f / 6f;
    /** damage that has not reached the next crack stage yet, per block; per barricade (keyed by its anchor cell) */
    private static final Map<ResourceKey<Level>, Long2FloatOpenHashMap> PENDING = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long2FloatOpenHashMap> UNIT_DAMAGE = new HashMap<>();
    /** game time of the last barricade knock, per barricade */
    private static final Map<ResourceKey<Level>, Long2LongOpenHashMap> LAST_HIT = new HashMap<>();
    /** 바리케이드 전체 누적 총기 피해 한계 (도달 시 남은 판자 전체 붕괴) */
    public static final float UNIT_GUN_HP = 20f;
    /** damage on each board of a barricade cell (4, 5: a window's skirt) */
    private static final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<float[]>> BOARD_DAMAGE = new HashMap<>();
    /** 바리케이드 칸별 누적 총기 피해 (재설치·라운드 복구 시 forget으로 초기화) */
    private static final Map<ResourceKey<Level>, Long2FloatOpenHashMap> BARRICADE_GUN = new HashMap<>();

    private Breakables() {
    }

    // ---------------------------------------------------------------- what bullets do with our blocks

    /** M6S blocks a bullet flies through (doing its damage on the way): wood and barricades. (Joists: their beams stop it.) */
    public static boolean bulletPasses(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind != BreakableBlock.Kind.CONCRETE;
    }

    /**
     * For tacz-tweaks' bullet interactions: null if the block is not ours, else whether the bullet goes through.
     * Ours never break by its rules (they have their own), the rest stop the bullet and take a bullet hole. An
     * explosive round (a launcher's grenade) goes through nothing of ours: it meets our wood and bursts on it, as TACZ
     * does on any block (2026-11-16: before, it flew on through the wood and burst on whatever was behind). A Black
     * Mirror's cell: the glass stops, what is left of a wooden wall round it lets through (BlackMirror.pierces).
     */
    public static Boolean tweaksPierce(BlockGetter level, BlockHitResult hit, BlockState s, boolean explosive) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        if (id == null || !M6S.MODID.equals(id.getNamespace())) {
            return null;
        }
        if (s.getBlock() instanceof BlackMirrorBlock) {
            return BlackMirror.pierces(level, hit, s, explosive);
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {    // the pilot soft wall: its trace only ever hands TACZ the hit it stops on
            return Boolean.FALSE;
        }
        return bulletPasses(s) && !explosive;
    }

    private static Boolean tweaks;

    /**
     * tacz-tweaks is there: it gets the real hit on our wood (as a pierce, BlockRayTraceMixin / TaczTweaksInteractionMixin),
     * so the wood has its contact (the pack's pierce particles and sounds) and the bullet still goes on. Without it,
     * TACZ alone would stop the bullet on any hit, so the wood stays out of its trace and bulletPass gives the contact.
     */
    public static boolean tweaks() {
        if (tweaks == null) {
            tweaks = net.minecraftforge.fml.ModList.get() != null && net.minecraftforge.fml.ModList.get().isLoaded("tacztweaks");
        }
        return tweaks;
    }

    // ---------------------------------------------------------------- bullets against walls

    /**
     * What one bullet does to walls, kept across its ticks (walls2, 2026-11-17). Its class is SoftWallProfiles.of (gun id,
     * ammo id, projectiles a shot), the same one the pilot soft wall uses. TACZ hands every projectile of a shot 1/N of
     * the gun's damage (EntityKineticBullet.applyShotgunDamageSpread, from ModernKineticGunScriptAPI.shootOnce, for every
     * gun), so getDamage of a pellet is already the shell's share: the shell's damage is put back together (x N) and
     * shared out ONCE (before: units were divided by N a second time, so a shell of 9 did 0.93 units). units, its wall
     * damage (a pistol round of 8.6 is 1; wood is 20, concrete 40):
     * <ul>
     *   <li>a shell (N > 1): clamp(shell / 6, 3, 10) / N a pellet;</li>
     *   <li>a large calibre (.338, .408, .50, ...): clamp(damage / 8.6, 4, 8);</li>
     *   <li>a full-power rifle round (.308, .30-06, 7.62x54R): clamp(damage / 8.6, 0.25, 3.5), at least 2 from a sniper rifle;</li>
     *   <li>a slug: clamp(damage / 8.6, 1, 4); a water gun 0; everything else clamp(damage / 8.6, 0.25, 2) (as it was).</li>
     * </ul>
     * Concrete only takes big calibres, 1 unit each. Each wall the bullet crosses halves what it does to the next. The
     * bullet's damage to bodies is TACZ's and is not touched here.
     */
    public static final class BulletWall {
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet done = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        long last = Long.MIN_VALUE;
        boolean inWall;
        /** (public for the pilot soft wall, which reads and scales it: siege/softwall/SoftWall.bulletCell) */
        public float factor = 1f;
        /** 마지막으로 지난 마루의 높이 (siege/softwall/SoftFloor) */
        public int floorY = Integer.MIN_VALUE;
        float units = -1f;
        /** what a pellet (or the round) does to a barricade's board */
        float board;
        /** 바리케이드 전체 누적 붕괴에 쌓이는 총기별 피해량 */
        float barricadeUnit;
        int pellets = 1, gunPellets = 1;
        boolean big;
        boolean skip;
        /** the ammo's and the gun's full ids, TACZ's damage of this projectile and the shell's, the wall class (WallDebug) */
        private String ammo, gun, kind = "-";
        private float pelletDamage, shellDamage;
        /**
         * The pilot soft wall's state of this bullet (2026-11-17, siege/softwall/SoftWall): its profile, its energy and the
         * factor it was last set at, the last contact a tick ended inside (not damaged twice), and where it stopped this
         * tick (BlockRayTraceMixin hands TACZ that hit); the pilot cells already done this tick.
         */
        public com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Bullet soft;
        public double softEnergy = -1;
        public float softFactor = 1f;
        public long softLastPos = Long.MIN_VALUE, softLastKey = Long.MIN_VALUE, softStopPos = Long.MIN_VALUE, softStopTick = Long.MIN_VALUE;
        public Vec3 softStopAt;
        public Direction softStopFace;
        public final it.unimi.dsi.fastutil.longs.LongOpenHashSet softSeen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

        public boolean ready() {
            return units >= 0;
        }

        public String ammo() {
            return ammo;
        }

        public String gun() {
            return gun;
        }

        public int pellets() {
            return pellets;
        }

        public int gunPellets() {
            return gunPellets;
        }

        public float pelletDamage() {
            return pelletDamage;
        }

        public float shellDamage() {
            return shellDamage;
        }

        public String kind() {
            return kind;
        }

        public float units() {
            return units;
        }

        /**
         * damage: TACZ's getDamage of this projectile; pellets: the projectiles its shot was spread over (TACZ's own
         * 1 / damageModifier), gunPellets: the gun data's bullet_amount (logged), sniper: the gun's TACZ type is sniper.
         */
        public void init(float damage, ResourceLocation ammo, ResourceLocation gun, int pellets, int gunPellets, boolean sniper, boolean explosive) {
            init(damage, ammo, gun, pellets, gunPellets, sniper ? "sniper" : "", explosive);
        }

        public void init(float damage, ResourceLocation ammo, ResourceLocation gun, int pellets, int gunPellets, String gunType, boolean explosive) {
            String type = gunType == null ? "" : gunType.toLowerCase(java.util.Locale.ROOT);
            boolean sniper = "sniper".equals(type);
            this.ammo = ammo == null ? null : ammo.toString();
            this.gun = gun == null ? null : gun.toString();
            this.pellets = Math.max(1, pellets);
            this.gunPellets = gunPellets;
            pelletDamage = damage;
            shellDamage = damage * this.pellets;
            boolean[] known = new boolean[1];
            com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Bullet b = com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.of(this.gun, this.ammo, this.pellets, known);
            kind = b.name;
            String a = ammo == null ? "" : ammo.getPath().toLowerCase(java.util.Locale.ROOT);
            big = b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.LARGE || this.pellets <= 1 && (damage >= 14f || a.contains("338")
                    || a.contains("50bmg") || a.contains("50_bmg") || a.contains("127") || a.contains("12_7") || a.contains("408") || a.equals("50"));
            if (b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.NONE) {
                units = 0f;
                board = 0f;
                barricadeUnit = 0f;
                big = false;
            } else if (this.pellets > 1) {
                float shell = clamp(shellDamage / SHELL_UNIT, SHELL_MIN, SHELL_MAX);
                units = shell / this.pellets;
                board = shell * BARRICADE_SHELL / this.pellets;
                // 산탄 샷건: 근거리 2발 내외로 전체 붕괴
                barricadeUnit = 10f / this.pellets;
            } else if (b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.LARGE) {
                units = clamp(shellDamage / PISTOL, 4f, 8f);
                // 대구경 저격총: 1발 판자 제거, 3발 전체 붕괴
                board = 4f;
                barricadeUnit = 7f;
            } else if (b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.SLUG) {
                units = clamp(shellDamage / PISTOL, 1f, 4f);
                // 슬러그 샷건: 1발 판자 제거, 3발 전체 붕괴
                board = 4f;
                barricadeUnit = 7f;
            } else if ("mg".equals(type) || "lmg".equals(type)) {
                units = clamp(shellDamage / PISTOL, 0.25f, 2f);
                // 기관총: 2발 판자 제거, 15발 전체 붕괴
                board = 1.6f;
                barricadeUnit = 1.4f;
            } else if (b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.FULL || sniper || "dmr".equals(type) || "marksman".equals(type)
                    || isDmrGun(this.gun)) {
                units = clamp(shellDamage / PISTOL, sniper ? 2f : 0.25f, 3.5f);
                // 지정사수소총·풀파워 소총탄: 1발 판자 제거, 10발 전체 붕괴
                board = 2.5f;
                barricadeUnit = 2.2f;
            } else if ("pistol".equals(type) || "smg".equals(type) || b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.PISTOL
                    || b == com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles.PDW) {
                units = clamp(shellDamage / PISTOL, 0.25f, 2f);
                // 권총·SMG: 3발 판자 제거, 20발 전체 붕괴
                board = "smg".equals(type) ? 1.0f : 0.9f;
                barricadeUnit = 1.0f;
            } else {
                units = clamp(shellDamage / PISTOL, 0.25f, 2f);
                // 돌격소총: 2발 판자 제거, 18발 전체 붕괴
                board = 1.25f;
                barricadeUnit = 1.15f;
            }
            skip = explosive;   // explosive rounds open walls by their blast, like grenades
        }

        private static boolean isDmrGun(String gun) {
            return gun != null && switch (gun) {
                case "tacz:mk14", "tacz:sks_tactical", "tacz:svd", "tacz:m110", "tacz:sr25", "elitex:sassy_dmr", "daffas_arsenal:hk417" -> true;
                default -> false;
            };
        }

        private static float clamp(float x, float lo, float hi) {
            return Math.max(lo, Math.min(hi, x));
        }
    }

    // ---------------------------------------------------------------- damage

    /** a big hatch (2 x 2 or 3 x 3), wooden or steel: its cells (empty if pos is not part of one) */
    public static List<BlockPos> hatchUnit(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof HatchBlock && s.getValue(HatchBlock.QUAD) != HatchBlock.Quad.SINGLE) {
            return HatchBlock.square(level, pos, s.getValue(HatchBlock.QUAD), s.getValue(HatchBlock.SIZE), x -> x.getBlock() instanceof HatchBlock);
        }
        if (s.getBlock() instanceof ReinforcedWallBlock && s.getValue(ReinforcedWallBlock.FACING) == Direction.UP
                && s.getValue(ReinforcedWallBlock.QUAD) != HatchBlock.Quad.SINGLE) {
            return HatchBlock.square(level, pos, s.getValue(ReinforcedWallBlock.QUAD), s.getValue(ReinforcedWallBlock.SIZE),
                    x -> x.getBlock() instanceof ReinforcedWallBlock && x.getValue(ReinforcedWallBlock.FACING) == Direction.UP);
        }
        return List.of();
    }

    public static void damage(ServerLevel level, BlockPos pos, float amount) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BreakableBlock b) || amount <= 0) {
            return;
        }
        if (b.kind == BreakableBlock.Kind.BARRICADE) {    // (bullets and melee have their own: by the board they hit)
            int k = BarricadeBlock.boardAt(st, pos, pos.getY() + 0.5);
            boardDamage(level, pos, k < 0 ? lowestBoard(st) : k, amount);
            return;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            unitDamage(level, hatch, amount, BreakableBlock.Kind.WOOD.hp);
            return;
        }
        Long2FloatOpenHashMap pending = PENDING.computeIfAbsent(level.dimension(), k -> new Long2FloatOpenHashMap());
        float stage = b.kind.hp / 4f;
        float acc = pending.get(pos.asLong()) + amount;
        int crack = st.getValue(BreakableBlock.CRACK);
        while (acc >= stage && crack < 4) {
            acc -= stage;
            crack++;
        }
        if (crack >= 4) {
            destroy(level, pos);
            return;
        }
        pending.put(pos.asLong(), acc);
        if (crack != st.getValue(BreakableBlock.CRACK)) {
            level.setBlock(pos, st.setValue(BreakableBlock.CRACK, crack), 3);
        }
    }

    /** A big hatch takes the hit: one pool of hp, one crack stage on every cell. */
    private static void unitDamage(ServerLevel level, List<BlockPos> unit, float amount, float hp) {
        if (unit.isEmpty()) {
            return;
        }
        long key = anchor(unit).asLong();
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.computeIfAbsent(level.dimension(), k -> new Long2FloatOpenHashMap());
        float acc = pool.get(key) + amount;
        if (acc >= hp - 0.01f) {
            destroyUnit(level, unit);
            return;
        }
        pool.put(key, acc);
        int crack = Math.min(3, (int) (4 * acc / hp));
        for (BlockPos c : unit) {
            BlockState s = level.getBlockState(c);
            if (s.hasProperty(BreakableBlock.CRACK) && s.getValue(BreakableBlock.CRACK) != crack) {
                level.setBlock(c, s.setValue(BreakableBlock.CRACK, crack), 3);
            }
        }
    }

    // ---------------------------------------------------------------- barricades: board by board

    /** the barricade's knock (the user's), a burst of bullets one knock */
    private static void knock(ServerLevel level, List<BlockPos> unit) {
        if (unit.isEmpty()) {
            return;
        }
        long now = level.getGameTime(), key = anchor(unit).asLong();
        Long2LongOpenHashMap last = LAST_HIT.computeIfAbsent(level.dimension(), k -> new Long2LongOpenHashMap());
        if (now - last.getOrDefault(key, Long.MIN_VALUE / 2) >= 3) {
            last.put(key, now);
            level.playSound(null, BlockPos.containing(centre(unit)), M6S.BARRICADE_HIT.get(), SoundSource.BLOCKS, 1.0f,
                    0.92f + level.random.nextFloat() * 0.16f);
        }
    }

    private static int lowestBoard(BlockState s) {
        return Integer.numberOfTrailingZeros(BarricadeBlock.mask(s) | 16) & 3;
    }

    /** A board of a barricade cell takes a hit: a knock, holes once it is past half, and at its hit points it falls. */
    public static void boardDamage(ServerLevel level, BlockPos pos, int k, float amount) {
        boardDamage(level, pos, k, amount, 0f);
    }

    /** 판자 개별 피해와 바리케이드 전체 누적 총기 피해를 함께 적용함 */
    public static void boardDamage(ServerLevel level, BlockPos pos, int k, float amount, float unitAmount) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BarricadeBlock) || k < 0 || (BarricadeBlock.boards(s) & (1 << k)) == 0 || (amount <= 0 && unitAmount <= 0)) {
            return;
        }
        List<BlockPos> unit = unit(level, pos);
        knock(level, unit);
        if (unitAmount > 0 && !unit.isEmpty()) {
            Long2FloatOpenHashMap gunMap = BARRICADE_GUN.computeIfAbsent(level.dimension(), x -> new Long2FloatOpenHashMap());
            float prev = 0f;
            for (BlockPos c : unit) {
                prev = Math.max(prev, gunMap.get(c.asLong()));
            }
            float acc = prev + unitAmount;
            if (acc >= UNIT_GUN_HP - 0.01f) {
                destroyUnit(level, unit);
                return;
            }
            for (BlockPos c : unit) {
                gunMap.put(c.asLong(), acc);
            }
        }
        if (amount <= 0) {
            return;
        }
        float[] d = BOARD_DAMAGE.computeIfAbsent(level.dimension(), x -> new Long2ObjectOpenHashMap<>())
                .computeIfAbsent(pos.asLong(), x -> new float[6]);
        d[k] += amount;
        if (d[k] >= BOARD_HP - 0.01f) {
            knockOut(level, Map.of(pos.immutable(), 1 << k), false);
        } else if (holed(level, pos, BarricadeBlock.boards(s)) != s.getValue(BarricadeBlock.HOLED)) {
            level.setBlock(pos, s.setValue(BarricadeBlock.HOLED, !s.getValue(BarricadeBlock.HOLED)), 3);
        }
    }

    /** a cell shot through: one of its boards still there is past half its hit points */
    private static boolean holed(ServerLevel level, BlockPos pos, int mask) {
        Long2ObjectOpenHashMap<float[]> all = BOARD_DAMAGE.get(level.dimension());
        float[] d = all == null ? null : all.get(pos.asLong());
        for (int k = 0; d != null && k < 6; k++) {
            if ((mask & (1 << k)) != 0 && d[k] >= BOARD_HP / 2) {
                return true;
            }
        }
        return false;
    }

    /** These boards fall (cell -> bits): splinters from each, one break sound (the user's) unless quiet; gone for good. */
    private static void knockOut(ServerLevel level, Map<BlockPos, Integer> boards, boolean quiet) {
        List<BlockPos> unit = boards.isEmpty() ? List.of() : unit(level, boards.keySet().iterator().next());
        int[] n = lost(level, unit, boards);
        boolean fallAll = n[0] * 100 >= n[1] * FALL_LOST;
        if (fallAll) {   // 절반 이상 없어지면 나머지도 같이 떨어짐
            boards = new HashMap<>(boards);
            for (BlockPos c : unit) {
                boards.put(c, 63);
            }
        }
        Long2ObjectOpenHashMap<float[]> all = BOARD_DAMAGE.computeIfAbsent(level.dimension(), x -> new Long2ObjectOpenHashMap<>());
        Vec3 sum = Vec3.ZERO;
        int fell = 0;
        for (Map.Entry<BlockPos, Integer> e : boards.entrySet()) {
            BlockPos p = e.getKey();
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof BarricadeBlock)) {
                continue;
            }
            int had = BarricadeBlock.boards(s), gone = had & e.getValue(), left = had & ~gone;
            if (gone == 0) {
                continue;
            }
            float[] d = all.get(p.asLong());
            Vec3 plane = BarricadeBlock.plane(s, p);
            for (int k = 0; k < 6; k++) {
                if ((gone & (1 << k)) != 0) {
                    if (d != null) {
                        d[k] = 0;
                    }
                    double y = p.getY() + BarricadeBlock.boardY(k) + 0.125;
                    level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), plane.x, y, plane.z, 8, 0.3, 0.06, 0.3, 0.08);
                    sum = sum.add(plane.x, y, plane.z);
                    fell++;
                }
            }
            level.setBlock(p, BarricadeBlock.withBoards(s, left).setValue(BarricadeBlock.HOLED, holed(level, p, left)), 3);
        }
        if (fallAll) {
            resetBarricade(level, unit);
        }
        if (fell > 0 && !quiet) {
            Vec3 c = sum.scale(1.0 / fell);
            level.playSound(null, c.x, c.y, c.z, M6S.BARRICADE_BREAK.get(), SoundSource.BLOCKS, fell >= 4 ? 1.2f : 0.9f,
                    0.95f + level.random.nextFloat() * 0.1f);
        }
    }

    /**
     * Torn down whole with a defender's crowbar (BarricadePry, R6's yank): every board at once with its break sound,
     * and the boards in pieces, thrown out `toward` (into the room) and down, scattering on the floor; the straps stay.
     */
    public static void rip(ServerLevel level, BlockPos pos, Direction toward) {
        List<BlockPos> unit = unit(level, pos);
        Map<BlockPos, BlockState> was = new HashMap<>();
        unit.forEach(c -> was.put(c, level.getBlockState(c)));
        destroyUnit(level, unit);
        net.minecraft.util.RandomSource r = level.random;
        Vec3 out = new Vec3(toward.getStepX(), 0, toward.getStepZ()), across = new Vec3(-out.z, 0, out.x);
        for (Map.Entry<BlockPos, BlockState> e : was.entrySet()) {
            BlockState s = e.getValue();
            BlockPos c = e.getKey();
            if (!(s.getBlock() instanceof BarricadeBlock)) {
                continue;
            }
            Vec3 plane = BarricadeBlock.plane(s, c);
            BlockParticleOption chip = new BlockParticleOption(ParticleTypes.BLOCK, s);
            for (int k = 0; k < 6; k++) {
                if ((BarricadeBlock.boards(s) & (1 << k)) == 0) {
                    continue;
                }
                double y = c.getY() + BarricadeBlock.boardY(k) + 0.125;
                // the board burst along its length, then pieces of it flung out into the room and down
                level.sendParticles(chip, plane.x, y, plane.z, 14, Math.abs(across.x) * 0.35 + 0.03, 0.06, Math.abs(across.z) * 0.35 + 0.03, 0.12);
                for (int i = 0; i < 5; i++) {
                    Vec3 at = plane.add(across.scale(r.nextDouble() - 0.5)).add(out.scale(0.08));
                    Vec3 v = out.scale(0.6 + r.nextDouble() * 0.8).add(across.scale((r.nextDouble() - 0.5) * 0.8))
                            .add(0, -0.3 - r.nextDouble() * 0.5, 0);
                    level.sendParticles(chip, at.x, y, at.z, 0, v.x, v.y, v.z, 1.0);
                }
            }
        }
    }

    /** 근접이 판자 경계에서 이만큼(칸) 안을 치면 옆 판자까지 닿음: 좌우 칸 사이, 위아래 줄 사이 */
    private static final double FIST_SIDE = 0.15, FIST_UP = 0.04;
    private static final int FIST_MAX = 3;

    /**
     * 근접 한 번: 맞은 칸의 판자 한 장만 제거. 칸이나 줄 사이를 치면 주먹이 닿은 이웃 판자까지 가까운 순서로 최대 세 장.
     * 같은 바리케이드를 세 번째 치면 전체 파괴. at은 바리케이드 면에서 맞은 자리
     */
    public static void meleeBarricade(ServerLevel level, BlockPos pos, Vec3 at) {
        BlockState state = level.getBlockState(pos);
        int k = state.getBlock() instanceof BarricadeBlock ? BarricadeBlock.nearestBoard(state, pos, at.y) : -1;
        if (k < 0) {
            return;
        }
        Direction u = state.getValue(BarricadeBlock.FACING).getClockWise();
        List<BlockPos> unit = unit(level, pos);
        knock(level, unit);
        if (BarricadeFists.hit(level, unit) >= BarricadeFists.BREAK) {
            destroyUnit(level, unit);
            return;
        }
        record Reach(BlockPos pos, int board, double far) {
        }
        List<Reach> near = new ArrayList<>();
        for (BlockPos c : unit) {
            Vec3 d = at.subtract(Vec3.atCenterOf(c));
            double side = Math.max(0, Math.abs(d.x * u.getStepX() + d.z * u.getStepZ()) - 0.5) / FIST_SIDE;
            int there = BarricadeBlock.boards(level.getBlockState(c));
            for (int i = 0; i < 6; i++) {
                double up = Math.max(0, Math.abs(at.y - c.getY() - BarricadeBlock.boardY(i) - 0.125) - 0.125) / FIST_UP;
                boolean aimed = i == k && c.equals(pos);
                if ((there & (1 << i)) != 0 && (aimed || side <= 1 && up <= 1)) {
                    near.add(new Reach(c, i, aimed ? -1 : Math.hypot(side, up)));
                }
            }
        }
        near.sort(java.util.Comparator.comparingDouble(Reach::far));
        Map<BlockPos, Integer> out = new HashMap<>();
        for (Reach r : near.subList(0, Math.min(FIST_MAX, near.size()))) {
            out.merge(r.pos, 1 << r.board, (x, y) -> x | y);
        }
        knockOut(level, out, false);
    }

    /** 처음 있던 판자 가운데 없어진 비율: 이만큼이면 넘기 가능, 이만큼이면 전체 파괴 (퍼센트) */
    private static final int VAULT_LOST = 30, FALL_LOST = 50;

    /** 바리케이드의 {없어진 판자, 처음 판자}. more는 이제 빠질 판자, 창문 하단 판자도 셈 */
    private static int[] lost(BlockGetter level, List<BlockPos> unit, Map<BlockPos, Integer> more) {
        int gone = 0, all = 0;
        for (BlockPos c : unit) {
            BlockState s = level.getBlockState(c);
            int whole = BarricadeBlock.whole(s);
            all += Integer.bitCount(whole);
            gone += Integer.bitCount(whole & ~(BarricadeBlock.boards(s) & ~more.getOrDefault(c, 0)));
        }
        return new int[]{gone, all};
    }

    /** 넘을 수 있는지 확인: 근접 두 번을 맞았거나 판자가 30% 이상 없어짐 */
    public static boolean vaultable(BlockGetter level, BlockPos pos) {
        List<BlockPos> unit = unit(level, pos);
        if (unit.isEmpty()) {
            return false;
        }
        int[] n = lost(level, unit, Map.of());
        return n[0] * 100 >= n[1] * VAULT_LOST || BarricadeFists.weak(level, unit);
    }

    /** a barricade cell that still stops a body: boards left, and not so few that it can be vaulted */
    public static boolean holds(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return BarricadeBlock.standing(level.getBlockState(pos)) && !vaultable(level, pos);
    }

    /** a hole broken in a wooden wall, still open (R6: a soft wall with holes in it can be reinforced all the same; WallHoles keeps them) */
    public static boolean wallHole(Level level, BlockPos pos) {
        return WallHoles.woodHole(level, pos);
    }

    /** a barricade cell put up or taken away (the round's rebuild): nothing it took carries over */
    public static void forget(Level level, BlockPos pos) {
        Long2ObjectOpenHashMap<float[]> boards = BOARD_DAMAGE.get(level.dimension());
        if (boards != null) {
            boards.remove(pos.asLong());
        }
        Long2FloatOpenHashMap gun = BARRICADE_GUN.get(level.dimension());
        if (gun != null) {
            gun.remove(pos.asLong());
        }
        BarricadeFists.forget(level, pos);
    }

    /**
     * a breakable block put up anew or taken away (the round's rebuild): its damage below the next crack stage, and a
     * big hatch's pool kept at this cell (its anchor), go, so the next round starts it whole
     */
    public static void forgetDamage(Level level, BlockPos pos) {
        Long2FloatOpenHashMap pending = PENDING.get(level.dimension());
        if (pending != null) {
            pending.remove(pos.asLong());
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());
        if (pool != null) {
            pool.remove(pos.asLong());
        }
    }

    /** the server stopped: nothing kept by position may reach another save */
    public static void clearAll() {
        PENDING.clear();
        UNIT_DAMAGE.clear();
        LAST_HIT.clear();
        BOARD_DAMAGE.clear();
        BARRICADE_GUN.clear();
        BarricadeFists.clearAll();
    }

    /** A new barricade starts whole. */
    public static void resetBarricade(ServerLevel level, List<BlockPos> cells) {
        cells.forEach(c -> forget(level, c));
    }

    /** All cells of the barricade at start: barricade cells facing the same way joined up, down or across (at most 4 x 3). */
    public static List<BlockPos> unit(net.minecraft.world.level.BlockGetter level, BlockPos start) {
        BlockState s0 = level.getBlockState(start);
        List<BlockPos> out = new ArrayList<>();
        if (!(s0.getBlock() instanceof BarricadeBlock)) {
            return out;
        }
        Direction facing = s0.getValue(BarricadeBlock.FACING), along = facing.getClockWise();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(start.immutable());
        seen.add(start.immutable());
        while (!todo.isEmpty() && out.size() < 12) {
            BlockPos p = todo.poll();
            out.add(p);
            for (BlockPos n : new BlockPos[]{p.above(), p.below(), p.relative(along), p.relative(along.getOpposite())}) {
                BlockState s = level.getBlockState(n);
                if (!seen.contains(n) && s.getBlock() instanceof BarricadeBlock && s.getValue(BarricadeBlock.FACING) == facing) {
                    seen.add(n);
                    todo.add(n);
                }
            }
        }
        return out;
    }

    private static BlockPos anchor(List<BlockPos> cells) {
        BlockPos a = cells.get(0);
        for (BlockPos p : cells) {
            if (p.getY() < a.getY() || p.getY() == a.getY() && (p.getX() < a.getX() || p.getX() == a.getX() && p.getZ() < a.getZ())) {
                a = p;
            }
        }
        return a;
    }

    private static Vec3 centre(List<BlockPos> cells) {
        double x = 0, y = 0, z = 0;
        for (BlockPos p : cells) {
            x += p.getX() + 0.5;
            y += p.getY() + 0.5;
            z += p.getZ() + 0.5;
        }
        return new Vec3(x / cells.size(), y / cells.size(), z / cells.size());
    }

    /**
     * A unit comes down in one go: splinters from every cell and one break sound (the user's for a barricade, the
     * block's own for a hatch), none when quiet. A barricade's cells stay, as its straps.
     */
    private static void destroyUnit(ServerLevel level, List<BlockPos> unit) {
        destroyUnit(level, unit, false);
    }

    private static void destroyUnit(ServerLevel level, List<BlockPos> unit, boolean quiet) {
        if (unit.isEmpty()) {
            return;
        }
        if (level.getBlockState(unit.get(0)).getBlock() instanceof BarricadeBlock) {   // every board; the straps stay on the frame
            Map<BlockPos, Integer> all = new HashMap<>();
            unit.forEach(c -> all.put(c, 63));
            knockOut(level, all, quiet);
            resetBarricade(level, unit);
            return;
        }
        Long2FloatOpenHashMap pool = UNIT_DAMAGE.get(level.dimension());
        if (pool != null) {
            pool.remove(anchor(unit).asLong());
        }
        Vec3 c = centre(unit);
        BlockState first = level.getBlockState(unit.get(0));
        if (!quiet) {
            level.playSound(null, BlockPos.containing(c), first.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.2f, 0.8f);
        }
        for (BlockPos p : unit) {
            BlockState st = level.getBlockState(p);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, st), p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    16, 0.3, 0.4, 0.3, 0.1);
            level.removeBlock(p, false);
        }
    }

    public static boolean destroy(ServerLevel level, BlockPos pos) {
        return destroy(level, pos, false);
    }

    /** quiet: the block's particles but no sound at all (the hard breach has only the user's) */
    public static boolean destroy(ServerLevel level, BlockPos pos, boolean quiet) {
        Long2FloatOpenHashMap pending = PENDING.get(level.dimension());
        if (pending != null) {
            pending.remove(pos.asLong());
        }
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(level.getBlockState(pos))) {   // the pilot soft wall: its layers go, never its steel, the block stays
            return com.portvalkyrie.m6s.siege.softwall.SoftWall.breach(level, pos, false, quiet);
        }
        if (level.getBlockState(pos).getBlock() instanceof BarricadeBlock) {
            destroyUnit(level, unit(level, pos), quiet);
            return true;
        }
        List<BlockPos> hatch = hatchUnit(level, pos);
        if (!hatch.isEmpty()) {
            destroyUnit(level, hatch, quiet);
            return true;
        }
        BlockState st = level.getBlockState(pos);
        if (SoftFloor.is(st)) {   // floorboards leave their joists (R6): no way down but a hatch
            return SoftFloor.clear(level, pos, quiet);
        }
        if (st.getBlock() instanceof DeployShieldBlock) {
            return destroyShield(level, pos, quiet);
        }
        if (st.getBlock() instanceof BlackMirrorBlock) {      // the wall it is in is opened: the whole device goes, both cells
            return BlackMirror.destroy(level, pos, quiet);
        }
        if (quiet) {
            breakEffect(level, pos, st, true);
            return level.removeBlock(pos, false);
        }
        return level.destroyBlock(pos, false);
    }

    /**
     * A deployable shield knocked down or blown away, by either half (the other goes with it: DeployShieldBlock's
     * updateShape, so this sounds once a shield): its particles and, unless quiet, the selected set's
     * DeployableShield_Destruction (one of its three variations) instead of the block's own break sound.
     */
    public static boolean destroyShield(ServerLevel level, BlockPos pos, boolean quiet) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof DeployShieldBlock)) {
            return false;
        }
        java.util.List<DeployShieldBlockEntity.Entry> shields = java.util.List.copyOf(ShieldOwners.at(level, pos));
        if (shields.isEmpty()) {                     // an old shield, not migrated yet: as before (its other half follows)
            breakEffect(level, pos, st, true);
            if (!quiet) {
                level.playSound(null, pos, M6S.S17_SHIELD_DESTROYED.get(), SoundSource.BLOCKS, 1f, 1f);
            }
            return level.removeBlock(pos, false);
        }
        boolean any = false;
        for (DeployShieldBlockEntity.Entry e : shields) {   // every shield in the cell goes whole, from where it stands
            BlockPos mid = BlockPos.containing(e.pose().middle());
            breakEffect(level, pos, st, true);
            if (ShieldOwners.remove(level, e.id())) {
                any = true;
                if (!quiet) {
                    level.playSound(null, mid, M6S.S17_SHIELD_DESTROYED.get(), SoundSource.BLOCKS, 1f, 1f);
                }
            }
        }
        return any;
    }

    /** the map's furniture: whole furniture mods and vanilla's decor (never anything a wall, floor, stair or door is made of) */
    private static final Set<String> FURNITURE_MODS = Set.of("refurbished_furniture", "tarkovdayz", "frontline_decorations");
    private static final Set<Block> DECOR = Set.of(net.minecraft.world.level.block.Blocks.LANTERN, net.minecraft.world.level.block.Blocks.SOUL_LANTERN,
            net.minecraft.world.level.block.Blocks.CHAIN, net.minecraft.world.level.block.Blocks.BOOKSHELF,
            net.minecraft.world.level.block.Blocks.CHISELED_BOOKSHELF, net.minecraft.world.level.block.Blocks.CRAFTING_TABLE,
            net.minecraft.world.level.block.Blocks.SMITHING_TABLE, net.minecraft.world.level.block.Blocks.SMOKER,
            net.minecraft.world.level.block.Blocks.FURNACE, net.minecraft.world.level.block.Blocks.BLAST_FURNACE,
            net.minecraft.world.level.block.Blocks.GRINDSTONE, net.minecraft.world.level.block.Blocks.JUKEBOX,
            net.minecraft.world.level.block.Blocks.LOOM, net.minecraft.world.level.block.Blocks.CARTOGRAPHY_TABLE,
            net.minecraft.world.level.block.Blocks.FLETCHING_TABLE, net.minecraft.world.level.block.Blocks.STONECUTTER,
            net.minecraft.world.level.block.Blocks.LECTERN, net.minecraft.world.level.block.Blocks.BARREL,
            net.minecraft.world.level.block.Blocks.CHEST, net.minecraft.world.level.block.Blocks.TRAPPED_CHEST,
            net.minecraft.world.level.block.Blocks.COMPOSTER, net.minecraft.world.level.block.Blocks.BREWING_STAND,
            net.minecraft.world.level.block.Blocks.BELL, net.minecraft.world.level.block.Blocks.DECORATED_POT,
            net.minecraft.world.level.block.Blocks.ENCHANTING_TABLE, net.minecraft.world.level.block.Blocks.CAKE);

    public static boolean furniture(BlockState s) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        if (id == null) {
            return false;
        }
        if (FURNITURE_MODS.contains(id.getNamespace())) {
            return true;
        }
        return "minecraft".equals(id.getNamespace()) && (s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock
                || s.is(net.minecraft.tags.BlockTags.BEDS) || s.is(net.minecraft.tags.BlockTags.FLOWER_POTS)
                || s.is(net.minecraft.tags.BlockTags.CANDLES) || s.is(net.minecraft.tags.BlockTags.CANDLE_CAKES)
                || s.is(net.minecraft.tags.BlockTags.BANNERS) || s.is(net.minecraft.tags.BlockTags.ALL_SIGNS)
                || s.is(net.minecraft.tags.BlockTags.ANVIL) || s.is(net.minecraft.tags.BlockTags.CAULDRONS) || DECOR.contains(s.getBlock()));
    }

    /** a piece of furniture gone in a blast: its particles (and, unless quiet, its break sound), nothing dropped, not even what was in it */
    public static void removeFurniture(ServerLevel level, BlockPos pos, boolean quiet) {
        BlockState st = level.getBlockState(pos);
        breakEffect(level, pos, st, quiet);
        net.minecraft.world.Clearable.tryClear(level.getBlockEntity(pos));
        level.removeBlock(pos, false);
    }

    /**
     * A carpet or another thin covering lying on the floor under it (a rug on floorboards or a hatch): a gadget aimed at
     * it is aimed at the floor, from above at the covering's top (a charge sits on the carpet, the carpet goes with it).
     * Anything else as it was.
     */
    public static BlockHitResult underCovering(net.minecraft.world.level.BlockGetter level, HitResult aim) {
        if (!(aim instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return aim instanceof BlockHitResult b ? b : null;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState s = level.getBlockState(pos);
        net.minecraft.world.phys.shapes.VoxelShape shape = s.getShape(level, pos);
        boolean thin = s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock
                || !shape.isEmpty() && shape.min(Direction.Axis.Y) <= 1e-3 && shape.max(Direction.Axis.Y) <= 2.01 / 16;
        if (!thin || level.getBlockState(pos.below()).isAir()) {
            return hit;
        }
        double top = pos.getY() + (shape.isEmpty() ? 1 / 16.0 : shape.max(Direction.Axis.Y));
        return new BlockHitResult(new Vec3(hit.getLocation().x, top, hit.getLocation().z), Direction.UP, pos.below(), hit.isInside());
    }

    /** a block's breaking: vanilla's particles and sound, or (quiet) the same particles only */
    public static void breakEffect(ServerLevel level, BlockPos pos, BlockState st, boolean quiet) {
        if (!quiet) {
            level.levelEvent(2001, pos, Block.getId(st));
        } else if (!st.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, st), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    16, 0.3, 0.3, 0.3, 0.1);
        }
    }

    /** What a charge or a blast may take out; steel only with a hard breach. Outer walls never. */
    public static boolean canBreak(BlockState s, boolean steel) {
        Block b = s.getBlock();
        if (b instanceof BlackMirrorBlock) {     // a Black Mirror goes with the wall it is in: one in steel only with a hard breach
            return steel || s.getValue(BlackMirrorBlock.WALL) != BlackMirrorBlock.Wall.STEEL;
        }
        return b instanceof BreakableBlock || b instanceof DeployShieldBlock || (steel && b == Siege.REINFORCED.get());
    }

    /**
     * A blast that isn't a breach charge (the cluster's bomblets, the proximity mine, and anyone else's explosion:
     * SiegeEvents.onDetonate): wood, barricades (every board) and shields go within 0.6 of its radius, concrete within 0.35.
     * Never steel. Floorboards leave their joists (destroy).
     */
    public static void blast(ServerLevel level, Vec3 c, float radius) {
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, c, radius);      // the cameras in its sight
        BarbedWireEntity.blast(level, c, radius);                    // 폭발 반경 내 철조망 파괴
        com.portvalkyrie.m6s.siege.softwall.SoftWall.blast(level, c, radius);   // the pilot soft wall: its sphere (never one with steel)
        SoftFloor.blast(level, c, radius);                           // 마루도 둥글게 뜯음
        float rw = radius * 0.6f;
        float rc = radius * 0.35f;
        int r = (int) Math.ceil(rw);
        BlockPos cp = BlockPos.containing(c);
        for (BlockPos p : BlockPos.betweenClosed(cp.offset(-r, -r, -r), cp.offset(r, r, r))) {
            BlockState s = level.getBlockState(p);
            boolean shield = s.getBlock() instanceof DeployShieldBlock;
            boolean concrete;
            if (s.getBlock() instanceof BlackMirrorBlock) {
                // a Black Mirror's cell is the wall it was cut from (2026-11-16: the loop stopped at it before): wood within
                // 0.6 of the radius, concrete within 0.35, steel never; taking the cell takes the device (BlackMirror.destroy)
                BlackMirrorBlock.Wall w = s.getValue(BlackMirrorBlock.WALL);
                if (w.steel()) {
                    continue;
                }
                concrete = !w.wood();
            } else if (SoftFloor.is(s)) {                            // 위에서 이미 처리함
                continue;
            } else if (s.getBlock() instanceof BreakableBlock b) {
                concrete = b.kind == BreakableBlock.Kind.CONCRETE;
            } else if (shield) {
                concrete = false;
            } else {
                continue;
            }
            if (Vec3.atCenterOf(p).distanceTo(c) <= (concrete ? rc : rw)) {
                destroy(level, p.immutable());
            }
        }
    }

    /**
     * A bullet's step this tick, from where onBulletTick is about to trace it (its HEAD: tacz-tweaks cancels the
     * method after its own ray trace, so nothing after that runs). The bullet flies through our wood and
     * barricades (BlockRayTraceMixin). No collateral: in each wall only the first breakable cell it enters takes
     * damage; the cells behind or beside it in the same wall are skipped until the ray comes out into air or a
     * non-breakable block, and the next wall takes half. Concrete stops it (big calibres chip the cell they hit).
     */
    /**
     * Where a bullet goes into our wood, without tacz-tweaks (with it, tacz-tweaks has the real hit as a pierce and
     * plays the pack's own pierce particles and sound there: this would be a second set): the wood's chips at the point
     * it went in and the block's own hit sound. Nothing is damaged here (bulletPass's damage is the one).
     */
    static void contact(ServerLevel level, BlockPos pos, BlockState s, Vec3 from, Vec3 motion) {
        if (tweaks()) {
            return;
        }
        java.util.Optional<Vec3> in = new net.minecraft.world.phys.AABB(pos).clip(from, from.add(motion));
        Vec3 at = in.orElse(Vec3.atCenterOf(pos));
        BlockState look = s.getBlock() instanceof BlackMirrorBlock && level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be
                && !be.host().isAir() ? be.host() : s;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, look), at.x, at.y, at.z, 6, 0.04, 0.04, 0.04, 0.05);
        level.playSound(null, at.x, at.y, at.z, look.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.6f, 1f);
    }

    public static void bulletPass(ServerLevel level, Vec3 from, Vec3 motion, BulletWall w) {
        double len = motion.length();
        if (len < 1e-4 || w.skip || !w.ready()) {
            return;
        }
        int steps = (int) Math.ceil(len / 0.2);
        Vec3 step = motion.scale(1.0 / steps);
        Vec3 p = from, prev = from;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        w.softSeen.clear();
        for (int i = 0; i <= steps; i++, p = p.add(step)) {
            // the pilot soft walls (siege/softwall) between the last sample and this one, exactly, on the whole step: they
            // are never sampled (a thin layer would be skipped) and never take the old damage
            if (i > 0 && com.portvalkyrie.m6s.siege.softwall.SoftWall.between(level, prev, p, from, motion, w)) {
                return;
            }
            // 마루: 지나는 판의 맞은 자리만 뜯고, 장선에 막히면 멈춤
            if (i > 0 && SoftFloor.between(level, prev, p, from, motion, w)) {
                return;
            }
            prev = p;
            mp.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            long cell = mp.asLong();
            if (cell == w.last) {
                continue;
            }
            w.last = cell;
            BlockState s = level.getBlockState(mp);
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s) || SoftFloor.is(s)) {   // done above (SoftWall.between, SoftFloor.between); a wall of its own: out of the last
                if (w.inWall) {
                    w.inWall = false;
                    w.factor *= 0.5f;
                }
                continue;
            }
            if (s.getBlock() instanceof BarricadeBlock) {   // the board it goes through, if any (a panel, not a wall)
                int k = BarricadeBlock.boardAt(s, mp, from, motion);
                if (k >= 0) {
                    if (w.done.add(cell)) {
                        boardDamage(level, mp.immutable(), k, w.board * w.factor, w.barricadeUnit * w.factor);
                        debugRow(level, w, w.board * w.factor, s, mp);
                    }
                    w.factor *= 0.5f;
                }
                continue;
            }
            // 창문 바리케이드 하단 스커트(아래 칸 위쪽 절반) 피격 판정
            BlockPos skirtUp = mp.above();
            BlockState skirtState = level.getBlockState(skirtUp);
            double skirtT = BarricadeBlock.skirtHitT(skirtState, skirtUp, from, motion);
            if (skirtT >= 0) {
                if (w.done.add(skirtUp.asLong())) {
                    boardDamage(level, skirtUp, from.y + motion.y * skirtT >= skirtUp.getY() - 0.25 ? 4 : 5, w.board * w.factor, w.barricadeUnit * w.factor);
                    debugRow(level, w, w.board * w.factor, skirtState, skirtUp);
                }
                w.factor *= 0.5f;
            }
            if (s.getBlock() instanceof BlackMirrorBlock) {     // a Black Mirror's cell: its glass, or the wall it was round the window
                BlockPos at = mp.immutable();
                BlackMirror.Through t = BlackMirror.through(level, at, s, from, from.add(motion));
                if (t == BlackMirror.Through.MISS) {        // through the open window: as air
                    if (w.inWall) {
                        w.inWall = false;
                        w.factor *= 0.5f;
                    }
                    continue;
                }
                boolean first = !w.inWall;
                w.inWall = true;
                if (t == BlackMirror.Through.STOP) {         // the glass, or steel
                    return;
                }
                if (t == BlackMirror.Through.CONCRETE) {
                    if (first && w.big && w.done.add(cell)) {
                        BlackMirror.damageHost(level, at, 1f * w.factor);
                        debugRow(level, w, w.factor, s, at);
                    }
                    return;
                }
                if (first && w.done.add(cell)) {             // the wood round the window: its own crack stages, the same units
                    BlackMirror.damageHost(level, at, w.units * w.factor);
                    debugRow(level, w, w.units * w.factor, s, at);
                    contact(level, at, s, from, motion);
                }
                if (t == BlackMirror.Through.WOOD_THEN_GLASS) {
                    return;
                }
                continue;
            }
            if (s.getBlock() instanceof BreakableBlock b) {
                boolean first = !w.inWall;
                w.inWall = true;
                if (b.kind == BreakableBlock.Kind.CONCRETE) {   // stops the bullet
                    if (first && w.big && w.done.add(cell)) {
                        damage(level, mp.immutable(), 1f * w.factor);
                        debugRow(level, w, w.factor, s, mp);
                    }
                    return;
                }
                if (first) {
                    List<BlockPos> hatch = hatchUnit(level, mp.immutable());
                    if (hatch.isEmpty() ? w.done.add(cell) : w.done.add(anchor(hatch).asLong())) {
                        contact(level, mp.immutable(), s, from, motion);
                        damage(level, mp.immutable(), w.units * w.factor);
                        debugRow(level, w, w.units * w.factor, s, mp);
                    }
                }
                continue;
            }
            if (w.inWall) {          // out of that wall: the next one takes half
                w.inWall = false;
                w.factor *= 0.5f;
            }
            if (s.getBlock() instanceof com.portvalkyrie.m6s.cctv.CctvBlock) {   // one bullet breaks a camera; past its housing it flies on
                if (com.portvalkyrie.m6s.cctv.Cctv.shot(level, mp.immutable(), s, from, from.add(motion))) {
                    return;
                }
                continue;
            }
            if (!s.isAir() && !s.is(BULLET_IGNORE) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }
        }
    }

    /** WallDebug's row for an old wall a bullet damaged: the bullet, the wall units it applied, the block */
    private static void debugRow(ServerLevel level, BulletWall w, float applied, BlockState s, BlockPos pos) {
        if (WallDebug.on()) {
            WallDebug.row(level, WallDebug.bullet(w) + String.format(java.util.Locale.ROOT, " units=%.3f (factor %.2f) block=%s at %s", applied, w.factor,
                    GrenadeDebug.block(s), pos.toShortString()));
        }
    }

    // ---------------------------------------------------------------- an explosive round's step (check 10)

    /** the first thing an explosive round's step meets: where, what, and whether it is ours to burst it on (our wood) */
    public record GrenadeContact(BlockHitResult hit, BlockState state, boolean ours) {
    }

    /**
     * The first block an explosive round (`bullet`) meets on from -> to, by the rules TACZ's trace has with M6S's mixins
     * (BlockRayTraceMixin): air, barriers, TACZ's pass-through config and other mods' tacz:bullet_ignore blocks are flown
     * through; a joist only by its beams (FloorJoistsBlock.bulletShape); our wood, floors, hatches and barricades
     * (bulletPasses) are met by their shape, and are ours (BulletPierceMixin.m6s$net bursts the round there); anything else
     * is met by its collision shape for the round, as TACZ's COLLIDER trace meets it. The cells are walked in order along
     * the whole step (BlockGetter.traverseBlocks, as Level.clip walks them), so a fast round misses nothing between its
     * last position and its next. Null: nothing on it.
     */
    public static GrenadeContact grenadeContact(Level level, net.minecraft.world.entity.Entity bullet, Vec3 from, Vec3 to) {
        net.minecraft.world.phys.shapes.CollisionContext ctx = net.minecraft.world.phys.shapes.CollisionContext.of(bullet);
        return BlockGetter.traverseBlocks(from, to, level, (lv, p) -> {
            BlockState s = lv.getBlockState(p);
            if (s.isAir() || s.is(net.minecraft.world.level.block.Blocks.BARRIER)) {
                return null;
            }
            if (s.getBlock() instanceof FloorJoistsBlock) {
                BlockHitResult h = SoftFloor.firstContact(lv, p, s, from, to), beam = FloorJoistsBlock.bulletShape(s).clip(from, to, p);
                // 남은 판에 먼저 닿으면 거기서 터짐
                return h == null ? null : new GrenadeContact(h, s, beam == null || h.getLocation().distanceToSqr(from) < beam.getLocation().distanceToSqr(from) - 1e-9);
            }
            if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(s)) {   // the pilot soft wall: its first material, burst on (its holes let it by)
                BlockHitResult h = com.portvalkyrie.m6s.siege.softwall.SoftWall.firstContact(lv, p, s, from, to);
                return h == null ? null : new GrenadeContact(h, s, true);
            }
            boolean ours = bulletPasses(s);
            if (!ours && (s.is(BULLET_IGNORE) || com.tacz.guns.config.util.AmmoBlockConfigRead.canPassThrough(s))) {
                return null;
            }
            BlockHitResult h = s.getCollisionShape(lv, p, ctx).clip(from, to, p);
            return h == null ? null : new GrenadeContact(h, s, ours);
        }, lv -> null);
    }
}
