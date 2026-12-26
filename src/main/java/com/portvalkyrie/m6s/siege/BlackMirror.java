package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.scores.Team;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Mira's Black Mirror (R6, defenders; 2026-11-16): the one-way window set into a wall. Everything it does on the
 * server; the cells it becomes are {@link BlackMirrorBlock} (+ its block entity), what is seen of it client/MirrorRenderer
 * and MirrorClient; the numbers and the one transform all of them use are siege/MirrorGeom.
 * <p>
 * <b>Where it goes (free placement).</b> Held (right click, {@link #HOLD} ticks on the shared gauge, GadgetItem) on the
 * face of a wall. The device is a fixed size: its centre goes where the crosshair meets the face (on a 1/64 block grid),
 * slid along the wall only as far as it takes for the whole frame to lie on wall ({@link #plan}). Every wall cell the
 * frame lies on must be a breakable wall (wooden or concrete) or steel reinforcement standing whole, with no other
 * mirror's frame on it; the cell on the installer's side of each must be free (the frame stands out into it); the cell
 * on the far side of each cell the window is cut through must not be a solid block (a wall two thick has nothing to look
 * into). The window's opening is cut through only the cells it covers (2 to 6 of them: {@link MirrorGeom#cutCells}); the
 * rest of the frame is pressed on plain wall. FACING of the cells = the face held on = the mirror's back.
 * <p>
 * <b>The glass</b> (BlackMirrorBlock.Glass, the same in every cell of one mirror):
 * <ul>
 *   <li>NORMAL: one-way, seen through from the back only (decided on each client by where its camera is, never by
 *   team). Stops bodies and every bullet.</li>
 *   <li>CRACKED ({@link #shatter}, once): a melee hit on the glass ({@link #melee}: a knife or gun bash, a punch, the
 *   hammer) or a direct hit on it by a round of one of {@link #LAUNCHERS} (a Minecraft rule of this mod for the TaCZ
 *   launcher Ash uses, not Siege's). Opaque from both sides, still stops everything.</li>
 *   <li>EJECTING then OPEN ({@link #requestEject}): the canister at the bottom of its back goes off, worked by hand from
 *   the back (the interact key held {@link #EJECT_HOLD} ticks on the shared gauge, {@link #startEject}) or hit directly by
 *   a bullet or a melee blow ({@link #canisterHit}). The pressure goes (Deployed_Piston), {@link #POP} ticks later the
 *   glass is thrown out (Deployed_Explosion's four layers): an open window both ways. The frame and the wall round it
 *   stay, the opening is too small to climb through, a bullet goes through it. No damage, no blast. A whole or a
 *   cracked pane can be thrown out; nothing puts it back but the next round.</li>
 * </ul>
 * <b>Gone</b> ({@link #destroy}): the wall round it opened (a charge's hole, a blast that takes that wall: Breakables,
 * by the host wall's own rules; steel only with a hard breach). The device goes; the cell the wall was opened at is a
 * broken wall cell, the other cells are their wall again. With the round ({@link #roundStart}) every mirror still standing
 * gives its cells back as the wall they were, whole. A cell overwritten by anything else ({@link #cellGone}): the round's
 * rebuild (the others get their wall back), a creative hand (to air: the others go too).
 * <p>
 * Records: one per mirror ({@link Data}, version 4: centre, back, the wall's thickness there, every cut cell and the wall
 * it was, owner, team, the canister's time; a pilot soft wall cell's kept record since 3). A record saved before the free
 * placement (two cells side by side, no centre) is read as that very placement (its centre is the old seam) and its
 * cells' block entities are written on the next tick that has them loaded ({@link Events#onLevelTick}).
 * <p>
 * 얇은 소프트월(m6s:pilot_drywall, 2026-12-23): 거울은 그 벽의 실제 면에 앉는다. 벽이 칸 가운데에 4/16 두께(강철 1/16)로
 * 서 있으므로 중심은 칸 안쪽의 벽 면에 놓이고 창은 그 두께만 지난다({@link Plan#depth}, MirrorGeom.SEATS). 창이 지나는
 * 칸만 이 블록이 되고(기존 벽과 같음), 그 칸에 남은 벽은 떠 둔 기록 그대로의 얇은 벽이다(석고·골조·강철, 있던 구멍까지;
 * 거울이 서 있는 동안 더 부서지지는 않음). 틀만 걸친 칸은 시범 벽 그대로 남는다. 틀 밑의 벽은 모두 같은 면·같은 두께여야
 * 한다(보강한 칸과 안 한 칸, 얇은 벽과 한 칸 두께 벽에 걸치면 옆으로 밀리거나 거절). 각 칸의 벽 기록은
 * {@link Entry#soft}에 떠 두었다가 거울이 없어질 때 SoftWall.restore가 시범 벽과 함께 돌려놓고, 뚫린 칸은 그 벽 규칙대로
 * 연다(SoftWall.breach). 이웃 시범 벽은 거울 칸을 벽으로 계속 이어 본다(SoftWall.housed). 버전 3의 기록 가운데 시범 벽
 * 칸이 있는 것(하루 동안 있던 한 칸 두께 "하우징")은 칸이 로드되면 벽으로 돌려놓고 없앤다({@link Entry#retire}).
 */
public final class BlackMirror {
    /** the hold, and the ticks of it: its Plant clip begins, the frame is on the wall, the clip's three later hits */
    public static final int HOLD = 60, CUE = 5, CONTACT = 7, PRESS_A = 26, PRESS_B = 43, LOCK = 58;
    /**
     * The tick of the hold its Deployed_Piston sounds (2026-11-26: the install ends with the mirror's ejection sound,
     * Cues.MIRROR_SET; the Explosion layers follow at 60, {@link #place}). The clip is 0.61 s: loudest 0.04 s in, over
     * half of that from 0.01 to 0.11 s, under a tenth after 0.34 s. Begun at 54 its loud part is ticks 54.2 to 56.2,
     * over before the Plant clip's lock hit rises (A's 4th: onset 57.3, peak 59.1); only its tail lies under that hit.
     */
    public static final int DEPLOYED = 54;
    /** half the window's width and height (blocks) about the centre: the mesh's panes (tools/m6s_audit.py checks them) */
    public static final double HALF_W = 0.728, HALF_H = 0.244;
    /** the frame is put on by hand: the spot is within this of the eyes */
    public static final double REACH = 3.0;
    /** 시범 벽: 틀 밑(설치자 쪽 면)의 벽이 이만큼은 남아 있어야 함 (총알구멍 몇 개는 되고, 큰 구멍을 거울로 막지는 못함) */
    public static final double SOFT_HELD = 0.9;
    /**
     * The canister worked by hand (a Minecraft design, no clip says how long it takes): the interact key held this
     * long within EJECT_REACH, the hand on the valve by EJECT_CONTACT (it turns the valve: client/MirrorAnim); then the
     * pressure goes. POP: ticks from the pressure going to the glass thrown out, a Minecraft value chosen 2026-11-17
     * from the two clips as shipped (measured, nobody listened; Siege's own delay between its two events is not in
     * anything we have): Deployed_Piston peaks 0.045 s in and has fallen 10 dB by 0.145 s, 20 dB by 0.28 s, 30 dB by
     * 0.39 s; every Deployed_Explosion layer starts at once (its onset 0 .. 0.035 s). At 6 ticks (0.30 s) the pop comes
     * as the hiss's body has gone (20 dB down), so neither hides the other and there is no dead air between them (7,
     * the first guess, was 25 dB down). A pop that comes more than LATE ticks late (the chunk was unloaded) is done
     * silently.
     */
    public static final int EJECT_HOLD = 20, EJECT_CONTACT = 6, POP = 6, LATE = 20;
    public static final double EJECT_REACH = 2.5;
    /**
     * The TACZ guns whose round cracks the pane on a direct hit: the HGL-320 (the Ash launcher). The one place a
     * launcher is named; nothing goes by what a gun is called.
     */
    public static final Set<ResourceLocation> LAUNCHERS = Set.of(new ResourceLocation("sfms", "mgl320"));
    private static final String NAME = M6S.MODID + "_black_mirrors";

    private BlackMirror() {
    }

    // ---------------------------------------------------------------- where it goes

    /**
     * A mirror's place: its centre on the wall's face on the installer's side, its back, and how thick the wall is there
     * (1: a wall one block thick; a thin soft wall's own thickness: siege/MirrorGeom).
     */
    public record Plan(Vec3 center, Direction back, double depth) {
        public BlockPos anchor() {
            return MirrorGeom.anchor(center, back);
        }

        public List<BlockPos> cells() {
            return MirrorGeom.cutCells(center, back);
        }
    }

    /**
     * Where a mirror held on `hit` goes, or null (fail[0], when given: why not, a key under message.m6s.gadget.).
     * World reads only: both sides ask (the client for its ghost and before it starts the hold).
     */
    @Nullable
    public static Plan plan(Level level, @Nullable BlockHitResult hit, @Nullable String[] fail) {
        Host host = hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getDirection().getAxis().isHorizontal() ? null
                : hostAt(level, hit.getBlockPos(), hit.getDirection());
        if (host == null) {
            // 시범 벽의 끝·윗면·구멍 옆면을 본 경우는 따로 알려 줌
            why(fail, hit != null && hit.getType() == HitResult.Type.BLOCK && SoftWall.is(level.getBlockState(hit.getBlockPos())) ? "softwall_edge" : "mirror_wall");
            return null;
        }
        Direction back = hit.getDirection(), right = MirrorGeom.right(back);
        BlockPos p = hit.getBlockPos();
        Direction.Axis ua = right.getAxis();
        // 벽의 실제 면: 칸의 면에서 inset만큼 안쪽 (한 칸 두께 벽은 칸의 면 그대로)
        double plane = (back.getAxis() == Direction.Axis.X ? p.getX() + (back.getStepX() > 0 ? 1 : 0) : p.getZ() + (back.getStepZ() > 0 ? 1 : 0))
                - back.getAxisDirection().getStep() * host.inset();
        Vec3 at = hit.getLocation();
        double u = ua == Direction.Axis.X ? at.x : at.z, y = at.y;
        // slid along the wall just enough that the frame's ends and edges are on wall (as a charge's pad: ChargeEntity.clamp)
        u = slide(level, p, ua, u, y, MirrorGeom.FRAME_HW, back, host);
        y = slide(level, column(p, ua, u), Direction.Axis.Y, y, u, MirrorGeom.FRAME_HH, back, host);
        u = MirrorGeom.snap(u);
        y = MirrorGeom.snap(y);
        Vec3 c = back.getAxis() == Direction.Axis.X ? new Vec3(plane, y, u) : new Vec3(u, y, plane);
        String w = fits(level, c, back, host.depth());
        if (w != null) {
            why(fail, w);
            return null;
        }
        return new Plan(c, back, host.depth());
    }

    private static BlockPos column(BlockPos p, Direction.Axis axis, double coord) {
        int i = (int) Math.floor(coord);
        return axis == Direction.Axis.X ? new BlockPos(i, p.getY(), p.getZ()) : axis == Direction.Axis.Z ? new BlockPos(p.getX(), p.getY(), i)
                : new BlockPos(p.getX(), i, p.getZ());
    }

    /**
     * `t` (a coordinate along `axis`) moved so that both ends of a span of half `half` about it are on wall cells: cells
     * whose face and thickness are those of `host` (the wall held on), so the frame lies in one plane.
     */
    private static double slide(Level level, BlockPos p, Direction.Axis axis, double t, double other, double half, Direction back, Host host) {
        for (int side : new int[]{-1, 1}) {
            double edge = t + side * (half - 1e-3);
            Host at = hostAt(level, column(p, axis, edge), back);
            if (at == null || !at.at(host.inset(), host.depth())) {
                double bound = side < 0 ? Math.floor(edge) + 1 : Math.floor(edge);
                t = bound - side * (half + MirrorGeom.STEP);   // (a grid step clear: snapping the centre never puts the edge back over)
            }
        }
        return t;
    }

    /** why a mirror centred at `c` with its back to `back` cannot go there, or null */
    @Nullable
    private static String fits(Level level, Vec3 c, Direction back, double depth) {
        double inset = MirrorGeom.inset(c, back);
        BlockPos soft = null;
        for (BlockPos f : MirrorGeom.frameCells(c, back)) {
            Host h = hostAt(level, f, back);
            if (h == null) {
                return "mirror_wall";
            }
            if (!h.at(inset, depth)) {       // 틀이 한 평면에 닿지 않음: 보강한 칸과 안 한 칸, 얇은 벽과 한 칸 두께 벽
                return "mirror_uneven";
            }
            BlockPos behind = f.relative(back);
            if (!level.getBlockState(behind).getCollisionShape(level, behind).isEmpty()) {
                return "mirror_no_room";
            }
            if (SoftWall.is(level.getBlockState(f))) {
                soft = f;
            }
        }
        // 시범 벽: 틀 밑(설치자 쪽 면)에 벽이 충분히 남아 있어야 함 (SoftWallCore.support)
        if (soft != null && SoftWall.support(level, soft, back, c, MirrorGeom.FRAME_HW, MirrorGeom.FRAME_HH) < SOFT_HELD) {
            return "softwall_hole";
        }
        for (BlockPos cut : MirrorGeom.cutCells(c, back)) {
            BlockPos front = cut.relative(back.getOpposite());
            BlockState f = level.getBlockState(front);
            if (f.isSolidRender(level, front) || f.getBlock() instanceof BlackMirrorBlock) {
                return "mirror_thick";
            }
        }
        // no other mirror's frame on this one's (their cut cells are no wall, so only their frames can meet it)
        for (BlackMirrorBlockEntity other : anchorsNear(level, BlockPos.containing(c.x - back.getStepX() * 0.5, c.y, c.z - back.getStepZ() * 0.5), 3, 2)) {
            if (other.back() == back && other.center() != null) {
                double[] d = MirrorGeom.local(c, back, other.center());
                if (Math.abs(d[2]) < 0.01 && Math.abs(d[0]) < 2 * MirrorGeom.FRAME_HW && Math.abs(d[1]) < 2 * MirrorGeom.FRAME_HH) {
                    return "mirror_overlap";
                }
            }
        }
        return null;
    }

    /** the anchor cells (block entities) of the mirrors within `h` cells across and `v` up or down of `at` */
    static List<BlackMirrorBlockEntity> anchorsNear(BlockGetter level, BlockPos at, int h, int v) {
        List<BlackMirrorBlockEntity> out = new ArrayList<>();
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-h, -v, -h), at.offset(h, v, h))) {
            if (level.getBlockState(q).getBlock() instanceof BlackMirrorBlock && level.getBlockEntity(q) instanceof BlackMirrorBlockEntity be
                    && be.anchor() && be.center() != null) {
                out.add(be);
            }
        }
        return out;
    }

    private static void why(@Nullable String[] fail, String key) {
        if (fail != null) {
            fail[0] = key;
        }
    }

    /**
     * 틀이 얹힐 수 있는 벽 한 칸: 그 종류(총알·폭발·폭약의 규칙), 칸의 `back` 쪽 면에서 벽 면까지 들어간 깊이(inset),
     * 벽 두께(depth). 한 칸 두께 벽은 inset 0, depth 1.
     */
    private record Host(BlackMirrorBlock.Wall wall, double inset, double depth) {
        /** 벽 면과 두께가 이 값과 같음 (틀이 한 평면에 닿으려면 걸친 칸이 모두 같아야 함) */
        boolean at(double inset, double depth) {
            return Math.abs(this.inset - inset) < 1e-6 && Math.abs(this.depth - depth) < 1e-6;
        }
    }

    /**
     * 틀이 얹힐 수 있는 벽이면 그 칸의 Host, 아니면 null. 기존 벽은 BlackMirrorBlock.Wall.of 그대로. 시범 벽은 `back` 쪽을
     * 보는 면이 있고(벽이 뻗는 방향이 맞고) 남은 것이 있을 때: 강철이 있으면 STEEL, 없으면 DRYWALL_WHITE의 규칙
     * (그 칸에 남은 벽의 모양은 그 벽의 기록대로: BlackMirrorBlockEntity).
     */
    @Nullable
    private static Host hostAt(BlockGetter level, BlockPos pos, Direction back) {
        BlockState s = level.getBlockState(pos);
        if (SoftWall.is(s)) {
            double inset = SoftWall.open(level, pos) ? -1 : SoftWall.inset(level, pos, back);
            return inset < 0 ? null : new Host(SoftWall.reinforced(level, pos) ? BlackMirrorBlock.Wall.STEEL : BlackMirrorBlock.Wall.DRYWALL_WHITE,
                    inset, SoftWall.through(level, pos));
        }
        BlackMirrorBlock.Wall w = BlackMirrorBlock.Wall.of(s);
        return w == null ? null : new Host(w, 0, 1);
    }

    /** why this player cannot hold a mirror on `hit`, or null (GadgetItem: at the start and every tick of the hold) */
    @Nullable
    public static String check(Level level, Player player, BlockHitResult hit) {
        String[] fail = new String[1];
        if (plan(level, hit, fail) == null) {
            return fail[0];
        }
        if (com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {
            return "not_on_rope";
        }
        return player.getEyePosition().distanceTo(hit.getLocation()) > REACH ? "too_far" : null;
    }

    /**
     * Where the hold's start message says it is (CueMessage carries one point and no more): the centre's point on the
     * face of its CELL on the installer's side (the wall's own face for a wall one block thick; a thin wall's face lies
     * inside its cell), 33/128 of a block out, and 2/128 more for each step of the seat's number (MirrorGeom.SEATS: how
     * far inside the cell the wall's face is and how thick the wall is). The centre's other two coordinates are on the
     * 1/64 grid, so only the coordinate along the back is an odd number of 128ths: {@link #fromCue} reads the axis, the
     * side, the seat and the centre back out of it, and every client pins the plan the server has without a packet of
     * its own. (A seat that is none of SEATS cannot come out of {@link #plan}; it would be sent as a wall one block thick.)
     */
    public static Vec3 cuePoint(Plan plan) {
        double inset = MirrorGeom.inset(plan.center(), plan.back());
        double out = inset + OUT + Math.max(0, MirrorGeom.seat(inset, plan.depth())) * SEAT_OUT;
        return plan.center().add(plan.back().getStepX() * out, 0, plan.back().getStepZ() * out);
    }

    private static final double OUT = 33 / 128.0;
    /** 자리 번호 하나마다 더 나가는 거리 (홀수 128분의 몇인지가 번호: 33, 35, 37, 39) */
    private static final double SEAT_OUT = 2 / 128.0;

    @Nullable
    public static Plan fromCue(double x, double y, double z) {
        int mx = mark(x), mz = mark(z), n = MirrorGeom.SEATS.length;
        if ((mx < 0) == (mz < 0)) {
            return null;
        }
        boolean alongX = mx >= 0;
        int m = alongX ? mx : mz, seat = m % n;
        boolean plus = m < n;
        Direction back = alongX ? (plus ? Direction.EAST : Direction.WEST) : (plus ? Direction.SOUTH : Direction.NORTH);
        // 칸의 면에서 나온 만큼을 되돌리고, 벽 면이 칸 안쪽이면 그만큼 더 들어감
        double in = OUT + seat * SEAT_OUT + MirrorGeom.SEATS[seat][0];
        return new Plan(new Vec3(x - back.getStepX() * in, y, z - back.getStepZ() * in), back, MirrorGeom.SEATS[seat][1]);
    }

    /**
     * The seat's number s if the fraction of `v` is 33 + 2s 128ths (out on the positive side), SEATS.length + s if it is
     * 95 - 2s (out on the negative side), else -1.
     */
    private static int mark(double v) {
        double k = (v - Math.floor(v)) * 128;
        long r = Math.round(k);
        if (Math.abs(k - r) >= 1e-6) {
            return -1;
        }
        for (int s = 0; s < MirrorGeom.SEATS.length; s++) {
            if (r == 33 + 2 * s) {
                return s;
            }
            if (r == 95 - 2 * s) {
                return MirrorGeom.SEATS.length + s;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- the records

    /** one standing mirror: where, the cells cut and the wall each was, who put it there for which team, the canister */
    static final class Entry {
        final Direction back;
        final Vec3 center;
        final LinkedHashMap<BlockPos, BlockState> cells;
        @Nullable
        final UUID owner;
        final String team;
        /** game time its canister went off (-1: not going off) */
        long ejectAt = -1;
        /** read from an older save: its cells' block entities are still to be written */
        boolean pending;
        /** 시범 벽이던 칸의 벽 기록 (SoftWall.snapshot): 거울이 없어질 때 벽과 함께 돌려놓음. 없으면 온전한 벽 */
        final Map<BlockPos, byte[]> soft = new HashMap<>();
        /** 창이 지나는 벽의 두께 (한 칸 두께 벽: 1) */
        final double depth;
        /** 버전 3의 한 칸 두께 하우징이던 거울: 칸이 로드되면 벽으로 돌려놓고 없앰 (Events.onLevelTick) */
        boolean retire;

        Entry(Direction back, Vec3 center, double depth, LinkedHashMap<BlockPos, BlockState> cells, @Nullable UUID owner, String team) {
            this.back = back;
            this.center = center;
            this.depth = depth;
            this.cells = cells;
            this.owner = owner;
            this.team = team;
        }

        BlockPos anchor() {
            return MirrorGeom.anchor(center, back);
        }
    }

    static final class Data extends SavedData {
        final Long2ObjectOpenHashMap<Entry> mirrors = new Long2ObjectOpenHashMap<>();
        final Long2LongOpenHashMap byCell = new Long2LongOpenHashMap();

        Data() {
            byCell.defaultReturnValue(Long.MIN_VALUE);
        }

        void put(Entry e) {
            long a = e.anchor().asLong();
            mirrors.put(a, e);
            for (BlockPos c : e.cells.keySet()) {
                byCell.put(c.asLong(), a);
            }
            setDirty();
        }

        @Nullable
        Entry remove(Entry e) {
            Entry was = mirrors.remove(e.anchor().asLong());
            if (was != null) {
                for (BlockPos c : was.cells.keySet()) {
                    byCell.remove(c.asLong());
                }
                setDirty();
            }
            return was;
        }

        @Nullable
        Entry at(BlockPos cell) {
            long a = byCell.get(cell.asLong());
            return a == Long.MIN_VALUE ? null : mirrors.get(a);
        }

        static Data load(ServerLevel level, CompoundTag tag) {
            Data d = new Data();
            ListTag list = tag.getList("mirrors", Tag.TAG_COMPOUND);
            net.minecraft.core.HolderGetter<net.minecraft.world.level.block.Block> blocks = level.holderLookup(Registries.BLOCK);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                Direction back = Direction.from2DDataValue(t.getInt("back"));
                UUID owner = t.hasUUID("owner") ? t.getUUID("owner") : null;
                LinkedHashMap<BlockPos, BlockState> cells = new LinkedHashMap<>();
                Entry e;
                if (t.getInt("v") >= 2) {
                    ListTag cl = t.getList("cells", Tag.TAG_COMPOUND);
                    for (int j = 0; j < cl.size(); j++) {
                        CompoundTag ct = cl.getCompound(j);
                        cells.put(BlockPos.of(ct.getLong("pos")), NbtUtils.readBlockState(blocks, ct.getCompound("was")));
                    }
                    e = new Entry(back, new Vec3(t.getDouble("cx"), t.getDouble("cy"), t.getDouble("cz")), t.contains("depth") ? t.getDouble("depth") : 1,
                            cells, owner, t.getString("team"));
                    e.ejectAt = t.contains("ejectAt") ? t.getLong("ejectAt") : -1;
                    for (int j = 0; j < cl.size(); j++) {       // v3부터: 시범 벽이던 칸의 기록 (v2에는 없음)
                        CompoundTag ct = cl.getCompound(j);
                        if (ct.contains("soft", Tag.TAG_BYTE_ARRAY)) {
                            e.soft.put(BlockPos.of(ct.getLong("pos")), ct.getByteArray("soft"));
                        }
                    }
                    e.retire = t.getInt("v") < 4 && !e.soft.isEmpty();     // v3의 하우징: 얇은 벽에 맞지 않으므로 벽으로 돌려놓음
                } else {
                    // before the free placement: two cells side by side from `pos` (the left), the window's middle on their seam
                    BlockPos left = BlockPos.of(t.getLong("pos")), right = left.relative(MirrorGeom.right(back));
                    cells.put(left, NbtUtils.readBlockState(blocks, t.getCompound("left")));
                    cells.put(right, NbtUtils.readBlockState(blocks, t.getCompound("right")));
                    Direction r = MirrorGeom.right(back);
                    Vec3 seam = new Vec3(left.getX() + 0.5 + 0.5 * (back.getStepX() + r.getStepX()), left.getY() + 0.5,
                            left.getZ() + 0.5 + 0.5 * (back.getStepZ() + r.getStepZ()));
                    e = new Entry(back, seam, 1, cells, owner, t.getString("team"));
                    e.pending = true;
                }
                d.mirrors.put(e.anchor().asLong(), e);
                for (BlockPos c : e.cells.keySet()) {
                    d.byCell.put(c.asLong(), e.anchor().asLong());
                }
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Entry e : mirrors.values()) {
                CompoundTag t = new CompoundTag();
                t.putInt("v", e.retire ? 3 : 4);
                t.putInt("back", e.back.get2DDataValue());
                t.putDouble("cx", e.center.x);
                t.putDouble("cy", e.center.y);
                t.putDouble("cz", e.center.z);
                t.putDouble("depth", e.depth);
                ListTag cl = new ListTag();
                for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
                    CompoundTag ct = new CompoundTag();
                    ct.putLong("pos", c.getKey().asLong());
                    ct.put("was", NbtUtils.writeBlockState(c.getValue()));
                    byte[] snap = e.soft.get(c.getKey());
                    if (snap != null) {
                        ct.putByteArray("soft", snap);
                    }
                    cl.add(ct);
                }
                t.put("cells", cl);
                if (e.owner != null) {
                    t.putUUID("owner", e.owner);
                }
                t.putString("team", e.team);
                if (e.ejectAt >= 0) {
                    t.putLong("ejectAt", e.ejectAt);
                }
                list.add(t);
            }
            tag.put("mirrors", list);
            return tag;
        }
    }

    private static Data data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> Data.load(level, t), Data::new, NAME);
    }

    /** the wall a cell was, whole again: a round's rebuild never puts back last round's cracks */
    private static BlockState whole(BlockState was) {
        return was.hasProperty(BreakableBlock.CRACK) ? was.setValue(BreakableBlock.CRACK, 0) : was;
    }

    @Nullable
    private static Entry entry(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock ? data(level).at(pos) : null;
    }

    // ---------------------------------------------------------------- put in

    /**
     * The hold is done: the cut cells become the mirror's, once, here. False (and nothing changed) if the wall is no
     * longer what the plan was made on.
     */
    public static boolean place(ServerLevel level, Plan plan, ServerPlayer player) {
        if (fits(level, plan.center(), plan.back(), plan.depth()) != null) {
            return false;
        }
        LinkedHashMap<BlockPos, BlockState> cells = new LinkedHashMap<>();
        for (BlockPos c : plan.cells()) {
            cells.put(c.immutable(), level.getBlockState(c));
        }
        Team team = player.getTeam();
        Entry e = new Entry(plan.back(), plan.center(), plan.depth(), cells, player.getUUID(), team == null ? "" : team.getName());
        // 어느 칸이든 바꾸기 전에: 칸마다 벽의 종류를 정하고 시범 벽의 기록을 떠 둠
        Map<BlockPos, BlackMirrorBlock.Wall> walls = new HashMap<>();
        for (BlockPos c : cells.keySet()) {
            Host h = hostAt(level, c, plan.back());
            walls.put(c, h == null ? null : h.wall());
            byte[] snap = SoftWall.snapshot(level, c);
            if (snap != null) {
                e.soft.put(c, snap);
            }
        }
        data(level).put(e);                                 // first: the cells' own onRemove then finds nothing to do
        BlockState mirror = Siege.BLACK_MIRROR.get().defaultBlockState().setValue(BlackMirrorBlock.FACING, plan.back());
        for (Map.Entry<BlockPos, BlockState> c : cells.entrySet()) {
            BlackMirrorBlock.Wall w = walls.get(c.getKey());
            // 시범 벽이던 칸은 이웃에 알리지 않고 바꿈(2 | 16): 이웃 벽은 이 칸을 벽으로 계속 이어 보고(SoftWall.housed),
            // 그 답은 writeCells가 원래 벽을 블록 엔티티에 적은 뒤에야 나오므로
            level.setBlock(c.getKey(), mirror.setValue(BlackMirrorBlock.WALL, w == null ? BlackMirrorBlock.Wall.DRYWALL_WHITE : w),
                    SoftWall.is(c.getValue()) ? 2 | 16 : 3);
        }
        writeCells(level, e);
        // 2026-11-26, the user's decision: the install does not just click shut. As the wall is cut and the glass
        // appears, the mirror's ejection sound once: Deployed_Explosion's four layers here (its Piston is a cue of the
        // hold, Cues.MIRROR_SET at DEPLOYED), from where the Plant clip sounds (the installer's side, out of the wall).
        Vec3 at = cuePoint(plan);
        explosionLayers(level, at);
        return true;
    }

    /**
     * Deployed_Explosion as the bank plays it: its four layers once each, together (C and D each one of their
     * variations: sounds.json). Two places and no third: a mirror going in ({@link #place}) and its glass thrown out
     * ({@link #popDue}).
     */
    private static void explosionLayers(ServerLevel level, Vec3 at) {
        for (net.minecraftforge.registries.RegistryObject<net.minecraft.sounds.SoundEvent> layer
                : List.of(M6S.S17_MIRROR_EJECT_A, M6S.S17_MIRROR_EJECT_B, M6S.S17_MIRROR_EJECT_C, M6S.S17_MIRROR_EJECT_D)) {
            level.playSound(null, at.x, at.y, at.z, layer.get(), SoundSource.BLOCKS, 1f, 1f);
        }
    }

    /** every cell's block entity gets the mirror's centre, whether it is the anchor, the wall it was, that wall's thickness and (a thin wall) its kept record (sent to the clients) */
    private static void writeCells(ServerLevel level, Entry e) {
        BlockPos anchor = e.anchor();
        for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
            BlockState s = level.getBlockState(c.getKey());
            if (s.getBlock() instanceof BlackMirrorBlock && level.getBlockEntity(c.getKey()) instanceof BlackMirrorBlockEntity be) {
                be.set(e.center, c.getKey().equals(anchor), c.getValue(), e.depth, e.soft.get(c.getKey()));
                level.sendBlockUpdated(c.getKey(), s, s, 3);
            }
        }
    }

    /** who put the mirror at this cell there (null: nobody known) and the team it went in for ("" if none) */
    @Nullable
    public static UUID owner(ServerLevel level, BlockPos pos) {
        Entry e = entry(level, pos);
        return e == null ? null : e.owner;
    }

    public static String team(ServerLevel level, BlockPos pos) {
        Entry e = entry(level, pos);
        return e == null ? "" : e.team;
    }

    // ---------------------------------------------------------------- what is where on it (one answer for every caller)

    /** what a point on a mirror's surface is: the wall left round the window, the frame (or the far bezel), the glass, the open window */
    public enum Part { HOST_WALL, FRAME, GLASS, OPENING }

    /** a point on (or by) a mirror: what it is, which mirror, and the wall the cell was (null: a plain wall cell under a frame) */
    public record Surface(Part part, Vec3 center, Direction back, @Nullable BlackMirrorBlock.Wall wall, BlackMirrorBlock.Glass glass) {
        /** the mirror itself: its glass or its frame (Fuze goes on it, the pads do not) */
        public boolean device() {
            return part == Part.GLASS || part == Part.FRAME;
        }

        /** on the installer's side, over the frame or the pane: what sits there sits on the pane's face */
        public double standoff(Direction face) {
            return device() && face == back ? MirrorGeom.NEAR_SURFACE : 0;
        }
    }

    /**
     * What `at` (a point on face `face` of block `pos`) is, if a mirror has anything to do with it; null for any other
     * block (a plain wall with no frame on it). Either side's world: the block entities have the centres. The charges'
     * checks, where they sit and whether they still hold, the Fuze drill and the stuck Ash rounds all ask this.
     */
    @Nullable
    public static Surface surface(BlockGetter level, BlockPos pos, Direction face, Vec3 at) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof BlackMirrorBlock) {
            BlackMirrorBlock.Glass g = s.getValue(BlackMirrorBlock.GLASS);
            Direction back = s.getValue(BlackMirrorBlock.FACING);
            Vec3 c = level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be ? be.center() : null;
            if (c == null) {
                return new Surface(Part.HOST_WALL, Vec3.atCenterOf(pos), back, s.getValue(BlackMirrorBlock.WALL), g);
            }
            double[] l = MirrorGeom.local(c, back, at);
            Part part;
            if (face.getAxis() != back.getAxis()) {          // a side of the cell: the open window's reveal, or the wall's end
                part = MirrorGeom.inWindow(l[0], l[1], 1e-3) ? Part.OPENING : Part.HOST_WALL;
            } else if (MirrorGeom.inWindow(l[0], l[1], 0)) {
                part = g.present() ? Part.GLASS : Part.OPENING;
            } else if (face == back ? MirrorGeom.inFrame(l[0], l[1]) : MirrorGeom.inWindow(l[0], l[1], MirrorGeom.BEZEL)) {
                part = Part.FRAME;
            } else {
                part = Part.HOST_WALL;
            }
            return new Surface(part, c, back, s.getValue(BlackMirrorBlock.WALL), g);
        }
        if (BlackMirrorBlock.Wall.of(s) == null && !SoftWall.is(s) || !face.getAxis().isHorizontal()) {
            return null;
        }
        // a plain wall cell: a frame pressed on it (installer's side) or the far bezel over its edge (`at` on the wall's
        // own face: a thin wall's is inside its cell, in the plane of the mirror set into that wall)
        for (BlackMirrorBlockEntity be : anchorsNear(level, pos, 2, 1)) {
            Direction back = be.back();
            if (back.getAxis() != face.getAxis()) {
                continue;
            }
            double[] l = MirrorGeom.local(be.center(), back, at);
            boolean near = face == back && Math.abs(l[2]) < 0.02 && MirrorGeom.inFrame(l[0], l[1]);
            boolean far = face == back.getOpposite() && Math.abs(l[2] + be.depth()) < 0.02 && MirrorGeom.inWindow(l[0], l[1], MirrorGeom.BEZEL);
            if (near || far) {
                return new Surface(Part.FRAME, be.center(), back, null, be.getBlockState().getValue(BlackMirrorBlock.GLASS));
            }
        }
        return null;
    }

    /** `p` brought onto the plane of face `face` of cell `pos` */
    public static Vec3 onFace(BlockPos pos, Direction face, Vec3 p) {
        Direction.Axis a = face.getAxis();
        double plane = pos.get(a) + (face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
        return p.with(a, plane);
    }

    /**
     * `p` brought onto the wall's own face on side `face` of cell `pos`: a mirror's cell has it in the centre's plane
     * (its back) or the wall's thickness behind that (its front), which in a thin wall is inside the cell; any other
     * cell, and a cell's other faces: the cell's face.
     */
    public static Vec3 onFace(BlockGetter level, BlockPos pos, Direction face, Vec3 p) {
        if (level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock && level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be
                && be.center() != null && face.getAxis() == be.back().getAxis()) {
            Direction.Axis a = face.getAxis();
            return p.with(a, MirrorGeom.world(be.center(), be.back(), 0, 0, face == be.back() ? 0 : -be.depth()).get(a));
        }
        return onFace(pos, face, p);
    }

    /**
     * 얇은 벽에 달린 거울 칸에서, `face` 쪽에 붙은 것의 자리 `p`(붙은 면 위)부터 벽 반대쪽 면까지의 거리. 그런 칸이
     * 아니면 -1 (ChargeEntity.softThrough: 드릴 끝과 자탄이 나오는 곳).
     */
    public static double thinThrough(BlockGetter level, BlockPos pos, Direction face, Vec3 p) {
        if (!(level.getBlockState(pos).getBlock() instanceof BlackMirrorBlock) || !(level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be)
                || be.center() == null || !be.thin() || face.getAxis() != be.back().getAxis()) {
            return -1;
        }
        double w = MirrorGeom.local(be.center(), be.back(), p)[2];
        return Math.max(0, face == be.back() ? w + be.depth() : -w);
    }

    /** how far out of its cell's face something put on `face` of `pos` at `p` sits: the pane's face over a mirror's frame or pane on its back, else 0 */
    public static double standoff(BlockGetter level, BlockPos pos, Direction face, Vec3 p) {
        Surface s = surface(level, pos, face, onFace(pos, face, p));
        return s == null ? 0 : s.standoff(face);
    }

    /** a charge at `at` (its centre) on `face` of `pos` had the mirror's glass under it and the glass is out: nothing holds it */
    public static boolean unsupported(BlockGetter level, BlockPos pos, Direction face, Vec3 at) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BlackMirrorBlock) || s.getValue(BlackMirrorBlock.GLASS).present()
                || !(level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be) || be.center() == null) {
            return false;
        }
        double[] l = MirrorGeom.local(be.center(), be.back(), at);
        return MirrorGeom.inWindow(l[0], l[1], -0.03);
    }

    /** the open window through cell `pos` (world box), or null: not a mirror cell, or its glass is still in */
    @Nullable
    public static AABB holeIn(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BlackMirrorBlock) || s.getValue(BlackMirrorBlock.GLASS).present()
                || !(level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be) || be.center() == null) {
            return null;
        }
        return MirrorGeom.opening(be.center(), be.back(), be.depth());
    }

    /**
     * How long a Fuze put at `at` on `face` of `pos` drills before its grenades leave: on the mirror itself (its glass or
     * frame: Siege's Y6S3 note lets Fuze go on Mira's Black Mirror, and says it takes longer) {@link ChargeEntity#DRILL_MIRROR};
     * on what is left of a steel wall round the window, as on steel; on a soft one 0 (the soft way: no drilling).
     */
    public static int fuzeDrill(BlockGetter level, BlockPos pos, Direction face, Vec3 at, double standoff) {
        Surface s = surface(level, pos, face, at.subtract(face.getStepX() * (0.03 + standoff), face.getStepY() * (0.03 + standoff),
                face.getStepZ() * (0.03 + standoff)));
        if (s == null) {
            return 0;
        }
        if (s.device()) {
            return ChargeEntity.DRILL_MIRROR;
        }
        return s.wall() != null && s.wall().steel() ? ChargeEntity.DRILL : 0;
    }

    /**
     * Fuze's drill got through (ChargeEntity: its DRILLING ran out, the cluster was not broken or taken off first) at `at`
     * on `face` of `pos` (`standoff` as for fuzeDrill): on the mirror itself (its glass or its frame) the pane cracks, once
     * (shatter: opaque from both sides, its Break clip once; nothing if it is cracked already, going or gone). Ubisoft's
     * Y8S3 Designer's Notes: Fuze breaks the bulletproof glass when the drill succeeds, not when the charge is put on.
     * The Break sounds on the charge's side. True if it cracked.
     */
    public static boolean fuzeThrough(ServerLevel level, BlockPos pos, Direction face, Vec3 at, double standoff, @Nullable Entity by) {
        Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        Vec3 on = at.subtract(n.scale(0.03 + standoff));
        Surface s = surface(level, pos, face, on);
        if (s == null || !s.device()) {
            return false;
        }
        BlockPos anchor = MirrorGeom.anchor(s.center(), s.back());
        Entry e = entry(level, anchor);
        BlackMirrorBlock.Glass before = e == null ? null : glass(level, e);
        boolean cracked = shatter(level, anchor, on, on.add(n));
        if (MirrorDebug.on()) {
            MirrorDebug.row(level, by, "fuze_drill", on, s.part().name() + " face=" + face.getName(), before == null ? "?" : before.name(),
                    e == null ? "?" : glass(level, e).name(), String.valueOf(cracked), cracked ? "m6s:s17_mirror_break @ " + String.format(java.util.Locale.ROOT,
                            "(%.3f %.3f %.3f)", lastBreak.x, lastBreak.y, lastBreak.z) : "none: the pane was not whole");
        }
        return cracked;
    }

    /** a soft wall (what is left of it round a mirror) a breach could open here: the stuck Ash rounds (AshRounds.opens) */
    public static boolean softWall(BlockGetter level, BlockPos pos, Direction face, Vec3 at) {
        Surface s = surface(level, pos, face, at);
        return s != null && s.part() == Part.HOST_WALL && s.wall() != null && !s.wall().steel();
    }

    // ---------------------------------------------------------------- the glass, and what cracks it

    /**
     * `at` (a point on the surface of mirror cell `pos`) is on the glass: on the cells' front or back face, inside the
     * window, while there is glass in it. A hit on the wall round it, or on the cells' top, bottom or ends, is not.
     */
    public static boolean onGlass(BlockGetter level, BlockPos pos, Vec3 at) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BlackMirrorBlock) || !s.getValue(BlackMirrorBlock.GLASS).present()
                || !(level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be) || be.center() == null) {
            return false;
        }
        double[] l = MirrorGeom.local(be.center(), be.back(), at);
        return (Math.abs(l[2]) < 0.02 || Math.abs(l[2] + be.depth()) < 0.02) && MirrorGeom.inWindow(l[0], l[1], 0);
    }

    /** every cell of the mirror to glass state `g` */
    private static void setGlass(ServerLevel level, Entry e, BlackMirrorBlock.Glass g) {
        for (BlockPos c : e.cells.keySet()) {
            BlockState cs = level.getBlockState(c);
            if (cs.getBlock() instanceof BlackMirrorBlock && cs.getValue(BlackMirrorBlock.GLASS) != g) {
                level.setBlock(c, cs.setValue(BlackMirrorBlock.GLASS, g), 3);
            }
        }
    }

    private static BlackMirrorBlock.Glass glass(ServerLevel level, Entry e) {
        BlockState s = level.getBlockState(e.anchor());
        return s.getBlock() instanceof BlackMirrorBlock ? s.getValue(BlackMirrorBlock.GLASS) : BlackMirrorBlock.Glass.OPEN;
    }

    /** dark glass chips off the window's two faces (`n` each) */
    private static void chips(ServerLevel level, Entry e, int n, double speed) {
        BlockParticleOption shards = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACK_STAINED_GLASS.defaultBlockState());
        boolean x = e.back.getAxis() == Direction.Axis.X;
        for (double w : new double[]{0.1, -e.depth - 0.05}) {
            Vec3 p = MirrorGeom.world(e.center, e.back, 0, 0, w);
            level.sendParticles(shards, p.x, p.y, p.z, n, x ? 0.02 : 0.45, 0.15, x ? 0.45 : 0.02, speed);
        }
    }

    /** how far off the struck face (blocks) the Break clip sounds: more than the 1/8 block a sound packet rounds a position to */
    public static final double BREAK_OUT = 0.2;
    /** where the last Break sounded (the debug table's) */
    @Nullable
    private static Vec3 lastBreak;

    /**
     * As above, struck at `at` (on the cell's face) from `from` (the striker's eye; null: the side `at` is on). The Break
     * clip (one of its four, the one the server's seed picks: the same on every client) sounds once, at the struck point
     * just outside the struck face (BREAK_OUT off the pane's face on the installer's side, off the wall's face on the
     * far side), on the striker's side: not at the window's middle on the wall's plane, where on two of the four facings
     * the point lies on the far side of the glass's full cell from a striker outside (Sound Physics Remastered, which
     * the pack has, then muffles it through that cell; a hypothesis, not a measurement).
     */
    public static boolean shatter(ServerLevel level, BlockPos pos, @Nullable Vec3 at, @Nullable Vec3 from) {
        Entry e = entry(level, pos);
        if (e == null || glass(level, e) != BlackMirrorBlock.Glass.NORMAL) {
            return false;
        }
        setGlass(level, e, BlackMirrorBlock.Glass.CRACKED);
        Vec3 s = breakPoint(e.center, e.back, e.depth, at, from);
        level.playSound(null, s.x, s.y, s.z, M6S.S17_MIRROR_BREAK.get(), SoundSource.BLOCKS, 1f, 1f);
        lastBreak = s;
        chips(level, e, 10, 0.05);
        return true;
    }

    /** where the Break of a pane struck at `at` from `from` sounds (shatter); the window's middle on the installer's face when `at` is not known */
    public static Vec3 breakPoint(Vec3 center, Direction back, double depth, @Nullable Vec3 at, @Nullable Vec3 from) {
        if (at == null) {
            return MirrorGeom.world(center, back, 0, 0, 0);
        }
        double[] l = MirrorGeom.local(center, back, at);
        double side = from != null ? MirrorGeom.local(center, back, from)[2] : l[2];
        double u = Math.max(-HALF_W, Math.min(HALF_W, l[0])), v = Math.max(-HALF_H, Math.min(HALF_H, l[1]));
        return MirrorGeom.world(center, back, u, v, side > -depth / 2 ? MirrorGeom.NEAR_SURFACE + BREAK_OUT : -depth - BREAK_OUT);
    }

    /**
     * A melee hit along eye -> its block hit (or `end`): on the canister before anything else, it goes off (its
     * ejection: no crack, no Break); on a mirror's glass, the pane cracks. True when it was the canister or a mirror at
     * all (the caller has nothing more to do with it). `input`: which melee it was, for MirrorDebug's table.
     */
    public static boolean melee(ServerLevel level, @Nullable Entity by, Vec3 eye, Vec3 end, BlockHitResult hit, String input) {
        Vec3 to = hit.getType() == HitResult.Type.BLOCK ? hit.getLocation() : end;
        CanisterHit c = canisterOnPath(level, eye, to);
        if (c != null) {
            BlackMirrorBlock.Glass before = glass(level, c.entry);
            boolean went = requestEject(level, c.entry.anchor(), Cause.SHOT, by);
            MirrorDebug.row(level, by, input, c.at, "CANISTER", before.name(), glass(level, c.entry).name(), went ? "ejection" : "refused",
                    went ? "m6s:s17_mirror_eject_piston @ valve (no Break)" : "none");
            return true;
        }
        if (hit.getType() != HitResult.Type.BLOCK || !(level.getBlockState(hit.getBlockPos()).getBlock() instanceof BlackMirrorBlock)) {
            if (MirrorDebug.on() && hit.getType() == HitResult.Type.BLOCK) {
                MirrorDebug.row(level, by, input, hit.getLocation(), "not a mirror: " + level.getBlockState(hit.getBlockPos()).getBlock(), "-", "-", "-", "-");
            }
            return false;
        }
        meleeBlock(level, by, eye, hit, input);
        return true;
    }

    /** each striker's last blow on a mirror: {game time, anchor} (one blow is taken once, however many events bring it) */
    private static final Map<UUID, long[]> LAST_BLOW = new HashMap<>();

    /**
     * A melee blow that met mirror cell hit.getBlockPos() at hit.getLocation() from `eye` (the canister already ruled
     * out): on the glass, the pane cracks (shatter: the Break once, on the first crack only); on the frame or the wall
     * round the window, nothing. True if it cracked. A second event of the same striker on the same mirror in the same
     * tick (one swing brought twice) is ignored.
     */
    public static boolean meleeBlock(ServerLevel level, @Nullable Entity by, Vec3 eye, BlockHitResult hit, String input) {
        BlockPos pos = hit.getBlockPos();
        Vec3 at = hit.getLocation();
        Entry e = entry(level, pos);
        Surface sf = surface(level, pos, hit.getDirection(), at);
        String part = (sf == null ? "?" : sf.part().name()) + " face=" + hit.getDirection().getName()
                + (e == null ? "" : String.format(java.util.Locale.ROOT, " w=%.2f", MirrorGeom.local(e.center, e.back, at)[2]));
        if (e == null) {
            MirrorDebug.row(level, by, input, at, part + " (no record)", "-", "-", "false", "none");
            return false;
        }
        BlackMirrorBlock.Glass before = glass(level, e);
        if (by != null) {
            long[] last = LAST_BLOW.get(by.getUUID());
            long now = level.getGameTime(), anchor = e.anchor().asLong();
            if (last != null && last[0] == now && last[1] == anchor) {
                MirrorDebug.row(level, by, input, at, part, before.name(), before.name(), "dup", "none: the same blow again this tick");
                return false;
            }
            LAST_BLOW.put(by.getUUID(), new long[]{now, anchor});
        }
        boolean onPane = onGlass(level, pos, at);
        boolean cracked = onPane && shatter(level, pos, at, eye);
        if (MirrorDebug.on()) {
            String sound = cracked ? "m6s:s17_mirror_break @ " + String.format(java.util.Locale.ROOT, "(%.3f %.3f %.3f)", lastBreak.x, lastBreak.y, lastBreak.z)
                    : !onPane ? "none: not the glass" : "none: the pane is " + before.name() + " (Break is the first crack's; no re-hit clip)";
            MirrorDebug.row(level, by, input, at, part, before.name(), glass(level, e).name(), String.valueOf(cracked), sound);
        }
        return cracked;
    }

    /** `gun` (a TACZ gun id) is one whose round cracks the pane on a direct hit */
    public static boolean cracksGlass(@Nullable ResourceLocation gun) {
        return gun != null && LAUNCHERS.contains(gun);
    }

    /**
     * A projectile's impact point `at` on block `pos`: if that is a mirror's glass, the pane cracks. For whoever
     * handles an allowed launcher's round (the Ash launcher's rule): the test is where it struck, nothing else.
     */
    public static boolean directHit(ServerLevel level, BlockPos pos, Vec3 at) {
        return onGlass(level, pos, at) && shatter(level, pos, at, null);
    }

    // ---------------------------------------------------------------- the canister: the glass thrown out

    /** what set the canister off (hand: the interact key's hold; shot: a bullet or a blow on it) */
    public enum Cause { HAND, SHOT }

    /**
     * The canister of the mirror at this cell goes off: the pressure goes now (Deployed_Piston, a puff at the valve),
     * the glass is thrown out POP ticks later ({@link #popDue}, a scheduled tick of the anchor: it survives a save).
     * Only a whole or cracked pane; a second request (two at once, a second pellet of the same shot, a second hand) is
     * refused. Nothing else happens: no damage, no blast, no team test (a teammate's shot sets it off too).
     */
    public static boolean requestEject(ServerLevel level, BlockPos pos, Cause cause, @Nullable Entity by) {
        Entry e = entry(level, pos);
        if (e == null) {
            return false;
        }
        BlackMirrorBlock.Glass g = glass(level, e);
        if (!g.ejectable()) {
            return false;
        }
        setGlass(level, e, g.cracked() ? BlackMirrorBlock.Glass.EJECTING_CRACKED : BlackMirrorBlock.Glass.EJECTING);
        e.ejectAt = level.getGameTime();
        data(level).setDirty();
        level.scheduleTick(e.anchor(), Siege.BLACK_MIRROR.get(), POP);
        Vec3 valve = MirrorGeom.world(e.center, e.back, MirrorGeom.VALVE);
        level.playSound(null, valve.x, valve.y, valve.z, M6S.S17_MIRROR_EJECT_PISTON.get(), SoundSource.BLOCKS, 1f, 1f);
        Direction r = MirrorGeom.right(e.back);
        for (int i = 0; i < 6; i++) {                      // the pressure going: a jet out of the valve, along the frame and off the wall
            double s = 0.08 + level.random.nextDouble() * 0.1;
            level.sendParticles(ParticleTypes.CLOUD, valve.x, valve.y, valve.z, 0, -r.getStepX() * s + e.back.getStepX() * 0.03,
                    0.01 + level.random.nextDouble() * 0.02, -r.getStepZ() * s + e.back.getStepZ() * 0.03, 1.0);
        }
        level.sendParticles(ParticleTypes.POOF, valve.x, valve.y, valve.z, 4, 0.04, 0.02, 0.04, 0.01);
        return true;
    }

    /**
     * The anchor's scheduled tick: the glass of a mirror going off is thrown out now (OPEN), its Deployed_Explosion's
     * four layers once, the pieces out of the far face and a few back. Late by more than LATE ticks (its chunk was
     * unloaded meanwhile): done without the sound and the pieces. Nothing if it is not going off.
     */
    public static void popDue(ServerLevel level, BlockPos anchor) {
        Entry e = data(level).mirrors.get(anchor.asLong());
        if (e == null || !glass(level, e).ejecting()) {
            return;
        }
        long late = e.ejectAt < 0 ? Long.MAX_VALUE : level.getGameTime() - (e.ejectAt + POP);
        setGlass(level, e, BlackMirrorBlock.Glass.OPEN);
        e.ejectAt = -1;
        data(level).setDirty();
        if (late > LATE) {
            return;
        }
        Vec3 mid = MirrorGeom.world(e.center, e.back, 0, 0, -e.depth / 2);
        explosionLayers(level, mid);
        BlockParticleOption shards = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACK_STAINED_GLASS.defaultBlockState());
        for (int i = 0; i < 28; i++) {                     // thrown out of the far face, fanned
            double u = (level.random.nextDouble() * 2 - 1) * HALF_W, v = (level.random.nextDouble() * 2 - 1) * HALF_H;
            Vec3 p = MirrorGeom.world(e.center, e.back, u, v, -e.depth);
            Vec3 d = MirrorGeom.world(Vec3.ZERO, e.back, u * 0.25, 0.08 + v * 0.3, -(0.25 + level.random.nextDouble() * 0.3));
            level.sendParticles(shards, p.x, p.y, p.z, 0, d.x, d.y, d.z, 1.0);
        }
        chips(level, e, 6, 0.08);
        level.sendParticles(ParticleTypes.POOF, mid.x, mid.y, mid.z, 6, 0.3, 0.1, 0.3, 0.02);
    }

    /**
     * A blow or a bullet along from -> to: the nearest canister it meets before anything that stops it goes off.
     * True if one did.
     */
    public static boolean canisterHit(ServerLevel level, Vec3 from, Vec3 to, @Nullable Entity by) {
        CanisterHit c = canisterOnPath(level, from, to);
        return c != null && requestEject(level, c.entry.anchor(), Cause.SHOT, by);
    }

    /** the canister a path meets first and where, nothing that stops a blow or a bullet before it */
    private record CanisterHit(Entry entry, Vec3 at) {
    }

    @Nullable
    private static CanisterHit canisterOnPath(ServerLevel level, Vec3 from, Vec3 to) {
        Data d = data(level);
        if (d.mirrors.isEmpty()) {
            return null;
        }
        Entry best = null;
        Vec3 bestAt = null;
        double bestD = Double.MAX_VALUE;
        AABB path = new AABB(from, to).inflate(1);
        for (Entry e : d.mirrors.values()) {
            AABB can = MirrorGeom.canister(e.center, e.back);
            if (!can.intersects(path)) {
                continue;
            }
            Optional<Vec3> at = can.clip(from, to);
            if (at.isPresent() && from.distanceToSqr(at.get()) < bestD) {
                best = e;
                bestAt = at.get();
                bestD = from.distanceToSqr(at.get());
            }
        }
        if (best == null || blocked(level, from, bestAt)) {
            return null;
        }
        return new CanisterHit(best, bestAt);
    }

    /** something a bullet or a blow stops at lies on from -> to (our wood and barricades, barriers, tacz:bullet_ignore do not) */
    private static boolean blocked(Level level, Vec3 from, Vec3 to) {
        double len = from.distanceTo(to);
        int steps = Math.max(1, (int) Math.ceil(len / 0.1));
        Vec3 step = to.subtract(from).scale(1.0 / steps);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        long last = Long.MIN_VALUE;
        Vec3 p = from;
        for (int i = 0; i < steps; i++, p = p.add(step)) {
            mp.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            if (mp.asLong() == last) {
                continue;
            }
            last = mp.asLong();
            BlockState s = level.getBlockState(mp);
            if (s.isAir() || Breakables.bulletPasses(s) || s.is(Blocks.BARRIER) || s.is(Breakables.BULLET_IGNORE)) {
                continue;
            }
            if (s.getCollisionShape(level, mp).clip(from, to, mp.immutable()) != null) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- bullets

    /**
     * What a TACZ bullet's trace meets in mirror cell `pos` (BlockRayTraceMixin, in place of the cell's whole shape):
     * the glass first stops every bullet; the wall left round the window goes by the wall it was (concrete and steel stop
     * it, wood lets it through but an Ash round and an explosive round meet it, and tacz-tweaks is given the wood to
     * pierce with its contact effects); through the open window, nothing. The cell's wall damage is Breakables.bulletPass's
     * (one path: nothing here damages).
     */
    @Nullable
    public static BlockHitResult bulletHit(BlockGetter level, Vec3 from, Vec3 to, BlockPos pos, BlockState state, boolean ash, boolean explosive, boolean tweaks) {
        BlackMirrorBlockEntity be = level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity b ? b : null;
        if (be == null || be.center() == null) {
            return Shapes.block().clip(from, to, pos);
        }
        BlackMirrorBlock.Glass g = state.getValue(BlackMirrorBlock.GLASS);
        BlockHitResult wh = be.wallShape().clip(from, to, pos);
        BlockHitResult gh = g.present() ? MirrorGeom.glassShape(be.center(), be.back(), be.depth(), pos).clip(from, to, pos) : null;
        double dw = wh == null ? Double.MAX_VALUE : from.distanceToSqr(wh.getLocation());
        double dg = gh == null ? Double.MAX_VALUE : from.distanceToSqr(gh.getLocation());
        if (gh != null && dg <= dw) {
            return gh;                                      // the glass: every bullet stops on it
        }
        if (wh == null) {
            return null;                                    // through the open window
        }
        if (!state.getValue(BlackMirrorBlock.WALL).wood() || ash || explosive) {
            return wh;
        }
        if (gh != null) {
            return gh;                                      // through the wood at the window's edge, and into the glass
        }
        return tweaks ? wh : null;
    }

    /** for tacz-tweaks: a bullet that met mirror cell `pos` at `hit` goes on (the wood round the window) or stops (the glass, concrete, steel) */
    public static boolean pierces(BlockGetter level, BlockHitResult hit, BlockState state, boolean explosive) {
        if (explosive || !state.getValue(BlackMirrorBlock.WALL).wood()) {
            return false;
        }
        if (state.getValue(BlackMirrorBlock.GLASS).present() && level.getBlockEntity(hit.getBlockPos()) instanceof BlackMirrorBlockEntity be && be.center() != null) {
            double[] l = MirrorGeom.local(be.center(), be.back(), hit.getLocation());
            return !(MirrorGeom.inWindow(l[0], l[1], 1e-3) && l[2] <= 1e-3 && l[2] >= -be.depth() - 1e-3);
        }
        return true;
    }

    /** what a bullet's step does in a mirror cell (Breakables.bulletPass) */
    public enum Through { MISS, WOOD, WOOD_THEN_GLASS, CONCRETE, STOP }

    public static Through through(BlockGetter level, BlockPos pos, BlockState state, Vec3 from, Vec3 to) {
        BlackMirrorBlock.Wall w = state.getValue(BlackMirrorBlock.WALL);
        BlockHitResult wh, gh = null;
        if (level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be && be.center() != null) {
            wh = be.wallShape().clip(from, to, pos);
            if (state.getValue(BlackMirrorBlock.GLASS).present()) {
                gh = MirrorGeom.glassShape(be.center(), be.back(), be.depth(), pos).clip(from, to, pos);
            }
        } else {
            wh = Shapes.block().clip(from, to, pos);
        }
        if (wh == null && gh == null) {
            return Through.MISS;                            // through the open window
        }
        if (gh != null && (wh == null || from.distanceToSqr(gh.getLocation()) <= from.distanceToSqr(wh.getLocation()))) {
            return Through.STOP;                            // the glass first
        }
        if (w.steel()) {
            return Through.STOP;
        }
        if (!w.wood()) {
            return Through.CONCRETE;
        }
        return gh != null ? Through.WOOD_THEN_GLASS : Through.WOOD;
    }

    /** damage that has not reached the next crack stage on a mirror cell's wall, per cell */
    private static final Map<ResourceKey<Level>, Long2FloatOpenHashMap> PENDING = new HashMap<>();

    /**
     * Bullets on what is left of a breakable wall round the window (Breakables.bulletPass): its crack stages go on as
     * that wall's would, to the last one (3) and no further: bullets alone never take a cut cell, and with it the mirror,
     * out of the wall (a charge or a blast does: Breakables).
     */
    public static void damageHost(ServerLevel level, BlockPos pos, float amount) {
        Entry e = entry(level, pos);
        BlockState host = e == null ? null : e.cells.get(pos);
        if (host == null || amount <= 0 || !(host.getBlock() instanceof BreakableBlock b) || !host.hasProperty(BreakableBlock.CRACK)) {
            return;
        }
        Long2FloatOpenHashMap pending = PENDING.computeIfAbsent(level.dimension(), k -> new Long2FloatOpenHashMap());
        float stage = b.kind.hp / 4f, acc = pending.get(pos.asLong()) + amount;
        int crack = host.getValue(BreakableBlock.CRACK), was = crack;
        while (acc >= stage && crack < 3) {
            acc -= stage;
            crack++;
        }
        pending.put(pos.asLong(), crack >= 3 ? 0 : acc);
        if (crack != was) {
            BlockState now = host.setValue(BreakableBlock.CRACK, crack);
            e.cells.put(pos.immutable(), now);
            data(level).setDirty();
            if (level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be) {
                be.host(now);
                BlockState s = level.getBlockState(pos);
                level.sendBlockUpdated(pos, s, s, 3);
            }
        }
    }

    /**
     * A TACZ bullet's step this tick (BulletPierceMixin, as Breakables.bulletPass). The canister it meets first, before
     * anything that stops it, goes off (any bullet, any team: the canister is a thing on the wall that a shot sets
     * off). A round of one of LAUNCHERS whose path first meets a mirror's glass cracks it (not an Ash round: AshRounds
     * has its own hit). Whatever else the round does (its own blast) is TACZ's and is not touched here.
     */
    public static void bulletStep(ServerLevel level, @Nullable ResourceLocation gun, Vec3 from, Vec3 motion, boolean ash, @Nullable Entity shooter) {
        double len = motion.length();
        if (len < 1e-4 || data(level).mirrors.isEmpty()) {
            return;
        }
        Vec3 to = from.add(motion);
        if (canisterHit(level, from, to, shooter) || ash || !cracksGlass(gun)) {
            return;
        }
        int steps = (int) Math.ceil(len / 0.2);
        Vec3 step = motion.scale(1.0 / steps), p = from;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        long last = Long.MIN_VALUE;
        for (int i = 0; i <= steps; i++, p = p.add(step)) {
            mp.set(Math.floor(p.x), Math.floor(p.y), Math.floor(p.z));
            if (mp.asLong() == last) {
                continue;
            }
            last = mp.asLong();
            BlockState s = level.getBlockState(mp);
            if (s.getBlock() instanceof BlackMirrorBlock) {
                BlockPos cell = mp.immutable();
                BlockHitResult h = bulletHit(level, from.subtract(step), to, cell, s, false, true, true);
                if (h != null && onGlass(level, cell, h.getLocation())) {
                    directHit(level, cell, h.getLocation());
                    return;
                }
                if (h != null) {
                    return;                                 // the wall round it (a launcher's round meets even wood)
                }
                continue;                                   // through the open window
            }
            // what a TACZ bullet flies on through (BlockRayTraceMixin); anything else stops it before the mirror
            if (!s.isAir() && !Breakables.bulletPasses(s) && !s.is(Blocks.BARRIER) && !s.is(Breakables.BULLET_IGNORE)
                    && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }
        }
    }

    // ---------------------------------------------------------------- the canister worked by hand (the interact key)

    /** each player's canister hold: the anchor of the mirror it works */
    private static final Map<UUID, HoldJob<BlockPos>> EJECTS = new HashMap<>();
    /** each player's hold's cue number (its start and stop messages: client/MirrorClient's hands on the canister) */
    private static final Map<UUID, Integer> EJECT_CUE = new HashMap<>();

    /**
     * The canister of a mirror this player's look meets within EJECT_REACH before any block (so: from the mirror's back),
     * whose glass can still be thrown out: that mirror's anchor cell, else null. Either side (the client's prompt).
     */
    @Nullable
    public static BlockPos aimedCanister(Level level, Player p) {
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(EJECT_REACH));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        double limit = block.getType() == HitResult.Type.BLOCK ? eye.distanceToSqr(block.getLocation()) : Double.MAX_VALUE;
        BlockPos best = null;
        double bestD = limit;
        for (BlackMirrorBlockEntity be : anchorsNear(level, BlockPos.containing(eye), 3, 3)) {
            if (!be.getBlockState().getValue(BlackMirrorBlock.GLASS).ejectable()) {
                continue;
            }
            Optional<Vec3> at = MirrorGeom.canister(be.center(), be.back()).inflate(0.03).clip(eye, end);
            if (at.isPresent() && eye.distanceToSqr(at.get()) < bestD) {
                best = be.getBlockPos();
                bestD = eye.distanceToSqr(at.get());
            }
        }
        return best;
    }

    public static boolean busy(Player p) {
        return EJECTS.containsKey(p.getUUID());
    }

    /**
     * The interact key went down on a canister (siege/Interact): the hold, EJECT_HOLD ticks on the shared gauge, kept
     * going while the key is down, the look on the same canister and the glass still in. The hands go onto it on every
     * client from the hold's start message (Cues.MIRROR_EJECT: no clip of its own; the set has no sound for working the
     * canister), on the valve by EJECT_CONTACT. Done: the canister goes off (requestEject); let go: nothing.
     */
    public static void startEject(ServerPlayer p, BlockPos anchor) {
        ServerLevel level = p.serverLevel();
        Entry e = data(level).mirrors.get(anchor.asLong());
        if (e == null || busy(p)) {
            return;
        }
        HoldJob<BlockPos> job = HoldJob.gauged(p, anchor.immutable(), EJECT_HOLD, "mirror_eject");
        job.check(j -> {
                    Entry now = data(level).mirrors.get(anchor.asLong());
                    if (now == null || !glass(level, now).ejectable()) {
                        return HoldJob.End.DROPPED;
                    }
                    return !Interact.held(p) || !p.isAlive() || !anchor.equals(aimedCanister(level, p)) ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    endEject(p, job, false);
                    requestEject(level, anchor, Cause.HAND, p);
                })
                .ended(end -> endEject(p, job, end == HoldJob.End.CANCELLED));
        EJECTS.put(p.getUUID(), job);
        int attempt = Cues.nextAttempt();
        EJECT_CUE.put(p.getUUID(), attempt);
        Vec3 valve = MirrorGeom.world(e.center, e.back, MirrorGeom.VALVE);
        com.portvalkyrie.m6s.net.M6SNet.sendAround(p, com.portvalkyrie.m6s.net.CueMessage.start(p.getId(), attempt, Cues.MIRROR_EJECT, valve.x, valve.y, valve.z));
    }

    private static void endEject(ServerPlayer p, HoldJob<BlockPos> job, boolean cancelled) {
        if (EJECTS.get(p.getUUID()) == job) {
            EJECTS.remove(p.getUUID());
        }
        job.closeGauge(cancelled);
        Integer attempt = EJECT_CUE.remove(p.getUUID());
        if (attempt != null) {
            com.portvalkyrie.m6s.net.M6SNet.sendAround(p, com.portvalkyrie.m6s.net.CueMessage.stop(p.getId(), attempt, cancelled));
        }
    }

    // ---------------------------------------------------------------- gone

    /**
     * The device destroyed with the wall round it opened at cell `pos` (a charge's hole, a blast that takes that wall):
     * that cell to air and kept as a broken wall cell (WallHoles), the other cells their wall again as it is (a charge's
     * hole or the blast goes on through them as through that wall), the dark glass's pieces, its Destruction clip (both
     * layers) unless quiet. True if there was a mirror there.
     */
    public static boolean destroy(ServerLevel level, BlockPos pos, boolean quiet) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BlackMirrorBlock)) {
            return false;
        }
        Entry e = data(level).at(pos);
        if (e == null) {                                    // a cell nobody recorded: it goes, as a wall would
            Breakables.breakEffect(level, pos, s, true);
            level.removeBlock(pos, false);
            return true;
        }
        boolean glass = glass(level, e).present();
        data(level).remove(e);                              // first: the cells' own onRemove then finds nothing to do
        for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
            BlockState cs = level.getBlockState(c.getKey());
            if (!(cs.getBlock() instanceof BlackMirrorBlock)) {
                continue;
            }
            if (SoftWall.is(c.getValue())) {                // 시범 벽이던 칸: 벽과 기록을 돌려놓음 (뚫린 칸은 아래에서 엶)
                SoftWall.restore(level, c.getKey(), c.getValue(), e.soft.get(c.getKey()));
            } else if (c.getKey().equals(pos)) {
                Breakables.breakEffect(level, c.getKey(), c.getValue(), true);
                level.removeBlock(c.getKey(), false);
                WallHoles.broken(level, c.getKey(), c.getValue().getBlock() instanceof BreakableBlock b && b.kind == BreakableBlock.Kind.WOOD);
            } else {
                level.setBlock(c.getKey(), c.getValue(), 3);
            }
        }
        if (SoftWall.is(level.getBlockState(pos))) {
            // 뚫린 칸이 시범 벽: 모든 칸이 벽으로 돌아온 뒤 그 벽 규칙대로 엶(블록은 남고 기록이 비워짐). 강철이 있는 칸은
            // 하드 브리치만 여기까지 오므로(Breakables.canBreak, blast) 강철도 함께. 소리는 거울 것만(조용히)
            SoftWall.breach(level, pos, true, true);
        }
        if (glass) {
            chips(level, e, 14, 0.1);
        }
        if (!quiet) {
            Vec3 at = MirrorGeom.world(e.center, e.back, 0, 0, -e.depth / 2);
            level.playSound(null, at.x, at.y, at.z, M6S.S17_MIRROR_DESTRUCTION_A.get(), SoundSource.BLOCKS, 1f, 1f);
            level.playSound(null, at.x, at.y, at.z, M6S.S17_MIRROR_DESTRUCTION_B.get(), SoundSource.BLOCKS, 1f, 1f);
        }
        return true;
    }

    /**
     * One cell of a mirror was replaced by something that is not BlackMirror's doing (BlackMirrorBlock.onRemove): the
     * round's rebuild writing the wall back, or a creative player breaking it. The mirror is over. Overwritten: the
     * other cells get the wall they were, whole. To air: the other cells go to air too and nothing is restored
     * (but a cell that was a pilot soft wall always gets its wall and record back: SoftWall.restore).
     */
    static void cellGone(Level level, BlockPos pos, BlockState state, BlockState now) {
        if (!(level instanceof ServerLevel sl)) {
            return;
        }
        Entry e = data(sl).at(pos);
        if (e == null) {
            return;                                         // BlackMirror's own doing (destroy, roundStart), or one nobody recorded
        }
        data(sl).remove(e);
        for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
            if (!c.getKey().equals(pos) && level.getBlockState(c.getKey()).getBlock() instanceof BlackMirrorBlock) {
                if (SoftWall.is(c.getValue())) {            // 시범 벽이던 칸: 지워진 칸이 공기여도 벽으로 돌려놓음
                    SoftWall.restore(sl, c.getKey(), c.getValue(), e.soft.get(c.getKey()));
                    continue;
                }
                level.setBlock(c.getKey(), now.isAir() ? Blocks.AIR.defaultBlockState() : whole(c.getValue()), 3);
            }
        }
    }

    /** a round begins: every mirror still standing gives its cells back as the wall they were, whole */
    public static void roundStart(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            Data d = data(level);
            if (d.mirrors.isEmpty()) {
                continue;
            }
            List<Entry> all = new ArrayList<>();
            for (Entry e : new ArrayList<>(d.mirrors.values())) {
                if (e.cells.keySet().stream().allMatch(level::isLoaded)) {
                    all.add(e);
                }                                           // (one in a chunk that is not loaded keeps its record for the next round)
            }
            for (Entry e : all) {
                d.remove(e);                                // first: the cells' own onRemove then finds nothing to do
            }
            for (Entry e : all) {
                for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
                    if (!(level.getBlockState(c.getKey()).getBlock() instanceof BlackMirrorBlock)) {
                        continue;
                    }
                    if (SoftWall.is(c.getValue())) {        // 시범 벽: 기록째 돌려놓음 (바로 뒤의 SoftWall.roundStart가 온전하게 만듦)
                        SoftWall.restore(level, c.getKey(), c.getValue(), e.soft.get(c.getKey()));
                    } else {
                        level.setBlock(c.getKey(), whole(c.getValue()), 3);
                    }
                }
                Long2FloatOpenHashMap pending = PENDING.get(level.dimension());
                if (pending != null) {
                    e.cells.keySet().forEach(c -> pending.remove(c.asLong()));
                }
            }
            // steel put back beside steel: its panel's rails and ram are laid again from what is round it
            for (Entry e : all) {
                for (BlockPos c : e.cells.keySet()) {
                    BlockState st = level.isLoaded(c) ? level.getBlockState(c) : null;
                    if (st != null && st.getBlock() instanceof ReinforcedWallBlock rw) {
                        BlockState fixed = rw.shaped(st, level, c);
                        if (fixed != st) {
                            level.setBlock(c, fixed, 3);
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- ticks

    @Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class Events {
        private Events() {
        }

        /** the canister holds, one tick each */
        @SubscribeEvent
        public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
            if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p) {
                HoldJob<BlockPos> j = EJECTS.get(p.getUUID());
                if (j != null) {
                    j.tick();
                }
            }
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            HoldJob<BlockPos> j = EJECTS.remove(event.getEntity().getUUID());
            if (j != null) {
                j.stop(HoldJob.End.DROPPED);
            }
            EJECT_CUE.remove(event.getEntity().getUUID());
            LAST_BLOW.remove(event.getEntity().getUUID());
        }

        /**
         * Once a second per level: a mirror read from an older save gets its cells' block entities written (its centre,
         * the anchor, the walls they were) as soon as all its cells are loaded; a canister whose pop was missed (its
         * scheduled tick lost with a world edit) is done, silently.
         */
        @SubscribeEvent
        public static void onLevelTick(TickEvent.LevelTickEvent event) {
            if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || level.getGameTime() % 20 != 7) {
                return;
            }
            Data d = level.getDataStorage().get(t -> Data.load(level, t), NAME);
            if (d == null || d.mirrors.isEmpty()) {
                return;
            }
            for (Entry e : new ArrayList<>(d.mirrors.values())) {
                if (!e.cells.keySet().stream().allMatch(level::isLoaded)) {
                    continue;
                }
                if (e.retire) {         // 한 칸 두께 하우징이던 거울: 칸마다 벽(과 떠 둔 기록)을 돌려놓고 끝냄
                    d.remove(e);        // first: the cells' own onRemove then finds nothing to do
                    for (Map.Entry<BlockPos, BlockState> c : e.cells.entrySet()) {
                        if (!(level.getBlockState(c.getKey()).getBlock() instanceof BlackMirrorBlock)) {
                            continue;
                        }
                        if (SoftWall.is(c.getValue())) {
                            SoftWall.restore(level, c.getKey(), c.getValue(), e.soft.get(c.getKey()));
                        } else {
                            level.setBlock(c.getKey(), c.getValue(), 3);
                        }
                    }
                    continue;
                }
                if (e.pending) {
                    writeCells(level, e);
                    e.pending = false;
                    d.setDirty();
                }
                if (e.ejectAt >= 0 && level.getGameTime() > e.ejectAt + POP + 2 * LATE) {
                    popDue(level, e.anchor());
                }
            }
        }

        @SubscribeEvent
        public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
            EJECTS.clear();
            EJECT_CUE.clear();
            PENDING.clear();
            LAST_BLOW.clear();
        }
    }
}
