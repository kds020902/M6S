package com.portvalkyrie.m6s.siege.softwall;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What each round does to walls (2026-11-17, walls2): one classification of a round by its gun id, its ammo id and how
 * many projectiles its gun fires a shot, used by the pilot soft wall (its profile here) and by the old block walls
 * (Breakables.BulletWall turns the same class into wall units). Plain Java, unit-tested with SoftWallCore. Every number
 * is a Minecraft design value for this mod, not a Siege measurement.
 * <p>
 * Energy (pen) is in cells of drywall: a wall's two surfaces straight on cost 1 + 1, a stud straight on 2 cells of wood at
 * 2 = 4, so a pistol (4.5) gets through drywall but not a stud, a rifle (12) through a stud, a shotgun pellet (3) through
 * drywall only; a slanted shot pays for its longer path. Steel stops everything. Damage is on the 8 x 8 zones (a zone
 * 1/8 block, 12 hit points): sCore to the zone it hits and the zones within rCore cells of the hit, sRing to those within
 * rRing (so that rounds near each other open one hole); fDmg to the stud or plate segment it hits (1/4 block, 12).
 * <p>
 * Order of the rules ({@link #of}): a gun with an entry of its own (a gun whose pack shares one ammo id between calibres);
 * a gun firing several projectiles a shot: the ammo's own multi-projectile entry (12 gauge AP or flechettes: a few heavy
 * projectiles, not buckshot; water), else PELLET; a single projectile: the ammo id's entry, else DEFAULT (reported once).
 */
public final class SoftWallProfiles {
    private SoftWallProfiles() {
    }

    /** 2 rounds in the same zone take it (8 + ring) */
    public static final SoftWallCore.Bullet PISTOL = new SoftWallCore.Bullet("pistol", 4.5, 0, 0.6, 8, 3, 3);
    public static final SoftWallCore.Bullet PDW = new SoftWallCore.Bullet("pdw", 7, 0, 0.6, 8, 3, 4);
    public static final SoftWallCore.Bullet MAGNUM = new SoftWallCore.Bullet("magnum", 9, 0.3, 1.2, 12, 4, 5);
    /** one round, one zone (1/8 block) */
    public static final SoftWallCore.Bullet RIFLE = new SoftWallCore.Bullet("rifle", 12, 0, 1.0, 12, 4, 5);
    /** a full-power rifle round (.308, .30-06, 7.62x54R): the zone and a ring that joins its neighbours' holes */
    public static final SoftWallCore.Bullet FULL = new SoftWallCore.Bullet("full_power", 18, 0.8, 1.8, 12, 5, 7);
    /** .338, .408, .50 and up: about 3 x 3 zones, a stud segment cut in one hit */
    public static final SoftWallCore.Bullet LARGE = new SoftWallCore.Bullet("large", 40, 1.6, 2.8, 12, 8, 12);
    /**
     * one pellet of a shell (each pellet is its own bullet in TACZ): its zone and a ring; a pellet that flies through a
     * hole its shell has just opened still chews the hole's edge (edges): a close shell opens one wide hole, a far one
     * scatters cracks and small holes
     */
    public static final SoftWallCore.Bullet PELLET = new SoftWallCore.Bullet("pellet", 3, 0, 2.0, 7, 5, 3, true);
    /** one of a few heavy projectiles a shot (12 gauge AP, flechettes): a zone each, through a stud's worth */
    public static final SoftWallCore.Bullet HEAVY_PELLET = new SoftWallCore.Bullet("heavy_pellet", 8, 0, 1.2, 12, 5, 5, true);
    /** a shotgun's single projectile (the gun fires one: a slug) */
    public static final SoftWallCore.Bullet SLUG = new SoftWallCore.Bullet("slug", 9, 1.5, 2.5, 12, 6, 8);
    /** a water gun (daffas_arsenal): nothing to a wall, stopped by the drywall */
    public static final SoftWallCore.Bullet NONE = new SoftWallCore.Bullet("none", 0.5, 0, 0, 0, 0, 0);
    /** an id the table does not know: an intermediate rifle round (reported once in the log) */
    public static final SoftWallCore.Bullet DEFAULT = RIFLE;

    /**
     * the sledge's opening (SoftWall.sledge, SoftWallCore.opening): ±SLEDGE_HALF along the wall from the head, from the
     * wall's foot up to max(head + SLEDGE_OVER, foot + SLEDGE_TOP), top corners rounded by SLEDGE_CORNER; a hit higher
     * than SLEDGE_LOW above the foot opens a hole round the head instead (좌우 ±SLEDGE_HALF, 상하 ±SLEDGE_HIGH_HALF). Blocks.
     */
    // SLEDGE_TOP: 문턱(1/16) 위에 선 웅크린 몸(1.5)이 지나가도록 1.5 + 1/16 을 구역 경계(1/8)로 올림
    public static final double SLEDGE_HALF = 0.63, SLEDGE_HIGH_HALF = 0.42, SLEDGE_TOP = 1.625, SLEDGE_OVER = 0.15, SLEDGE_CORNER = 0.2, SLEDGE_LOW = 1.8;
    /**
     * The sledge's one hit (walls2, 2026-11-17: one hit is a way through): its head at world (u along the run, y) on the run
     * (axis, nb: the block coordinate across it), on the block at height by. The wall's foot is the lowest block of the
     * same run below it. A hit up to SLEDGE_LOW above the foot opens from the foot (the bottom plate stays: a 1/16 sill) to
     * max(head + SLEDGE_OVER, foot + SLEDGE_TOP), SLEDGE_HALF either side of the head: a crouching body's way through. A hit
     * higher than that opens a hole of the same width round the head. How many blocks were seen to change.
     */
    public static int sledge(SoftWallCore.Cells w, int axis, int nb, double u, double y, int by) {
        int foot = by, bu = (int) Math.floor(u);
        for (int i = 0; i < 64; i++) {
            SoftWallCore.Layout below = w.layout(axis == 0 ? bu : nb, foot - 1, axis == 0 ? nb : bu);
            if (below == null || below.axis != axis) {
                break;
            }
            foot--;
        }
        if (y - foot <= SLEDGE_LOW) {
            return SoftWallCore.opening(w, axis, nb, u - SLEDGE_HALF, u + SLEDGE_HALF, foot, Math.max(y + SLEDGE_OVER, foot + SLEDGE_TOP), SLEDGE_CORNER);
        }
        return SoftWallCore.opening(w, axis, nb, u - SLEDGE_HALF, u + SLEDGE_HALF, y - SLEDGE_HIGH_HALF, y + SLEDGE_HIGH_HALF, SLEDGE_HIGH_HALF * 0.8);
    }

    /** a knife, a fist, a gun's bash: a fist-sized hole in the surface it hits; the stud right behind is nicked */
    public static final SoftWallCore.Area MELEE = new SoftWallCore.Area(2.5, 3.5, 99, 3, 2.4, 4);
    /** the Fuze's exit: a hole through both surfaces at the charge's middle (the studs are left: its cluster is small) */
    public static final SoftWallCore.Area FUZE_EXIT = new SoftWallCore.Area(3.5, 4.0, 99, 3, 0, 0);

    /**
     * An explosion's sphere for a blast of `radius` blocks (Breakables.blast's radius: already the share of the explosion
     * that opens walls): the surfaces within 0.6 of it go (as the old wood within 0.6 of it went whole), a ring 2.5 cells
     * wider is cracked, the frame within 0.45 of it is broken.
     */
    public static SoftWallCore.Area explosion(double radius) {
        double r = radius * 0.6 * SoftWallCore.G;
        return new SoftWallCore.Area(r, r + 2.5, 99, 5, radius * 0.45 * SoftWallCore.G, 99);
    }

    private static final Map<String, SoftWallCore.Bullet> BY_ID = new HashMap<>();
    private static final Map<String, SoftWallCore.Bullet> BY_GUN = new HashMap<>();
    private static final Map<String, SoftWallCore.Bullet> MULTI = new HashMap<>();

    private static void put(Map<String, SoftWallCore.Bullet> m, SoftWallCore.Bullet b, String... ids) {
        for (String id : ids) {
            m.put(id, b);
        }
    }

    // the installed packs' ammo and gun ids (tacz, endlessammo, lradd, elitex, daffas, MS-Mobius) read from the instance on
    // 2026-11-17 (outputs/총기_샷건저격_데이터점검_20261117.json for the shotguns and sniper rifles)
    static {
        put(BY_ID, PISTOL, "tacz:9mm", "tacz:45acp", "tacz:22wmr", "tacz:762x25", "ea:9x18", "ea:9x21", "ea:10mm", "ea:380auto", "ea:32acp",
                "ea:40sw", "ea:357sig", "ea:22lr", "ea:17hmr", "ea:30mauser", "ea:44special", "daffas_arsenal:acp45", "lradd:flintlock_bullet",
                "lradd:nail", "takeo_gunpack:mp40ammo",
                "sfms:30scp");                              // 2026-12-22 스캔: .30 Super Carry 권총탄
        put(BY_ID, PDW, "tacz:57x28", "tacz:46x30", "ea:58x21", "elitex:five_seven_ammo");
        put(BY_ID, MAGNUM, "tacz:357mag", "tacz:50ae", "tacz:500mag", "ea:44magnum", "ea:454casull", "ea:50gi", "daffas_arsenal:500",
                "elitex:trs_bull_ammo");                    // 2026-12-22 스캔: 레이징 불 리볼버
        put(BY_ID, RIFLE, "tacz:556x45", "tacz:545x39", "tacz:762x39", "tacz:300blk", "tacz:58x42", "ea:556x30", "ea:9x39", "ea:300blk",
                "ea:6arc", "ea:792x33", "ea:86blk", "ea:366tkm", "ea:458socom", "ea:50beowulf", "lradd:545x39", "lradd:m993", "sfms:m995",
                "elitex:rifles_ammo",
                "sfms:300ms");                              // 2026-12-22 스캔: .300 소총탄 (ATS-15 계열)
        put(BY_ID, FULL, "tacz:308", "tacz:30_06", "tacz:762x54", "tacz:792x57", "tacz:68x51fury", "tacz:45_70", "ea:65creedmoor", "ea:3030win",
                "ea:338arc", "ea:458hamr", "elitex:dmr_rifles_ammo", "elitex:kar98k_ammo",
                "elitex:sig_fury_ammo",                     // 2026-12-22 스캔: 6.8x51 (MCX 스피어)
                "elitex:sp_ammo");    // shared by elitex's sniper rifles; the .408 Intervention is LARGE by its gun id
        put(BY_ID, LARGE, "tacz:338", "tacz:50bmg", "ea:127x108", "ea:127x55", "ea:145x114", "ea:20x102", "ea:408cheytac", "ea:416barrett",
                "ea:300winmag", "ea:338norma", "ea:458winmag", "ea:950jdj", "sfms:408", "sfms:50arms", "sfms:50ich");
        put(BY_ID, SLUG, "tacz:12g", "ea:10g", "ea:20g", "ea:4g", "ea:410bore");
        put(BY_ID, HEAVY_PELLET, "sfms:12ap", "daffas_arsenal:daffas_flechette");
        put(BY_ID, NONE, "daffas_arsenal:water");
        // several projectiles a shot that are not buckshot
        put(MULTI, HEAVY_PELLET, "sfms:12ap", "daffas_arsenal:daffas_flechette");
        put(MULTI, NONE, "daffas_arsenal:water");
        // guns whose ammo id does not say their calibre (a pack sharing one id), by the gun
        put(BY_GUN, LARGE, "elitex:inter_m200",        // CheyTac Intervention (.408), on elitex:sp_ammo
                "lradd:gauss_rifle",                       // a gauss rifle (lradd:2mm_ec)
                "lradd:nitro_505");                        // a .505 big-game double rifle (lradd:arrow)
        put(BY_GUN, FULL, "elitex:psg1", "elitex:sp_m1903",   // 7.62 NATO and .30-06, on elitex:sp_ammo
                "elitex:m1_garand", "elitex:lee");          // .30-06 and .303, on elitex:rifles_ammo (its assault rifles keep RIFLE)
    }

    // 관통력과 골조 피해는 탄종대로 유지하고, 판재가 뜯기는 범위만 총기별로 조절
    public static SoftWallCore.Bullet wallHit(SoftWallCore.Bullet ammo, String type, String gun) {
        if (ammo == NONE) return ammo;
        if (ammo == PELLET || ammo == HEAVY_PELLET) return spread(ammo, 1.10, 3.0, 12, 4);
        if (ammo == SLUG) return spread(ammo, 3.05, 3.6, 12, 4);
        if ("mg".equals(type) || "lmg".equals(type)) return spread(ammo, 3.05, 3.4, 12, 3);
        if ("sniper".equals(type) || "dmr".equals(type) || "marksman".equals(type)
                || gun != null && switch (gun) {
                    case "tacz:mk14", "tacz:sks_tactical", "tacz:svd", "tacz:m110", "tacz:sr25", "elitex:sassy_dmr", "daffas_arsenal:hk417" -> true;
                    default -> false;
                }) return spread(ammo, 0.7, 3.3, 12, 6);
        if ("smg".equals(type) || "pistol".equals(type) || ammo == PISTOL || ammo == PDW) {
            boolean smg = "smg".equals(type);
            return spread(ammo, 0, smg ? 2.8 : 2.6, smg ? 8 : 6, 2);
        }
        if (ammo == LARGE) return spread(ammo, 3.05, 3.4, 12, 3);
        return spread(ammo, 0, 2.95, 12, 3);      // 탄이 조금 흩어져도 5~6발에 근접 한 대 크기
    }

    private static SoftWallCore.Bullet spread(SoftWallCore.Bullet b, double core, double ring, int direct, int edge) {
        return new SoftWallCore.Bullet(b.name, b.pen, core, ring, direct, edge, b.fDmg, true);
    }

    private static String low(String s) {
        return s == null ? null : s.toLowerCase(Locale.ROOT);
    }

    /**
     * The profile of one round (class comment for the order). known[0] false when nothing in the tables matched (the
     * caller logs it once). The damage number is not read.
     */
    public static SoftWallCore.Bullet of(String gunId, String ammoId, int pellets, boolean[] known) {
        SoftWallCore.Bullet b = gunId == null ? null : BY_GUN.get(low(gunId));
        if (b == null && pellets > 1) {
            b = ammoId == null ? null : MULTI.get(low(ammoId));
            if (b == null) {
                b = PELLET;
            }
        }
        if (b == null && ammoId != null) {
            b = BY_ID.get(low(ammoId));
        }
        if (known != null) {
            known[0] = b != null;
        }
        return b == null ? DEFAULT : b;
    }

    /** the same without a gun id (the tests, and a round whose gun is not known) */
    public static SoftWallCore.Bullet of(String ammoId, int pellets, boolean[] known) {
        return of(null, ammoId, pellets, known);
    }
}
