"""One-off (user): the hard breach's far-side burn (the glowing cut line, the sparks and drips) is drawn at the
device's own frame, straight through the wall from where the charge sits, on the wall's real far face (as deep as
the m6s wall behind it is, at most the hole's 3). The hole itself is unchanged."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("siege/ChargeEntity.java", [
    ("""    /**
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

""", ""),
    ("""    /** the hole as a rectangle in the wall plane: centre (u, v) and half sizes, for the far-side cut line and sparks */
    public static double[] holeRect(Vec3 centre, Direction face) {
        int[] h = hole(centre, face);
        return new double[]{(h[0] + h[1] + 1) / 2.0, (h[2] + h[3] + 1) / 2.0, (h[1] - h[0] + 1) / 2.0, (h[3] - h[2] + 1) / 2.0};
    }
""", """    /** the hard breach's frame as placed (its border, half across and half up the face): the far-side burn's outline */
    public static final double FRAME_U = 0.475, FRAME_V = 0.725;

    /**
     * How many blocks thick the wall is behind the charge's centre: its own cell and the full M6S blocks behind it, at
     * most the hole's 3 (either side's world: the client draws by it).
     */
    public int wallDepth() {
        Direction face = face();
        BlockPos c = centreCell(position(), face);
        int d = 1;
        while (d < 3) {
            BlockPos p = c.relative(face.getOpposite(), d);
            BlockState s = level().getBlockState(p);
            net.minecraft.resources.ResourceLocation id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock());
            if (id == null || !M6S.MODID.equals(id.getNamespace()) || !s.isCollisionShapeFullBlock(level(), p)) {
                break;
            }
            d++;
        }
        return d;
    }

    /** the charge's frame centre straight through the wall, on its far face */
    public Vec3 farFrame() {
        Direction f = face();
        return position().subtract(new Vec3(f.getStepX(), f.getStepY(), f.getStepZ()).scale(0.03 + wallDepth()));
    }
"""),
    ("""        Direction face = face();
        Vec3 far = farCentre(position(), face).subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = holeRect(position(), face);
        float b = burn(0);""", """        Direction face = face();
        Vec3 far = farFrame().subtract(face.getStepX() * 0.06, face.getStepY() * 0.06, face.getStepZ() * 0.06);
        Vec3[] uv = planeAxes(face);
        double[] r = {0, 0, FRAME_U, FRAME_V};
        float b = burn(0);"""),
    ("""    /**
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
        double hu = rect[2] - 0.05, hv = rect[3] - 0.05;""", """    /**
     * A point on the hard breach's cut: the outline of its frame, burning outwards from the middle of each side;
     * t 0..1 runs along it. rect = {u, v, half u, half v}; the point is relative to the far frame's centre.
     */
    public static Vec3 cutPoint(Vec3[] uv, double[] rect, float t) {
        int side = Math.min(3, (int) (t * 4));
        double f = (t * 4 - side) * (Math.floorMod((int) (t * 97), 2) == 0 ? 1 : -1);
        double hu = rect[2], hv = rect[3];"""),
    ("""        return super.getBoundingBoxForCulling().inflate(kind() == Kind.HARD ? 2.2 : 1.2);""",
     """        return super.getBoundingBoxForCulling().inflate(kind() == Kind.HARD ? 3.5 : 1.2);   // up to 3 blocks of wall"""),
])

patch("client/GadgetRenderer.java", [
    ("""    /**
     * Thermite's tell: the outline of the hole it will open glowing orange on the far face of the wall, each side
     * burning out from its middle to the corners as the charge burns. Drawn just off the far face, so from the near
     * side the wall hides it.
     */""", """    /**
     * Thermite's tell: the outline of its frame glowing orange on the far face of the wall, straight through from where
     * it sits (as wide and high as the device), each side burning out from its middle to the corners as the charge
     * burns. Drawn just off the far face, so from the near side the wall hides it. (The hole it opens is bigger.)
     */"""),
    ("""        Vec3 far = ChargeEntity.farCentre(c.position(), face).subtract(n.scale(0.012)).subtract(c.position());
        Vec3[] uv = ChargeEntity.planeAxes(face);
        double[] r = ChargeEntity.holeRect(c.position(), face);""", """        Vec3 far = c.farFrame().subtract(n.scale(0.012)).subtract(c.position());
        Vec3[] uv = ChargeEntity.planeAxes(face);"""),
    ("""        double hu = r[2] - 0.04, hv = r[3] - 0.04, w = 0.06, grow = Math.min(1f, b * 1.25f);""",
     """        double hu = ChargeEntity.FRAME_U, hv = ChargeEntity.FRAME_V, w = 0.06, grow = Math.min(1f, b * 1.25f);"""),
    ("""        // a faint heat glow over the hole""", """        // a faint heat glow inside it"""),
])
print("hard breach frame patched")
