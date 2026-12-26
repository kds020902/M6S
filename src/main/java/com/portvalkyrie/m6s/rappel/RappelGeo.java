package com.portvalkyrie.m6s.rappel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * The building as the rope sees it, on both sides: the wall's outline at the hang's wall row (solid at the roof edge's
 * row or the row under it; a window there counts as wall). A rappeller is held OFF out from the nearest point of it,
 * which swings them round outer corners and turns them at inner ones, also along walls that zigzag in 1-block steps.
 * They may only be where the wall behind them ends in the hang's roof edge: never in front of a wall going on up.
 */
public final class RappelGeo {
    public static final double OFF = 0.6;

    private RappelGeo() {
    }

    /** the held position, the outward normal there and the outline point it is held from */
    public record Held(Vec3 pos, double nx, double nz, double qx, double qz) {
        public Direction out() {
            return Math.abs(nx) >= Math.abs(nz) ? (nx > 0 ? Direction.EAST : Direction.WEST) : (nz > 0 ? Direction.SOUTH : Direction.NORTH);
        }

        public Vec3 normal() {
            return new Vec3(nx, 0, nz);
        }

        /** along the wall: the normal turned clockwise (seen from above), the same way round every wall */
        public Vec3 tangent() {
            return new Vec3(-nz, 0, nx);
        }

        /** the wall column right behind the held point */
        public BlockPos column(int y) {
            return BlockPos.containing(qx - nx * 0.01, y, qz - nz * 0.01);
        }

        /** where the rope is tied: on the roof edge straight above */
        public Vec3 anchor(Hang h) {
            if (h.underEave() && h.lip() > 1) {      // 깊은 처마는 머리 위 밑면에 줄을 묶음
                return new Vec3(qx + nx * OFF, h.topFeet() + 1.82, qz + nz * OFF);
            }
            return new Vec3(qx + nx * h.lip(), h.edgeTop(), qz + nz * h.lip());
        }
    }

    /** 몸이 걸리는 것이 전혀 없는 칸 */
    static boolean empty(BlockGetter l, BlockPos p) {
        return l.getBlockState(p).getCollisionShape(l, p).isEmpty();
    }

    /** 바닥에 얇게 깔린 눈(4겹까지)과 카펫 */
    static boolean thin(BlockState s) {
        return s.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock
                || s.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock && s.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) <= 4;
    }

    /** 빈 칸. 얇은 눈과 카펫은 벽·지붕·장애물로 치지 않음 */
    public static boolean free(BlockGetter l, BlockPos p) {
        return thin(l.getBlockState(p)) || empty(l, p);
    }

    /** 방벽(barrier) 등 눈에 보이지 않는 블록은 레펠 벽·지붕 판정에서 제외 */
    public static boolean invisible(BlockGetter l, BlockPos p) {
        BlockState s = l.getBlockState(p);
        return s.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE
                || s.is(net.minecraft.world.level.block.Blocks.BARRIER);
    }

    /** 실제로 보이고 충돌이 있는 고체 블록인지 확인 */
    public static boolean solidVisible(BlockGetter l, BlockPos p) {
        return !free(l, p) && !invisible(l, p);
    }

    public static boolean glass(BlockState s) {
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(s.getBlock());
        return id != null && id.getPath().contains("glass");
    }

    private static boolean full(BlockGetter l, BlockPos p) {
        return !invisible(l, p) && l.getBlockState(p).isCollisionShapeFullBlock(l, p);
    }

    /** 계단·반블록처럼 칸을 가로로 꽉 채우고 높이가 반 칸 이상인 블록인지 확인 */
    static boolean broad(BlockGetter l, BlockPos p) {
        if (invisible(l, p)) {
            return false;
        }
        var s = l.getBlockState(p).getCollisionShape(l, p);
        return !s.isEmpty() && s.min(Direction.Axis.X) < 0.01 && s.max(Direction.Axis.X) > 0.99
                && s.min(Direction.Axis.Z) < 0.01 && s.max(Direction.Axis.Z) > 0.99
                && s.max(Direction.Axis.Y) - s.min(Direction.Axis.Y) > 0.45;
    }

    /** 이 줄에 온전한 벽 블록이 있는지 확인 (없으면 계단·반블록 테두리로 봄) */
    static boolean firm(BlockGetter l, int refY, int x, int z) {
        return wallCell(l, refY, x, z, false);
    }

    private static boolean wallCell(BlockGetter l, int refY, int x, int z, boolean loose) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, refY + 1, z);
        if (full(l, m)) {
            return true;
        }
        m.setY(refY);
        if (full(l, m)) {
            return true;
        }
        return loose && (broad(l, m) || broad(l, m.above())) || glass(l.getBlockState(m));      // (a barricade is in the room behind the window, not in the wall)
    }

    /** the nearest outline point to (x, z) within 2 cells: {qx, qz, distance}, or null */
    private static double[] nearest(BlockGetter l, Hang h, double x, double z) {
        int refY = h.refY();
        int cx = Mth.floor(x), cz = Mth.floor(z);
        double[] best = null;
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                int bx = cx + i, bz = cz + j;
                if (!wallCell(l, refY, bx, bz, h.loose())) {
                    continue;
                }
                double qx = Mth.clamp(x, bx, bx + 1), qz = Mth.clamp(z, bz, bz + 1);
                double d = Math.hypot(x - qx, z - qz);
                if (best == null || d < best[2]) {
                    best = new double[]{qx, qz, d};
                }
            }
        }
        return best;
    }

    /** Where a rappeller near p is held: OFF out from the nearest wall, then out of any closer one (an inner corner). */
    public static Held hold(BlockGetter l, Hang h, Vec3 p, double fnx, double fnz) {
        double[] q = nearest(l, h, p.x, p.z);
        if (q == null) {
            return null;
        }
        double nx = fnx, nz = fnz;
        if (q[2] > 1e-4) {
            nx = (p.x - q[0]) / q[2];
            nz = (p.z - q[1]) / q[2];
        }
        double x = q[0] + nx * OFF, z = q[1] + nz * OFF;
        for (int k = 0; k < 3; k++) {
            double[] r = nearest(l, h, x, z);
            if (r == null || r[2] >= OFF - 1e-3 || r[2] < 1e-4) {
                break;
            }
            x = r[0] + (x - r[0]) / r[2] * OFF;
            z = r[1] + (z - r[1]) / r[2] * OFF;
        }
        double[] r = nearest(l, h, x, z);
        if (r != null && r[2] > 1e-4) {
            nx = (x - r[0]) / r[2];
            nz = (z - r[1]) / r[2];
            q = r;
        }
        return new Held(new Vec3(x, p.y, z), nx, nz, q[0], q[1]);
    }

    /**
     * The wall behind the held point ends in the hang's roof edge (its column opens up there, 3 free): no window, no wall
     * going on up. Over a ledge: the eaves stand right over the ledge's wall, with 3 free above them.
     */
    public static boolean anchorable(BlockGetter l, Hang h, Held held) {
        BlockPos col = held.column(h.refY());
        if (h.underEave()) {      // 벽 앞 칸 위에 처마가 계속 있어야 줄을 묶음
            BlockPos o = BlockPos.containing(held.qx() + held.nx() * 0.5, h.under(), held.qz() + held.nz() * 0.5);
            if (!free(l, o.below()) || !free(l, o.below(2))) {
                return false;
            }
            for (int d = 0; d <= 3; d++) {
                if (solidVisible(l, o.above(d))) {
                    return true;
                }
            }
            return false;
        }
        if (h.ledge()) {
            BlockPos e = col.atY(h.edgeTop() - 1);
            return solidVisible(l, e) && free(l, e.above()) && free(l, e.above(2)) && free(l, e.above(3));
        }
        // 갈고리가 실제로 걸리는 블록(lip 포함)이 눈에 보이는 고체여야 허공 걸림을 막음
        BlockPos hookBase = (h.lip() > 0 ? col.relative(held.out(), h.lip()) : col).atY(h.edgeTop() - 1);
        if (!solidVisible(l, hookBase) || !free(l, hookBase.above()) || !free(l, hookBase.above(2))) {
            return false;
        }
        for (int y = h.refY() + 1; y <= h.edgeTop() + 1; y++) {
            if (free(l, col.atY(y)) && free(l, col.atY(y + 1)) && free(l, col.atY(y + 2))) {
                return y >= (h.lip() > 0 ? h.edgeTop() - 1 : h.edgeTop());
            }
        }
        return false;
    }

    /** 이동 결과와 단차에 맞춰 갱신된 매달림 상태 */
    public record Move(Held held, Hang hang) {
    }

    // 단차 판정은 처마 아랫면이 실제로 시작되는 높이로 맞춤
    private static boolean roofAt(BlockGetter l, Hang h, int x, int z, Direction dir) {
        if (h.underEave()) {
            BlockPos e = new BlockPos(x, h.under(), z).relative(dir);
            return solidVisible(l, e) && free(l, e.below());
        }
        return solidVisible(l, new BlockPos(x, h.edgeTop() - 1, z)) && free(l, new BlockPos(x, h.edgeTop(), z));
    }

    /** 같은 외벽 면의 1~2칸 계단식 지붕 단차를 확인해 직진 이동을 구함 */
    private static Move stepped(BlockGetter l, Hang h, Held cur, double du, double dy) {
        Direction dir = cur.out();
        Vec3 t = cur.tangent();
        Vec3 ahead = cur.pos().add(t.scale(du));
        int ax = Mth.floor(ahead.x - dir.getStepX() * (OFF + 0.05));
        int az = Mth.floor(ahead.z - dir.getStepZ() * (OFF + 0.05));
        // 현재 높이에서 같은 면이 그대로 이어지고 지붕 끝 높이도 일치하면 단차 전환 불필요
        boolean sameRoof = roofAt(l, h, ax, az, dir);
        if (sameRoof && wallCell(l, h.refY(), ax, az, h.loose())) {
            Held same = hold(l, h, ahead, cur.nx(), cur.nz());
            if (same != null && same.out() == dir && anchorable(l, h, same)) {
                return null;
            }
        }
        for (int shift : new int[]{-1, -2, 1, 2}) {
            Hang h2 = h.shifted(shift);
            if (!wallCell(l, h2.refY(), ax, az, h2.loose())) {
                continue;
            }
            if (!roofAt(l, h2, ax, az, dir)) {
                continue;
            }
            Held next = hold(l, h2, ahead, dir.getStepX(), dir.getStepZ());
            if (next == null || next.out() != dir || !anchorable(l, h2, next)) {
                continue;
            }
            Vec3 moved = next.pos().subtract(cur.pos());
            if (moved.dot(t) * Math.signum(du) <= 0.01) {
                continue;
            }
            // 이미 새 지붕 상한보다 충분히 아래에 있으면 현재 높이를 유지, 위쪽이면 부드럽게 하강
            double targetY = cur.pos().y + dy;
            double y = targetY > h2.topFeet() ? Math.max(h2.topFeet(), targetY - Rappel.DROP) : targetY;
            return new Move(new Held(new Vec3(next.pos().x, y, next.pos().z), next.nx(), next.nz(), next.qx(), next.qz()), h2);
        }
        return null;
    }

    /** 서버에서 플레이어가 계단식 지붕 단차를 넘었는지 검증하고 매달림 높이를 맞춤 */
    public static Hang adaptHang(BlockGetter l, Hang h, Vec3 pos, double fnx, double fnz) {
        Held cur = hold(l, h, pos, fnx, fnz);
        Direction dir = cur != null ? cur.out()
                : (Math.abs(fnx) >= Math.abs(fnz) ? (fnx > 0 ? Direction.EAST : Direction.WEST) : (fnz > 0 ? Direction.SOUTH : Direction.NORTH));
        int ax = Mth.floor(pos.x - dir.getStepX() * (OFF + 0.05));
        int az = Mth.floor(pos.z - dir.getStepZ() * (OFF + 0.05));
        boolean sameRoof = roofAt(l, h, ax, az, dir);
        if (sameRoof && cur != null && anchorable(l, h, cur) && wallCell(l, h.refY(), ax, az, h.loose())
                && cur.pos().subtract(pos).horizontalDistance() <= 0.45) {
            return h;
        }
        for (int shift : new int[]{-1, -2, 1, 2}) {
            Hang h2 = h.shifted(shift);
            if (!wallCell(l, h2.refY(), ax, az, h2.loose())) {
                continue;
            }
            if (!roofAt(l, h2, ax, az, dir)) {
                continue;
            }
            Held next = hold(l, h2, pos, dir.getStepX(), dir.getStepZ());
            if (next != null && next.out() == dir && anchorable(l, h2, next)
                    && next.pos().subtract(pos).horizontalDistance() <= 0.55) {
                return h2;
            }
        }
        return h;
    }

    /** 계단식 지붕 단차 자동 추적까지 포함한 한 스텝 이동 */
    public static Move stepMove(BlockGetter l, Hang h, Held cur, double du, double dy) {
        if (du != 0) {
            Move slope = stepped(l, h, cur, du, dy);
            if (slope != null) {
                return slope;
            }
        }
        Vec3 t = cur.tangent();
        Held best = null;
        double bestGo = 0;
        if (du != 0) {
            Vec3[] ways = {t, new Vec3(-t.z, 0, t.x), new Vec3(t.z, 0, -t.x)};
            for (Vec3 w : ways) {
                Held next = hold(l, h, cur.pos().add(w.scale(du)), cur.nx(), cur.nz());
                if (next == null || !anchorable(l, h, next)) {
                    continue;
                }
                Vec3 moved = next.pos().subtract(cur.pos());
                if (moved.dot(t) * Math.signum(du) < -0.02) {
                    continue;      // that way goes back
                }
                double go = moved.horizontalDistance();
                if (go > bestGo + 1e-4) {
                    best = next;
                    bestGo = go;
                }
                if (go >= Math.abs(du) * 0.5) {
                    break;
                }
            }
        }
        Held at = best != null ? best : cur;
        double targetY = cur.pos().y + dy;
        // 단차 하강 직후 남은 높이가 있으면 부드럽게 상한선까지 내려옴
        double y = targetY > h.topFeet() ? Math.max(h.topFeet(), targetY - Rappel.DROP) : targetY;
        return new Move(new Held(new Vec3(at.pos().x, y, at.pos().z), at.nx(), at.nz(), at.qx(), at.qz()), h);
    }

    /** 클라 이동용: 단차 전환 결과(Hang)를 함께 돌려줌 */
    public static Move glideMove(BlockGetter l, Hang h, Held cur, double du, double dy) {
        Move one = stepMove(l, h, cur, du, dy);
        if (du == 0) {
            return one;
        }
        Move two = stepMove(l, one.hang(), one.held(), du, 0);
        Vec3 d = two.held().pos().subtract(cur.pos()).multiply(1, 0, 1);
        double len = d.length();
        if (len < 1e-4) {
            return one;
        }
        Vec3 at = cur.pos().add(d.scale(Math.min(Math.abs(du), len) / len));
        return new Move(new Held(new Vec3(at.x, one.held().pos().y, at.z), one.held().nx(), one.held().nz(), one.held().qx(), one.held().qz()), one.hang());
    }
}
