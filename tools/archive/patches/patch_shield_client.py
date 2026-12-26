"""One-off: wire the shield motions in: packets, ghost models, the arm pose and first-person hand while putting it down;
GadgetEvents drops the instant pick-up (ShieldPickup now)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(J + path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(J + path, "w", encoding="utf-8").write(s)


patch("net/M6SNet.java", [
    ("""        CHANNEL.registerMessage(8, RappelMessages.Action.class, RappelMessages.Action::encode, RappelMessages.Action::decode,
                RappelMessages.Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));""",
     """        CHANNEL.registerMessage(8, RappelMessages.Action.class, RappelMessages.Action::encode, RappelMessages.Action::decode,
                RappelMessages.Action::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(9, ShieldMessages.Pick.class, ShieldMessages.Pick::encode, ShieldMessages.Pick::decode,
                ShieldMessages.Pick::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(10, ShieldMessages.Fold.class, ShieldMessages.Fold::encode, ShieldMessages.Fold::decode,
                ShieldMessages.Fold::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));"""),
    ('private static final String VERSION = "4";', 'private static final String VERSION = "5";'),
])
patch("client/ClientSetup.java", [
    ("""        DeployClient.ghosts().forEach(event::register);""", """        DeployClient.ghosts().forEach(event::register);
        event.register(ShieldClient.PLATE);
        event.register(ShieldClient.LEG);
        event.register(ShieldClient.UPPER);"""),
])
patch("client/KitClientExtensions.java", [
    ("""    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {""",
     """    /** putting the shield down: both arms set it down in front, push the panel up, hold it while the legs go out */
    private static final HumanoidModel.ArmPose SHIELD = HumanoidModel.ArmPose.create("M6S_SHIELD", true, (model, entity, arm) -> {
        float t = ShieldClient.deploying(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float x = t < 0.25f ? -1.05f + 0.5f * t / 0.25f : t < 0.7f ? -0.55f - 0.45f * (float) Math.sin(Math.PI * (t - 0.25f) / 0.45f) : -0.7f;
        pose(model, x - crouch(entity), 0.25f);
    });

    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {"""),
    ("""    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {""",
     """    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        if (ShieldClient.deploying(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return SHIELD;
        }"""),
    ("""        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float p0 = plant(player, partialTick);""", """        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float sh = ShieldClient.deploying(player, partialTick);
        if (sh >= 0 && player.getUseItem() == stack) {   // the folded shield goes down in front and out of view
            float d = Math.min(1, sh / 0.3f);
            pose.translate(side * (0.25f - 0.15f * d), -0.55f - 0.7f * d, -0.7f - 0.2f * d);
            pose.mulPose(Axis.XP.rotationDegrees(-20f * d));
            return true;
        }
        float p0 = plant(player, partialTick);"""),
])
s = open(J + "siege/GadgetEvents.java", encoding="utf-8").read()
a = s.index("    /**\n     * Sneak + right click on either half of a deployable shield")
b = s.index("    /** A punch on a barricade knocks it")
s = s[:a] + s[b:]
open(J + "siege/GadgetEvents.java", "w", encoding="utf-8").write(s)
print("shield client wired")
