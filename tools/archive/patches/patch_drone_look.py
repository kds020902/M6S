"""One-off: the drone look is the player's own rotation (no per-frame snap-back), the camera handler runs last,
first person is forced; the drone dies to any hit and is smaller."""
S = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(S + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(S + path, "w", encoding="utf-8").write(s)


patch("client/DroneClient.java", [
    (""" * Driving a drone from its camera. The server says which drone (View); the camera becomes the drone, the body's
 * movement input is held at zero, WASD / Space / mouse look go to the server every tick (Input), left click pings,
 * Shift goes back to the body, V reconnects or cycles. Also draws the HUD and the team's "!" ping markers.
 */""", """ * Driving a drone from its camera. The server says which drone (View); the camera becomes the drone, the body's
 * movement input is held at zero, WASD / Space / mouse look go to the server every tick (Input), left click pings,
 * Shift goes back to the body, V reconnects or cycles. Also draws the HUD and the team's "!" ping markers.
 * <p>
 * The look is the player's own rotation: the mouse turns the player as always and that IS the drone camera (the
 * body turns with it while driving and faces back where it was on return). Snapping the body back every frame and
 * keeping a separate look made the many camera mods in the pack (TACZ, ParCool, ZeroContact, lrtactical, Superb
 * Warfare, ...) that read the player's rotation fight the drone view. The camera handler runs last and always
 * writes the drone look; first person is held while driving.
 */"""),
    ("""        if (!active()) {
            bodyYaw = mc.player.getYRot();
            bodyPitch = mc.player.getXRot();
            lookYaw = bodyYaw;
            savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        Entity e = mc.level == null ? null : mc.level.getEntity(m.id());
        if (e != null) {
            lookYaw = e.getYRot();
        }
        lookPitch = 0;""", """        if (!active()) {
            bodyYaw = mc.player.getYRot();
            bodyPitch = mc.player.getXRot();
            savedCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        Entity e = mc.level == null ? null : mc.level.getEntity(m.id());
        face(mc.player, e != null ? e.getYRot() : mc.player.getYRot(), 0);   // look where the drone faces"""),
    ("""    private static void stop() {
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.player != null) {
            mc.setCameraEntity(mc.player);
            if (savedCamera != null) {
                mc.options.setCameraType(savedCamera);
            }
        }""", """    /** turn the player (the drone look) to yaw / pitch at once, with no interpolation from the old view */
    private static void face(LocalPlayer p, float yaw, float pitch) {
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.yRotO = yaw;
        p.xRotO = pitch;
        p.setYHeadRot(yaw);
        p.yBodyRot = yaw;
    }

    private static void stop() {
        Minecraft mc = Minecraft.getInstance();
        if (active() && mc.player != null) {
            mc.setCameraEntity(mc.player);
            face(mc.player, bodyYaw, bodyPitch);   // back to where the body was facing
            if (savedCamera != null) {
                mc.options.setCameraType(savedCamera);
            }
        }"""),
    ("""        if (mc.getCameraEntity() != drone) {
            mc.setCameraEntity(drone);
        }""", """        if (mc.getCameraEntity() != drone) {
            mc.setCameraEntity(drone);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) {   // F5 does nothing while driving
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        LocalPlayer p = mc.player;
        float pitch = Math.max(-35, Math.min(30, p.getXRot()));
        if (pitch != p.getXRot()) {
            p.setXRot(pitch);
        }
        lookYaw = p.getYRot();
        lookPitch = pitch;"""),
    ("""    /** Mouse look turns the drone camera; the body keeps facing where it was. */
    @SubscribeEvent
    public static void onFrame(TickEvent.RenderTickEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (event.phase != TickEvent.Phase.START || !active() || p == null) {
            return;
        }
        lookYaw += p.getYRot() - bodyYaw;
        lookPitch = Math.max(-35, Math.min(30, lookPitch + p.getXRot() - bodyPitch));
        p.setYRot(bodyYaw);
        p.setXRot(bodyPitch);
        p.yRotO = bodyYaw;
        p.xRotO = bodyPitch;
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        if (active() && event.getCamera().getEntity().getId() == droneId) {
            event.setYaw(lookYaw);
            event.setPitch(lookPitch);
        }
    }""", """    /** The drone camera looks exactly where the mouse points, whatever other camera mods did before us. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (active() && p != null && event.getCamera().getEntity().getId() == droneId) {
            float partial = (float) event.getPartialTick();
            event.setYaw(p.getViewYRot(partial));
            event.setPitch(Math.max(-35, Math.min(30, p.getViewXRot(partial))));
            event.setRoll(0);
        }
    }"""),
    ("""import net.minecraftforge.eventbus.api.SubscribeEvent;""", """import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;"""),
])

patch("drone/DroneEntity.java", [
    ("""    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }""", """    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** One hit of anything (bullet, melee, blast, fire, a mine) and it is gone; falls and squeezing don't count. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || amount <= 0 || isInvulnerableTo(source) || isDeadOrDying()
                || source.is(net.minecraft.tags.DamageTypeTags.IS_FALL) || source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)) {
            return false;
        }
        invulnerableTime = 0;
        return super.hurt(source, getMaxHealth() * 100f);
    }"""),
    (""" * it (TACZ picks any pickable, living entity): about two rifle rounds and it pops. Blasts finish it too.""",
     """ * it (TACZ picks any pickable, living entity): any hit at all and it pops."""),
])

patch("siege/Siege.java", [
    ("""                    .sized(0.45f, 0.25f).clientTrackingRange(8).updateInterval(1).build("drone"));""",
     """                    .sized(0.3f, 0.18f).clientTrackingRange(8).updateInterval(1).build("drone"));"""),
])

patch("client/DroneRenderer.java", [
    ("""        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partialTick, drone.yBodyRotO, drone.yBodyRot)));
        pose.translate(-0.5, 0, -0.5);""", """        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partialTick, drone.yBodyRotO, drone.yBodyRot)));
        pose.scale(SCALE, SCALE, SCALE);   // the model is drawn for a 0.45 drone; the drone is 0.3 x 0.18 now
        pose.translate(-0.5, 0, -0.5);"""),
    ("""    public static final ResourceLocation MODEL = new ResourceLocation(M6S.MODID, "entity/drone");""",
     """    public static final ResourceLocation MODEL = new ResourceLocation(M6S.MODID, "entity/drone");
    private static final float SCALE = 0.3f / 0.45f;"""),
    ("""        shadowRadius = 0.25f;""", """        shadowRadius = 0.17f;"""),
])
print("drone look patched")
