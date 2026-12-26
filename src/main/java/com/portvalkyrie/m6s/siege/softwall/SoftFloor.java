package com.portvalkyrie.m6s.siege.softwall;

import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.FloorBlock;
import com.portvalkyrie.m6s.siege.FloorJoistsBlock;
import com.portvalkyrie.m6s.siege.Siege;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 조금씩 뜯기는 마루. 한 칸은 상판(y 15~16), 부서지지 않는 장선, 하판(y 0~1)으로 되어 있고 두 판이 8 x 8 조각으로 부서짐.
 * 온전한 칸은 FloorBlock 그대로이고, 처음 맞을 때 남은 조각을 든 장선 블록(SoftFloorBlockEntity)으로 바뀜.
 * 그래서 맵 자료와 라운드 복구(바닥을 다시 채움)는 손댈 것이 없음. 총기별 구멍 크기는 소프트월과 같음 (SoftWallProfiles).
 */
public final class SoftFloor {
    public static final int Z = SoftWallCore.Z, PIECES = 2 * Z * Z, BOTTOM = 0, TOP = 1;
    /** 4조각마다 장선 양쪽에 걸친 두 열을 지지 */
    private static final int JOIST_STEP = Z / 2;
    /** 장선 사이 틈보다 넓은 것은 어디로도 빠지지 않음 (조각 수) */
    static final int WIDEST = 2;
    /** 두 판에 함께 주는 피해 (폭발), 그때 먼 판이 더 먼 것으로 치는 거리 (픽셀) */
    private static final int BOTH = 3, FAR = 4;
    /** 판의 가운데 높이 (블록) */
    private static final double[] PLANE = {0.5 / 16, 15.5 / 16};
    private static final AtomicLong STAMP = new AtomicLong();

    private SoftFloor() {
    }

    static int at(int layer, int x, int z) {
        return (layer * Z + z) * Z + x;
    }

    static long stamp() {
        return STAMP.get();
    }

    static void bump() {
        STAMP.incrementAndGet();
    }

    /** 뜯기는 마루: 온전한 칸이거나 장선이 드러난 칸 */
    public static boolean is(BlockState s) {
        return s.getBlock() instanceof FloorJoistsBlock || FloorJoistsBlock.woodOf(s) != null;
    }

    @Nullable
    private static SoftFloorBlockEntity be(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof SoftFloorBlockEntity b ? b : null;
    }

    /** 장선이 드러났지만 판 조각이 남은 칸 */
    public static boolean partial(BlockGetter level, BlockPos pos) {
        SoftFloorBlockEntity b = be(level, pos);
        return b != null && b.any();
    }

    /** 하판 가운데 네 조각이 남아 밑에 등을 매달 수 있음 */
    public static boolean hangs(BlockGetter level, BlockPos pos) {
        SoftFloorBlockEntity b = be(level, pos);
        return b != null && b.hangs();
    }

    /** 조각이 있음. 온전한 마루는 모두 있고, 마루가 아닌 칸은 false */
    private static boolean piece(BlockGetter level, BlockPos pos, int layer, int x, int z) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof FloorJoistsBlock) {
            SoftFloorBlockEntity b = be(level, pos);
            return b != null && b.has(layer, x, z);
        }
        return FloorJoistsBlock.woodOf(s) != null;
    }

    private static boolean joist(BlockState s, int x, int z) {
        int u = s.getValue(FloorJoistsBlock.AXIS) == Direction.Axis.X ? x : z;
        int column = u % JOIST_STEP;
        return column == 1 || column == 2;
    }

    // ---- 모양

    private static void slab(BitSetDiscreteVoxelShape d, int x, int z, int layer) {
        int y = layer == TOP ? 15 : 0;
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                d.fill(x * 4 + i, y, z * 4 + j);
            }
        }
    }

    private static VoxelShape boards(java.util.function.IntPredicate there) {
        BitSetDiscreteVoxelShape d = new BitSetDiscreteVoxelShape(32, 16, 32);
        for (int l = 0; l < 2; l++) {
            for (int z = 0; z < Z; z++) {
                for (int x = 0; x < Z; x++) {
                    if (there.test(at(l, x, z))) {
                        slab(d, x, z, l);
                    }
                }
            }
        }
        VoxelShape v = SoftWall.voxels(d);
        if (v != null) {
            return v;
        }
        v = Shapes.empty();
        for (int l = 0; l < 2; l++) {
            boolean[] m = new boolean[Z * Z];
            for (int i = 0; i < m.length; i++) {
                m[i] = there.test(l * Z * Z + i);
            }
            for (int[] r : SoftWallCore.rects(m, Z)) {
                v = Shapes.or(v, Shapes.box(r[0] / 8.0, l * 15 / 16.0, r[1] / 8.0, r[2] / 8.0, (l * 15 + 1) / 16.0, r[3] / 8.0));
            }
        }
        return v;
    }

    static VoxelShape makeShape(SoftFloorBlockEntity b, BlockState s) {
        return Shapes.or(FloorJoistsBlock.bulletShape(s), boards(i -> b.hp[i] > 0));
    }

    /** 남은 조각과 장선 그대로의 모양. 조각이 없으면 null */
    @Nullable
    public static VoxelShape shape(BlockState s, BlockGetter level, BlockPos pos) {
        SoftFloorBlockEntity b = be(level, pos);
        return b == null || !b.any() ? null : b.shape(s);
    }

    /**
     * 떨어지는 물건(너비 width)이 만나는 모양. 물건보다 좁은 구멍은 막힌 것으로 침: 점으로 움직임을 재는 투척물이
     * 총알 구멍으로 새지 않게 함. 조각이 없는 칸은 null (장선만)
     */
    @Nullable
    public static VoxelShape closed(BlockState s, BlockGetter level, BlockPos pos, double width) {
        SoftFloorBlockEntity b = be(level, pos);
        if (b == null || !b.any()) {
            return null;
        }
        int k = Math.max(1, Math.min(WIDEST + 1, (int) Math.ceil(width * Z - 1e-6)));
        return b.closed(k, () -> {
            boolean[][] pass = {through(level, pos, BOTTOM, k), through(level, pos, TOP, k)};
            return Shapes.or(FloorJoistsBlock.bulletShape(s), boards(i -> !pass[i / (Z * Z)][i % (Z * Z)]));
        });
    }

    /** 한 변이 k조각인 네모가 통째로 들어가는 구멍에 속한 조각들. 옆 칸의 구멍까지 이어서 봄 */
    private static boolean[] through(BlockGetter level, BlockPos pos, int layer, int k) {
        int n = 3 * Z;
        boolean[] open = new boolean[n * n], out = new boolean[Z * Z];
        for (int cz = 0; cz < 3; cz++) {
            for (int cx = 0; cx < 3; cx++) {
                BlockPos p = pos.offset(cx - 1, 0, cz - 1);
                BlockState s = level.getBlockState(p);
                if (!(s.getBlock() instanceof FloorJoistsBlock)) {
                    continue;
                }
                for (int z = 0; z < Z; z++) {
                    for (int x = 0; x < Z; x++) {
                        open[(cz * Z + z) * n + cx * Z + x] = !joist(s, x, z) && !piece(level, p, layer, x, z);
                    }
                }
            }
        }
        if (k > WIDEST) {
            return out;
        }
        for (int z = Z - k + 1; z < 2 * Z; z++) {
            for (int x = Z - k + 1; x < 2 * Z; x++) {
                boolean fits = true;
                for (int i = 0; fits && i < k * k; i++) {
                    fits = open[(z + i / k) * n + x + i % k];
                }
                for (int i = 0; fits && i < k * k; i++) {
                    int zz = z + i / k - Z, xx = x + i % k - Z;
                    if (zz >= 0 && zz < Z && xx >= 0 && xx < Z) {
                        out[zz * Z + xx] = true;
                    }
                }
            }
        }
        return out;
    }

    /** 폭발탄이 처음 닿는 곳: 남은 판이나 장선. 뚫린 곳으로 지나면 null */
    @Nullable
    public static BlockHitResult firstContact(BlockGetter level, BlockPos pos, BlockState s, Vec3 from, Vec3 to) {
        VoxelShape v = shape(s, level, pos);
        return (v == null ? FloorJoistsBlock.bulletShape(s) : v).clip(from, to, pos);
    }

    /** 가스가 위(상판)나 아래(하판)로 새지 못함: 뚫린 조각이 네 개보다 적음 */
    public static boolean gasShut(BlockGetter level, BlockPos pos, Direction d) {
        SoftFloorBlockEntity b = be(level, pos);
        if (b == null || !b.any() || d.getAxis() != Direction.Axis.Y) {
            return false;
        }
        int gone = 0, l = d == Direction.UP ? TOP : BOTTOM;
        for (int i = 0; i < Z * Z; i++) {
            gone += b.hp[l * Z * Z + i] <= 0 ? 1 : 0;
        }
        return gone < 4;
    }

    /** 탄흔이 놓인 판 조각이 사라짐 (mixin/BulletHoleMixin) */
    public static boolean decalGone(Level level, BlockPos pos, Vec3 at) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof FloorJoistsBlock)) {
            return false;
        }
        double x = at.x - pos.getX(), y = at.y - pos.getY(), z = at.z - pos.getZ();
        VoxelShape v = shape(s, level, pos);
        for (net.minecraft.world.phys.AABB a : (v == null ? FloorJoistsBlock.bulletShape(s) : v).toAabbs()) {
            if (a.inflate(0.1).contains(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    // ---- 총알

    /**
     * 이번 틱의 총알 걸음(from -> from + motion) 가운데 a -> b 사이의 마루 칸들. 판을 지나면 그 판의 맞은 자리만 뜯고
     * 계속 날아감. 장선에 막히면 true. 판의 가운데 면을 지난 틱에만 세므로 한 판에 두 번 맞지 않음
     */
    public static boolean between(ServerLevel level, Vec3 a, Vec3 b, Vec3 from, Vec3 motion, Breakables.BulletWall w) {
        Vec3 to = from.add(motion);
        Boolean stop = BlockGetter.traverseBlocks(a, b, w, (bw, p) -> {
            if (!is(level.getBlockState(p)) || !bw.softSeen.add(p.asLong())) {
                return null;
            }
            return bullet(level, p.immutable(), from, to, bw) ? Boolean.TRUE : null;
        }, bw -> null);
        return stop != null;
    }

    private static boolean bullet(ServerLevel level, BlockPos pos, Vec3 from, Vec3 to, Breakables.BulletWall w) {
        if (w.soft == null) {
            w.soft = SoftWall.profile(w);
        }
        SoftWallCore.Bullet b = w.soft;
        Vec3 d = to.subtract(from);
        boolean down = d.y < 0;
        BlockState s = level.getBlockState(pos), steel = FloorJoistsBlock.bare(level, pos, s);
        BlockHitResult beam = FloorJoistsBlock.bulletShape(steel).clip(from, to, pos);
        double stop = beam == null ? Double.MAX_VALUE : beam.getLocation().distanceTo(from) / d.length();
        SoftWallCore.Area hole = new SoftWallCore.Area(b.rCore, b.rRing, b.sCore, b.sRing, 0, 0, 0.6);
        LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
        boolean hit = false;
        for (int i = 0; i < 2 && Math.abs(d.y) > 1e-9; i++) {
            int layer = down ? 1 - i : i;
            double t = (pos.getY() + PLANE[layer] - from.y) / d.y;
            // 장선 윗날개는 상판과 같은 높이라, 거기 막힌 총알도 상판은 뚫은 것으로 셈
            double most = beam != null && layer == TOP && down && beam.getLocation().y > pos.getY() + 15 / 16.0 - 1e-6 ? Double.MAX_VALUE : stop;
            if (t < 0 || t >= 1 || t > most) {
                continue;
            }
            Vec3 at = from.add(d.scale(t));
            if ((int) Math.floor(at.x) != pos.getX() || (int) Math.floor(at.z) != pos.getZ()) {
                continue;
            }
            int x = (int) ((at.x - pos.getX()) * Z), z = (int) ((at.z - pos.getZ()) * Z);
            if (piece(level, pos, layer, x, z)) {
                hit = true;
                chips(level, s, at, b.sCore > 0 ? 5 : 2);
                sphere(level, at, hole, 1 << layer, changed);
            } else if (b.edges) {          // 산탄은 이미 난 구멍의 가장자리도 뜯음
                sphere(level, at, new SoftWallCore.Area(0, b.rRing, 0, b.sRing, 0, 0, 0.6), 1 << layer, changed);
            }
        }
        if (hit) {
            Vec3 at = from.add(d.scale(0.5));
            level.playSound(null, at.x, pos.getY() + 0.5, at.z, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.6f, 1f);
            if (w.floorY != pos.getY()) {      // 비스듬히 두 칸을 지나도 마루 한 장으로 셈
                w.floorY = pos.getY();
                w.factor *= 0.5f;          // 마루 한 장을 지난 총알은 다음 벽에 절반만
            }
        }
        settle(level, changed);
        return beam != null && level.getBlockState(pos).getBlock() instanceof FloorJoistsBlock;
    }

    private static void chips(ServerLevel level, BlockState s, Vec3 at, int n) {
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, FloorJoistsBlock.boardsOf(s)), at.x, at.y, at.z, n, 0.03, 0.03, 0.03, 0.05);
    }

    // ---- 피해

    /** 둥근 피해를 고른 판(비트 0 하판, 1 상판)에 줌. 조각이 깎인 칸을 changed에 모음 */
    private static void sphere(ServerLevel level, Vec3 c, SoftWallCore.Area A, int layers, LongLinkedOpenHashSet changed) {
        if (A.sCore <= 0 && A.sRing <= 0) {
            return;
        }
        double R = A.rRing / 16 + 1e-6;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = (int) Math.floor(c.y - R); y <= (int) Math.floor(c.y + R); y++) {
            for (int x = (int) Math.floor(c.x - R); x <= (int) Math.floor(c.x + R); x++) {
                for (int z = (int) Math.floor(c.z - R); z <= (int) Math.floor(c.z + R); z++) {
                    if (is(level.getBlockState(p.set(x, y, z)))) {
                        cell(level, p.immutable(), (c.x - x) * 16, (c.y - y) * 16, (c.z - z) * 16, A, layers, changed);
                    }
                }
            }
        }
    }

    private static void cell(ServerLevel level, BlockPos pos, double x, double y, double z, SoftWallCore.Area A, int layers, LongLinkedOpenHashSet changed) {
        SoftFloorBlockEntity b = be(level, pos);
        if (b != null && !b.any()) {
            return;
        }
        for (int l = 0; l < 2; l++) {
            double dn = y - PLANE[l] * 16;
            if (layers == BOTH) {          // 폭압은 얇은 마루를 함께 뚫음: 먼 판은 가까운 판보다 조금만 덜 뜯김
                double near = Math.min(Math.abs(y - PLANE[BOTTOM] * 16), Math.abs(y - PLANE[TOP] * 16));
                dn = Math.min(Math.abs(dn), near + FAR);
            }
            if ((layers & 1 << l) == 0 || Math.abs(dn) > A.nMax) {
                continue;
            }
            for (int i = 0; i < Z * Z; i++) {
                double dx = SoftWallCore.gap(x, i % Z * 2, i % Z * 2 + 2), dz = SoftWallCore.gap(z, i / Z * 2, i / Z * 2 + 2);
                double d2 = dx * dx + dz * dz + dn * dn;
                int dmg = d2 <= A.rCore * A.rCore ? A.sCore : d2 <= A.rRing * A.rRing ? A.sRing : 0;
                if (dmg <= 0) {
                    continue;
                }
                if (b == null) {
                    b = open(level, pos);
                    if (b == null) {
                        return;
                    }
                }
                int k = l * Z * Z + i;
                if (b.hp[k] > 0) {
                    b.hp[k] = (byte) Math.max(0, b.hp[k] - dmg);
                    changed.add(pos.asLong());
                }
            }
        }
    }

    /** 온전한 마루를 조각이 가득한 장선 칸으로 바꿈 */
    @Nullable
    private static SoftFloorBlockEntity open(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (FloorJoistsBlock.woodOf(s) != null) {
            // 조각을 채운 뒤에 이웃에 알림: 먼저 알리면 빈 장선으로 보여 밑의 등이 떨어짐
            BlockState joists = FloorJoistsBlock.bare(level, pos, s);
            level.setBlock(pos, joists, 2 | 16);
            SoftFloorBlockEntity b = be(level, pos);
            if (b != null) {
                b.fill();
            }
            level.updateNeighborsAt(pos, joists.getBlock());
            joists.updateNeighbourShapes(level, pos, 3);
            return b;
        }
        return be(level, pos);
    }

    /**
     * 매달린 데 없이 떠 있는 조각을 떨어뜨리고, 바뀐 칸을 한 번씩만 보냄. 조각은 같은 판의 조각을 따라 장선이나
     * 온전한 마루, 단단한 옆 블록에 닿아야 버팀
     */
    private static void settle(ServerLevel level, LongLinkedOpenHashSet changed) {
        if (changed.isEmpty()) {
            return;
        }
        LongLinkedOpenHashSet around = new LongLinkedOpenHashSet(changed);
        for (long l : changed) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                around.add(BlockPos.of(l).relative(d).asLong());
            }
        }
        java.util.HashSet<Node> held = new java.util.HashSet<>();
        for (long l : around) {
            BlockPos pos = BlockPos.of(l);
            SoftFloorBlockEntity b = be(level, pos);
            if (b == null || !b.any()) {
                continue;
            }
            for (int i = 0; i < PIECES; i++) {
                Node n = new Node(pos, i / (Z * Z), i % Z, i / Z % Z);
                if (b.hp[i] <= 0 || held.contains(n)) {
                    continue;
                }
                java.util.LinkedHashSet<Node> part = new java.util.LinkedHashSet<>();
                if (anchored(level, n, part)) {
                    held.addAll(part);
                    continue;
                }
                for (Node q : part) {
                    SoftFloorBlockEntity o = be(level, q.pos);
                    if (o != null) {
                        o.hp[at(q.layer, q.x, q.z)] = 0;
                        changed.add(q.pos.asLong());
                    }
                }
                Vec3 c = Vec3.atLowerCornerOf(pos).add((n.x + 0.5) / Z, PLANE[n.layer], (n.z + 0.5) / Z);
                chips(level, level.getBlockState(pos), c, Math.min(8, 1 + part.size()));
            }
        }
        for (long l : changed) {
            SoftFloorBlockEntity b = be(level, BlockPos.of(l));
            if (b != null) {
                b.changed();
            }
        }
    }

    private record Node(BlockPos pos, int layer, int x, int z) {
    }

    private static boolean anchored(ServerLevel level, Node start, java.util.LinkedHashSet<Node> part) {
        ArrayDeque<Node> todo = new ArrayDeque<>();
        todo.add(start);
        part.add(start);
        boolean held = false;
        while (!todo.isEmpty()) {
            Node n = todo.poll();
            if (joist(level.getBlockState(n.pos), n.x, n.z)) {
                held = true;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = n.x + d.getStepX(), z = n.z + d.getStepZ();
                BlockPos p = x < 0 || x >= Z || z < 0 || z >= Z ? n.pos.relative(d) : n.pos;
                Node q = new Node(p, n.layer, x & Z - 1, z & Z - 1);
                BlockState s = level.getBlockState(p);
                if (!(s.getBlock() instanceof FloorJoistsBlock)) {
                    held |= !s.isAir() && !s.getCollisionShape(level, p).isEmpty();
                } else if (piece(level, p, q.layer, q.x, q.z) && part.add(q)) {
                    todo.add(q);
                }
            }
            if (part.size() > 1024) {
                return true;               // 이만큼 이어졌으면 어딘가에 붙어 있음
            }
        }
        return held;
    }

    /** 같은 층의 상하판만 타격점 기준으로 걷어냄. 장선과 해치는 그대로 둠 */
    public static boolean breach(ServerLevel level, BlockPos pos, Vec3 center, double radius) {
        if (!(radius > 0) || !Double.isFinite(radius)) {
            return false;
        }
        LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
        double reach = radius + FloorImpact.EDGE;
        for (int x = (int) Math.floor(center.x - reach); x <= Math.floor(center.x + reach); x++) {
            for (int z = (int) Math.floor(center.z - reach); z <= Math.floor(center.z + reach); z++) {
                BlockPos p = new BlockPos(x, pos.getY(), z);
                if (!is(level.getBlockState(p))) {
                    continue;
                }
                SoftFloorBlockEntity b = be(level, p);
                if (b != null && !b.any()) {
                    continue;
                }
                for (int i = 0; i < Z * Z; i++) {
                    int damage = FloorImpact.damage(x * Z + i % Z, z * Z + i / Z, center.x, center.z, radius);
                    if (damage == 0) {
                        continue;
                    }
                    if (b == null && (b = open(level, p)) == null) {
                        break;
                    }
                    for (int k = i; k < PIECES; k += Z * Z) {
                        if (b.hp[k] > 0) {
                            b.hp[k] = (byte) Math.max(0, b.hp[k] - damage);
                            changed.add(p.asLong());
                        }
                    }
                }
            }
        }
        if (changed.isEmpty()) {
            return false;
        }
        BlockPos first = BlockPos.of(changed.firstLong());
        chips(level, level.getBlockState(first), center, 12);
        settle(level, changed);
        return true;
    }

    /** 폭발 (Breakables.blast): 두 판을 거리만큼 둥글게 뜯음 */
    public static void blast(ServerLevel level, Vec3 c, float radius) {
        if (radius > 0) {
            LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
            sphere(level, c, SoftWallProfiles.explosion(radius), BOTH, changed);
            for (long l : changed) {
                BlockPos p = BlockPos.of(l);
                chips(level, level.getBlockState(p), Vec3.atCenterOf(p), 8);
            }
            if (!changed.isEmpty()) {
                level.playSound(null, c.x, c.y, c.z, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
            }
            settle(level, changed);
        }
    }

    /** 근접: 때린 쪽 판에만 주먹만 한 구멍. 뜯긴 것이 있으면 true */
    public static boolean melee(ServerLevel level, BlockPos pos, Vec3 at, boolean above) {
        int layer = above ? TOP : BOTTOM;
        LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
        Vec3 c = new Vec3(at.x, pos.getY() + PLANE[layer], at.z);
        sphere(level, c, SoftWallProfiles.MELEE, 1 << layer, changed);
        if (changed.isEmpty()) {
            return false;
        }
        chips(level, level.getBlockState(pos), c, 10);
        settle(level, changed);
        return true;
    }

    /** 퓨즈가 자탄을 내보내기 전에 붙은 자리 두 판을 뚫음 */
    public static void fuzeExit(ServerLevel level, BlockPos pos, Vec3 at) {
        LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
        for (int l = 0; l < 2; l++) {
            sphere(level, new Vec3(at.x, pos.getY() + PLANE[l], at.z), SoftWallProfiles.FUZE_EXIT, 1 << l, changed);
        }
        settle(level, changed);
    }

    /** 한 칸의 두 판을 모두 걷어냄. 장선만 남음 */
    public static boolean clear(ServerLevel level, BlockPos pos, boolean quiet) {
        BlockState s = level.getBlockState(pos);
        if (FloorJoistsBlock.woodOf(s) == null && !partial(level, pos)) {
            return false;
        }
        Breakables.breakEffect(level, pos, FloorJoistsBlock.boardsOf(s), quiet);
        SoftFloorBlockEntity b = open(level, pos);
        if (b != null) {
            java.util.Arrays.fill(b.hp, (byte) 0);
        }
        LongLinkedOpenHashSet changed = new LongLinkedOpenHashSet();
        changed.add(pos.asLong());
        settle(level, changed);
        return true;
    }

    /** 장착물이 놓일 자리(반너비 half)에 판이 남은 비율. face가 위면 상판, 아래면 하판 */
    public static double support(BlockGetter level, BlockPos pos, Direction face, Vec3 at, double half) {
        if (face.getAxis() != Direction.Axis.Y) {
            return 0;
        }
        int held = 0, all = 0, layer = face == Direction.UP ? TOP : BOTTOM;
        for (int z = (int) Math.floor((at.z - half) * Z); z < Math.ceil((at.z + half) * Z); z++) {
            for (int x = (int) Math.floor((at.x - half) * Z); x < Math.ceil((at.x + half) * Z); x++) {
                BlockPos p = new BlockPos(Math.floorDiv(x, Z), pos.getY(), Math.floorDiv(z, Z));
                BlockState s = level.getBlockState(p);
                all++;
                held += (s.getBlock() instanceof FloorJoistsBlock ? piece(level, p, layer, x & Z - 1, z & Z - 1) : !s.isAir()) ? 1 : 0;
            }
        }
        return all == 0 ? 0 : (double) held / all;
    }
}
