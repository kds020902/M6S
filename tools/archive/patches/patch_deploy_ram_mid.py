"""One-off: the deploy ghost puts the panel's ram half way up (where the block's RAM puts it) and lays one flat in
the middle of the floor plate, its lever swinging down onto it."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/client/DeployClient.java"
s = open(p, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""    private static final float LEVER_X_CENTER = 4f, LEVER_X_SEAM = -4f, LEVER_Y = 12.5f, LEVER_Z = -4.3f, LEVER_REST = -22.5f;""",
    """    private static final float LEVER_X_CENTER = 4f, LEVER_X_SEAM = -4f, LEVER_Y = 8f, LEVER_Z = -4.3f, LEVER_REST = -22.5f;
    /** the floor lever's pivot over the plate (y), as the generator lays the wall's flat */
    private static final float FLOOR_LEVER_Y = 16.05f + 4.3f;""")
rep("""    private static final ResourceLocation LEVER_CENTER = ghost("lever_center");
    private static final ResourceLocation LEVER_SEAM = ghost("lever_seam");""",
    """    private static final ResourceLocation LEVER_CENTER = ghost("lever_center");
    private static final ResourceLocation LEVER_SEAM = ghost("lever_seam");
    private static final ResourceLocation RAM_MID = ghost("ram_mid");
    private static final ResourceLocation RAM_SEAM = ghost("ram_seam");
    private static final ResourceLocation FLOOR_RAM_SINGLE = ghost("floor_ram_single");
    private static final ResourceLocation FLOOR_RAM_BIG = ghost("floor_ram_big");
    private static final ResourceLocation FLOOR_LEVER_SINGLE = ghost("floor_lever_single");
    private static final ResourceLocation FLOOR_LEVER_BIG = ghost("floor_lever_big");""")
rep("""            boolean seam = side == ReinforcedWallBlock.Side.LEFT_PAIR;
            boolean lever = part == ReinforcedWallBlock.Part.BOTTOM
                    && (seam || side == ReinforcedWallBlock.Side.SINGLE || side == ReinforcedWallBlock.Side.INNER);
            if (lever) {
                float px = (seam ? LEVER_X_SEAM : LEVER_X_CENTER) / 16;
                ps.pushPose();
                ps.translate(px, LEVER_Y / 16, LEVER_Z / 16);
                ps.mulPose(Axis.ZP.rotationDegrees(angle));
                ps.translate(-px, -LEVER_Y / 16, -LEVER_Z / 16);
                model(mc, ps, buffers, seam ? LEVER_SEAM : LEVER_CENTER, light);
                ps.popPose();
            }""", """            int height = maxY - minY + 1;
            if (ReinforcedWallBlock.carriesRam(side) && c.getY() - minY == ReinforcedWallBlock.ramRow(height)) {   // half way up
                boolean seam = side == ReinforcedWallBlock.Side.LEFT_PAIR;
                float px = (seam ? LEVER_X_SEAM : LEVER_X_CENTER) / 16;
                ps.pushPose();
                ps.translate(0, height % 2 == 1 ? 0 : 0.5, 0);   // an even number of rows: on the top edge of this one
                model(mc, ps, buffers, seam ? RAM_SEAM : RAM_MID, light);
                ps.translate(px, LEVER_Y / 16, LEVER_Z / 16);
                ps.mulPose(Axis.ZP.rotationDegrees(angle));
                ps.translate(-px, -LEVER_Y / 16, -LEVER_Z / 16);
                model(mc, ps, buffers, seam ? LEVER_SEAM : LEVER_CENTER, light);
                ps.popPose();
            }""")
rep("""        float seat = bolts ? clamp01((t - LOCK) / 0.05f) : 0;
        BlockPos nw = square(d.cells);
        if (nw != null) {
            int light = LevelRenderer.getLightColor(mc.level, nw.above());
            plate(mc, ps, buffers, cam, nw, 1, drop, open * Math.max(0.05f, keep), FLOOR_BIG, light);""",
    """        float seat = bolts ? clamp01((t - LOCK) / 0.05f) : 0;
        float angle = 90 * (1 - easeInOut((t - RISE_TO) / (LOCK - RISE_TO)));   // the lever comes down flat onto the plate
        boolean ram = t >= RISE_TO && keep >= 1;
        BlockPos nw = square(d.cells);
        if (nw != null) {
            int light = LevelRenderer.getLightColor(mc.level, nw.above());
            plate(mc, ps, buffers, cam, nw, 1, drop, open * Math.max(0.05f, keep), FLOOR_BIG, light);
            if (ram) {
                floorRam(mc, ps, buffers, cam, nw, 1, angle, FLOOR_RAM_BIG, FLOOR_LEVER_BIG, light);
            }""")
rep("""            plate(mc, ps, buffers, cam, c, 0.5, drop, open * Math.max(0.05f, keep), FLOOR_SINGLE, light);""",
    """            plate(mc, ps, buffers, cam, c, 0.5, drop, open * Math.max(0.05f, keep), FLOOR_SINGLE, light);
            if (ram) {
                floorRam(mc, ps, buffers, cam, c, 0.5, angle, FLOOR_RAM_SINGLE, FLOOR_LEVER_SINGLE, light);
            }""")
rep("""    /** A floor ghost at `at`, raised by lift and scaled across by `scale` about its centre (`half` blocks in). */""",
    """    /** The plate's ram lying flat in its middle (`mid` blocks in from `at`), the lever turned `angle` up off it about z. */
    private static void floorRam(Minecraft mc, PoseStack ps, MultiBufferSource buffers, Vec3 cam, BlockPos at, double mid, float angle,
                                 ResourceLocation ram, ResourceLocation lever, int light) {
        ps.pushPose();
        ps.translate(at.getX() - cam.x, at.getY() - cam.y, at.getZ() - cam.z);
        model(mc, ps, buffers, ram, light);
        float px = (float) (mid * 16 - 4) / 16;
        ps.translate(px, FLOOR_LEVER_Y / 16, mid);
        ps.mulPose(Axis.ZP.rotationDegrees(angle));
        ps.translate(-px, -FLOOR_LEVER_Y / 16, -mid);
        model(mc, ps, buffers, lever, light);
        ps.popPose();
    }

    /** A floor ghost at `at`, raised by lift and scaled across by `scale` about its centre (`half` blocks in). */""")
open(p, "w", encoding="utf-8").write(s)
print("deploy ram mid")
