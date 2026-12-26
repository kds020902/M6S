"""One-off: rappel client, round 5. One press of the attach key hooks on where a prompt says it can (the player list
stays shut for that press); a controls prompt on the rope; the grapple's throw drawn; the rope reels back up after
letting go; a crouch on touching down; holding the rope (arms up) and leaning off the wall while hanging."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/client/RappelClient.java"
s = open(p, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:80])
    s = s.replace(a, b)


rep("""    private static final int HOLD = 30;""", """    /** the rope reeling back up to its tie after letting go, ticks */
    private static final int REEL = 8;""")
rep("""    private static int hold, tap;
    private static boolean holdValid, waitRelease;""", """    private static int tap;
    /** a hook spot is in reach: the prompt shows, and a press of the attach key hooks on */
    private static boolean canHook;
    /** this press of the attach key was the rappel's: the player list stays shut until it is let go */
    private static boolean listShut;
    private static float promptAlpha, ropeAlpha;
    private static long seatEnd = Long.MIN_VALUE;
    private record Reel(Vec3 tie, Vec3 from, long start) {
    }

    private static final java.util.List<Reel> REELS = new java.util.ArrayList<>();
    /** the rappeller holding the rope: both hands up on it (not with a gun, whose own pose wins) */
    private static final net.minecraft.client.model.HumanoidModel.ArmPose ROPE = net.minecraft.client.model.HumanoidModel.ArmPose.create(
            "M6S_ROPE", true, (model, entity, arm) -> {
                model.rightArm.xRot = -2.55f;
                model.leftArm.xRot = -2.35f;
                model.rightArm.yRot = -0.25f;
                model.leftArm.yRot = 0.3f;
                model.rightArm.zRot = 0.1f;
                model.leftArm.zRot = -0.1f;
            });""")
rep("""    public static void sync(int entity, Hang hang) {
        Minecraft mc = Minecraft.getInstance();
        if (hang == null) {
            Rappel.CLIENT.remove(entity);
        } else {""", """    public static void sync(int entity, Hang hang) {
        Minecraft mc = Minecraft.getInstance();
        if (hang == null) {
            Hang was = Rappel.CLIENT.remove(entity);
            Entity e = mc.level == null ? null : mc.level.getEntity(entity);
            boolean entering = e != null && e.getVehicle() instanceof RappelSeat seat && seat.kind() == RappelSeat.CRASH;
            if (was != null && e != null && !entering) {          // the rope reels back up to its tie
                RappelGeo.Held held = RappelGeo.hold(mc.level, was, e.position(), was.out0().getStepX(), was.out0().getStepZ());
                if (held != null) {
                    REELS.add(new Reel(held.anchor(was).add(held.normal().scale(0.08)), e.position().add(0, 0.95, 0), mc.level.getGameTime()));
                }
            }
            if (mc.player != null && mc.player.getId() == entity && !(mc.player.getVehicle() instanceof RappelSeat)
                    && mc.level != null && mc.level.getGameTime() - seatEnd > 3) {
                crouch = 6;                         // touched down: a short crouch as the rope comes off
            }
        } else {""")
rep("""        if (onSeat) {
            onSeat = false;
            if (seatKind == RappelSeat.CRASH) {
                crouch = 12;                // landed inside
            }
        }""", """        if (onSeat) {
            onSeat = false;
            seatEnd = mc.level.getGameTime();
            if (seatKind == RappelSeat.CRASH) {
                crouch = 12;                // landed inside
            }
        }""")
i = s.index("    /**\n     * The rappel keys. Off the rope")
j = s.index("    /** Upside down the view rolls over; through a window entry it swings")
s = s[:i] + '''    /**
     * The rappel keys. Off the rope (with the rope in the inventory, or in creative): wherever find() has a spot the
     * prompt shows, and one press of the attach key asks the server to hook on (the player list stays shut for that
     * press). On the rope: the flip key turns you over, a tap of the attach key lets go.
     */
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            canHook = false;
            return;
        }
        long now = mc.level.getGameTime();
        REELS.removeIf(r -> now - r.start > REEL);
        boolean down = KEY_ATTACH.isDown();
        if (!down) {
            listShut = false;
        }
        if (mc.screen != null) {
            tap = 0;
            return;
        }
        if (mine() != null) {
            canHook = false;
            if (down) {
                tap++;
            } else {
                if (tap > 0 && tap <= TAP && !(p.getVehicle() instanceof RappelSeat)) {
                    M6SNet.sendToServer(new RappelMessages.Action(Rappel.RELEASE));
                }
                tap = 0;
            }
            while (KEY_ATTACH.consumeClick()) {
                // the tap is timed above
            }
            while (KEY_FLIP.consumeClick()) {
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.FLIP));
            }
            return;
        }
        tap = 0;
        while (KEY_FLIP.consumeClick()) {
            // nothing to flip off the rope
        }
        if (p.tickCount % 4 == 0) {
            canHook = Rappel.allowed(p) && !p.isPassenger() && !p.isSpectator() && Rappel.find(p) != null;
        }
        while (KEY_ATTACH.consumeClick()) {
            if (canHook) {
                listShut = true;
                canHook = false;
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.ATTACH));
            }
        }
    }

    /** while the rappel prompt shows (or its press is still held), the attach key is the rappel's: no player list */
    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if ((canHook || listShut) && KEY_ATTACH.isDown() && event.getOverlay().id().equals(VanillaGuiOverlay.PLAYER_LIST.id())) {
            event.setCanceled(true);
        }
    }

    /** the key prompts, small, bottom centre over the hotbar and clear of the action bar; they fade in and out */
    public static void hud(net.minecraftforge.client.gui.overlay.ForgeGui gui, net.minecraft.client.gui.GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        boolean hanging = mine() != null && !(mc.player.getVehicle() instanceof RappelSeat);
        promptAlpha = Mth.clamp(promptAlpha + (canHook && !hanging ? 0.12f : -0.12f), 0, 1);
        ropeAlpha = Mth.clamp(ropeAlpha + (hanging ? 0.12f : -0.12f), 0, 1);
        Component text;
        float a;
        if (ropeAlpha > 0.02f) {
            text = Component.translatable("hud.m6s.rappel.controls", KEY_ATTACH.getTranslatedKeyMessage(), KEY_FLIP.getTranslatedKeyMessage(),
                    mc.options.keyJump.getTranslatedKeyMessage(), mc.options.keyShift.getTranslatedKeyMessage());
            a = ropeAlpha;
        } else if (promptAlpha > 0.02f) {
            text = Component.translatable("hud.m6s.rappel.prompt", KEY_ATTACH.getTranslatedKeyMessage());
            a = promptAlpha;
        } else {
            return;
        }
        net.minecraft.client.gui.Font font = mc.font;
        int tw = font.width(text);
        int x = (w - tw) / 2, y = h - 84;
        int alpha = Math.max(4, (int) (a * 255));
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.fill(x - 5, y - 3, x + tw + 5, y + 11, ((int) (a * 110)) << 24);
        g.drawString(font, text, x, y, (alpha << 24) | 0xF2E6C8, true);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

''' + s[j:]
# hanging pose: arms on the rope, leaning off the wall
rep("""        float yaw = Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot);
        PoseStack ps = event.getPoseStack();
        if (p.getVehicle() instanceof RappelSeat seat) {""", """        float yaw = Mth.rotLerp(event.getPartialTick(), p.yBodyRotO, p.yBodyRot);
        PoseStack ps = event.getPoseStack();
        Hang hang = Rappel.CLIENT.get(p.getId());
        if (hang != null && !hang.inverted() && !(p.getVehicle() instanceof RappelSeat)) {
            // holding the rope (unless a gun is out: its own pose), the body leaning off the wall, feet to it
            if (com.tacz.guns.api.item.IGun.getIGunOrNull(p.getMainHandItem()) == null) {
                event.getRenderer().getModel().rightArmPose = ROPE;
                event.getRenderer().getModel().leftArmPose = ROPE;
            }
            RappelGeo.Held held = RappelGeo.hold(p.level(), hang, p.position(), hang.out0().getStepX(), hang.out0().getStepZ());
            if (held != null) {
                Vec3 t = held.tangent();
                ps.pushPose();
                ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(-12), (float) t.x, 0, (float) t.z));
                PUSHED.merge(p.getId(), 1, Integer::sum);
            }
            return;
        }
        if (p.getVehicle() instanceof RappelSeat seat) {""")
# the rope: during the grapple's throw, from the hands up to the flying hook
rep("""            Vec3 out = held.normal();
            Vec3 hook = held.anchor(h).add(out.scale(0.08)).add(0, 0.04, 0);""", """            Vec3 out = held.normal();
            Vec3 hook = held.anchor(h).add(out.scale(0.08)).add(0, 0.04, 0);
            if (p.getVehicle() instanceof RappelSeat seat && seat.kind() == RappelSeat.START_BELOW && seat.tickCount + pt < RappelSeat.CAUGHT) {
                float u = (seat.tickCount + pt) / RappelSeat.CAUGHT;   // thrown up in an arc from the hands
                Vec3 hand = body.add(0, 1.45, 0).add(out.scale(-0.2));
                hook = hand.lerp(hook, u).add(out.scale(1.2 * Math.sin(Math.PI * u))).add(0, 0.8 * Math.sin(Math.PI * u), 0);
            }""")
# the reels: the rope running back up to its tie
rep("""        buffers.endBatch(Sheets.cutoutBlockSheet());   // the hooks
    }""", """        long now = mc.level.getGameTime();
        for (Reel r : REELS) {
            float u = Mth.clamp((now - r.start + pt) / REEL, 0, 1);
            Vec3 end = r.from.lerp(r.tie, u * u);
            if (end.distanceTo(r.tie) > 0.05) {
                rope(mc, ps, buffers, cam, r.tie, end);
            }
        }
        buffers.endBatch(Sheets.cutoutBlockSheet());   // the hooks
    }""")
rep("""        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || Rappel.CLIENT.isEmpty() || mc.level == null) {""",
    """        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || Rappel.CLIENT.isEmpty() && REELS.isEmpty() || mc.level == null) {""")
open(p, "w", encoding="utf-8").write(s)

p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/client/ClientSetup.java"
s = open(p, encoding="utf-8").read()
rep("""        event.registerAboveAll("drone", DroneClient::hud);""", """        event.registerAboveAll("drone", DroneClient::hud);
        event.registerAbove(net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.id(), "rappel_prompt", RappelClient::hud);""")
open(p, "w", encoding="utf-8").write(s)

p = "E:/CurseForge/m6s-mod/tools/make_siege_assets.py"
s = open(p, encoding="utf-8").read()
rep('''    "message.m6s.rappel.hooking": ("Hooking the rope", "레펠 거는 중"),''', '''    "message.m6s.rappel.hooking": ("Hooking the rope", "레펠 거는 중"),
    "hud.m6s.rappel.prompt": ("Rappel [%s]", "레펠 [%s]"),
    "hud.m6s.rappel.controls": ("[%s] let go · [%s] flip · [%s] crash in · [%s] drop fast", "[%s] 놓기 · [%s] 거꾸로 · [%s] 돌입 · [%s] 빠르게 내려가기"),''')
open(p, "w", encoding="utf-8").write(s)
print("client round 5 patched")
