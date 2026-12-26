package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.rappel.RappelGeo;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 캅칸 EDD를 붙일 자리 계산. 월드를 읽기만 해서 서버와 클라이언트 미리보기가 같이 씀.
 * 문틀·창틀 옆면의 앞뒤 모서리(바리케이드가 붙는 선)에 붙고, 감지선은 맞은편 틀까지 닿음 (폭 4칸까지).
 */
public final class Edd {
    public static final int HOLD = 20, MAX_WIDTH = 4;
    /** 본체 반폭, 반높이, 두께 */
    public static final double HALF_W = 0.16, HALF_H = 0.22, DEPTH = 0.17;
    private static final double REACH = 3.5;
    private static final int MAX_HEIGHT = 5;

    private Edd() {
    }

    /** at: 벽에 닿는 점, face: 레이저가 나가는 통로 방향, mount: 본체가 붙는 벽면 법선(방쪽 앞면), length: 감지선 길이 */
    public record Spot(Vec3 at, Direction face, Direction mount, float length) {
    }

    /** 사람이 지나가는 칸. 문·바리케이드·유리창·방패는 통로를 막지 않는 것으로 봄 */
    private static boolean open(Level level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        Block b = s.getBlock();
        return s.getCollisionShape(level, p).isEmpty() || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock
                || b instanceof BarricadeBlock || b instanceof DeployShieldBlock || RappelGeo.glass(s) || SoftWall.vacant(level, p);
    }

    /** p에서 위로 뚫린 칸 수 */
    private static int up(Level level, BlockPos p) {
        int n = 0;
        while (n <= MAX_HEIGHT && open(level, p.above(n))) {
            n++;
        }
        return n;
    }

    /** 통로 쪽으로 끝나는 얇은 벽(두께 3칸까지) */
    private static boolean jamb(Level level, BlockPos wall, Direction side) {
        int thick = 1;
        for (Direction d : new Direction[]{side, side.getOpposite()}) {
            for (int i = 1; i <= 3 && !open(level, wall.relative(d, i)); i++) {
                thick++;
            }
        }
        return thick <= 3;
    }

    /** 문틀이나 창틀인지: 양옆 벽 중 하나가 얇게 끝나거나, 위가 앞뒤보다 낮음 */
    private static boolean frame(Level level, BlockPos wall, BlockPos in, BlockPos far, Direction side) {
        int h = up(level, in);
        if (h > MAX_HEIGHT) {
            return false;
        }
        if (jamb(level, wall, side) || jamb(level, far, side)) {
            return true;
        }
        for (int i = -2; i <= 2; i++) {
            if (i != 0 && open(level, in.relative(side, i)) && up(level, in.relative(side, i)) > h) {
                return true;
            }
        }
        return false;
    }

    /** in에서 f 쪽으로 통로 폭 */
    private static int wide(Level level, BlockPos in, Direction f) {
        int n = 0;
        while (n <= MAX_WIDTH && open(level, in.relative(f, n))) {
            n++;
        }
        return n;
    }

    /** 틀이 d 쪽으로 끝나는 칸까지의 거리. 그쪽에 모서리가 없으면 -1 */
    private static int edge(Level level, BlockPos wall, BlockPos in, Direction f, Direction d) {
        int h = up(level, in), w = wide(level, in, f);
        for (int i = 0; i < 3; i++) {
            BlockPos next = in.relative(d, i + 1);
            if (!open(level, next)) {
                return -1;
            }
            if (open(level, wall.relative(d, i + 1)) || up(level, next) > h || wide(level, next, f) > w) {
                return i;
            }
            if (up(level, next) < h || wide(level, next, f) < w) {
                return -1;
            }
        }
        return -1;
    }

    /** 바라본 면에서 붙일 자리. 못 붙이면 null, 이유는 why[0] (message.m6s.gadget.*) */
    @Nullable
    public static Spot plan(Level level, BlockHitResult hit, boolean strict, String[] why) {
        Spot s = face(level, hit, strict, why);
        Direction f = hit.getDirection();
        BlockPos pos = hit.getBlockPos();
        if (!strict || f.getAxis().isVertical() || open(level, pos) || !open(level, pos.relative(f))) {
            return s;
        }
        // 문 옆 벽의 앞면을 봤으면 바로 옆 문틀로 돌림
        Spot best = null;
        double score = 1e9;
        for (Direction d : new Direction[]{f.getClockWise(), f.getCounterClockWise()}) {
            BlockPos q = pos.relative(d);
            if (!open(level, q) || s != null && up(level, q) >= up(level, pos.relative(f))) {
                continue;
            }
            Vec3 front = hit.getLocation().with(f.getAxis(), pos.get(f.getAxis()) + (f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0));
            Spot t = face(level, new BlockHitResult(front, d, pos, false), true, new String[1]);
            double v = t == null ? 1e9 : Math.abs(t.at.get(d.getAxis()) - hit.getLocation().get(d.getAxis()));
            if (v < score) {
                score = v;
                best = t;
            }
        }
        if (best != null) {
            why[0] = null;
            return best;
        }
        return s;
    }

    @Nullable
    private static Spot face(Level level, BlockHitResult hit, boolean strict, String[] why) {
        Direction f = hit.getDirection();
        BlockPos pos = hit.getBlockPos();
        why[0] = "edd_frame";
        if (f.getAxis().isVertical() || open(level, pos)) {
            return null;
        }
        BlockPos in = pos.relative(f);
        int wide = wide(level, in, f);
        if (wide == 0) {
            return null;
        }
        if (wide > MAX_WIDTH) {
            why[0] = "edd_wide";
            return null;
        }
        BlockPos far = in.relative(f, wide);
        Direction side = f.getClockWise();
        if (strict && !frame(level, pos, in, far, side)) {
            return null;
        }
        // 틀의 앞뒤 모서리 중 바라본 곳에 가까운 쪽
        Direction.Axis a = side.getAxis();
        Direction end = null;
        int shift = 0;
        double gap = 1e9;
        for (Direction d : new Direction[]{side, side.getOpposite()}) {
            int i = edge(level, pos, in, f, d);
            double line = pos.get(a) + 0.5 + d.getAxisDirection().getStep() * (i + 0.5);
            if (i >= 0 && Math.abs(line - hit.getLocation().get(a)) < gap) {
                gap = Math.abs(line - hit.getLocation().get(a));
                end = d;
                shift = i;
            }
        }
        if (end != null) {
            pos = pos.relative(end, shift);
            in = in.relative(end, shift);
            far = far.relative(end, shift);
        }
        // 문(높이 2.2 초과)은 발목·허리·머리 3단 선택, 창문(높이 2.2 이하)은 시즈 공식 규칙대로 창틀 중앙 고정
        BlockPos low = in;
        for (int i = 0; i < MAX_HEIGHT && open(level, low.below()); i++) {
            low = low.below();
        }
        VoxelShape floor = level.getBlockState(low.below()).getCollisionShape(level, low.below());
        double base = low.getY() - 1 + (floor.isEmpty() ? 1 : Math.max(1, floor.max(Direction.Axis.Y)));
        double tall = low.getY() + up(level, low) - base, y = 0;
        double[] heights = tall <= 2.25
                ? new double[]{tall / 2}
                : new double[]{0.28, Math.min(1.05, tall / 2), Math.min(1.7, tall - 0.28)};
        for (double h : heights) {
            if (y == 0 || Math.abs(base + h - hit.getLocation().y) < Math.abs(y - hit.getLocation().y)) {
                y = base + h;
            }
        }
        BlockPos wall = new BlockPos(pos.getX(), (int) Math.floor(y), pos.getZ());
        if (open(level, wall) || !open(level, wall.relative(f))) {
            return null;
        }
        AABB box = level.getBlockState(wall).getCollisionShape(level, wall).bounds().move(wall);
        double plane = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(f.getAxis()) : box.min(f.getAxis());
        BlockPos last = new BlockPos(far.getX(), wall.getY(), far.getZ());
        VoxelShape stop = level.getBlockState(last).getCollisionShape(level, last);
        AABB e = (stop.isEmpty() ? new AABB(BlockPos.ZERO) : stop.bounds()).move(last);
        double to = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? e.min(f.getAxis()) : e.max(f.getAxis());
        float len = (float) Math.max(0.3, Math.abs(to - plane));
        // 문틀 방쪽 앞면(end)이 트여 있으면 시즈 본가처럼 벽 앞면 모서리에 붙이고 레이저만 통로(f)로 발사함
        Direction mount;
        Vec3 at;
        if (end != null && open(level, wall.relative(end))) {
            mount = end;
            double mountPlane = mount.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(a) : box.min(a);
            double bodyF = f.getAxisDirection() == Direction.AxisDirection.POSITIVE ? plane - HALF_W : plane + HALF_W;
            at = f.getAxis() == Direction.Axis.X ? new Vec3(bodyF, y, mountPlane) : new Vec3(mountPlane, y, bodyF);
        } else {
            mount = f;
            double lo = box.min(a) + HALF_W, hi = box.max(a) - HALF_W;
            double t = lo >= hi ? (lo + hi) / 2 : end != null ? end.getAxisDirection() == Direction.AxisDirection.POSITIVE ? hi : lo : Math.max(lo, Math.min(hi, hit.getLocation().get(a)));
            at = f.getAxis() == Direction.Axis.X ? new Vec3(plane, y, t) : new Vec3(t, y, plane);
        }
        why[0] = null;
        return new Spot(at, f, mount, len);
    }

    /** 손으로 붙일 때의 검사: 자리, 거리, 겹침. 같은 틀의 다른 높이나 옆자리에는 여러 개 붙일 수 있음 */
    @Nullable
    public static Spot forPlayer(Level level, Player p, BlockHitResult hit, String[] why) {
        // 통로 밖에서 볼 때는 서 있는 쪽 모서리를 먼저 고름. 반대쪽은 그 끝을 바라봐야 됨
        Direction.Axis a = hit.getDirection().getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        double t = hit.getLocation().get(a), eye = p.getEyePosition().get(a) - t;
        Vec3 aim = Math.abs(eye) > 1 ? hit.getLocation().with(a, t + Math.signum(eye) * 0.25) : hit.getLocation();
        Spot s = plan(level, new BlockHitResult(aim, hit.getDirection(), hit.getBlockPos(), hit.isInside()), true, why);
        if (s == null) {
            return null;
        }
        if (p.getEyePosition().distanceTo(hit.getLocation()) > REACH) {
            why[0] = "too_far";
            return null;
        }
        for (ProximityMineEntity m : level.getEntitiesOfClass(ProximityMineEntity.class, new AABB(s.at, s.at).inflate(0.5))) {
            Vec3 d = m.position().subtract(s.at);
            if (m.face() == s.face && m.mount() == s.mount && Math.abs(d.y) < 2 * HALF_H - 0.02 && d.horizontalDistance() < 2 * HALF_W - 0.02) {
                why[0] = "occupied";
                return null;
            }
        }
        return s;
    }

    /** AI 수비가 바닥 좌표로 놓은 것을 가장 가까운 틀에 붙임. 발목 높이, 문틀을 먼저 찾고 없으면 아무 벽 */
    @Nullable
    public static Spot near(Level level, Vec3 from) {
        BlockPos c = BlockPos.containing(from);
        for (boolean strict : new boolean[]{true, false}) {
            Spot best = null;
            double score = 1e9;
            for (BlockPos q : BlockPos.betweenClosed(c.offset(-6, 0, -6), c.offset(6, 0, 6))) {
                if (!open(level, q) || open(level, q.below())) {
                    continue;
                }
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos wall = q.relative(d);
                    if (open(level, wall)) {
                        continue;
                    }
                    Spot s = plan(level, new BlockHitResult(new Vec3(from.x, q.getY() + 0.28, from.z), d.getOpposite(), wall.immutable(), false),
                            strict, new String[1]);
                    double v = s == null ? 1e9 : Math.sqrt(q.distSqr(c)) * 2 + s.length;
                    if (v < score) {
                        score = v;
                        best = s;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }
}
