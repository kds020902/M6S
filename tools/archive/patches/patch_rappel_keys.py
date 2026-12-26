"""One-off: rappel by key. Hold the attach key (Tab) 1.5 s where a rooftop edge is in reach (anyone with the rope in
their inventory, or creative); on the rope: sneak = fast descent, the flip key (C) = upside down, jump = window entry,
a tap of the attach key = let go; touching down at the bottom or climbing out at the top lets go by itself.
The hook search moves to common code so the client can tell a valid spot (progress, the player list kept out)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"
p = J + "rappel/Rappel.java"
s = open(p, encoding="utf-8").read()


def rep(a, b, n=1):
    global s
    assert s.count(a) == n, (s.count(a), a[:90])
    s = s.replace(a, b)


# ---- the hook search on any side
rep("""    /** Item use: hook on the edge aimed at, or go over the edge in front, or hook above the wall faced; or let go. */
    static boolean use(ServerPlayer p) {
        if (SERVER.containsKey(p.getUUID())) {
            if (!(p.getVehicle() instanceof RappelSeat)) {
                detach(p, Vec3.ZERO, true);
            }
            return true;
        }
        if (p.isPassenger() || p.isSpectator() || Drones.isDroning(p) || isBleeding(p)) {
            tell(p, "busy");
            return false;
        }
        Start s = fromAim(p);
        if (s == null) {
            s = fromAbove(p);
        }
        if (s == null) {
            s = fromBelow(p);
        }
        if (s == null) {
            tell(p, "no_edge");
            return false;
        }
        attach(p, s.hang, s.at);
        return true;
    }

    private record Start(Hang hang, RappelGeo.Held at) {
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        return RappelGeo.free(level, p);
    }""", """    /** may rappel: has the rope anywhere in the inventory (the token), or is in creative */
    public static boolean allowed(Player p) {
        return p.getAbilities().instabuild || hasRope(p);
    }

    /** The rope item's right click: hook on as the attach key does, or let go. */
    static boolean use(ServerPlayer p) {
        if (SERVER.containsKey(p.getUUID())) {
            if (!(p.getVehicle() instanceof RappelSeat)) {
                detach(p, Vec3.ZERO, true);
            }
            return true;
        }
        return hookOn(p);
    }

    /** The attach key held through (or the rope used): hook on where find() says, or say there is nowhere. */
    static boolean hookOn(ServerPlayer p) {
        if (p.isPassenger() || p.isSpectator() || Drones.isDroning(p) || isBleeding(p)) {
            tell(p, "busy");
            return false;
        }
        Start s = find(p);
        if (s == null) {
            tell(p, "no_edge");
            return false;
        }
        attach(p, s.hang, s.at);
        return true;
    }

    /** where a player could hook on right now (either side: the client asks it to show the hold): the edge aimed at, the edge looked out over, or the top of the wall faced */
    public static Start find(Player p) {
        Start s = fromAim(p);
        if (s == null) {
            s = fromAbove(p);
        }
        return s != null ? s : fromBelow(p);
    }

    public record Start(Hang hang, RappelGeo.Held at) {
    }

    private static boolean free(net.minecraft.world.level.BlockGetter level, BlockPos p) {
        return RappelGeo.free(level, p);
    }""")
rep("""    private static double under(ServerLevel level, BlockPos p) {""", """    private static double under(net.minecraft.world.level.BlockGetter level, BlockPos p) {""")
rep("""    private static Start onEdge(ServerPlayer p, ServerLevel level, BlockPos b, Direction out, boolean fromRoof) {""",
    """    private static Start onEdge(Player p, net.minecraft.world.level.Level level, BlockPos b, Direction out, boolean fromRoof) {""")
rep("""        Vec3 from = fromRoof ? col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY(), h.topFeet()));""",
    """        // from the roof: over the edge, at the top; from below: off the ground a little, no higher than the top
        Vec3 from = fromRoof ? col.with(Direction.Axis.Y, h.topFeet()) : p.position().with(Direction.Axis.Y, Math.min(p.getY() + 0.6, h.topFeet()));""")
rep("""    private static Start fromAim(ServerPlayer p) {
        ServerLevel level = p.serverLevel();""", """    private static Start fromAim(Player p) {
        net.minecraft.world.level.Level level = p.level();""")
rep("""    private static Start fromAbove(ServerPlayer p) {
        if (!p.onGround()) {
            return null;
        }
        ServerLevel level = p.serverLevel();""", """    private static Start fromAbove(Player p) {
        if (!p.onGround()) {
            return null;
        }
        net.minecraft.world.level.Level level = p.level();""")
rep("""    private static Start fromBelow(ServerPlayer p) {
        ServerLevel level = p.serverLevel();""", """    private static Start fromBelow(Player p) {
        net.minecraft.world.level.Level level = p.level();""")
# ---- on the rope: jump = window entry, flip by key, ground lets go
rep("""        Vec3 out = held.normal();
        if (in.jump() && !was.jump()) {    // let go, pushing off the wall
            detach(p, out.scale(0.35).add(0, 0.3, 0), true);
            return;
        }
        if (in.sneak() && !was.sneak()) {
            h = h.flipped();
            SERVER.put(id, h);
            p.refreshDimensions();
            sync(p, h);
            level.playSound(null, p.getX(), p.getY() + 1, p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.8f, 1.3f);
        }
        Vec3 look = p.getLookAngle();
        if (in.sprint() && look.x * -out.x + look.z * -out.z > 0.4 && entry(p, h, held)) {
            return;
        }""", """        if (in.jump() && !was.jump() && entry(p, h, held)) {    // jump: swing in through the window in front
            return;
        }
        if (p.onGround() && (in.forward() < -0.1 || in.sneak() || GROUND.merge(id, 1, Integer::sum) > 10)) {
            detach(p, Vec3.ZERO, true);   // touched down at the bottom of the wall
            GROUND.remove(id);
            return;
        }
        if (!p.onGround()) {
            GROUND.remove(id);
        }""")
rep("""    private static final Map<UUID, Integer> LAST_HINT = new HashMap<>();""", """    private static final Map<UUID, Integer> LAST_HINT = new HashMap<>();
    private static final Map<UUID, Integer> GROUND = new HashMap<>();
    /** RappelMessages.Action: the attach key held through, the flip key, a tap of the attach key on the rope */
    public static final int ATTACH = 0, FLIP = 1, RELEASE = 2;""")
rep("""    public static void input(ServerPlayer p, RappelMessages.Input m) {""", """    /** the rappel keys (RappelClient): hook on, flip upside down, let go */
    public static void action(ServerPlayer p, int action) {
        Hang h = SERVER.get(p.getUUID());
        if (action == ATTACH) {
            if (h == null && allowed(p)) {
                hookOn(p);
            }
            return;
        }
        if (h == null || p.getVehicle() instanceof RappelSeat) {
            return;
        }
        if (action == FLIP) {
            h = h.flipped();
            SERVER.put(p.getUUID(), h);
            p.refreshDimensions();
            sync(p, h);
            p.serverLevel().playSound(null, p.getX(), p.getY() + 1, p.getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 0.8f, 1.3f);
        } else if (action == RELEASE) {
            RappelGeo.Held held = RappelGeo.hold(p.level(), h, p.position(), h.out0().getStepX(), h.out0().getStepZ());
            Vec3 out = held == null ? Vec3.ZERO : held.normal();
            detach(p, out.scale(0.25).add(0, 0.15, 0), true);
        }
    }

    public static void input(ServerPlayer p, RappelMessages.Input m) {""")
rep("""        p.displayClientMessage(Component.translatable("message.m6s.rappel.hint").withStyle(ChatFormatting.GOLD), true);""",
    """        p.displayClientMessage(Component.translatable("message.m6s.rappel.hint", Component.keybind("key.m6s.rappel_flip"),
                Component.keybind("key.m6s.rappel")).withStyle(ChatFormatting.GOLD), true);""")
rep("""    private static boolean hasRope(Player p) {""", """    public static boolean hasRope(Player p) {""")
s = s.replace(""" * storey's flat roof), never a window or a wall going on up. Hook on by aiming at that edge (from below, up to 12
 * over the feet, or on the roof), by standing at it looking out over a drop of 3+, or by facing the wall below it.
 * On the rope: no gravity; forward/back climbs and descends, strafe goes along the wall and on round its corners and
 * steps (RappelGeo), sprint makes all of it faster; forward at the top climbs onto the edge; sneak hangs upside down;
 * sprinting at a window in front swings you out and back in through it feet first (RappelSeat), unless a barricade
 * that still holds bounces you back; jump lets go with a little push. Death, being downed (PlayerRevive), a drone, a
 * vehicle, losing the rope, a dimension change or being teleported away also let go.""",
 """ * storey's flat roof), never a window or a wall going on up. Anyone with the rope in the inventory (or in creative)
 * hooks on by holding the attach key (RappelClient, Tab) 1.5 s: at the edge aimed at (from below, up to 12 over the
 * feet, or on the roof), standing at an edge looking out over a drop of 3+, or facing the wall below one.
 * On the rope: no gravity; forward/back climbs and descends, sneak drops fast, strafe goes along the wall and on round
 * its corners and steps (RappelGeo), sprint makes it all faster; the flip key (C) hangs you upside down; jump swings
 * you out and back in through the window in front feet first (RappelSeat), unless a barricade that still holds
 * bounces you back. Touching down at the bottom, climbing out at the top (forward) or a tap of the attach key lets
 * go; so do death, being downed (PlayerRevive), a drone, a vehicle, losing the rope, a dimension change or being
 * teleported away.""")
open(p, "w", encoding="utf-8").write(s)

# ---- the action packet
p = J + "net/RappelMessages.java"
s = open(p, encoding="utf-8").read()
rep("""    /** rappeller -> server, every tick on the rope: forward/back, strafe, and the jump, sneak and sprint keys */""",
    """    /** player -> server: a rappel key (Rappel.ATTACH, FLIP, RELEASE) */
    public record Action(int action) {
        public static void encode(Action m, FriendlyByteBuf b) {
            b.writeVarInt(m.action);
        }

        public static Action decode(FriendlyByteBuf b) {
            return new Action(b.readVarInt());
        }

        public static void handle(Action m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Rappel.action(p, m.action));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /** rappeller -> server, every tick on the rope: forward/back, strafe, and the jump, sneak and sprint keys */""")
open(p, "w", encoding="utf-8").write(s)
p = J + "net/M6SNet.java"
s = open(p, encoding="utf-8").read()
rep("""        CHANNEL.registerMessage(7, ShakeMessage.class, ShakeMessage::encode, ShakeMessage::decode, ShakeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));""", """        CHANNEL.registerMessage(7, ShakeMessage.class, ShakeMessage::encode, ShakeMessage::decode, ShakeMessage::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(8, RappelMessages.Action.class, RappelMessages.Action::encode, RappelMessages.Action::decode,
                RappelMessages.Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));""")
open(p, "w", encoding="utf-8").write(s)
print("rappel keys (server) patched")
