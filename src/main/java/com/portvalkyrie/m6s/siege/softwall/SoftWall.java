package com.portvalkyrie.m6s.siege.softwall;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.BlackMirrorBlock;
import com.portvalkyrie.m6s.siege.BlackMirrorBlockEntity;
import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.BulletFlags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.CubeVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The pilot soft wall in the game (2026-11-17, PILOT ONLY: m6s:pilot_drywall): where the game's paths meet SoftWallCore.
 * One server entry point per cause, each damaging through the core on the level (LevelCells) and nowhere else:
 * <ul>
 *   <li>a TACZ bullet: {@link #between} from Breakables.bulletPass (the bullet's whole step this tick, block by block,
 *   exact: no 0.2 sampling), its profile by its ammo id (SoftWallProfiles), its energy carried across walls; where it
 *   stops, TACZ's own trace is handed the hit ({@link #traceHit} from BlockRayTraceMixin), so the bullet really ends
 *   there; an explosive round or Ash's meets the first material and bursts there. The old Breakables.damage never sees
 *   this block (it is no BreakableBlock), so nothing counts twice;</li>
 *   <li>a blast ({@link #blast} from Breakables.blast: every explosion), the sledge, melee, a breach charge's box
 *   ({@link #breach}), the Fuze's exit;</li>
 *   <li>a charge's seat, support and the wall's real thickness behind it (ChargeEntity, GadgetItem.chargeCheck), and the
 *   reinforcement's steel layer (Deploys). Mira's Black Mirror is set into it at the wall's own thickness: the cells its
 *   window is cut through are the mirror's while it stands and come back as this wall ({@link #housed}, {@link #snapshot},
 *   {@link #restore}, {@link #hostShape}; siege/BlackMirror).</li>
 * </ul>
 * Changes are sent once a tick per changed block (vanilla's block entity update) and only when they are seen (a zone or
 * segment went, a crack stage moved: SoftWallCore.Record.commit); the shapes follow the record's shapeVersion. A queued
 * update goes out only to the same wall it was queued for (its uid): a wall taken away or put down again in between
 * gets nothing of the old one's. A round's start resets every pilot wall: the loaded ones at once, the rest when their
 * chunk loads (the epoch).
 * <p>
 * Leftovers after a blast (walls2, 2026-11-17, section 3): what was found in the code. A pilot wall block whose wall is
 * all gone stays a block (its record is empty, so a round can reset it), and the wall beside it kept everything that
 * leant on it: a corner's ARM (a short panel of the other wall reaching into this cell), and drywall pieces touching the
 * shared edge that hung on nothing else. Those stood in the air where the wall had been, drawn and solid. Now the core's
 * settle drops them (an arm goes with the wall it reached; a piece holds only on a stud, a plate, the floor or ceiling,
 * or more wall across an edge), for the blocks round the ones that changed only. The renderer draws only the level's own
 * current block entity (SoftWallRenderer), and a client never keeps an old wall's damage over a new one's (uid).
 * <p>
 * wallres (2026-11-25, the user: shot, reinforced, blown; a frame left after the sledge). Found: a hard breach took
 * every steel cell of a block but left its record saying steel, so the hole kept counting as reinforced (the support pass
 * skipped it, the sledge, blasts and a soft breach refused it, a new reinforcement saw steel there, and the reinforced
 * model of the steel still standing beside it was laid out as if the hole were steel: rails, rams and levers drawn over
 * nothing); a breach cleared only the parts its layout showed, so a stud slot or plate appeared whole in an empty block
 * when a neighbour changed its layout; and the old support rule let frame and drywall hold each other up in the air (a
 * top plate on cut studs, a stud held by its own drywall). Now an all-taken steel is no steel (SoftWallCore.Record
 * .dropSteelIfGone, also on load), a breach clears every part, and the core's anchoring pass (the user's rule) keeps
 * only what reaches the floor, the ceiling or steel through the frame. {@link #debug} is the diagnostics' line for a
 * block (server and client alike).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SoftWall {
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();
    /** a charge needs this much of its footprint held to go on, and keeps holding down to HOLD of that (a shot or two under it is not enough) */
    public static final double MIN_PAD = 0.5, MIN_CLUSTER = 0.6, HOLD = 0.6;

    private SoftWall() {
    }

    public static boolean is(BlockState s) {
        return s.getBlock() instanceof PilotDrywallBlock;
    }

    @Nullable
    public static PilotDrywallBlockEntity be(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PilotDrywallBlockEntity b ? b : null;
    }

    @Nullable
    public static SoftWallCore.Record record(BlockGetter level, BlockPos pos) {
        PilotDrywallBlockEntity b = be(level, pos);
        return b == null ? null : b.record();
    }

    // ---------------------------------------------------------------- the level as the core's cells

    private static final AtomicLong STAMP = new AtomicLong();

    /** moves whenever any pilot wall changes (either side): the shapes that read neighbours follow it */
    public static long stamp() {
        return STAMP.get();
    }

    static void bump() {
        STAMP.incrementAndGet();
    }

    static final class LevelCells implements SoftWallCore.Cells {
        final Level level;
        final boolean skipSteel;
        final BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        LevelCells(Level level, boolean skipSteel) {
            this.level = level;
            this.skipSteel = skipSteel;
        }

        @Override
        public SoftWallCore.Layout layout(int x, int y, int z) {
            BlockState s = level.getBlockState(mp.set(x, y, z));
            if (!is(s)) {
                return null;
            }
            if (skipSteel) {
                SoftWallCore.Record r = SoftWall.record(level, mp);
                if (r != null && r.steel != 0) {
                    return null;
                }
            }
            return PilotDrywallBlock.layout(s);
        }

        @Override
        public SoftWallCore.Layout structure(int x, int y, int z) {
            BlockState s = level.getBlockState(mp.set(x, y, z));
            if (is(s)) {
                return PilotDrywallBlock.layout(s);
            }
            BlockState h = housed(level, mp, s);      // 블랙 미러의 창이 지나는 칸: 원래 벽의 자리로 셈 (피해는 받지 않음: layout은 null)
            return h == null ? null : PilotDrywallBlock.layout(h);
        }

        @Override
        public SoftWallCore.Record record(int x, int y, int z) {
            SoftWallCore.Record r = SoftWall.record(level, mp.set(x, y, z));
            if (r == null) {
                r = new SoftWallCore.Record();     // (a block entity not there yet: a throwaway, nothing kept)
                if (housed(level, mp, level.getBlockState(mp)) != null) {
                    r.steel = 1;                   // 거울 칸은 강철 칸처럼 붙잡아 줌: 이어진 벽이 떨어지지 않음 (버리는 기록)
                }
            }
            return r;
        }

        @Override
        public void changed(int x, int y, int z) {
            PilotDrywallBlockEntity b = be(level, mp.set(x, y, z));
            if (b != null) {
                b.touched();
            }
            bump();
        }

        @Override
        public void saved(int x, int y, int z) {
            PilotDrywallBlockEntity b = be(level, mp.set(x, y, z));
            if (b != null) {
                b.setChanged();          // hit points only: kept with the chunk, nothing to send or redraw
            }
        }

        @Override
        public boolean solid(int x, int y, int z) {
            BlockState s = level.getBlockState(mp.set(x, y, z));
            return !s.isAir() && !is(s) && !s.getCollisionShape(level, mp).isEmpty();
        }
    }

    public static SoftWallCore.Cells cells(Level level) {
        return new LevelCells(level, false);
    }

    // ---------------------------------------------------------------- 블랙 미러의 창이 지나는 칸 (siege/BlackMirror)

    /**
     * 블랙 미러가 서 있는 칸이 원래 시범 벽이었으면 그 벽의 상태, 아니면 null. 서버·클라이언트 공용
     * (거울 칸의 블록 엔티티가 원래 벽을 들고 있음). 이웃 시범 벽은 이 칸을 벽으로 계속 이어 본다.
     */
    @Nullable
    public static BlockState housed(BlockGetter level, BlockPos pos) {
        return housed(level, pos, level.getBlockState(pos));
    }

    @Nullable
    static BlockState housed(BlockGetter level, BlockPos pos, BlockState s) {
        return s.getBlock() instanceof BlackMirrorBlock && level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity m && is(m.host()) ? m.host() : null;
    }

    /** 떠 둔 기록(없으면 온전한 벽)대로 그 벽에 남아 있는 모양: 거울 칸이 창을 뚫기 전의 얇은 벽 (BlackMirrorBlockEntity) */
    public static VoxelShape hostShape(BlockState host, SoftWallCore.Record r) {
        return toShape(SoftWallCore.boxes(PilotDrywallBlock.layout(host), r, null, 0, 0, 0, 0));
    }

    /** 블랙 미러를 달기 직전 이 시범 벽의 기록을 떠 둠 (SoftWallCore.snapshot). 시범 벽이 아니면 null */
    @Nullable
    public static byte[] snapshot(BlockGetter level, BlockPos pos) {
        PilotDrywallBlockEntity b = is(level.getBlockState(pos)) ? be(level, pos) : null;
        return b == null ? null : SoftWallCore.snapshot(b.record(), b.epoch);
    }

    /**
     * 블랙 미러가 있던 칸을 시범 벽으로 돌려놓음 (파괴, 다른 칸이 덮어써짐, 라운드 시작). 방향은 그대로, 연결은 지금 이웃에
     * 맞추고, 기록은 떠 둔 것(snap: 지난 라운드 것이거나 없으면 온전한 벽)을 넣는다. 그사이 이웃이 없어져 새로 드러난
     * 부분은 빈 채로 두고(exposeAbsent), 틱 끝에 주변과 함께 정리한다.
     */
    public static void restore(ServerLevel level, BlockPos pos, BlockState was, @Nullable byte[] snap) {
        if (!(was.getBlock() instanceof PilotDrywallBlock block)) {
            return;
        }
        level.setBlock(pos, block.connected(was, level, pos), 3);
        BlockState now = level.getBlockState(pos);
        PilotDrywallBlockEntity b = is(now) ? be(level, pos) : null;
        if (b == null) {
            return;
        }
        int epoch = epochData(level).epoch;
        SoftWallCore.Record r = SoftWallCore.fromSnapshot(snap, epoch);
        SoftWallCore.exposeAbsent(PilotDrywallBlock.layout(was), PilotDrywallBlock.layout(now), r);
        b.epoch = epoch;
        b.replace(r);
        loaded(b);      // 바로 등록: 같은 틱에 이어지는 roundStart가 이 벽도 온전하게 만듦 (onLoad는 다음 틱에야 옴)
        SETTLE.computeIfAbsent(level.dimension(), k -> new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet()).add(pos.asLong());
        bump();
    }

    // ---------------------------------------------------------------- shapes

    private static final Map<Integer, VoxelShape> INTACT = new ConcurrentHashMap<>();
    private static volatile java.lang.reflect.Constructor<?> cube;
    private static volatile boolean noCube;

    /** the boxes as one shape: 16 x 16 x 16 voxels straight into a cube shape (Shapes.or of the boxes if that cannot be made) */
    static VoxelShape toShape(List<int[]> boxes) {
        if (boxes.isEmpty()) {
            return Shapes.empty();
        }
        if (!noCube) {
            try {
                if (cube == null) {
                    var made = CubeVoxelShape.class.getDeclaredConstructor(DiscreteVoxelShape.class);
                    made.setAccessible(true);
                    cube = made;           // 다른 스레드가 준비 덜 된 것을 쓰지 않게 다 된 뒤에 넣음
                }
                BitSetDiscreteVoxelShape d = new BitSetDiscreteVoxelShape(16, 16, 16);
                for (int[] b : boxes) {
                    for (int x = b[SoftWallCore.BX0]; x < b[SoftWallCore.BX1]; x++) {
                        for (int y = b[SoftWallCore.BY0]; y < b[SoftWallCore.BY1]; y++) {
                            for (int z = b[SoftWallCore.BZ0]; z < b[SoftWallCore.BZ1]; z++) {
                                d.fill(x, y, z);
                            }
                        }
                    }
                }
                return (VoxelShape) cube.newInstance(d);
            } catch (ReflectiveOperationException | RuntimeException e) {
                noCube = true;
                LOG.warn("m6s pilot soft wall: no direct voxel shape ({}), building it box by box", e.toString());
            }
        }
        VoxelShape s = Shapes.empty();
        for (int[] b : boxes) {
            s = Shapes.joinUnoptimized(s, Shapes.box(b[0] / 16.0, b[1] / 16.0, b[2] / 16.0, b[3] / 16.0, b[4] / 16.0, b[5] / 16.0),
                    net.minecraft.world.phys.shapes.BooleanOp.OR);
        }
        return s.optimize();
    }

    /** 칸 채움을 그대로 모양으로 만듦. 만들 수 없으면 null (SoftFloor) */
    @Nullable
    static VoxelShape voxels(DiscreteVoxelShape d) {
        toShape(List.of(new int[]{0, 0, 0, 1, 1, 1}));      // 생성자를 찾아 둠
        try {
            return noCube ? null : (VoxelShape) cube.newInstance(d);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static VoxelShape intact(SoftWallCore.Layout L) {
        return INTACT.computeIfAbsent(L.key(), k -> toShape(SoftWallCore.boxes(L, new SoftWallCore.Record(), null, 0, 0, 0, 0)));
    }

    /** what is left of it, exactly: the outline, the view, a player's collision */
    public static VoxelShape shape(BlockState s, BlockGetter level, BlockPos pos) {
        SoftWallCore.Layout L = PilotDrywallBlock.layout(s);
        PilotDrywallBlockEntity b = be(level, pos);
        if (b == null) {
            return intact(L);
        }
        return b.exactShape(L, () -> toShape(SoftWallCore.boxes(L, b.record(), null, 0, 0, 0, 0)));
    }

    /**
     * What a body meets: a player (or a trace with no entity) the exact shape; any other entity the shape with the gaps
     * it cannot fit through shut (SoftWallCore.boxes' closing, by its width), so a grenade, a drone or a thrown item that
     * moves by a point ray (LRTactical's throwables, Superb Warfare's projectiles clip with COLLIDER) or by its box never
     * slips through a bullet hole smaller than itself.
     */
    public static VoxelShape collision(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Entity e = ctx instanceof EntityCollisionContext ec ? ec.getEntity() : null;
        if (e == null || e instanceof Player) {
            return shape(s, level, pos);
        }
        int cells = (int) Math.ceil(e.getBbWidth() * SoftWallCore.G - 1e-6);
        int h = Math.min(4, (cells - 1 + 1) / 2);
        PilotDrywallBlockEntity b = be(level, pos);
        if (h <= 0 || b == null || b.getLevel() == null) {
            return shape(s, level, pos);
        }
        SoftWallCore.Layout L = PilotDrywallBlock.layout(s);
        Level lv = b.getLevel();
        return b.closedShape(L, h, stamp(), () -> toShape(SoftWallCore.boxes(L, b.record(), cells(lv), pos.getX(), pos.getY(), pos.getZ(), h)));
    }

    // ---------------------------------------------------------------- changes: one update a tick per block

    /** per level: position -> the uid of the wall whose change is waiting to be sent */
    private static final Map<ResourceKey<Level>, it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap> DIRTY = new HashMap<>();

    static void dirty(Level level, BlockPos pos, long uid) {
        DIRTY.computeIfAbsent(level.dimension(), k -> new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap()).put(pos.asLong(), uid);
    }

    /** per level: the wall blocks to settle at the end of the tick (a layout change, a wall block beside taken away) */
    private static final Map<ResourceKey<Level>, it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet> SETTLE = new HashMap<>();

    /**
     * wallres2 (2026-11-26): a block's layout changed (PilotDrywallBlock.onPlace): what the new layout shows that the
     * old did not comes in gone, and it settles at the end of the tick (once, with every other one of this tick).
     */
    static void layoutChanged(Level level, BlockPos pos, SoftWallCore.Layout was, SoftWallCore.Layout now) {
        PilotDrywallBlockEntity b = be(level, pos);
        if (b != null) {
            SoftWallCore.exposeAbsent(was, now, b.record());
        }
        SETTLE.computeIfAbsent(level.dimension(), k -> new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet()).add(pos.asLong());
    }

    /** a pilot wall block taken away (mined, replaced): the blocks round it settle at the end of the tick */
    static void removed(Level level, BlockPos pos) {
        it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet s = SETTLE.computeIfAbsent(level.dimension(), k -> new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet());
        for (Direction d : Direction.values()) {
            s.add(pos.relative(d).asLong());
        }
        bump();
    }

    /**
     * A mark on the pilot wall at `at` (TACZ's bullet hole, mixin/BulletHoleMixin) has nothing of the wall under it any
     * more: no box of what is left of the block (the very boxes drawn, client side) within 0.1 block. False for any other
     * block (its own rules) and when the block entity is not known yet.
     */
    public static boolean decalGone(Level level, BlockPos pos, Vec3 at) {
        BlockState s = level.getBlockState(pos);
        PilotDrywallBlockEntity b = is(s) ? be(level, pos) : null;
        if (b == null) {
            return false;
        }
        return !SoftWallCore.decalHeld(b.drawn(PilotDrywallBlock.layout(s)), (at.x - pos.getX()) * SoftWallCore.G, (at.y - pos.getY()) * SoftWallCore.G,
                (at.z - pos.getZ()) * SoftWallCore.G);
    }

    /**
     * wallres3 (2026-11-26): a pilot wall put down into this vacant pilot cell. Vanilla's BlockItem.placeBlock would set the
     * same block (Level.setBlock: no change, false, the placement FAILS; or only its axis changes and the old block entity
     * stays with its empty record: an invisible wall), so PilotWallItem sets the state and then makes the record whole here:
     * a fresh wall, as if put into air. Both sides (the client's guess shows at once; the server's copy follows).
     */
    public static void freshen(Level level, BlockPos pos) {
        PilotDrywallBlockEntity b = be(level, pos);
        if (b != null) {
            b.fresh(level instanceof ServerLevel sl ? epochData(sl).epoch : 0);
        }
    }

    /**
     * What putting the block of `ctx`'s item down would do here (the diagnostics: /m6s_wall_debug look), as vanilla's
     * BlockItem.place decides it: the cell it goes to, and replace / reset / refused and why.
     */
    public static String placeVerdict(net.minecraft.world.item.context.BlockPlaceContext ctx) {
        net.minecraft.world.item.ItemStack stack = ctx.getItemInHand();
        Player p = ctx.getPlayer();
        if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem bi)) {
            return "placing: no block in the main hand";
        }
        if (p != null && !p.mayBuild()) {
            return "placing: refused: this player may not build (adventure mode: vanilla never places blocks)";
        }
        BlockPos to = ctx.getClickedPos();
        BlockState there = ctx.getLevel().getBlockState(to);
        String where = "placing " + net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem()) + " goes to " + to.toShortString() + ": ";
        if (!ctx.canPlace()) {
            if (is(there)) {
                PilotDrywallBlockEntity b = be(ctx.getLevel(), to);
                return where + "refused: " + (b == null ? "pilot wall with no block entity" : b.record().steel != 0 ? "its steel is still there"
                        : "pieces of the wall left (" + SoftWallCore.boxes(PilotDrywallBlock.layout(there), b.record(), null, 0, 0, 0, 0).size() + " boxes)");
            }
            return where + "refused: " + net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(there.getBlock()) + " is there and is not replaceable";
        }
        if (is(there)) {
            return where + (bi.getBlock() == there.getBlock() ? "same block into the vacant pilot cell: reset to an intact wall" : "replaces the vacant pilot cell (its record dropped)");
        }
        return where + (there.isAir() ? "into air" : "replaces " + net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(there.getBlock()));
    }

    /** nothing of the wall left in this block: anything may be put in its place, gadgets treat it as open (SoftWallCore.vacant) */
    public static boolean vacant(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        PilotDrywallBlockEntity b = is(s) ? be(level, pos) : null;
        return b != null && SoftWallCore.vacant(PilotDrywallBlock.layout(s), b.record());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || DIRTY.isEmpty() && SETTLE.isEmpty()) {
            return;
        }
        for (Map.Entry<ResourceKey<Level>, it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet> e : SETTLE.entrySet()) {
            ServerLevel level = event.getServer().getLevel(e.getKey());
            if (level == null) {
                continue;
            }
            List<int[]> seeds = new java.util.ArrayList<>();
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (long l : e.getValue()) {
                mp.set(l);
                if (level.isLoaded(mp) && is(level.getBlockState(mp))) {
                    seeds.add(new int[]{mp.getX(), mp.getY(), mp.getZ()});
                }
            }
            if (!seeds.isEmpty()) {
                SoftWallCore.settleAt(cells(level), seeds);
                bump();
            }
        }
        SETTLE.clear();
        for (Map.Entry<ResourceKey<Level>, it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap> e : DIRTY.entrySet()) {
            ServerLevel level = event.getServer().getLevel(e.getKey());
            if (level == null) {
                continue;
            }
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (it.unimi.dsi.fastutil.longs.Long2LongMap.Entry d : e.getValue().long2LongEntrySet()) {
                mp.set(d.getLongKey());
                if (!level.isLoaded(mp)) {
                    continue;
                }
                BlockState s = level.getBlockState(mp);
                PilotDrywallBlockEntity b = be(level, mp);
                // the same wall the change was queued for, still there: a removed one, or a new one put down since, gets nothing of it
                if (is(s) && b != null && !b.isRemoved() && b.uid() == d.getLongValue()) {
                    level.sendBlockUpdated(mp.immutable(), s, s, Block.UPDATE_CLIENTS);
                }
            }
        }
        DIRTY.clear();
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        DIRTY.clear();
        SETTLE.clear();
        LOADED.clear();
        UNKNOWN.clear();
    }

    // ---------------------------------------------------------------- rounds: the epoch

    static final class Epoch extends SavedData {
        int epoch;

        static Epoch load(CompoundTag tag) {
            Epoch e = new Epoch();
            e.epoch = tag.getInt("epoch");
            return e;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putInt("epoch", epoch);
            return tag;
        }
    }

    private static Epoch epochData(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Epoch::load, Epoch::new, M6S.MODID + "_softwall");
    }

    /** the pilot walls' block entities loaded now, per level (server) */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LOADED = new HashMap<>();

    static void loaded(PilotDrywallBlockEntity b) {
        if (!(b.getLevel() instanceof ServerLevel level)) {
            return;
        }
        LOADED.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(b.getBlockPos().immutable());
        if (b.migrated) {          // read from the 16 x 16 schema (nothing mended): saved again in zones
            b.migrated = false;
            b.setChanged();
        }
        int now = epochData(level).epoch;
        if (b.epoch != now) {      // its record is of an earlier round: whole again (a chunk that was not loaded at the reset)
            boolean was = b.record().damaged();
            if (was) {
                b.record().reset();
            }
            b.epoch = now;
            b.setChanged();
            if (was) {
                b.touched();           // 이미 이 칸을 받은 접속자에게도 알림
            }
        }
    }

    static void unloaded(PilotDrywallBlockEntity b) {
        if (b.getLevel() != null) {
            Set<BlockPos> s = LOADED.get(b.getLevel().dimension());
            if (s != null) {
                s.remove(b.getBlockPos());
            }
        }
    }

    /** a round begins (match/Rounds): every pilot wall whole again, its damage and its round's steel gone (the map's own steel stays) */
    public static void roundStart(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            Epoch e = epochData(level);
            e.epoch++;
            e.setDirty();
            Set<BlockPos> s = LOADED.get(level.dimension());
            if (s == null) {
                continue;
            }
            for (BlockPos p : List.copyOf(s)) {
                PilotDrywallBlockEntity b = be(level, p);
                if (b != null) {
                    b.record().reset();
                    b.epoch = e.epoch;
                    b.touched();
                }
            }
        }
        bump();
    }

    /** an operator's reset (creative, sneaking, empty hand): every pilot wall block joined to this one, whole */
    public static int resetConnected(ServerLevel level, BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(start.immutable());
        seen.add(start.immutable());
        int n = 0;
        while (!todo.isEmpty() && n < 1024) {
            BlockPos p = todo.poll();
            PilotDrywallBlockEntity b = be(level, p);
            if (b == null) {
                continue;
            }
            b.record().reset();
            b.touched();
            n++;
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                if (seen.add(q) && is(level.getBlockState(q))) {
                    todo.add(q);
                }
            }
        }
        bump();
        return n;
    }

    /** what a block's record holds, for the operator (creative, empty hand): message.m6s.softwall.info */
    public static net.minecraft.network.chat.Component describe(ServerLevel level, BlockPos pos) {
        PilotDrywallBlockEntity b = be(level, pos);
        if (b == null) {
            return net.minecraft.network.chat.Component.literal("pilot_drywall: -");
        }
        SoftWallCore.Record r = b.record();
        SoftWallCore.Layout L = PilotDrywallBlock.layout(level.getBlockState(pos));
        int front = 0, back = 0, cut = 0, boxes = SoftWallCore.boxes(L, r, null, 0, 0, 0, 0).size();
        for (int i = 0; i < SoftWallCore.ZONES; i++) {
            front += r.zoneHp(0, 0, i % SoftWallCore.Z, i / SoftWallCore.Z) <= 0 ? 1 : 0;
            back += r.zoneHp(0, 1, i % SoftWallCore.Z, i / SoftWallCore.Z) <= 0 ? 1 : 0;
        }
        for (int s = 0; s < SoftWallCore.SLOTS; s++) {
            for (int g = 0; g < SoftWallCore.SEG; g++) {
                cut += L.stud(0, s) >= 0 && r.studSegHp(0, s, g) <= 0 ? 1 : 0;
            }
        }
        return net.minecraft.network.chat.Component.translatable("message.m6s.softwall.info", pos.toShortString(), L.axis == 0 ? "x" : "z",
                front, back, cut, r.steel == 0 ? "-" : r.steel == 1 ? "n-low" : "n-high", boxes, r.version, b.epoch, SoftWallCore.pack(r).length);
    }

    // ---------------------------------------------------------------- bullets

    private static final Set<String> UNKNOWN = ConcurrentHashMap.newKeySet();

    static SoftWallCore.Bullet profile(Breakables.BulletWall w) {
        boolean[] known = new boolean[1];
        SoftWallCore.Bullet b = SoftWallProfiles.of(w.gun(), w.ammo(), w.pellets(), known);
        if (!known[0] && UNKNOWN.add(String.valueOf(w.ammo()))) {
            LOG.info("m6s pilot soft wall: ammo {} (gun {}) has no profile, using {}", w.ammo(), w.gun(), b.name);
        }
        var id = w.gun() == null ? null : net.minecraft.resources.ResourceLocation.tryParse(w.gun());
        String type = id == null ? "" : com.tacz.guns.api.TimelessAPI.getCommonGunIndex(id).map(i -> i.getType()).orElse("");
        return SoftWallProfiles.wallHit(b, type, w.gun());
    }

    /**
     * One pilot wall block as this side has it (wallres, 2026-11-25; the server's /m6s_wall_debug and the client's
     * /m6s_wall_client print the same fields, so the two can be laid side by side): its layout; its block entity (uid,
     * round epoch, the record's versions: a client whose ver/uid differ from the server's has a stale copy); the steel
     * (side, cells left of 256: "steel" with 0 cells was a hard-breached hole that still counted as steel before the
     * fix); what of panel 0 is left (front/back zones, crack marks, stud and plate segments); the boxes drawn and the
     * collision's pieces (the same boxes: one empty and the other not is a fault: MISMATCH); and what the anchoring rule
     * says: frame segments that reach an anchor, and pieces that reach none (loose: 0 after every settle).
     */
    public static String debug(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!is(s)) {
            return "not a pilot wall";
        }
        PilotDrywallBlockEntity b = be(level, pos);
        SoftWallCore.Layout L = PilotDrywallBlock.layout(s);
        String lay = String.format(java.util.Locale.ROOT, "axis=%s lo=%b hi=%b armLo=%b armHi=%b down=%b up=%b", L.axis == 0 ? "x" : "z", L.lo, L.hi, L.armLo,
                L.armHi, L.down, L.up);
        if (b == null) {
            return lay + " be=NONE (drawn: nothing; outline and collision: the INTACT wall shape)";
        }
        SoftWallCore.Record r = b.record();
        int front = 0, back = 0, studs = 0, studsAll = 0, plates = 0, platesAll = 0, steelCells = 0;
        for (int i = 0; i < SoftWallCore.ZONES; i++) {
            int zu = i % SoftWallCore.Z;
            if (zu < L.u0(0) / SoftWallCore.ZS || zu >= L.u1(0) / SoftWallCore.ZS) {
                continue;
            }
            front += r.zoneHp(0, 0, zu, i / SoftWallCore.Z) > 0 ? 1 : 0;
            back += r.zoneHp(0, 1, zu, i / SoftWallCore.Z) > 0 ? 1 : 0;
        }
        for (int sl = 0; sl < SoftWallCore.SLOTS; sl++) {
            if (L.stud(0, sl) < 0) {
                continue;
            }
            for (int g = L.studV0() / SoftWallCore.SEGC; g < (L.studV1() + SoftWallCore.SEGC - 1) / SoftWallCore.SEGC; g++) {
                studsAll++;
                studs += r.studSegHp(0, sl, g) > 0 ? 1 : 0;
            }
        }
        for (int k = 0; k < 2; k++) {
            if (!L.plate(k)) {
                continue;
            }
            for (int g = L.u0(0) / SoftWallCore.PSEGC; g < (L.u1(0) + SoftWallCore.PSEGC - 1) / SoftWallCore.PSEGC; g++) {
                platesAll++;
                plates += r.plateSegHp(0, k, g) > 0 ? 1 : 0;
            }
        }
        for (int v = 0; v < SoftWallCore.G; v++) {
            for (int u = 0; u < SoftWallCore.G; u++) {
                steelCells += r.steelAt(u, v) ? 1 : 0;
            }
        }
        SoftWallCore.Cells cells = new LevelCells(level, false);
        int drawn = SoftWallCore.boxes(L, r, null, 0, 0, 0, 0).size(), cracks = SoftWallCore.cracks(L, r).size();
        int collision = shape(s, level, pos).toAabbs().size();
        return lay + String.format(java.util.Locale.ROOT,
                " | be uid=%016x removed=%b epoch=%d ver=%d shape=%d look=%d | steel=%s cells=%d/256 | empty=%b front=%d back=%d of %d zones, cracks=%d,"
                        + " studs %d/%d, plates %d/%d | drawn boxes=%d collision pieces=%d%s | anchored frame=%d loose=%d | replaceable=%s",
                b.uid(), b.isRemoved(), b.epoch, r.version, r.shapeVersion, r.lookVersion, r.steel == 0 ? "none" : r.steel == 1 ? "n-low" : "n-high",
                steelCells, SoftWallCore.empty(L, r), front, back, (L.u1(0) - L.u0(0)) / SoftWallCore.ZS * SoftWallCore.Z, cracks, studs, studsAll, plates,
                platesAll, drawn, collision, (drawn == 0) != (collision == 0) ? " MISMATCH" : "",
                SoftWallCore.anchored(cells, pos.getX(), pos.getY(), pos.getZ()), SoftWallCore.loose(cells, pos.getX(), pos.getY(), pos.getZ()),
                SoftWallCore.vacant(L, r) ? "true (nothing of the wall left: any block may go here)"
                        : r.steel != 0 ? "false (its steel is still there)" : "false (pieces of the wall left: still a wall)");
    }

    /**
     * The pilot wall cells between two of bulletPass's sample points, in order, each handled once a tick with the bullet's
     * whole step (from, from + motion): true when the bullet stopped in one (bulletPass returns).
     */
    public static boolean between(ServerLevel level, Vec3 a, Vec3 b, Vec3 from, Vec3 motion, Breakables.BulletWall w) {
        Vec3 to = from.add(motion);
        Boolean stop = BlockGetter.traverseBlocks(a, b, w, (bw, p) -> {
            if (!is(level.getBlockState(p)) || !bw.softSeen.add(p.asLong())) {
                return null;
            }
            return bulletCell(level, p.immutable(), from, to, bw) ? Boolean.TRUE : null;
        }, bw -> null);
        return stop != null && stop;
    }

    /** one pilot wall block on a bullet's step: its contacts on the wall as it was, then their damage; true if it stopped here */
    static boolean bulletCell(ServerLevel level, BlockPos pos, Vec3 from, Vec3 to, Breakables.BulletWall w) {
        PilotDrywallBlockEntity b = be(level, pos);
        if (b == null) {
            return false;
        }
        if (w.soft == null) {
            w.soft = profile(w);
        }
        if (w.softEnergy < 0) {
            w.softEnergy = w.soft.pen;
            w.softFactor = w.factor;
        }
        // the old walls it crossed since (their 0.5 a wall) take the same share of its energy; the pilot's own resistance is its energy
        double e = w.softEnergy * (w.softFactor > 1e-6 ? w.factor / w.softFactor : 1);
        BlockState s = level.getBlockState(pos);
        SoftWallCore.Layout L = PilotDrywallBlock.layout(s);
        double[] f = {from.x - pos.getX(), from.y - pos.getY(), from.z - pos.getZ()}, t = {to.x - pos.getX(), to.y - pos.getY(), to.z - pos.getZ()};
        SoftWallCore.Shot shot = SoftWallCore.shoot(L, b.record(), f, t, e);
        if (shot.hits.isEmpty()) {
            if (w.soft.edges) {         // a pellet through a hole its shell just opened: it still chews the hole's edge
                SoftWallCore.applyBullet(cells(level), pos.getX(), pos.getY(), pos.getZ(), shot, w.soft, false);
            }
            return false;
        }
        SoftWallCore.Contact first = shot.hits.get(0), last = shot.hits.get(shot.hits.size() - 1);
        boolean skip = first.t0 < 1e-6 && w.softLastPos == pos.asLong() && w.softLastKey == first.key();
        int before = com.portvalkyrie.m6s.siege.WallDebug.on() ? b.record().shapeVersion : 0;
        SoftWallCore.applyBullet(cells(level), pos.getX(), pos.getY(), pos.getZ(), shot, w.soft, skip);
        if (com.portvalkyrie.m6s.siege.WallDebug.on()) {
            com.portvalkyrie.m6s.siege.WallDebug.row(level, com.portvalkyrie.m6s.siege.WallDebug.bullet(w) + String.format(java.util.Locale.ROOT,
                    " pilot profile=%s energy %.1f -> %.1f contacts=%d stopped=%s zones/segments went=%b block=m6s:pilot_drywall at %s",
                    w.soft.name, e, shot.energy, shot.hits.size(), shot.stopped ? new String[]{"surface", "stud", "plate", "steel"}[shot.stopIn.mat] : "no",
                    b.record().shapeVersion != before, pos.toShortString()));
        }
        w.softLastPos = pos.asLong();
        w.softLastKey = !shot.stopped && last.t1 > 1 - 1e-6 ? last.key() : Long.MIN_VALUE;
        effects(level, pos, s, shot, from, to);
        w.factor = (float) (e > 1e-9 ? w.factor * Math.max(0, shot.energy) / e : 0);
        w.softEnergy = shot.energy;
        w.softFactor = w.factor;
        if (!shot.stopped) {
            return false;
        }
        SoftWallCore.Contact c = shot.stopIn;
        w.softStopPos = pos.asLong();
        w.softStopTick = level.getGameTime();
        w.softStopAt = from.add(to.subtract(from).scale(c.t0));
        w.softStopFace = dir(c.faceAxis, c.faceSign);
        return true;
    }

    /** the chips where a bullet went in and out of the drywall, the wood it hit, sparks off steel; the drywall's hit sound where it went in */
    private static void effects(ServerLevel level, BlockPos pos, BlockState s, SoftWallCore.Shot shot, Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from);
        boolean sounded = false;
        for (SoftWallCore.Contact c : shot.hits) {
            Vec3 at = from.add(d.scale(c.t0));
            BlockState look = c.mat == SoftWallCore.MAT_SURF ? s : c.mat == SoftWallCore.MAT_STEEL ? Blocks.IRON_BLOCK.defaultBlockState()
                    : Blocks.STRIPPED_BIRCH_LOG.defaultBlockState();
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, look), at.x, at.y, at.z, c.mat == SoftWallCore.MAT_SURF ? 4 : 3,
                    0.02, 0.02, 0.02, 0.04);
            if (c.mat == SoftWallCore.MAT_STEEL) {
                level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 3, 0.02, 0.02, 0.02, 0.15);
            }
            if (!sounded) {
                sounded = true;
                level.playSound(null, at.x, at.y, at.z, look.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.5f, 1.1f);
            }
        }
    }

    static Direction dir(int axis, int sign) {
        return switch (axis) {
            case 0 -> sign > 0 ? Direction.EAST : Direction.WEST;
            case 1 -> sign > 0 ? Direction.UP : Direction.DOWN;
            default -> sign > 0 ? Direction.SOUTH : Direction.NORTH;
        };
    }

    /**
     * What TACZ's block trace (BlockRayTraceMixin) gets for a pilot wall cell: a normal round the point it stopped at this
     * tick in this cell (bulletPass worked it out a moment before, on the same step), else nothing (it flies on through
     * the holes and whatever it paid for); an explosive round, Ash's and any other trace the first material it meets.
     */
    @Nullable
    public static BlockHitResult traceHit(Level level, Vec3 from, Vec3 to, BlockPos pos, BlockState s, @Nullable Entity e, boolean ash, boolean explosive) {
        if (!ash && !explosive && e instanceof BulletFlags f && f.m6s$wall() != null) {
            Breakables.BulletWall w = f.m6s$wall();
            if (w.softStopPos == pos.asLong() && w.softStopTick == level.getGameTime() && w.softStopAt != null) {
                return new BlockHitResult(w.softStopAt, w.softStopFace, pos.immutable(), false);
            }
            return null;
        }
        return firstContact(level, pos, s, from, to);
    }

    /** the first material of the wall in this cell on from -> to, or null (through its holes) */
    @Nullable
    public static BlockHitResult firstContact(BlockGetter level, BlockPos pos, BlockState s, Vec3 from, Vec3 to) {
        SoftWallCore.Record r = record(level, pos);
        List<SoftWallCore.Contact> cs = SoftWallCore.trace(PilotDrywallBlock.layout(s), r == null ? new SoftWallCore.Record() : r,
                new double[]{from.x - pos.getX(), from.y - pos.getY(), from.z - pos.getZ()}, new double[]{to.x - pos.getX(), to.y - pos.getY(), to.z - pos.getZ()});
        if (cs.isEmpty()) {
            return null;
        }
        SoftWallCore.Contact c = cs.get(0);
        return new BlockHitResult(from.add(to.subtract(from).scale(c.t0)), dir(c.faceAxis, c.faceSign), pos.immutable(), false);
    }

    // ---------------------------------------------------------------- blasts, the sledge, melee, charges

    /** an explosion (Breakables.blast, with its wall-opening radius): its sphere on every pilot wall it reaches; never one with steel */
    public static void blast(ServerLevel level, Vec3 c, float radius) {
        if (radius <= 0) {
            return;
        }
        SoftWallCore.sphere(new LevelCells(level, true), c.x, c.y, c.z, SoftWallProfiles.explosion(radius));
    }

    /**
     * A sledge's head at `at`: one hit opens a way through for a crouching body (SoftWallProfiles.sledge: from the wall's
     * foot to 1.5 above it at least, 0.84 across, the studs in it cut, the bottom plate left as a 1/16 sill), over the blocks
     * it reaches; false (nothing) on a wall with steel.
     */
    public static boolean sledge(ServerLevel level, BlockPos pos, Vec3 at) {
        if (reinforced(level, pos)) {
            return false;
        }
        int axis = PilotDrywallBlock.axis(level.getBlockState(pos));
        int n = SoftWallProfiles.sledge(new LevelCells(level, true), axis, axis == 0 ? pos.getZ() : pos.getX(), axis == 0 ? at.x : at.z, at.y, pos.getY());
        if (n > 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(pos)), at.x, at.y, at.z, 30, 0.25, 0.25, 0.25, 0.12);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.STRIPPED_BIRCH_LOG.defaultBlockState()), at.x, at.y, at.z, 10, 0.2, 0.25, 0.2, 0.1);
        }
        return true;
    }

    /** a knife, a fist or a gun's bash at `at`: a small hole in the surface it hit */
    public static void melee(ServerLevel level, Vec3 at) {
        if (SoftWallCore.sphere(new LevelCells(level, false), at.x, at.y, at.z, SoftWallProfiles.MELEE) > 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.WHITE_CONCRETE_POWDER.defaultBlockState()), at.x, at.y, at.z, 10, 0.08, 0.08, 0.08, 0.06);
        }
    }

    /** a breach charge's box (or Breakables.destroy): all of this block's wall goes, the steel only with steel (the hard breach) */
    public static boolean breach(ServerLevel level, BlockPos pos, boolean steel, boolean quiet) {
        PilotDrywallBlockEntity b = be(level, pos);
        // cleared, then what leant on it settled round it (a corner's arm, pieces across its edges), each block told once
        if (b == null || !SoftWallCore.clear(cells(level), pos.getX(), pos.getY(), pos.getZ(), steel)) {
            return false;
        }
        bump();
        Breakables.breakEffect(level, pos, level.getBlockState(pos), true);
        if (!quiet) {
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
        }
        return true;
    }

    /**
     * 접착 폭약·하드 브리칭(써마이트)용 비격자 시즈식 벽 개구부.
     * 설치 중심(at) 기준으로 서서 통과하는 개구부를 열고, 써마이트는 철판을 프레임 크기대로 절단 + 석고는 더 넓게 뜯음.
     */
    public static boolean breachCharge(ServerLevel level, BlockPos anchor, Vec3 at, Direction face, boolean steel, boolean quiet) {
        BlockState s = level.getBlockState(anchor);
        if (!is(s)) {
            return false;
        }
        int axis = PilotDrywallBlock.axis(s);
        int nb = axis == 0 ? anchor.getZ() : anchor.getX();
        double u = axis == 0 ? at.x : at.z;
        int bu = (int) Math.floor(u);
        int foot = anchor.getY();
        SoftWallCore.Cells w = new LevelCells(level, !steel);      // 하드 브리칭은 철판 칸도 봐야 자를 수 있음
        for (int i = 0; i < 64; i++) {
            SoftWallCore.Layout below = w.layout(axis == 0 ? bu : nb, foot - 1, axis == 0 ? nb : bu);
            if (below == null || below.axis != axis) {
                break;
            }
            foot--;
        }
        double halfU = steel ? 0.95 : 0.875;
        double ya = at.y - foot <= 1.85 ? foot : at.y - (steel ? 1.1 : 1.0);
        double yb = at.y - foot <= 1.85 ? Math.max(at.y + (steel ? 1.05 : 0.95), foot + (steel ? 2.25 : 2.15)) : at.y + (steel ? 1.1 : 1.0);
        double corner = steel ? 0.12 : 0.28;
        int n = SoftWallCore.breachOpening(w, axis, nb, u - halfU, u + halfU, ya, yb, corner, steel, 0.25, foot);
        if (n <= 0) {
            return false;
        }
        bump();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), at.x, at.y, at.z, 36, 0.45, 0.55, 0.45, 0.15);
        if (!quiet) {
            level.playSound(null, at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
        }
        return true;
    }

    /** the Fuze's exit: a hole through both surfaces at the charge's middle (its cluster leaves by it) */
    public static void fuzeExit(ServerLevel level, BlockPos pos, Vec3 at, Direction face) {
        Direction.Axis a = face.getAxis();
        Vec3 mid = at.with(a, pos.get(a) + 0.5);
        SoftWallCore.sphere(new LevelCells(level, true), mid.x, mid.y, mid.z, SoftWallProfiles.FUZE_EXIT);
    }

    // ---------------------------------------------------------------- the faces (one answer for the model, the hits and the gadgets)

    /** 0: the face is the wall's n-low face, 1: its n-high face, -1: no face of the wall (an end, the top, a hole's side) */
    public static int side(BlockState s, Direction face) {
        if (!is(s)) {
            return -1;
        }
        Direction[] d = PilotDrywallBlock.dirs(PilotDrywallBlock.axis(s));
        return face == d[2] ? 0 : face == d[3] ? 1 : -1;
    }

    /** the wall's face looking toward `from` (the side a player stands on) */
    public static Direction toward(BlockState s, BlockPos pos, Vec3 from) {
        Direction[] d = PilotDrywallBlock.dirs(PilotDrywallBlock.axis(s));
        double at = PilotDrywallBlock.axis(s) == 0 ? from.z - pos.getZ() : from.x - pos.getX();
        return at < 0.5 ? d[2] : d[3];
    }

    public static boolean reinforced(BlockGetter level, BlockPos pos) {
        SoftWallCore.Record r = is(level.getBlockState(pos)) ? record(level, pos) : null;
        return r != null && r.steel != 0;
    }

    /** the steel of this pilot wall is on `face` */
    public static boolean steelOn(BlockGetter level, BlockPos pos, Direction face) {
        BlockState s = level.getBlockState(pos);
        SoftWallCore.Record r = is(s) ? record(level, pos) : null;
        int side = side(s, face);
        return r != null && side >= 0 && r.steel == side + 1;
    }

    /** where the outer face on that side is (blocks, along the face's axis) */
    private static double facePlane(BlockGetter level, BlockPos pos, int side) {
        SoftWallCore.Record r = record(level, pos);
        Direction.Axis a = PilotDrywallBlock.axis(level.getBlockState(pos)) == 0 ? Direction.Axis.Z : Direction.Axis.X;
        return pos.get(a) + SoftWallCore.faceN(r == null ? new SoftWallCore.Record() : r, side);
    }

    /** 칸의 `face` 쪽 면에서 벽의 바깥 면(강철이 그쪽이면 강철 면)까지 들어간 깊이(블록). 벽 면이 아니면 -1 */
    public static double inset(BlockGetter level, BlockPos pos, Direction face) {
        int side = side(level.getBlockState(pos), face);
        if (side < 0) {
            return -1;
        }
        SoftWallCore.Record r = record(level, pos);
        double n = SoftWallCore.faceN(r == null ? new SoftWallCore.Record() : r, side);
        return side == 0 ? n : 1 - n;
    }

    /** `c` moved onto the wall's outer face on `face` (a charge sits on it, not on the cell's face) */
    public static Vec3 seat(BlockGetter level, BlockPos pos, Direction face, Vec3 c) {
        int side = side(level.getBlockState(pos), face);
        return side < 0 ? c : c.with(face.getAxis(), facePlane(level, pos, side));
    }

    /** from one outer face to the other (blocks): what a charge has to get through */
    public static double through(BlockGetter level, BlockPos pos) {
        SoftWallCore.Record r = record(level, pos);
        return SoftWallCore.thickness(r == null ? new SoftWallCore.Record() : r);
    }

    /** how much of a footprint (half sizes across and up) centred on `at` on `face` of the wall at `pos` is held (SoftWallCore.support) */
    public static double support(Level level, BlockPos pos, Direction face, Vec3 at, double halfU, double halfV) {
        BlockState s = level.getBlockState(pos);
        int side = side(s, face);
        if (side < 0) {
            return 0;
        }
        int axis = PilotDrywallBlock.axis(s);
        double u = axis == 0 ? at.x : at.z;
        int nb = axis == 0 ? pos.getZ() : pos.getX();
        return SoftWallCore.support(cells(level), axis, nb, side, u - halfU, u + halfU, at.y - halfV, at.y + halfV);
    }

    /** why a charge cannot go on this face of a pilot wall, before its seat is known: not a face of the wall, or steel (null: it may) */
    @Nullable
    public static String chargeRefusal(Level level, BlockPos pos, Direction face, boolean hard, boolean cluster) {
        BlockState s = level.getBlockState(pos);
        if (side(s, face) < 0) {
            return "softwall_edge";
        }
        return reinforced(level, pos) && !hard && !cluster ? "steel" : null;
    }

    // ---------------------------------------------------------------- reinforcement

    /** a pilot wall that can take a reinforcement: no steel on it yet (holes or not: R6) */
    public static boolean reinforceable(BlockGetter level, BlockPos pos) {
        return is(level.getBlockState(pos)) && !reinforced(level, pos);
    }

    /** nothing of it is left to stand in the way (the reinforcement's someone-in-the-hole check) */
    public static boolean open(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return is(s) && shape(s, level, pos).isEmpty();
    }

    /** the reinforcement's steel goes up on the `dir` face (the defenders' side), over whatever holes the wall has; the record keeps them */
    public static void reinforce(ServerLevel level, BlockPos pos, Direction dir) {
        PilotDrywallBlockEntity b = be(level, pos);
        int side = side(level.getBlockState(pos), dir);
        if (b == null || side < 0) {
            return;
        }
        b.record().steel = side + 1;
        b.record().steelGone = null;
        b.record().bumpAll();
        b.touched();
        bump();
    }

    /** 상자 안 시범 벽 중 dir 면이 있는 칸에 강철을 올림 (AI전 데이터팩용). 올린 칸 수를 돌려줌 */
    public static int reinforceBox(ServerLevel level, BlockPos a, BlockPos b, Direction dir) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(a, b)) {
            if (level.isLoaded(p) && reinforceable(level, p) && side(level.getBlockState(p), dir) >= 0) {
                reinforce(level, p.immutable(), dir);
                n++;
            }
        }
        return n;
    }

    /** put down with its steel from the start (m6s:pilot_drywall_reinforced): the map's own steel, on the placer's side */
    static void placeSteel(Level level, BlockPos pos, Vec3 placer) {
        PilotDrywallBlockEntity b = be(level, pos);
        if (b == null) {
            return;
        }
        int side = side(level.getBlockState(pos), toward(level.getBlockState(pos), pos, placer));
        b.record().steel = b.record().baseSteel = side + 1;
        b.record().bumpAll();
        b.touched();
        bump();
    }
}
