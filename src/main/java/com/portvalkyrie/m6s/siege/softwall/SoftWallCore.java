package com.portvalkyrie.m6s.siege.softwall;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The pilot soft wall's one geometry (2026-11-17, PILOT ONLY: m6s:pilot_drywall). Everything that asks where the wall
 * is reads it from here: the drawn model (client/SoftWallRenderer), the collision and outline shapes, the bullet trace
 * and its damage, explosions, the sledge and melee, a charge's support and seat, the Fuze's exit and the reinforcement's
 * steel layer. Plain Java, no Minecraft class: tools/softwall compiles this file with javac alone for the unit test, the
 * timings and the previews.
 * <p>
 * <b>Units and local coordinates.</b> The geometry is on a grid of G = 16 cells a block on every axis (the thickness, the
 * studs, the trace). A panel's local coordinates are u (along the wall), v (up) and n (through it). A wall running along
 * x has (u, v, n) = (x, y, z); one running along z has (z, y, x), the same swap both ways. u is a WORLD axis, the same on
 * both faces: a hole at one world spot has the same index on the front and on the back, so the two faces can never be
 * mirrored against each other.
 * <p>
 * <b>Destruction resolution (walls2, 2026-11-17).</b> What can break off is coarser than the geometry: each surface is
 * Z x Z = 8 x 8 ZONES a block (a zone is ZS = 2 cells, 1/8 block, square), each with its own hit points and crack stage;
 * each stud is SEG = 4 segments a block (4 cells, 1/4 block, high), each plate 4 segments long. A hit takes hit points off
 * the zones and segments it reaches; a zone or segment goes only when its hit points run out, and only then do the
 * shapes change (Record.shapeVersion). The bullet trace stays exact on the 1/16 geometry: zones only decide what falls
 * out. A future cutting tool (a Maverick torch, not built) would work through {@link #hitZoneAt} along its stroke.
 * <p>
 * <b>Thickness.</b> T = 4/16 block, centred in its cell (n 6..10): front surface 1/16 (n 6..7), a 2/16 cavity with the
 * wooden frame in it (n 7..9), back surface 1/16 (n 9..10). The reinforcement adds a 1/16 steel layer on the outer face of
 * the side it was put up from (n 5..6 or 10..11). Design values for Minecraft, not a Siege measurement. The wall keeps its
 * grid cell; each room beside it gains (1 - T) / 2 = 6/16 of floor along the wall.
 * <p>
 * <b>Frame.</b> Studs W = 2/16 wide filling the cavity, at u 3..5 and 11..13 of EVERY cell (8/16 apart, unbroken from
 * block to block). A free end (no wall beside it along u) has an end stud flush with it (a door jamb), a bottom plate
 * (v 0..1) where no wall of the same run is below and a top plate (v 15..16) where none is above. A corner or T: the
 * neighbour across n that runs the other way gets an ARM (a short panel of the same build from this wall's face to the
 * cell edge, along the other axis), and this wall's end that has no wall beyond it is trimmed to the arm's far face with
 * its end stud as the corner post. Every panel edge (u0, u1) is on the zone grid.
 * <p>
 * <b>What holds (anchoring, wallres 2026-11-25, the user's rule).</b> After every change ({@link #settle}) the frame is
 * walked from its ANCHORS: a bottom plate segment resting on a solid block below the wall, a top plate segment under a
 * solid block above it, any piece of a block whose steel is still there (the reinforcement holds its wall), and any piece
 * of a wall block past the walk's bound. A stud or plate segment stays only while it reaches an anchor through intact
 * stud and plate segments (stud to stud, stud to its plate, plate to plate across a block edge, a stud on the same stud of
 * the block below or above, a corner's or T's arm to the wall it belongs to and to the wall it meets); drywall does NOT
 * hold the frame up. A zone of drywall stays only while it lies on an anchored stud or plate segment, or joins one that
 * does through more drywall (across zone and block edges, round a corner into its arm). Everything else goes in the same
 * tick as the damage that cut it. An ARM goes with the wall it reached when that wall is gone. Only the blocks joined to
 * the ones that changed are walked, nearest first, at most {@link #regionBudget} of them: never the whole wall.
 * <p>
 * <b>Damage record.</b> One per wall block (its block entity). Intact parts allocate nothing (null arrays).
 * {@link #pack} / {@link #unpack} are the saved and sent form (schema 2); the 16 x 16 cell record of schema 1 is migrated
 * on load without mending anything (a zone with any cell gone is gone).
 */
public final class SoftWallCore {
    private SoftWallCore() {
    }

    public static final int G = 16, CELLS = G * G;
    /** zones a block along each axis of a surface, cells a zone, zones a surface */
    public static final int Z = 8, ZS = G / Z, ZONES = Z * Z;
    /** stud segments a block (cells each), plate segments a block (cells each) */
    public static final int SEG = 4, SEGC = G / SEG, PSEG = 4, PSEGC = G / PSEG;
    /** thickness, surface, stud width, steel (cells of 1/16) */
    public static final int T = 4, S = 1, W = 2, ST = 1;
    public static final int N0 = (G - T) / 2, N1 = N0 + T, CAV0 = N0 + S, CAV1 = N1 - S;
    public static final int SURF_HP = 12, STUD_HP = 12, PLATE_HP = 12;
    /** a bullet's energy spent per cell (1/16 block) of path: drywall, wood; steel stops every bullet */
    public static final double RES_SURF = 1.0, RES_WOOD = 2.0;
    public static final int MAT_SURF = 0, MAT_STUD = 1, MAT_PLATE = 2, MAT_STEEL = 3;
    /** panel 0 the wall itself, 1 its arm on the n-low side, 2 its arm on the n-high side */
    public static final int PANELS = 3, SLOTS = 4;
    /** the packed record's format (8 x 8 zones); SCHEMA_CELLS the 16 x 16 one before it (migrated) */
    public static final int SCHEMA = 2, SCHEMA_CELLS = 1;
    /** what a change touched (Record.commit): hit points only, a crack stage moved (drawn), something went (shapes) */
    public static final int CH_HP = 1, CH_LOOK = 2, CH_SHAPE = 4;

    /** a zone's crack stage: 0 whole, 1..3 cracked (3 nearly through); a gone zone is not drawn at all */
    public static int stage(int hp, int max) {
        if (hp >= max || hp <= 0) {
            return 0;
        }
        return hp * 3 > max * 2 ? 1 : hp * 3 > max ? 2 : 3;
    }

    // ---------------------------------------------------------------- layout: what this block's wall is made of

    public static final class Layout {
        /** 0: the wall runs along x (its faces look north and south); 1: along z */
        public final int axis;
        /** a wall goes on at -u / +u; a wall running the other way meets it at -n / +n (an arm); the same run below / above */
        public final boolean lo, hi, armLo, armHi, down, up;

        public Layout(int axis, boolean lo, boolean hi, boolean armLo, boolean armHi, boolean down, boolean up) {
            this.axis = axis;
            this.lo = lo;
            this.hi = hi;
            this.armLo = armLo;
            this.armHi = armHi;
            this.down = down;
            this.up = up;
        }

        /**
         * From the six neighbours: n[i] is the neighbour's axis when it is a pilot wall, else -1, in the order -u, +u, -n,
         * +n, below, above. One rule for every block, so the two blocks of a corner always agree.
         */
        public static Layout of(int axis, int[] n) {
            return new Layout(axis, n[0] >= 0, n[1] >= 0, n[2] >= 0 && n[2] != axis, n[3] >= 0 && n[3] != axis,
                    n[4] == axis, n[5] == axis);
        }

        public boolean has(int p) {
            return p == 0 || p == 1 && armLo || p == 2 && armHi;
        }

        public int panelAxis(int p) {
            return p == 0 ? axis : 1 - axis;
        }

        /** the panel's extent along its own u (an arm's u is this wall's n); always on the zone grid */
        public int u0(int p) {
            if (p == 1) {
                return 0;
            }
            if (p == 2) {
                return N1;
            }
            return (armLo || armHi) && !lo ? N0 : 0;
        }

        public int u1(int p) {
            if (p == 1) {
                return N0;
            }
            if (p == 2) {
                return G;
            }
            return (armLo || armHi) && !hi ? N1 : G;
        }

        public int studV0() {
            return down ? 0 : 1;
        }

        public int studV1() {
            return up ? G : G - 1;
        }

        /** stud slot s of panel p (0, 1: the regular ones at u 3 and 11; 2, 3: the end studs): its u start, -1 if none */
        public int stud(int p, int s) {
            int a = u0(p), b = u1(p);
            boolean endLo = p == 0 && !lo, endHi = p == 0 && !hi;
            if (s == 2) {
                return endLo ? a : -1;
            }
            if (s == 3) {
                return endHi ? b - W : -1;
            }
            int us = s == 0 ? 3 : 11;
            if (us < a || us + W > b || endLo && us < a + W || endHi && us + W > b - W) {
                return -1;
            }
            return us;
        }

        /** plate k (0 bottom, 1 top) is there */
        public boolean plate(int k) {
            return k == 0 ? !down : !up;
        }

        /** a small number that is the same for the same layout (for caches) */
        public int key() {
            return axis | (lo ? 2 : 0) | (hi ? 4 : 0) | (armLo ? 8 : 0) | (armHi ? 16 : 0) | (down ? 32 : 0) | (up ? 64 : 0);
        }
    }

    // ---------------------------------------------------------------- the damage record

    public static final class Record {
        /** per panel: [layer * ZONES + zv * Z + zu] hit points of each surface zone; null: whole */
        public final byte[][] surf = new byte[PANELS][];
        /** per panel: [slot * SEG + segment] hit points of each stud segment; null: whole */
        public final byte[][] stud = new byte[PANELS][];
        /** per panel: [k * PSEG + segment] hit points of each plate segment; null: whole */
        public final byte[][] plate = new byte[PANELS][];
        /** the steel layer now: 0 none, 1 on the n-low face, 2 on the n-high face; base: as the map put it (a round's reset) */
        public int steel, baseSteel;
        /** steel cells a hard breach took (bit v * 16 + u); null: none */
        public long[] steelGone;
        /** bumped on every change (saved, and the clients' copies follow it) */
        public int version;
        /** bumped when something went: the shapes (collision, outline, the closed shapes small things meet) follow it */
        public int shapeVersion;
        /** bumped when something went or a crack stage moved: the drawn boxes and cracks follow it */
        public int lookVersion;
        /** what changed since the last commit (CH_*) */
        private int pending;

        public int zoneHp(int p, int layer, int zu, int zv) {
            byte[] a = surf[p];
            return a == null ? SURF_HP : a[layer * ZONES + zv * Z + zu];
        }

        /** the zone a cell (u, v) is in */
        public int surfHp(int p, int layer, int u, int v) {
            return zoneHp(p, layer, u / ZS, v / ZS);
        }

        public int studSegHp(int p, int s, int seg) {
            byte[] a = stud[p];
            return a == null ? STUD_HP : a[s * SEG + seg];
        }

        /** the segment cell v of the stud is in */
        public int studHp(int p, int s, int v) {
            return studSegHp(p, s, v / SEGC);
        }

        public int plateSegHp(int p, int k, int seg) {
            byte[] a = plate[p];
            return a == null ? PLATE_HP : a[k * PSEG + seg];
        }

        public int plateHp(int p, int k, int u) {
            return plateSegHp(p, k, u / PSEGC);
        }

        public boolean steelAt(int u, int v) {
            int i = v * G + u;
            return steel != 0 && (steelGone == null || (steelGone[i >> 6] & (1L << (i & 63))) == 0);
        }

        private byte[] surfW(int p) {
            if (surf[p] == null) {
                surf[p] = new byte[2 * ZONES];
                Arrays.fill(surf[p], (byte) SURF_HP);
            }
            return surf[p];
        }

        private byte[] studW(int p) {
            if (stud[p] == null) {
                stud[p] = new byte[SLOTS * SEG];
                Arrays.fill(stud[p], (byte) STUD_HP);
            }
            return stud[p];
        }

        private byte[] plateW(int p) {
            if (plate[p] == null) {
                plate[p] = new byte[2 * PSEG];
                Arrays.fill(plate[p], (byte) PLATE_HP);
            }
            return plate[p];
        }

        /** zone (zu, zv) of a surface loses dmg; true if it changed anything (pending: hit points, a stage, its going) */
        public boolean hitZone(int p, int layer, int zu, int zv, int dmg) {
            if (dmg <= 0 || zu < 0 || zu >= Z || zv < 0 || zv >= Z || zoneHp(p, layer, zu, zv) <= 0) {
                return false;
            }
            byte[] a = surfW(p);
            int i = layer * ZONES + zv * Z + zu, was = a[i], now = Math.max(0, was - dmg);
            a[i] = (byte) now;
            pending |= CH_HP | (now == 0 ? CH_LOOK | CH_SHAPE : stage(now, SURF_HP) != stage(was, SURF_HP) ? CH_LOOK : 0);
            return true;
        }

        /** the zone the cell (u, v) is in loses dmg */
        public boolean hitSurf(int p, int layer, int u, int v, int dmg) {
            return hitZone(p, layer, u / ZS, v / ZS, dmg);
        }

        public boolean hitStudSeg(int p, int s, int seg, int dmg) {
            if (dmg <= 0 || seg < 0 || seg >= SEG || studSegHp(p, s, seg) <= 0) {
                return false;
            }
            byte[] a = studW(p);
            int now = Math.max(0, a[s * SEG + seg] - dmg);
            a[s * SEG + seg] = (byte) now;
            pending |= CH_HP | (now == 0 ? CH_LOOK | CH_SHAPE : 0);
            return true;
        }

        /** the segment cell v of the stud is in */
        public boolean hitStud(int p, int s, int v, int dmg) {
            return v >= 0 && v < G && hitStudSeg(p, s, v / SEGC, dmg);
        }

        public boolean hitPlateSeg(int p, int k, int seg, int dmg) {
            if (dmg <= 0 || seg < 0 || seg >= PSEG || plateSegHp(p, k, seg) <= 0) {
                return false;
            }
            byte[] a = plateW(p);
            int now = Math.max(0, a[k * PSEG + seg] - dmg);
            a[k * PSEG + seg] = (byte) now;
            pending |= CH_HP | (now == 0 ? CH_LOOK | CH_SHAPE : 0);
            return true;
        }

        public boolean hitPlate(int p, int k, int u, int dmg) {
            return u >= 0 && u < G && hitPlateSeg(p, k, u / PSEGC, dmg);
        }

        public void takeSteel(int u, int v) {
            if (steel == 0) {
                return;
            }
            if (steelGone == null) {
                steelGone = new long[CELLS / 64];
            }
            int i = v * G + u;
            if ((steelGone[i >> 6] & (1L << (i & 63))) == 0) {
                steelGone[i >> 6] |= 1L << (i & 63);
                pending |= CH_HP | CH_LOOK | CH_SHAPE;
            }
        }

        /**
         * Steel that has no cell left is no steel (wallres, 2026-11-25): steel 0 again, so the block is no longer
         * "reinforced" anywhere (the support pass, the sledge, blasts, the reinforced wall's run on its neighbours, a new
         * reinforcement). Before, a hard breach left steel 1/2 with every cell taken, and the hole kept counting as steel.
         * True if it changed.
         */
        public boolean dropSteelIfGone() {
            if (steel == 0 || steelGone == null) {
                return false;
            }
            for (long l : steelGone) {
                if (l != -1L) {
                    return false;
                }
            }
            steel = 0;
            steelGone = null;
            pending |= CH_HP | CH_LOOK | CH_SHAPE;
            return true;
        }

        /** something went since the last commit (only then can anything else lose its hold) */
        public boolean went() {
            return (pending & CH_SHAPE) != 0;
        }

        /** the changes since the last commit become versions; returns what changed (CH_*), 0 nothing */
        public int commit() {
            int m = pending;
            pending = 0;
            if (m != 0) {
                version++;
                if ((m & (CH_LOOK | CH_SHAPE)) != 0) {
                    lookVersion++;
                }
                if ((m & CH_SHAPE) != 0) {
                    shapeVersion++;
                }
            }
            return m;
        }

        /** a change made from outside (the steel put up, a record put back): every version moves on */
        public void bumpAll() {
            pending = 0;
            version++;
            lookVersion++;
            shapeVersion++;
        }

        /** whole again (a round's reset): the damage and the steel a round put up go, the map's own steel stays */
        public void reset() {
            Arrays.fill(surf, null);
            Arrays.fill(stud, null);
            Arrays.fill(plate, null);
            steel = baseSteel;
            steelGone = null;
            bumpAll();
        }

        public boolean damaged() {
            for (int p = 0; p < PANELS; p++) {
                if (surf[p] != null || stud[p] != null || plate[p] != null) {
                    return true;
                }
            }
            return steelGone != null || steel != baseSteel;
        }

    }

    /** nothing of panel 0 is left (its surfaces, studs, plates and steel all gone): the wall in this block is no more */
    public static boolean empty(Layout L, Record r) {
        if (r.surf[0] == null || r.steel != 0 && (r.steelGone == null || anySteel(L, r))) {
            return false;
        }
        int z0 = L.u0(0) / ZS, z1 = L.u1(0) / ZS;
        for (int layer = 0; layer < 2; layer++) {
            for (int zv = 0; zv < Z; zv++) {
                for (int zu = z0; zu < z1; zu++) {
                    if (r.zoneHp(0, layer, zu, zv) > 0) {
                        return false;
                    }
                }
            }
        }
        for (int s = 0; s < SLOTS; s++) {
            if (L.stud(0, s) < 0) {
                continue;
            }
            for (int g = L.studV0() / SEGC; g < segEnd(L); g++) {
                if (r.studSegHp(0, s, g) > 0) {
                    return false;
                }
            }
        }
        for (int k = 0; k < 2; k++) {
            if (!L.plate(k)) {
                continue;
            }
            for (int g = L.u0(0) / PSEGC; g < (L.u1(0) + PSEGC - 1) / PSEGC; g++) {
                if (r.plateSegHp(0, k, g) > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean anySteel(Layout L, Record r) {
        for (int v = 0; v < G; v++) {
            for (int u = L.u0(0); u < L.u1(0); u++) {
                if (r.steelAt(u, v)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** one past the last stud segment of this layout */
    static int segEnd(Layout L) {
        return (L.studV1() + SEGC - 1) / SEGC;
    }

    // ---------------------------------------------------------------- packed form (saved, sent)

    public static final int PANEL_BYTES = 2 * ZONES / 2 + SLOTS * SEG / 2 + 2 * PSEG / 2;
    /** the 16 x 16 record's panel (schema 1): two surfaces of 256 cells, 4 studs of 16 segments, 2 plates of 16 */
    static final int PANEL_BYTES_CELLS = CELLS + SLOTS * G / 2 + G;

    /**
     * [schema, steel, baseSteel, flags] then 32 bytes of the steel taken when flags bit 3, then for each panel with flags
     * bit p: its two surfaces' zones (64 bytes, two zones a byte), its stud segments (8) and its plate segments (4).
     */
    public static byte[] pack(Record r) {
        int flags = 0, size = 4;
        for (int p = 0; p < PANELS; p++) {
            if (r.surf[p] != null || r.stud[p] != null || r.plate[p] != null) {
                flags |= 1 << p;
                size += PANEL_BYTES;
            }
        }
        if (r.steelGone != null) {
            flags |= 8;
            size += 32;
        }
        byte[] b = new byte[size];
        b[0] = SCHEMA;
        b[1] = (byte) r.steel;
        b[2] = (byte) r.baseSteel;
        b[3] = (byte) flags;
        int at = 4;
        if (r.steelGone != null) {
            for (long l : r.steelGone) {
                for (int i = 0; i < 8; i++) {
                    b[at++] = (byte) (l >>> (8 * i));
                }
            }
        }
        for (int p = 0; p < PANELS; p++) {
            if ((flags & (1 << p)) == 0) {
                continue;
            }
            for (int i = 0; i < 2 * ZONES; i += 2) {
                b[at++] = (byte) (zone(r, p, i) | zone(r, p, i + 1) << 4);
            }
            for (int i = 0; i < SLOTS * SEG; i += 2) {
                b[at++] = (byte) (r.studSegHp(p, i / SEG, i % SEG) | r.studSegHp(p, (i + 1) / SEG, (i + 1) % SEG) << 4);
            }
            for (int i = 0; i < 2 * PSEG; i += 2) {
                b[at++] = (byte) (r.plateSegHp(p, i / PSEG, i % PSEG) | r.plateSegHp(p, (i + 1) / PSEG, (i + 1) % PSEG) << 4);
            }
        }
        return b;
    }

    private static int zone(Record r, int p, int i) {
        return r.zoneHp(p, i / ZONES, i % Z, (i % ZONES) / Z);
    }

    /**
     * null when it is not a record of this schema or its length is wrong (the caller keeps the wall whole and says so).
     * A record of the 16 x 16 schema is migrated: see {@link #migrateCells}.
     */
    public static Record unpack(byte[] b) {
        if (b == null || b.length < 4) {
            return null;
        }
        if (b[0] == SCHEMA_CELLS) {
            return migrateCells(b);
        }
        if (b[0] != SCHEMA) {
            return null;
        }
        int flags = b[3] & 0xff, size = 4 + ((flags & 8) != 0 ? 32 : 0);
        for (int p = 0; p < PANELS; p++) {
            size += (flags & (1 << p)) != 0 ? PANEL_BYTES : 0;
        }
        if (b.length != size || b[1] < 0 || b[1] > 2 || b[2] < 0 || b[2] > 2) {
            return null;
        }
        Record r = new Record();
        r.steel = b[1];
        r.baseSteel = b[2];
        int at = steelIn(b, flags, r);
        for (int p = 0; p < PANELS; p++) {
            if ((flags & (1 << p)) == 0) {
                continue;
            }
            byte[] s = new byte[2 * ZONES], st = new byte[SLOTS * SEG], pl = new byte[2 * PSEG];
            at = nibbles(b, at, s, SURF_HP);
            at = nibbles(b, at, st, STUD_HP);
            at = nibbles(b, at, pl, PLATE_HP);
            r.surf[p] = s;
            r.stud[p] = st;
            r.plate[p] = pl;
        }
        loadedSteel(r);
        return r;
    }

    /** a record saved before wallres with its steel all taken (a hard breach) still said steel 1/2: unreinforced, as clear leaves it now */
    private static void loadedSteel(Record r) {
        if (r.dropSteelIfGone()) {
            r.pending = 0;
        }
    }

    private static int steelIn(byte[] b, int flags, Record r) {
        int at = 4;
        if ((flags & 8) != 0) {
            r.steelGone = new long[CELLS / 64];
            for (int k = 0; k < r.steelGone.length; k++) {
                long l = 0;
                for (int i = 0; i < 8; i++) {
                    l |= (b[at++] & 0xffL) << (8 * i);
                }
                r.steelGone[k] = l;
            }
        }
        return at;
    }

    private static int nibbles(byte[] b, int at, byte[] out, int max) {
        for (int i = 0; i < out.length; i += 2) {
            out[i] = (byte) Math.min(max, b[at] & 15);
            out[i + 1] = (byte) Math.min(max, (b[at++] >> 4) & 15);
        }
        return at;
    }

    /**
     * A record saved in the 16 x 16 cell schema (1), as zones, never mending anything: a zone with any of its 4 cells
     * gone is gone, else it keeps the share of hit points its weakest cell had (6 -> 12); a stud or plate segment with any
     * of its 4 old segments gone is gone, else the weakest one's hit points. The steel is as it was. null if malformed.
     */
    public static Record migrateCells(byte[] b) {
        int flags = b[3] & 0xff, size = 4 + ((flags & 8) != 0 ? 32 : 0);
        for (int p = 0; p < PANELS; p++) {
            size += (flags & (1 << p)) != 0 ? PANEL_BYTES_CELLS : 0;
        }
        if (b.length != size || b[1] < 0 || b[1] > 2 || b[2] < 0 || b[2] > 2) {
            return null;
        }
        Record r = new Record();
        r.steel = b[1];
        r.baseSteel = b[2];
        int at = steelIn(b, flags, r);
        for (int p = 0; p < PANELS; p++) {
            if ((flags & (1 << p)) == 0) {
                continue;
            }
            byte[] cells = new byte[2 * CELLS], segs = new byte[SLOTS * G], plates = new byte[2 * G];
            at = nibbles(b, at, cells, 6);
            at = nibbles(b, at, segs, STUD_HP);
            at = nibbles(b, at, plates, PLATE_HP);
            byte[] s = new byte[2 * ZONES], st = new byte[SLOTS * SEG], pl = new byte[2 * PSEG];
            for (int layer = 0; layer < 2; layer++) {
                for (int zv = 0; zv < Z; zv++) {
                    for (int zu = 0; zu < Z; zu++) {
                        int min = 6;
                        for (int dv = 0; dv < ZS; dv++) {
                            for (int du = 0; du < ZS; du++) {
                                min = Math.min(min, cells[layer * CELLS + (zv * ZS + dv) * G + zu * ZS + du]);
                            }
                        }
                        s[layer * ZONES + zv * Z + zu] = (byte) (min <= 0 ? 0 : Math.max(1, Math.round(min * SURF_HP / 6f)));
                    }
                }
            }
            for (int k = 0; k < SLOTS; k++) {
                for (int g = 0; g < SEG; g++) {
                    int min = STUD_HP;
                    for (int i = 0; i < SEGC; i++) {
                        min = Math.min(min, segs[k * G + g * SEGC + i]);
                    }
                    st[k * SEG + g] = (byte) Math.max(0, min);
                }
            }
            for (int k = 0; k < 2; k++) {
                for (int g = 0; g < PSEG; g++) {
                    int min = PLATE_HP;
                    for (int i = 0; i < PSEGC; i++) {
                        min = Math.min(min, plates[k * G + g * PSEGC + i]);
                    }
                    pl[k * PSEG + g] = (byte) Math.max(0, min);
                }
            }
            r.surf[p] = s;
            r.stud[p] = st;
            r.plate[p] = pl;
        }
        loadedSteel(r);
        return r;
    }

    // ---------------------------------------------------------------- 블랙 미러가 서 있는 동안 떠 두는 기록

    /** 블랙 미러가 들어가기 직전의 기록을 떠 둠: [그 벽의 라운드 에포크 4바이트] + pack(r) */
    public static byte[] snapshot(Record r, int epoch) {
        byte[] p = pack(r), b = new byte[4 + p.length];
        for (int i = 0; i < 4; i++) {
            b[i] = (byte) (epoch >>> (8 * (3 - i)));
        }
        System.arraycopy(p, 0, b, 4, p.length);
        return b;
    }

    /**
     * 떠 둔 기록을 벽에 다시 넣을 기록으로: 같은 라운드면 그대로(구멍·강철 포함), 지난 라운드 것이면 온전한 벽(맵의 강철만 남음),
     * 없거나 읽을 수 없으면 온전한 벽. null을 돌려주지 않음.
     */
    public static Record fromSnapshot(byte[] b, int epoch) {
        Record r = b == null || b.length < 8 ? null : unpack(Arrays.copyOfRange(b, 4, b.length));
        if (r == null) {
            return new Record();
        }
        int was = (b[0] & 0xff) << 24 | (b[1] & 0xff) << 16 | (b[2] & 0xff) << 8 | (b[3] & 0xff);
        if (was != epoch && r.damaged()) {
            r.reset();
        }
        return r;
    }

    /** 떠 둔 기록을 뜬 그대로 읽음 (라운드는 따지지 않음): 거울이 서 있는 동안 그 칸에 남아 있는 벽. 없거나 읽을 수 없으면 온전한 벽 */
    public static Record kept(byte[] b) {
        Record r = b == null || b.length < 8 ? null : unpack(Arrays.copyOfRange(b, 4, b.length));
        return r == null ? new Record() : r;
    }

    /** 창 자리를 빼고 남은 상자 한 조각: 좌표는 블록 단위(칸 안 0..1), src는 잘리기 전 상자(boxes가 준 것) */
    public static final class Piece {
        public final double x0, y0, z0, x1, y1, z1;
        public final int[] src;

        Piece(double[] lo, double[] hi, int[] src) {
            x0 = lo[0];
            y0 = lo[1];
            z0 = lo[2];
            x1 = hi[0];
            y1 = hi[1];
            z1 = hi[2];
            this.src = src;
        }

        /** 이 면이 창을 내면서 새로 생긴 자른 면인지 (원래 상자의 면이 아님). axis 0 x, 1 y, 2 z */
        public boolean cutFace(int axis, boolean positive) {
            double at = axis == 0 ? (positive ? x1 : x0) : axis == 1 ? (positive ? y1 : y0) : (positive ? z1 : z0);
            return Math.abs(at - src[positive ? axis + 3 : axis] / (double) G) > 1e-9;
        }
    }

    /**
     * boxes(칸 단위, 1/16)에서 hole(블록 단위: x0 y0 z0 x1 y1 z1)을 뺀 조각들. 창에 닿지 않는 상자는 그대로 한 조각,
     * 닿는 상자는 축마다 창 바깥쪽 토막을 떼어 최대 6조각. 두께가 없는 조각은 내지 않는다. hole이 null이면 전부 그대로.
     */
    public static List<Piece> cut(List<int[]> boxes, double[] hole) {
        List<Piece> out = new ArrayList<>();
        final double e = 1e-6;
        for (int[] b : boxes) {
            double[] lo = {b[BX0] / (double) G, b[BY0] / (double) G, b[BZ0] / (double) G};
            double[] hi = {b[BX1] / (double) G, b[BY1] / (double) G, b[BZ1] / (double) G};
            boolean apart = hole == null;
            for (int a = 0; a < 3 && !apart; a++) {
                apart = hole[a] >= hi[a] - e || hole[a + 3] <= lo[a] + e;
            }
            if (apart) {
                out.add(new Piece(lo, hi, b));
                continue;
            }
            for (int a = 0; a < 3; a++) {      // 축마다 창 바깥 두 토막을 떼고, 남은 가운데만 다음 축으로 넘김
                if (hole[a] > lo[a] + e) {
                    double[] h = hi.clone();
                    h[a] = hole[a];
                    out.add(new Piece(lo, h, b));
                    lo[a] = hole[a];
                }
                if (hole[a + 3] < hi[a] - e) {
                    double[] l = lo.clone();
                    l[a] = hole[a + 3];
                    out.add(new Piece(l, hi, b));
                    hi[a] = hole[a + 3];
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- coordinates

    /** block cells (x, y, z) to a panel's (u, v, n) of axis a, and back (the same swap) */
    public static double[] panel(int a, double x, double y, double z) {
        return a == 0 ? new double[]{x, y, z} : new double[]{z, y, x};
    }

    /** a panel axis index (0 u, 1 v, 2 n) as a block axis (0 x, 1 y, 2 z) */
    public static int blockAxis(int a, int idx) {
        if (idx == 1) {
            return 1;
        }
        return (idx == 0) == (a == 0) ? 0 : 2;
    }

    /** the n (blocks, in the cell) of the outer face on side 0 (n-low) or 1 (n-high): the steel's face where it is on that side */
    public static double faceN(Record r, int side) {
        return (side == 0 ? N0 - (r.steel == 1 ? ST : 0) : N1 + (r.steel == 2 ? ST : 0)) / (double) G;
    }

    /** from one outer face to the other (blocks) */
    public static double thickness(Record r) {
        return faceN(r, 1) - faceN(r, 0);
    }

    // ---------------------------------------------------------------- the trace (exact, on the 1/16 geometry)

    /** one stretch of one material on a segment, in the order met */
    public static final class Contact implements Comparable<Contact> {
        public int panel, mat, layer, slot;
        /** the cell it went in by (surfaces, steel), the stud cell (v) or the plate cell (u) */
        public int cu, cv;
        /** segment parameters (0 at from, 1 at to) of where it goes in and comes out; length inside (cells of 1/16) */
        public double t0, t1, len;
        /** the block face it went in by: axis 0 x, 1 y, 2 z, and its outward sign */
        public int faceAxis, faceSign;
        /** where it went in, in the panel's (u, v, n) cells */
        public double pu, pv;

        @Override
        public int compareTo(Contact o) {
            return Double.compare(t0, o.t0);
        }

        /** what it hit (the zone, the stud or plate segment), for not counting one twice across a tick boundary */
        public long key() {
            int a = mat == MAT_SURF ? cu / ZS : mat == MAT_PLATE ? cu / PSEGC : mat == MAT_STEEL ? cu : 0;
            int b = mat == MAT_SURF ? cv / ZS : mat == MAT_STUD ? cv / SEGC : mat == MAT_STEEL ? cv : 0;
            return ((long) panel << 40) | ((long) mat << 36) | ((long) layer << 32) | ((long) slot << 28) | ((long) a << 8) | b;
        }
    }

    private interface Present {
        boolean at(int cu, int cv);
    }

    /** the segment's stretch inside the box lo..hi (panel cells): {t0, t1, entry axis (-1 started inside)} or null */
    static double[] rayBox(double[] p, double[] d, double[] lo, double[] hi) {
        double t0 = 0, t1 = 1;
        int ax = -1;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-12) {
                if (p[i] < lo[i] || p[i] > hi[i]) {
                    return null;
                }
                continue;
            }
            double a = (lo[i] - p[i]) / d[i], b = (hi[i] - p[i]) / d[i];
            if (a > b) {
                double x = a;
                a = b;
                b = x;
            }
            if (a > t0) {
                t0 = a;
                ax = i;
            }
            if (b < t1) {
                t1 = b;
            }
        }
        return t1 - t0 > 1e-9 ? new double[]{t0, t1, ax} : null;
    }

    /**
     * The segment through box lo..hi walked cell by cell on the (u, v) grid, a contact for each unbroken run of cells that
     * are there (present). A run that starts on the box's own face goes in by that face; one that starts beside a missing
     * cell goes in by the side of the hole it meets.
     */
    private static void walk(List<Contact> out, int p, int a, int mat, int layer, int slot, double[] P, double[] D, double dl,
                             double[] lo, double[] hi, Present present) {
        double[] h = rayBox(P, D, lo, hi);
        if (h == null) {
            return;
        }
        double ta = h[0], tb = h[1];
        int entry = (int) h[2];
        double tm = ta + Math.min(1e-7, (tb - ta) * 0.5);
        int iu0 = (int) Math.round(lo[0]), iu1 = (int) Math.round(hi[0]) - 1, iv0 = (int) Math.round(lo[1]), iv1 = (int) Math.round(hi[1]) - 1;
        int cu = clamp((int) Math.floor(P[0] + D[0] * tm), iu0, iu1), cv = clamp((int) Math.floor(P[1] + D[1] * tm), iv0, iv1);
        int su = D[0] > 1e-12 ? 1 : D[0] < -1e-12 ? -1 : 0, sv = D[1] > 1e-12 ? 1 : D[1] < -1e-12 ? -1 : 0;
        double tu = su == 0 ? Double.POSITIVE_INFINITY : ((su > 0 ? cu + 1 : cu) - P[0]) / D[0];
        double tv = sv == 0 ? Double.POSITIVE_INFINITY : ((sv > 0 ? cv + 1 : cv) - P[1]) / D[1];
        double dtu = su == 0 ? Double.POSITIVE_INFINITY : 1 / Math.abs(D[0]), dtv = sv == 0 ? Double.POSITIVE_INFINITY : 1 / Math.abs(D[1]);
        Contact run = null;
        double c0 = ta;
        for (int guard = 0; guard < 4 * G; guard++) {
            double c1 = Math.min(Math.min(tu, tv), tb);
            if (c1 > c0 + 1e-12) {
                if (present.at(cu, cv)) {
                    if (run == null) {
                        run = new Contact();
                        run.panel = p;
                        run.mat = mat;
                        run.layer = layer;
                        run.slot = slot;
                        run.cu = cu;
                        run.cv = cv;
                        run.t0 = c0;
                        int idx = entry < 0 ? 2 : entry;
                        run.faceAxis = blockAxis(a, idx);
                        run.faceSign = D[idx] > 0 ? -1 : 1;
                        run.pu = P[0] + D[0] * c0;
                        run.pv = P[1] + D[1] * c0;
                        out.add(run);
                    }
                    run.t1 = c1;
                    run.len = (run.t1 - run.t0) * dl;
                } else {
                    run = null;
                }
            }
            if (c1 >= tb) {
                break;
            }
            if (tu < tv) {
                cu += su;
                c0 = tu;
                tu += dtu;
                entry = 0;
            } else {
                cv += sv;
                c0 = tv;
                tv += dtv;
                entry = 1;
            }
            if (cu < iu0 || cu > iu1 || cv < iv0 || cv > iv1) {
                break;
            }
        }
    }

    private static int clamp(int x, int lo, int hi) {
        return Math.max(lo, Math.min(hi, x));
    }

    /**
     * Every material the segment from -> to (block-local, blocks; it may run outside the block) meets in this block, in
     * order, on the wall as it is now (the caller applies its damage afterwards, so a bullet never opens its own way).
     */
    public static List<Contact> trace(Layout L, Record r, double[] from, double[] to) {
        List<Contact> out = new ArrayList<>();
        for (int p = 0; p < PANELS; p++) {
            if (!L.has(p)) {
                continue;
            }
            final int pp = p;
            int a = L.panelAxis(p);
            double[] P = panel(a, from[0] * G, from[1] * G, from[2] * G), Q = panel(a, to[0] * G, to[1] * G, to[2] * G);
            double[] D = {Q[0] - P[0], Q[1] - P[1], Q[2] - P[2]};
            double dl = Math.sqrt(D[0] * D[0] + D[1] * D[1] + D[2] * D[2]);
            if (dl < 1e-9) {
                continue;
            }
            int u0 = L.u0(p), u1 = L.u1(p);
            for (int layer = 0; layer < 2; layer++) {
                final int ly = layer;
                int nA = layer == 0 ? N0 : N1 - S;
                walk(out, p, a, MAT_SURF, layer, 0, P, D, dl, new double[]{u0, 0, nA}, new double[]{u1, G, nA + S},
                        (cu, cv) -> r.surfHp(pp, ly, cu, cv) > 0);
            }
            if (p == 0 && r.steel != 0) {
                int nA = r.steel == 1 ? N0 - ST : N1;
                walk(out, p, a, MAT_STEEL, 0, 0, P, D, dl, new double[]{u0, 0, nA}, new double[]{u1, G, nA + ST}, r::steelAt);
            }
            for (int s = 0; s < SLOTS; s++) {
                int us = L.stud(p, s);
                if (us >= 0) {
                    final int ss = s;
                    walk(out, p, a, MAT_STUD, 0, s, P, D, dl, new double[]{us, L.studV0(), CAV0}, new double[]{us + W, L.studV1(), CAV1},
                            (cu, cv) -> r.studHp(pp, ss, cv) > 0);
                }
            }
            for (int k = 0; k < 2; k++) {
                if (L.plate(k)) {
                    final int kk = k;
                    int v0 = k == 0 ? 0 : G - 1;
                    walk(out, p, a, MAT_PLATE, 0, k, P, D, dl, new double[]{u0, v0, CAV0}, new double[]{u1, v0 + 1, CAV1},
                            (cu, cv) -> r.plateHp(pp, kk, cu) > 0);
                }
            }
        }
        Collections.sort(out);
        return out;
    }

    /** what a bullet's energy does on the contacts of one block: the ones it reaches, and where it stops if it does */
    public static final class Shot {
        public final List<Contact> hits = new ArrayList<>();
        /** the segment it was shot on (block-local, blocks) */
        public double[] from, to;
        public boolean stopped;
        public Contact stopIn;
        /** where it stops (segment parameter), the energy left, and how far into the material it stopped in it got (0..1) */
        public double stopT = 1, energy, stopFrac;
    }

    public static double resistance(int mat) {
        return mat == MAT_SURF ? RES_SURF : mat == MAT_STEEL ? Double.POSITIVE_INFINITY : RES_WOOD;
    }

    /**
     * A bullet with `energy` through this block (no damage here: see {@link #applyBullet}). Each material it reaches costs
     * its resistance times the path inside it; it stops inside the one it cannot pay for (on steel's face at once).
     */
    public static Shot shoot(Layout L, Record r, double[] from, double[] to, double energy) {
        Shot s = new Shot();
        s.energy = energy;
        s.from = from;
        s.to = to;
        for (Contact c : trace(L, r, from, to)) {
            s.hits.add(c);
            double cost = c.len * resistance(c.mat);
            if (s.energy < cost - 1e-9) {
                s.stopped = true;
                s.stopIn = c;
                s.stopFrac = c.mat == MAT_STEEL || cost <= 0 ? 0 : Math.max(0, s.energy) / cost;
                s.stopT = c.t0 + (c.t1 - c.t0) * s.stopFrac;
                s.energy = 0;
                break;
            }
            s.energy -= cost;
        }
        return s;
    }

    // ---------------------------------------------------------------- the world: blocks of wall side by side

    /** the blocks round a hit, for the damage that crosses block boundaries (the game's level, or a test's map) */
    public interface Cells {
        /** null when the block is not a pilot wall */
        Layout layout(int x, int y, int z);

        /** the wall block's record (never null for a wall) */
        Record record(int x, int y, int z);

        /** its record changed in a way that is seen (something went, a crack stage moved): saved and sent */
        void changed(int x, int y, int z);

        /** another block there that would hold a charge (a plain wall beside the pilot) */
        boolean solid(int x, int y, int z);

        /** only its hit points changed (nothing drawn moves): saved, not sent */
        default void saved(int x, int y, int z) {
        }

        /** the block's layout for what holds what (settle): every pilot wall, even one this view leaves out of the damage (steel) */
        default Layout structure(int x, int y, int z) {
            return layout(x, y, z);
        }
    }

    /** the blocks one event touched, in order (one settle, one commit and one notice each at the end of the event) */
    public static final class Batch {
        final Map<Long, int[]> blocks = new LinkedHashMap<>();

        public void add(int x, int y, int z) {
            blocks.putIfAbsent(key(x, y, z), new int[]{x, y, z});
        }

        public int size() {
            return blocks.size();
        }
    }

    static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFF);
    }

    /**
     * The end of an event: what holds on nothing round the blocks it touched falls ({@link #settle}), then each touched
     * block's changes become its versions and the world is told once (changed: seen; saved: hit points only). How many
     * blocks were seen to change.
     */
    public static int finish(Cells w, Batch b) {
        if (b.blocks.isEmpty()) {
            return 0;
        }
        settle(w, b);
        return commit(w, b);
    }

    /** each block of the batch: its changes become its versions, the world told once (changed: seen; saved: hit points only) */
    static int commit(Cells w, Batch b) {
        int seen = 0;
        for (int[] p : b.blocks.values()) {
            Layout L = w.layout(p[0], p[1], p[2]);
            if (L == null) {
                continue;
            }
            int m = w.record(p[0], p[1], p[2]).commit();
            if ((m & (CH_LOOK | CH_SHAPE)) != 0) {
                w.changed(p[0], p[1], p[2]);
                seen++;
            } else if (m != 0) {
                w.saved(p[0], p[1], p[2]);
            }
        }
        return seen;
    }

    /** a sphere's damage: zones within rCore of its centre lose sCore, within rRing sRing (surfaces up to nMax off it); frame segments within rFrame fDmg (cells) */
    public static final class Area {
        public final double rCore, rRing, rFrame, nMax;
        public final int sCore, sRing, fDmg;

        public Area(double rCore, double rRing, int sCore, int sRing, double rFrame, int fDmg) {
            this(rCore, rRing, sCore, sRing, rFrame, fDmg, Math.max(rCore, rRing));
        }

        public Area(double rCore, double rRing, int sCore, int sRing, double rFrame, int fDmg, double nMax) {
            this.rCore = rCore;
            this.rRing = Math.max(rCore, rRing);
            this.sCore = sCore;
            this.sRing = sRing;
            this.rFrame = rFrame;
            this.fDmg = fDmg;
            this.nMax = nMax;
        }
    }

    /** the sphere round world point (cx, cy, cz) (blocks) over every wall block it reaches; how many blocks were seen to change */
    public static int sphere(Cells w, double cx, double cy, double cz, Area A) {
        Batch b = new Batch();
        sphereInto(w, b, cx, cy, cz, A);
        return finish(w, b);
    }

    static void sphereInto(Cells w, Batch batch, double cx, double cy, double cz, Area A) {
        double R = (Math.max(A.rRing, A.rFrame) + ZS) / G + 1e-6;
        for (int bx = (int) Math.floor(cx - R); bx <= (int) Math.floor(cx + R); bx++) {
            for (int by = (int) Math.floor(cy - R); by <= (int) Math.floor(cy + R); by++) {
                for (int bz = (int) Math.floor(cz - R); bz <= (int) Math.floor(cz + R); bz++) {
                    Layout L = w.layout(bx, by, bz);
                    if (L == null) {
                        continue;
                    }
                    if (sphereBlock(L, w.record(bx, by, bz), (cx - bx) * G, (cy - by) * G, (cz - bz) * G, A)) {
                        batch.add(bx, by, bz);
                    }
                }
            }
        }
    }

    /** how near (cells) a mark on the wall (TACZ's bullet hole) must be to what is left of the block to stay: 0.1 block, as TACZ's own test */
    public static final double DECAL_REACH = 0.1 * G;

    /** a mark at (x, y, z) (block cells) still lies on something of these boxes (SoftWall.decalGone, mixin/BulletHoleMixin) */
    public static boolean decalHeld(List<int[]> boxes, double x, double y, double z) {
        for (int[] b : boxes) {
            if (gap(x, b[BX0], b[BX1]) <= DECAL_REACH && gap(y, b[BY0], b[BY1]) <= DECAL_REACH && gap(z, b[BZ0], b[BZ1]) <= DECAL_REACH) {
                return true;
            }
        }
        return false;
    }

    /** distance (cells) from x to the span [a, b] (0 inside it) */
    public static double gap(double x, double a, double b) {
        return x < a ? a - x : x > b ? x - b : 0;
    }

    /** what the sphere changed in this block (any hit points); x, y, z in block cells */
    static boolean sphereBlock(Layout L, Record r, double x, double y, double z, Area A) {
        boolean any = false;
        double rc2 = A.rCore * A.rCore, rr2 = A.rRing * A.rRing, rf2 = A.rFrame * A.rFrame;
        for (int p = 0; p < PANELS; p++) {
            if (!L.has(p)) {
                continue;
            }
            double[] c = panel(L.panelAxis(p), x, y, z);
            int z0 = L.u0(p) / ZS, z1 = L.u1(p) / ZS;
            for (int layer = 0; layer < 2; layer++) {
                double dn = c[2] - (layer == 0 ? N0 + 0.5 : N1 - 0.5);
                if (Math.abs(dn) > A.nMax || Math.abs(dn) > A.rRing) {
                    continue;
                }
                int za = Math.max(z0, (int) Math.floor((c[0] - A.rRing) / ZS)), zb = Math.min(z1 - 1, (int) Math.floor((c[0] + A.rRing) / ZS));
                int va = Math.max(0, (int) Math.floor((c[1] - A.rRing) / ZS)), vb = Math.min(Z - 1, (int) Math.floor((c[1] + A.rRing) / ZS));
                for (int zv = va; zv <= vb; zv++) {
                    for (int zu = za; zu <= zb; zu++) {
                        double du = gap(c[0], zu * ZS, zu * ZS + ZS), dv = gap(c[1], zv * ZS, zv * ZS + ZS), d2 = du * du + dv * dv + dn * dn;
                        if (d2 <= rc2) {
                            any |= r.hitZone(p, layer, zu, zv, A.sCore);
                        } else if (d2 <= rr2) {
                            any |= r.hitZone(p, layer, zu, zv, A.sRing);
                        }
                    }
                }
            }
            if (A.fDmg <= 0) {
                continue;
            }
            double dn = gap(c[2], CAV0, CAV1);
            if (dn > A.rFrame) {
                continue;
            }
            for (int s = 0; s < SLOTS; s++) {
                int us = L.stud(p, s);
                if (us < 0) {
                    continue;
                }
                double du = gap(c[0], us, us + W);
                for (int g = L.studV0() / SEGC; g < segEnd(L); g++) {
                    double dv = gap(c[1], Math.max(L.studV0(), g * SEGC), Math.min(L.studV1(), g * SEGC + SEGC));
                    if (du * du + dv * dv + dn * dn <= rf2) {
                        any |= r.hitStudSeg(p, s, g, A.fDmg);
                    }
                }
            }
            for (int k = 0; k < 2; k++) {
                if (!L.plate(k)) {
                    continue;
                }
                double dv = gap(c[1], k == 0 ? 0 : G - 1, k == 0 ? 1 : G);
                for (int g = L.u0(p) / PSEGC; g < (L.u1(p) + PSEGC - 1) / PSEGC; g++) {
                    double du = gap(c[0], Math.max(L.u0(p), g * PSEGC), Math.min(L.u1(p), g * PSEGC + PSEGC));
                    if (du * du + dv * dv + dn * dn <= rf2) {
                        any |= r.hitPlateSeg(p, k, g, A.fDmg);
                    }
                }
            }
        }
        return any;
    }

    /** a bullet's profile as the core needs it (SoftWallProfiles has the table) */
    public static final class Bullet {
        public final String name;
        /** energy (cells of drywall it gets through), the zones round where it goes in (cells from it; the zone it hits is always in rCore) */
        public final double pen, rCore, rRing;
        /** hit points: the zones in rCore, in rRing; the stud or plate segment it hits */
        public final int sCore, sRing, fDmg;
        /** passing through a hole, it still takes sRing off the zones within rRing of where it crossed each surface (a shell's pellets chew the hole's edge) */
        public final boolean edges;

        public Bullet(String name, double pen, double rCore, double rRing, int sCore, int sRing, int fDmg) {
            this(name, pen, rCore, rRing, sCore, sRing, fDmg, false);
        }

        public Bullet(String name, double pen, double rCore, double rRing, int sCore, int sRing, int fDmg, boolean edges) {
            this.name = name;
            this.edges = edges;
            this.pen = pen;
            this.rCore = Math.max(0, rCore);
            this.rRing = Math.max(this.rCore, rRing);
            this.sCore = sCore;
            this.sRing = sRing;
            this.fDmg = fDmg;
        }
    }

    /**
     * A bullet's damage for the contacts it reached in block (bx, by, bz) (shoot's hits): a surface takes the bullet's
     * zones round where it went in, on that surface only (and over the block boundary when the hit is near one); a stud or
     * plate the segment it hit; steel nothing. The surface a bullet stops in is damaged only when it got half way through
     * it (less is a dent); a stud or plate it stops in takes its damage all the same. skipFirst: the first contact was
     * already damaged last tick. Settled and committed once at the end (one notice a block, however many contacts).
     */
    public static void applyBullet(Cells w, int bx, int by, int bz, Shot shot, Bullet b, boolean skipFirst) {
        Layout L = w.layout(bx, by, bz);
        if (L == null) {
            return;
        }
        Record r = w.record(bx, by, bz);
        Batch batch = new Batch();
        Area hole = new Area(b.rCore, b.rRing, b.sCore, b.sRing, 0, 0, 0.6);
        for (int i = 0; i < shot.hits.size(); i++) {
            Contact c = shot.hits.get(i);
            if (i == 0 && skipFirst || shot.stopped && c == shot.stopIn && c.mat == MAT_SURF && shot.stopFrac < 0.5) {
                continue;
            }
            switch (c.mat) {
                case MAT_SURF -> {
                    int a = L.panelAxis(c.panel);
                    double n = c.layer == 0 ? N0 + 0.5 : N1 - 0.5;
                    double[] bl = panel(a, c.pu, c.pv, n);     // (the swap is its own inverse)
                    sphereInto(w, batch, bx + bl[0] / G, by + bl[1] / G, bz + bl[2] / G, hole);
                }
                case MAT_STUD -> {
                    if (r.hitStudSeg(c.panel, c.slot, c.cv / SEGC, b.fDmg)) {
                        batch.add(bx, by, bz);
                    }
                }
                case MAT_PLATE -> {
                    if (r.hitPlateSeg(c.panel, c.slot, c.cu / PSEGC, b.fDmg)) {
                        batch.add(bx, by, bz);
                    }
                }
                default -> {
                }
            }
        }
        if (b.edges && shot.from != null && b.sRing > 0) {      // through a hole in a surface of the wall: the hole's edge
            edges(w, batch, bx, by, bz, L, shot, new Area(0, b.rRing, 0, b.sRing, 0, 0, 0.6));
        }
        finish(w, batch);
    }

    /** where the shot crossed each surface of panel 0 through a hole (no contact with that surface), the ring round it */
    private static void edges(Cells w, Batch batch, int bx, int by, int bz, Layout L, Shot shot, Area ring) {
        double[] P = panel(L.axis, shot.from[0] * G, shot.from[1] * G, shot.from[2] * G), Q = panel(L.axis, shot.to[0] * G, shot.to[1] * G, shot.to[2] * G);
        for (int layer = 0; layer < 2; layer++) {
            final int ly = layer;
            if (shot.hits.stream().anyMatch(c -> c.panel == 0 && c.mat == MAT_SURF && c.layer == ly)) {
                continue;
            }
            double n = layer == 0 ? N0 + 0.5 : N1 - 0.5, dn = Q[2] - P[2];
            if (Math.abs(dn) < 1e-9) {
                continue;
            }
            double t = (n - P[2]) / dn;
            if (t < 0 || t > 1 || shot.stopped && t > shot.stopT) {
                continue;
            }
            double u = P[0] + (Q[0] - P[0]) * t, v = P[1] + (Q[1] - P[1]) * t;
            if (u < L.u0(0) || u > L.u1(0) || v < 0 || v > G) {
                continue;
            }
            double[] bl = panel(L.axis, u, v, n);
            sphereInto(w, batch, bx + bl[0] / G, by + bl[1] / G, bz + bl[2] / G, ring);
        }
    }

    /**
     * The sledge on a wall run (axis, nb: the block coordinate across it): a rectangle along the run from ua to ub (world,
     * blocks) and up from ya to yb, its top corners rounded by `corner`, goes through both surfaces of every block of the
     * run it covers; every stud segment reaching into the opening is cut. The plates stay (the bottom one is the sill).
     * Zones go when their middle is inside; studs when their wood overlaps the zones taken. Blocks with steel are passed
     * (the caller rings off them). How many blocks were seen to change.
     */
    public static int opening(Cells w, int axis, int nb, double ua, double ub, double ya, double yb, double corner) {
        Batch batch = new Batch();
        double cu = (ua + ub) / 2, half = (ub - ua) / 2;
        for (int bu = (int) Math.floor(ua); bu <= (int) Math.floor(ub - 1e-9); bu++) {
            for (int by = (int) Math.floor(ya); by <= (int) Math.floor(yb - 1e-9); by++) {
                int x = axis == 0 ? bu : nb, z = axis == 0 ? nb : bu;
                Layout L = w.layout(x, by, z);
                if (L == null || L.axis != axis) {
                    continue;
                }
                Record r = w.record(x, by, z);
                if (r.steel != 0) {
                    continue;
                }
                int z0 = L.u0(0) / ZS, z1 = L.u1(0) / ZS;
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;       // the cells (u) taken in this block, for the studs
                for (int zv = 0; zv < Z; zv++) {
                    for (int zu = z0; zu < z1; zu++) {
                        double mu = bu + (zu * ZS + ZS / 2.0) / G, mv = by + (zv * ZS + ZS / 2.0) / G;
                        if (!inside(mu, mv, ua, ub, ya, yb, cu, half, corner)) {
                            continue;
                        }
                        r.hitZone(0, 0, zu, zv, 99);
                        r.hitZone(0, 1, zu, zv, 99);
                        lo = Math.min(lo, zu * ZS);
                        hi = Math.max(hi, zu * ZS + ZS);
                    }
                }
                if (lo < hi) {
                    for (int s = 0; s < SLOTS; s++) {
                        int us = L.stud(0, s);
                        if (us < 0 || us + W <= lo || us >= hi) {
                            continue;
                        }
                        for (int g = L.studV0() / SEGC; g < segEnd(L); g++) {
                            double g0 = by + Math.max(L.studV0(), g * SEGC) / (double) G, g1 = by + Math.min(L.studV1(), g * SEGC + SEGC) / (double) G;
                            if (g1 > ya + 1e-9 && g0 < yb - 1e-9) {
                                r.hitStudSeg(0, s, g, 99);
                            }
                        }
                    }
                    batch.add(x, by, z);
                }
            }
        }
        return finish(w, batch);
    }

    private static boolean inside(double u, double v, double ua, double ub, double ya, double yb, double cu, double half, double corner) {
        if (u < ua || u > ub || v < ya || v > yb) {
            return false;
        }
        double ox = Math.abs(u - cu) - (half - corner), oy = v - (yb - corner);
        return ox <= 0 || oy <= 0 || ox * ox + oy * oy <= corner * corner;
    }

    /**
     * 브리칭 차지·하드 브리칭용 비격자 개구부.
     * - steel=false(접착 폭약): 둥근 직사각 코어(석고·골조 제거) + 외곽 rim 거친 금/파편, 강철벽은 통과 못 함.
     * - steel=true(써마이트): 철판은 프레임 크기대로 칼같이 절단, 석고는 폭압으로 조금 더 넓게 뜯어냄.
     */
    public static int breachOpening(Cells w, int axis, int nb, double ua, double ub, double ya, double yb,
                                    double corner, boolean steel, double rim, int footY) {
        Batch batch = new Batch();
        double cu = (ua + ub) / 2, half = (ub - ua) / 2;
        double pad = steel ? 0.25 : 0.0;
        double dua = ua - pad, dub = ub + pad, dya = ya - (steel && ya > footY ? 0.125 : 0.0), dyb = yb + pad;
        double dHalf = (dub - dua) / 2;
        double oua = dua - rim, oub = dub + rim, oya = dya - rim, oyb = dyb + rim;
        for (int bu = (int) Math.floor(oua); bu <= (int) Math.floor(oub - 1e-9); bu++) {
            for (int by = (int) Math.floor(oya); by <= (int) Math.floor(oyb - 1e-9); by++) {
                int x = axis == 0 ? bu : nb, z = axis == 0 ? nb : bu;
                Layout L = w.layout(x, by, z);
                if (L == null || L.axis != axis) {
                    continue;
                }
                Record r = w.record(x, by, z);
                if (!steel && r.steel != 0) {
                    continue;
                }
                boolean touched = false;
                // 하드 브리칭: 철판을 프레임 직사각 영역만큼 16x16 정밀 절단
                if (steel && r.steel != 0) {
                    double sCorner = Math.min(corner, 0.12);
                    for (int v = 0; v < G; v++) {
                        for (int u = L.u0(0); u < L.u1(0); u++) {
                            double mu = bu + (u + 0.5) / G, mv = by + (v + 0.5) / G;
                            if (inside(mu, mv, ua, ub, ya, yb, cu, half, sCorner) && r.steelAt(u, v)) {
                                r.takeSteel(u, v);
                                touched = true;
                            }
                        }
                    }
                    touched |= r.dropSteelIfGone();
                }
                int z0 = L.u0(0) / ZS, z1 = L.u1(0) / ZS;
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                for (int zv = 0; zv < Z; zv++) {
                    for (int zu = z0; zu < z1; zu++) {
                        double mu = bu + (zu * ZS + ZS / 2.0) / G, mv = by + (zv * ZS + ZS / 2.0) / G;
                        boolean inCore = inside(mu, mv, dua, dub, dya, dyb, cu, dHalf, corner);
                        if (inCore) {
                            touched |= r.hitZone(0, 0, zu, zv, 99);
                            touched |= r.hitZone(0, 1, zu, zv, 99);
                            lo = Math.min(lo, zu * ZS);
                            hi = Math.max(hi, zu * ZS + ZS);
                        } else if (rim > 0 && inside(mu, mv, oua, oub, oya, oyb, cu, dHalf + rim, corner + rim)) {
                            // 외곽 테두리: 결정론적 해시로 거친 파손 + 금 처리
                            int h = (bu * 73856093) ^ (by * 19349663) ^ (zu * 83492791) ^ (zv * 297121507);
                            boolean chip = (h & 3) == 0 && inside(mu, mv, dua - rim * 0.5, dub + rim * 0.5, dya - rim * 0.5, dyb + rim * 0.5, cu, dHalf + rim * 0.5, corner + rim * 0.5);
                            int dmg = chip ? 99 : 5;
                            touched |= r.hitZone(0, 0, zu, zv, dmg);
                            touched |= r.hitZone(0, 1, zu, zv, dmg);
                        }
                    }
                }
                if (lo < hi) {
                    for (int s = 0; s < SLOTS; s++) {
                        int us = L.stud(0, s);
                        if (us < 0 || us + W <= lo || us >= hi) {
                            continue;
                        }
                        for (int g = L.studV0() / SEGC; g < segEnd(L); g++) {
                            double g0 = by + Math.max(L.studV0(), g * SEGC) / (double) G, g1 = by + Math.min(L.studV1(), g * SEGC + SEGC) / (double) G;
                            if (g1 > dya + 1e-9 && g0 < dyb - 1e-9) {
                                touched |= r.hitStudSeg(0, s, g, 99);
                            }
                        }
                    }
                    // 바닥 문턱(footY의 하단 플레이트)만 유지하고 개구부 내부 상·하단 가로대 제거
                    for (int k = 0; k < 2; k++) {
                        if (!L.plate(k) || (k == 0 && by == footY)) {
                            continue;
                        }
                        double py = by + (k == 0 ? 0.5 / G : 1.0 - 0.5 / G);
                        if (py < dya || py > dyb) {
                            continue;
                        }
                        for (int g = L.u0(0) / PSEGC; g < (L.u1(0) + PSEGC - 1) / PSEGC; g++) {
                            int g0 = g * PSEGC, g1 = g0 + PSEGC;
                            if (g1 > lo && g0 < hi) {
                                touched |= r.hitPlateSeg(0, k, g, 99);
                            }
                        }
                    }
                }
                if (touched) {
                    batch.add(x, by, z);
                }
            }
        }
        return finish(w, batch);
    }

    /**
     * Everything of the wall in this block goes (a breach charge's box); the steel too when steel is true. Every part
     * goes, the ones this layout does not show too (wallres: a stud slot or plate the layout hides now would otherwise
     * stand there whole the moment a neighbour changes the layout). Steel that is all gone leaves the block unreinforced
     * (steel 0: it settles, is hit and drawn as a wall without steel again). Not committed: see
     * {@link #clear(Cells, int, int, int, boolean)}.
     */
    public static boolean clear(Layout L, Record r, boolean steel) {
        boolean any = false;
        for (int p = 0; p < PANELS; p++) {
            any |= clearPanel(L, r, p);
        }
        if (steel && r.steel != 0) {
            for (int i = 0; i < CELLS; i++) {
                any |= r.steelAt(i % G, i / G);
                r.takeSteel(i % G, i / G);
            }
            any |= r.dropSteelIfGone();
        }
        return any;
    }

    /** the same on a block of the world: cleared, what it held settled round it, committed and told; true if anything went */
    public static boolean clear(Cells w, int x, int y, int z, boolean steel) {
        Layout L = w.layout(x, y, z);
        if (L == null || !clear(L, w.record(x, y, z), steel)) {
            return false;
        }
        Batch b = new Batch();
        b.add(x, y, z);
        finish(w, b);
        return true;
    }

    /** every zone, stud slot and plate of panel p, shown by this layout or not (a cleared panel stays cleared whatever its neighbours do later) */
    private static boolean clearPanel(Layout L, Record r, int p) {
        boolean any = false;
        for (int layer = 0; layer < 2; layer++) {
            for (int zv = 0; zv < Z; zv++) {
                for (int zu = 0; zu < Z; zu++) {
                    any |= r.hitZone(p, layer, zu, zv, 99);
                }
            }
        }
        for (int s = 0; s < SLOTS; s++) {
            for (int g = 0; g < SEG; g++) {
                any |= r.hitStudSeg(p, s, g, 99);
            }
        }
        for (int k = 0; k < 2; k++) {
            for (int g = 0; g < PSEG; g++) {
                any |= r.hitPlateSeg(p, k, g, 99);
            }
        }
        return any;
    }

    // ---------------------------------------------------------------- what holds (settle: the anchoring pass)

    /** the most wall blocks one settle walks: 24 and 12 more for each block the event touched, never more than 256 */
    public static int regionBudget(int touched) {
        return Math.min(256, 24 + 12 * Math.max(1, touched));
    }

    /**
     * The end of an event's damage: the blocks it touched where something went, and the wall blocks joined to them
     * (nearest first, {@link #regionBudget}), are walked by the anchoring rule (class comment): an arm whose wall across is
     * gone goes, then every stud and plate segment that reaches no anchor through the frame, then every zone of drywall
     * that reaches no anchored frame through drywall. Repeated (at most 3 times) when that empties a block an arm reached.
     * The blocks that lost something join the batch (committed and told by {@link #finish}). Hit points alone make nothing
     * fall: nothing to do.
     */
    public static void settle(Cells w, Batch b) {
        List<int[]> seeds = new ArrayList<>();
        for (int[] p : b.blocks.values()) {
            Layout L = w.layout(p[0], p[1], p[2]);
            Record r = L == null ? null : w.record(p[0], p[1], p[2]);
            if (r != null && r.went()) {
                seeds.add(p);
            }
        }
        if (seeds.isEmpty()) {
            return;
        }
        Region g = Region.around(w, seeds, regionBudget(seeds.size()));
        for (int round = 0; round < 3; round++) {
            boolean arms = g.arms(b), loose = g.apply(b) > 0;
            if (!arms && !loose || !g.emptiedSince()) {
                break;
            }
        }
    }

    /**
     * What would still fall at (x, y, z) and the wall joined to it if the anchoring pass ran now, without changing
     * anything: frame segments and zones (the offline check after a settle, and the diagnostics' "loose" count).
     */
    public static int loose(Cells w, int x, int y, int z) {
        if (w.structure(x, y, z) == null) {
            return 0;
        }
        Region g = Region.around(w, List.of(new int[]{x, y, z}), regionBudget(1));
        return g.count();
    }

    /** the frame segments of the block at (x, y, z) the anchoring pass reaches from an anchor now (the diagnostics) */
    public static int anchored(Cells w, int x, int y, int z) {
        if (w.structure(x, y, z) == null) {
            return 0;
        }
        Region g = Region.around(w, List.of(new int[]{x, y, z}), regionBudget(1));
        g.walk();
        int n = 0;
        for (int i = 0; i < BLOCK_NODES; i++) {
            n += i % PANEL_NODES >= ZONE_NODES && g.reached[i] ? 1 : 0;
        }
        return n;
    }

    /** the whole-block pass without the neighbours (a test's, or before the world is known): both plates on solid ground */
    public static boolean cleanup(Layout L, Record r) {
        Cells one = new Cells() {
            @Override
            public Layout layout(int x, int y, int z) {
                return x == 0 && y == 0 && z == 0 ? L : null;
            }

            @Override
            public Record record(int x, int y, int z) {
                return r;
            }

            @Override
            public void changed(int x, int y, int z) {
            }

            @Override
            public boolean solid(int x, int y, int z) {
                return true;
            }
        };
        Region g = Region.around(one, List.of(new int[]{0, 0, 0}), 1);
        Batch b = new Batch();
        boolean any = g.arms(b);
        return g.apply(b) > 0 || any;
    }

    /** node n (a zone, a stud segment or a plate segment of a panel) is part of the wall as this layout lays it out, whatever its hit points */
    public static boolean exists(Layout L, int n) {
        int p = n / PANEL_NODES, m = n % PANEL_NODES;
        if (!L.has(p)) {
            return false;
        }
        if (m < ZONE_NODES) {
            int zu = m % Z;
            return zu >= L.u0(p) / ZS && zu < L.u1(p) / ZS;
        }
        m -= ZONE_NODES;
        if (m < STUD_NODES) {
            int s = m / SEG, g = m % SEG;
            return L.stud(p, s) >= 0 && g >= L.studV0() / SEGC && g < segEnd(L);
        }
        m -= STUD_NODES;
        int k = m / PSEG, g = m % PSEG;
        return L.plate(k) && g >= plateSeg0(L, p) && g < plateSegEnd(L, p);
    }

    /** node n's hit points in the record */
    public static int hp(Record r, int n) {
        int p = n / PANEL_NODES, m = n % PANEL_NODES;
        if (m < ZONE_NODES) {
            return r.zoneHp(p, m / ZONES, m % Z, (m % ZONES) / Z);
        }
        m -= ZONE_NODES;
        if (m < STUD_NODES) {
            return r.studSegHp(p, m / SEG, m % SEG);
        }
        m -= STUD_NODES;
        return r.plateSegHp(p, m / PSEG, m % PSEG);
    }

    /**
     * Nothing of the wall is left in this block (wallres2, 2026-11-26): no zone, stud or plate segment of any panel and no
     * steel. Such a block has no outline and no collision and anything may be put down in its place
     * (PilotDrywallBlock.canBeReplaced); a block with anything left is still a wall.
     */
    public static boolean vacant(Layout L, Record r) {
        return boxes(L, r, null, 0, 0, 0, 0).isEmpty();      // nothing drawn and nothing solid (wallres3: the one definition)
    }

    /**
     * A block's layout changed under it (wallres2, 2026-11-26: a wall block beside, above, below or across it was taken
     * away, mined or replaced, so this block's end, foot, top or corner changed). Every part the new layout shows that the
     * old one did not (an end stud at a newly free end, a plate at a newly bare foot or top, zones of a corner panel no
     * longer trimmed, an end stud moved to the cell edge) comes into the record GONE: what was never there does not appear,
     * and what a sledge, a blast or a breach took does not come back as "hidden, so whole". A change that only adds
     * connections (a wall put down beside it) hides parts and changes nothing. True if the record changed (not committed:
     * the caller settles and commits, {@link #settleAt}).
     */
    public static boolean exposeAbsent(Layout was, Layout now, Record r) {
        if (was.key() == now.key()) {
            return false;
        }
        boolean lost = was.lo && !now.lo || was.hi && !now.hi || was.down && !now.down || was.up && !now.up || was.armLo && !now.armLo
                || was.armHi && !now.armHi;
        if (!lost) {
            return false;
        }
        boolean any = false;
        for (int n = 0; n < BLOCK_NODES; n++) {
            if (!exists(now, n)) {
                continue;
            }
            boolean fresh = !exists(was, n);
            int p = n / PANEL_NODES, m = n % PANEL_NODES - ZONE_NODES;
            if (!fresh && m >= 0 && m < STUD_NODES && was.stud(p, m / SEG) != now.stud(p, m / SEG)) {
                fresh = true;           // the slot's stud is somewhere else now (a corner post moved to the cell edge)
            }
            if (fresh) {
                any |= Region.take(r, n);
            }
        }
        return any;
    }

    /**
     * Settle round given blocks whether or not anything of theirs went this event (a layout change, a neighbour taken away:
     * the anchors may have gone with it), then commit and tell every block that changed. How many blocks were seen to change.
     */
    public static int settleAt(Cells w, List<int[]> seeds) {
        Batch b = new Batch();
        List<int[]> walls = new ArrayList<>();
        for (int[] s : seeds) {
            if (w.structure(s[0], s[1], s[2]) != null) {
                walls.add(s);
                b.add(s[0], s[1], s[2]);
            }
        }
        if (walls.isEmpty()) {
            return 0;
        }
        Region g = Region.around(w, walls, regionBudget(walls.size()));
        for (int round = 0; round < 3; round++) {
            boolean arms = g.arms(b), loose = g.apply(b) > 0;
            if (!arms && !loose || !g.emptiedSince()) {
                break;
            }
        }
        return commit(w, b);
    }

    // node numbers inside a block: per panel the zones (2 layers x 64), the stud segments (4 slots x 4), the plate segments (2 x 4)
    public static final int ZONE_NODES = 2 * ZONES, STUD_NODES = SLOTS * SEG, PANEL_NODES = ZONE_NODES + STUD_NODES + 2 * PSEG, BLOCK_NODES = PANELS * PANEL_NODES;

    static int zoneNode(int p, int layer, int zu, int zv) {
        return p * PANEL_NODES + layer * ZONES + zv * Z + zu;
    }

    static int studNode(int p, int s, int g) {
        return p * PANEL_NODES + ZONE_NODES + s * SEG + g;
    }

    static int plateNode(int p, int k, int g) {
        return p * PANEL_NODES + ZONE_NODES + STUD_NODES + k * PSEG + g;
    }

    /** the plate segments of panel p of this layout: [first, end) */
    static int plateSeg0(Layout L, int p) {
        return L.u0(p) / PSEGC;
    }

    static int plateSegEnd(Layout L, int p) {
        return (L.u1(p) + PSEGC - 1) / PSEGC;
    }

    /** the wall blocks one settle walks, their nodes, and what reaches an anchor */
    static final class Region {
        final Cells w;
        final Map<Long, Integer> index = new HashMap<>();
        final List<int[]> pos = new ArrayList<>();
        final List<Layout> lay = new ArrayList<>();
        final List<Record> rec = new ArrayList<>();
        final List<Boolean> steel = new ArrayList<>();
        /** a block with a wall block beside it that the region did not take (only its nodes can lead past the region) */
        boolean[] border;
        /** the frame pass's reach (its stud and plate nodes), and per layer of each panel the zones there and the zones reached */
        boolean[] reached;
        long[] has, got;
        private int emptyBefore;

        /** a block's key spread over the hash's bits (key() keeps x, y and z in fixed fields: a wall's blocks share most of them) */
        private static long hkey(int x, int y, int z) {
            return key(x, y, z) * 0x9E3779B97F4A7C15L;
        }

        private Region(Cells w) {
            this.w = w;
        }

        /** the wall blocks joined to the seeds (through faces), nearest first, at most `budget` */
        static Region around(Cells w, List<int[]> seeds, int budget) {
            Region g = new Region(w);
            ArrayDeque<int[]> todo = new ArrayDeque<>();
            for (int[] s : seeds) {
                if (g.add(s[0], s[1], s[2]) >= 0) {
                    todo.add(s);
                }
            }
            while (!todo.isEmpty() && g.pos.size() < budget) {
                int[] p = todo.poll();
                for (int[] d : SIX) {
                    if (g.pos.size() >= budget) {
                        break;
                    }
                    int x = p[0] + d[0], y = p[1] + d[1], z = p[2] + d[2];
                    if (!g.index.containsKey(hkey(x, y, z)) && g.add(x, y, z) >= 0) {
                        todo.add(new int[]{x, y, z});
                    }
                }
            }
            g.emptyBefore = g.empties();
            return g;
        }

        private int add(int x, int y, int z) {
            Layout L = st(x, y, z);
            if (L == null) {
                return -1;
            }
            Record r = w.record(x, y, z);
            int i = pos.size();
            index.put(hkey(x, y, z), i);
            pos.add(new int[]{x, y, z});
            lay.add(L);
            rec.add(r);
            steel.add(r.steel != 0);
            return i;
        }

        private final Map<Long, Layout> seen = new HashMap<>();
        private static final Layout NONE = new Layout(0, false, false, false, false, false, false);

        /** the layout of a wall block round the region (read once) */
        Layout st(int x, int y, int z) {
            long k = hkey(x, y, z);
            int i = at(x, y, z);
            if (i >= 0) {
                return lay.get(i);
            }
            Layout L = seen.get(k);
            if (L == null) {
                L = w.structure(x, y, z);
                seen.put(k, L == null ? NONE : L);
                return L;
            }
            return L == NONE ? null : L;
        }

        int at(int x, int y, int z) {
            Integer i = index.get(hkey(x, y, z));
            return i == null ? -1 : i;
        }

        private int empties() {
            int n = 0;
            for (int i = 0; i < pos.size(); i++) {
                n += empty(lay.get(i), rec.get(i)) ? 1 : 0;
            }
            return n;
        }

        boolean emptiedSince() {
            int now = empties();
            boolean more = now > emptyBefore;
            emptyBefore = now;
            return more;
        }

        /** an arm whose wall across is gone (or not there) goes: its block joins the batch; true if any went */
        boolean arms(Batch b) {
            boolean any = false;
            for (int i = 0; i < pos.size(); i++) {
                Layout L = lay.get(i);
                if (steel.get(i)) {
                    continue;
                }
                int[] p = pos.get(i);
                for (int q = 1; q < PANELS; q++) {
                    if (!L.has(q)) {
                        continue;
                    }
                    int[] a = step(L.axis, p[0], p[1], p[2], 2, q == 1 ? -1 : 1);
                    Layout al = st(a[0], a[1], a[2]);
                    if (al == null || empty(al, w.record(a[0], a[1], a[2]))) {
                        if (clearPanel(L, rec.get(i), q)) {
                            any = true;
                            b.add(p[0], p[1], p[2]);
                        }
                    }
                }
            }
            return any;
        }

        /** the walk, then everything intact it did not reach goes: how many segments and zones went */
        int apply(Batch b) {
            return lost(b);
        }

        /** what would go (nothing changed) */
        int count() {
            return lost(null);
        }

        /** after the walk: what it did not reach, taken (b given: its blocks join the batch) or only counted */
        private int lost(Batch b) {
            walk();
            int went = 0;
            for (int i = 0; i < pos.size(); i++) {
                if (steel.get(i)) {
                    continue;
                }
                Layout L = lay.get(i);
                Record r = rec.get(i);
                boolean any = false;
                for (int p = 0; p < PANELS; p++) {
                    if (!L.has(p)) {
                        continue;
                    }
                    for (int ly = 0; ly < 2; ly++) {
                        int li = (i * PANELS + p) * 2 + ly;
                        long gone = has[li] & ~got[li];
                        went += Long.bitCount(gone);
                        while (b != null && gone != 0) {
                            int z = Long.numberOfTrailingZeros(gone);
                            gone &= gone - 1;
                            any |= r.hitZone(p, ly, z % Z, z / Z, 99);
                        }
                    }
                    for (int n = p * PANEL_NODES + ZONE_NODES; n < (p + 1) * PANEL_NODES; n++) {
                        if (reached[i * BLOCK_NODES + n] || !present(L, r, n)) {
                            continue;
                        }
                        went++;
                        if (b != null) {
                            any |= take(r, n);
                        }
                    }
                }
                if (any) {
                    int[] p = pos.get(i);
                    b.add(p[0], p[1], p[2]);
                }
            }
            return went;
        }

        static boolean take(Record r, int n) {
            int p = n / PANEL_NODES, m = n % PANEL_NODES;
            if (m < ZONE_NODES) {
                return r.hitZone(p, m / ZONES, m % Z, (m % ZONES) / Z, 99);
            }
            m -= ZONE_NODES;
            if (m < STUD_NODES) {
                return r.hitStudSeg(p, m / SEG, m % SEG, 99);
            }
            m -= STUD_NODES;
            return r.hitPlateSeg(p, m / PSEG, m % PSEG, 99);
        }

        /** node n of a block is part of the wall as laid out and still there */
        static boolean present(Layout L, Record r, int n) {
            return exists(L, n) && hp(r, n) > 0;
        }

        /** a node of another block (in the region or past it) is there */
        private boolean presentAt(int x, int y, int z, int n) {
            int j = at(x, y, z);
            if (j >= 0) {
                return present(lay.get(j), rec.get(j), n);
            }
            Layout L = st(x, y, z);
            return L != null && present(L, w.record(x, y, z), n);
        }

        private void borders() {
            border = new boolean[pos.size()];
            for (int i = 0; i < pos.size(); i++) {
                int[] p = pos.get(i);
                for (int[] d : SIX) {
                    int x = p[0] + d[0], y = p[1] + d[1], z = p[2] + d[2];
                    if (at(x, y, z) < 0 && st(x, y, z) != null) {
                        border[i] = true;
                        break;
                    }
                }
            }
        }

        /** the two passes: the frame from its anchors, then the drywall from the anchored frame */
        void walk() {
            if (border == null) {
                borders();
            }
            int N = pos.size() * BLOCK_NODES;
            reached = new boolean[N];
            ArrayDeque<Integer> q = new ArrayDeque<>();
            int[] buf = new int[64];
            // frame: the anchors
            for (int i = 0; i < pos.size(); i++) {
                Layout L = lay.get(i);
                Record r = rec.get(i);
                int[] p = pos.get(i);
                boolean st = steel.get(i);
                boolean floor = w.solid(p[0], p[1] - 1, p[2]), ceiling = w.solid(p[0], p[1] + 1, p[2]);
                for (int pp = 0; pp < PANELS; pp++) {
                    if (!L.has(pp)) {
                        continue;
                    }
                    for (int n = pp * PANEL_NODES + ZONE_NODES; n < (pp + 1) * PANEL_NODES; n++) {
                        if (!present(L, r, n)) {
                            continue;
                        }
                        boolean anchor = st;
                        int m = n % PANEL_NODES - ZONE_NODES - STUD_NODES;
                        if (!anchor && m >= 0) {
                            anchor = m / PSEG == 0 ? floor : ceiling;
                        }
                        if (!anchor && border[i]) {
                            anchor = outsideHeld(i, n, buf, true);
                        }
                        if (anchor) {
                            reached[i * BLOCK_NODES + n] = true;
                            q.add(i * BLOCK_NODES + n);
                        }
                    }
                }
            }
            spread(q, buf, true);
            // drywall: on anchored frame, in steel blocks, or joined to drywall past the region; each layer of each panel
            // is 64 zones, one long: flooded inside the layer by shifts, handed across its edges zone by zone
            int layers = pos.size() * PANELS * 2;
            has = new long[layers];
            got = new long[layers];
            long[] done = new long[layers];
            ArrayDeque<Integer> dirty = new ArrayDeque<>();
            for (int i = 0; i < pos.size(); i++) {
                Layout L = lay.get(i);
                Record r = rec.get(i);
                boolean st = steel.get(i);
                for (int p = 0; p < PANELS; p++) {
                    if (!L.has(p)) {
                        continue;
                    }
                    long range = 0;
                    for (int zu = L.u0(p) / ZS; zu < L.u1(p) / ZS; zu++) {
                        range |= 0x0101010101010101L << zu;
                    }
                    long frame = st ? range : frameMask(i, L, p);
                    for (int ly = 0; ly < 2; ly++) {
                        int li = (i * PANELS + p) * 2 + ly;
                        long mask = 0;
                        if (r.surf[p] == null) {
                            mask = range;
                        } else {
                            for (int b = 0; b < ZONES; b++) {
                                if ((range >>> b & 1) != 0 && r.surf[p][ly * ZONES + b] > 0) {
                                    mask |= 1L << b;
                                }
                            }
                        }
                        long seed = mask & frame;
                        if (border[i] && !st) {
                            long rest = mask & ~seed;
                            while (rest != 0) {
                                int b = Long.numberOfTrailingZeros(rest);
                                rest &= rest - 1;
                                if (edgeZone(L, p, b % Z, b / Z) && outsideHeld(i, zoneNode(p, ly, b % Z, b / Z), buf, false)) {
                                    seed |= 1L << b;
                                }
                            }
                        }
                        has[li] = mask;
                        got[li] = seed;
                        if (seed != 0) {
                            dirty.add(li);
                        }
                    }
                }
            }
            while (!dirty.isEmpty()) {
                int li = dirty.poll();
                long r0 = flood(got[li], has[li]);
                got[li] = r0;
                int i = li / (PANELS * 2), p = (li / 2) % PANELS, ly = li % 2;
                long todo = r0 & ~done[li];
                done[li] |= todo;
                Layout L = lay.get(i);
                while (todo != 0) {
                    int b = Long.numberOfTrailingZeros(todo);
                    todo &= todo - 1;
                    if (!edgeZone(L, p, b % Z, b / Z)) {
                        continue;
                    }
                    int c = edges(i, zoneNode(p, ly, b % Z, b / Z), buf);
                    for (int e = 0; e < c; e += 2) {
                        int j = buf[e], m = buf[e + 1];
                        if (j < 0 || m % PANEL_NODES >= ZONE_NODES) {
                            continue;
                        }
                        int mp = m / PANEL_NODES, mm = m % PANEL_NODES, lj = (j * PANELS + mp) * 2 + mm / ZONES;
                        long bit = 1L << (mm % ZONES);
                        if ((has[lj] & bit) != 0 && (got[lj] & bit) == 0) {
                            got[lj] |= bit;
                            dirty.add(lj);
                        }
                    }
                }
            }
        }

        private static final long NOT_COL0 = 0xFEFEFEFEFEFEFEFEL, NOT_COL7 = 0x7F7F7F7F7F7F7F7FL;

        /** the zones of `has` joined to `seed` inside one 8 x 8 layer (bit zv * 8 + zu) */
        static long flood(long seed, long has) {
            long r = seed & has;
            while (true) {
                long n = r | (r << 1 & NOT_COL0) | (r >>> 1 & NOT_COL7) | r << Z | r >>> Z;
                n &= has;
                if (n == r) {
                    return r;
                }
                r = n;
            }
        }

        /** a zone whose edges can lead out of its layer: the panel's first or last column or row, or where an arm meets the wall */
        static boolean edgeZone(Layout L, int p, int zu, int zv) {
            return zv == 0 && L.down || zv == Z - 1 && L.up || zu == L.u0(p) / ZS && (p != 0 || L.lo) || zu == L.u1(p) / ZS - 1 && (p != 0 || L.hi)
                    || p == 0 && (L.armLo || L.armHi) && (zu == N0 / ZS || zu == N0 / ZS + 1)
                    || p != 0 && (zu == (p == 1 ? N0 / ZS - 1 : N1 / ZS) || zu == (p == 1 ? 0 : Z - 1));
        }

        private void spread(ArrayDeque<Integer> q, int[] buf, boolean frame) {
            while (!q.isEmpty()) {
                int id = q.poll();
                int i = id / BLOCK_NODES, n = id % BLOCK_NODES;
                int c = edges(i, n, buf);
                for (int e = 0; e < c; e += 2) {
                    int j = buf[e], m = buf[e + 1];
                    if (j < 0 || (m % PANEL_NODES < ZONE_NODES) == frame) {
                        continue;        // past the region (counted as an anchor already), or the other pass's kind
                    }
                    int jd = j * BLOCK_NODES + m;
                    if (!reached[jd] && present(lay.get(j), rec.get(j), m)) {
                        reached[jd] = true;
                        q.add(jd);
                    }
                }
            }
        }

        /** an edge of node n leads past the region to a wall block whose node there is intact (held: the walk stops there) */
        private boolean outsideHeld(int i, int n, int[] buf, boolean frame) {
            int c = edges(i, n, buf);
            for (int e = 0; e < c; e += 2) {
                if (buf[e] < 0) {
                    int[] o = OUT[(-buf[e]) - 1];
                    int m = buf[e + 1];
                    if ((m % PANEL_NODES < ZONE_NODES) != frame && presentAt(o[0], o[1], o[2], m)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** the zones of panel p of block i that lie on a stud or plate segment the frame pass reached (bit zv * 8 + zu) */
        private long frameMask(int i, Layout L, int p) {
            long m = 0;
            int base = i * BLOCK_NODES;
            for (int s = 0; s < SLOTS; s++) {
                int us = L.stud(p, s);
                if (us < 0) {
                    continue;
                }
                long cols = 0;
                for (int zu = us / ZS; zu <= (us + W - 1) / ZS; zu++) {
                    cols |= 0x0101010101010101L << zu;
                }
                for (int g = L.studV0() / SEGC; g < segEnd(L); g++) {
                    if (!reached[base + studNode(p, s, g)]) {
                        continue;
                    }
                    int v0 = Math.max(L.studV0(), g * SEGC), v1 = Math.min(L.studV1(), g * SEGC + SEGC);
                    for (int zv = v0 / ZS; zv <= (v1 - 1) / ZS; zv++) {
                        m |= cols & 0xFFL << (zv * Z);
                    }
                }
            }
            for (int k = 0; k < 2; k++) {
                if (!L.plate(k)) {
                    continue;
                }
                int zv = k == 0 ? 0 : Z - 1;
                for (int zu = 0; zu < Z; zu++) {
                    if (reached[base + plateNode(p, k, zu * ZS / PSEGC)]) {
                        m |= 1L << (zv * Z + zu);
                    }
                }
            }
            return m;
        }

        /** the blocks past the region an edge pointed at, by number (-1 - index in buf) */
        private int[][] OUT = new int[16][];
        private int outN;

        private int[][] nbP;
        private Layout[] nbL;
        private int[] nbI;

        /** neighbour slot of block i along panel axis idx (0 u, 1 up, 2 n) by d: its place, layout and region index, read once */
        private int nb(int i, int idx, int d) {
            if (nbP == null) {
                nbP = new int[pos.size() * 6][];
                nbL = new Layout[pos.size() * 6];
                nbI = new int[pos.size() * 6];
            }
            int o = i * 6 + idx * 2 + (d > 0 ? 1 : 0);
            if (nbP[o] == null) {
                int[] P = pos.get(i);
                int[] q = step(lay.get(i).axis, P[0], P[1], P[2], idx, d);
                nbP[o] = q;
                nbL[o] = st(q[0], q[1], q[2]);
                nbI[o] = at(q[0], q[1], q[2]);
            }
            return o;
        }

        /** puts (block, node) pairs of node n's neighbours into buf; a block past the region is -(k+1) with OUT[k] its place */
        private int edges(int i, int n, int[] buf) {
            outN = 0;
            E e = edgeList;
            e.reset(buf);
            Layout L = lay.get(i);
            int p = n / PANEL_NODES, m = n % PANEL_NODES;
            if (m < ZONE_NODES) {
                int layer = m / ZONES, zu = m % Z, zv = (m % ZONES) / Z;
                int z0 = L.u0(p) / ZS, z1 = L.u1(p) / ZS;
                if (zu > z0) {
                    e.add(i, zoneNode(p, layer, zu - 1, zv));
                }
                if (zu < z1 - 1) {
                    e.add(i, zoneNode(p, layer, zu + 1, zv));
                }
                if (zv > 0) {
                    e.add(i, zoneNode(p, layer, zu, zv - 1));
                }
                if (zv < Z - 1) {
                    e.add(i, zoneNode(p, layer, zu, zv + 1));
                }
                if (zv == 0 && L.down || zv == Z - 1 && L.up) {      // the same run below / above
                    int o = nb(i, 1, zv == 0 ? -1 : 1);
                    Layout ol = nbL[o];
                    if (ol != null && ol.has(p) && zu >= ol.u0(p) / ZS && zu < ol.u1(p) / ZS) {
                        e.to(o, zoneNode(p, layer, zu, zv == 0 ? Z - 1 : 0));
                    }
                }
                if (p == 0) {
                    if (zu == z0 && L.lo || zu == z1 - 1 && L.hi) {   // the wall beyond the end: the same run, or a corner's arm
                        for (int side = 0; side < 2; side++) {
                            boolean hi = side == 1;
                            if (hi ? zu != z1 - 1 || !L.hi : zu != z0 || !L.lo) {
                                continue;
                            }
                            int o = nb(i, 0, hi ? 1 : -1);
                            Layout ol = nbL[o];
                            if (ol == null) {
                                continue;
                            }
                            if (ol.axis == L.axis) {
                                e.to(o, zoneNode(0, layer, hi ? ol.u0(0) / ZS : ol.u1(0) / ZS - 1, zv));
                            } else {
                                int ap = hi ? 1 : 2;      // our +u end meets its n-low arm, our -u end its n-high arm
                                if (ol.has(ap)) {
                                    int far = ap == 1 ? 0 : Z - 1;
                                    e.to(o, zoneNode(ap, 0, far, zv));
                                    e.to(o, zoneNode(ap, 1, far, zv));
                                }
                            }
                        }
                    }
                    if (zu == N0 / ZS || zu == N0 / ZS + 1) {      // the arms meet this wall's faces in the cell's middle
                        int ap = layer == 0 ? 1 : 2;
                        if (L.has(ap)) {
                            int near = ap == 1 ? N0 / ZS - 1 : N1 / ZS;
                            e.add(i, zoneNode(ap, 0, near, zv));
                            e.add(i, zoneNode(ap, 1, near, zv));
                        }
                    }
                } else {
                    int near = p == 1 ? N0 / ZS - 1 : N1 / ZS, far = p == 1 ? 0 : Z - 1;
                    if (zu == near) {           // into the wall's face it stands on
                        int ly = p == 1 ? 0 : 1;
                        e.add(i, zoneNode(0, ly, N0 / ZS, zv));
                        e.add(i, zoneNode(0, ly, N0 / ZS + 1, zv));
                    }
                    if (zu == far) {            // the wall it reaches: that wall's end
                        int o = nb(i, 2, p == 1 ? -1 : 1);
                        Layout ol = nbL[o];
                        if (ol != null && ol.axis != L.axis) {
                            boolean theirHi = p == 1;      // it is on our n-low side: we are at its +u end
                            int ozu = theirHi ? ol.u1(0) / ZS - 1 : ol.u0(0) / ZS;
                            e.to(o, zoneNode(0, 0, ozu, zv));
                            e.to(o, zoneNode(0, 1, ozu, zv));
                        }
                    }
                }
                return e.n;
            }
            m -= ZONE_NODES;
            if (m < STUD_NODES) {
                int s = m / SEG, g = m % SEG, us = L.stud(p, s);
                int g0 = L.studV0() / SEGC, g1 = segEnd(L);
                if (g > g0) {
                    e.add(i, studNode(p, s, g - 1));
                }
                if (g < g1 - 1) {
                    e.add(i, studNode(p, s, g + 1));
                }
                for (int end = 0; end < 2; end++) {
                    boolean top = end == 1;
                    if (top ? g != g1 - 1 : g != g0) {
                        continue;
                    }
                    if (L.plate(end)) {          // its plate
                        for (int ps = us / PSEGC; ps <= (us + W - 1) / PSEGC; ps++) {
                            e.add(i, plateNode(p, end, ps));
                        }
                    } else {                     // the same stud of the block below / above
                        int o = nb(i, 1, top ? 1 : -1);
                        Layout ol = nbL[o];
                        if (ol != null && ol.axis == L.axis && ol.has(p)) {
                            for (int t = 0; t < SLOTS; t++) {
                                if (ol.stud(p, t) == us) {
                                    e.to(o, studNode(p, t, top ? ol.studV0() / SEGC : segEnd(ol) - 1));
                                }
                            }
                        }
                    }
                }
                return e.n;
            }
            m -= STUD_NODES;
            int k = m / PSEG, g = m % PSEG, a0 = plateSeg0(L, p), a1 = plateSegEnd(L, p);
            if (g > a0) {
                e.add(i, plateNode(p, k, g - 1));
            }
            if (g < a1 - 1) {
                e.add(i, plateNode(p, k, g + 1));
            }
            for (int s = 0; s < SLOTS; s++) {            // the studs standing on it (hanging from it)
                int us = L.stud(p, s);
                if (us >= 0 && us < g * PSEGC + PSEGC && us + W > g * PSEGC) {
                    e.add(i, studNode(p, s, k == 0 ? L.studV0() / SEGC : segEnd(L) - 1));
                }
            }
            if (p == 0) {
                for (int side = 0; side < 2; side++) {    // the wall beyond each end
                    boolean hi = side == 1;
                    if (hi ? g != a1 - 1 || !L.hi : g != a0 || !L.lo) {
                        continue;
                    }
                    int o = nb(i, 0, hi ? 1 : -1);
                    Layout ol = nbL[o];
                    if (ol == null || !ol.plate(k)) {
                        continue;
                    }
                    if (ol.axis == L.axis) {
                        e.to(o, plateNode(0, k, hi ? plateSeg0(ol, 0) : plateSegEnd(ol, 0) - 1));
                    } else {
                        int ap = hi ? 1 : 2;
                        if (ol.has(ap)) {
                            e.to(o, plateNode(ap, k, ap == 1 ? 0 : PSEG - 1));
                        }
                    }
                }
                if (g == 1 && L.has(1)) {                // the arms are nailed to the plates in the cell's middle
                    e.add(i, plateNode(1, k, 1));
                }
                if (g == 2 && L.has(2)) {
                    e.add(i, plateNode(2, k, 2));
                }
            } else {
                int near = p == 1 ? 1 : 2, far = p == 1 ? 0 : PSEG - 1;
                if (g == near) {
                    e.add(i, plateNode(0, k, near));
                }
                if (g == far) {
                    int o = nb(i, 2, p == 1 ? -1 : 1);
                    Layout ol = nbL[o];
                    if (ol != null && ol.axis != L.axis && ol.plate(k)) {
                        e.to(o, plateNode(0, k, p == 1 ? plateSegEnd(ol, 0) - 1 : plateSeg0(ol, 0)));
                    }
                }
            }
            return e.n;
        }

        private final E edgeList = new E();

        /** the edge list being filled (one, reused) */
        private final class E {
            int[] buf;
            int n;

            void reset(int[] b) {
                buf = b;
                n = 0;
            }

            void add(int block, int node) {
                if (n + 2 <= buf.length) {
                    buf[n++] = block;
                    buf[n++] = node;
                }
            }

            /** to the block of neighbour slot o (nb): in the region, or past it */
            void to(int o, int node) {
                int j = nbI[o];
                if (j >= 0) {
                    add(j, node);
                } else if (outN < OUT.length) {
                    OUT[outN] = nbP[o];
                    add(-(++outN), node);
                }
            }
        }
    }

    private static final int[][] SIX = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};

    /** block (x, y, z) offset along panel axis index (0 u, 2 n) of axis a by d, or up (1) */
    static int[] step(int a, int x, int y, int z, int idx, int d) {
        if (idx == 1) {
            return new int[]{x, y + d, z};
        }
        boolean alongX = (idx == 0) == (a == 0);
        return alongX ? new int[]{x + d, y, z} : new int[]{x, y, z + d};
    }

    // ---------------------------------------------------------------- what holds a charge

    /**
     * How much of a footprint on a wall run's outer face is held by what is there: the outer layer on that side (the
     * steel where the steel is on that side, else the surface), sampled at every cell (1/16) inside it. axis: the run's (0
     * along x, 1 along z); nb: the block coordinate across it (z, or x); side 0 its n-low face, 1 its n-high face; u along
     * the run (x or z) and v (y) in world blocks. A cell of another block that is solid() holds; air does not.
     */
    public static double support(Cells w, int axis, int nb, int side, double uMin, double uMax, double vMin, double vMax) {
        int i0 = (int) Math.floor(uMin * G + 1e-9), i1 = (int) Math.ceil(uMax * G - 1e-9);
        int j0 = (int) Math.floor(vMin * G + 1e-9), j1 = (int) Math.ceil(vMax * G - 1e-9);
        int total = 0, held = 0;
        for (int i = i0; i < i1; i++) {
            for (int j = j0; j < j1; j++) {
                total++;
                int bu = Math.floorDiv(i, G), cu = Math.floorMod(i, G), by = Math.floorDiv(j, G), cv = Math.floorMod(j, G);
                int x = axis == 0 ? bu : nb, z = axis == 0 ? nb : bu;
                Layout L = w.layout(x, by, z);
                if (L == null) {
                    held += w.solid(x, by, z) ? 1 : 0;
                    continue;
                }
                if (L.axis != axis || cu < L.u0(0) || cu >= L.u1(0)) {
                    continue;
                }
                Record r = w.record(x, by, z);
                held += r.steel == side + 1 && r.steelAt(cu, cv) || r.surfHp(0, side, cu, cv) > 0 ? 1 : 0;
            }
        }
        return total == 0 ? 0 : held / (double) total;
    }

    // ---------------------------------------------------------------- the boxes: drawn model and collision alike

    /** box fields: x0 y0 z0 x1 y1 z1 (block cells), material, the panel's axis (its faces along n are the wall's faces) */
    public static final int BX0 = 0, BY0 = 1, BZ0 = 2, BX1 = 3, BY1 = 4, BZ1 = 5, BMAT = 6, BAXIS = 7;

    /**
     * What is left of the wall in this block as boxes, merged into as few rectangles as the zones allow (a surface's on
     * its 8 x 8 zone grid). close > 0: gaps of the surfaces and the steel narrower than 2 * close + 1 cells are filled (a
     * closing of each layer, read across the blocks beside it through w): the shape a thrown thing of that size meets.
     * The drawn model and a player's collision use close 0, the exact zones.
     */
    public static List<int[]> boxes(Layout L, Record r, Cells w, int bx, int by, int bz, int close) {
        List<int[]> out = new ArrayList<>();
        Layout[] nl = new Layout[9];
        Record[] nr = new Record[9];
        if (close > 0 && w != null) {        // the same run's blocks beside, above and below (read once)
            for (int du = -1; du <= 1; du++) {
                for (int dv = -1; dv <= 1; dv++) {
                    int x = bx + (L.axis == 0 ? du : 0), z = bz + (L.axis == 0 ? 0 : du), y = by + dv, i = (dv + 1) * 3 + du + 1;
                    Layout n = du == 0 && dv == 0 ? L : w.layout(x, y, z);
                    if (n != null && n.axis == L.axis) {
                        nl[i] = n;
                        nr[i] = du == 0 && dv == 0 ? r : w.record(x, y, z);
                    }
                }
            }
        }
        for (int p = 0; p < PANELS; p++) {
            if (!L.has(p)) {
                continue;
            }
            int a = L.panelAxis(p), u0 = L.u0(p), u1 = L.u1(p);
            for (int layer = 0; layer < 2; layer++) {
                int nA = layer == 0 ? N0 : N1 - S;
                if (close > 0 && p == 0) {
                    boolean[] m = new boolean[CELLS];
                    for (int v = 0; v < G; v++) {
                        for (int u = u0; u < u1; u++) {
                            m[v * G + u] = r.surfHp(p, layer, u, v) > 0;
                        }
                    }
                    final int ly = layer;
                    m = closed(m, u0, u1, close, (u, v) -> neighbourCell(nl, nr, u, v, (lr, cu, cv) -> lr.surfHp(0, ly, cu, cv) > 0));
                    for (int[] q : rects(m, G)) {
                        out.add(box(a, q[0], q[1], nA, q[2], q[3], nA + S, MAT_SURF));
                    }
                    continue;
                }
                boolean[] m = new boolean[ZONES];
                for (int zv = 0; zv < Z; zv++) {
                    for (int zu = u0 / ZS; zu < u1 / ZS; zu++) {
                        m[zv * Z + zu] = r.zoneHp(p, layer, zu, zv) > 0;
                    }
                }
                for (int[] q : rects(m, Z)) {
                    out.add(box(a, q[0] * ZS, q[1] * ZS, nA, q[2] * ZS, q[3] * ZS, nA + S, MAT_SURF));
                }
            }
            if (p == 0 && r.steel != 0) {
                boolean[] m = new boolean[CELLS];
                for (int v = 0; v < G; v++) {
                    for (int u = u0; u < u1; u++) {
                        m[v * G + u] = r.steelAt(u, v);
                    }
                }
                if (close > 0) {
                    final int side = r.steel;
                    m = closed(m, u0, u1, close, (u, v) -> neighbourCell(nl, nr, u, v, (lr, cu, cv) -> lr.steel == side && lr.steelAt(cu, cv)));
                }
                int nA = r.steel == 1 ? N0 - ST : N1;
                for (int[] q : rects(m, G)) {
                    out.add(box(a, q[0], q[1], nA, q[2], q[3], nA + ST, MAT_STEEL));
                }
            }
            for (int s = 0; s < SLOTS; s++) {
                int us = L.stud(p, s);
                if (us < 0) {
                    continue;
                }
                int g = L.studV0() / SEGC, g1 = segEnd(L);
                while (g < g1) {
                    if (r.studSegHp(p, s, g) <= 0) {
                        g++;
                        continue;
                    }
                    int ga = g;
                    while (g < g1 && r.studSegHp(p, s, g) > 0) {
                        g++;
                    }
                    out.add(box(a, us, Math.max(L.studV0(), ga * SEGC), CAV0, us + W, Math.min(L.studV1(), g * SEGC), CAV1, MAT_STUD));
                }
            }
            for (int k = 0; k < 2; k++) {
                if (!L.plate(k)) {
                    continue;
                }
                int vk = k == 0 ? 0 : G - 1, g = u0 / PSEGC, g1 = (u1 + PSEGC - 1) / PSEGC;
                while (g < g1) {
                    if (r.plateSegHp(p, k, g) <= 0) {
                        g++;
                        continue;
                    }
                    int ga = g;
                    while (g < g1 && r.plateSegHp(p, k, g) > 0) {
                        g++;
                    }
                    out.add(box(a, Math.max(u0, ga * PSEGC), vk, CAV0, Math.min(u1, g * PSEGC), vk + 1, CAV1, MAT_PLATE));
                }
            }
        }
        return out;
    }

    /**
     * The cracked zones' outer faces, for the drawn model's crack marks: {x0 y0 z0 x1 y1 z1 (block cells, a flat box on
     * the face), stage 1..3, the panel's axis, the face's outward sign along n (-1 the n-low face, +1 the n-high one)}.
     * A face under the steel shows none.
     */
    public static List<int[]> cracks(Layout L, Record r) {
        List<int[]> out = new ArrayList<>();
        for (int p = 0; p < PANELS; p++) {
            if (!L.has(p) || r.surf[p] == null) {
                continue;
            }
            int a = L.panelAxis(p);
            for (int layer = 0; layer < 2; layer++) {
                if (p == 0 && r.steel == layer + 1) {
                    continue;
                }
                int n = layer == 0 ? N0 : N1;
                for (int zv = 0; zv < Z; zv++) {
                    for (int zu = L.u0(p) / ZS; zu < L.u1(p) / ZS; zu++) {
                        int st = stage(r.zoneHp(p, layer, zu, zv), SURF_HP);
                        if (st > 0) {
                            int[] b = box(a, zu * ZS, zv * ZS, n, zu * ZS + ZS, zv * ZS + ZS, n, st);
                            out.add(new int[]{b[0], b[1], b[2], b[3], b[4], b[5], st, a, layer == 0 ? -1 : 1});
                        }
                    }
                }
            }
        }
        return out;
    }

    private static int[] box(int a, int u0, int v0, int n0, int u1, int v1, int n1, int mat) {
        return a == 0 ? new int[]{u0, v0, n0, u1, v1, n1, mat, a} : new int[]{n0, v0, u0, n1, v1, u1, mat, a};
    }

    private interface CellRead {
        boolean at(Record r, int cu, int cv);
    }

    private interface Ext {
        boolean at(int u, int v);
    }

    /** a cell of the same run's layer at (u, v) of this block's panel 0 grid, reaching into the blocks beside, above and below */
    private static boolean neighbourCell(Layout[] nl, Record[] nr, int u, int v, CellRead read) {
        int du = Math.floorDiv(u, G), dv = Math.floorDiv(v, G);
        if (du < -1 || du > 1 || dv < -1 || dv > 1) {
            return false;
        }
        int i = (dv + 1) * 3 + du + 1;
        Layout n = nl[i];
        if (n == null) {
            return false;
        }
        int cu = Math.floorMod(u, G), cv = Math.floorMod(v, G);
        return cu >= n.u0(0) && cu < n.u1(0) && read.at(nr[i], cu, cv);
    }

    /** the closing of m (this block's cells, u in u0..u1) by a (2h+1)-square, on a grid reaching h cells into the neighbours */
    private static boolean[] closed(boolean[] m, int u0, int u1, int h, Ext outside) {
        int M = 2 * h, E = G + 2 * M;
        boolean[] e = new boolean[E * E];
        for (int j = 0; j < E; j++) {
            for (int i = 0; i < E; i++) {
                int u = i - M, v = j - M;
                e[j * E + i] = u >= 0 && u < G && v >= 0 && v < G ? m[v * G + u] : outside.at(u, v);
            }
        }
        boolean[] d = morph(morph(e, E, h, true, true), E, h, true, false);
        boolean[] c = morph(morph(d, E, h, false, true), E, h, false, false);
        boolean[] out = new boolean[CELLS];
        for (int v = 0; v < G; v++) {
            for (int u = u0; u < u1; u++) {
                out[v * G + u] = m[v * G + u] || c[(v + M) * E + u + M];
            }
        }
        return out;
    }

    /** one pass of a (2h+1) window along one axis: dilate (any) or erode (all); cells off the grid count as absent / present */
    private static boolean[] morph(boolean[] e, int E, int h, boolean dilate, boolean alongU) {
        boolean[] o = new boolean[E * E];
        for (int j = 0; j < E; j++) {
            for (int i = 0; i < E; i++) {
                boolean acc = !dilate;
                for (int k = -h; k <= h; k++) {
                    int ii = alongU ? i + k : i, jj = alongU ? j : j + k;
                    boolean b = ii >= 0 && ii < E && jj >= 0 && jj < E ? e[jj * E + ii] : !dilate;
                    acc = dilate ? acc || b : acc && b;
                }
                o[j * E + i] = acc;
            }
        }
        return o;
    }

    /** the cells of an n x n grid m merged into rectangles {u0, v0, u1, v1}: rows first, then each run grown down while the rows below match */
    public static List<int[]> rects(boolean[] m, int n) {
        boolean[] used = new boolean[n * n];
        List<int[]> out = new ArrayList<>();
        for (int v = 0; v < n; v++) {
            for (int u = 0; u < n; u++) {
                int i = v * n + u;
                if (!m[i] || used[i]) {
                    continue;
                }
                int ue = u;
                while (ue < n && m[v * n + ue] && !used[v * n + ue]) {
                    ue++;
                }
                int ve = v + 1;
                outer:
                while (ve < n) {
                    for (int x = u; x < ue; x++) {
                        if (!m[ve * n + x] || used[ve * n + x]) {
                            break outer;
                        }
                    }
                    ve++;
                }
                for (int y = v; y < ve; y++) {
                    for (int x = u; x < ue; x++) {
                        used[y * n + x] = true;
                    }
                }
                out.add(new int[]{u, v, ue, ve});
            }
        }
        return out;
    }

    /**
     * Whether face `axis` (block axis 0 x, 1 y, 2 z) on the `positive` side of box b is a painted face of the wall (the
     * renderer's drywall paint) rather than a cut through it: a surface's faces along its panel's n, and every face lying in
     * the plane of the wall's free or trimmed end (a door jamb, the outside of a corner: the end stud is cased there).
     */
    public static boolean painted(Layout L, int[] b, int axis, boolean positive) {
        int nAxis = b[BAXIS] == 0 ? 2 : 0, uAxis = b[BAXIS] == 0 ? 0 : 2;
        if (b[BMAT] == MAT_SURF && axis == nAxis) {
            return true;
        }
        if (b[BMAT] == MAT_STEEL || b[BAXIS] != L.axis || axis != uAxis || b[BMAT] == MAT_PLATE) {
            return false;
        }
        int at = positive ? b[uAxis + 3] : b[uAxis];
        return positive ? !L.hi && at == L.u1(0) : !L.lo && at == L.u0(0);
    }

    /** the boxes as 16 x 16 x 16 voxels, bit (x * 16 + y) * 16 + z (Minecraft's BitSetDiscreteVoxelShape order) */
    public static long[] voxels(List<int[]> boxes) {
        long[] bits = new long[G * G * G / 64];
        for (int[] b : boxes) {
            for (int x = b[BX0]; x < b[BX1]; x++) {
                for (int y = b[BY0]; y < b[BY1]; y++) {
                    for (int z = b[BZ0]; z < b[BZ1]; z++) {
                        int i = (x * G + y) * G + z;
                        bits[i >> 6] |= 1L << (i & 63);
                    }
                }
            }
        }
        return bits;
    }
}
