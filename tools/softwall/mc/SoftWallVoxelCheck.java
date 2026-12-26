package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.CubeVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Random;

/**
 * The core's boxes turned into Minecraft's own VoxelShape the way SoftWall.toShape does (a 16^3 BitSetDiscreteVoxelShape
 * in a CubeVoxelShape), offline against the mapped Forge jar: the pieces Minecraft makes of it (toAabbs), the time it
 * takes, and Minecraft's own collide() for a player's box walking into the wall, intact and through a sledge's hole.
 * Run: py -3.13 tools/softwall/run_mc.py
 */
public final class SoftWallVoxelCheck {
    static VoxelShape shape(List<int[]> boxes) throws Exception {
        java.lang.reflect.Constructor<?> c = CubeVoxelShape.class.getDeclaredConstructor(DiscreteVoxelShape.class);
        c.setAccessible(true);
        BitSetDiscreteVoxelShape d = new BitSetDiscreteVoxelShape(16, 16, 16);
        for (int[] b : boxes) {
            for (int x = b[0]; x < b[3]; x++) {
                for (int y = b[1]; y < b[4]; y++) {
                    for (int z = b[2]; z < b[5]; z++) {
                        d.fill(x, y, z);
                    }
                }
            }
        }
        return boxes.isEmpty() ? Shapes.empty() : (VoxelShape) c.newInstance(d);
    }

    /** how far a box moving +z (toward the wall from its n-low side) gets through the wall's shapes (blocks at x 0..2, y 0..1, z 0) */
    static double walk(SoftWallMap m, AABB body, double want) throws Exception {
        double move = want;
        for (int bx = 0; bx < 3; bx++) {
            for (int by = 0; by < 3; by++) {
                SoftWallCore.Layout L = m.layout(bx, by, 0);
                if (L == null) {
                    continue;
                }
                VoxelShape s = shape(SoftWallCore.boxes(L, m.record(bx, by, 0), m, bx, by, 0, 0)).move(bx, by, 0);
                move = s.collide(Direction.Axis.Z, body, move);
            }
        }
        return move;
    }

    public static void main(String[] args) throws Exception {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 4, 3);
        Random rnd = new Random(11);
        for (int i = 0; i < 1200; i++) {
            double wu = 0.2 + rnd.nextDouble() * 3.6, wy = 0.2 + rnd.nextDouble() * 2.6;
            SoftWallTest.straight(m, 0, 0, wu, wy, rnd.nextBoolean(), i % 3 == 0 ? SoftWallProfiles.PISTOL : SoftWallProfiles.RIFLE);
        }
        SoftWallMap plain = new SoftWallMap();
        plain.run(0, 0, 0, 0, 3, 1);
        int maxPieces = 0, sum = 0, n = 0, intactPieces = shape(SoftWallCore.boxes(plain.layout(1, 0, 0), new SoftWallCore.Record(), null, 0, 0, 0, 0)).toAabbs().size();
        long t = 0;
        int reps = 300;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            List<int[]> boxes = SoftWallCore.boxes(m.layout(x, y, z), m.record(x, y, z), m, x, y, z, 0);
            VoxelShape s = null;
            long t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                s = shape(boxes);
            }
            t += System.nanoTime() - t0;
            int pieces = s.toAabbs().size();
            maxPieces = Math.max(maxPieces, pieces);
            sum += pieces;
            n++;
        }
        System.out.printf("voxel: Minecraft shape pieces (toAabbs) per block: intact %d, after 1200 rounds mean %.1f, max %d%n", intactPieces, sum / (double) n, maxPieces);
        System.out.printf("voxel: VoxelShape build %.1f us a block (16^3 voxels, CubeVoxelShape)%n", t / 1e3 / (n * reps));

        // ONE sledge hit (walls2): a player's box walking +z into the wall at x 1.2..1.8, Minecraft's own collide() on the shapes
        SoftWallMap w = new SoftWallMap();
        w.run(0, 0, 0, 0, 3, 3);
        AABB stand = new AABB(1.2, 0.0, -0.8, 1.8, 1.8, -0.2);
        double intact = walk(w, stand, 1.6);
        SoftWallProfiles.sledge(w, 0, 0, 1.5, 1.62, 1);           // the head lands at eye height (1.62), looking straight at the wall
        double sill = 1 / 16.0;                                    // the bottom plate stays: a 1/16 sill (vanilla's step-up takes up to 0.6)
        double lowCrouch = walk(w, new AABB(1.2, sill + 1e-4, -0.8, 1.8, sill + 1e-4 + 1.15, -0.2), 1.6);
        double lowLeft = walk(w, new AABB(1.13, sill + 1e-4, -0.8, 1.73, sill + 1e-4 + 1.15, -0.2), 1.6);   // off the middle by 0.07
        double crouch = walk(w, new AABB(1.2, sill + 1e-4, -0.8, 1.8, sill + 1e-4 + 1.5, -0.2), 1.6);
        double standing = walk(w, new AABB(1.2, sill + 1e-4, -0.8, 1.8, sill + 1e-4 + 1.8, -0.2), 1.6);
        double floor = walk(w, new AABB(1.2, 0.0, -0.8, 1.8, 1.15, -0.2), 1.6);
        double standFloor = walk(w, stand, 1.6);
        // the clear opening, read off the voxels of the blocks it is in: widest run at the sill + 0.5, tallest at its middle
        double[] clear = opening(w);
        System.out.printf("voxel: one sledge hit at 1.62: clear opening %.3f wide x %.3f high above the %.4f sill (to %.3f)%n", clear[0], clear[1], sill, sill + clear[1]);
        System.out.printf("voxel: walking 1.6 into it: standing 0.6 x 1.8 from the floor %.3f (stopped by the sill without vanilla's step-up; intact wall %.3f); over the sill: Siege low crouch 0.6 x 1.15 %.3f"
                + " (0.07 off centre %.3f), vanilla crouch 0.6 x 1.5 %.3f, standing %.3f; low crouch from the floor without stepping %.3f%n",
                standFloor, intact, lowCrouch, lowLeft, crouch, standing, floor);
        System.out.printf("voxel: margins for the Siege low crouch: width %.3f, height %.3f%n", clear[0] - 0.6, clear[1] - 1.15);
        // the lowest opening one hit makes: the head lower (1.0), the top at the foot + 1.5
        SoftWallMap w2 = new SoftWallMap();
        w2.run(0, 0, 0, 0, 3, 3);
        SoftWallProfiles.sledge(w2, 0, 0, 1.5, 1.0, 1);
        double[] clear2 = opening(w2);
        double low2 = walk(w2, new AABB(1.2, sill + 1e-4, -0.8, 1.8, sill + 1e-4 + 1.15, -0.2), 1.6);
        double van2 = walk(w2, new AABB(1.2, sill + 1e-4, -0.8, 1.8, sill + 1e-4 + 1.5, -0.2), 1.6);
        System.out.printf("voxel: one sledge hit at 1.0 (the lowest): clear %.3f wide x %.3f high; Siege low crouch %.3f, vanilla crouch %.3f of 1.6; margins %.3f wide, %.3f high%n",
                clear2[0], clear2[1], low2, van2, clear2[0] - 0.6, clear2[1] - 1.15);
        boolean ok = Math.abs(intact - (6 / 16.0 + 0.2)) < 1e-6 && lowCrouch > 1.6 - 1e-6 && lowLeft > 1.6 - 1e-6 && crouch > 1.6 - 1e-6
                && clear[0] >= 0.6 + 0.1 && clear[1] >= 1.15 + 0.2 && floor < 1.6
                && low2 > 1.6 - 1e-6 && clear2[0] >= 0.7 && clear2[1] >= 1.15 + 0.2;
        ok &= fourSteps();
        System.out.println(ok ? "voxel: checks passed" : "voxel: CHECK FAILED");
        if (!ok) {
            System.exit(1);
        }
    }

    /**
     * wallres (2026-11-25), the user's 4 steps as Minecraft collides them: a 4 x 4 pilot wall between a floor and a
     * ceiling, shot by rifles until holed all over, its middle 2 columns reinforced on the n-low side, a hard breach at
     * chest height (columns 0..2, rows 0..2, steel too). Every block's Minecraft shape (as SoftWall.toShape builds it) is
     * empty exactly where nothing is drawn; a standing player walks straight through the hole from either side; the
     * reinforced top row over the hole still stops a box raised into it.
     */
    static boolean fourSteps() throws Exception {
        SoftWallMap m = SoftWallTest.room(4, 4, true);
        Random rnd = new Random(5);
        for (int i = 0; i < 260; i++) {
            double u = 0.1 + rnd.nextDouble() * 3.8, y = 0.1 + rnd.nextDouble() * 3.8;
            SoftWallTest.straight(m, 0, 0, u, y, false, SoftWallProfiles.RIFLE);
        }
        for (int x = 1; x <= 2; x++) {
            for (int y = 0; y < 4; y++) {
                SoftWallCore.Record r = m.record(x, y, 0);
                r.steel = 1;
                r.steelGone = null;
                r.bumpAll();
            }
        }
        for (int x = 0; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                SoftWallCore.clear(m, x, y, 0, true);
            }
        }
        boolean agree = true;
        int solidBlocks = 0;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1];
            List<int[]> drawn = SoftWallCore.boxes(m.layout(x, y, 0), m.record(x, y, 0), null, 0, 0, 0, 0);
            VoxelShape s = shape(drawn);
            agree &= drawn.isEmpty() == s.isEmpty();
            solidBlocks += s.isEmpty() ? 0 : 1;
        }
        double in = 1.6, through = 1e9, back = -1e9, top = 1e9;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1];
            VoxelShape s = shape(SoftWallCore.boxes(m.layout(x, y, 0), m.record(x, y, 0), null, 0, 0, 0, 0)).move(x, y, 0);
            through = Math.min(through, s.collide(Direction.Axis.Z, new AABB(1.2, 0.0, -0.8, 1.8, 1.8, -0.2), in));
            back = Math.max(back, s.collide(Direction.Axis.Z, new AABB(1.2, 0.0, 1.2, 1.8, 1.8, 1.8), -in));
            top = Math.min(top, s.collide(Direction.Axis.Z, new AABB(1.2, 3.1, -0.8, 1.8, 3.9, -0.2), in));
        }
        System.out.printf("voxel: the user's 4 steps (shot, reinforced, hard breach): %d of 16 blocks still solid, drawn = solid in every block: %b;"
                + " a standing player walks %.3f of 1.6 in from the attackers' side, %.3f from the defenders', a box at the top row %.3f%n",
                solidBlocks, agree, through, -back, top);
        return agree && through > 1.6 - 1e-6 && -back > 1.6 - 1e-6 && top < 1.6 - 1e-6;
    }

    /** the sledge's clear opening in a 3 x 3 wall along x at z 0 (u 1.5): its width at the sill + 0.5 and its height at u 1.5 */
    static double[] opening(SoftWallMap w) throws Exception {
        boolean[][] solid = new boolean[48][48];         // u, y in cells over blocks x 0..2, y 0..2, any n
        for (int bx = 0; bx < 3; bx++) {
            for (int by = 0; by < 3; by++) {
                long[] v = SoftWallCore.voxels(SoftWallCore.boxes(w.layout(bx, by, 0), w.record(bx, by, 0), w, bx, by, 0, 0));
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            int i = (x * 16 + y) * 16 + z;
                            solid[bx * 16 + x][by * 16 + y] |= (v[i >> 6] & (1L << (i & 63))) != 0;
                        }
                    }
                }
            }
        }
        int row = 1 + 8, u0 = 24, u1 = 24;
        while (u0 > 0 && !solid[u0 - 1][row]) {
            u0--;
        }
        while (u1 < 48 && !solid[u1][row]) {
            u1++;
        }
        int y0 = 1, y1 = 1;
        while (y1 < 48 && !solid[24][y1]) {
            y1++;
        }
        return new double[]{(u1 - u0) / 16.0, (y1 - y0) / 16.0};
    }
}
