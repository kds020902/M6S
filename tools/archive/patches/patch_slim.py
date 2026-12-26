"""One-off (user-approved slimming, steps 1 and 2): dead code out, the shared timing curves (Anim) and message
throttle (Throttle) in one place each, the client's and the server's entity scans replaced by tracked sets."""
import re

J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


def sub(path, pattern, repl, at_least=1):
    s = open(J + path, encoding="utf-8").read()
    s, n = re.subn(pattern, repl, s)
    assert n >= at_least, (path, pattern, n)
    open(J + path, "w", encoding="utf-8").write(s)


def add_import(path, line):
    s = open(J + path, encoding="utf-8").read()
    if line in s:
        return
    i = s.index("\nimport ")
    s = s[:i + 1] + line + "\n" + s[i + 1:]
    open(J + path, "w", encoding="utf-8").write(s)


# ---------------------------------------------------------------- dead code
patch("siege/Breakables.java", [
    ("""    /** Breaks the (2r+1)^2 panel of breakable blocks in the plane of a wall or floor, centred on a block. */
    public static int panel(ServerLevel level, BlockPos centre, Direction normal, int r, boolean steel) {
        int n = 0;
        for (int a = -r; a <= r; a++) {
            for (int c = -r; c <= r; c++) {
                BlockPos p = switch (normal.getAxis()) {
                    case X -> centre.offset(0, a, c);
                    case Y -> centre.offset(a, 0, c);
                    case Z -> centre.offset(a, c, 0);
                };
                if (canBreak(level.getBlockState(p), steel) && destroy(level, p)) {
                    n++;
                }
            }
        }
        return n;
    }

""", ""),
])

patch("client/KitClientExtensions.java", [
    ("""    /** 0 -> 1 over the first 30 % (lifting), then back to 0 as the boards come down. */
    private static float lift(float t) {
        return t < 0.3f ? t / 0.3f : 1f - (t - 0.3f) / 0.7f;
    }

""", ""),
    ("""        if (kind == Deploys.Kind.BARRICADE) {
            float up = lift(t);
            pose.translate(side * 0.18f, -0.46f + 0.66f * up - knock(t, 0.35f) * 0.045f, -0.66f - 0.26f * t);
            pose.mulPose(Axis.XP.rotationDegrees(18f * up - 8f * t));
            pose.mulPose(Axis.YP.rotationDegrees(side * -14f));
            pose.mulPose(Axis.ZP.rotationDegrees(side * 4f * up));
        } else {   // the folded unit goes down to the floor (after PLACED the hand is empty: DeployClient.onRenderHand)
            float p = Math.min(1, t / DeployClient.PLACED);
            pose.translate(side * (0.2f - 0.1f * p), -0.55f - 0.5f * p, -0.7f - 0.15f * p);
            pose.mulPose(Axis.XP.rotationDegrees(-15f * p));
            pose.mulPose(Axis.YP.rotationDegrees(side * -12f));
        }
        return true;""", """        // the reinforcement's folded unit goes down to the floor (after PLACED the hand is empty, and a barricade's
        // hands are DeployClient's the whole time: DeployClient.onRenderHand)
        float p = Math.min(1, t / DeployClient.PLACED);
        pose.translate(side * (0.2f - 0.1f * p), -0.55f - 0.5f * p, -0.7f - 0.15f * p);
        pose.mulPose(Axis.XP.rotationDegrees(-15f * p));
        pose.mulPose(Axis.YP.rotationDegrees(side * -12f));
        return true;"""),
])

patch("siege/Deploys.java", [
    ("""            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its places carry over
            List<Integer> sizes = new ArrayList<>();
            boolean square = plan.kind == Kind.FLOOR && squarePatch(plan.cells);
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                boolean hatch = was.getBlock() instanceof HatchBlock;
                quads.add(hatch ? was.getValue(HatchBlock.QUAD)
                        : square ? corner(plan.cells, c) : HatchBlock.Quad.SINGLE);   // floorboards: one plate over a 2 x 2 too
                sizes.add(hatch ? was.getValue(HatchBlock.SIZE) : 2);
            }""", """            List<HatchBlock.Quad> quads = new ArrayList<>();   // a big hatch stays one plate: its places carry over
            List<Integer> sizes = new ArrayList<>();
            for (BlockPos c : plan.cells) {
                BlockState was = level.getBlockState(c);
                boolean hatch = was.getBlock() instanceof HatchBlock;
                quads.add(hatch ? was.getValue(HatchBlock.QUAD) : HatchBlock.Quad.SINGLE);
                sizes.add(hatch ? was.getValue(HatchBlock.SIZE) : 2);
            }"""),
    ("""    /** four floor cells making an exact 2 x 2 */
    private static boolean squarePatch(List<BlockPos> cells) {
        if (cells.size() != 4) {
            return false;
        }
        BlockPos nw = northWest(cells);
        return cells.contains(nw) && cells.contains(nw.east()) && cells.contains(nw.south()) && cells.contains(nw.east().south());
    }

    private static BlockPos northWest(List<BlockPos> cells) {
        int x = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (BlockPos p : cells) {
            x = Math.min(x, p.getX());
            z = Math.min(z, p.getZ());
        }
        return new BlockPos(x, cells.get(0).getY(), z);
    }

    private static HatchBlock.Quad corner(List<BlockPos> cells, BlockPos c) {
        BlockPos nw = northWest(cells);
        boolean east = c.getX() > nw.getX();
        boolean south = c.getZ() > nw.getZ();
        return south ? (east ? HatchBlock.Quad.SE : HatchBlock.Quad.SW) : (east ? HatchBlock.Quad.NE : HatchBlock.Quad.NW);
    }

""", ""),
])

patch("siege/GadgetItem.java", [
    ("""        String fail = switch (type) {
            case BREACH, HARD, CLUSTER -> "charge_hold";   // GadgetEvents starts the hold instead
            case REINFORCE -> "reinforce_hint";
            case BARRICADE -> "barricade_hint";
            case SHIELD -> "charge_hold";                 // held too: GadgetEvents starts it
            case MINE -> mine(level, pos, face, player);
        };""", """        String fail = switch (type) {   // the charges and the shield never come here: GadgetEvents holds them on
            case REINFORCE -> "reinforce_hint";
            case BARRICADE -> "barricade_hint";
            default -> mine(level, pos, face, player);
        };"""),
])

patch("siege/ChargeEntity.java", [
    ("""    /** Smoke, sound, and falling-off damage to everything living within r (the owner's charge, so the owner gets the kill). */
    private void boom(ServerLevel level, Vec3 c, double r, float dmg, boolean big) {
        boom(level, c, r, dmg, big, true);
    }

    /** loud = the vanilla explosion sound (the hard breach brings its own) */
    private void boom(ServerLevel level, Vec3 c, double r, float dmg, boolean big, boolean loud) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        if (loud) {
            level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, big ? 3f : 1.8f, big ? 0.9f : 1.2f);
        }""", """    /** Smoke, sound, and falling-off damage to everything living within r (the owner's charge, so the owner gets the kill). */
    private void boom(ServerLevel level, Vec3 c, double r, float dmg, boolean big) {
        level.sendParticles(big ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, big ? 30 : 10, 0.6, 0.6, 0.6, 0.02);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, big ? 3f : 1.8f, big ? 0.9f : 1.2f);"""),
    ("""        // saved before the detonator: those were burning their fuse
        entityData.set(STATE, tag.contains("State") ? tag.getInt("State") : kind() == Kind.CLUSTER ? COUNTING : SET_OFF);""",
     """        entityData.set(STATE, tag.getInt("State"));"""),
])

# ---------------------------------------------------------------- the timing curves in one place (Anim)
patch("client/DeployClient.java", [
    ("""    private static float clamp01(float x) {
        return Math.max(0, Math.min(1, x));
    }

    static float easeOut(float x) {
        x = clamp01(x);
        return 1 - (1 - x) * (1 - x);
    }

    static float easeInOut(float x) {
        x = clamp01(x);
        return x * x * (3 - 2 * x);
    }

""", ""),
])
patch("client/ShieldClient.java", [
    ("""    private static float easeOut(float x) {
        x = Mth.clamp(x, 0, 1);
        return 1 - (1 - x) * (1 - x);
    }

""", ""),
])
patch("rappel/RappelSeat.java", [
    ("""    private static float easeInOut(float x) {
        return x * x * (3 - 2 * x);
    }

""", ""),
    ("""    private static float easeOut(float x) {
        return 1 - (1 - x) * (1 - x);
    }

""", ""),
])
patch("client/KitClientExtensions.java", [
    ("""    /** a kick at tick `at`, gone 3 ticks later */
    private static float kick(float k, float at) {
        float u = (k - at) / 3;
        return u < 0 || u > 1 ? 0 : (float) Math.sin(u * Math.PI);
    }

""", ""),
    ("""    /** 0..1 between a and b */
    private static float phase(float t, float a, float b) {
        return Math.max(0, Math.min(1, (t - a) / (b - a)));
    }

""", ""),
])
patch("client/ChargeClient.java", [
    ("""    static float phase(float t, float a, float b) {
        return Math.max(0, Math.min(1, (t - a) / (b - a)));
    }

    /** a push at `at`, gone 3 ticks later */
    static float kick(float t, float at) {
        float u = (t - at) / 3;
        return u < 0 || u > 1 ? 0 : (float) Math.sin(u * Math.PI);
    }

""", ""),
])
for f in ("client/DeployClient.java", "client/ShieldClient.java", "rappel/RappelSeat.java", "client/KitClientExtensions.java",
          "client/ChargeClient.java"):
    s = open(J + f, encoding="utf-8").read()
    s = re.sub(r"(?:DeployClient|ChargeClient)\.(easeOut|easeInOut|phase|kick)\(", r"Anim.\1(", s)
    s = re.sub(r"(?<![\w.])(easeOut|easeInOut|phase|kick|clamp01)\(", r"Anim.\1(", s)
    open(J + f, "w", encoding="utf-8").write(s)
    add_import(f, "import com.portvalkyrie.m6s.Anim;")
s = open(J + "client/HoldGauge.java", encoding="utf-8").read()
assert "easeInOut" not in s and "phase(" not in s

# ---------------------------------------------------------------- the message throttles in one place (Throttle); free() once
patch("siege/GadgetItem.java", [
    ("""    private static final Map<UUID, Long> LAST_MSG = new HashMap<>();""",
     """    private static final com.portvalkyrie.m6s.Throttle CHAT = new com.portvalkyrie.m6s.Throttle(30);"""),
    ("""        long now = level.getGameTime();
        Long last = LAST_MSG.get(player.getUUID());
        if (last == null || now - last >= 30 || now < last) {
            LAST_MSG.put(player.getUUID(), now);
            player.sendSystemMessage""", """        if (CHAT.ready(player)) {
            player.sendSystemMessage"""),
])
patch("drone/Drones.java", [
    ("""    private static final Map<UUID, Long> LAST_MSG = new HashMap<>();""",
     """    private static final com.portvalkyrie.m6s.Throttle HINTS = new com.portvalkyrie.m6s.Throttle(20);"""),
    ("""        long now = p.serverLevel().getGameTime();
        Long last = LAST_MSG.get(p.getUUID());
        if (last == null || now - last >= 20 || now < last) {
            LAST_MSG.put(p.getUUID(), now);
            p.displayClientMessage""", """        if (HINTS.ready(p)) {
            p.displayClientMessage"""),
])
patch("rappel/Rappel.java", [
    ("""    private static final Map<UUID, Integer> LAST_HINT = new HashMap<>();""",
     """    private static final com.portvalkyrie.m6s.Throttle HINTS = new com.portvalkyrie.m6s.Throttle(10);"""),
    ("""        int now = p.tickCount;
        if (now - LAST_HINT.getOrDefault(p.getUUID(), -100) < 10) {
            return;
        }
        LAST_HINT.put(p.getUUID(), now);
        p.displayClientMessage""", """        if (!HINTS.ready(p)) {
            return;
        }
        p.displayClientMessage"""),
    ("""            LAST_HINT.remove(p.getUUID());""", """            HINTS.forget(p);"""),
    ("""    private static boolean free(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        return RappelGeo.free(level, p);
    }

""", ""),
])
sub("rappel/Rappel.java", r"(?<![\w.])free\(", "RappelGeo.free(")

# ---------------------------------------------------------------- tracked entity sets instead of whole-world scans
patch("client/ChargeClient.java", [
    ("""        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ChargeEntity c) || c.kind() == ChargeEntity.Kind.CLUSTER || c.owner() == null) {
                continue;
            }""", """        for (ChargeEntity c : ClientEntities.CHARGES) {
            if (c.isRemoved() || c.kind() == ChargeEntity.Kind.CLUSTER || c.owner() == null) {
                continue;
            }"""),
])
patch("client/DroneSound.java", [
    ("""        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof DroneEntity d && d.isAlive()""", """        for (DroneEntity d : ClientEntities.DRONES) {
            if (d.isAlive()"""),
])
patch("drone/Drones.java", [
    ("""        for (ServerLevel level : server.getAllLevels()) {
            for (DroneEntity d : level.getEntities(EntityTypeTest.forClass(DroneEntity.class), Entity::isAlive)) {
                count++;""", """        for (DroneEntity d : new ArrayList<>(LIVE)) {
            if (!d.isAlive() || !(d.level() instanceof ServerLevel level)) {
                continue;
            }
            {
                count++;"""),
    ("""    /** #hs_drones = drones out; #hs_spot = 1 once a drone of the attacking side has the hostage in its camera. */""",
     """    /** every drone in a server level (joined, not yet left): the upkeep's list, instead of scanning every entity */
    private static final java.util.Set<DroneEntity> LIVE = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    @SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof DroneEntity d) {
            LIVE.add(d);
        }
    }

    @SubscribeEvent
    public static void onLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof DroneEntity d) {
            LIVE.remove(d);
        }
    }

    /** #hs_drones = drones out; #hs_spot = 1 once a drone of the attacking side has the hostage in its camera. */"""),
])
print("slim java patched")
