package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Layout;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Record;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.portvalkyrie.m6s.siege.softwall.SoftWallCore.*;

/**
 * Offline previews of the pilot soft wall, drawn from the very boxes the game draws and collides with
 * (SoftWallCore.boxes, close 0): a small z-buffered rasteriser, flat shading, cut faces of the drywall a shade darker
 * than its painted faces, wood for studs and plates, blue-grey steel. Writes out/softwall_20261117/*.png.
 */
public final class SoftWallPreview {
    static final int PW = 560, PH = 420;

    /** one camera's picture of a map */
    static final class View {
        final BufferedImage img = new BufferedImage(PW, PH, BufferedImage.TYPE_INT_RGB);
        final double[] zbuf = new double[PW * PH];
        double[] eye, fwd, right, up;
        double focal;

        View(double[] eye, double[] target, double fovDeg) {
            this.eye = eye;
            fwd = norm(sub(target, eye));
            right = norm(cross(fwd, new double[]{0, 1, 0}));
            up = cross(right, fwd);
            focal = PH / 2.0 / Math.tan(Math.toRadians(fovDeg) / 2);
            for (int y = 0; y < PH; y++) {
                int c = lerp(new int[]{196, 218, 236}, new int[]{236, 240, 244}, y / (double) PH);
                for (int x = 0; x < PW; x++) {
                    img.setRGB(x, y, c);
                    zbuf[y * PW + x] = Double.MAX_VALUE;
                }
            }
        }

        double[] project(double[] p) {
            double[] d = sub(p, eye);
            double z = dot(d, fwd);
            if (z < 0.05) {
                return null;
            }
            return new double[]{PW / 2.0 + dot(d, right) * focal / z, PH / 2.0 - dot(d, up) * focal / z, z};
        }

        void tri(double[] a, double[] b, double[] c, int rgb) {
            double[] A = project(a), B = project(b), C = project(c);
            if (A == null || B == null || C == null) {
                return;
            }
            int x0 = (int) Math.max(0, Math.floor(Math.min(A[0], Math.min(B[0], C[0])))), x1 = (int) Math.min(PW - 1, Math.ceil(Math.max(A[0], Math.max(B[0], C[0]))));
            int y0 = (int) Math.max(0, Math.floor(Math.min(A[1], Math.min(B[1], C[1])))), y1 = (int) Math.min(PH - 1, Math.ceil(Math.max(A[1], Math.max(B[1], C[1]))));
            double area = (B[0] - A[0]) * (C[1] - A[1]) - (B[1] - A[1]) * (C[0] - A[0]);
            if (Math.abs(area) < 1e-9) {
                return;
            }
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    double px = x + 0.5, py = y + 0.5;
                    double w0 = ((B[0] - px) * (C[1] - py) - (B[1] - py) * (C[0] - px)) / area;
                    double w1 = ((C[0] - px) * (A[1] - py) - (C[1] - py) * (A[0] - px)) / area;
                    double w2 = 1 - w0 - w1;
                    if (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6) {
                        continue;
                    }
                    double iz = w0 / A[2] + w1 / B[2] + w2 / C[2];
                    double z = 1 / iz;
                    int i = y * PW + x;
                    if (z < zbuf[i]) {
                        zbuf[i] = z;
                        img.setRGB(x, y, rgb);
                    }
                }
            }
        }

        void line(double[] a, double[] b, int rgb) {
            double[] A = project(a), B = project(b);
            if (A == null || B == null) {
                return;
            }
            int n = (int) Math.max(2, Math.hypot(B[0] - A[0], B[1] - A[1]) * 1.5);
            for (int k = 0; k <= n; k++) {
                double t = k / (double) n;
                int x = (int) (A[0] + (B[0] - A[0]) * t), y = (int) (A[1] + (B[1] - A[1]) * t);
                double z = 1 / ((1 - t) / A[2] + t / B[2]);
                if (x >= 0 && x < PW && y >= 0 && y < PH && z <= zbuf[y * PW + x] * 1.004 + 0.002) {
                    img.setRGB(x, y, rgb);
                }
            }
        }

        /** a line over everything: solid where it is in front, dotted where something hides it (a body's box in a wall) */
        void lineOver(double[] a, double[] b, int rgb) {
            double[] A = project(a), B = project(b);
            if (A == null || B == null) {
                return;
            }
            int n = (int) Math.max(2, Math.hypot(B[0] - A[0], B[1] - A[1]) * 1.5);
            for (int k = 0; k <= n; k++) {
                double t = k / (double) n;
                int x = (int) (A[0] + (B[0] - A[0]) * t), y = (int) (A[1] + (B[1] - A[1]) * t);
                double z = 1 / ((1 - t) / A[2] + t / B[2]);
                if (x >= 0 && x < PW && y >= 0 && y < PH && (z <= zbuf[y * PW + x] * 1.004 + 0.002 || k % 4 == 0)) {
                    img.setRGB(x, y, rgb);
                }
            }
        }
    }

    static final double[] LIGHT = norm(new double[]{-0.45, 0.8, -0.35});

    static int shade(int[] base, double[] n) {
        double l = 0.74 + 0.26 * Math.max(0, dot(n, LIGHT)) + 0.06 * Math.abs(n[0]);
        return (clamp((int) (base[0] * l)) << 16) | (clamp((int) (base[1] * l)) << 8) | clamp((int) (base[2] * l));
    }

    static int clamp(int c) {
        return Math.max(0, Math.min(255, c));
    }

    static final int[] PAINT = {238, 234, 226}, CUT = {196, 188, 168}, STUD = {196, 148, 92}, PLATE = {168, 120, 70}, STEEL = {116, 128, 146},
            FLOOR = {150, 150, 146};

    /** every wall block of the map, its boxes as the game has them, plus a floor */
    static void draw(View v, SoftWallMap m, boolean floor) {
        if (floor) {
            for (int x = -6; x < 8; x++) {
                for (int z = -6; z < 8; z++) {
                    int[] c = (x + z & 1) == 0 ? FLOOR : new int[]{138, 138, 134};
                    double[] a = {x, 0, z}, b = {x + 1, 0, z}, cc = {x + 1, 0, z + 1}, d = {x, 0, z + 1};
                    int rgb = shade(c, new double[]{0, 1, 0});
                    v.tri(a, b, cc, rgb);
                    v.tri(a, cc, d, rgb);
                }
            }
        }
        for (long[] w : m.walls()) {
            int bx = (int) w[0], by = (int) w[1], bz = (int) w[2];
            Layout L = m.layout(bx, by, bz);
            Record r = m.record(bx, by, bz);
            for (int[] b : boxes(L, r, m, bx, by, bz, 0)) {
                box(v, L, bx, by, bz, b);
            }
        }
    }

    static void box(View v, Layout L, int bx, int by, int bz, int[] b) {
        double x0 = bx + b[BX0] / 16.0, y0 = by + b[BY0] / 16.0, z0 = bz + b[BZ0] / 16.0, x1 = bx + b[BX1] / 16.0, y1 = by + b[BY1] / 16.0, z1 = bz + b[BZ1] / 16.0;
        int mat = b[BMAT];
        double[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] faces = {{0, 3, 2, 1}, {4, 5, 6, 7}, {0, 4, 7, 3}, {1, 2, 6, 5}, {0, 1, 5, 4}, {3, 7, 6, 2}};
        double[][] normals = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}};
        int[] faceAxis = {2, 2, 0, 0, 1, 1};
        boolean[] pos = {false, true, false, true, false, true};
        for (int f = 0; f < 6; f++) {
            double[] n = normals[f];
            double[] centre = {(c[faces[f][0]][0] + c[faces[f][2]][0]) / 2, (c[faces[f][0]][1] + c[faces[f][2]][1]) / 2, (c[faces[f][0]][2] + c[faces[f][2]][2]) / 2};
            if (dot(sub(centre, v.eye), n) >= 0) {
                continue;      // a back face
            }
            int[] base = painted(L, b, faceAxis[f], pos[f]) ? PAINT : mat == MAT_STUD ? STUD : mat == MAT_PLATE ? PLATE : mat == MAT_STEEL ? STEEL : CUT;
            int rgb = shade(base, n);
            double[] a = c[faces[f][0]], bb = c[faces[f][1]], cc = c[faces[f][2]], d = c[faces[f][3]];
            v.tri(a, bb, cc, rgb);
            v.tri(a, cc, d, rgb);
        }
        int edge = mat == MAT_SURF ? 0xB4AE9E : mat == MAT_STEEL ? 0x56606E : 0x7A5430;
        int[][] edges = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        if (mat != MAT_SURF) {
            for (int[] e : edges) {
                v.line(c[e[0]], c[e[1]], edge);
            }
        }
    }

    // ---------------------------------------------------------------- the sheets

    static BufferedImage sheet(String title, List<View> views, List<String> labels, int cols) {
        int rows = (views.size() + cols - 1) / cols;
        BufferedImage out = new BufferedImage(cols * PW, rows * (PH + 26) + 34, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setColor(Color.BLACK);
        g.setFont(new Font("Malgun Gothic", Font.BOLD, 18));
        g.drawString(title, 10, 24);
        g.setFont(new Font("Malgun Gothic", Font.PLAIN, 14));
        for (int i = 0; i < views.size(); i++) {
            int x = (i % cols) * PW, y = 34 + (i / cols) * (PH + 26);
            g.drawImage(views.get(i).img, x, y + 22, null);
            g.setColor(Color.BLACK);
            g.drawString(labels.get(i), x + 6, y + 16);
        }
        g.dispose();
        return out;
    }

    static View shot(SoftWallMap m, double[] eye, double[] target, double fov) {
        View v = new View(eye, target, fov);
        draw(v, m, true);
        return v;
    }

    static void hit(SoftWallMap m, int axis, int nb, double wu, double wy, boolean low, SoftWallCore.Bullet b) {
        SoftWallTest.straight(m, axis, nb, wu, wy, low, b);
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "out/softwall_20261117");
        out.mkdirs();
        List<View> vs = new ArrayList<>();
        List<String> ls = new ArrayList<>();

        // 1. small holes, front and back at the same world spot
        SoftWallMap a = new SoftWallMap();
        a.run(0, 0, 0, 0, 3, 2);
        double[][] spots = {{0.53, 1.1}, {1.47, 1.53}, {1.9, 0.7}, {2.35, 1.25}, {0.9, 1.7}};
        for (int i = 0; i < spots.length; i++) {
            hit(a, 0, 0, spots[i][0], spots[i][1], true, i % 2 == 0 ? SoftWallProfiles.PISTOL : SoftWallProfiles.RIFLE);
        }
        vs.add(shot(a, new double[]{1.5, 1.2, -2.6}, new double[]{1.5, 1.0, 0.5}, 50));
        ls.add("앞(n-low)면: 권총/소총 5발 (탄착점마다 1~4칸)");
        vs.add(shot(a, new double[]{1.5, 1.2, 3.6}, new double[]{1.5, 1.0, 0.5}, 50));
        ls.add("뒷면: 같은 월드 위치에 같은 구멍 (좌우는 보는 쪽 기준)");
        SoftWallMap a2 = new SoftWallMap();
        a2.run(0, 0, 0, 0, 2, 2);
        hit(a2, 0, 0, 0.62, 1.2, true, SoftWallProfiles.LARGE);
        hit(a2, 0, 0, 1.31, 0.83, true, SoftWallProfiles.PISTOL);
        hit(a2, 0, 0, 1.36, 0.83, true, SoftWallProfiles.PISTOL);
        vs.add(shot(a2, new double[]{0.95, 1.35, -0.45}, new double[]{0.62, 1.2, 0.5}, 38));
        ls.add("근접 사선: .50 구멍 - 앞뒤 면, 사이 공동, 단면(어두운 석고)");
        vs.add(shot(a2, new double[]{1.33, 0.86, -0.32}, new double[]{1.33, 0.83, 0.5}, 30));
        ls.add("근접 정면: 권총 2발(1~2칸)로 뒤가 보이는 작은 구멍");
        write(out, "01_small_holes_front_back.png", sheet("작은 탄흔: 앞/뒤 같은 위치 (SoftWallCore.boxes 그대로)", vs, ls, 2));

        // 2. holes joining
        vs.clear();
        ls.clear();
        SoftWallMap j = new SoftWallMap();
        j.run(0, 0, 0, 0, 2, 2);
        Random rnd = new Random(5);
        int[] stages = {3, 10, 25, 60};
        int fired = 0;
        for (int st : stages) {
            while (fired < st) {
                hit(j, 0, 0, 1.0 + rnd.nextGaussian() * 0.12, 1.1 + rnd.nextGaussian() * 0.12, true, SoftWallProfiles.RIFLE);
                fired++;
            }
            vs.add(shot(j, new double[]{1.0, 1.15, -2.0}, new double[]{1.0, 1.1, 0.5}, 40));
            ls.add("소총 " + st + "발 한 곳에 (블록 경계 x=1 포함): 구멍이 이어져 커짐");
        }
        write(out, "02_holes_joining.png", sheet("구멍 연결: 주변 셀 누적 피해(링)", vs, ls, 2));

        // 3. exposed studs
        vs.clear();
        ls.clear();
        SoftWallMap s = new SoftWallMap();
        s.run(0, 0, 0, 0, 3, 2);
        for (double y = 0.4; y < 1.8; y += 0.18) {
            for (double x = 0.7; x < 2.3; x += 0.2) {
                SoftWallCore.sphere(s, x, y, N0 / 16.0, SoftWallProfiles.MELEE);
            }
        }
        vs.add(shot(s, new double[]{1.5, 1.2, -2.4}, new double[]{1.5, 1.0, 0.5}, 50));
        ls.add("앞면만 근접공격으로 제거: 기둥(8/16 간격)과 뒷면이 보임");
        vs.add(shot(s, new double[]{2.6, 1.3, -1.0}, new double[]{1.5, 1.0, 0.5}, 45));
        ls.add("사선: 기둥의 앞/옆면과 실제 두께, 뒷면 안쪽");
        SoftWallMap s2 = new SoftWallMap();
        s2.run(0, 0, 0, 0, 3, 2);
        for (double y = 0.3; y < 1.8; y += 0.18) {
            for (double x = 0.6; x < 2.4; x += 0.2) {
                SoftWallCore.sphere(s2, x, y, N0 / 16.0, SoftWallProfiles.MELEE);
                SoftWallCore.sphere(s2, x, y, N1 / 16.0, SoftWallProfiles.MELEE);
            }
        }
        for (int i = 0; i < 40; i++) {
            hit(s2, 0, 0, 1.25 + rnd.nextGaussian() * 0.03, 0.9 + rnd.nextGaussian() * 0.25, true, SoftWallProfiles.RIFLE);
        }
        vs.add(shot(s2, new double[]{1.5, 1.2, -2.4}, new double[]{1.5, 1.0, 0.5}, 50));
        ls.add("양면 제거 + 소총 40발이 기둥 하나에: 잘린 기둥, 떠 있는 조각 정리");
        vs.add(shot(s2, new double[]{0.4, 0.4, -1.2}, new double[]{1.3, 0.9, 0.5}, 50));
        ls.add("아래에서: 하단 가로대(바닥판)와 기둥 끝");
        write(out, "03_exposed_studs.png", sheet("드러난 목재 골조", vs, ls, 2));

        // 4. shotgun, sledge, explosion
        vs.clear();
        ls.clear();
        SoftWallMap g = new SoftWallMap();
        g.run(0, 0, 0, 0, 3, 3);
        for (int shell = 0; shell < 3; shell++) {
            for (int p = 0; p < 8; p++) {
                hit(g, 0, 0, 1.3 + shell * 0.25 + rnd.nextGaussian() * 0.09, 1.3 + rnd.nextGaussian() * 0.09, true, SoftWallProfiles.PELLET);
            }
        }
        vs.add(shot(g, new double[]{1.5, 1.5, -4.2}, new double[]{1.5, 1.4, 0.5}, 50));
        ls.add("산탄 3발(펠릿 8개, 펠릿마다 판정): 석고 양면 통과, 기둥에서 멈춤");
        SoftWallMap h = new SoftWallMap();
        h.run(0, 0, 0, 0, 3, 3);
        SoftWallProfiles.sledge(h, 0, 0, 1.5, 1.6, 1);
        vs.add(shot(h, new double[]{1.5, 1.5, -4.2}, new double[]{1.5, 1.4, 0.5}, 50));
        ls.add("슬레지 1회(1.6 높이): 바닥~1.5, 폭 0.75 통로, 안의 기둥 절단");
        SoftWallMap h2 = new SoftWallMap();
        h2.run(0, 0, 0, 0, 3, 3);
        SoftWallProfiles.sledge(h2, 0, 0, 1.5, 2.5, 2);
        vs.add(shot(h2, new double[]{1.5, 1.5, -4.2}, new double[]{1.5, 1.4, 0.5}, 50));
        ls.add("슬레지 1회(2.5 높이, 높이 침): 머리 둘레 구멍만");
        SoftWallMap e = new SoftWallMap();
        e.run(0, 0, 0, 0, 3, 3);
        SoftWallCore.sphere(e, 1.5, 1.2, 0.3, SoftWallProfiles.explosion(3 * 0.25 * 1.6));
        vs.add(shot(e, new double[]{1.5, 1.5, -4.2}, new double[]{1.5, 1.4, 0.5}, 50));
        ls.add("수류탄(벽 여는 몫 1.2) 벽 앞 0.08에서: 폭발 구멍");
        write(out, "04_shotgun_sledge_blast.png", sheet("산탄 / 슬레지 / 폭발: 넓은 국소 파괴", vs, ls, 2));

        // 5. four facings
        vs.clear();
        ls.clear();
        SoftWallMap f = new SoftWallMap();
        f.run(0, 0, 0, 0, 2, 2);      // along x at z 0
        f.run(4, 0, 0, 1, 2, 2);      // along z at x 4
        for (int k = 0; k < 6; k++) {
            double du = 0.4 + k * 0.22, dy = 0.5 + (k % 3) * 0.4;
            hit(f, 0, 0, du, dy, true, SoftWallProfiles.LARGE);
            hit(f, 1, 4, du, dy, k % 2 == 0, SoftWallProfiles.LARGE);
        }
        vs.add(shot(f, new double[]{1.0, 1.1, -2.2}, new double[]{1.0, 1.0, 0.5}, 50));
        ls.add("x 방향 벽, 북쪽(-z)에서");
        vs.add(shot(f, new double[]{1.0, 1.1, 3.2}, new double[]{1.0, 1.0, 0.5}, 50));
        ls.add("x 방향 벽, 남쪽(+z)에서: 같은 구멍");
        vs.add(shot(f, new double[]{2.2, 1.1, 1.0}, new double[]{4.5, 1.0, 1.0}, 50));
        ls.add("z 방향 벽, 서쪽(-x)에서 (같은 u/v로 쏨, 절반은 반대쪽에서)");
        vs.add(shot(f, new double[]{6.8, 1.1, 1.0}, new double[]{4.5, 1.0, 1.0}, 50));
        ls.add("z 방향 벽, 동쪽(+x)에서: 같은 구멍");
        write(out, "05_four_facings.png", sheet("4방향 / 양면 (구멍 패턴은 두 축에서 같은 u, v)", vs, ls, 2));

        // 6. block boundary
        vs.clear();
        ls.clear();
        SoftWallMap bnd = new SoftWallMap();
        bnd.run(0, 0, 0, 0, 2, 2);
        hit(bnd, 0, 0, 1.0, 1.0, true, SoftWallProfiles.LARGE);
        for (int k = 0; k < 14; k++) {
            hit(bnd, 0, 0, 1.0 + rnd.nextGaussian() * 0.06, 0.5 + rnd.nextGaussian() * 0.06, true, SoftWallProfiles.FULL);
        }
        vs.add(shot(bnd, new double[]{1.0, 0.75, -2.2}, new double[]{1.0, 0.75, 0.5}, 45));
        ls.add("블록 경계(x=1, y=1) 위의 .50 한 발 + 경계 위 7.62 14발");
        vs.add(shot(bnd, new double[]{1.0, 0.75, 3.2}, new double[]{1.0, 0.75, 0.5}, 45));
        ls.add("뒤에서: 경계를 넘는 구멍, 파괴 안 되는 줄 없음");
        write(out, "06_block_boundary.png", sheet("블록 경계를 걸친 구멍", vs, ls, 2));

        // 7. reinforced
        vs.clear();
        ls.clear();
        SoftWallMap rf = new SoftWallMap();
        rf.run(0, 0, 0, 0, 2, 3);
        for (long[] w : rf.walls()) {
            Record r = rf.record((int) w[0], (int) w[1], (int) w[2]);
            r.steel = 2;          // steel on the n-high face (the defenders' side)
            r.baseSteel = 2;
        }
        for (int k = 0; k < 40; k++) {
            hit(rf, 0, 0, 0.3 + rnd.nextDouble() * 1.4, 0.3 + rnd.nextDouble() * 2.4, true, SoftWallProfiles.LARGE);
        }
        vs.add(shot(rf, new double[]{1.0, 1.6, -3.6}, new double[]{1.0, 1.4, 0.5}, 50));
        ls.add("강화(+z면 강철 1/16): 공격측에서 .50 40발 → 석고/기둥은 깎이고 강철에서 정지");
        vs.add(shot(rf, new double[]{1.0, 1.6, 4.6}, new double[]{1.0, 1.4, 0.5}, 50));
        ls.add("수비측: 강철 면 온전 (총탄은 강철을 뚫지 못함)");
        write(out, "07_reinforced.png", sheet("강화 시범벽: 같은 형상 + 강철층", vs, ls, 2));

        // 8. corners
        vs.clear();
        ls.clear();
        SoftWallMap c = new SoftWallMap();
        c.run(0, 0, 0, 0, 3, 2);
        c.run(2, 0, 1, 1, 2, 2);
        c.wall(0, 0, 3, 0);
        c.wall(0, 1, 3, 0);
        c.run(1, 0, 3, 0, 1, 2);
        c.run(1, 0, 4, 1, 1, 2);     // a T at (1, 0, 3)
        for (int k = 0; k < 10; k++) {
            hit(c, 0, 0, 2.35 + rnd.nextGaussian() * 0.06, 0.8 + rnd.nextGaussian() * 0.2, true, SoftWallProfiles.RIFLE);
        }
        vs.add(shot(c, new double[]{4.6, 2.4, -2.2}, new double[]{2.0, 0.8, 1.0}, 50));
        ls.add("L 모서리 바깥: 팔(arm)로 닫힌 모서리, 튀어나온 지느러미 없음");
        vs.add(shot(c, new double[]{0.4, 2.3, 2.4}, new double[]{2.0, 0.8, 0.6}, 55));
        ls.add("안쪽 위에서: 모서리 기둥과 팔, T 접합(뒤)");
        write(out, "08_corners.png", sheet("모서리와 T 접합", vs, ls, 2));
        System.out.println("previews written to " + out.getAbsolutePath());
    }

    static void write(File dir, String name, BufferedImage img) throws Exception {
        ImageIO.write(img, "png", new File(dir, name));
    }

    // ---------------------------------------------------------------- vectors

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] norm(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    static int lerp(int[] a, int[] b, double t) {
        return ((int) (a[0] + (b[0] - a[0]) * t) << 16) | ((int) (a[1] + (b[1] - a[1]) * t) << 8) | (int) (a[2] + (b[2] - a[2]) * t);
    }
}
