package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Layout;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Record;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;

import java.util.List;
import java.util.Random;

import static com.portvalkyrie.m6s.siege.softwall.SoftWallCore.*;

/**
 * Offline unit test of the pilot soft wall's core (SoftWallCore, SoftWallProfiles), and its timings and sizes.
 * Run: py -3.13 tools/softwall/run.py  (javac + java, nothing else)
 */
public final class SoftWallTest {
    static int pass, fail;

    static void check(boolean ok, String what) {
        if (ok) {
            pass++;
        } else {
            fail++;
            System.out.println("FAIL: " + what);
        }
    }

    static int gone(Record r, int p, int layer) {
        int n = 0;
        for (int i = 0; i < CELLS; i++) {
            n += r.surfHp(p, layer, i % G, i / G) <= 0 ? 1 : 0;
        }
        return n;
    }

    static boolean cellGone(Record r, int layer, int u, int v) {
        return r.surfHp(0, layer, u, v) <= 0;
    }

    /** a shot straight through a wall at world (wx along the run, wy), from the n-low or n-high side */
    static SoftWallMap.Result straight(SoftWallMap m, int axis, int nBlock, double wu, double wy, boolean fromLow, SoftWallCore.Bullet b) {
        double n0 = fromLow ? nBlock - 1.5 : nBlock + 2.5, n1 = fromLow ? nBlock + 2.5 : nBlock - 1.5;
        double[] f = axis == 0 ? new double[]{wu, wy, n0} : new double[]{n0, wy, wu};
        double[] t = axis == 0 ? new double[]{wu, wy, n1} : new double[]{n1, wy, wu};
        return m.shoot(f, t, b);
    }

    public static void main(String[] args) {
        layouts();
        bothFaces();
        holesAndStuds();
        boundaryAndJoin();
        fastAndSplit();
        shotgunSledgeBlast();
        zones();
        settling();
        steel();
        supportAndCleanup();
        packing();
        closing();
        corners();
        anchoring();
        wallres();
        wallres2();
        wallres3();
        mirrorHousing();
        mirrorThin();
        profiles();
        System.out.println("softwall core: " + pass + " checks passed, " + fail + " failed");
        perf();
        if (fail > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------------------------------------

    static void layouts() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 3, 2);
        Layout mid = m.layout(1, 0, 0), end = m.layout(0, 1, 0);
        check(mid.lo && mid.hi && !mid.down && mid.up && mid.plate(0) && !mid.plate(1), "middle bottom block: both ends go on, bottom plate only");
        check(mid.stud(0, 0) == 3 && mid.stud(0, 1) == 11 && mid.stud(0, 2) < 0 && mid.stud(0, 3) < 0, "middle block: studs at 3 and 11, no end studs");
        check(!end.lo && end.hi && end.stud(0, 2) == 0 && end.stud(0, 0) == 3 && end.plate(1) && !end.plate(0), "free end: end stud flush at 0, top plate");
        // studs 8 cells apart all along the run, across block boundaries
        int[] last = {-100};
        boolean even = true;
        for (int bx = 0; bx < 3; bx++) {
            Layout L = m.layout(bx, 0, 0);
            for (int s : new int[]{0, 1}) {
                int us = L.stud(0, s);
                if (us >= 0) {
                    int w = bx * G + us;
                    if (last[0] > -100 && w - last[0] != 8) {
                        even = false;
                    }
                    last[0] = w;
                }
            }
        }
        check(even, "regular studs are 8 cells apart across block boundaries");
        check(T == 4 && N0 == 6 && N1 == 10 && Math.abs(faceN(new Record(), 0) - 0.375) < 1e-9 && Math.abs(thickness(new Record()) - 0.25) < 1e-9,
                "thickness 4/16, centred (faces at 0.375 and 0.625)");
    }

    static void bothFaces() {
        // a shot at the same world spot from either side, on walls along x and along z: the same cells go on both surfaces
        for (int axis = 0; axis < 2; axis++) {
            for (boolean low : new boolean[]{true, false}) {
                SoftWallMap m = new SoftWallMap();
                m.run(0, 0, 0, axis, 3, 1);
                SoftWallMap.Result res = straight(m, axis, 0, 1 + 7.5 / 16, 9.5 / 16, low, SoftWallProfiles.RIFLE);
                Record r = m.record(axis == 0 ? 1 : 0, 0, axis == 0 ? 0 : 1);
                check(!res.stopped && cellGone(r, 0, 7, 9) && cellGone(r, 1, 7, 9), "axis " + axis + (low ? " from n-low" : " from n-high")
                        + ": zone of cell (7, 9) gone on both surfaces");
                check(gone(r, 0, 0) == gone(r, 0, 1) && gone(r, 0, 0) == ZS * ZS, "axis " + axis + ": one zone each face (got " + gone(r, 0, 0) + ", " + gone(r, 0, 1) + ")");
                check(res.contacts == 2 && Math.abs(res.energy - (12 - 2)) < 1e-6, "axis " + axis + ": two surfaces, energy 12 - 2");
            }
        }
    }

    static void holesAndStuds() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 3, 1);
        Record r = m.record(1, 0, 0);
        // a pistol round cracks the zone it hits (12 -> 4) and opens nothing; the second in the same zone opens it
        SoftWallMap.Result p1 = straight(m, 0, 0, 1 + 7.5 / 16, 8.5 / 16, true, SoftWallProfiles.PISTOL);
        check(p1.contacts == 2 && !cellGone(r, 0, 7, 8) && r.surfHp(0, 0, 7, 8) == SURF_HP - 8, "one pistol round: the zone cracked (12 -> 4), no hole yet");
        straight(m, 0, 0, 1 + 7.5 / 16, 8.5 / 16, true, SoftWallProfiles.PISTOL);
        check(cellGone(r, 0, 7, 8) && cellGone(r, 0, 6, 9) && cellGone(r, 1, 7, 8), "the second in the same zone: a 1/8 hole (the whole zone) through both faces");
        int v0 = r.version;
        SoftWallMap.Result again = straight(m, 0, 0, 1 + 7.5 / 16, 8.5 / 16, true, SoftWallProfiles.PISTOL);
        check(again.contacts == 0 && !again.stopped && again.energy == SoftWallProfiles.PISTOL.pen && r.version == v0,
                "a third through the same hole meets nothing and changes nothing");
        // a pistol into a stud (u 3..5) stops in it; a rifle goes through it
        SoftWallMap.Result p = straight(m, 0, 0, 1 + 4.0 / 16, 8.5 / 16, true, SoftWallProfiles.PISTOL);
        check(p.stopped && p.stopMat.equals("stud") && !cellGone(r, 1, 4, 8) && r.studHp(0, 0, 8) == STUD_HP - 3,
                "pistol into a stud: stopped in the stud's segment (12 -> 9), nothing behind");
        SoftWallMap.Result q = straight(m, 0, 0, 1 + 12.0 / 16, 5.5 / 16, true, SoftWallProfiles.RIFLE);
        check(!q.stopped && cellGone(r, 0, 12, 5) && cellGone(r, 1, 12, 5) && r.studHp(0, 1, 5) == STUD_HP - 5 && Math.abs(q.energy - (12 - 6)) < 1e-6,
                "rifle through a stud: one zone each face, the stud's segment 12 -> 7, energy 12 - 6");
        // the stud's segment cut through: a pistol there now passes
        for (int i = 0; i < 4; i++) {
            r.hitStud(0, 0, 10, 3);
        }
        r.hitSurf(0, 0, 4, 10, 99);
        r.hitSurf(0, 1, 4, 10, 99);
        SoftWallMap.Result cut = straight(m, 0, 0, 1 + 4.5 / 16, 10.5 / 16, true, SoftWallProfiles.PISTOL);
        check(!cut.stopped && cut.contacts == 0, "a cut stud segment with both holes: the pistol goes through untouched");
    }

    static void boundaryAndJoin() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 2, 1);
        Record a = m.record(0, 0, 0), b = m.record(1, 0, 0);
        straight(m, 0, 0, 1 - 0.3 / 16, 8.5 / 16, true, SoftWallProfiles.LARGE);
        check(cellGone(a, 0, 15, 8) && cellGone(b, 0, 0, 8) && cellGone(a, 1, 15, 8) && cellGone(b, 1, 0, 8),
                "a big hit on the block boundary opens zones on both blocks, both faces");
        check(m.changed.contains(SoftWallMap.key(0, 0, 0)) && m.changed.contains(SoftWallMap.key(1, 0, 0)), "both blocks marked changed (both redrawn)");
        // the ring: the zone in the middle of four pistol hits, each in a zone beside it, falls (4 x 3 = 12)
        SoftWallMap k = new SoftWallMap();
        k.run(0, 0, 0, 0, 1, 1);
        Record s = k.record(0, 0, 0);
        for (double[] at : new double[][]{{7.7, 9}, {10.3, 9}, {9, 7.7}, {9, 10.3}}) {
            straight(k, 0, 0, at[0] / 16, at[1] / 16, true, SoftWallProfiles.PISTOL);
        }
        check(cellGone(s, 0, 8, 8) && cellGone(s, 0, 9, 9), "the zone in the middle of four pistol hits falls (ring 4 x 3 = 12)");
    }

    /** 문턱 위 0.6 x 1.5 몸이 통과할 자리가 구멍 안에 있는지 확인 (x 방향 벽, 블록 z 0, 바닥 y 0) */
    static boolean crouchWay(SoftWallMap m, double hu) {
        for (double cu = hu - 0.12; cu <= hu + 0.12 + 1e-9; cu += 0.01) {
            if (bodyFree(m, cu - 0.3, cu + 0.3, 1 / 16.0, 1 / 16.0 + 1.5)) {
                return true;
            }
        }
        return false;
    }

    static boolean bodyFree(SoftWallMap m, double u0, double u1, double v0, double v1) {
        for (int bx = (int) Math.floor(u0); bx <= (int) Math.floor(u1 - 1e-9); bx++) {
            for (int by = (int) Math.floor(v0); by <= (int) Math.floor(v1 - 1e-9); by++) {
                Layout L = m.layout(bx, by, 0);
                if (L == null) {
                    continue;
                }
                for (int[] b : SoftWallCore.boxes(L, m.record(bx, by, 0), null, 0, 0, 0, 0)) {
                    double x0 = bx + b[BX0] / 16.0, x1 = bx + b[BX1] / 16.0, y0 = by + b[BY0] / 16.0, y1 = by + b[BY1] / 16.0;
                    if (x0 < u1 - 1e-9 && x1 > u0 + 1e-9 && y0 < v1 - 1e-9 && y1 > v0 + 1e-9) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    static void shotgunSledgeBlast() {
        int[] near = new int[2], far = new int[2];
        for (int t = 0; t < 2; t++) {
            SoftWallMap m = new SoftWallMap();
            m.run(0, 0, 0, 0, 3, 2);
            Random rnd = new Random(7);
            double spread = t == 0 ? 0.04 : 0.25;     // a few metres away, about fifteen
            for (int i = 0; i < 8; i++) {      // one shell: 8 pellets
                straight(m, 0, 0, 1.5 + rnd.nextGaussian() * spread, 1.0 + rnd.nextGaussian() * spread, true, SoftWallProfiles.PELLET);
            }
            int[] res = holes(m, 3, 2);
            if (t == 0) {
                near = res;
            } else {
                far = res;
            }
        }
        check(near[1] >= 8 && near[1] <= 30 && near[0] == near[1], "one shell of 8 pellets up close: one wide local hole of " + near[1] + " zones (8..30), never the wall (far: biggest " + far[1] + " of " + far[0] + ")");
        check(far[1] < near[1] && far[0] >= far[1], "the same shell from further away: scattered, its biggest hole " + far[1] + " zones of " + far[0] + " open (the rest cracked)");
        SoftWallMap s = new SoftWallMap();
        s.run(0, 0, 0, 0, 3, 3);
        for (int ax = 0; ax <= 1; ax++) {
            for (double head : new double[]{1.1, 2.5}) {
                SoftWallMap wall = new SoftWallMap();
                wall.run(0, 0, 0, ax, 3, 4);
                SoftWallProfiles.sledge(wall, ax, 0, 1.5, head, (int) head);
                int row = head > 2 ? 2 : 0;
                for (int face = 0; face < 2; face++) {
                    Record left = wall.record(0, row, 0), right = wall.record(ax == 0 ? 2 : 0, row, ax == 1 ? 2 : 0);
                    check(cellGone(left, face, 15, 8) && cellGone(right, face, 0, 8)
                            && !cellGone(left, face, 13, 8) && !cellGone(right, face, 2, 8), "슬렛지 좌우 폭 20/16");
                }
            }
        }
        SoftWallProfiles.sledge(s, 0, 0, 1.5, 1.1, 1);
        Record mid = s.record(1, 0, 0), up = s.record(1, 1, 0);
        int front = gone(mid, 0, 0) + gone(up, 0, 0), back = gone(mid, 0, 1) + gone(up, 0, 1);
        check(front == back && front >= 12 * 16 + 12 * 8, "one sledge hit at 1.1: through both surfaces from the floor to 1.5 (" + front + " cells a face)");
        boolean lower = true, upper = true;
        for (int v = 0; v < G; v++) {
            for (int u = 2; u < 14; u++) {
                lower &= cellGone(mid, 0, u, v) && cellGone(mid, 1, u, v);
                upper &= v >= 8 || cellGone(up, 0, u, v) && cellGone(up, 1, u, v);
            }
        }
        check(lower && upper, "one sledge hit: 12 cells (0.75) wide, open from the floor to 1.5 (the clear way a crouching body needs)");
        check(mid.studHp(0, 0, 8) == 0 && mid.studHp(0, 1, 8) == 0 && up.studHp(0, 0, 4) == 0 && up.studHp(0, 1, 4) == 0 && up.studHp(0, 0, 12) > 0,
                "one sledge hit: the studs in the opening are cut to 1.5, the rest of them hangs from the top");
        check(mid.plateHp(0, 0, 8) > 0, "the bottom plate stays (a 1/16 sill)");
        // 문턱(1/16) 위에 선 웅크린 몸(폭 0.6, 높이 1.5)이 지나갈 자리가 있는지 확인
        for (double head : new double[]{0.9, 1.1, 1.27, 1.62}) {
            for (double hu : new double[]{1.5, 1.56, 1.44, 1.31}) {
                SoftWallMap c = new SoftWallMap();
                c.run(0, 0, 0, 0, 3, 3);
                SoftWallProfiles.sledge(c, 0, 0, hu, head, 1);
                check(crouchWay(c, hu), "one sledge hit (head " + head + ", u " + hu + "): a crouching body (0.6 x 1.5) on the sill fits through");
            }
        }
        SoftWallMap hi = new SoftWallMap();
        hi.run(0, 0, 0, 0, 3, 3);
        SoftWallProfiles.sledge(hi, 0, 0, 1.5, 2.5, 2);
        check(gone(hi.record(1, 0, 0), 0, 0) == 0 && gone(hi.record(1, 2, 0), 0, 0) > 0, "a high hit (2.5): a hole round the head, the wall below it stands");
        SoftWallMap e = new SoftWallMap();
        e.run(0, 0, 0, 0, 3, 3);
        SoftWallCore.sphere(e, 1.5, 1.5, 0.3, SoftWallProfiles.explosion(1.25));
        int blast = 0;
        for (long[] w : e.walls()) {
            Record r = e.record((int) w[0], (int) w[1], (int) w[2]);
            blast += gone(r, 0, 0);
        }
        check(blast > 300, "a grenade's share (1.25) bursting on the wall's face: a big hole (" + blast + " front cells)");
    }

    /** the front zones gone over a wall of w x h blocks at (0, 0, 0) along x: {all of them, the biggest connected hole} */
    static int[] holes(SoftWallMap m, int w, int h) {
        int W = w * Z, H = h * Z;
        boolean[] g = new boolean[W * H], seen = new boolean[W * H];
        int all = 0, best = 0;
        for (int i = 0; i < W * H; i++) {
            int u = i % W, v = i / W;
            g[i] = m.record(u / Z, v / Z, 0).zoneHp(0, 0, u % Z, v % Z) <= 0;
            all += g[i] ? 1 : 0;
        }
        for (int i = 0; i < W * H; i++) {
            if (!g[i] || seen[i]) {
                continue;
            }
            java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>(List.of(i));
            seen[i] = true;
            int n = 0;
            while (!q.isEmpty()) {
                int c = q.poll();
                n++;
                int u = c % W, v = c / W;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int uu = u + d[0], vv = v + d[1];
                    if (uu >= 0 && uu < W && vv >= 0 && vv < H && g[vv * W + uu] && !seen[vv * W + uu]) {
                        seen[vv * W + uu] = true;
                        q.add(vv * W + uu);
                    }
                }
            }
            best = Math.max(best, n);
        }
        return new int[]{all, best};
    }

    static void zones() {
        // 8 x 8 zones: what a hit sends and what it changes
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 1, 1);
        Record r = m.record(0, 0, 0);
        int shape = r.shapeVersion, look = r.lookVersion;
        straight(m, 0, 0, 3.0 / 16, 3.0 / 16, true, SoftWallProfiles.PELLET);     // 7 of 12: stage 2, nothing goes
        check(r.shapeVersion == shape && r.lookVersion == look + 1 && m.changed.size() == 1, "a pellet's crack: drawn again (stage), the shapes kept");
        m.changed.clear();
        r.hitZone(0, 0, 6, 6, 2);      // 12 -> 10: stage 0 -> 1
        r.commit();
        int ver = r.version, look2 = r.lookVersion;
        r.hitZone(0, 0, 6, 6, 1);      // 10 -> 9 within stage 1: hit points only
        int ch = r.commit();
        check(ch == CH_HP && r.lookVersion == look2 && r.version == ver + 1, "hit points under a stage: saved only (no packet, no redraw)");
        straight(m, 0, 0, 3.0 / 16, 3.0 / 16, true, SoftWallProfiles.PELLET);
        check(r.shapeVersion == shape + 1 && cellGone(r, 0, 3, 3), "the zone's hit points run out: it goes, the shapes follow");
        check(boxes(m.layout(0, 0, 0), r, m, 0, 0, 0, 0).stream().filter(b -> b[BMAT] == MAT_SURF).allMatch(b ->
                (b[0] % ZS == 0) && (b[3] % ZS == 0) && (b[1] % ZS == 0) && (b[4] % ZS == 0)), "the surfaces' boxes lie on the zone grid");
        check(!cracks(m.layout(0, 0, 0), r).isEmpty(), "cracked zones give crack marks");
    }

    static void settling() {
        // a strip of drywall left between the studs at the foot of the upper block, the lower block's top gone: it falls
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 1, 2);
        Record lo = m.record(0, 0, 0), up = m.record(0, 1, 0);
        for (int zu = 0; zu < Z; zu++) {
            lo.hitZone(0, 0, zu, Z - 1, 99);
            for (int zv = 1; zv < Z; zv++) {
                up.hitZone(0, 0, zu, zv, 99);
            }
            if (zu < 3 || zu > 4) {
                up.hitZone(0, 0, zu, 0, 99);
            }
        }
        SoftWallCore.Batch b = new SoftWallCore.Batch();
        b.add(0, 1, 0);
        finish(m, b);
        check(up.zoneHp(0, 0, 3, 0) == 0 && up.zoneHp(0, 0, 4, 0) == 0, "a strip between the studs held by nothing across the block edge falls");
        // the same strip over a stud stays (screwed to it)
        SoftWallMap n = new SoftWallMap();
        n.run(0, 0, 0, 0, 1, 2);
        Record lo2 = n.record(0, 0, 0), up2 = n.record(0, 1, 0);
        for (int zu = 0; zu < Z; zu++) {
            lo2.hitZone(0, 0, zu, Z - 1, 99);
            for (int zv = 1; zv < Z; zv++) {
                up2.hitZone(0, 0, zu, zv, 99);
            }
            if (zu != 2) {
                up2.hitZone(0, 0, zu, 0, 99);
            }
        }
        SoftWallCore.Batch b2 = new SoftWallCore.Batch();
        b2.add(0, 1, 0);
        finish(n, b2);
        check(up2.zoneHp(0, 0, 2, 0) > 0, "a piece over a stud stays: screwed to it");
        // a corner: the wall the arm reached is cleared whole (a breach): the arm goes with it, no stub stands out of the corner
        SoftWallMap c = new SoftWallMap();
        c.run(0, 0, 0, 0, 3, 1);
        c.run(2, 0, 1, 1, 2, 1);
        Layout cl = c.layout(2, 0, 0);
        check(cl.armHi && boxes(cl, c.record(2, 0, 0), c, 2, 0, 0, 0).stream().anyMatch(bx -> bx[BAXIS] == 1), "the corner block has its arm");
        SoftWallCore.clear(c, 2, 0, 1, false);
        boolean armGone = boxes(cl, c.record(2, 0, 0), c, 2, 0, 0, 0).stream().noneMatch(bx -> bx[BAXIS] == 1);
        check(armGone && c.changed.contains(SoftWallMap.key(2, 0, 0)), "the wall the arm reached is cleared: the arm is gone too, its block redrawn");
        check(gone(c.record(2, 0, 0), 0, 0) == 0, "the corner block's own wall stays");
        // an explosion's crumbs: nothing is left floating in the blown-out blocks
        SoftWallMap e = new SoftWallMap();
        e.run(0, 0, 0, 0, 5, 3);
        SoftWallCore.sphere(e, 2.5, 1.5, 0.3, SoftWallProfiles.explosion(2.4));
        int floating = 0;
        for (long[] w : e.walls()) {
            floating += loose(e, (int) w[0], (int) w[1], (int) w[2]) > 0 ? 1 : 0;     // nothing changed: what would still fall
        }
        check(floating == 0, "after a big blast, nothing that holds on nothing is left (" + floating + " blocks would still lose a piece)");
    }

    static void fastAndSplit() {
        // a fast round (10 blocks in a tick) at a grazing 8 degrees still meets both thin surfaces
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 8, 1);
        double ang = Math.toRadians(8);
        double[] f = {-1, 0.5, 0.5 - 5 * Math.sin(ang)}, t = {-1 + 10 * Math.cos(ang), 0.5, 0.5 + 5 * Math.sin(ang)};
        SoftWallMap.Result r = m.shoot(f, t, SoftWallProfiles.LARGE);
        check(r.contacts >= 2, "a 10-block step at 8 degrees meets the thin surfaces (" + r.contacts + " contacts)");
        // the same segment in one piece or split at a point inside the front surface: the same energy spent
        Layout L = m.layout(3, 0, 0);
        Record rec = new Record();
        double[] a = {0.4, 0.5, -1}, b = {0.47, 0.52, 2};
        double split = (N0 + 0.5) / 16.0;
        double ts = (split - a[2]) / (b[2] - a[2]);
        double[] mid = {a[0] + (b[0] - a[0]) * ts, a[1] + (b[1] - a[1]) * ts, split};
        Shot whole = shoot(L, rec, a, b, 50);
        Shot s1 = shoot(L, rec, a, mid, 50);
        Shot s2 = shoot(L, rec, mid, b, s1.energy);
        check(Math.abs(whole.energy - s2.energy) < 1e-6, "a step split inside the front surface costs the same (" + whole.energy + " vs " + s2.energy + ")");
        check(s2.hits.size() > 0 && s1.hits.get(s1.hits.size() - 1).key() == s2.hits.get(0).key(),
                "the cell the split was in is the same contact on both sides of it (its damage is not done twice: skipFirst)");
        // a ray along the cavity, parallel to the faces: only the studs
        Shot along = shoot(L, rec, new double[]{-0.1, 0.5, 0.5}, new double[]{1.1, 0.5, 0.5}, 100);
        boolean studsOnly = !along.hits.isEmpty() && along.hits.stream().allMatch(c -> c.mat == MAT_STUD);
        check(studsOnly && along.hits.size() == 2, "a ray down the cavity meets the two studs only (" + along.hits.size() + ")");
    }

    static void steel() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 2, 1);
        Record r = m.record(0, 0, 0);
        r.steel = 1;     // the steel on the n-low face
        check(Math.abs(faceN(r, 0) - 5 / 16.0) < 1e-9 && Math.abs(thickness(r) - 5 / 16.0) < 1e-9, "steel: the n-low face moves out 1/16, 5/16 thick");
        SoftWallMap.Result fromSteel = straight(m, 0, 0, 0.5, 0.5, true, SoftWallProfiles.LARGE);
        check(fromSteel.stopped && fromSteel.stopMat.equals("steel") && gone(r, 0, 0) == 0 && Math.abs(fromSteel.stopAt[2] - 5 / 16.0) < 1e-6,
                "from the steel side: stopped on the steel's face, the drywall untouched");
        SoftWallMap.Result fromSoft = straight(m, 0, 0, 0.5, 0.5, false, SoftWallProfiles.LARGE);
        check(fromSoft.stopped && fromSoft.stopMat.equals("steel") && cellGone(r, 1, 8, 8) && cellGone(r, 0, 8, 8),
                "from the soft side: both surfaces holed, stopped on the steel (old holes never get through the steel)");
        Layout L = m.layout(0, 0, 0);
        clear(L, r, false);
        check(r.steelAt(3, 3) && gone(r, 0, 0) > 200, "a soft breach's clear leaves the steel");
        clear(L, r, true);
        check(!r.steelAt(3, 3), "a hard breach's clear takes the steel");
        r.baseSteel = 2;
        r.reset();
        check(r.steel == 2 && !r.damaged(), "a round's reset: whole, with the map's own steel (base) back");
    }

    static void supportAndCleanup() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 3, 3);
        double whole = support(m, 0, 0, 0, 1.0, 2.0, 0.75, 2.25);
        check(Math.abs(whole - 1) < 1e-9, "a breach pad's footprint on an intact wall: held 100%");
        SoftWallProfiles.sledge(m, 0, 0, 1.5, 1.2, 1);
        double holed = support(m, 0, 0, 0, 1.0, 2.0, 0.25, 1.75);
        check(holed < 0.5, "the same footprint over a sledge hole: held " + Math.round(holed * 100) + "% (under the pad's 50%)");
        double cl = support(m, 0, 0, 0, 1.24, 1.76, 0.6, 1.1);
        check(cl < 0.1, "a cluster's footprint right over the hole: held " + Math.round(cl * 100) + "%");
        // a plain wall beside the pilot holds; air does not
        SoftWallMap n = new SoftWallMap();
        n.run(0, 0, 0, 0, 1, 1);
        n.solid(1, 0, 0, true);
        double half = support(n, 0, 0, 0, 0.5, 1.5, 0.25, 0.75);
        n.solid(1, 0, 0, false);
        double air = support(n, 0, 0, 0, 0.5, 1.5, 0.25, 0.75);
        check(Math.abs(half - 1) < 1e-9 && Math.abs(air - 0.5) < 1e-9, "beside a solid block 100%, beside air 50%");
        // a crumb of surface left alone in a hole falls; a stud piece with nothing round it falls
        Layout L = n.layout(0, 0, 0);
        Record r = n.record(0, 0, 0);
        for (int zu = 3; zu <= 5; zu++) {
            for (int zv = 3; zv <= 5; zv++) {
                if (!(zu == 4 && zv == 4)) {
                    r.hitZone(0, 0, zu, zv, 99);
                }
            }
        }
        cleanup(L, r);
        check(cellGone(r, 0, 8, 8), "a lone zone of surface in a hole, on no stud, falls out");
        for (int zv = 0; zv < Z; zv++) {
            for (int zu = 1; zu <= 2; zu++) {
                r.hitZone(0, 0, zu, zv, 99);
                r.hitZone(0, 1, zu, zv, 99);
            }
        }
        r.hitStudSeg(0, 0, 1, 99);
        r.hitStudSeg(0, 0, 3, 99);
        cleanup(L, r);
        check(r.studSegHp(0, 0, 2) == 0 && r.studSegHp(0, 0, 0) > 0,
                "a stud cut in its 2nd and 4th segments with its drywall gone: the piece between falls, the foot on the plate stays");
    }

    static void packing() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 1, 1);
        Record r = m.record(0, 0, 0);
        check(pack(r).length == 4, "an intact record packs to 4 bytes");
        Random rnd = new Random(3);
        for (int i = 0; i < 60; i++) {
            straight(m, 0, 0, rnd.nextDouble(), rnd.nextDouble(), rnd.nextBoolean(), SoftWallProfiles.RIFLE);
        }
        r.steel = 2;
        r.takeSteel(5, 5);
        byte[] b = pack(r);
        Record u = unpack(b);
        boolean same = u != null && u.steel == 2 && !u.steelAt(5, 5) && u.steelAt(6, 5);
        for (int p = 0; p < PANELS && same; p++) {
            for (int i = 0; i < 2 * CELLS && same; i++) {
                same = r.surfHp(p, i / CELLS, i % G, (i % CELLS) / G) == u.surfHp(p, i / CELLS, i % G, (i % CELLS) / G);
            }
            for (int i = 0; i < SLOTS * G && same; i++) {
                same = r.studHp(p, i / G, i % G) == u.studHp(p, i / G, i % G);
            }
        }
        check(same, "pack / unpack gives the same record back");
        check(b.length == 4 + 32 + PANEL_BYTES, "a damaged block with steel taken packs to " + b.length + " bytes");
        check(unpack(new byte[]{9, 0, 0, 0}) == null && unpack(new byte[]{1, 0, 0, 1}) == null, "a wrong schema or a short record is refused");
        // a 16 x 16 record (schema 1) is migrated, never mended: a zone with one of its cells gone is gone
        byte[] old = new byte[4 + 256 + 32 + 16];
        old[0] = 1;
        old[3] = 1;
        java.util.Arrays.fill(old, 4, 4 + 256, (byte) 0x66);              // cells at 6
        java.util.Arrays.fill(old, 4 + 256, old.length, (byte) 0xCC);     // studs and plates at 12
        old[4 + (8 * 16 + 8) / 2] = (byte) 0x60;                          // cell (8, 8) of the front gone, (9, 8) at 6
        old[4 + 256 + (2 * 16 + 4) / 2] = (byte) 0xC0;                    // stud slot 2's old segment 4 gone
        Record mg = unpack(old);
        check(mg != null && mg.zoneHp(0, 0, 4, 4) == 0 && mg.zoneHp(0, 0, 3, 4) == SURF_HP && mg.zoneHp(0, 1, 4, 4) == SURF_HP,
                "schema 1 migrated: the zone holding a gone cell is gone, the rest whole");
        check(mg != null && mg.studSegHp(0, 2, 1) == 0 && mg.studSegHp(0, 2, 0) == STUD_HP, "schema 1 migrated: a stud segment holding a gone segment is gone");
    }

    static void closing() {
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 1, 1);
        Layout L = m.layout(0, 0, 0);
        Record r = m.record(0, 0, 0);
        r.hitZone(0, 0, 4, 4, 99);     // a one-zone (2-cell) hole through both surfaces
        r.hitZone(0, 1, 4, 4, 99);
        long[] exact = voxels(boxes(L, r, m, 0, 0, 0, 0)), closed2 = voxels(boxes(L, r, m, 0, 0, 0, 2));
        int vi = (8 * G + 8) * G + N0;
        check((exact[vi >> 6] & (1L << (vi & 63))) == 0 && (closed2[vi >> 6] & (1L << (vi & 63))) != 0,
                "a 2-cell hole: open for a player's shape, shut for a thing 4 cells (0.25) wide");
        for (int zu = 2; zu < 7; zu++) {
            for (int zv = 2; zv < 7; zv++) {
                r.hitZone(0, 0, zu, zv, 99);
                r.hitZone(0, 1, zu, zv, 99);
            }
        }
        long[] big = voxels(boxes(L, r, m, 0, 0, 0, 2));
        check((big[vi >> 6] & (1L << (vi & 63))) == 0, "a 10-cell hole stays open for it");
        // a hole across the block boundary, 4 + 4 cells: open for a 5-cell-wide thing (closing reads the neighbour)
        SoftWallMap n = new SoftWallMap();
        n.run(0, 0, 0, 0, 2, 1);
        for (int zv = 2; zv < 6; zv++) {
            for (int k = 0; k < 2; k++) {
                n.record(0, 0, 0).hitZone(0, 0, 6 + k, zv, 99);
                n.record(1, 0, 0).hitZone(0, 0, k, zv, 99);
            }
        }
        long[] across = voxels(boxes(n.layout(0, 0, 0), n.record(0, 0, 0), n, 0, 0, 0, 2));
        int vj = (15 * G + 8) * G + N0;
        check((across[vj >> 6] & (1L << (vj & 63))) == 0, "an 8-cell hole split 4 + 4 over a block boundary stays open (the neighbour is read)");
    }

    static void corners() {
        // an L: a run along x ending at (2,0,0), turning to run along z at (2,0,1)
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 3, 1);
        m.run(2, 0, 1, 1, 2, 1);
        Layout c = m.layout(2, 0, 0), z = m.layout(2, 0, 1);
        check(c.armHi && !c.hi && c.u1(0) == N1 && c.stud(0, 3) == N1 - W, "corner block: an arm toward the z run, trimmed to the arm's far face, corner post");
        check(z.lo && !z.armLo && z.u0(0) == 0, "the z run's first block goes on to the cell edge (it meets the arm)");
        long[] v = voxels(boxes(c, m.record(2, 0, 0), m, 2, 0, 0, 0));
        boolean gapFilled = true, noFin = true;
        for (int zz = N1; zz < G; zz++) {      // the arm fills x 6..10 from the wall's face to the cell edge
            for (int x = N0; x < N1; x++) {
                int i = (x * G + 8) * G + zz;
                gapFilled &= zz < N1 + S || zz >= G - 0 || x == N0 || x == N1 - 1 ? true : true;
                if (x == N0 || x == N1 - 1) {
                    gapFilled &= (v[i >> 6] & (1L << (i & 63))) != 0;      // the arm's two surfaces
                }
            }
        }
        for (int x = N1; x < G; x++) {         // nothing of the wall past the corner
            for (int zz = 0; zz < G; zz++) {
                int i = (x * G + 8) * G + zz;
                noFin &= (v[i >> 6] & (1L << (i & 63))) == 0;
            }
        }
        check(gapFilled && noFin, "the corner is closed by the arm, nothing sticks out past it");
        // a shot through the arm from outside the corner meets its surfaces
        SoftWallMap.Result r = m.shoot(new double[]{1.5, 0.5, 0.8}, new double[]{3.5, 0.5, 0.8}, SoftWallProfiles.RIFLE);
        check(r.contacts >= 2, "a shot across the arm meets its surfaces (" + r.contacts + ")");
        // a T: a run along x with a z wall meeting its middle
        SoftWallMap t = new SoftWallMap();
        t.run(0, 0, 0, 0, 3, 1);
        t.wall(1, 0, 1, 1);
        Layout tm = t.layout(1, 0, 0);
        check(tm.armHi && tm.lo && tm.hi && tm.u0(0) == 0 && tm.u1(0) == G, "T: the through wall keeps its length and gets the arm");
    }

    // ------------------------------------------------------------------------------------------------ wallres (2026-11-25)

    /** a run of wall len x h along x at z 0, a floor under it (y -1) and, if ceiling, a ceiling over it; nothing else solid */
    static SoftWallMap room(int len, int h, boolean ceiling) {
        SoftWallMap m = new SoftWallMap();
        m.autoGround = false;
        m.run(0, 0, 0, 0, len, h);
        for (int x = -1; x <= len; x++) {
            m.solid(x, -1, 0, true);
            if (ceiling) {
                m.solid(x, h, 0, true);
            }
        }
        return m;
    }

    /** every stud segment of slot s of block (x, y, 0) that is there */
    static int studLeft(SoftWallMap m, int x, int y, int s) {
        Record r = m.record(x, y, 0);
        int n = 0;
        for (int g = 0; g < SEG; g++) {
            n += r.studSegHp(0, s, g) > 0 ? 1 : 0;
        }
        return n;
    }

    /** cut what the list says (block x, y, slot, segment) as one event, then its settle (finish) */
    static void cut(SoftWallMap m, int[]... cuts) {
        SoftWallCore.Batch b = new SoftWallCore.Batch();
        for (int[] c : cuts) {
            m.record(c[0], c[1], 0).hitStudSeg(0, c[2], c[3], 99);
            b.add(c[0], c[1], 0);
        }
        finish(m, b);
    }

    /** the user's anchoring rule (frame pieces reach the floor, the ceiling or steel through the frame, or go) */
    static void anchoring() {
        // (A) a stud cut at mid-height in a room with a ceiling: the foot stands on the floor, the top hangs from the ceiling
        SoftWallMap a = room(3, 3, true);
        cut(a, new int[]{1, 1, 0, 1});
        check(studLeft(a, 1, 0, 0) == 4 && a.record(1, 1, 0).studSegHp(0, 0, 0) > 0, "A: a stud cut at mid-height: its lower part, on the plate on the floor, stays");
        check(a.record(1, 1, 0).studSegHp(0, 0, 2) > 0 && a.record(1, 1, 0).studSegHp(0, 0, 3) > 0 && studLeft(a, 1, 2, 0) == 4,
                "A: its upper part, hanging from the top plate under the ceiling, stays");
        check(loose(a, 1, 1, 0) == 0, "A: nothing left that reaches no anchor");
        // (B) the same stud cut at its foot and at its top: the piece between reaches no plate: it goes
        SoftWallMap b = room(3, 3, true);
        cut(b, new int[]{1, 0, 0, 0}, new int[]{1, 2, 0, 3});
        check(studLeft(b, 1, 0, 0) == 0 && studLeft(b, 1, 1, 0) == 0 && studLeft(b, 1, 2, 0) == 0,
                "B: a stud cut at its top and its bottom: all of it between the cuts goes (" + studLeft(b, 1, 0, 0) + "+" + studLeft(b, 1, 1, 0) + "+" + studLeft(b, 1, 2, 0) + " left)");
        check(b.record(1, 1, 0).zoneHp(0, 0, 1, 4) > 0, "B: the drywall over it stays: joined to drywall on the other studs");
        check(studLeft(b, 1, 1, 1) == 4, "B: the next stud is untouched");
        // (C) a surface island left only on that stud: everything round it gone in the same event; it goes with the stud
        SoftWallMap c = room(3, 3, true);
        Record mid = c.record(1, 1, 0);
        for (int zv = 0; zv < Z; zv++) {
            for (int zu = 0; zu < Z; zu++) {
                if (zu < 1 || zu > 2 || zv < 2 || zv > 5) {       // the island: zones 1..2 (over the stud at u 3..5), rows 2..5
                    mid.hitZone(0, 0, zu, zv, 99);
                    mid.hitZone(0, 1, zu, zv, 99);
                }
            }
        }
        SoftWallMap c2 = room(3, 3, true);         // the same island on a stud still standing
        Record mid2 = c2.record(1, 1, 0);
        for (int zv = 0; zv < Z; zv++) {
            for (int zu = 0; zu < Z; zu++) {
                if (zu < 1 || zu > 2 || zv < 2 || zv > 5) {
                    mid2.hitZone(0, 0, zu, zv, 99);
                    mid2.hitZone(0, 1, zu, zv, 99);
                }
            }
        }
        SoftWallCore.Batch kb = new SoftWallCore.Batch();
        kb.add(1, 1, 0);
        finish(c2, kb);
        check(mid2.zoneHp(0, 0, 1, 3) > 0 && mid2.zoneHp(0, 1, 2, 4) > 0, "C: an island of drywall on an anchored stud stays (screwed to it)");
        cut(c, new int[]{1, 0, 0, 0}, new int[]{1, 2, 0, 3});
        boolean island = false;
        for (int zv = 2; zv <= 5; zv++) {
            island |= mid.zoneHp(0, 0, 1, zv) > 0 || mid.zoneHp(0, 0, 2, zv) > 0 || mid.zoneHp(0, 1, 1, zv) > 0 || mid.zoneHp(0, 1, 2, zv) > 0;
        }
        check(!island && studLeft(c, 1, 1, 0) == 0, "C: the island on the stud that went goes with it, in the same event");
        // (D) no ceiling: a stud cut at mid-height still hangs from the top plate, which runs on to the studs beside it
        SoftWallMap d = room(3, 3, false);
        cut(d, new int[]{1, 1, 0, 1});
        check(studLeft(d, 1, 2, 0) == 4 && d.record(1, 1, 0).studSegHp(0, 0, 3) > 0, "D: no ceiling: the upper part hangs from the top plate, held by the next studs");
        // (E) a one-block wall with no ceiling, its stud cut above its foot: the stud stands on nothing and hangs from a plate
        // held by nothing but the end studs: the end studs and the plate stay, the cut stud's upper part stays on the plate
        SoftWallMap e = room(1, 1, false);
        cut(e, new int[]{0, 0, 0, 0});
        check(e.record(0, 0, 0).studSegHp(0, 0, 1) > 0, "E: on its own top plate, held by the end studs on the floor plate: it stays");
        // (F) the same, with the end studs and the other stud cut at their feet too: the top plate and everything on it float: gone
        SoftWallMap f = room(1, 1, false);
        cut(f, new int[]{0, 0, 0, 0}, new int[]{0, 0, 1, 0}, new int[]{0, 0, 2, 0}, new int[]{0, 0, 3, 0});
        Record fr = f.record(0, 0, 0);
        boolean anyFrame = false;
        for (int s = 0; s < SLOTS; s++) {
            for (int g = 1; g < SEG; g++) {
                anyFrame |= fr.studSegHp(0, s, g) > 0;
            }
        }
        for (int g = 0; g < PSEG; g++) {
            anyFrame |= fr.plateSegHp(0, 1, g) > 0;
        }
        check(!anyFrame && fr.plateSegHp(0, 0, 0) > 0, "F: every stud cut at its foot, no ceiling: the top plate and the studs on it float and go, the floor plate stays");
        check(gone(fr, 0, 0) == 0, "F: its drywall stays: screwed along its foot to the floor plate, which is anchored");
        // (G) a reinforced block holds its wall as before: its studs all cut, nothing of it goes
        SoftWallMap g = room(2, 1, false);
        g.record(0, 0, 0).steel = 1;
        cut(g, new int[]{0, 0, 0, 0}, new int[]{0, 0, 1, 0}, new int[]{0, 0, 2, 0}, new int[]{0, 0, 0, 3}, new int[]{0, 0, 1, 3}, new int[]{0, 0, 2, 3});
        check(g.record(0, 0, 0).studSegHp(0, 0, 1) > 0 && gone(g.record(0, 0, 0), 0, 0) == 0, "G: the steel holds every piece of its block");
        // (H) intact walls, corners and T's: nothing loose anywhere
        SoftWallMap h = new SoftWallMap();
        h.run(0, 0, 0, 0, 3, 2);
        h.run(2, 0, 1, 1, 2, 2);
        h.wall(0, 0, -1, 1);
        h.wall(0, 1, -1, 1);
        int lh = 0;
        for (long[] w : h.walls()) {
            lh += loose(h, (int) w[0], (int) w[1], (int) w[2]);
        }
        check(lh == 0, "H: an intact L and T of wall: nothing reaches no anchor (" + lh + ")");
        // (I) a corner: the z run's end panel has its bottom plate shot away at the corner: its drywall and studs still reach
        // the floor through the x run's arm and plates
        SoftWallMap k = room(3, 1, false);
        k.wall(2, 0, 1, 1);
        k.wall(2, 0, 2, 1);
        k.solid(2, -1, 1, true);
        k.solid(2, -1, 2, true);
        SoftWallCore.Batch ib = new SoftWallCore.Batch();
        for (int gg = 0; gg < PSEG; gg++) {
            k.record(2, 0, 1).hitPlateSeg(0, 0, gg, 99);
        }
        k.record(2, 0, 2).hitStudSeg(0, 0, 0, 99);
        ib.add(2, 0, 1);
        ib.add(2, 0, 2);
        finish(k, ib);
        check(studLeft(k, 2, 0, 1, 0) + studLeft(k, 2, 0, 1, 1) > 0, "I: a corner's z panel with its floor plate gone still hangs on via the corner's plates");
    }

    static int studLeft(SoftWallMap m, int x, int y, int z, int s) {
        Record r = m.record(x, y, z);
        int n = 0;
        for (int g = 0; g < SEG; g++) {
            n += r.studSegHp(0, s, g) > 0 ? 1 : 0;
        }
        return n;
    }

    /** what the record leaves standing: the drawn boxes and the collision voxels agree, and nothing stands in an empty block */
    static boolean drawnIsSolid(SoftWallMap m, int x, int y, int z) {
        Layout L = m.layout(x, y, z);
        Record r = m.record(x, y, z);
        List<int[]> drawn = boxes(L, r, null, 0, 0, 0, 0);
        long[] v = voxels(drawn);
        boolean anyVoxel = false;
        for (long l : v) {
            anyVoxel |= l != 0;
        }
        return empty(L, r) ? drawn.isEmpty() && !anyVoxel && cracks(L, r).isEmpty() : !drawn.isEmpty() && anyVoxel;
    }

    /**
     * The user's case (2026-11-18, in game): the pilot wall shot until broken, reinforced, blown with a breacher. A 4 x 4
     * wall (the hostage house's storey) between a floor and a ceiling, shot by rifles until holed all over, its 2 columns'
     * panel reinforced from the n-low side, then (1) a soft breach on its n-high face (refused in the game: steel; here what
     * its box would do), (2) a hard breach at chest height.
     */
    static void wallres() {
        for (String what : new String[]{"rifle", "pellet"}) {
            SoftWallMap m = room(4, 4, true);
            Random rnd = new Random(5);
            for (int i = 0; i < 260; i++) {
                double u = 0.1 + rnd.nextDouble() * 3.8, y = 0.1 + rnd.nextDouble() * 3.8;
                straight(m, 0, 0, u, y, false, what.equals("rifle") ? SoftWallProfiles.RIFLE : SoftWallProfiles.PELLET);
            }
            int holes = 0, cracked = 0;
            for (long[] w : m.walls()) {
                Record r = m.record((int) w[0], (int) w[1], 0);
                holes += gone(r, 0, 0) > 0 ? 1 : 0;
                cracked += cracks(m.layout((int) w[0], (int) w[1], 0), r).size();
            }
            check(holes >= 12 && cracked > 100, "4 steps (" + what + "): shot until holed all over (" + holes + " of 16 blocks holed, " + cracked + " crack marks)");
            // reinforced: columns 1, 2 (one panel), every row, on the n-low face (SoftWall.reinforce: the record kept)
            for (int x = 1; x <= 2; x++) {
                for (int y = 0; y < 4; y++) {
                    Record r = m.record(x, y, 0);
                    r.steel = 1;
                    r.steelGone = null;
                    r.bumpAll();
                }
            }
            check(loose(m, 1, 1, 0) == 0, "4 steps (" + what + "): reinforced: nothing loose (the steel holds its blocks)");
            // the hard breach at chest height (centre cell row 1, columns 0..2: ChargeEntity.holeCells), steel too
            for (int x = 0; x <= 2; x++) {
                for (int y = 0; y <= 2; y++) {
                    SoftWallCore.clear(m, x, y, 0, true);
                }
            }
            boolean boxEmpty = true, steelOff = true;
            for (int x = 0; x <= 2; x++) {
                for (int y = 0; y <= 2; y++) {
                    Record r = m.record(x, y, 0);
                    boxEmpty &= empty(m.layout(x, y, 0), r) && boxes(m.layout(x, y, 0), r, null, 0, 0, 0, 0).isEmpty();
                    steelOff &= r.steel == 0 && r.steelGone == null;
                }
            }
            check(boxEmpty, "4 steps (" + what + "): the hard breach's 3 x 3: nothing of the wall drawn or solid in it");
            check(steelOff, "4 steps (" + what + "): its steel all taken: the blocks are no longer reinforced (steel 0, the hole is no steel run)");
            check(m.record(1, 3, 0).steel == 1 && m.record(2, 3, 0).steel == 1, "4 steps (" + what + "): the panel's top row over the hole keeps its steel (outside the box)");
            int lo = 0;
            boolean agree = true;
            for (long[] w : m.walls()) {
                lo += loose(m, (int) w[0], (int) w[1], 0);
                agree &= drawnIsSolid(m, (int) w[0], (int) w[1], 0);
            }
            check(lo == 0, "4 steps (" + what + "): after the breach nothing is left that reaches no anchor (" + lo + ")");
            check(agree, "4 steps (" + what + "): every block: what is drawn is what is solid, and an empty block draws nothing (no crack marks either)");
            // column 3 outside the panel (never reinforced): its pieces that only held on to the breached blocks went
            Record c3 = m.record(3, 1, 0);
            check(c3.steel == 0 && drawnIsSolid(m, 3, 1, 0), "4 steps (" + what + "): the unreinforced column beside the hole settled by the anchoring rule");
        }
        // a cleared block stays cleared when its layout changes (a neighbour taken away): no frame comes back
        SoftWallMap n = room(3, 1, false);
        SoftWallCore.clear(n, 1, 0, 0, false);
        n.axis.remove(SoftWallMap.key(2, 0, 0));       // the block beyond it gone: its +u end is a free end now (an end stud slot)
        Layout nl = n.layout(1, 0, 0);
        check(!nl.hi && boxes(nl, n.record(1, 0, 0), null, 0, 0, 0, 0).isEmpty(), "a cleared block whose layout changes later shows no end stud or plate (nothing comes back)");
        // a hard breach's steel taken on a block saved before this fix: read back unreinforced
        Record old = new Record();
        old.steel = 2;
        old.steelGone = new long[CELLS / 64];
        java.util.Arrays.fill(old.steelGone, -1L);
        Record back = unpack(pack(old));
        check(back.steel == 0 && back.steelGone == null, "a saved record with all its steel taken loads unreinforced");
    }

    // ------------------------------------------------------------------------------------------------ wallres2 (2026-11-26)

    /** every crack mark of the block lies on a zone that is there, at its stage (none on a gone zone, none for an empty block) */
    static boolean cracksOnZones(SoftWallMap m, int x, int y, int z) {
        Layout L = m.layout(x, y, z);
        Record r = m.record(x, y, z);
        for (int[] c : cracks(L, r)) {
            int a = c[7];
            int u = a == 0 ? c[0] : c[2], v = c[1];
            int layer = c[8] < 0 ? 0 : 1;
            boolean found = false;
            for (int p = 0; p < PANELS && !found; p++) {
                if (L.has(p) && L.panelAxis(p) == a) {
                    int hpz = r.zoneHp(p, layer, u / ZS, v / ZS);
                    found = hpz > 0 && stage(hpz, SURF_HP) == c[6];
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /** TACZ 1.2.0's BulletHoleParticle.shouldRemove for a block that is not air: kept while within 0.1 of the bounds of the block's whole shape */
    static boolean taczHeld(List<int[]> left, double x, double y, double z) {
        if (left.isEmpty()) {
            return false;
        }
        int x0 = 99, y0 = 99, z0 = 99, x1 = -1, y1 = -1, z1 = -1;
        for (int[] q : left) {
            x0 = Math.min(x0, q[BX0]);
            y0 = Math.min(y0, q[BY0]);
            z0 = Math.min(z0, q[BZ0]);
            x1 = Math.max(x1, q[BX1]);
            y1 = Math.max(y1, q[BY1]);
            z1 = Math.max(z1, q[BZ1]);
        }
        return gap(x, x0, x1) <= DECAL_REACH && gap(y, y0, y1) <= DECAL_REACH && gap(z, z0, z1) <= DECAL_REACH;
    }

    /** parts the block's layout shows now that it did not before, still standing (what should have come in gone) */
    static int reappeared(Layout was, Layout now, Record r) {
        int n = 0;
        for (int k = 0; k < BLOCK_NODES; k++) {
            boolean fresh = exists(now, k) && !exists(was, k);
            int p = k / PANEL_NODES, mm = k % PANEL_NODES - ZONE_NODES;
            if (!fresh && exists(now, k) && mm >= 0 && mm < STUD_NODES && was.stud(p, mm / SEG) != now.stud(p, mm / SEG)) {
                fresh = true;
            }
            n += fresh && hp(r, k) > 0 ? 1 : 0;
        }
        return n;
    }

    /**
     * The user's bugs of 2026-11-26: (A) a pilot wall opened by the sledge, then one of its blocks mined: the end stud, the
     * plates and the corner pieces the old layout hid stood up whole; (B) a block emptied by reinforce -> hard breach took
     * no block put in its place; (C) the steel of a wall reinforced after it was shot: a full sheet, solid, bulletproof;
     * (D) the marks (crack marks, TACZ's bullet holes) of what a breach took.
     */
    static void wallres2() {
        // (A) a 3 x 2 wall between floor and ceiling, the sledge at its middle, then the block right of the opening mined
        SoftWallMap a = room(3, 2, true);
        SoftWallProfiles.sledge(a, 0, 0, 1.5, 1.4, 0);
        Layout lowWas = a.layout(1, 0, 0), upWas = a.layout(2, 1, 0);
        a.remove(2, 0, 0);
        Layout lowNow = a.layout(1, 0, 0), upNow = a.layout(2, 1, 0);
        check(!lowNow.hi && lowNow.stud(0, 3) >= 0 && lowWas.stud(0, 3) < 0 && studLeft(a, 1, 0, 0, 3) == 0,
                "A: the sledged block's new free end shows no end stud (" + studLeft(a, 1, 0, 0, 3) + " segments standing)");
        boolean plate = false;
        for (int g = 0; g < PSEG; g++) {
            plate |= a.record(2, 1, 0).plateSegHp(0, 0, g) > 0;
        }
        check(upWas.down && !upNow.down && !plate, "A: the block above the mined one shows no bottom plate at mid height");
        check(reappeared(lowWas, lowNow, a.record(1, 0, 0)) == 0 && reappeared(upWas, upNow, a.record(2, 1, 0)) == 0, "A: no part the old layouts hid stands up whole");
        int lA = 0;
        for (long[] w : a.walls()) {
            lA += loose(a, (int) w[0], (int) w[1], (int) w[2]);
        }
        check(lA == 0, "A: after the mining, nothing is left that reaches no anchor (" + lA + ")");
        // the same with an intact wall: the mined block's neighbours keep what they had, and show nothing new
        SoftWallMap ai = room(3, 1, false);
        Layout iw = ai.layout(1, 0, 0);
        ai.remove(2, 0, 0);
        check(reappeared(iw, ai.layout(1, 0, 0), ai.record(1, 0, 0)) == 0 && gone(ai.record(1, 0, 0), 0, 0) == 0,
                "A: an intact neighbour: its drywall stays, no new end stud appears at the cut");
        // a wall put down beside it again changes nothing in the records (it only hides parts)
        int verBefore = ai.record(1, 0, 0).version;
        ai.wall(2, 0, 0, 0);
        check(!exposeAbsent(ai.layout(1, 0, 0), ai.layout(1, 0, 0), ai.record(1, 0, 0)) && ai.record(1, 0, 0).version == verBefore,
                "A: putting a wall down beside it adds nothing and takes nothing");
        // a corner: the z run's block mined, the x run's corner block loses its arm and is no longer trimmed: nothing comes back
        SoftWallMap ac = room(3, 1, false);
        ac.wall(2, 0, 1, 1);
        ac.solid(2, -1, 1, true);
        SoftWallProfiles.sledge(ac, 0, 0, 2.3, 0.9, 0);
        Layout cw = ac.layout(2, 0, 0);
        ac.remove(2, 0, 1);
        check(cw.armHi && !ac.layout(2, 0, 0).armHi && reappeared(cw, ac.layout(2, 0, 0), ac.record(2, 0, 0)) == 0,
                "A: a corner block whose arm's wall was mined: its untrimmed end and moved post come in gone");

        // (B) the user's 4 steps: shot, reinforced, hard breach: the box's blocks are vacant (anything may go there)
        SoftWallMap b = room(4, 4, true);
        Random rnd = new Random(5);
        for (int i = 0; i < 260; i++) {
            double u = 0.1 + rnd.nextDouble() * 3.8, y = 0.1 + rnd.nextDouble() * 3.8;
            straight(b, 0, 0, u, y, false, SoftWallProfiles.RIFLE);
        }
        // (C) reinforced after it was shot: every block of the panel has a full sheet of steel, solid and bulletproof
        for (int x = 1; x <= 2; x++) {
            for (int y = 0; y < 4; y++) {
                Record r = b.record(x, y, 0);
                r.steel = 1;
                r.steelGone = null;
                r.bumpAll();
            }
        }
        boolean sheet = true;
        for (int x = 1; x <= 2; x++) {
            for (int y = 0; y < 4; y++) {
                Layout L = b.layout(x, y, 0);
                Record r = b.record(x, y, 0);
                int cells = 0, area = 0;
                for (int v = 0; v < G; v++) {
                    for (int u = 0; u < G; u++) {
                        cells += r.steelAt(u, v) ? 1 : 0;
                    }
                }
                for (int[] bx : boxes(L, r, null, 0, 0, 0, 0)) {
                    if (bx[BMAT] == MAT_STEEL) {
                        area += (bx[BX1] - bx[BX0]) * (bx[BY1] - bx[BY0]);
                    }
                }
                sheet &= cells == CELLS && area == CELLS;
            }
        }
        check(sheet, "C: reinforced after it was shot: every block's steel is a full sheet (256 of 256 cells, one box of it drawn and solid)");
        int through = 0, rays = 0;
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                double u = 1.0 + (i + 0.5) / 8, y = (j + 0.5) / 4;
                SoftWallMap.Result res = straight(b, 0, 0, u, y, false, SoftWallProfiles.LARGE);
                rays++;
                through += res.stopped && res.stopMat.equals("steel") ? 0 : 1;
            }
        }
        check(through == 0, "C: " + rays + " .50 rounds from the attackers' side through the holes over the steel: every one stopped on the steel (" + through + " through)");
        // TACZ's bullet holes where rounds stopped on the drywall before the breach (the marks the user saw hanging in the air)
        List<double[]> marks = new java.util.ArrayList<>();
        Random mr = new Random(9);
        for (int i = 0; i < 200; i++) {
            double u = 0.1 + mr.nextDouble() * 2.8, y = 0.1 + mr.nextDouble() * 2.8;
            marks.add(new double[]{u, y, 10 / 16.0 + 0.01});         // on the attackers' face (n 10) of blocks x 0..2, y 0..2
        }
        for (int x = 0; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                SoftWallCore.clear(b, x, y, 0, true);
            }
        }
        boolean vacantBox = true;
        for (int x = 0; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                vacantBox &= vacant(b.layout(x, y, 0), b.record(x, y, 0));
            }
        }
        check(vacantBox, "B: after the hard breach every block of its 3 x 3 is vacant: a block may be put in its place");
        check(!vacant(b.layout(1, 3, 0), b.record(1, 3, 0)) && !vacant(b.layout(3, 1, 0), b.record(3, 1, 0)),
                "B: the reinforced top row and the column beside the hole are still walls (no placement into them)");
        SoftWallMap sl = room(3, 1, false);
        SoftWallProfiles.sledge(sl, 0, 0, 1.5, 0.9, 0);
        check(!vacant(sl.layout(1, 0, 0), sl.record(1, 0, 0)), "B: a block the sledge opened keeps its sill and posts: still a wall");
        // (D) after every removal: crack marks only on zones that are there; no mark of TACZ's left where nothing is
        boolean cracksOk = true;
        for (SoftWallMap mm : new SoftWallMap[]{a, ai, ac, b, sl}) {
            for (long[] w : mm.walls()) {
                cracksOk &= cracksOnZones(mm, (int) w[0], (int) w[1], (int) w[2]);
            }
        }
        SoftWallMap e = room(5, 3, true);
        for (int i = 0; i < 300; i++) {
            straight(e, 0, 0, 0.1 + rnd.nextDouble() * 4.8, 0.1 + rnd.nextDouble() * 2.8, false, SoftWallProfiles.PELLET);
        }
        SoftWallCore.sphere(e, 2.5, 1.5, 0.3, SoftWallProfiles.explosion(2.4));
        SoftWallCore.sphere(e, 1.0, 0.6, 0.3, SoftWallProfiles.MELEE);
        for (long[] w : e.walls()) {
            cracksOk &= cracksOnZones(e, (int) w[0], (int) w[1], (int) w[2]);
        }
        check(cracksOk, "D: after shots, a sledge, a blast, melee, a breach, a hard breach, settling and mining: every crack mark lies on a zone still there");
        int ours = 0;
        for (double[] mk : marks) {
            int bx = (int) Math.floor(mk[0]), by = (int) Math.floor(mk[1]);
            ours += decalHeld(boxes(b.layout(bx, by, 0), b.record(bx, by, 0), null, 0, 0, 0, 0), (mk[0] - bx) * G, (mk[1] - by) * G, mk[2] * G) ? 1 : 0;
        }
        check(ours == 0, "D: of " + marks.size() + " bullet holes on the hard-breached blocks none stays (" + ours + ")");
        // the sledge: a sill and the posts are left, so TACZ's own test (the bounds of all that is left) keeps every hole hanging over the opening
        // 새 파괴 폭 안쪽과 바로 옆의 남은 면을 비교
        List<int[]> beside = boxes(sl.layout(0, 0, 0), sl.record(0, 0, 0), null, 0, 0, 0, 0);
        int keptOver = 0, keptBeside = 0, taczOver = 0, keptEdge = 0;
        List<int[]> left = boxes(sl.layout(1, 0, 0), sl.record(1, 0, 0), null, 0, 0, 0, 0);
        for (int i = 0; i < 40; i++) {
            double y = 3.5 + i * 0.2;      // over the opening, clear of the sill and the top plate (a hole on their wood stays)
            keptOver += decalHeld(left, 8, y, 10.16) ? 1 : 0;
            keptEdge += decalHeld(left, 0.5, y, 10.16) ? 1 : 0;
            keptBeside += decalHeld(beside, 12.5, y, 10.16) ? 1 : 0;
            taczOver += taczHeld(left, 8, y, 10.16) ? 1 : 0;
        }
        check(taczOver == 40, "D (the cause): after the sledge, TACZ's own test keeps " + taczOver + " of 40 bullet holes hanging over the opening");
        check(keptEdge == 0, "슬렛지로 넓어진 부분에 남은 탄흔 " + keptEdge);
        check(keptOver == 0 && keptBeside == 40, "D: with the pilot wall's test they go (" + keptOver + " kept); those on the drywall beside it stay (" + keptBeside + ")");
    }

    // ------------------------------------------------------------------------------------------------ wallres3 (2026-11-26)

    /**
     * The user's "a block still cannot be put where the wall was blown": through the decisions of vanilla's BlockItem.place
     * (SoftWallMap.place), after the 4 steps (shot, reinforced, hard breach).
     */
    static void wallres3() {
        java.util.function.Supplier<SoftWallMap> four = () -> {
            SoftWallMap b = room(4, 4, true);
            Random rnd = new Random(5);
            for (int i = 0; i < 260; i++) {
                straight(b, 0, 0, 0.1 + rnd.nextDouble() * 3.8, 0.1 + rnd.nextDouble() * 3.8, false, SoftWallProfiles.RIFLE);
            }
            for (int x = 1; x <= 2; x++) {
                for (int y = 0; y < 4; y++) {
                    Record r = b.record(x, y, 0);
                    r.steel = 1;
                    r.steelGone = null;
                    r.bumpAll();
                }
            }
            for (int x = 0; x <= 2; x++) {
                for (int y = 0; y <= 2; y++) {
                    SoftWallCore.clear(b, x, y, 0, true);
                }
            }
            return b;
        };
        SoftWallMap old = four.get();
        check(old.place(1, 1, 0, true, 0, false).equals("FAIL"), "wallres3 cause: before, the same pilot wall into the vacant cell, same facing: setBlock changes nothing, the placement fails");
        check(old.place(1, 1, 0, true, 1, false).equals("PLACED-EMPTY") && vacant(old.layout(1, 1, 0), old.record(1, 1, 0)),
                "wallres3 cause: before, facing the other way: 'placed', but the old block entity keeps its empty record: an invisible wall");
        SoftWallMap m = four.get();
        check(m.place(1, 0, 0, true, 0, true).equals("PLACED"), "wallres3: a pilot wall into the vacant cell on the floor is put down");
        Layout L = m.layout(1, 0, 0);
        Record r = m.record(1, 0, 0);
        int intact = boxes(L, new Record(), null, 0, 0, 0, 0).size();
        check(!r.damaged() && r.steel == 0 && boxes(L, r, null, 0, 0, 0, 0).size() == intact, "wallres3: it is a whole wall (" + intact + " boxes, no damage, no steel)");
        check(m.layout(0, 0, 0).hi && m.layout(2, 0, 0).lo && !L.down && L.up, "wallres3: the walls beside it join it; it stands on the floor plate");
        int before = gone(r, 0, 0);
        straight(m, 0, 0, 1.5, 0.5, false, SoftWallProfiles.RIFLE);
        check(gone(r, 0, 0) > before, "wallres3: it takes damage as any wall");
        int lo = 0;
        for (long[] w : m.walls()) {
            lo += loose(m, (int) w[0], (int) w[1], 0);
        }
        check(lo == 0, "wallres3: nothing round it is left reaching no anchor (" + lo + ")");
        check(m.place(0, 1, 0, true, 0, true).equals("PLACED") && vacant(m.layout(0, 1, 0), m.record(0, 1, 0)),
                "wallres3: a pilot wall put in mid-air (a vacant cell under it, no ceiling plate) stands on nothing and falls at once: build from the floor up");
        Layout w1 = m.layout(1, 0, 0);
        check(m.place(2, 0, 0, false, 0, true).equals("PLACED") && m.layout(2, 0, 0) == null && m.solid(2, 0, 0),
                "wallres3: another block into a vacant cell replaces it (the pilot block and its record gone)");
        check(!m.layout(1, 0, 0).hi && reappeared(w1, m.layout(1, 0, 0), m.record(1, 0, 0)) == 0,
                "wallres3: the new wall beside it has a free end now and shows nothing that was hidden there");
        check(m.place(3, 1, 0, true, 0, true).equals("REFUSED") && m.place(3, 1, 0, false, 0, true).equals("REFUSED")
                && m.place(1, 3, 0, false, 0, true).equals("REFUSED"), "wallres3: a cell with pieces of the wall (or its steel) left refuses any block");
        SoftWallMap e = room(2, 1, false);
        check(e.place(0, 1, 0, true, 0, true).equals("PLACED") && e.layout(0, 1, 0) != null, "wallres3: into air, as always");
    }

    /** 블록 (x, y, z)의 패널 0에 남은 골조 마디 수 (기둥 + 가로대) */
    static int frameLeft(SoftWallMap m, int x, int y, int z) {
        Layout L = m.structure(x, y, z);
        Record r = m.records.get(SoftWallMap.key(x, y, z));
        int n = 0;
        for (int k = ZONE_NODES; k < PANEL_NODES; k++) {
            n += exists(L, k) && hp(r, k) > 0 ? 1 : 0;
        }
        return n;
    }

    /**
     * 블랙 미러를 시범 벽에 달 때(2026-12-23): 창이 지나는 칸은 거울의 칸이 되고(house: 벽 두께 그대로) 벽 기록은 떠 두었다가 돌려놓는다.
     * (1) 떠 둔 기록(SoftWallCore.snapshot / fromSnapshot), (2) 하우징이 선 동안 이웃 벽이 그대로인지(게임의 Cells 약속을
     * SoftWallMap.house가 그대로 흉내 냄), (3) 돌려놓을 때 그사이 없어진 이웃 쪽이 새로 서지 않는지. 블록을 바꾸는 쪽
     * (BlackMirror, SoftWall.restore)은 게임 안에서만 돈다: 여기서 시험하지 않는다.
     */
    static void mirrorHousing() {
        // (1) 구멍·강철·뚫린 강철이 있는 기록: 같은 라운드면 그대로 돌아온다
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 1, 1);
        Record r = m.record(0, 0, 0);
        Random rnd = new Random(11);
        for (int i = 0; i < 40; i++) {
            straight(m, 0, 0, rnd.nextDouble(), rnd.nextDouble(), rnd.nextBoolean(), SoftWallProfiles.RIFLE);
        }
        r.steel = 2;                    // 라운드 중에 올린 강철 (맵의 것 아님)
        r.takeSteel(4, 9);
        check(r.damaged() && gone(r, 0, 0) > 0, "mirror: the wall to keep is holed and has a round's steel");
        byte[] snap = snapshot(r, 7);
        Record same = fromSnapshot(snap, 7);
        check(java.util.Arrays.equals(pack(same), pack(r)) && same.steel == 2 && same.baseSteel == 0 && !same.steelAt(4, 9) && same.steelAt(5, 9),
                "mirror: a kept record comes back as it was in the same round (holes, steel, the steel taken)");
        check(snap.length == 4 + pack(r).length && java.util.Arrays.equals(pack(r), pack(fromSnapshot(snapshot(r, -3), -3))),
                "mirror: the kept record is the packed record after its 4 epoch bytes (any epoch number)");
        // 지난 라운드 것이면 온전한 벽: 구멍과 라운드의 강철은 없어지고, 맵의 강철은 남는다
        Record old = fromSnapshot(snap, 8);
        check(!old.damaged() && old.steel == 0 && gone(old, 0, 0) == 0 && pack(old).length == 4, "mirror: a record kept in an earlier round comes back whole, the round's steel gone");
        Record base = new Record();
        base.steel = base.baseSteel = 1;
        base.hitZone(0, 0, 3, 3, 99);
        Record baseOld = fromSnapshot(snapshot(base, 2), 3), baseSame = fromSnapshot(snapshot(base, 2), 2);
        check(baseOld.steel == 1 && baseOld.baseSteel == 1 && baseOld.zoneHp(0, 0, 3, 3) == SURF_HP, "mirror: the map's own steel stays over a round, the hole does not");
        check(baseSame.steel == 1 && baseSame.baseSteel == 1 && baseSame.zoneHp(0, 0, 3, 3) == 0, "mirror: in the same round the map's steel and the hole both stay");
        // 없거나 읽을 수 없는 것: 온전한 벽 (null이 아님)
        Record none = fromSnapshot(null, 1), bad = fromSnapshot(new byte[]{0, 0, 0, 1, 9, 0, 0, 0}, 1), tooShort = fromSnapshot(new byte[]{0, 0, 0}, 1);
        check(none != null && bad != null && tooShort != null && !none.damaged() && !bad.damaged() && !tooShort.damaged() && none.steel == 0 && bad.steel == 0,
                "mirror: no kept record, or one that cannot be read, gives a whole wall");

        // (2) 천장 없는 3칸 높이 벽의 가운데 줄에 하우징: 위 칸은 그대로 서 있고, 이웃 배치는 바뀌지 않는다
        SoftWallMap h = room(3, 3, false);
        Layout upWas = h.layout(1, 2, 0), sideWas = h.layout(0, 1, 0);
        int upFrame = frameLeft(h, 1, 2, 0);
        h.house(1, 1, 0, true);
        check(h.layout(1, 1, 0) == null && h.structure(1, 1, 0) != null && h.solid(1, 1, 0), "mirror: the housing is no wall to damage, a place in the frame, and solid");
        check(h.layout(1, 2, 0).key() == upWas.key() && h.layout(0, 1, 0).key() == sideWas.key() && h.layout(1, 2, 0).down && h.layout(0, 1, 0).hi,
                "mirror: the walls round a housing keep their layouts (still joined to it)");
        java.util.List<int[]> round = new java.util.ArrayList<>();
        for (int[] d : new int[][]{{0, 1}, {2, 1}, {1, 0}, {1, 2}}) {
            round.add(new int[]{d[0], d[1], 0});
        }
        int told = settleAt(h, round);          // SoftWall.removed가 틱 끝에 하는 정리
        check(told == 0 && frameLeft(h, 1, 2, 0) == upFrame && gone(h.record(1, 2, 0), 0, 0) == 0 && gone(h.record(0, 1, 0), 0, 0) == 0,
                "mirror: settling round a housing takes nothing from the walls beside and above it");
        int looseH = 0;
        for (long[] w : h.walls()) {
            looseH += loose(h, (int) w[0], (int) w[1], (int) w[2]);
        }
        check(looseH == 0, "mirror: nothing round the housing is left without an anchor (" + looseH + ")");
        // 위 칸의 기둥 하나를 위쪽에서 끊어도 아래 토막은 하우징에 붙어 남는다 (하우징이 붙잡아 줌)
        cut(h, new int[]{1, 2, 0, 3});
        check(h.record(1, 2, 0).studSegHp(0, 0, 0) > 0 && h.record(1, 2, 0).studSegHp(0, 0, 2) > 0, "mirror: a stud above the housing cut near its top: the piece standing on the housing stays");
        // 비교: 같은 벽에서 가운데 칸이 그냥 없어지면(캐기) 위 칸은 배치가 바뀌고 새 밑 가로대가 서지 않는다
        SoftWallMap g = room(3, 3, false);
        g.remove(1, 1, 0);
        boolean plate = false;
        for (int s = 0; s < PSEG; s++) {
            plate |= g.record(1, 2, 0).plateSegHp(0, 0, s) > 0;
        }
        check(!g.layout(1, 2, 0).down && !plate, "mirror (control): a wall block simply taken away changes the block above (no housing: the old rule)");
        // 폭발·브리치는 하우징 칸의 기록을 건드리지 않는다 (게임에서는 BlackMirror가 그 칸을 맡는다)
        Record kept = h.records.get(SoftWallMap.key(1, 1, 0));
        int verKept = kept.version;
        sphere(h, 1.5, 1.5, 0.5, SoftWallProfiles.explosion(3f));
        check(!clear(h, 1, 1, 0, true) && !kept.damaged() && kept.version == verKept, "mirror: a blast and a breach leave the housed cell's own record alone");
        check(gone(h.record(0, 1, 0), 0, 0) > 0, "mirror: the same blast does open the pilot wall beside the housing");

        // 모서리: x 벽의 끝 칸이 z 벽 쪽으로 낸 팔은, z 벽의 그 칸이 하우징이 되어도 남는다
        SoftWallMap c = new SoftWallMap();
        c.run(0, 0, 0, 0, 3, 1);
        c.run(2, 0, 1, 1, 2, 1);
        c.house(2, 0, 1, true);
        java.util.List<int[]> corner = new java.util.ArrayList<>();
        corner.add(new int[]{2, 0, 0});
        settleAt(c, corner);
        Layout cl = c.layout(2, 0, 0);
        check(cl.armHi && gone(c.record(2, 0, 0), 2, 0) == 0 && gone(c.record(2, 0, 0), 2, 1) == 0,
                "mirror: a corner's arm toward a housing stays whole");
        SoftWallMap c2 = new SoftWallMap();
        c2.run(0, 0, 0, 0, 3, 1);
        c2.run(2, 0, 1, 1, 2, 1);
        c2.remove(2, 0, 1);
        check(!c2.layout(2, 0, 0).armHi, "mirror (control): with the z block simply taken away the corner block has no arm any more");

        // (3) 돌려놓기: 하우징이 선 동안 옆 칸이 없어졌으면, 돌아온 벽의 새 끝에 끝기둥이 서지 않는다 (SoftWall.restore의 순서)
        SoftWallMap p = room(3, 1, true);
        Layout was = p.layout(1, 0, 0);
        byte[] keptSnap = snapshot(p.record(1, 0, 0), 4);
        p.house(1, 0, 0, true);
        p.remove(2, 0, 0);
        p.house(1, 0, 0, false);
        Layout now = p.layout(1, 0, 0);
        Record back = fromSnapshot(keptSnap, 4);
        check(was.hi && !now.hi && exposeAbsent(was, now, back) && reappeared(was, now, back) == 0 && gone(back, 0, 0) == 0,
                "mirror: put back beside a wall that went meanwhile: no end stud stands up at the new free end, the drywall is whole");
        Record plain = fromSnapshot(keptSnap, 4);
        check(!exposeAbsent(was, was, plain) && !plain.damaged(), "mirror: put back with its neighbours unchanged: the record exactly as kept");
    }

    static double vol(double x0, double y0, double z0, double x1, double y1, double z1) {
        return Math.max(0, x1 - x0) * Math.max(0, y1 - y0) * Math.max(0, z1 - z0);
    }

    /** 두 상자가 겹치는 부피 (a: 조각, b: x0 y0 z0 x1 y1 z1) */
    static double overlap(Piece a, double[] b) {
        return vol(Math.max(a.x0, b[0]), Math.max(a.y0, b[1]), Math.max(a.z0, b[2]), Math.min(a.x1, b[3]), Math.min(a.y1, b[4]), Math.min(a.z1, b[5]));
    }

    /** cut의 결과가 맞는지: 부피가 맞고, 창과 겹치지 않고, 제 상자 안에 있고, 같은 상자의 조각끼리 겹치지 않고, 두께 없는 조각이 없음 */
    static boolean cutOk(List<int[]> boxes, double[] hole, List<Piece> ps) {
        double want = 0, got = 0;
        for (int[] b : boxes) {
            double[] d = {b[0] / 16.0, b[1] / 16.0, b[2] / 16.0, b[3] / 16.0, b[4] / 16.0, b[5] / 16.0};
            want += vol(d[0], d[1], d[2], d[3], d[4], d[5]) - (hole == null ? 0
                    : vol(Math.max(d[0], hole[0]), Math.max(d[1], hole[1]), Math.max(d[2], hole[2]), Math.min(d[3], hole[3]), Math.min(d[4], hole[4]), Math.min(d[5], hole[5])));
        }
        for (int i = 0; i < ps.size(); i++) {
            Piece p = ps.get(i);
            int[] s = p.src;
            got += vol(p.x0, p.y0, p.z0, p.x1, p.y1, p.z1);
            if (p.x1 - p.x0 < 1e-6 || p.y1 - p.y0 < 1e-6 || p.z1 - p.z0 < 1e-6 || hole != null && overlap(p, hole) > 1e-12
                    || p.x0 < s[0] / 16.0 - 1e-9 || p.y0 < s[1] / 16.0 - 1e-9 || p.z0 < s[2] / 16.0 - 1e-9
                    || p.x1 > s[3] / 16.0 + 1e-9 || p.y1 > s[4] / 16.0 + 1e-9 || p.z1 > s[5] / 16.0 + 1e-9) {
                return false;
            }
            for (int j = i + 1; j < ps.size(); j++) {
                Piece q = ps.get(j);
                if (q.src == s && overlap(p, new double[]{q.x0, q.y0, q.z0, q.x1, q.y1, q.z1}) > 1e-12) {
                    return false;
                }
            }
        }
        return Math.abs(want - got) < 1e-9;
    }

    static int cutFaces(Piece p) {
        int n = 0;
        for (int a = 0; a < 3; a++) {
            n += (p.cutFace(a, false) ? 1 : 0) + (p.cutFace(a, true) ? 1 : 0);
        }
        return n;
    }

    /**
     * 블랙 미러를 얇은 벽에 그 두께 그대로 달 때의 순수 계산 (2026-12-23): 거울이 앉는 벽 면과 창이 지나는 두께(faceN /
     * thickness), 떠 둔 기록을 뜬 그대로 읽기(kept), 그 칸에 남은 벽의 상자에서 창 자리를 빼기(cut: 그리는 조각과 충돌 모양의
     * 바탕). 블록을 바꾸는 쪽, 그리는 쪽, Minecraft의 모양은 여기서 시험하지 않는다 (모양·평면·신호점: tools/softwall/run_mirror.py).
     */
    static void mirrorThin() {
        // 벽 면과 두께: 강철이 없으면 양쪽 다 칸 면에서 6/16 안쪽, 두께 4/16; 강철이 있는 쪽은 5/16 안쪽, 두께 5/16
        Record plain = new Record(), lowSteel = new Record(), highSteel = new Record();
        lowSteel.steel = 1;
        highSteel.steel = 2;
        check(faceN(plain, 0) == 6 / 16.0 && 1 - faceN(plain, 1) == 6 / 16.0 && thickness(plain) == 4 / 16.0,
                "thin mirror: a plain wall's faces are 6/16 inside its cell on both sides, 4/16 apart");
        check(faceN(lowSteel, 0) == 5 / 16.0 && 1 - faceN(lowSteel, 1) == 6 / 16.0 && thickness(lowSteel) == 5 / 16.0
                        && faceN(highSteel, 0) == 6 / 16.0 && 1 - faceN(highSteel, 1) == 5 / 16.0 && thickness(highSteel) == 5 / 16.0,
                "thin mirror: steel brings its own side's face to 5/16 inside the cell and makes the wall 5/16 thick");

        // kept: 떠 둔 기록을 라운드와 상관없이 그대로 (fromSnapshot은 지난 라운드 것을 온전하게 만듦)
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 3, 1);
        Record r = m.record(1, 0, 0);
        Random rnd = new Random(23);
        for (int i = 0; i < 30; i++) {
            straight(m, 0, 0, 1 + rnd.nextDouble(), rnd.nextDouble(), rnd.nextBoolean(), SoftWallProfiles.RIFLE);
        }
        check(r.damaged() && gone(r, 0, 0) > 0, "thin mirror: the wall to keep is holed");
        byte[] snap = snapshot(r, 7);
        check(java.util.Arrays.equals(pack(kept(snap)), pack(r)) && java.util.Arrays.equals(pack(kept(snap)), pack(fromSnapshot(snap, 7)))
                        && !fromSnapshot(snap, 8).damaged() && kept(snap).damaged(),
                "thin mirror: the kept record read as kept shows the wall's holes whatever the round (putting it back still goes by the round)");
        check(!kept(null).damaged() && !kept(new byte[]{0, 0, 0}).damaged() && !kept(new byte[]{0, 0, 0, 1, 9, 0, 0, 0}).damaged(),
                "thin mirror: no kept record, or one that cannot be read, is a whole wall");

        // cut: 온전한 가운데 블록, 창이 벽 두께 전체를 지남 (u 0.2..0.9, v 0.3..0.788: 칸 격자에 맞지 않는 값)
        SoftWallMap w = new SoftWallMap();
        w.run(0, 0, 0, 0, 3, 1);
        Layout L = w.layout(1, 0, 0);
        List<int[]> whole = boxes(L, w.record(1, 0, 0), null, 0, 0, 0, 0);
        double[] hole = {0.2, 0.3, 6 / 16.0, 0.9, 0.788, 10 / 16.0};
        List<Piece> ps = SoftWallCore.cut(whole, hole);
        check(cutOk(whole, hole, ps), "thin mirror: the window cut out of an intact block (volume, no piece in the window, none outside its box)");
        int front = 0, frontCut = 0, alongN = 0, plates = 0, plateCut = 0;
        for (Piece p : ps) {
            if (p.src[BMAT] == MAT_SURF && p.src[BZ0] == N0) {
                front++;
                frontCut += cutFaces(p);
            }
            if (p.src[BMAT] == MAT_PLATE) {
                plates++;
                plateCut += cutFaces(p);
            }
            alongN += (p.cutFace(2, false) ? 1 : 0) + (p.cutFace(2, true) ? 1 : 0) + (Math.abs((p.z1 - p.z0) - (p.src[BZ1] - p.src[BZ0]) / 16.0) > 1e-9 ? 1 : 0);
        }
        check(front == 4 && frontCut == 8, "thin mirror: a surface with the window inside it is 4 pieces, 8 of their faces made by the cut (" + front + ", " + frontCut + ")");
        check(alongN == 0, "thin mirror: a window through the wall's whole thickness cuts nothing along n (no slivers, no new face toward either side)");
        check(plates == 2 && plateCut == 0, "thin mirror: the plates under and over the window are untouched (" + plates + ", " + plateCut + ")");
        List<Piece> same = SoftWallCore.cut(whole, null);
        int none = 0;
        for (Piece p : same) {
            none += cutFaces(p);
        }
        check(same.size() == whole.size() && none == 0 && cutOk(whole, null, same), "thin mirror: no window in this cell: every box as it is");
        // 창이 칸 가장자리까지 닿는 칸 (창이 옆 칸으로 이어짐): 그쪽에는 조각이 남지 않음
        double[] edge = {0.0, 0.3, 6 / 16.0, 0.6, 0.788, 10 / 16.0};
        List<Piece> pe = SoftWallCore.cut(whole, edge);
        boolean leftOfWindow = false;
        for (Piece p : pe) {
            leftOfWindow |= p.src[BMAT] == MAT_SURF && p.y0 >= 0.3 - 1e-9 && p.y1 <= 0.788 + 1e-9 && p.x0 < 0.6 - 1e-9;
        }
        check(cutOk(whole, edge, pe) && !leftOfWindow, "thin mirror: a window running on into the next cell leaves nothing of the surface beside it on that side");

        // 강철: 설치자 쪽 강철(n 5..6)까지가 벽 두께 (5/16..10/16), 강철 판도 창에 잘림. 석고 두께만 지나는 창이면 강철은 그대로
        Record st = w.record(1, 0, 0);
        st.steel = 1;
        List<int[]> steelBoxes = boxes(L, st, null, 0, 0, 0, 0);
        double[] through = {0.2, 0.3, 5 / 16.0, 0.9, 0.788, 10 / 16.0};
        List<Piece> pst = SoftWallCore.cut(steelBoxes, through);
        int steelPieces = 0, steelWhole = 0;
        for (Piece p : pst) {
            steelPieces += p.src[BMAT] == MAT_STEEL ? 1 : 0;
        }
        for (Piece p : SoftWallCore.cut(steelBoxes, hole)) {
            steelWhole += p.src[BMAT] == MAT_STEEL && cutFaces(p) == 0 ? 1 : 0;
        }
        check(cutOk(steelBoxes, through, pst) && steelPieces == 4 && steelWhole == 1 && Math.abs(through[5] - through[2] - thickness(st)) < 1e-12,
                "thin mirror: the window goes through the steel too when it spans the reinforced wall's whole thickness (" + steelPieces + ", " + steelWhole + ")");
        st.steel = 0;

        // 구멍 난 벽과 아무 창: 조각 = 상자 - 창 (부피로, 그리고 점을 찍어서)
        List<int[]> holed = boxes(m.layout(1, 0, 0), r, null, 0, 0, 0, 0);
        boolean volumes = true, points = true;
        for (int t = 0; t < 200; t++) {
            double a = rnd.nextDouble(), b = rnd.nextDouble(), c = rnd.nextDouble(), d = rnd.nextDouble();
            double[] h = {Math.min(a, b), Math.min(c, d), t % 3 == 0 ? 0.3 + rnd.nextDouble() * 0.2 : 6 / 16.0, Math.max(a, b), Math.max(c, d), 10 / 16.0};
            List<Piece> pp = SoftWallCore.cut(holed, h);
            volumes &= cutOk(holed, h, pp);
            for (int k = 0; k < 60 && points; k++) {
                double x = rnd.nextDouble(), y = rnd.nextDouble(), z = 5 / 16.0 + rnd.nextDouble() * 6 / 16.0;
                boolean inBox = false, inPiece = false;
                for (int[] q : holed) {
                    inBox |= x > q[0] / 16.0 && x < q[3] / 16.0 && y > q[1] / 16.0 && y < q[4] / 16.0 && z > q[2] / 16.0 && z < q[5] / 16.0;
                }
                for (Piece p : pp) {
                    inPiece |= x > p.x0 && x < p.x1 && y > p.y0 && y < p.y1 && z > p.z0 && z < p.z1;
                }
                boolean inHole = x > h[0] && x < h[3] && y > h[1] && y < h[4] && z > h[2] && z < h[5];
                points = inPiece == (inBox && !inHole);
            }
        }
        check(volumes, "thin mirror: 200 windows cut out of a holed wall: the pieces are the boxes less the window (volume)");
        check(points, "thin mirror: the same, point by point (a point is in a piece exactly when it is in a box and not in the window)");
    }

    static void profiles() {
        boolean[] known = new boolean[1];
        check(SoftWallProfiles.of("tacz:9mm", 1, known) == SoftWallProfiles.PISTOL && known[0], "tacz:9mm is a pistol round");
        check(SoftWallProfiles.of("tacz:m870", "tacz:12g", 9, known) == SoftWallProfiles.PELLET, "an M870 firing 9 buckshot: a pellet each");
        check(SoftWallProfiles.of("tacz:12g", 1, known) == SoftWallProfiles.SLUG, "12 gauge fired as one projectile: a slug");
        check(SoftWallProfiles.of("sfms:super90m2", "sfms:12ap", 4, known) == SoftWallProfiles.HEAVY_PELLET && known[0],
                "12 gauge AP, 4 projectiles a shot: its own heavy profile, never buckshot (the projectile count does not hide the ammo)");
        check(SoftWallProfiles.of("sfms:tempus90", "sfms:12ap", 3, known) == SoftWallProfiles.HEAVY_PELLET, "the Tempus 90 (12ap, 3 a shot): heavy too");
        check(SoftWallProfiles.of("daffas_arsenal:southeastmomssecretweapon3", "daffas_arsenal:water", 16, known) == SoftWallProfiles.NONE, "a water gun: nothing");
        check(SoftWallProfiles.of("tacz:50bmg", 1, known) == SoftWallProfiles.LARGE, ".50 BMG is large");
        check(SoftWallProfiles.of("elitex:inter_m200", "elitex:sp_ammo", 1, known) == SoftWallProfiles.LARGE
                && SoftWallProfiles.of("elitex:psg1", "elitex:sp_ammo", 1, known) == SoftWallProfiles.FULL
                && SoftWallProfiles.of("elitex:sp_m1903", "elitex:sp_ammo", 1, known) == SoftWallProfiles.FULL
                && SoftWallProfiles.of("elitex:unknown_rifle", "elitex:sp_ammo", 1, known) == SoftWallProfiles.FULL,
                "elitex:sp_ammo by gun: the Intervention large, the PSG1 and M1903 full power, not all promoted");
        check(SoftWallProfiles.of("elitex:m1_garand", "elitex:rifles_ammo", 1, known) == SoftWallProfiles.FULL
                && SoftWallProfiles.of("elitex:ak47", "elitex:rifles_ammo", 1, known) == SoftWallProfiles.RIFLE, "elitex:rifles_ammo: the Garand full power, its assault rifles not");
        check(SoftWallProfiles.of("somepack:unknown", 1, known) == SoftWallProfiles.DEFAULT && !known[0], "an unknown id: the default, reported");
        check(SoftWallProfiles.of("tacz:45acp", 1, known).pen < 4 + 2, "a pistol cannot pay for a stud (2 surfaces + 4)");
        check(SoftWallProfiles.PELLET.pen < 2 + 4 && SoftWallProfiles.HEAVY_PELLET.pen >= 2 + 4, "a pellet stops in a stud, a heavy AP projectile gets through one");
    }

    // ------------------------------------------------------------------------------------------------ timings and sizes

    static void perf() {
        SoftWallMap warm = new SoftWallMap();          // the JIT warmed up first, on a wall of its own
        warm.run(0, 0, 0, 0, 4, 3);
        Random wr = new Random(1);
        for (int i = 0; i < 3000; i++) {
            straight(warm, 0, 0, 0.2 + wr.nextDouble() * 3.6, 0.2 + wr.nextDouble() * 2.6, wr.nextBoolean(), SoftWallProfiles.RIFLE);
            boxes(warm.layout(1, 1, 0), warm.record(1, 1, 0), warm, 1, 1, 0, i % 7 == 0 ? 2 : 0);
        }
        SoftWallMap m = new SoftWallMap();
        m.run(0, 0, 0, 0, 4, 3);
        Random rnd = new Random(11);
        int shots = 0;
        long tShoot = 0;
        for (int i = 0; i < 1200; i++) {     // a heavy firefight on one 4 x 3 wall: 1200 rifle and pistol rounds
            double wu = 0.2 + rnd.nextDouble() * 3.6, wy = 0.2 + rnd.nextDouble() * 2.6;
            long t0 = System.nanoTime();
            straight(m, 0, 0, wu, wy, rnd.nextBoolean(), i % 3 == 0 ? SoftWallProfiles.PISTOL : SoftWallProfiles.RIFLE);
            tShoot += System.nanoTime() - t0;
            shots++;
        }
        int maxBoxes = 0, sumBoxes = 0, n = 0, maxPack = 0, sumPack = 0, maxClosed = 0;
        long tBoxes = 0, tVox = 0, tClosed = 0;
        int reps = 200;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            Layout L = m.layout(x, y, z);
            Record r = m.record(x, y, z);
            List<int[]> bx = null;
            long t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                bx = boxes(L, r, m, x, y, z, 0);
            }
            tBoxes += System.nanoTime() - t0;
            t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                voxels(bx);
            }
            tVox += System.nanoTime() - t0;
            List<int[]> cb = null;
            t0 = System.nanoTime();
            for (int k = 0; k < reps; k++) {
                cb = boxes(L, r, m, x, y, z, 2);
            }
            tClosed += System.nanoTime() - t0;
            maxClosed = Math.max(maxClosed, cb.size());
            maxBoxes = Math.max(maxBoxes, bx.size());
            sumBoxes += bx.size();
            int pk = pack(r).length;
            maxPack = Math.max(maxPack, pk);
            sumPack += pk;
            n++;
        }
        int gone = 0;
        for (long[] w : m.walls()) {
            Record r = m.record((int) w[0], (int) w[1], (int) w[2]);
            gone += gone(r, 0, 0) + gone(r, 0, 1);
        }
        // the block entity's update: the NBT {sv, ep, ver, ax, rec: byte[]} plus the packet's position and type
        int nbt = 1 + 2 + 0 + (1 + 2 + 2 + 4) * 4 + (1 + 2 + 3 + 4) + maxPack + 1;
        int packet = 1 + 8 + 1 + nbt;
        System.out.printf("perf: %d rounds on a 4 x 3 wall, %d of %d surface cells gone%n", shots, gone, n * 2 * CELLS);
        System.out.printf("perf: trace + damage %.1f us a round (all blocks it crosses)%n", tShoot / 1e3 / shots);
        System.out.printf("perf: drawn boxes per block: mean %.1f, max %d (6 faces each); closed (h 2) max %d%n", sumBoxes / (double) n, maxBoxes, maxClosed);
        System.out.printf("perf: box rebuild %.1f us a block, voxel fill %.1f us, closed shape %.1f us%n", tBoxes / 1e3 / (n * reps),
                tVox / 1e3 / (n * reps), tClosed / 1e3 / (n * reps));
        System.out.printf("perf: packed record mean %.0f, max %d bytes; a block's update packet about %d bytes%n", sumPack / (double) n, maxPack, packet);
        System.out.printf("perf: every block of this wall changing in one tick: about %d bytes to each player watching%n", packet * n);
    }
}
