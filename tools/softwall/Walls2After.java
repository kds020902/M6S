package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * walls2 (2026-11-17) previews of the live core only: the sledge's one hit on the pilot wall and on the old block walls
 * (Sledge.wallCells' rule, drawn as whole blocks) with the crouching bodies that must fit through it, and the 8 x 8 zones'
 * holes. Args: output directory. (tools/softwall/run_walls2_preview.py)
 */
public final class Walls2After {
    /** a body's box as lines: Siege's low crouch (0.6 x 1.15) red, vanilla's crouch (0.6 x 1.5) blue */
    static void body(SoftWallPreview.View v, double u0, double y0, double z0, double h, double depth, int rgb) {
        double u1 = u0 + 0.6, y1 = y0 + h, z1 = z0 + depth;
        double[][] c = {{u0, y0, z0}, {u1, y0, z0}, {u1, y1, z0}, {u0, y1, z0}, {u0, y0, z1}, {u1, y0, z1}, {u1, y1, z1}, {u0, y1, z1}};
        int[][] e = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] k : e) {
            v.lineOver(c[k[0]], c[k[1]], rgb);
        }
    }

    /** the old block wall (whole blocks along x at z 0, w x h), the cells gone left out */
    static void blocks(SoftWallPreview.View v, int w, int h, List<int[]> gone) {
        for (int x = -6; x < 8; x++) {
            for (int z = -6; z < 8; z++) {
                int[] c = (x + z & 1) == 0 ? SoftWallPreview.FLOOR : new int[]{138, 138, 134};
                double[] a = {x, 0, z}, b = {x + 1, 0, z}, cc = {x + 1, 0, z + 1}, d = {x, 0, z + 1};
                int rgb = SoftWallPreview.shade(c, new double[]{0, 1, 0});
                v.tri(a, b, cc, rgb);
                v.tri(a, cc, d, rgb);
            }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                final int fx = x, fy = y;
                if (gone.stream().anyMatch(g -> g[0] == fx && g[1] == fy)) {
                    continue;
                }
                double[][] c = {{x, y, 0}, {x + 1, y, 0}, {x + 1, y + 1, 0}, {x, y + 1, 0}, {x, y, 1}, {x + 1, y, 1}, {x + 1, y + 1, 1}, {x, y + 1, 1}};
                int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 4, 7, 3}, {1, 2, 6, 5}, {0, 1, 5, 4}, {3, 7, 6, 2}};
                double[][] normals = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}};
                for (int f = 0; f < 6; f++) {
                    int rgb = SoftWallPreview.shade(new int[]{222, 214, 196}, normals[f]);
                    v.tri(c[faces[f][0]], c[faces[f][1]], c[faces[f][2]], rgb);
                    v.tri(c[faces[f][0]], c[faces[f][2]], c[faces[f][3]], rgb);
                }
                int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}};
                for (int[] k : edges) {
                    v.line(c[k[0]], c[k[1]], 0x9A9080);
                }
            }
        }
    }

    /** Sledge.wallCells' rule on a plain wall of soft cells w x h (the game's copy reads the level; the same rule) */
    static List<int[]> sledgeCells(int w, int h, double atU, double atY) {
        int px = (int) Math.floor(atU), py = (int) Math.floor(atY);
        int side = atU - px >= 0.5 ? (px + 1 < w ? 1 : -1) : (px - 1 >= 0 ? -1 : 1);
        int foot = 0;
        List<Integer> rows = new ArrayList<>();
        if (atY - foot < 2.0) {
            int top = Math.max(py, foot + 1 < h ? foot + 1 : foot);
            for (int y = foot; y <= top; y++) {
                rows.add(y);
            }
        } else {
            rows.add(py);
            int want = atY - py < 0.5 ? -1 : 1;
            rows.add(py + want >= 0 && py + want < h ? py + want : py - want);
        }
        List<int[]> out = new ArrayList<>();
        for (int y : rows) {
            out.add(new int[]{px, y});
            out.add(new int[]{px + side, y});
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        out.mkdirs();
        List<SoftWallPreview.View> vs = new ArrayList<>();
        List<String> ls = new ArrayList<>();
        double sill = 1 / 16.0;
        for (double at : new double[]{1.62, 1.0}) {
            SoftWallMap m = new SoftWallMap();
            m.run(0, 0, 0, 0, 3, 3);
            SoftWallProfiles.sledge(m, 0, 0, 1.5, at, (int) Math.floor(at));
            for (int k = 0; k < 2; k++) {
                double[] eye = k == 0 ? new double[]{1.5, 1.0, -2.6} : new double[]{2.9, 1.5, -1.9};
                SoftWallPreview.View v = SoftWallPreview.shot(m, eye, new double[]{1.5, 0.85, 0.5}, 50);
                body(v, 1.2, sill, -0.6, 1.5, 1.6, 0x2050D0);
                body(v, 1.2, sill, -0.6, 1.15, 1.6, 0xD02020);
                vs.add(v);
                ls.add(String.format("시범 벽 슬레지 1회 (머리 높이 %.2f)%s: 빨강 0.6x1.15 시즈 낮은 앉기, 파랑 0.6x1.5 바닐라", at, k == 0 ? " 정면" : " 비스듬히"));
            }
        }
        for (double at : new double[]{1.62, 2.5}) {
            List<int[]> gone = sledgeCells(4, 3, 1.62 > at - 1e-9 ? 1.6 : 1.6, at);
            SoftWallPreview.View v = new SoftWallPreview.View(new double[]{3.6, 1.3, -2.8}, new double[]{2.0, 1.0, 0.5}, 55);
            blocks(v, 4, 3, gone);
            body(v, 1.2, 0.0, -0.6, 1.5, 2.2, 0x2050D0);
            body(v, 1.2, 0.0, -0.6, 1.15, 2.2, 0xD02020);
            vs.add(v);
            ls.add(String.format("기존 블록 벽 슬레지 1회 (머리 높이 %.2f): %d칸 %s", at, gone.size(), at < 2 ? "바닥까지 2x2" : "높은 곳: 2x2(종전 규칙)"));
        }
        SoftWallPreview.write(out, "sledge_one_hit.png", SoftWallPreview.sheet("슬레지 1회 구멍과 앉은 몸 상자 (walls2)", vs, ls, 2));

        // the 8 x 8 zones: what each kind of hit opens
        vs.clear();
        ls.clear();
        Object[][] demo = {
                {"권총 1발: 구역 균열만(12->4), 구멍 없음", SoftWallProfiles.PISTOL, 1},
                {"권총 2발 같은 구역: 1/8 블록 구멍", SoftWallProfiles.PISTOL, 2},
                {"소총 1발: 1구역(1/8) 관통", SoftWallProfiles.RIFLE, 1},
                {"풀파워(.308) 1발: 1구역 + 주변 균열", SoftWallProfiles.FULL, 1},
                {".338/.50 1발: 약 3x3 구역", SoftWallProfiles.LARGE, 1},
                {"슬러그 1발", SoftWallProfiles.SLUG, 1},
        };
        for (Object[] d : demo) {
            SoftWallMap m = new SoftWallMap();
            m.run(0, 0, 0, 0, 2, 2);
            for (int i = 0; i < (Integer) d[2]; i++) {
                SoftWallTest.straight(m, 0, 0, 1 - 7.0 / 16, 1.3, true, (SoftWallCore.Bullet) d[1]);
            }
            vs.add(SoftWallPreview.shot(m, new double[]{0.75, 1.4, -1.2}, new double[]{0.6, 1.3, 0.5}, 38));
            ls.add((String) d[0]);
        }
        SoftWallPreview.write(out, "zones_8x8.png", SoftWallPreview.sheet("8x8 구역 파괴 (구역 1/8 블록, 체력 12)", vs, ls, 3));
        System.out.println("walls2 sledge and zone previews written to " + out.getAbsolutePath());
    }
}
