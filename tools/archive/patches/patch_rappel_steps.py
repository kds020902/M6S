"""One-off: rappel on stepped walls (eaves over a lower storey's ledge: hang off the ledge's wall, the rope on the eaves'
outer face) and, from a roof, the edge at the feet wins over one aimed at further off."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "rappel/Rappel.java", [
    ("""    /** where a player could hook on right now (either side: the client asks it to show the hold): the edge aimed at, the edge looked out over, or the top of the wall faced */
    public static Start find(Player p) {
        Start s = fromAim(p);
        if (s == null) {
            s = fromAbove(p);
        }
        return s != null ? s : fromBelow(p);
    }""", """    /**
     * Where a player could hook on right now (either side: the client asks it for the prompt): standing at an edge
     * looking out, that edge (whatever the crosshair finds further off); else the edge aimed at (from above only the
     * one at the feet); else the top of the wall faced.
     */
    public static Start find(Player p) {
        Start s = fromAbove(p);
        if (s == null) {
            s = fromAim(p);
        }
        return s != null ? s : fromBelow(p);
    }"""),
    ("""    /** the bottom of the overhang in cell p (an eave's slab) */""",
     """    /** a body that spans the whole cell across (a full block, a slab, a step), not a shutter, rail or pane */
    private static boolean spans(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        var s = level.getBlockState(p).getCollisionShape(level, p);
        return !s.isEmpty() && s.min(Direction.Axis.X) < 0.01 && s.max(Direction.Axis.X) > 0.99
                && s.min(Direction.Axis.Z) < 0.01 && s.max(Direction.Axis.Z) > 0.99;
    }

    /**
     * Eaves b standing over a lower storey's ledge (a stepped wall: the upper storey set back under the eaves): the
     * row of the ledge's top, where the eaves' column meets that storey's wall with a drop in front of it; or
     * Integer.MIN_VALUE. Shutters and rails on the ledge don't count.
     */
    private static int ledgeUnder(net.minecraft.world.level.BlockGetter level, BlockPos b, Direction out) {
        for (int d = 2; d <= 8; d++) {
            BlockPos c = b.below(d);
            if (!spans(level, c)) {
                continue;
            }
            BlockPos o = c.relative(out);
            boolean drop = free(level, o) && free(level, o.below()) && free(level, o.below(2));
            return drop && !free(level, c.below()) ? c.getY() : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** the bottom of the overhang in cell p (an eave's slab) */"""),
    ("""     * The rope tied on edge block b, its outside toward `out`: the wall straight under it, or one in under it (eaves
     * sticking out, the head stops under them). From the roof the rappeller goes over and hangs at the top; from below
     * they hang where they are (no higher than the top), and must be near the wall.""",
     """     * The rope tied on edge block b, its outside toward `out`: the wall straight under it, or one in under it (eaves
     * sticking out, the head stops under them); eaves over a lower storey's ledge hang the rappeller off that storey's
     * wall, the outermost face, the rope on the eaves' outer face. From the roof the rappeller goes over and hangs at the
     * top; from below they hang where they are (no higher than the top), and must be near the wall."""),
    ("""        } else if (!free(level, b.relative(out.getOpposite()).below()) && free(level, b.relative(out))) {   // eaves, 1 deep
            h = new Hang(out, top, under(level, b) - 1.82, 1, false);
            col = Vec3.atBottomCenterOf(b);
        } else {""", """        } else if (!free(level, b.relative(out.getOpposite()).below()) && free(level, b.relative(out))) {   // eaves, 1 deep
            int ledge = ledgeUnder(level, b, out);
            if (ledge != Integer.MIN_VALUE) {      // over a ledge: off the lower storey's wall, the outline read at its top
                h = new Hang(out, top, under(level, b) - 1.82, 0, false, ledge - 1);
                col = Vec3.atBottomCenterOf(b.relative(out));
            } else {
                h = new Hang(out, top, under(level, b) - 1.82, 1, false);
                col = Vec3.atBottomCenterOf(b);
            }
        } else {"""),
    ("""        // from the roof: over the edge, at the top; from below: off the ground a little, no higher than the top
        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top""",
     """        // from the roof: over the edge, at the top; from below: pulled 1.5 off the ground, no higher than the top"""),
    ("""        boolean fromRoof = p.getY() >= b.getY() + 0.5;
        Direction out = hit.getDirection();""", """        boolean fromRoof = p.getY() >= b.getY() + 0.5;
        if (fromRoof) {   // from above only the edge being stood at: across within 2, its top within 1 of the feet
            double dx = Math.max(0, Math.max(b.getX() - p.getX(), p.getX() - b.getX() - 1));
            double dz = Math.max(0, Math.max(b.getZ() - p.getZ(), p.getZ() - b.getZ() - 1));
            double top = b.getY() + level.getBlockState(b).getCollisionShape(level, b).max(Direction.Axis.Y);
            if (Math.hypot(dx, dz) > 2 || Math.abs(top - p.getY()) > 1.05) {
                return null;
            }
        }
        Direction out = hit.getDirection();"""),
    ("""        Vec3 edge = anchor.subtract(n.scale(0.35 + h.lip())).with(Direction.Axis.Y, p.getY());""",
     """        Vec3 edge = anchor.subtract(n.scale(0.35 + (h.ledge() ? 1 : h.lip()))).with(Direction.Axis.Y, p.getY());"""),
])
patch(J + "rappel/RappelGeo.java", [
    ("""    /** The wall behind the held point ends in the hang's roof edge (its column opens up there, 3 free): no window, no wall going on up. */
    public static boolean anchorable(BlockGetter l, Hang h, Held held) {
        BlockPos col = held.column(h.refY());""", """    /**
     * The wall behind the held point ends in the hang's roof edge (its column opens up there, 3 free): no window, no wall
     * going on up. Over a ledge: the eaves stand right over the ledge's wall, with 3 free above them.
     */
    public static boolean anchorable(BlockGetter l, Hang h, Held held) {
        BlockPos col = held.column(h.refY());
        if (h.ledge()) {
            BlockPos e = col.atY(h.edgeTop() - 1);
            return !free(l, e) && free(l, e.above()) && free(l, e.above(2)) && free(l, e.above(3));
        }"""),
])
patch(J + "net/M6SNet.java", [
    ('private static final String VERSION = "5";', 'private static final String VERSION = "6";'),
])
print("rappel steps patched")
