package softwalltest;

import com.portvalkyrie.m6s.siege.BlackMirror;
import com.portvalkyrie.m6s.siege.MirrorGeom;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Random;

/**
 * 블랙 미러를 얇은 벽에 달 때의 계산을, 빌드된 모드 클래스(build/classes/java/main)와 매핑된 Forge jar로 게임 없이 확인한다
 * (2026-12-23): 자리 번호(MirrorGeom.SEATS)와 벽 면, 설치 시작 신호점(BlackMirror.cuePoint / fromCue)의 왕복, 거울 칸의
 * 창·유리·남은 벽 모양(Minecraft의 VoxelShape 그대로). 블록을 바꾸는 쪽과 그리는 쪽은 게임 안에서만 돈다.
 * 실행: py -3.13 tools/softwall/run_mirror.py (먼저 gradlew build)
 */
public final class MirrorThinCheck {
    static int pass, fail;

    static void check(boolean ok, String what) {
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + what);
        }
    }

    static final Direction[] BACKS = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** 칸 `cell`에 선 벽의 `back` 쪽 면(칸 면에서 inset 안쪽) 위, 그 면을 따라 (u, y)에 있는 중심 */
    static Vec3 centre(BlockPos cell, Direction back, double inset, double u, double y) {
        boolean x = back.getAxis() == Direction.Axis.X;
        double face = (x ? cell.getX() : cell.getZ()) + (back.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
        double plane = face - back.getAxisDirection().getStep() * inset;
        return x ? new Vec3(plane, y, u) : new Vec3(u, y, plane);
    }

    static double volume(VoxelShape s) {
        double v = 0;
        for (AABB b : s.toAabbs()) {
            v += b.getXsize() * b.getYsize() * b.getZsize();
        }
        return v;
    }

    public static void main(String[] args) {
        seats();
        cue();
        shapes();
        System.out.println("mirror thin: " + pass + " checks passed, " + fail + " failed");
        if (fail > 0) {
            System.exit(1);
        }
    }

    static void seats() {
        double[][] s = MirrorGeom.SEATS;
        SoftWallCore.Record plain = new SoftWallCore.Record(), low = new SoftWallCore.Record(), high = new SoftWallCore.Record();
        low.steel = 1;
        high.steel = 2;
        check(s.length == 4 && s[0][0] == 0 && s[0][1] == 1, "seats: 0 is a wall one block thick (the centre on the cell's face)");
        check(s[1][0] == SoftWallCore.faceN(plain, 0) && s[1][1] == SoftWallCore.thickness(plain) && s[1][0] == 6 / 16.0 && s[1][1] == 4 / 16.0,
                "seats: 1 is the plain thin wall (6/16 in, 4/16 thick)");
        check(s[2][0] == SoftWallCore.faceN(low, 0) && s[2][1] == SoftWallCore.thickness(low) && s[2][0] == 1 - SoftWallCore.faceN(high, 1)
                && s[2][0] == 5 / 16.0 && s[2][1] == 5 / 16.0, "seats: 2 is the thin wall with its steel on the installer's side (5/16 in, 5/16 thick)");
        check(s[3][0] == SoftWallCore.faceN(high, 0) && s[3][0] == 1 - SoftWallCore.faceN(low, 1) && s[3][1] == SoftWallCore.thickness(high)
                && s[3][0] == 6 / 16.0 && s[3][1] == 5 / 16.0, "seats: 3 is the thin wall with its steel on the far side (6/16 in, 5/16 thick)");
        boolean found = true;
        for (int i = 0; i < s.length; i++) {
            found &= MirrorGeom.seat(s[i][0], s[i][1]) == i;
        }
        check(found && MirrorGeom.seat(0.25, 0.25) < 0 && MirrorGeom.seat(0, 0.25) < 0, "seats: each is found by its numbers, anything else is none");
        // 중심이 칸 안쪽에 있어도: inset을 되읽고, 고정 칸·창이 지나는 칸·틀이 걸친 칸은 칸 면에 중심이 있을 때와 같음
        Random rnd = new Random(5);
        boolean insets = true, anchors = true, cells = true;
        for (int t = 0; t < 400; t++) {
            BlockPos cell = new BlockPos(rnd.nextInt(41) - 20, rnd.nextInt(9) - 2, rnd.nextInt(41) - 20);
            Direction back = BACKS[t % 4];
            boolean x = back.getAxis() == Direction.Axis.X;
            double u = MirrorGeom.snap((x ? cell.getZ() : cell.getX()) + rnd.nextDouble()), y = MirrorGeom.snap(cell.getY() + rnd.nextDouble());
            Vec3 onFace = centre(cell, back, 0, u, y);
            List<BlockPos> cut = MirrorGeom.cutCells(onFace, back), frame = MirrorGeom.frameCells(onFace, back);
            for (double[] seat : s) {
                Vec3 c = centre(cell, back, seat[0], u, y);
                insets &= MirrorGeom.inset(c, back) == seat[0];
                anchors &= MirrorGeom.anchor(c, back).getY() == BlockPos.containing(c).getY() && MirrorGeom.anchor(c, back).get(back.getAxis()) == cell.get(back.getAxis());
                cells &= MirrorGeom.cutCells(c, back).equals(cut) && MirrorGeom.frameCells(c, back).equals(frame);
            }
        }
        check(insets, "seats: the centre's inset is read back exactly from its coordinate (every facing, negative coordinates too)");
        check(anchors, "seats: the anchor is the wall's own cell for every seat");
        check(cells, "seats: the cut cells and the frame's cells are the same wherever in its cell the wall's face is");
    }

    static void cue() {
        Random rnd = new Random(9);
        boolean round = true, outside = true, old = true, marks = true;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int t = 0; t < 4000; t++) {
            BlockPos cell = new BlockPos(rnd.nextInt(2001) - 1000, rnd.nextInt(200) - 60, rnd.nextInt(2001) - 1000);
            Direction back = BACKS[t % 4];
            boolean x = back.getAxis() == Direction.Axis.X;
            int si = (t / 4) % MirrorGeom.SEATS.length;
            double[] seat = MirrorGeom.SEATS[si];
            double u = MirrorGeom.snap((x ? cell.getZ() : cell.getX()) + rnd.nextDouble()), y = MirrorGeom.snap(cell.getY() + rnd.nextDouble());
            BlackMirror.Plan plan = new BlackMirror.Plan(centre(cell, back, seat[0], u, y), back, seat[1]);
            Vec3 q = BlackMirror.cuePoint(plan);
            BlackMirror.Plan got = BlackMirror.fromCue(q.x, q.y, q.z);
            round &= got != null && got.back() == back && got.depth() == seat[1] && got.center().equals(plan.center());
            // 신호점은 벽이 선 칸 밖, 설치자 쪽 칸 면에서 33 + 2 * 번호 (128분의)
            double face = (x ? cell.getX() : cell.getZ()) + (back.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
            double out = ((x ? q.x : q.z) - face) * back.getAxisDirection().getStep();
            outside &= out == (33 + 2 * si) / 128.0 && q.y == plan.center().y && (x ? q.z : q.x) == u;
            if (si == 0) {
                Vec3 was = plan.center().add(back.getStepX() * 33 / 128.0, 0, back.getStepZ() * 33 / 128.0);
                old &= q.equals(was);
            }
            double frac = (x ? q.x : q.z) - Math.floor(x ? q.x : q.z);
            seen.add(Math.round(frac * 128));
            marks &= Math.round(frac * 128) % 2 == 1;
        }
        check(round, "cue: fromCue(cuePoint(plan)) is the plan exactly: centre, back and thickness, every facing and seat");
        check(outside, "cue: the point is 33 + 2 * seat 128ths out of the wall's cell on the installer's side, at the centre's height and place along the wall");
        check(old, "cue: for a wall one block thick it is the point it always was (the centre, 33/128 out)");
        check(marks && seen.equals(java.util.Set.of(33L, 35L, 37L, 39L, 95L, 93L, 91L, 89L)), "cue: eight odd marks, one per side and seat " + seen);
        check(BlackMirror.fromCue(3.5, 64, 7.25) == null && BlackMirror.fromCue(3 + 33 / 128.0, 64, 7 + 35 / 128.0) == null
                && BlackMirror.fromCue(3 + 41 / 128.0, 64, 7.5) == null && BlackMirror.fromCue(3 + 31 / 128.0, 64, 7.5) == null,
                "cue: a point with no mark, with two, or with another odd fraction says nothing");
    }

    static void shapes() {
        // x로 뻗는 얇은 벽(z 6/16..10/16)의 칸 (0, 0, 0), 설치자는 남쪽(+z): 중심은 z = 1 - 6/16 = 10/16 평면
        BlockPos cell = BlockPos.ZERO;
        VoxelShape thin = Shapes.box(0, 0, 6 / 16.0, 1, 1, 10 / 16.0);
        Vec3 c = centre(cell, Direction.SOUTH, 6 / 16.0, 1.0, 0.5);       // 창의 가운데가 칸의 오른쪽 모서리: 이 칸에는 창의 절반
        double depth = 4 / 16.0;
        AABB o = MirrorGeom.openingIn(c, Direction.SOUTH, depth, cell);
        check(o != null && Math.abs(o.minZ - 6 / 16.0) < 1e-12 && Math.abs(o.maxZ - 10 / 16.0) < 1e-12 && Math.abs(o.minX - (1 - BlackMirror.HALF_W)) < 1e-12
                && o.maxX == 1 && Math.abs(o.getYsize() - 2 * BlackMirror.HALF_H) < 1e-12, "shape: the opening in a thin wall's cell is the window through the wall's own thickness");
        VoxelShape wall = MirrorGeom.wallShape(c, Direction.SOUTH, depth, cell, thin), glass = MirrorGeom.glassShape(c, Direction.SOUTH, depth, cell);
        VoxelShape solid = Shapes.or(wall, glass);
        double win = BlackMirror.HALF_W * 2 * BlackMirror.HALF_H * depth;
        check(Math.abs(volume(glass) - win) < 1e-9 && Math.abs(volume(wall) - (depth - win)) < 1e-9 && Math.abs(volume(solid) - depth) < 1e-9,
                "shape: glass + what is left of the wall = the thin wall, nothing more (no full-thickness section)");
        AABB b = solid.bounds();
        check(b.minZ == 6 / 16.0 && b.maxZ == 10 / 16.0 && b.minX == 0 && b.maxX == 1, "shape: nothing of a mirror's cell stands proud of the thin wall on either side");
        // 몸: 설치자 쪽에서 벽으로 걸어 들어가면 칸 면이 아니라 벽 면(6/16 안쪽)에서 멈춤, 유리가 있든 없든 창으로는 못 지나감
        AABB body = new AABB(0.5, 0.0, 1.2, 1.1 - 1e-7, 1.8, 1.8).move(-0.3, 0, 0);
        double walked = solid.collide(Direction.Axis.Z, body, -2.0), open = wall.collide(Direction.Axis.Z, body, -2.0);
        check(Math.abs(walked - -(1.2 - 10 / 16.0)) < 1e-7 && Math.abs(open - walked) < 1e-7,
                "shape: a body walks up to the thin wall's face (" + walked + "), glass in or out (the window is too low to pass)");
        // 한 칸 두께 벽은 전과 같음: 칸 전체에서 창만 빠짐
        Vec3 cf = centre(cell, Direction.SOUTH, 0, 1.0, 0.5);
        VoxelShape full = MirrorGeom.wallShape(cf, Direction.SOUTH, 1, cell, Shapes.block());
        check(Math.abs(volume(full) - (1 - BlackMirror.HALF_W * 2 * BlackMirror.HALF_H)) < 1e-9
                && Math.abs(volume(MirrorGeom.glassShape(cf, Direction.SOUTH, 1, cell)) - BlackMirror.HALF_W * 2 * BlackMirror.HALF_H) < 1e-9,
                "shape: a wall one block thick is cut as before (the window through the whole cell)");
        // 구멍이 있던 벽: 그 구멍은 그대로 남고(막히지 않고), 창 밖의 것은 건드리지 않음
        VoxelShape holedWall = Shapes.join(thin, Shapes.box(0.05, 0.05, 0, 0.2, 0.2, 1), net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST);
        VoxelShape holedCut = MirrorGeom.wallShape(c, Direction.SOUTH, depth, cell, holedWall);
        check(Math.abs(volume(holedCut) - (volume(holedWall) - win)) < 1e-9, "shape: a hole the wall already had stays open beside the window");
        check(MirrorGeom.wallShape(c, Direction.SOUTH, depth, cell.above(3), thin) == thin && MirrorGeom.glassShape(c, Direction.SOUTH, depth, cell.above(3)).isEmpty(),
                "shape: a cell the window does not reach keeps its wall whole and has no glass");
        // 깨지는 소리의 자리: 설치자 쪽은 유리 면 앞, 반대쪽은 벽의 반대쪽 면 앞 (벽 두께만큼만 뒤)
        Vec3 near = BlackMirror.breakPoint(c, Direction.SOUTH, depth, c.add(0, 0, 0), c.add(0, 0, 1));
        Vec3 far = BlackMirror.breakPoint(c, Direction.SOUTH, depth, c.add(0, 0, -depth), c.add(0, 0, -2));
        check(Math.abs(near.z - (c.z + MirrorGeom.NEAR_SURFACE + BlackMirror.BREAK_OUT)) < 1e-12 && Math.abs(far.z - (c.z - depth - BlackMirror.BREAK_OUT)) < 1e-12,
                "break point: BREAK_OUT off the pane on the installer's side, off the wall's real far face on the other");
        Vec3 far1 = BlackMirror.breakPoint(cf, Direction.SOUTH, 1, cf.add(0, 0, -1), cf.add(0, 0, -2));
        check(Math.abs(far1.z - (cf.z - 1 - BlackMirror.BREAK_OUT)) < 1e-12, "break point: a wall one block thick as before");
    }
}
