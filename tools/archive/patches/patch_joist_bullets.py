"""One-off (user): a floor joist stops bullets on its steel I-beams (the model's boxes, for each axis) and lets them
through the gaps only, in TACZ's block ray trace, tacz-tweaks' pierce and our bulletPass walk; out of bullet_ignore.
Its walkable top collision, sight and light stay as they were."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
T = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/FloorJoistsBlock.java", [
    (""" * from the neighbours; the model shows the two sides across `axis`). Walked on (a thin layer at the top, so nobody falls through), seen, lit and shot through
 * (Breakables.bulletPasses), never reinforced or broken further.""", """ * from the neighbours; the model shows the two sides across `axis`). Walked on (a thin layer at the top, so nobody
 * falls through), seen and lit through; bullets stop on the beams like on steel and go on through the gaps
 * ({@link #bulletShape}), never reinforced or broken further."""),
    ("""    /** aimed at: the beams' depth */
    private static final VoxelShape OUTLINE = Block.box(0, 8, 0, 16, 16, 16);""", """    /** aimed at: the beams' depth */
    private static final VoxelShape OUTLINE = Block.box(0, 8, 0, 16, 16, 16);
    /** the I-beams as the model draws them (make_siege_assets' ibeam), for boards along x (beams along z) and along z */
    private static final VoxelShape BEAMS_X = beams(false), BEAMS_Z = beams(true);

    private static VoxelShape beams(boolean alongX) {
        VoxelShape v = Shapes.empty();
        for (double c : new double[]{4, 12}) {
            // top flange, web, bottom flange
            for (double[] b : new double[][]{{c - 1.5, c + 1.5, 15, 16}, {c - 0.5, c + 0.5, 9, 15}, {c - 1.5, c + 1.5, 8, 9}}) {
                v = Shapes.or(v, alongX ? Block.box(0, b[2], b[0], 16, b[3], b[1]) : Block.box(b[0], b[2], 0, b[1], b[3], 16));
            }
        }
        return v.optimize();
    }

    /** where a bullet stops: the steel beams themselves; the gaps between them let it through */
    public static VoxelShape bulletShape(BlockState state) {
        return state.getValue(AXIS) == Direction.Axis.X ? BEAMS_X : BEAMS_Z;
    }"""),
])

patch(J + "mixin/BlockRayTraceMixin.java", [
    ("""    private static void m6s$passWood(Level level, ClipContext ctx, BlockPos pos, BlockState state, CallbackInfoReturnable<BlockHitResult> cir) {
        if (Breakables.bulletPasses(state)) {""", """    private static void m6s$passWood(Level level, ClipContext ctx, BlockPos pos, BlockState state, CallbackInfoReturnable<BlockHitResult> cir) {
        if (state.getBlock() instanceof com.portvalkyrie.m6s.siege.FloorJoistsBlock) {   // the beams stop it, the gaps let it on
            cir.setReturnValue(com.portvalkyrie.m6s.siege.FloorJoistsBlock.bulletShape(state).clip(ctx.getFrom(), ctx.getTo(), pos));
            return;
        }
        if (Breakables.bulletPasses(state)) {"""),
    (""" * Bullets fly through our wood and barricades whatever tacz:bullet_ignore says: immersive_ballistic's gun pack
 * replaces that tag with an empty one. No hit here means TACZ (and tacz-tweaks after it) never sees the block.""",
     """ * Bullets fly through our wood and barricades whatever tacz:bullet_ignore says: immersive_ballistic's gun pack
 * replaces that tag with an empty one. No hit here means TACZ (and tacz-tweaks after it) never sees the block. A floor
 * joist is hit only where a bullet meets its beams (then it stops there, as on steel)."""),
])

patch(J + "siege/Breakables.java", [
    ("""    /** M6S blocks a bullet flies through (doing its damage on the way): wood and barricades; the joists of a broken floor. */
    public static boolean bulletPasses(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind != BreakableBlock.Kind.CONCRETE || s.getBlock() instanceof FloorJoistsBlock;
    }""", """    /** M6S blocks a bullet flies through (doing its damage on the way): wood and barricades. (Joists: their beams stop it.) */
    public static boolean bulletPasses(BlockState s) {
        return s.getBlock() instanceof BreakableBlock b && b.kind != BreakableBlock.Kind.CONCRETE;
    }"""),
    ("""            if (!s.isAir() && !s.is(BULLET_IGNORE) && !(s.getBlock() instanceof FloorJoistsBlock) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }""", """            if (s.getBlock() instanceof FloorJoistsBlock) {   // its beams stop the bullet, its gaps let it on
                if (FloorJoistsBlock.bulletShape(s).clip(from, from.add(motion), mp.immutable()) != null) {
                    return;
                }
                continue;
            }
            if (!s.isAir() && !s.is(BULLET_IGNORE) && !s.getCollisionShape(level, mp).isEmpty()) {
                return;
            }"""),
])

patch(T, [
    ("""    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade", f"{NS}:floor_joists"]}, fh,""",
     """    json.dump({"replace": False, "values": [f"{NS}:{w}" for w in WOOD] + [f"{NS}:barricade"]}, fh,"""),
])
print("joist bullets patched")
