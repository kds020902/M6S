package softwalltest;

import com.portvalkyrie.m6s.siege.softwall.SoftWallCore;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Layout;
import com.portvalkyrie.m6s.siege.softwall.SoftWallCore.Record;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A test map of pilot wall blocks (and plain solid blocks), the same Cells the game's level gives the core: each block's
 * layout from its six neighbours by Layout.of, the rule PilotDrywallBlock uses.
 */
public final class SoftWallMap implements SoftWallCore.Cells {
    static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
    }

    final Map<Long, Integer> axis = new HashMap<>();
    final Map<Long, Record> records = new HashMap<>();
    final Set<Long> solids = new HashSet<>();
    final Set<Long> changed = new HashSet<>();

    public void wall(int x, int y, int z, int ax) {
        axis.put(key(x, y, z), ax);
        records.put(key(x, y, z), new Record());
    }

    /** a run of wall along ax from (x, y, z), len long, h high */
    public void run(int x, int y, int z, int ax, int len, int h) {
        for (int i = 0; i < len; i++) {
            for (int j = 0; j < h; j++) {
                wall(x + (ax == 0 ? i : 0), y + j, z + (ax == 1 ? i : 0), ax);
            }
        }
    }

    public void solid(int x, int y, int z, boolean on) {
        if (on) {
            solids.add(key(x, y, z));
        } else {
            solids.remove(key(x, y, z));
        }
    }

    int ax(int x, int y, int z) {
        Integer a = axis.get(key(x, y, z));
        return a == null ? -1 : a;
    }

    /**
     * 블랙 미러의 창이 지나 거울의 칸이 된 칸 (게임의 SoftWall.LevelCells / PilotDrywallBlock.axisAt과 같은 약속): 이웃은 이 칸을 벽으로 계속
     * 이어 보고(ax), 피해는 받지 않고(layout null), 골조 자리는 남고(structure), 강철 칸처럼 붙잡아 주며(버리는 기록), 막힌 블록이다.
     * 그 칸의 진짜 기록은 records에 그대로 남는다(게임에서는 BlackMirror가 떠 둔 것).
     */
    final Set<Long> housed = new HashSet<>();

    public void house(int x, int y, int z, boolean on) {
        if (on) {
            housed.add(key(x, y, z));
        } else {
            housed.remove(key(x, y, z));
        }
    }

    @Override
    public Layout layout(int x, int y, int z) {
        return housed.contains(key(x, y, z)) ? null : structure(x, y, z);
    }

    @Override
    public Layout structure(int x, int y, int z) {
        int a = ax(x, y, z);
        if (a < 0) {
            return null;
        }
        int[] n = a == 0
                ? new int[]{ax(x - 1, y, z), ax(x + 1, y, z), ax(x, y, z - 1), ax(x, y, z + 1), ax(x, y - 1, z), ax(x, y + 1, z)}
                : new int[]{ax(x, y, z - 1), ax(x, y, z + 1), ax(x - 1, y, z), ax(x + 1, y, z), ax(x, y - 1, z), ax(x, y + 1, z)};
        return Layout.of(a, n);
    }

    @Override
    public Record record(int x, int y, int z) {
        if (housed.contains(key(x, y, z))) {
            Record held = new Record();
            held.steel = 1;
            return held;
        }
        return records.get(key(x, y, z));
    }

    @Override
    public void changed(int x, int y, int z) {
        changed.add(key(x, y, z));
    }

    /**
     * wallres (2026-11-25): the anchoring pass needs a floor under a wall and may use a ceiling over it. A map without any
     * stated (autoGround, the older tests) has a floor under and a ceiling over every wall column: the cell right below and
     * right above a wall block that is no wall is solid unless it is marked air. A map with autoGround off has only its
     * solids.
     */
    public boolean autoGround = true;
    final Set<Long> air = new HashSet<>();

    public void air(int x, int y, int z) {
        air.add(key(x, y, z));
        solids.remove(key(x, y, z));
    }

    @Override
    public boolean solid(int x, int y, int z) {
        long k = key(x, y, z);
        if (solids.contains(k) || housed.contains(k)) {
            return true;
        }
        return autoGround && !air.contains(k) && ax(x, y, z) < 0 && (ax(x, y + 1, z) >= 0 || ax(x, y - 1, z) >= 0);
    }

    /**
     * wallres2: a wall block taken away (mined, replaced), as the game does it: the six blocks round it get their new
     * layouts (PilotDrywallBlock.updateShape -> onPlace -> SoftWall.layoutChanged: SoftWallCore.exposeAbsent), then they
     * settle at the end of the tick (SoftWall.onServerTick -> SoftWallCore.settleAt).
     */
    public void remove(int x, int y, int z) {
        int[][] six = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
        Layout[] was = new Layout[6];
        for (int i = 0; i < 6; i++) {
            was[i] = layout(x + six[i][0], y + six[i][1], z + six[i][2]);
        }
        axis.remove(key(x, y, z));
        records.remove(key(x, y, z));
        java.util.List<int[]> seeds = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int nx = x + six[i][0], ny = y + six[i][1], nz = z + six[i][2];
            Layout now = layout(nx, ny, nz);
            if (now == null) {
                continue;
            }
            if (was[i] != null && was[i].key() != now.key()) {
                SoftWallCore.exposeAbsent(was[i], now, record(nx, ny, nz));
            }
            seeds.add(new int[]{nx, ny, nz});
        }
        SoftWallCore.settleAt(this, seeds);
    }

    /**
     * wallres3: a faithful mirror of vanilla BlockItem.place's decisions for one cell (BlockPlaceContext.canPlace ->
     * BlockState.canBeReplaced -> placeBlock -> Level.setBlock), for a pilot wall item (pilot true, along axis ax) or any
     * other full block. canPlace: the cell is empty, or a pilot wall with nothing left (PilotDrywallBlock.canBeReplaced:
     * SoftWallCore.vacant). For the pilot item into a vacant pilot cell, `fixed` false is the game before wallres3 (setBlock
     * of the same state changes nothing and returns false: "FAIL"; a new axis keeps the old block entity and its empty
     * record: "PLACED-EMPTY"), true is PilotWallItem.placeBlock now (the record made whole: "PLACED"). Another block into a
     * vacant pilot cell replaces it (the pilot block and its record removed, neighbours updated: remove()).
     */
    public String place(int x, int y, int z, boolean pilot, int ax, boolean fixed) {
        Layout here = layout(x, y, z);
        boolean empty = here == null && !solids.contains(key(x, y, z));
        boolean canPlace = empty || here != null && SoftWallCore.vacant(here, record(x, y, z));
        if (!canPlace) {
            return "REFUSED";
        }
        if (!pilot) {
            if (here != null) {
                remove(x, y, z);
            }
            solid(x, y, z, true);
            return "PLACED";
        }
        if (here == null) {
            wall(x, y, z, ax);
            java.util.List<int[]> seeds = new java.util.ArrayList<>();
            seeds.add(new int[]{x, y, z});
            SoftWallCore.settleAt(this, seeds);
            return "PLACED";
        }
        if (here.axis == ax && !fixed) {
            return "FAIL";
        }
        axis.put(key(x, y, z), ax);
        if (!fixed) {
            return "PLACED-EMPTY";
        }
        Record fresh = new Record();
        records.put(key(x, y, z), fresh);
        java.util.List<int[]> seeds = new java.util.ArrayList<>();
        seeds.add(new int[]{x, y, z});
        SoftWallCore.settleAt(this, seeds);
        return "PLACED";
    }

    public Iterable<long[]> walls() {
        java.util.List<long[]> out = new java.util.ArrayList<>();
        for (long k : axis.keySet()) {
            int x = (int) (k >> 42), y = (int) ((k >> 21) & 0x1FFFFF), z = (int) (k & 0x1FFFFF);
            x = (x << 11) >> 11;
            y = (y << 11) >> 11;
            z = (z << 11) >> 11;
            out.add(new long[]{x, y, z});
        }
        return out;
    }

    /** a bullet's whole segment through every wall block it crosses, in order (the game does this from Breakables.bulletPass) */
    public static final class Result {
        public double energy;
        public boolean stopped;
        public double[] stopAt;
        public int contacts;
        public String stopMat = "";
    }

    public Result shoot(double[] from, double[] to, SoftWallCore.Bullet b) {
        Result res = new Result();
        res.energy = b.pen;
        double[] d = {to[0] - from[0], to[1] - from[1], to[2] - from[2]};
        // the blocks crossed, in order (Amanatides-Woo), as BlockGetter.traverseBlocks walks them
        int x = (int) Math.floor(from[0]), y = (int) Math.floor(from[1]), z = (int) Math.floor(from[2]);
        int sx = d[0] > 0 ? 1 : d[0] < 0 ? -1 : 0, sy = d[1] > 0 ? 1 : d[1] < 0 ? -1 : 0, sz = d[2] > 0 ? 1 : d[2] < 0 ? -1 : 0;
        double tx = sx == 0 ? 9e9 : ((sx > 0 ? x + 1 : x) - from[0]) / d[0], ty = sy == 0 ? 9e9 : ((sy > 0 ? y + 1 : y) - from[1]) / d[1],
                tz = sz == 0 ? 9e9 : ((sz > 0 ? z + 1 : z) - from[2]) / d[2];
        double dx = sx == 0 ? 9e9 : 1 / Math.abs(d[0]), dy = sy == 0 ? 9e9 : 1 / Math.abs(d[1]), dz = sz == 0 ? 9e9 : 1 / Math.abs(d[2]);
        for (int guard = 0; guard < 4096; guard++) {
            Layout L = layout(x, y, z);
            if (L != null) {
                Record r = record(x, y, z);
                double[] f = {from[0] - x, from[1] - y, from[2] - z}, t = {to[0] - x, to[1] - y, to[2] - z};
                SoftWallCore.Shot s = SoftWallCore.shoot(L, r, f, t, res.energy);
                res.contacts += s.hits.size();
                SoftWallCore.applyBullet(this, x, y, z, s, b, false);
                res.energy = s.energy;
                if (s.stopped) {
                    res.stopped = true;
                    res.stopAt = new double[]{from[0] + d[0] * s.stopT, from[1] + d[1] * s.stopT, from[2] + d[2] * s.stopT};
                    res.stopMat = new String[]{"surface", "stud", "plate", "steel"}[s.stopIn.mat];
                    return res;
                }
            }
            if (Math.min(tx, Math.min(ty, tz)) > 1) {
                break;
            }
            if (tx <= ty && tx <= tz) {
                x += sx;
                tx += dx;
            } else if (ty <= tz) {
                y += sy;
                ty += dy;
            } else {
                z += sz;
                tz += dz;
            }
        }
        return res;
    }
}
