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
(''' *   <li>PART: the cell's place in the barricade (at most 3 wide and 3 high) for the X and the straps, and whether''',
''' *   <li>PART: the cell's place in the barricade (at most 4 wide and 3 high) for the X and the straps, and whether'''),
('''    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 71);''',
'''    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 119);'''),
('''    /** every place, indexed by PART: each size's cells row by row, a door's then a window's (as make_siege_assets) */''',
'''    /**
     * every place, indexed by PART (as make_siege_assets): each size's cells row by row, a door's then a window's, for
     * 1 to 3 wide, then the same for 4 wide (added after, so the others kept their numbers). Players put up 2 or 4
     * wide (the user); 1 wide is the zombie windows' displays (37, 38), 3 wide has no models (boards only).
     */'''),
('''        for (boolean window : new boolean[]{false, true}) {
            for (int w = 1; w <= 3; w++) {
                for (int h = 1; h <= 3; h++) {
                    for (int iy = 0; iy < h; iy++) {
                        for (int ix = 0; ix < w; ix++) {
                            PARTS.add(new Part(w, h, ix, iy, window));
                        }
                    }
                }
            }
        }''',
'''        for (int[] widths : new int[][]{{1, 2, 3}, {4}}) {
            for (boolean window : new boolean[]{false, true}) {
                for (int w : widths) {
                    for (int h = 1; h <= 3; h++) {
                        for (int iy = 0; iy < h; iy++) {
                            for (int ix = 0; ix < w; ix++) {
                                PARTS.add(new Part(w, h, ix, iy, window));
                            }
                        }
                    }
                }
            }
        }'''),
('''     * the cell's place from the run of barricade cells across it and up it (same facing, at most 3 each way); a''',
'''     * the cell's place from the run of barricade cells across it (at most 4) and up it (at most 3), same facing; a'''),
('''        while (left < 2 && same(level, pos.relative(u.getOpposite(), left + 1), f)) {
            left++;
        }
        while (right < 2 - left && same(level, pos.relative(u, right + 1), f)) {''',
'''        while (left < 3 && same(level, pos.relative(u.getOpposite(), left + 1), f)) {
            left++;
        }
        while (right < 3 - left && same(level, pos.relative(u, right + 1), f)) {'''),
])

patch('siege/Breakables.java', [
('''    /** All cells of the barricade at start: barricade cells facing the same way joined up, down or across (at most 3 x 3). */''',
'''    /** All cells of the barricade at start: barricade cells facing the same way joined up, down or across (at most 4 x 3). */'''),
('''        while (!todo.isEmpty() && out.size() < 9) {''', '''        while (!todo.isEmpty() && out.size() < 12) {'''),
])

patch('siege/Deploys.java', [
(''' *   <li>Barricade kit facing a doorway or window (up to 3 x 3): R6's barricade on the player's side, in the room
 *   cells in front of the opening, flush against it (BarricadeBlock), 3 s. A window keeps its glass.</li>''',
''' *   <li>Barricade kit facing a doorway or window 2 or 4 wide (the user; up to 3 high): R6's barricade on the
 *   player's side, in the room cells in front of the opening, flush against it (BarricadeBlock), 3 s. A window
 *   keeps its glass. Any other width is refused.</li>'''),
('''                List<BlockPos> hole = opening(level, c, facing.getClockWise().getAxis());
                if (hole == null) {
                    continue;
                }''',
'''                List<BlockPos> hole = opening(level, c, facing.getClockWise().getAxis());
                if (hole == null) {
                    continue;
                }
                long wide = hole.stream().mapToInt(o -> o.get(facing.getClockWise().getAxis())).distinct().count();
                if (wide != 2 && wide != 4) {
                    lastFail = "message.m6s.barricade.bad_width";
                    return null;
                }'''),
('''    /**
     * The opening (air or glass) containing start, at most 3 wide along `axis` and 3 high: solid frame at both ends
     * and above, something solid underneath, no full block in front or behind (a passage, not a niche).
     */''',
'''    /**
     * The opening (air or glass) containing start, at most 4 wide along `axis` and 3 high: solid frame at both ends
     * and above, something solid underneath, no full block in front or behind (a passage, not a niche).
     */'''),
('''        while (open(level.getBlockState(lo.relative(along.getOpposite()))) && width <= 3) {''',
'''        while (open(level.getBlockState(lo.relative(along.getOpposite()))) && width <= 4) {'''),
('''        while (open(level.getBlockState(hi.relative(along))) && width <= 3) {''',
'''        while (open(level.getBlockState(hi.relative(along))) && width <= 4) {'''),
('''        if (width > 3 || open(level.getBlockState(lo.relative(along.getOpposite()))) || open(level.getBlockState(hi.relative(along)))) {''',
'''        if (width > 4 || open(level.getBlockState(lo.relative(along.getOpposite()))) || open(level.getBlockState(hi.relative(along)))) {'''),
])
print('ok')
