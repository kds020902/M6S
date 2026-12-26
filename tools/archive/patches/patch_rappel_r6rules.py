"""One-off: R6's rappel rules (from a roof edge you go over upside down; hooking on is a 0.4 s hold of the key; no
shield or mine from the rope, no shield blocking on it) and the local first-person rope drawn thin from the upper hand,
never across the view."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "rappel/RappelSeat.java", [
    ("""    private static final EntityDataAccessor<Vector3f> LAND = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.VECTOR3);""",
     """    private static final EntityDataAccessor<Vector3f> LAND = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.VECTOR3);
    /** START_ABOVE: the rappeller goes over the edge head first and ends upside down (R6, from a roof) */
    private static final EntityDataAccessor<Boolean> FLIP = SynchedEntityData.defineId(RappelSeat.class, EntityDataSerializers.BOOLEAN);"""),
    ("""        entityData.define(LAND, new Vector3f());
    }""", """        entityData.define(LAND, new Vector3f());
        entityData.define(FLIP, false);
    }

    /** going over the edge to hang upside down (set before it is added) */
    public void setFlip(boolean flip) {
        entityData.set(FLIP, flip);
    }

    public boolean flipping() {
        return entityData.get(FLIP) && kind() == START_ABOVE;
    }

    /** turned over this far by now (degrees about the way it faces): 0 on the roof, 180 upside down on the rope */
    public float flipRoll(float partial) {
        if (!flipping()) {
            return 0;
        }
        float k = Mth.clamp(tickCount + partial, 0, ABOVE_TICKS);
        return 180 * easeInOut(Mth.clamp((k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE), 0, 1));
    }"""),
    ("""            case START_ABOVE -> {       // back to the drop, leaning out over it onto the rope
                return k < AT_EDGE ? 10 * k / AT_EDGE : 10 + 25 * (float) Math.sin(Math.PI * (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE));
            }""", """            case START_ABOVE -> {       // back to the drop, leaning out over it onto the rope (turning over instead: flipRoll)
                if (flipping()) {
                    return 0;
                }
                return k < AT_EDGE ? 10 * k / AT_EDGE : 10 + 25 * (float) Math.sin(Math.PI * (k - AT_EDGE) / (ABOVE_TICKS - AT_EDGE));
            }"""),
])

patch(J + "rappel/Rappel.java", [
    ("""        if (over == null && fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
        }""", """        if (over == null && fromRoof) {
            seat.onBreak = null;
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), yaw, 20);
            // R6: from a roof edge over head first, hanging upside down from then on (turned over at the edge)
            seat.setFlip(true);
            seat.onCaught = () -> {
                Hang now = SERVER.get(p.getUUID());
                if (now != null && !now.inverted()) {
                    SERVER.put(p.getUUID(), now.flipped());
                    p.refreshDimensions();
                    sync(p, now.flipped());
                }
            };
        }"""),
    ("""    /** a hidden Levitation 0 effect while on the rope: the server's flying check leaves the player alone; it pulls nowhere */""",
     """    /** On the rope no shield blocks (R6: no shields while rappelling), vanilla's or any other mod's. */
    @SubscribeEvent
    public static void onUseStart(net.minecraftforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player p && of(p) != null
                && event.getItem().canPerformAction(net.minecraftforge.common.ToolActions.SHIELD_BLOCK)) {
            event.setCanceled(true);
        }
    }

    /** a hidden Levitation 0 effect while on the rope: the server's flying check leaves the player alone; it pulls nowhere */"""),
    ("""        p.setNoGravity(true);
        p.resetFallDistance();
        p.moveDist = 0;                    // no vanilla footsteps for the others either""",
     """        p.setNoGravity(true);
        p.resetFallDistance();
        p.moveDist = 0;                    // no vanilla footsteps for the others either
        if (p.isBlocking()) {
            p.stopUsingItem();             // a shield raised before hooking on comes down
        }"""),
])

patch(J + "siege/GadgetItem.java", [
    ("""    public InteractionResult use(ServerLevel level, Player player, ItemStack stack, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();""", """    public InteractionResult use(ServerLevel level, Player player, ItemStack stack, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        Direction face = hit.getDirection();
        if (type == Type.MINE && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {   // R6: no claymores from the rope
            tell(level, player, "message.m6s.gadget.not_on_rope", true);
            return InteractionResult.FAIL;
        }"""),
    ("""    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection())
                : chargeCheck(level, hit.getBlockPos(), hit.getDirection());""", """    public InteractionResult startHold(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        String fail = type == Type.SHIELD ? shieldCheck(level, hit.getBlockPos(), hit.getDirection())
                : chargeCheck(level, hit.getBlockPos(), hit.getDirection());
        if (type == Type.SHIELD && com.portvalkyrie.m6s.rappel.Rappel.of(player) != null) {   // R6: no shields from the rope
            fail = "not_on_rope";
        }"""),
])

patch(J + "client/RappelClient.java", [
    ("""    private static final int REEL = 8;
    private static final int TAP = 6;""", """    private static final int REEL = 8;
    private static final int TAP = 6;
    /** hooking on is a hold of the key, as in R6: 8 ticks (0.4 s), the prompt filling meanwhile */
    private static final int HOOK_HOLD = 8;
    private static int hooking;
    /** the hold that hooked on is still down: it is not the tap that lets go */
    private static boolean hookHeld;"""),
    ("""        boolean down = KEY_ATTACH.isDown();
        if (!down) {
            listShut = false;
        }""", """        boolean down = KEY_ATTACH.isDown();
        if (!down) {
            listShut = false;
            hookHeld = false;
        }"""),
    ("""        if (mine() != null) {
            canHook = false;
            if (down) {
                tap++;
            } else {""", """        if (mine() != null) {
            canHook = false;
            hooking = 0;
            if (hookHeld) {
                tap = 0;
            } else if (down) {
                tap++;
            } else {"""),
    ("""        if (p.tickCount % 4 == 0) {
            // no prompt (and no hook-on) while a barricade or reinforcement goes up or a gadget is held on
            canHook = Rappel.allowed(p) && !p.isPassenger() && !p.isSpectator() && DeployClient.kind(p) == null && !p.isUsingItem()
                    && Rappel.find(p) != null;
        }
        while (KEY_ATTACH.consumeClick()) {
            if (canHook) {
                listShut = true;
                canHook = false;
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.ATTACH));
            }
        }""", """        if (p.tickCount % 4 == 0) {
            // no prompt (and no hook-on) while a barricade or reinforcement goes up or a gadget is held on
            canHook = Rappel.allowed(p) && !p.isPassenger() && !p.isSpectator() && DeployClient.kind(p) == null && !p.isUsingItem()
                    && Rappel.find(p) != null;
        }
        while (KEY_ATTACH.consumeClick()) {
            // the hold is timed below
        }
        if (down && canHook && !hookHeld) {      // held through the prompt: hook on
            listShut = true;
            if (++hooking >= HOOK_HOLD) {
                hooking = 0;
                hookHeld = true;
                canHook = false;
                M6SNet.sendToServer(new RappelMessages.Action(Rappel.ATTACH));
            }
        } else {
            hooking = 0;                         // let go early, or nowhere to hook: nothing
        }"""),
    ("""        } else if (promptAlpha > 0.02f) {
            text = Component.translatable("hud.m6s.rappel.prompt", KEY_ATTACH.getTranslatedKeyMessage());
            a = promptAlpha;
        } else {
            return;
        }""", """        } else if (promptAlpha > 0.02f) {
            text = Component.translatable("hud.m6s.rappel.prompt", KEY_ATTACH.getTranslatedKeyMessage());
            a = promptAlpha;
        } else {
            return;
        }
        float fill = ropeAlpha > 0.02f ? 0 : Math.min(1, (hooking + (hooking > 0 ? partial : 0)) / HOOK_HOLD);"""),
    ("""        g.fill(x - 5, y - 3, x + tw + 5, y + 11, ((int) (a * 110)) << 24);""",
     """        g.fill(x - 5, y - 3, x + tw + 5, y + 11, ((int) (a * 110)) << 24);
        if (fill > 0) {                          // the hold filling the prompt
            g.fill(x - 5, y - 3, x - 5 + Math.round((tw + 10) * fill), y + 11, ((int) (a * 120)) << 24 | 0xE0B040);
        }"""),
    ("""        if (mc.player.getVehicle() instanceof RappelSeat seat) {
            event.setPitch(event.getPitch() + seat.camPitch(pt));
            event.setRoll(event.getRoll() + seat.camRoll(pt));
            return;
        }""", """        if (mc.player.getVehicle() instanceof RappelSeat seat) {
            event.setPitch(event.getPitch() + seat.camPitch(pt));
            event.setRoll(event.getRoll() + seat.camRoll(pt) + seat.flipRoll(pt));   // over the edge: turning upside down
            return;
        }"""),
    ("""        if (p.getVehicle() instanceof RappelSeat seat) {
            float lean = seat.lean(event.getPartialTick());
            float r = (float) Math.toRadians(yaw);
            ps.pushPose();
            ps.translate(0, 0.9, 0);
            ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(-lean), Mth.cos(r), 0, Mth.sin(r)));
            ps.translate(0, -0.9, 0);
            PUSHED.merge(p.getId(), 1, Integer::sum);
            return;
        }""", """        if (p.getVehicle() instanceof RappelSeat seat) {
            if (seat.flipping()) {           // over the edge head first, turning about the way it faces into the hang's flip
                float roll = seat.flipRoll(event.getPartialTick());
                Vec3 f = seat.outNormal().scale(-1);
                float mid = (p.getBbHeight() + 0.1f) / 2;
                ps.pushPose();
                ps.translate(0, mid, 0);
                ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(roll), (float) f.x, 0, (float) f.z));
                ps.translate(0, -mid, 0);
                PUSHED.merge(p.getId(), 1, Integer::sum);
                return;
            }
            float lean = seat.lean(event.getPartialTick());
            float r = (float) Math.toRadians(yaw);
            ps.pushPose();
            ps.translate(0, 0.9, 0);
            ps.mulPose(new org.joml.Quaternionf().rotateAxis((float) Math.toRadians(-lean), Mth.cos(r), 0, Mth.sin(r)));
            ps.translate(0, -0.9, 0);
            PUSHED.merge(p.getId(), 1, Integer::sum);
            return;
        }"""),
    ("""            Vec3 waist = body.add(0, 0.95, 0).subtract(out.scale(0.12)).add(out.scale(RappelPose.shift(p, pt)));   // the harness, as drawn
            rope(mc, ps, buffers, cam, hook, waist);""", """            Vec3 waist = body.add(0, 0.95, 0).subtract(out.scale(0.12)).add(out.scale(RappelPose.shift(p, pt)));   // the harness, as drawn
            if (p == mc.player && mc.getCameraEntity() == p && mc.options.getCameraType().isFirstPerson()) {
                // one's own rope, first person: thin, from the upper hand on it (front right, over the eye), and never
                // within 0.6 of the camera, so it can't fill the view whichever way one looks
                Vec3 look = Vec3.directionFromRotation(0, p.getViewYRot(pt));
                Vec3 right = new Vec3(-look.z, 0, look.x);
                Vec3 hand = cam.add(look.scale(0.35)).add(right.scale(0.25)).add(0, 0.25, 0);
                Vec3 d = hand.subtract(hook);
                double len = d.length(), cut = len;
                for (double s = len; s > 0; s -= 0.05) {   // back up the rope from the hand until it is clear of the camera
                    if (hook.add(d.scale(s / len)).distanceTo(cam) >= 0.6) {
                        cut = s;
                        break;
                    }
                    cut = 0;
                }
                if (cut > 0.05) {
                    rope(mc, ps, buffers, cam, hook, hook.add(d.scale(cut / len)), 0.01);
                }
            } else {
                rope(mc, ps, buffers, cam, hook, waist, 0.03);
            }"""),
    ("""                rope(mc, ps, buffers, cam, r.tie, end);""", """                rope(mc, ps, buffers, cam, r.tie, end, 0.03);"""),
    ("""    private static void rope(Minecraft mc, PoseStack ps, MultiBufferSource.BufferSource buffers, Vec3 cam, Vec3 a, Vec3 b) {
        Vec3 d = b.subtract(a);
        Vec3 s1 = d.cross(new Vec3(0, 1, 0));
        if (s1.lengthSqr() < 1e-6) {
            s1 = new Vec3(1, 0, 0);
        }
        s1 = s1.normalize().scale(0.03);
        Vec3 s2 = d.cross(s1).normalize().scale(0.03);""", """    private static void rope(Minecraft mc, PoseStack ps, MultiBufferSource.BufferSource buffers, Vec3 cam, Vec3 a, Vec3 b, double w) {
        Vec3 d = b.subtract(a);
        Vec3 s1 = d.cross(new Vec3(0, 1, 0));
        if (s1.lengthSqr() < 1e-6) {
            s1 = new Vec3(1, 0, 0);
        }
        s1 = s1.normalize().scale(w);
        Vec3 s2 = d.cross(s1).normalize().scale(w);"""),
])

patch(ROOT + "tools/make_siege_assets.py", [
    ('''    "message.m6s.gadget.occupied":''', '''    "message.m6s.gadget.not_on_rope": ("Not while rappelling", "레펠 중에는 설치할 수 없어요"),
    "message.m6s.gadget.occupied":'''),
    ('''    "key.m6s.rappel": ("Rappel (press to hook on, tap to let go)", "레펠 걸기"),''',
     '''    "key.m6s.rappel": ("Rappel (hold to hook on, tap to let go)", "레펠 걸기"),'''),
])
print("rappel R6 rules patched")
