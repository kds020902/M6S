package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallProfiles;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * walls2 (2026-11-17) previews of the pilot soft wall, drawn from the game's own boxes (SoftWallPreview's rasteriser):
 * the same shots of the shotguns and sniper rifles on the same wall, compiled once against the 16 x 16 core backed up
 * before walls2 ("before") and once against the live 8 x 8 one ("after") by tools/softwall/run_walls2_preview.py, which
 * puts each pair side by side. Only API both cores have is used (SoftWallMap, SoftWallTest.straight, the profiles both
 * had). The numbers of each shot (front and back area opened, stud length cut) go to stats_[label].txt.
 * Args: output directory, label.
 */
public final class Walls2Preview {
    /** {name, pellets (1: one round), the profile's name, spread (blocks, sigma) up close} */
    static final Object[][] GUNS = {
            {"tacz:m870 (12g x9)", 9, "pellet", 0.04},
            {"tacz:m1014 (12g x8)", 8, "pellet", 0.04},
            {"tacz:spas_12 (12g x8)", 8, "pellet", 0.04},
            {"tacz:m870 at ~10 m", 9, "pellet", 0.15},
            {"tacz:ai_awp (.338)", 1, "large", 0.0},
            {"tacz:m107 (.50)", 1, "large", 0.0},
            {"tacz:m95 (.50)", 1, "large", 0.0},
            {"tacz:kar98 (7.92, full power)", 1, "full", 0.0},
    };

    static SoftWallCore.Bullet profile(String name) {
        return switch (name) {
            case "pellet" -> SoftWallProfiles.PELLET;
            case "large" -> SoftWallProfiles.LARGE;
            default -> SoftWallProfiles.FULL;
        };
    }

    /** cells (1/16 x 1/16) of a surface gone over the wall, and stud cells (1/16 high) cut */
    static int[] count(SoftWallMap m) {
        int front = 0, back = 0, stud = 0;
        for (long[] w : m.walls()) {
            int x = (int) w[0], y = (int) w[1], z = (int) w[2];
            SoftWallCore.Layout L = m.layout(x, y, z);
            SoftWallCore.Record r = m.record(x, y, z);
            for (int v = 0; v < 16; v++) {
                for (int u = L.u0(0); u < L.u1(0); u++) {
                    front += r.surfHp(0, 0, u, v) <= 0 ? 1 : 0;
                    back += r.surfHp(0, 1, u, v) <= 0 ? 1 : 0;
                }
                for (int s = 0; s < 4; s++) {
                    stud += L.stud(0, s) >= 0 && v >= L.studV0() && v < L.studV1() && r.studHp(0, s, v) <= 0 ? 1 : 0;
                }
            }
        }
        return new int[]{front, back, stud};
    }

    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        String label = args[1];
        out.mkdirs();
        try (PrintWriter stats = new PrintWriter(new File(out, "stats_" + label + ".txt"), "UTF-8")) {
            List<SoftWallPreview.View> vs = new ArrayList<>();
            List<String> ls = new ArrayList<>();
            for (Object[] g : GUNS) {
                for (int spot = 0; spot < 2; spot++) {          // between the studs, then on a stud (u 1 + 4/16)
                    SoftWallMap m = new SoftWallMap();
                    m.run(0, 0, 0, 0, 3, 2);
                    Random rnd = new Random(7);
                    int pellets = (Integer) g[1];
                    double spread = (Double) g[3], u = (spot == 0 ? 1.5 : 1 + 4.0 / 16) + (pellets == 1 ? 0.03 : 0), y = 1.25 + (pellets == 1 ? 0.02 : 0);
                    boolean stopped = false;
                    for (int i = 0; i < pellets; i++) {
                        SoftWallMap.Result res = SoftWallTest.straight(m, 0, 0, u + rnd.nextGaussian() * spread, y + rnd.nextGaussian() * spread, true,
                                profile((String) g[2]));
                        stopped |= res.stopped;
                    }
                    int[] c = count(m);
                    stats.printf("%s | %s | %s: front %.4f, back %.4f block^2 opened, stud cut %.3f block, a projectile stopped in the wall: %s%n", label, g[0],
                            spot == 0 ? "between studs" : "on a stud", c[0] / 256.0, c[1] / 256.0, c[2] / 16.0, stopped);
                    if (spot == 0 || pellets == 1) {
                        vs.add(SoftWallPreview.shot(m, new double[]{u + 0.35, y + 0.15, -1.6}, new double[]{u, y, 0.5}, 42));
                        ls.add(label + " " + g[0] + (spot == 0 ? " (스터드 사이)" : " (스터드 정면)") + String.format(": 앞 %.3f 뒤 %.3f 블록², 스터드 %.2f",
                                c[0] / 256.0, c[1] / 256.0, c[2] / 16.0));
                    }
                }
            }
            SoftWallPreview.write(out, "pilot_guns_" + label + ".png", SoftWallPreview.sheet("시범 벽 총기 구멍: " + label, vs, ls, 3));
        }
        System.out.println("walls2 previews (" + label + ") written to " + out.getAbsolutePath());
    }
}
