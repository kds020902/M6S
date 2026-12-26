"""One-off: wire RappelPose (R6 bent-knee rappel body) into RappelClient and ClientSetup (NEA compat when present)."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "client/RappelPose.java", [
    ("""    static void arms(Player p, PlayerModel<?> model, boolean right, boolean left) {""",
     """    static void arms(net.minecraft.world.entity.LivingEntity p, HumanoidModel<?> model, boolean right, boolean left) {"""),
])
patch(J + "client/RappelClient.java", [
    ("""    /** the rappeller holding the rope: both hands up on it (not with a gun, whose own pose wins) */
    private static final net.minecraft.client.model.HumanoidModel.ArmPose ROPE = net.minecraft.client.model.HumanoidModel.ArmPose.create(
            "M6S_ROPE", true, (model, entity, arm) -> {
                model.rightArm.xRot = -2.55f;
                model.leftArm.xRot = -2.35f;
                model.rightArm.yRot = -0.25f;
                model.leftArm.yRot = 0.3f;
                model.rightArm.zRot = 0.1f;
                model.leftArm.zRot = -0.1f;
            });""", """    /** the rappeller holding the rope: one hand high on it, one low on the brake, climbing hand over hand (RappelPose; not with a gun) */
    private static final net.minecraft.client.model.HumanoidModel.ArmPose ROPE = net.minecraft.client.model.HumanoidModel.ArmPose.create(
            "M6S_ROPE", true, (model, entity, arm) -> RappelPose.arms(entity, model, true, true));"""),
    ("""        long now = mc.level.getGameTime();
        REELS.removeIf(r -> now - r.start > REEL);""", """        long now = mc.level.getGameTime();
        REELS.removeIf(r -> now - r.start > REEL);
        if (!mc.isPaused()) {
            RappelPose.tick(mc);
        }"""),
    ("""        Hang hang = Rappel.CLIENT.get(p.getId());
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
        if (p.getVehicle() instanceof RappelSeat seat) {""", """        Hang hang = Rappel.CLIENT.get(p.getId());
        if (hang != null && !hang.inverted() && !(p.getVehicle() instanceof RappelSeat)) {
            // holding the rope (unless a gun is out: its own pose); sitting back in the harness, knees bent, feet on the wall
            if (com.tacz.guns.api.item.IGun.getIGunOrNull(p.getMainHandItem()) == null) {
                event.getRenderer().getModel().rightArmPose = ROPE;
                event.getRenderer().getModel().leftArmPose = ROPE;
            }
            int pushed = RappelPose.pre(event, hang);
            if (pushed > 0) {
                PUSHED.merge(p.getId(), pushed, Integer::sum);
            }
            return;
        }
        if (hang != null && !hang.inverted() && p.getVehicle() instanceof RappelSeat) {
            RappelPose.pre(event, hang);     // the legs blend into the seat's straight ones
        }
        if (p.getVehicle() instanceof RappelSeat seat) {"""),
    ("""    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        Integer n = PUSHED.remove(event.getEntity().getId());""", """    @SubscribeEvent
    public static void onRenderPost(RenderPlayerEvent.Post event) {
        RappelPose.post(event);             // the split legs, in the pushes made in Pre
        Integer n = PUSHED.remove(event.getEntity().getId());"""),
    ("""            Vec3 waist = body.add(0, 0.95, 0).subtract(out.scale(0.12));""",
     """            Vec3 waist = body.add(0, 0.95, 0).subtract(out.scale(0.12)).add(out.scale(RappelPose.shift(p, pt)));   // the harness, as drawn"""),
    ("""        if (event.getLevel().isClientSide()) {
            Rappel.CLIENT.clear();
            PUSHED.clear();
            mirroring = false;
        }""", """        if (event.getLevel().isClientSide()) {
            Rappel.CLIENT.clear();
            PUSHED.clear();
            mirroring = false;
            RappelPose.clear();
        }"""),
])
patch(J + "client/ClientSetup.java", [
    ("""    public static void setup(FMLClientSetupEvent event) {""", """    public static void setup(FMLClientSetupEvent event) {
        if (net.minecraftforge.fml.ModList.get().isLoaded("notenoughanimations")) {
            event.enqueueWork(RappelNea::register);     // our rappel pose over NEA's animations
        }"""),
])
print("rappel pose wired")
