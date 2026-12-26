"""One-off: unbreakable inner-wall look-alikes, and charges open a 3 x 3 x depth box (hard 3, breach 2)."""
import os

S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


# ---- inner solid walls
patch("siege/SolidWallBlock.java", [
    ("""public class SolidWallBlock extends Block {
    public SolidWallBlock(Properties props) {
        super(props);
    }
}""", """public class SolidWallBlock extends Block {
    /** an outer wall (siding, brick) rather than an inner one: the charge's refusal says so */
    public final boolean outer;

    public SolidWallBlock(boolean outer, Properties props) {
        super(props);
        this.outer = outer;
    }
}"""),
    (""" * An outer wall that looks like the breakable siding or brick but never breaks: bullets stop on it (not in
 * tacz:bullet_ignore), and charges, blasts, melee and reinforcement leave it alone.""",
     """ * A wall that looks like a breakable one (outer siding or brick, inner drywall or wallpaper) but never breaks: bullets
 * stop on it (not in tacz:bullet_ignore), and charges, blasts, melee and reinforcement leave it alone. On the R6
 * House blueprints only the yellow-and-black walls break; the rest of the walls are these."""),
])
patch("siege/Siege.java", [
    ("""    /** outer walls: the siding and brick look, unbreakable */
    public static final String[] SOLID = {"siding_white_solid", "siding_blue_solid", "brick_wall_solid"};""",
     """    /** unbreakable walls with the look of the breakable ones: outer siding and brick, inner drywall and wallpaper */
    public static final String[] SOLID = {"siding_white_solid", "siding_blue_solid", "brick_wall_solid", "drywall_white_solid",
            "drywall_cream_solid", "drywall_sage_solid", "drywall_blue_solid", "wallpaper_red_solid", "wallpaper_green_solid"};"""),
    ("""            boolean brick = id.startsWith("brick");
            SOLID_WALLS.put(id, BLOCKS.register(id, () -> new SolidWallBlock(BlockBehaviour.Properties.of()""",
     """            boolean brick = id.startsWith("brick");
            boolean outer = brick || id.startsWith("siding");
            SOLID_WALLS.put(id, BLOCKS.register(id, () -> new SolidWallBlock(outer, BlockBehaviour.Properties.of()"""),
])
patch("siege/GadgetItem.java", [
    ("""        if (target.getBlock() instanceof SolidWallBlock) {
            return "outer_wall";
        }""", """        if (target.getBlock() instanceof SolidWallBlock w) {
            return w.outer ? "outer_wall" : "solid_wall";
        }"""),
])

# ---- charges: a 3 x 3 x depth box from the cell under the charge's centre, into the wall
patch("siege/ChargeEntity.java", [
    ("""    /**
     * The cells a charge centred at `centre` opens in the wall layer behind its face: the ones its 1 x 1.5 footprint
     * covers, and at least 2 x 2 so a player fits through (a footprint inside one column takes the column next to it,
     * on the side of the centre). Returns {u0, u1, v0, v1} cell coordinates.
     */
    public static int[] hole(Vec3 centre, Direction face) {
        Direction[] ax = uv(face);
        double[] half = {HALF_W, HALF_H};
        int[] out = new int[4];
        for (int k = 0; k < 2; k++) {
            double at = along(centre, ax[k]);
            int lo = (int) Math.floor(at - half[k] + 1e-3);
            int hi = (int) Math.floor(at + half[k] - 1e-3);
            if (hi == lo) {
                if (at - Math.floor(at) < 0.5) {
                    lo--;
                } else {
                    hi++;
                }
            }
            out[2 * k] = lo;
            out[2 * k + 1] = hi;
        }
        return out;
    }

    /** the hole's cells in the wall layer (behind the face) */
    private List<BlockPos> holeCells() {
        Direction face = face();
        Direction[] ax = uv(face);
        int[] h = hole(position(), face);
        List<BlockPos> cells = new ArrayList<>();
        for (int a = h[0]; a <= h[1]; a++) {
            for (int b = h[2]; b <= h[3]; b++) {
                cells.add(cellAt(cellAt(anchor, ax[0], a), ax[1], b));
            }
        }
        return cells;
    }""", """    /** the wall cell right behind the charge's centre (the aim point) */
    private static BlockPos centreCell(Vec3 centre, Direction face) {
        return BlockPos.containing(centre.subtract(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5));
    }

    /**
     * The face of the box a charge centred at `centre` opens: 3 x 3 cells around the cell under its centre.
     * Returns {u0, u1, v0, v1} cell coordinates.
     */
    public static int[] hole(Vec3 centre, Direction face) {
        Direction[] ax = uv(face);
        BlockPos c = centreCell(centre, face);
        int cu = c.getX() * ax[0].getStepX() + c.getY() * ax[0].getStepY() + c.getZ() * ax[0].getStepZ();
        int cv = c.getX() * ax[1].getStepX() + c.getY() * ax[1].getStepY() + c.getZ() * ax[1].getStepZ();
        return new int[]{cu - 1, cu + 1, cv - 1, cv + 1};
    }

    /** The box: 3 wide x 3 high around the cell under the centre, `depth` cells into the wall away from the player. */
    private List<BlockPos> holeCells(int depth) {
        Direction face = face();
        Direction[] ax = uv(face);
        BlockPos c = centreCell(position(), face);
        List<BlockPos> cells = new ArrayList<>();
        for (int d = 0; d < depth; d++) {
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    cells.add(c.relative(face.getOpposite(), d).relative(ax[0], a).relative(ax[1], b));
                }
            }
        }
        return cells;
    }"""),
    ("""    /** Open the cells under the charge (steel too for the hard breach). */
    private void openHole(ServerLevel level, boolean steel) {
        for (BlockPos p : holeCells()) {""", """    /**
     * Open the box under the charge: breakable cells (a barricade or 2 x 2 hatch it touches goes whole), steel too
     * for the hard breach; solid walls never.
     */
    private void openHole(ServerLevel level, boolean steel, int depth) {
        for (BlockPos p : holeCells(depth)) {"""),
    ("""                openHole(level, false);""", """                openHole(level, false, 2);"""),
    ("""                openHole(level, true);""", """                openHole(level, true, 3);"""),
])

# ---- assets: names, models, refusal text
p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()


def rep(old, new):
    global s
    assert s.count(old) == 1, old[:90]
    s = s.replace(old, new)


rep('''SOLID = {"siding_white_solid": "siding_white", "siding_blue_solid": "siding_blue", "brick_wall_solid": "brick_wall"}''',
    '''SOLID = {"siding_white_solid": "siding_white", "siding_blue_solid": "siding_blue", "brick_wall_solid": "brick_wall",
         "drywall_white_solid": "drywall_white", "drywall_cream_solid": "drywall_cream", "drywall_sage_solid": "drywall_sage",
         "drywall_blue_solid": "drywall_blue", "wallpaper_red_solid": "wallpaper_red", "wallpaper_green_solid": "wallpaper_green"}''')
rep('''    "brick_wall_solid": ("Brick wall (outer wall)", "벽돌 외벽 (안 부서짐)"),''',
    '''    "brick_wall_solid": ("Brick wall (outer wall)", "벽돌 외벽 (안 부서짐)"),
    "drywall_white_solid": ("Drywall (white, unbreakable)", "석고벽 (흰색·안 부서짐)"),
    "drywall_cream_solid": ("Drywall (cream, unbreakable)", "석고벽 (크림·안 부서짐)"),
    "drywall_sage_solid": ("Drywall (sage, unbreakable)", "석고벽 (세이지·안 부서짐)"),
    "drywall_blue_solid": ("Drywall (blue, unbreakable)", "석고벽 (파랑·안 부서짐)"),
    "wallpaper_red_solid": ("Wallpaper wall (red, unbreakable)", "벽지 벽 (빨강·안 부서짐)"),
    "wallpaper_green_solid": ("Wallpaper wall (green, unbreakable)", "벽지 벽 (초록·안 부서짐)"),''')
rep('''    "message.m6s.gadget.occupied":''',
    '''    "message.m6s.gadget.solid_wall": ("This wall can't be breached · put it on a breakable wall",
                                      "이 벽은 뚫을 수 없어요 · 부서지는 벽에 붙이세요"),
    "message.m6s.gadget.occupied":''')
open(p, "w", encoding="utf-8").write(s)
print("solid inner + box patched")
