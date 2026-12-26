"""One-off: 3 x 3 floor hatches (HatchBlock SIZE 2|3, QUAD with the edges' middles and the centre) as one unit, one
steel plate with one ram and lever in the centre cell; and rappel spots outdoors only (open sky over the edge and
over the drop)."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/ReinforcedWallBlock.java", [
    ("""import net.minecraft.world.level.block.state.properties.EnumProperty;
""", """import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
"""),
    (""" * up (RAM, also worked out by itself). A floor plate has its ram lying flat in the middle (of the whole 2 x 2).""",
     """ * up (RAM, also worked out by itself). A floor plate has its ram lying flat in the middle (of the whole 2 x 2, or
 * on the centre cell of a 3 x 3)."""),
    ("""    /** a steel floor made from a 2 x 2 hatch keeps its corner: one big plate, one unit for the hard breach */
    public static final EnumProperty<HatchBlock.Quad> QUAD = HatchBlock.QUAD;""",
     """    /** a steel floor made from a big hatch keeps its place in it (QUAD, SIZE 2 or 3): one big plate, one unit for the hard breach */
    public static final EnumProperty<HatchBlock.Quad> QUAD = HatchBlock.QUAD;
    public static final IntegerProperty SIZE = HatchBlock.SIZE;"""),
    (""".setValue(QUAD, HatchBlock.Quad.SINGLE).setValue(SIDE, Side.SINGLE).setValue(RAM, Ram.NONE));""",
     """.setValue(QUAD, HatchBlock.Quad.SINGLE).setValue(SIZE, 2).setValue(SIDE, Side.SINGLE).setValue(RAM, Ram.NONE));"""),
    ("""        builder.add(FACING, PART, QUAD, SIDE, RAM);""", """        builder.add(FACING, PART, QUAD, SIZE, SIDE, RAM);"""),
])
patch(J + "siege/Breakables.java", [
    ("""    /** a 2 x 2 hatch, wooden or steel: its four cells (empty if pos is not part of one) */""",
     """    /** a big hatch (2 x 2 or 3 x 3), wooden or steel: its cells (empty if pos is not part of one) */"""),
    ("""            return HatchBlock.square(level, pos, s.getValue(HatchBlock.QUAD), x -> x.getBlock() instanceof HatchBlock);""",
     """            return HatchBlock.square(level, pos, s.getValue(HatchBlock.QUAD), s.getValue(HatchBlock.SIZE), x -> x.getBlock() instanceof HatchBlock);"""),
    ("""            return HatchBlock.square(level, pos, s.getValue(ReinforcedWallBlock.QUAD),""",
     """            return HatchBlock.square(level, pos, s.getValue(ReinforcedWallBlock.QUAD), s.getValue(ReinforcedWallBlock.SIZE),"""),
    ("""    /** A unit (barricade or 2 x 2 hatch) takes the hit: one pool of hp, one crack stage on every cell. */""",
     """    /** A unit (barricade or big hatch) takes the hit: one pool of hp, one crack stage on every cell. */"""),
])
patch(J + "siege/Deploys.java", [
    (""" *   looking down at a wooden floor or hatch: a 2 x 2 patch, 2 s.""", """ *   looking down at a wooden floor or hatch: a 2 x 2 patch (a big hatch whole, 3 x 3 too), 2 s."""),
    ("""            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its corners carry over
            boolean square = plan.kind == Kind.FLOOR && squarePatch(plan.cells);
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                quads.add(was.getBlock() instanceof HatchBlock ? was.getValue(HatchBlock.QUAD)
                        : square ? corner(plan.cells, c) : HatchBlock.Quad.SINGLE);   // floorboards: one plate over a 2 x 2 too
            }""", """            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its places carry over
            List<Integer> sizes = new ArrayList<>();
            boolean square = plan.kind == Kind.FLOOR && squarePatch(plan.cells);
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                boolean hatch = was.getBlock() instanceof HatchBlock;
                quads.add(hatch ? was.getValue(HatchBlock.QUAD)
                        : square ? corner(plan.cells, c) : HatchBlock.Quad.SINGLE);   // floorboards: one plate over a 2 x 2 too
                sizes.add(hatch ? was.getValue(HatchBlock.SIZE) : 2);
            }"""),
    ("""                        .setValue(ReinforcedWallBlock.QUAD, quads.get(i))""",
     """                        .setValue(ReinforcedWallBlock.QUAD, quads.get(i)).setValue(ReinforcedWallBlock.SIZE, sizes.get(i))"""),
    ("""     * join a wall); or the wooden floor/hatch looked down at: a 2 x 2 patch of floorboards and hatches only.""",
     """     * join a wall); or the wooden floor/hatch looked down at: a 2 x 2 patch of floorboards and hatches only, a big
     * hatch (2 x 2 or 3 x 3) whole."""),
    ("""            if (hatch.size() == 4) {   // a big hatch is reinforced whole""",
     """            if (hatch.size() >= 4) {   // a big hatch is reinforced whole"""),
])
patch(J + "client/DeployClient.java", [
    ("""    private static final ResourceLocation TIPS_FLOOR_BIG = ghost("tips_floor_big");""",
     """    private static final ResourceLocation TIPS_FLOOR_BIG = ghost("tips_floor_big");
    /** a 3 x 3 plate, drawn from its centre cell (models reach a block each way at most) */
    private static final ResourceLocation FLOOR_BIG3 = ghost("floor_big3");
    private static final ResourceLocation BOLTS_BIG3 = ghost("bolts_big3");
    private static final ResourceLocation TIPS_FLOOR_BIG3 = ghost("tips_floor_big3");"""),
    ("""     * tips show under the floor). One plate over an exact 2 x 2, otherwise one per cell.""",
     """     * tips show under the floor). One plate over an exact 2 x 2 or 3 x 3 (its ram on the centre cell), otherwise one
     * per cell."""),
    ("""        BlockPos nw = square(d.cells);
        if (nw != null) {""", """        BlockPos nw = square(d.cells, 3);
        if (nw != null) {
            BlockPos c = nw.offset(1, 0, 1);
            int light = LevelRenderer.getLightColor(mc.level, c.above());
            plate(mc, ps, buffers, cam, c, 0.5, drop, open * Math.max(0.05f, keep), FLOOR_BIG3, light);
            if (ram) {
                floorRam(mc, ps, buffers, cam, c, 0.5, angle, FLOOR_RAM_SINGLE, FLOOR_LEVER_SINGLE, light);
            }
            if (seat > 0) {
                plate(mc, ps, buffers, cam, c, 0.5, (1 - seat) * 0.15, 1, BOLTS_BIG3, light);
                plate(mc, ps, buffers, cam, c, 0.5, 0, 1, TIPS_FLOOR_BIG3, LevelRenderer.getLightColor(mc.level, c.below()));
            }
            return;
        }
        nw = square(d.cells, 2);
        if (nw != null) {"""),
    ("""    /** the north-west cell of four cells making an exact 2 x 2, or null */
    private static BlockPos square(List<BlockPos> cells) {
        if (cells.size() != 4) {
            return null;
        }
        int x = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (BlockPos p : cells) {
            x = Math.min(x, p.getX());
            z = Math.min(z, p.getZ());
        }
        BlockPos nw = new BlockPos(x, cells.get(0).getY(), z);
        return cells.contains(nw) && cells.contains(nw.east()) && cells.contains(nw.south()) && cells.contains(nw.east().south()) ? nw : null;
    }""", """    /** the north-west cell of cells making an exact n x n, or null */
    private static BlockPos square(List<BlockPos> cells, int n) {
        if (cells.size() != n * n) {
            return null;
        }
        int x = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (BlockPos p : cells) {
            x = Math.min(x, p.getX());
            z = Math.min(z, p.getZ());
        }
        BlockPos nw = new BlockPos(x, cells.get(0).getY(), z);
        for (int dz = 0; dz < n; dz++) {
            for (int dx = 0; dx < n; dx++) {
                if (!cells.contains(nw.offset(dx, 0, dz))) {
                    return null;
                }
            }
        }
        return nw;
    }"""),
])
patch(J + "rappel/Rappel.java", [
    ("""    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {
        if (free(level, b) || !free(level, b.above()) || !free(level, b.above(2)) || !free(level, b.above(3))) {
            return null;
        }""", """    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {
        if (free(level, b) || !free(level, b.above()) || !free(level, b.above(2)) || !free(level, b.above(3))) {
            return null;
        }
        // outdoors only: open sky over the edge and over the drop in front of it (no stairwell, hole, gallery or sill
        // inside the house: a ceiling or a roof is over those)
        if (!sky(level, b) || !sky(level, b.relative(out))) {
            return null;
        }"""),
    ("""    /** the bottom of the overhang in cell p (an eave's slab) */""",
     """    /** how far up a rappel spot must see the sky */
    private static final int SKY = 24;

    /** nothing with a body over p for SKY blocks (or up to the build height) */
    private static boolean sky(net.minecraft.world.level.Level level, BlockPos p) {
        int top = Math.min(p.getY() + SKY, level.getMaxBuildHeight());
        for (BlockPos.MutableBlockPos m = p.mutable().move(Direction.UP); m.getY() < top; m.move(Direction.UP)) {
            if (!free(level, m)) {
                return false;
            }
        }
        return true;
    }

    /** the bottom of the overhang in cell p (an eave's slab) */"""),
])
print("hatch3 + rappel sky patched")
