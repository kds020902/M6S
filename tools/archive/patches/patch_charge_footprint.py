"""One-off: breach and hard breach charges are 1 x 1.5 blocks, sit where the player aimed and open the cells they cover."""
S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


patch("siege/ChargeEntity.java", [
    ("""    public static ChargeEntity place(ServerLevel level, BlockPos anchor, Direction face, Kind kind, Player owner) {""",
     """    /** a breach or hard breach charge on the wall: 1 block across, 1.5 up the wall (half sizes) */
    public static final double HALF_W = 0.5;
    public static final double HALF_H = 0.75;

    public static ChargeEntity place(ServerLevel level, BlockPos anchor, Direction face, Kind kind, Player owner, Vec3 aim) {"""),
    ("""        Vec3 c = Vec3.atCenterOf(anchor);
        e.setPos(c.x + face.getStepX() * 0.53, c.y + face.getStepY() * 0.53 - (face.getAxis() == Direction.Axis.Y ? 0 : 0.1), c.z + face.getStepZ() * 0.53);""",
     """        Vec3 c = kind == Kind.CLUSTER ? Vec3.atCenterOf(anchor).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5)
                : clamp(level, anchor, face, aim);
        e.setPos(c.x + face.getStepX() * 0.03, c.y + face.getStepY() * 0.03, c.z + face.getStepZ() * 0.03);"""),
    ("""    /** 0..1 of the hard breach's burn, from its age (the client draws the far-side cut line with this too) */""",
     """    /** The wall plane's (u, v) axes for a charge on `face`: v runs up the wall (north on floors and ceilings). */
    private static Direction[] uv(Direction face) {
        return switch (face.getAxis()) {
            case X -> new Direction[]{Direction.SOUTH, Direction.UP};
            case Z -> new Direction[]{Direction.EAST, Direction.UP};
            case Y -> new Direction[]{Direction.EAST, Direction.SOUTH};
        };
    }

    private static double along(Vec3 p, Direction d) {
        return p.x * d.getStepX() + p.y * d.getStepY() + p.z * d.getStepZ();
    }

    /**
     * The aim point on the face, moved just enough that the 1 x 1.5 charge stays on the wall: where an edge would hang
     * over a cell with no wall behind it, the charge slides back in.
     */
    private static Vec3 clamp(ServerLevel level, BlockPos anchor, Direction face, Vec3 aim) {
        Direction[] ax = uv(face);
        Vec3 c = aim;
        double[] half = {HALF_W, HALF_H};
        for (int k = 0; k < 2; k++) {
            Direction d = ax[k];
            double at = along(c, d);
            for (int side : new int[]{-1, 1}) {
                double edge = at + side * (half[k] - 1e-3);
                BlockPos cell = cellAt(anchor, d, (int) Math.floor(edge));
                if (level.getBlockState(cell).isAir()) {   // no wall there: pull the edge back to the last cell boundary
                    double bound = side < 0 ? Math.floor(edge) + 1 : Math.floor(edge);
                    at = bound - side * half[k];
                }
            }
            c = c.add(d.getStepX() * (at - along(c, d)), d.getStepY() * (at - along(c, d)), d.getStepZ() * (at - along(c, d)));
        }
        return c;
    }

    /** the anchor with its coordinate along axis direction d set to `coord` */
    private static BlockPos cellAt(BlockPos anchor, Direction d, int coord) {
        return switch (d.getAxis()) {
            case X -> new BlockPos(coord, anchor.getY(), anchor.getZ());
            case Y -> new BlockPos(anchor.getX(), coord, anchor.getZ());
            case Z -> new BlockPos(anchor.getX(), anchor.getY(), coord);
        };
    }

    /**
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
    }

    /** the hole as a rectangle in the wall plane: centre (u, v) and half sizes, for the far-side cut line and sparks */
    public static double[] holeRect(Vec3 centre, Direction face) {
        int[] h = hole(centre, face);
        return new double[]{(h[0] + h[1] + 1) / 2.0, (h[2] + h[3] + 1) / 2.0, (h[1] - h[0] + 1) / 2.0, (h[3] - h[2] + 1) / 2.0};
    }

    /** 0..1 of the hard breach's burn, from its age (the client draws the far-side cut line with this too) */"""),
    ("""        Direction face = face();
        Vec3 far = Vec3.atCenterOf(anchor).subtract(face.getStepX() * 0.58, face.getStepY() * 0.58, face.getStepZ() * 0.58);
        Vec3[] uv = planeAxes(face);
        float b = burn(0);
        for (int i = 0; i < 2; i++) {
            Vec3 p = far.add(cutPoint(uv, random.nextFloat() * b));""",
     """        Direction face = face();
        Vec3 far = farCentre(position(), face).subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = holeRect(position(), face);
        float b = burn(0);
        for (int i = 0; i < 2; i++) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));"""),
    ("""        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, random.nextFloat() * b));""",
     """        if (tickCount % 6 == 0) {
            Vec3 p = far.add(cutPoint(uv, r, random.nextFloat() * b));"""),
    ("""    /**
     * A point on the hard breach's cut: the outline of the 3 x 3 panel, burning outwards from the middle of each
     * side; t 0..1 runs along it.
     */
    public static Vec3 cutPoint(Vec3[] uv, float t) {
        int side = Math.min(3, (int) (t * 4));
        float s = (t * 4 - side) * 1.5f * (Math.floorMod((int) (t * 97), 2) == 0 ? 1 : -1);
        double h = 1.45;
        return switch (side) {
            case 0 -> uv[0].scale(s).add(uv[1].scale(h));
            case 1 -> uv[0].scale(h).add(uv[1].scale(s));
            case 2 -> uv[0].scale(s).add(uv[1].scale(-h));
            default -> uv[0].scale(-h).add(uv[1].scale(s));
        };
    }""",
     """    /**
     * The far face of the wall, level with the hole's centre: the charge sits 0.03 off the near face of a 1-block
     * wall, and the hole rectangle is measured from here.
     */
    public static Vec3 farCentre(Vec3 charge, Direction face) {
        double[] r = holeRect(charge, face);
        Vec3[] uv = planeAxes(face);
        Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        Vec3 onFar = charge.subtract(n.scale(1.03));
        Vec3 flat = onFar.subtract(uv[0].scale(onFar.dot(uv[0]))).subtract(uv[1].scale(onFar.dot(uv[1])));
        return flat.add(uv[0].scale(r[0])).add(uv[1].scale(r[1]));
    }

    /**
     * A point on the hard breach's cut: the outline of the hole, burning outwards from the middle of each side;
     * t 0..1 runs along it. rect = {u, v, half u, half v}; the point is relative to the far centre.
     */
    public static Vec3 cutPoint(Vec3[] uv, double[] rect, float t) {
        int side = Math.min(3, (int) (t * 4));
        double f = (t * 4 - side) * (Math.floorMod((int) (t * 97), 2) == 0 ? 1 : -1);
        double hu = rect[2] - 0.05, hv = rect[3] - 0.05;
        return switch (side) {
            case 0 -> uv[0].scale(f * hu).add(uv[1].scale(hv));
            case 1 -> uv[0].scale(hu).add(uv[1].scale(f * hv));
            case 2 -> uv[0].scale(f * hu).add(uv[1].scale(-hv));
            default -> uv[0].scale(-hu).add(uv[1].scale(f * hv));
        };
    }"""),
    ("""        return switch (face.getAxis()) {
            case X -> new Vec3[]{new Vec3(0, 0, 1), new Vec3(0, 1, 0)};
            case Y -> new Vec3[]{new Vec3(1, 0, 0), new Vec3(0, 0, 1)};
            case Z -> new Vec3[]{new Vec3(1, 0, 0), new Vec3(0, 1, 0)};
        };""", """        Direction[] d = uv(face);
        return new Vec3[]{new Vec3(d[0].getStepX(), d[0].getStepY(), d[0].getStepZ()), new Vec3(d[1].getStepX(), d[1].getStepY(), d[1].getStepZ())};"""),
    ("""        return super.getBoundingBoxForCulling().inflate(kind() == Kind.HARD ? 2.0 : 1.0);""",
     """        return super.getBoundingBoxForCulling().inflate(kind() == Kind.HARD ? 2.2 : 1.2);"""),
])
s = open(S + "siege/ChargeEntity.java", encoding="utf-8").read()
i = s.index("    private void detonate(ServerLevel level) {")
print(s[i:i + 900])
