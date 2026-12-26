"""One-off: R6, a wall reinforcement is done from the panel's middle: the player glides there over the first 5 ticks
(centred, 0.7 off the wall, turned to face it) and stays put for the rest (client-moved, so no rubber-banding; the
server's cancels unchanged)."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "siege/Deploys.java", [
    ("""    public record Plan(Kind kind, List<BlockPos> cells, Direction dir) {""", """    /**
     * Where a wall reinforcement is done from (R6: the panel's middle): on the floor in front of the panel, centred
     * along it and 0.7 off its face, or the nearest spot with room for the player within 1.5 of that; null if none.
     * World reads only: the client glides its own player there (DeployClient), the server leaves it be.
     */
    public static Vec3 standSpot(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player p, List<BlockPos> cells,
                                 Direction dir) {
        if (!dir.getAxis().isHorizontal() || cells.isEmpty()) {
            return null;
        }
        Direction.Axis along = dir.getClockWise().getAxis();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, minY = Integer.MAX_VALUE;
        for (BlockPos c : cells) {
            lo = Math.min(lo, c.get(along));
            hi = Math.max(hi, c.get(along));
            minY = Math.min(minY, c.getY());
        }
        double mid = (lo + hi + 1) / 2.0;
        double face = cells.get(0).get(dir.getAxis()) + 0.5 + 0.5 * dir.getAxisDirection().getStep();
        double y = Math.abs(p.getY() - minY) < 0.6 ? p.getY() : minY;
        Vec3 ideal = null, best = null;
        double bestD = Double.MAX_VALUE;
        for (double off : new double[]{0.7, 0.85, 0.55, 1.0, 1.2}) {
            for (double s : new double[]{0, 0.25, -0.25, 0.5, -0.5, 0.75, -0.75, 1.0, -1.0, 1.25, -1.25}) {
                double a = mid + s, n = face + dir.getAxisDirection().getStep() * off;
                Vec3 at = along == Direction.Axis.X ? new Vec3(a, y, n) : new Vec3(n, y, a);
                if (ideal == null) {
                    ideal = at;
                }
                double d = at.distanceTo(ideal);
                if (d > 1.5 || d >= bestD) {
                    continue;
                }
                BlockPos under = BlockPos.containing(at.x, y - 0.5, at.z);
                if (level.noCollision(p, p.getDimensions(p.getPose()).makeBoundingBox(at))
                        && !level.getBlockState(under).getCollisionShape(level, under).isEmpty()) {
                    best = at;
                    bestD = d;
                }
            }
        }
        return best;
    }

    public record Plan(Kind kind, List<BlockPos> cells, Direction dir) {"""),
])

patch(J + "client/DeployClient.java", [
    ("""    /** the camera the local player had before their deploy turned on third person; null when we changed nothing */
    private static CameraType savedCamera;""", """    /** the camera the local player had before their deploy turned on third person; null when we changed nothing */
    private static CameraType savedCamera;
    /** the local player's wall reinforcement stance (R6): gliding from where they stood to the panel's middle, facing it */
    private static Vec3 standFrom, standTo;
    private static float yawFrom, yawTo;
    private static final int GLIDE = 5;"""),
    ("""        LEAVING.removeIf(d -> d.entity == m.entityId());
        ACTIVE.put(m.entityId(), new Deploy(m.entityId(), m.kind(), m.cells(), m.dir(), now, m.duration()));""",
     """        LEAVING.removeIf(d -> d.entity == m.entityId());
        ACTIVE.put(m.entityId(), new Deploy(m.entityId(), m.kind(), m.cells(), m.dir(), now, m.duration()));
        standTo = null;
        if (local && m.kind() == Deploys.Kind.WALL) {     // R6: done from the panel's middle, facing it
            standTo = Deploys.standSpot(mc.level, mc.player, m.cells(), m.dir());
            standFrom = mc.player.position();
            yawFrom = mc.player.getYRot();
            yawTo = m.dir().getOpposite().toYRot();
        }"""),
    ("""            if (local) {
                restoreCamera();
            }
            return;
        }""", """            if (local) {
                restoreCamera();
                standTo = null;            // cancelled or done: free at once
            }
            return;
        }"""),
    ("""    /** The lock's dust: off the far side of the wood where the anchor tips come through (under a floor), sparks at the heads. */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {""", """    /** the local player gliding to the panel's middle over the first ticks of a wall reinforcement, then held there */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || event.side != net.minecraftforge.fml.LogicalSide.CLIENT || event.player != mc.player
                || standTo == null) {
            return;
        }
        Deploy d = ACTIVE.get(mc.player.getId());
        if (d == null || d.kind != Deploys.Kind.WALL) {
            standTo = null;
            return;
        }
        float u = Math.min(1, (mc.level.getGameTime() - d.start) / (float) GLIDE);
        float e = easeInOut(u);
        Vec3 at = standFrom.lerp(standTo, e);
        LocalPlayer p = mc.player;
        p.setDeltaMovement(Vec3.ZERO);
        p.move(net.minecraft.world.entity.MoverType.SELF, at.subtract(p.position()));   // never into a block
        if (u < 1) {
            p.yRotO = p.getYRot();
            p.setYRot(Mth.rotLerp(e, yawFrom, yawTo));
        }
    }

    /** held in place while a wall goes up (the crouch that keeps it going stays) */
    @SubscribeEvent
    public static void onMovement(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (standTo != null && event.getEntity() == Minecraft.getInstance().player) {
            event.getInput().forwardImpulse = 0;
            event.getInput().leftImpulse = 0;
            event.getInput().up = event.getInput().down = event.getInput().left = event.getInput().right = false;
            event.getInput().jumping = false;
        }
    }

    /** The lock's dust: off the far side of the wood where the anchor tips come through (under a floor), sparks at the heads. */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {"""),
    ("""        if (event.getLevel().isClientSide()) {
            ACTIVE.clear();
            LEAVING.clear();
            restoreCamera();
        }""", """        if (event.getLevel().isClientSide()) {
            ACTIVE.clear();
            LEAVING.clear();
            restoreCamera();
            standTo = null;
        }"""),
])
print("reinforce stance patched")
