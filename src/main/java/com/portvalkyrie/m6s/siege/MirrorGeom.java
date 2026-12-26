package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Mira's Black Mirror, the one set of numbers and the one transform everything reads (2026-11-16, the free placement):
 * the server's checks and bullets, the block's collision, the client's renderer, the hands, the charges.
 * <p>
 * A mirror is a fixed-size device at one point of a wall: its CENTRE, on the wall's face on the installer's side (the
 * contact plane of the original mesh), and its BACK (the face it was held on, the installer's side). Local coordinates
 * about the centre, in blocks, the same as the mesh's model space (client/MirrorMesh): u along the right of someone
 * standing behind it (BlackMirrorBlock.right), v up, w out of the wall towards the installer (0 the installer's face,
 * -depth the wall's far face: -1 for a wall one block thick). Nothing here ever scales the device to the wall: the window
 * is HALF_W x HALF_H about the centre wherever the centre is, and the wall cells it cuts are worked out from that real
 * footprint.
 * <p>
 * 벽 두께(depth)와 들어간 깊이(inset), 2026-12-23: 중심은 칸의 면이 아니라 벽의 실제 면에 있다. 한 칸 두께 벽은 그 둘이
 * 같고(inset 0, depth 1), 얇은 소프트월(siege/softwall)은 벽 면이 칸 안쪽에 있어서 중심도 그만큼 칸 안으로 들어가고
 * (6/16, 설치자 쪽에 강철이 있으면 5/16) 창은 그 벽의 두께(4/16, 강철이 있으면 5/16)만 지난다 ({@link #SEATS}).
 * 틀·통·유리의 치수는 그대로이고 놓이는 평면만 옮겨진다.
 * <p>
 * The centre's u and v are kept on a 1/64 block grid ({@link #STEP}): continuous for anyone placing it, and the window's
 * and the frame's edges then never fall on a cell boundary (0.728 and 0.797 are not multiples of 1/64), so no cut is
 * ever a zero-width sliver and no lining is ever coplanar with a neighbour's face.
 */
public final class MirrorGeom {
    /** the frame's outer half width and height (the mesh's bounds, stood up: 1.594 x 0.747) */
    public static final double FRAME_HW = 0.797, FRAME_HH = 0.375;
    /**
     * The canister, with its gauge and valve, in model space (x0, y0, z0, x1, y1, z1): measured from the shipped mesh's
     * own vertices (the red bottle at the bottom of the frame's back, x -0.196 .. 0.187, y -0.309 .. -0.236, z 0.070 ..
     * 0.142, and the gauge on its left end), a little padded. tools/m6s_audit.py checks it still holds the mesh's points.
     */
    public static final double[] CANISTER = {-0.205, -0.318, 0.062, 0.195, -0.228, 0.152};
    /** where a hand works the canister (its valve and gauge, the left end) and steadies it (the bottle's middle) */
    public static final Vec3 VALVE = new Vec3(-0.17, -0.265, 0.115), BOTTLE = new Vec3(0.03, -0.265, 0.105);
    /**
     * The far side's finish (not part of the original mesh: the original is for a wall a hand thick, a Minecraft wall is
     * a block): a metal bezel BEZEL wide round the window on the far face, standing BEZEL_OUT proud of it, and the far
     * pane FAR_GLASS inside the far face. The reveal (the window's four inner sides through the wall) is lined in metal.
     */
    public static final double BEZEL = 0.05, BEZEL_OUT = 0.012, FAR_GLASS = 0.03;
    /** on the installer's side, a charge over the frame or the pane sits on this plane (the pane's outer face) */
    public static final double NEAR_SURFACE = 0.09;
    /** the centre's grid */
    public static final double STEP = 1 / 64.0;
    /**
     * 틀이 앉는 자리의 종류 {inset, depth}: 0 한 칸 두께 벽, 1 얇은 벽, 2 얇은 벽 + 설치자 쪽 강철, 3 얇은 벽 + 반대쪽 강철.
     * 얇은 벽의 수치는 SoftWallCore의 것 그대로 (BlackMirror.cuePoint가 이 번호를 실어 보냄).
     */
    public static final double[][] SEATS = {{0, 1}, {SoftWallCore.N0 / (double) SoftWallCore.G, SoftWallCore.T / (double) SoftWallCore.G},
            {(SoftWallCore.N0 - SoftWallCore.ST) / (double) SoftWallCore.G, (SoftWallCore.T + SoftWallCore.ST) / (double) SoftWallCore.G},
            {SoftWallCore.N0 / (double) SoftWallCore.G, (SoftWallCore.T + SoftWallCore.ST) / (double) SoftWallCore.G}};
    private static final double EPS = 1e-4;

    private MirrorGeom() {
    }

    public static Direction right(Direction back) {
        return back.getCounterClockWise();
    }

    public static double snap(double x) {
        return Math.round(x / STEP) * STEP;
    }

    /** the world point at local (u, v, w) */
    public static Vec3 world(Vec3 c, Direction back, double u, double v, double w) {
        Direction r = right(back);
        return new Vec3(c.x + r.getStepX() * u + back.getStepX() * w, c.y + v, c.z + r.getStepZ() * u + back.getStepZ() * w);
    }

    public static Vec3 world(Vec3 c, Direction back, Vec3 local) {
        return world(c, back, local.x, local.y, local.z);
    }

    /** the local (u, v, w) of a world point */
    public static double[] local(Vec3 c, Direction back, Vec3 p) {
        Direction r = right(back);
        double dx = p.x - c.x, dz = p.z - c.z;
        return new double[]{dx * r.getStepX() + dz * r.getStepZ(), p.y - c.y, dx * back.getStepX() + dz * back.getStepZ()};
    }

    /** the world box between two local corners */
    public static AABB box(Vec3 c, Direction back, double u0, double u1, double v0, double v1, double w0, double w1) {
        return new AABB(world(c, back, u0, v0, w0), world(c, back, u1, v1, w1));
    }

    /** 중심이 놓인 벽 면이 칸의 설치자 쪽 면에서 얼마나 들어가 있는지 (한 칸 두께 벽: 0) */
    public static double inset(Vec3 c, Direction back) {
        double a = back.getAxis() == Direction.Axis.X ? c.x : c.z;
        return back.getAxisDirection() == Direction.AxisDirection.POSITIVE ? Math.ceil(a) - a : a - Math.floor(a);
    }

    /** SEATS에서 이 inset·depth의 번호, 없으면 -1 */
    public static int seat(double inset, double depth) {
        for (int i = 0; i < SEATS.length; i++) {
            if (Math.abs(SEATS[i][0] - inset) < 1e-6 && Math.abs(SEATS[i][1] - depth) < 1e-6) {
                return i;
            }
        }
        return -1;
    }

    /** the window's opening through the wall, `depth` thick (the cut; the glass fills it until it is thrown out) */
    public static AABB opening(Vec3 c, Direction back, double depth) {
        return box(c, back, -BlackMirror.HALF_W, BlackMirror.HALF_W, -BlackMirror.HALF_H, BlackMirror.HALF_H, -depth, 0);
    }

    /** the canister, in the world */
    public static AABB canister(Vec3 c, Direction back) {
        return box(c, back, CANISTER[0], CANISTER[3], CANISTER[1], CANISTER[4], CANISTER[2], CANISTER[5]);
    }

    /**
     * The wall cell the centre is in: the mirror's anchor (it draws the device; its record is kept by it). Half a block
     * behind the centre is inside the wall's own cell for every seat (the centre is at most 6/16 inside that cell's face).
     */
    public static BlockPos anchor(Vec3 c, Direction back) {
        return BlockPos.containing(c.x - back.getStepX() * 0.5, c.y, c.z - back.getStepZ() * 0.5);
    }

    /** the wall cells a centred rectangle of half sizes hu x hv covers (the wall layer behind the centre's face) */
    public static List<BlockPos> cells(Vec3 c, Direction back, double hu, double hv) {
        AABB b = box(c, back, -hu, hu, -hv, hv, -0.5, -0.5);
        List<BlockPos> out = new ArrayList<>();
        for (int x = Mth.floor(b.minX + EPS); x <= Mth.floor(b.maxX - EPS); x++) {
            for (int y = Mth.floor(b.minY + EPS); y <= Mth.floor(b.maxY - EPS); y++) {
                for (int z = Mth.floor(b.minZ + EPS); z <= Mth.floor(b.maxZ - EPS); z++) {
                    out.add(new BlockPos(x, y, z));
                }
            }
        }
        return out;
    }

    /** the cells the window's opening is cut through: the mirror's own cells (BlackMirrorBlock), 2 to 6 of them */
    public static List<BlockPos> cutCells(Vec3 c, Direction back) {
        return cells(c, back, BlackMirror.HALF_W, BlackMirror.HALF_H);
    }

    /** the cells the frame lies on (the cut cells and the plain wall round them it is pressed on) */
    public static List<BlockPos> frameCells(Vec3 c, Direction back) {
        return cells(c, back, FRAME_HW, FRAME_HH);
    }

    /** the opening's part of cell `pos`, in the cell's own coordinates (0..1), or null where it does not reach */
    public static AABB openingIn(Vec3 c, Direction back, double depth, BlockPos pos) {
        AABB o = opening(c, back, depth).move(-pos.getX(), -pos.getY(), -pos.getZ());
        AABB unit = new AABB(0, 0, 0, 1, 1, 1);
        if (!o.intersects(unit)) {
            return null;
        }
        AABB i = o.intersect(unit);
        return i.getXsize() < EPS || i.getYsize() < EPS || i.getZsize() < EPS ? null : i;
    }

    /**
     * The cell's wall with the window cut out of it (what is left of a cut cell once the glass is out). `whole`: the
     * wall in this cell before the cut (the whole cell for a wall one block thick; a thin wall's own shape).
     */
    public static VoxelShape wallShape(Vec3 c, Direction back, double depth, BlockPos pos, VoxelShape whole) {
        AABB o = openingIn(c, back, depth, pos);
        return o == null || whole.isEmpty() ? whole : Shapes.join(whole, Shapes.create(o), BooleanOp.ONLY_FIRST);
    }

    /** the glass's part of the cell (the opening, while the glass fills it), or empty */
    public static VoxelShape glassShape(Vec3 c, Direction back, double depth, BlockPos pos) {
        AABB o = openingIn(c, back, depth, pos);
        return o == null ? Shapes.empty() : Shapes.create(o);
    }

    /** a local (u, v) inside the window's rectangle grown by `grow` */
    public static boolean inWindow(double u, double v, double grow) {
        return Math.abs(u) <= BlackMirror.HALF_W + grow && Math.abs(v) <= BlackMirror.HALF_H + grow;
    }

    public static boolean inFrame(double u, double v) {
        return Math.abs(u) <= FRAME_HW && Math.abs(v) <= FRAME_HH;
    }
}
