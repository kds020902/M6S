package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Layout;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Record;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * wallres2 (2026-11-26): the user's four new pilot wall cases, before and after, from the core (javac only):
 * (A) sledged then one block mined: the parts the old layout hid; (B) the blocks a hard breach emptied (green: a block may
 * be put there); (C) the steel of a wall reinforced after it was shot, seen through its holes from the attackers' side
 * (before: only the model's plate face toward the defenders was drawn: no back); (D) TACZ's bullet holes left over a
 * sledge opening and a blast (before: TACZ's own test, the bounds of all that is left; after: the pilot wall's).
 * Run: py -3.13 tools/softwall/run_wallres2_preview.py
 */
public final class Wallres2Preview {
    private Wallres2Preview() {
    }

    static final int[] SLATS = {116, 128, 146}, HOLE = {40, 40, 40};

    /** the map's boxes; steel by the renderer's rule: before, only the face toward the defenders (the model's plate); after, its back too */
    static SoftWallPreview.View view(SoftWallMap m, double[] eye, double[] target, boolean steelBack, List<double[]> marks) {
        SoftWallPreview.View v = new SoftWallPreview.View(eye, target, 50);
        SoftWallPreview.draw(v, new SoftWallMap(), true);           // the floor
        for (long[] w : m.walls()) {
            int bx = (int) w[0], by = (int) w[1], bz = (int) w[2];
            Layout L = m.layout(bx, by, bz);
            Record r = m.record(bx, by, bz);
            for (int[] b : SoftWallCore.boxes(L, r, null, 0, 0, 0, 0)) {
                if (b[SoftWallCore.BMAT] != SoftWallCore.MAT_STEEL) {
                    SoftWallPreview.box(v, L, bx, by, bz, b);
                    continue;
                }
                // the steel's two big faces only (its thin edges as before): outer one toward the defenders, back toward the drywall
                double x0 = bx + b[0] / 16.0, y0 = by + b[1] / 16.0, z0 = bz + b[2] / 16.0, x1 = bx + b[3] / 16.0, y1 = by + b[4] / 16.0, z1 = bz + b[5] / 16.0;
                boolean alongX = b[SoftWallCore.BAXIS] == 0;
                for (int side = 0; side < 2; side++) {
                    boolean outer = side == 0 ? r.steel == 1 : r.steel == 2;      // side 0: the n-low face
                    if (!outer && !steelBack) {
                        continue;
                    }
                    double n = side == 0 ? (alongX ? z0 : x0) : (alongX ? z1 : x1);
                    double[] nn = alongX ? new double[]{0, 0, side == 0 ? -1 : 1} : new double[]{side == 0 ? -1 : 1, 0, 0};
                    double[] a, bb, c, d;
                    if (alongX) {
                        a = new double[]{x0, y0, n};
                        bb = new double[]{x1, y0, n};
                        c = new double[]{x1, y1, n};
                        d = new double[]{x0, y1, n};
                    } else {
                        a = new double[]{n, y0, z0};
                        bb = new double[]{n, y0, z1};
                        c = new double[]{n, y1, z1};
                        d = new double[]{n, y1, z0};
                    }
                    double[] centre = {(a[0] + c[0]) / 2, (a[1] + c[1]) / 2, (a[2] + c[2]) / 2};
                    if (SoftWallPreview.dot(SoftWallPreview.sub(centre, v.eye), nn) >= 0) {
                        continue;        // seen from behind: culled, as the game culls it
                    }
                    int rgb = SoftWallPreview.shade(SLATS, nn);
                    v.tri(a, bb, c, rgb);
                    v.tri(a, c, d, rgb);
                }
            }
        }
        if (marks != null) {
            for (double[] mk : marks) {
                double s = 0.05;
                double[] a = {mk[0] - s, mk[1] - s, mk[2]}, b = {mk[0] + s, mk[1] - s, mk[2]}, c = {mk[0] + s, mk[1] + s, mk[2]}, d = {mk[0] - s, mk[1] + s, mk[2]};
                int rgb = SoftWallPreview.shade(HOLE, new double[]{0, 0, 1});
                v.tri(a, b, c, rgb);
                v.tri(a, c, d, rgb);
            }
        }
        return v;
    }

    /** green wire over each block a block may be put into (vacant) */
    static void vacantMarks(SoftWallPreview.View v, SoftWallMap m) {
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            if (SoftWallCore.vacant(m.layout(x, y, z), m.record(x, y, z))) {
                double[][] c = {{x + 0.1, y + 0.1, z + 0.5}, {x + 0.9, y + 0.1, z + 0.5}, {x + 0.9, y + 0.9, z + 0.5}, {x + 0.1, y + 0.9, z + 0.5}};
                for (int i = 0; i < 4; i++) {
                    v.lineOver(c[i], c[(i + 1) % 4], 0x20B040);
                }
            }
        }
    }

    static SoftWallMap shotReinforced() {
        SoftWallMap m = SoftWallTest.room(4, 3, true);
        Random rnd = new Random(5);
        for (int i = 0; i < 200; i++) {
            double u = 0.1 + rnd.nextDouble() * 3.8, y = 0.1 + rnd.nextDouble() * 2.8;
            SoftWallTest.straight(m, 0, 0, u, y, false, SoftWallProfiles.RIFLE);
        }
        for (int x = 1; x <= 2; x++) {
            for (int y = 0; y < 3; y++) {
                Record r = m.record(x, y, 0);
                r.steel = 1;
                r.steelGone = null;
                r.bumpAll();
            }
        }
        return m;
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        out.mkdirs();
        // (A)
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            double[] eye = {3.9, 0.55, 2.2}, at = {1.9, 0.85, 0.5};      // low, from the side of the mined block: its neighbours' ends and the plate under the block above
            SoftWallMap before = SoftWallTest.room(3, 2, true);
            SoftWallProfiles.sledge(before, 0, 0, 1.5, 1.4, 0);
            vs.add(view(before, eye, at, true, null));
            ls.add("A) 망치 1회 (3x2 벽, 천장 있음)");
            before.axis.remove(SoftWallMap.key(2, 0, 0));        // the old game: the block mined, nothing else done
            before.records.remove(SoftWallMap.key(2, 0, 0));
            vs.add(view(before, eye, at, true, null));
            ls.add("A-전) 오른쪽 아래 칸 캠: 숨었던 끝기둥·가로대가 온전히 나타남");
            SoftWallMap after = SoftWallTest.room(3, 2, true);
            SoftWallProfiles.sledge(after, 0, 0, 1.5, 1.4, 0);
            after.remove(2, 0, 0);
            vs.add(view(after, eye, at, true, null));
            ls.add("A-후) 같은 상황: 새로 드러난 부품은 처음부터 없음 + 고정 규칙");
            SoftWallPreview.write(out, "A_sledge_then_mined.png", SoftWallPreview.sheet("A) 망치 후 한 칸을 캤을 때 (전/후)", vs, ls, 3));
        }
        // (B) + (C)
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            double[] att = {2.0, 1.5, 3.4}, def = {2.0, 1.5, -2.8}, at = {2.0, 1.4, 0.5};
            SoftWallMap m = shotReinforced();
            vs.add(view(m, att, at, false, null));
            ls.add("C-전) 쏴서 부순 뒤 보강, 공격 쪽: 철판 뒷면이 안 그려져 구멍 너머가 보임");
            vs.add(view(m, att, at, true, null));
            ls.add("C-후) 같은 벽: 구멍마다 철판(슬랫)이 막고 있음");
            vs.add(view(m, def, at, true, null));
            ls.add("C) 방어 쪽: 철판 면 (게임에서는 승인된 강화벽 모델)");
            for (int x = 0; x <= 2; x++) {
                for (int y = 0; y <= 2; y++) {
                    SoftWallCore.clear(m, x, y, 0, true);
                }
            }
            SoftWallPreview.View v = view(m, att, at, true, null);
            vacantMarks(v, m);
            vs.add(v);
            ls.add("B) 하드 브리치 후: 초록 = 빈 칸(블록 설치 가능), 나머지는 아직 벽");
            SoftWallPreview.write(out, "BC_reinforced_breached.png", SoftWallPreview.sheet("B/C) 사격 -> 보강 -> 하드 브리치", vs, ls, 2));
        }
        // (D)
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            double[] eye = {1.5, 1.2, 2.6}, at = {1.5, 0.7, 0.5};
            SoftWallMap m = SoftWallTest.room(3, 1, false);
            List<double[]> marks = new ArrayList<>();
            Random r = new Random(4);
            for (int i = 0; i < 60; i++) {
                marks.add(new double[]{0.1 + r.nextDouble() * 2.8, 0.1 + r.nextDouble() * 0.8, 10 / 16.0 + 0.01});
            }
            vs.add(view(m, eye, at, true, marks));
            ls.add("D) 사격 자국(TACZ 탄흔) 60개");
            SoftWallProfiles.sledge(m, 0, 0, 1.5, 0.9, 0);
            List<double[]> tacz = new ArrayList<>(), ours = new ArrayList<>();
            for (double[] mk : marks) {
                int bx = (int) Math.floor(mk[0]);
                List<int[]> left = SoftWallCore.boxes(m.layout(bx, 0, 0), m.record(bx, 0, 0), null, 0, 0, 0, 0);
                double x = (mk[0] - bx) * 16, y = mk[1] * 16, z = mk[2] * 16;
                if (SoftWallTest.taczHeld(left, x, y, z)) {
                    tacz.add(mk);
                }
                if (SoftWallCore.decalHeld(left, x, y, z)) {
                    ours.add(mk);
                }
            }
            vs.add(view(m, eye, at, true, tacz));
            ls.add("D-전) 망치 후 TACZ 자체 판정: 구멍 위에 떠 있는 자국 " + tacz.size() + "개");
            vs.add(view(m, eye, at, true, ours));
            ls.add("D-후) 시범 벽 판정: 남은 벽 위의 자국만 " + ours.size() + "개");
            SoftWallPreview.write(out, "D_marks.png", SoftWallPreview.sheet("D) 부순 뒤 남는 자국 (전/후)", vs, ls, 3));
        }
        System.out.println("wallres2 previews written to " + out.getAbsolutePath());
    }
}
