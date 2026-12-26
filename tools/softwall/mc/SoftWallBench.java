package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Random;

/**
 * 16 x 16 cells (the core before 2026-11-17 walls2) against 8 x 8 zones (after), the same scenes on the same wall with
 * each core's own profiles, offline: tools/softwall/run_bench.py compiles this file once against the backed-up 16 x 16
 * core and once against the live one. Only API both cores have is used (SoftWallMap.shoot, sphere, boxes, pack).
 * Measured: per hit time (trace + damage + the core's own cleanup), blocks whose update had to go out per tick (the
 * map's changed set: one block entity packet each), the drawn boxes per block (6 quads each: the mesh), Minecraft's
 * VoxelShape build time and its pieces (toAabbs), the packed record and the packet bytes, the record's memory.
 */
public final class SoftWallBench {
    static final int W = 6, H = 3;

    record Scene(String name, long nanos, int hits, int ticks, int sentBlocks, int sentBytes) {
    }

    static int packetBytes(int packLen) {
        // the block entity's update: NBT {sv, ep, ver, ax, base, uid, rec: byte[]} plus the packet's position and type
        int nbt = 1 + 2 + (1 + 2 + 2 + 4) * 6 + (1 + 2 + 3 + 4) + packLen + 1;
        return 1 + 8 + 1 + nbt;
    }

    static Scene shotgun(SoftWallMap m, Random rnd, int shells) {
        long t = 0;
        int hits = 0, sent = 0, bytes = 0;
        for (int s = 0; s < shells; s++) {
            m.changed.clear();
            double cu = 0.5 + rnd.nextDouble() * (W - 1), cy = 0.4 + rnd.nextDouble() * (H - 0.8);
            for (int k = 0; k < 8; k++) {      // close range: a spread of about 0.06 block (a few metres away)
                long t0 = System.nanoTime();
                SoftWallTest.straight(m, 0, 0, cu + rnd.nextGaussian() * 0.06, cy + rnd.nextGaussian() * 0.06, true, SoftWallProfiles.PELLET);
                t += System.nanoTime() - t0;
                hits++;
            }
            for (long k : m.changed) {
                sent++;
                bytes += packetBytes(SoftWallCore.pack(rec(m, k)).length);
            }
        }
        return new Scene("shotgun, " + shells + " shells x 8 pellets", t, hits, shells, sent, bytes);
    }

    static Scene firefight(SoftWallMap m, Random rnd, int rounds) {
        long t = 0;
        int sent = 0, bytes = 0, ticks = 0;
        for (int i = 0; i < rounds; i++) {
            if (i % 3 == 0) {               // three shooters: three rounds a tick
                for (long k : m.changed) {
                    sent++;
                    bytes += packetBytes(SoftWallCore.pack(rec(m, k)).length);
                }
                m.changed.clear();
                ticks++;
            }
            double wu = 0.2 + rnd.nextDouble() * (W - 0.4), wy = 0.2 + rnd.nextDouble() * (H - 0.4);
            long t0 = System.nanoTime();
            SoftWallTest.straight(m, 0, 0, wu, wy, rnd.nextBoolean(), i % 3 == 0 ? SoftWallProfiles.PISTOL : SoftWallProfiles.RIFLE);
            t += System.nanoTime() - t0;
        }
        return new Scene("firefight, " + rounds + " rifle/pistol rounds", t, rounds, ticks, sent, bytes);
    }

    static Scene blast(SoftWallMap m, double radius) {
        m.changed.clear();
        long t0 = System.nanoTime();
        SoftWallCore.sphere(m, W / 2.0, 1.4, 0.3, SoftWallProfiles.explosion(radius));
        long t = System.nanoTime() - t0;
        int bytes = 0;
        for (long k : m.changed) {
            bytes += packetBytes(SoftWallCore.pack(rec(m, k)).length);
        }
        return new Scene("explosion, radius " + radius, t, 1, 1, m.changed.size(), bytes);
    }

    static SoftWallCore.Record rec(SoftWallMap m, long k) {
        int x = (int) (k >> 42), y = (int) ((k >> 21) & 0x1FFFFF), z = (int) (k & 0x1FFFFF);
        return m.record((x << 11) >> 11, (y << 11) >> 11, (z << 11) >> 11);
    }

    static void report(String label, SoftWallMap m, Scene s) throws Exception {
        int n = 0, sumBoxes = 0, maxBoxes = 0, sumPieces = 0, maxPieces = 0, sumPack = 0, maxPack = 0;
        long tBoxes = 0, tShape = 0, tClosed = 0;
        int reps = 100;
        long mem = 0;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            SoftWallCore.Layout L = m.layout(x, y, z);
            SoftWallCore.Record r = m.record(x, y, z);
            List<int[]> bx = null;
            long t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                bx = SoftWallCore.boxes(L, r, m, x, y, z, 0);
            }
            tBoxes += System.nanoTime() - t0;
            VoxelShape vs = null;
            t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                vs = SoftWallVoxelCheck.shape(bx);
            }
            tShape += System.nanoTime() - t0;
            t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                SoftWallCore.boxes(L, r, m, x, y, z, 2);
            }
            tClosed += System.nanoTime() - t0;
            int pieces = vs.toAabbs().size();
            sumPieces += pieces;
            maxPieces = Math.max(maxPieces, pieces);
            sumBoxes += bx.size();
            maxBoxes = Math.max(maxBoxes, bx.size());
            int pk = SoftWallCore.pack(r).length;
            sumPack += pk;
            maxPack = Math.max(maxPack, pk);
            for (byte[][] a : new byte[][][]{r.surf, r.stud, r.plate}) {
                for (byte[] b : a) {
                    mem += b == null ? 0 : 16 + b.length;
                }
            }
            n++;
        }
        System.out.printf("bench %s | %s: %.1f us a hit; %d block updates over %d ticks (%.2f a tick), %d bytes (%.0f a tick)%n", label, s.name(),
                s.nanos() / 1e3 / s.hits(), s.sentBlocks(), s.ticks(), s.sentBlocks() / (double) s.ticks(), s.sentBytes(), s.sentBytes() / (double) s.ticks());
        System.out.printf("bench %s |   after it, per block: boxes mean %.1f max %d (quads x6), box rebuild %.1f us, VoxelShape %.1f us, pieces mean %.1f max %d, "
                        + "closed shape %.1f us, packed mean %.0f max %d bytes, record memory %d bytes for %d blocks%n", label, sumBoxes / (double) n, maxBoxes,
                tBoxes / 1e3 / (n * reps), tShape / 1e3 / (n * reps), sumPieces / (double) n, maxPieces, tClosed / 1e3 / (n * reps), sumPack / (double) n, maxPack, mem, n);
    }

    static SoftWallMap wall() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, W, H);
        return m;
    }

    public static void main(String[] args) throws Exception {
        String label = args.length > 0 ? args[0] : "?";
        // the JIT warmed up on walls of their own first
        for (int i = 0; i < 3; i++) {
            Random r = new Random(100 + i);
            shotgun(wall(), r, 40);
            firefight(wall(), r, 600);
            blast(wall(), 2.0);
        }
        for (int kind = 0; kind < 3; kind++) {      // each scene 7 times on fresh walls: the time is the mean, the rest from the last
            long nanos = 0;
            int hits = 0;
            SoftWallMap last = null;
            Scene sc = null;
            for (int rep = 0; rep < 7; rep++) {
                SoftWallMap m = wall();
                Random r = new Random(1000 * kind + rep);
                sc = kind == 0 ? shotgun(m, r, 25) : kind == 1 ? firefight(m, r, 900) : blast(m, 2.0);
                nanos += sc.nanos();
                hits += sc.hits();
                last = m;
            }
            report(label, last, new Scene(sc.name() + " (x7)", nanos * sc.hits() / hits, sc.hits(), sc.ticks(), sc.sentBlocks(), sc.sentBytes()));
        }
        System.out.println("bench " + label + " | done");
    }
}
