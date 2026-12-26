"""One-off: upside down on the rope in first person every control follows the turned-over screen: the mouse turns
mirrored (the view follows the hand), W toward the top of the screen (the ground), S toward the bottom (the roof);
climbing out at the top works upside down too (it turns you upright); the controls hint says so."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "client/RappelClient.java", [
    (""" * first); the rappeller's own view rolls over upside down and swings through the entry, and they land crouched.
 */""", """ * first); the rappeller's own view rolls over upside down and swings through the entry, and they land crouched.
 * Upside down in first person (the view rolled over) every control follows the screen: mouse turns are mirrored, W goes
 * toward the top of the screen (the ground) and S toward the bottom (the roof); the keys sent to the server are the
 * rope's (forward = toward the roof), so both sides agree. In third person nothing is turned round.
 */"""),
    ("""    /** pose stack pushes made in Pre, popped in Post */
    private static final Map<Integer, Integer> PUSHED = new HashMap<>();
""", """    /** pose stack pushes made in Pre, popped in Post */
    private static final Map<Integer, Integer> PUSHED = new HashMap<>();
    /** mouse turns are being mirrored, from this last view */
    private static boolean mirroring;
    private static float lastYaw, lastPitch;
"""),
    ("""    private static Hang mine() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : Rappel.CLIENT.get(p.getId());
    }
""", """    private static Hang mine() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : Rappel.CLIENT.get(p.getId());
    }

    /** hanging upside down with one's own first-person view rolled over (onCamera): the controls follow the screen */
    private static boolean screenTurned() {
        Minecraft mc = Minecraft.getInstance();
        Hang h = mine();
        return h != null && h.inverted() && !(mc.player.getVehicle() instanceof RappelSeat) && mc.getCameraEntity() == mc.player
                && mc.options.getCameraType().isFirstPerson();
    }

    /**
     * With the view rolled over, a mouse turn is mirrored so the picture moves with the hand as it does upright: the
     * turn since the last look (the mouse turns the player as it moves, Forge has no event for it) is put the other
     * way. A jump of 60 degrees or more is someone setting the view (a teleport), not the mouse, and stays. Run before
     * every tick and every frame; off the rope, upright, in third person or on a seat it stops at once.
     */
    private static void mirrorTurns() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !screenTurned()) {
            mirroring = false;
            return;
        }
        float yaw = p.getYRot(), pitch = p.getXRot();
        if (mirroring) {
            float dy = yaw - lastYaw, dx = pitch - lastPitch;
            if ((dy != 0 || dx != 0) && Math.abs(dy) < 60 && Math.abs(dx) < 60) {
                float ny = lastYaw - dy, nx = Mth.clamp(lastPitch - dx, -90, 90);
                p.setYRot(ny);
                p.yRotO += ny - yaw;
                p.setXRot(nx);
                p.xRotO = Mth.clamp(p.xRotO + nx - pitch, -90, 90);
                yaw = ny;
                pitch = nx;
            }
        }
        mirroring = true;
        lastYaw = yaw;
        lastPitch = pitch;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            mirrorTurns();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFrame(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            mirrorTurns();
        }
    }
"""),
    ("""        forward = in.forwardImpulse;
        strafe = in.leftImpulse;""", """        forward = screenTurned() ? -in.forwardImpulse : in.forwardImpulse;   // toward the roof, as the rope goes
        strafe = in.leftImpulse;"""),
    ("""        if (ropeAlpha > 0.02f) {
            text = Component.translatable("hud.m6s.rappel.controls", KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                    mc.options.keyJump.getTranslatedKeyMessage(), mc.options.keyShift.getTranslatedKeyMessage());
            a = ropeAlpha;""", """        if (ropeAlpha > 0.02f) {
            Hang h = mine();
            if (h != null && h.inverted()) {        // which of W and S goes down, as the screen shows it
                boolean turned = screenTurned();
                text = Component.translatable("hud.m6s.rappel.controls_inverted",
                        (turned ? mc.options.keyUp : mc.options.keyDown).getTranslatedKeyMessage(),
                        (turned ? mc.options.keyDown : mc.options.keyUp).getTranslatedKeyMessage(),
                        KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                        mc.options.keyJump.getTranslatedKeyMessage(), mc.options.keyShift.getTranslatedKeyMessage());
            } else {
                text = Component.translatable("hud.m6s.rappel.controls", KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                        mc.options.keyJump.getTranslatedKeyMessage(), mc.options.keyShift.getTranslatedKeyMessage());
            }
            a = ropeAlpha;"""),
    ("""    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            Rappel.CLIENT.clear();
            PUSHED.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Rappel.CLIENT.clear();
        PUSHED.clear();
    }""", """    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            Rappel.CLIENT.clear();
            PUSHED.clear();
            mirroring = false;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Rappel.CLIENT.clear();
        PUSHED.clear();
        mirroring = false;
    }"""),
])
patch(J + "rappel/Rappel.java", [
    ("""        if (!h.inverted() && in.forward() > 0.5 && pos.y >= h.topFeet() - 0.1 && climb(p, h, held)) {""",
     """        if (in.forward() > 0.5 && pos.y >= h.topFeet() - 0.1 && climb(p, h, held)) {   // forward = toward the roof"""),
    ("""        // the climb over: pulled up to the edge, a leg over, standing on the roof
        Vec3 land = best;""", """        if (h.inverted()) {                // over the edge the right way up
            SERVER.put(p.getUUID(), h.upright());
            p.refreshDimensions();
            sync(p, h.upright());
        }
        // the climb over: pulled up to the edge, a leg over, standing on the roof
        Vec3 land = best;"""),
    ("""    /** Forward at the top: onto the edge, or 1 block further in if that is roof too. */""",
     """    /** Toward the roof at the top (upside down too: turned upright first): onto the edge, or 1 block further in if that is roof too. */"""),
])
patch(ROOT + "tools/make_siege_assets.py", [
    ('''    "hud.m6s.rappel.controls": ("[%s] let go · [%s] flip · [%s] crash in · [%s] drop fast", "[%s] 놓기 · [%s] 거꾸로 · [%s] 돌입 · [%s] 빠르게 내려가기"),''',
     '''    "hud.m6s.rappel.controls": ("[%s] let go · [%s] flip · [%s] crash in · [%s] drop fast", "[%s] 놓기 · [%s] 거꾸로 · [%s] 돌입 · [%s] 빠르게 내려가기"),
    "hud.m6s.rappel.controls_inverted": ("[%s] down · [%s] up · [%s] let go · [%s] upright · [%s] crash in · [%s] drop fast",
                                         "[%s] 내려가기 · [%s] 올라가기 · [%s] 놓기 · [%s] 똑바로 · [%s] 돌입 · [%s] 빠르게 내려가기"),'''),
])
print("inverted controls patched")
