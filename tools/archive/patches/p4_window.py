ROOT = 'E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/'


def patch(path, pairs):
    p = ROOT + path
    s = open(p, encoding='utf-8').read()
    for a, b in pairs:
        n = s.count(a)
        assert n == 1, (path, n, a[:80])
        s = s.replace(a, b)
    open(p, 'w', encoding='utf-8', newline='\n').write(s)


patch('siege/BarricadeBlock.java', [
(''' * It goes on the defenders' side of a door or window: in the room cell in front of the opening, a thin panel flush
 * against the opening's face (FACING points out through it). A window keeps its glass and the panel hangs a little
 * below the sill; a door's lowest board is left out, a gap that drones drive under.''',
''' * It goes on the defenders' side of a door or window: in the room cell in front of the opening, a thin panel flush
 * against the opening's face (FACING points out through it). A window keeps its glass and the panel hangs half a
 * block below the sill (two boards' worth, on its bottom row's board 0; the user's call); a door's lowest board is
 * left out, a gap that drones drive under.'''),
(''' *   <li>PART: the cell's place in the barricade (at most 3 wide and 3 high) for the X and the straps, worked out from
 *   its neighbours, so a fill of `m6s:barricade[facing=..]` over a doorway's room side gets it right; a window's
 *   bottom row has its own values for the skirt below the sill.</li>''',
''' *   <li>PART: the cell's place in the barricade (at most 3 wide and 3 high) for the X and the straps, and whether
 *   it is a window's (its panel runs on down over the skirt), worked out from its neighbours and what is under the
 *   bottom row, so a fill of `m6s:barricade[facing=..]` over an opening's room side gets it right.</li>'''),
('''    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 53);''',
'''    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 71);'''),
('''    /**
     * A cell's place: the barricade's size, the cell's column (from the defenders' left as they face out) and row
     * (from the bottom); low: a window's bottom row, with its skirt below the sill.
     */
    public record Part(int w, int h, int ix, int iy, boolean low) {
    }

    /** every place, indexed by PART: each size's cells row by row, then each size's window bottom row (as make_siege_assets) */''',
'''    /**
     * A cell's place: the barricade's size, the cell's column (from the defenders' left as they face out) and row
     * (from the bottom), and whether it is a window's.
     */
    public record Part(int w, int h, int ix, int iy, boolean window) {
        /** a window's bottom row: the skirt hangs under it */
        public boolean low() {
            return window && iy == 0;
        }
    }

    /** every place, indexed by PART: each size's cells row by row, a door's then a window's (as make_siege_assets) */'''),
('''        for (int w = 1; w <= 3; w++) {
            for (int h = 1; h <= 3; h++) {
                for (int iy = 0; iy < h; iy++) {
                    for (int ix = 0; ix < w; ix++) {
                        PARTS.add(new Part(w, h, ix, iy, false));
                    }
                }
            }
        }
        for (int w = 1; w <= 3; w++) {
            for (int h = 1; h <= 3; h++) {
                for (int ix = 0; ix < w; ix++) {
                    PARTS.add(new Part(w, h, ix, 0, true));
                }
            }
        }''',
'''        for (boolean window : new boolean[]{false, true}) {
            for (int w = 1; w <= 3; w++) {
                for (int h = 1; h <= 3; h++) {
                    for (int iy = 0; iy < h; iy++) {
                        for (int ix = 0; ix < w; ix++) {
                            PARTS.add(new Part(w, h, ix, iy, window));
                        }
                    }
                }
            }
        }'''),
('''    public static int index(int w, int h, int ix, int iy, boolean low) {
        return INDEX.get(new Part(w, h, ix, iy, low && iy == 0));
    }''',
'''    public static int index(int w, int h, int ix, int iy, boolean window) {
        return INDEX.get(new Part(w, h, ix, iy, window));
    }'''),
('''    /** the cell's place from the run of barricade cells across it and up it (same facing, at most 3 each way) */
    public static BlockState shaped(BlockGetter level, BlockPos pos, BlockState s) {''',
'''    /**
     * the cell's place from the run of barricade cells across it and up it (same facing, at most 3 each way); a
     * window's when it is open under the run's bottom (a door's stands on the floor)
     */
    public static BlockState shaped(BlockGetter level, BlockPos pos, BlockState s) {'''),
('''        return s.setValue(PART, index(left + right + 1, down + up + 1, left, down, part(s).low()));
    }''',
'''        BlockPos under = pos.below(down + 1);
        boolean window = level.getBlockState(under).getCollisionShape(level, under).isEmpty();
        return s.setValue(PART, index(left + right + 1, down + up + 1, left, down, window));
    }'''),
('''    /**
     * Put up (over air, or a torn-down one's straps) as a fill or setblock leaves it (the default place and all
     * boards): its place from its neighbours, and a bottom cell a door's (the floor right under it: its lowest board
     * left out) or a window's (open under it: the skirt). A deploy sets these itself. Nothing the last one here took
     * carries over.
     */''',
'''    /**
     * Put up (over air, or a torn-down one's straps) as a fill or setblock leaves it (the default place and all
     * boards): its place from its neighbours and a door's bottom cell without its lowest board (the floor right under
     * it; a window's, open under it, has the skirt). A deploy sets these itself. Nothing the last one here took
     * carries over.
     */'''),
('''        if (fresh && part(s).iy() == 0) {
            Part p = part(s);
            boolean open = level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
            s = open ? s.setValue(PART, index(p.w(), p.h(), p.ix(), 0, true)) : s.setValue(BOARDS[0], false);
        }''',
'''        if (fresh && part(s).iy() == 0 && !part(s).window()) {
            s = s.setValue(BOARDS[0], false);
        }'''),
('''            BlockState s = base.setValue(FACING, facing).setValue(HOLED, false)
                    .setValue(PART, index(hi - lo + 1, y1 - y0 + 1, ix, iy, window && iy == 0));''',
'''            BlockState s = base.setValue(FACING, facing).setValue(HOLED, false)
                    .setValue(PART, index(hi - lo + 1, y1 - y0 + 1, ix, iy, window));'''),
])
print('ok')
