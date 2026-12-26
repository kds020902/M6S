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
 * wallres (2026-11-25): the user's leftovers, drawn from the core the way the game draws and collides the pilot wall
 * (SoftWallCore.boxes). Run twice by tools/softwall/run_wallres_preview.py: once on the core before the fix (the backup)
 * and once on the current one, each into its own sheets (before_*.png / after_*.png). Uses only what both cores have.
 * Red wire: a block whose record still says steel while none of its steel is left (the old hole that kept counting as
 * steel: the neighbours' reinforced wall was laid out as if it were there).
 */
public final class WallresPreview {
    private WallresPreview() {
    }

    static SoftWallMap room(int len, int h, boolean ceiling) {
        SoftWallMap m = new SoftWallMap();
        try {
            SoftWallMap.class.getField("autoGround").setBoolean(m, false);
        } catch (ReflectiveOperationException ignored) {
            // the old map has no such field (the old core never asked for the floor)
        }
        m.run(0, 0, 0, 0, len, h);
        for (int x = -1; x <= len; x++) {
            m.solid(x, -1, 0, true);
            if (ceiling) {
                m.solid(x, h, 0, true);
            }
        }
        return m;
    }

    static SoftWallPreview.View view(SoftWallMap m, double[] eye, double[] target) {
        SoftWallPreview.View v = new SoftWallPreview.View(eye, target, 50);
        SoftWallPreview.draw(v, m, true);
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            Record r = m.record(x, y, z);
            Layout L = m.layout(x, y, z);
            boolean steelBox = SoftWallCore.boxes(L, r, null, 0, 0, 0, 0).stream().anyMatch(b -> b[SoftWallCore.BMAT] == SoftWallCore.MAT_STEEL);
            if (r.steel != 0 && !steelBox) {       // says steel, has none
                double[][] c = {{x, y, z + 0.3}, {x + 1, y, z + 0.3}, {x + 1, y + 1, z + 0.3}, {x, y + 1, z + 0.3}};
                for (int i = 0; i < 4; i++) {
                    v.lineOver(c[i], c[(i + 1) % 4], 0xE02020);
                }
                v.lineOver(c[0], c[2], 0xE02020);
                v.lineOver(c[1], c[3], 0xE02020);
            }
        }
        return v;
    }

    static int studs(SoftWallMap m, int x, int y, int s) {
        int n = 0;
        for (int g = 0; g < SoftWallCore.SEG; g++) {
            n += m.record(x, y, 0).studSegHp(0, s, g) > 0 ? 1 : 0;
        }
        return n;
    }

    static void cut(SoftWallMap m, int[]... cuts) {
        SoftWallCore.Batch b = new SoftWallCore.Batch();
        for (int[] c : cuts) {
            m.record(c[0], c[1], 0).hitStudSeg(0, c[2], c[3], 99);
            b.add(c[0], c[1], 0);
        }
        SoftWallCore.finish(m, b);
    }

    /** a band of drywall stripped off both faces of block (x, y) (rows v0..v1 of zones, every column): to see the frame */
    static void strip(SoftWallMap m, int x, int y, int v0, int v1) {
        SoftWallCore.Batch b = new SoftWallCore.Batch();
        Record r = m.record(x, y, 0);
        for (int zv = v0; zv <= v1; zv++) {
            for (int zu = 0; zu < SoftWallCore.Z; zu++) {
                r.hitZone(0, 0, zu, zv, 99);
                r.hitZone(0, 1, zu, zv, 99);
            }
        }
        b.add(x, y, 0);
        SoftWallCore.finish(m, b);
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        String tag = args[1];         // before | after
        out.mkdirs();
        // 1. the user's 4 steps: shot until broken, reinforced (columns 1, 2 on the n-low side), hard breach at chest height
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            SoftWallMap m = room(4, 4, true);
            Random rnd = new Random(5);
            for (int i = 0; i < 260; i++) {
                double u = 0.1 + rnd.nextDouble() * 3.8, y = 0.1 + rnd.nextDouble() * 3.8;
                SoftWallTest.straight(m, 0, 0, u, y, false, SoftWallProfiles.RIFLE);
            }
            vs.add(view(m, new double[]{2.0, 1.7, 4.2}, new double[]{2.0, 1.6, 0.5}));
            ls.add("1) 총으로 쏴서 부숨 (공격 쪽에서)");
            for (int x = 1; x <= 2; x++) {
                for (int y = 0; y < 4; y++) {
                    Record r = m.record(x, y, 0);
                    r.steel = 1;
                    r.steelGone = null;
                    r.bumpAll();
                }
            }
            vs.add(view(m, new double[]{2.0, 1.7, -3.6}, new double[]{2.0, 1.6, 0.5}));
            ls.add("2) 보강 (가운데 2칸, 방어 쪽 면에 철판)");
            for (int x = 0; x <= 2; x++) {
                for (int y = 0; y <= 2; y++) {
                    SoftWallCore.clear(m, x, y, 0, true);
                }
            }
            vs.add(view(m, new double[]{2.0, 1.7, 4.2}, new double[]{2.0, 1.6, 0.5}));
            ls.add("3) 하드 브리치 3x3 (공격 쪽) - 빨간 X: 철판 없는데 '보강됨'");
            vs.add(view(m, new double[]{2.0, 1.7, -3.6}, new double[]{2.0, 1.6, 0.5}));
            ls.add("4) 같은 결과, 방어 쪽에서");
            SoftWallPreview.write(out, tag + "_1_four_steps.png", SoftWallPreview.sheet("[" + tag + "] 파일럿 벽: 사격 -> 보강 -> 하드 브리치", vs, ls, 2));
        }
        // 2. the user's anchoring cases on a 3 x 3 wall between floor and ceiling, its drywall stripped round the stud to see it
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            double[] eye = {1.5, 1.6, 3.4}, at = {1.5, 1.4, 0.5};
            SoftWallMap a = room(3, 3, true);
            for (int y = 0; y < 3; y++) {
                strip(a, 1, y, 0, 7);
            }
            vs.add(view(a, eye, at));
            ls.add("기준: 가운데 칸 석고 제거, 골조만");
            SoftWallMap b = room(3, 3, true);
            for (int y = 0; y < 3; y++) {
                strip(b, 1, y, 0, 7);
            }
            cut(b, new int[]{1, 1, 0, 1});
            vs.add(view(b, eye, at));
            ls.add("A) 기둥 중간 절단: 아래(바닥)와 위(천장) 둘 다 남음");
            SoftWallMap c = room(3, 3, true);
            for (int y = 0; y < 3; y++) {
                strip(c, 1, y, 0, 7);
            }
            cut(c, new int[]{1, 0, 0, 0}, new int[]{1, 2, 0, 3});
            vs.add(view(c, eye, at));
            ls.add("B) 기둥 맨 아래+맨 위 절단: 사이 전부 제거 (" + (studs(c, 1, 1, 0) == 0 ? "제거됨" : "남음") + ")");
            SoftWallMap d = room(3, 3, true);
            Record mid = d.record(1, 1, 0);
            for (int y = 0; y < 3; y++) {
                if (y != 1) {
                    strip(d, 1, y, 0, 7);
                }
            }
            SoftWallCore.Batch kb = new SoftWallCore.Batch();
            for (int zv = 0; zv < SoftWallCore.Z; zv++) {
                for (int zu = 0; zu < SoftWallCore.Z; zu++) {
                    if (zu < 1 || zu > 2 || zv < 2 || zv > 5) {
                        mid.hitZone(0, 0, zu, zv, 99);
                        mid.hitZone(0, 1, zu, zv, 99);
                    }
                }
            }
            kb.add(1, 1, 0);
            SoftWallCore.finish(d, kb);
            vs.add(view(d, eye, at));
            ls.add("C-전) 석고 조각이 기둥 위에만 남음 (기둥 고정: 남음)");
            cut(d, new int[]{1, 0, 0, 0}, new int[]{1, 2, 0, 3});
            vs.add(view(d, eye, at));
            ls.add("C-후) 그 기둥 위아래 절단: 기둥과 석고 조각 같이 제거");
            SoftWallMap f = room(1, 1, false);
            cut(f, new int[]{0, 0, 0, 0}, new int[]{0, 0, 1, 0}, new int[]{0, 0, 2, 0}, new int[]{0, 0, 3, 0});
            strip(f, 0, 0, 2, 7);
            vs.add(view(f, new double[]{0.5, 1.4, 2.6}, new double[]{0.5, 0.5, 0.5}));
            ls.add("F) 천장 없는 1칸: 기둥 밑동 전부 절단 -> 윗틀과 기둥 제거");
            SoftWallPreview.write(out, tag + "_2_anchoring.png", SoftWallPreview.sheet("[" + tag + "] 고정 규칙: 바닥/천장/철판에 이어진 골조만 남음", vs, ls, 3));
        }
        // 3. the sledge on a wall with no ceiling (a test wall out in the open) and on the house's 4-high wall; and a cleared
        // block whose neighbour is taken away later (the layout changes: an end stud slot appears)
        {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            SoftWallMap s1 = room(1, 1, false);
            SoftWallProfiles.sledge(s1, 0, 0, 0.5, 0.9, 0);
            vs.add(view(s1, new double[]{0.5, 1.2, 2.4}, new double[]{0.5, 0.5, 0.5}));
            ls.add("망치 1칸 벽(천장 없음): 남은 틀");
            SoftWallMap s2 = room(3, 4, true);
            SoftWallProfiles.sledge(s2, 0, 0, 1.5, 1.4, 1);
            vs.add(view(s2, new double[]{1.5, 1.6, 3.4}, new double[]{1.5, 1.4, 0.5}));
            ls.add("망치 4층 높이 벽(천장 있음)");
            SoftWallMap n = room(3, 1, false);
            SoftWallCore.clear(n, 1, 0, 0, false);
            n.axis.remove(SoftWallMap.key(2, 0, 0));
            vs.add(view(n, new double[]{1.5, 1.2, 2.6}, new double[]{1.5, 0.5, 0.5}));
            ls.add("브리치로 비운 칸 + 옆 칸 제거(배치 변경): 기둥이 다시 생기나");
            SoftWallPreview.write(out, tag + "_3_sledge_layout.png", SoftWallPreview.sheet("[" + tag + "] 망치 후 틀, 배치가 바뀐 빈 칸", vs, ls, 3));
        }
        System.out.println("wallres previews (" + tag + ") written to " + out.getAbsolutePath());
    }
}
