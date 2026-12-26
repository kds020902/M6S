"""One-off (group 2): the breach charges' hold and detonator on the client: KitClientExtensions' third-person poses
and first-person item motion, ClientSetup's predicates and models, GadgetRenderer's lamp and thermite flash."""
ROOT = "E:/CurseForge/m6s-mod/"
J = ROOT + "src/main/java/com/portvalkyrie/m6s/"


def patch(path, pairs):
    s = open(path, encoding="utf-8").read()
    for a, b in pairs:
        assert s.count(a) == 1, (path, s.count(a), a[:90])
        s = s.replace(a, b)
    open(path, "w", encoding="utf-8").write(s)


patch(J + "client/KitClientExtensions.java", [
    (""" *   <li>Charges, while right click is held on the wall (vanilla item use): both hands raise the charge to the wall
 *   and press it on, with a last push as it sticks.</li>
 * </ul>""", """ *   <li>Charges, while right click is held on the wall (vanilla item use): both hands raise the charge to the wall
 *   and press it on, with a last push as it sticks. The breach charges (R6): once on the wall (ChargeClient draws
 *   it there) the soft breach's hands follow its top half up and smooth it down, the hard breach's press its middle
 *   and then each corner.</li>
 *   <li>The breach charges' detonator: held out in front, a dip of the arm at each press.</li>
 * </ul>"""),
    ("""    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {
        float t = plant(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float x = -0.75f - 0.85f * Math.min(1, t / 0.55f) - knock(t, 0.7f) * 0.18f;
        pose(model, x - crouch(entity), 0.28f);
    });""", """    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {
        float pt = Minecraft.getInstance().getFrameTime();
        float t = plant(entity, pt);
        if (t < 0 || ChargeClient.handPass()) {
            return;
        }
        GadgetItem g = ChargeClient.holding(entity);
        if (g == null) {   // the cluster charge
            float x = -0.75f - 0.85f * Math.min(1, t / 0.55f) - knock(t, 0.7f) * 0.18f;
            pose(model, x - crouch(entity), 0.28f);
            return;
        }
        float k = ChargeClient.done(entity, pt), c = crouch(entity);
        if (k < g.contactTick()) {      // up to the wall
            pose(model, -0.75f - 0.85f * DeployClient.easeInOut(k / g.contactTick()) - c, 0.28f);
            return;
        }
        if (g.chargeKind() == com.portvalkyrie.m6s.siege.ChargeEntity.Kind.BREACH) {
            float up = phase(k, GadgetItem.BREACH_CONTACT, GadgetItem.BREACH_UNFOLDED);
            float down = phase(k, GadgetItem.BREACH_UNFOLDED, GadgetItem.BREACH_SMOOTHED);
            float away = phase(k, GadgetItem.BREACH_SMOOTHED, GadgetItem.HOLD);
            pose(model, -1.6f - 0.35f * up + 0.45f * down + 0.7f * away - c, 0.28f + 0.15f * down);
            return;
        }
        // the hard breach: both on its middle, then a corner each in turn, then down
        float away = phase(k, GadgetItem.HARD_DONE, GadgetItem.HARD_HOLD);
        for (HumanoidArm side : HumanoidArm.values()) {
            boolean left = side == HumanoidArm.LEFT;
            float x = -1.55f, spread = 0.3f;
            for (int i = 0; i < 4; i++) {
                if ((i % 2 == 0) != left) {
                    continue;
                }
                int peak = GadgetItem.HARD_CORNERS[i];
                float w = DeployClient.easeInOut(k < peak ? phase(k, peak - 4, peak) : 1 - phase(k, peak + 1, peak + 3));
                x += w * ((i < 2 ? -1.95f : -1.25f) - x) - 0.12f * ChargeClient.kick(k, peak - 1);
                spread += w * 0.2f;
            }
            ModelPart a = left ? model.leftArm : model.rightArm;
            a.xRot = x + 0.8f * away - c;
            a.yRot = left ? spread : -spread;
            a.zRot = left ? -0.06f : 0.06f;
        }
    });

    /** the breach charges' detonator held out in front, the arm dipping at the thumb's press */
    private static final HumanoidModel.ArmPose DETONATOR = HumanoidModel.ArmPose.create("M6S_DETONATOR", false, (model, entity, arm) -> {
        if (ChargeClient.handPass()) {
            return;
        }
        ModelPart a = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        a.xRot = a.xRot * 0.5f - 0.9f + 0.12f * ChargeClient.press(entity, Minecraft.getInstance().getFrameTime());
        a.yRot = arm == HumanoidArm.RIGHT ? -0.1f : 0.1f;
    });"""),
    ("""    /** 0..1 of a charge being held against a wall, -1 when the entity is not holding one there */
    private static float plant(LivingEntity e, float partialTick) {
        ItemStack using = e.getUseItem();
        if (!e.isUsingItem() || !(using.getItem() instanceof GadgetItem g) || !g.isCharge()) {
            return -1;
        }
        float done = GadgetItem.HOLD - e.getUseItemRemainingTicks() + partialTick;
        return Math.max(0, Math.min(1, done / GadgetItem.HOLD));
    }""", """    /** 0..1 of a charge being held against a wall, -1 when the entity is not holding one there */
    private static float plant(LivingEntity e, float partialTick) {
        ItemStack using = e.getUseItem();
        if (!e.isUsingItem() || !(using.getItem() instanceof GadgetItem g) || !g.isCharge()) {
            return -1;
        }
        float done = g.holdTicks() - e.getUseItemRemainingTicks() + partialTick;
        return Math.max(0, Math.min(1, done / g.holdTicks()));
    }"""),
    ("""        if (plant(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return PLANT;
        }""", """        if (plant(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return PLANT;
        }
        if (hand == InteractionHand.MAIN_HAND && ChargeClient.detonator(entity, stack)) {
            return DETONATOR;
        }"""),
    ("""        float p0 = plant(player, partialTick);
        if (p0 >= 0 && player.getUseItem() == stack) {   // raise the charge to the wall, then press it on
            float reach = Math.min(1, p0 / 0.55f);
            float press = knock(p0, 0.7f);""", """        float p0 = plant(player, partialTick);
        if (p0 >= 0 && player.getUseItem() == stack) {   // raise the charge to the wall, then press it on
            GadgetItem g = ChargeClient.holding(player);   // a breach charge: up to the wall by the contact (then ChargeClient's hands)
            float reach = g != null ? DeployClient.easeInOut(ChargeClient.done(player, partialTick) / g.contactTick()) : Math.min(1, p0 / 0.55f);
            float press = g != null ? 0 : knock(p0, 0.7f);"""),
])

patch(J + "client/ClientSetup.java", [
    ("""            ItemProperties.register(Siege.BARRICADE_KIT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.handsFree(entity) ? 1f : 0f);""",
     """            ItemProperties.register(Siege.BARRICADE_KIT.get(), new ResourceLocation(M6S.MODID, "placed"),
                    (stack, level, entity, seed) -> entity != null && DeployClient.handsFree(entity) ? 1f : 0f);
            // the breach charges (R6): the item is its detonator while one of the holder's waits on a wall; the hand is
            // empty once the charge being put on has gone onto the wall
            for (net.minecraft.world.item.Item it : java.util.List.of(Siege.BREACH_CHARGE.get(), Siege.HARD_BREACH.get())) {
                ItemProperties.register(it, new ResourceLocation(M6S.MODID, "detonator"),
                        (stack, level, entity, seed) -> entity != null && ChargeClient.detonator(entity, stack) ? 1f : 0f);
                ItemProperties.register(it, new ResourceLocation(M6S.MODID, "placing"),
                        (stack, level, entity, seed) -> entity != null && ChargeClient.placing(entity, stack) ? 1f : 0f);
            }"""),
    ("""        event.register(GadgetRenderer.CLUSTER_LIGHT);""", """        event.register(GadgetRenderer.CLUSTER_LIGHT);
        ChargeClient.models().forEach(event::register);   // the soft breach's halves, the detonator's parts"""),
])

patch(J + "client/GadgetRenderer.java", [
    ("""    /** Model space: the charge lies in x-y, its front towards +z; turn +z to the face it is stuck on. */
    private static void faceTo(PoseStack pose, Direction face) {""", """    /** Model space: the charge lies in x-y, its front towards +z; turn +z to the face it is stuck on. */
    static void faceTo(PoseStack pose, Direction face) {"""),
    ("""        boolean blink = switch (c.kind()) {
            case BREACH, CLUSTER -> (c.tickCount / 5) % 2 == 0;
            case HARD -> true;   // the igniter glows the whole time
        };""", """        boolean blink = switch (c.state()) {
            case ChargeEntity.WAITING -> (c.tickCount / 10) % 2 == 0;   // armed, waiting for the detonator
            case ChargeEntity.SET_OFF -> true;
            default -> (c.tickCount / 5) % 2 == 0;
        };"""),
    ("""        if (c.kind() == ChargeEntity.Kind.HARD) {
            cutLine(c, face, partialTick, pose, buffers);
        }""", """        if (c.kind() == ChargeEntity.Kind.HARD && c.state() == ChargeEntity.SET_OFF) {   // the flash through once set off
            cutLine(c, face, partialTick, pose, buffers);
        }"""),
    ("""/**
 * Charges are drawn as their R6 models stuck flat on the face (the soft breach's frame of strips with its blinking
 * detonator, Thermite's big frame of canisters), mines as their item on the floor. A burning hard breach also
 * shows its cut line glowing on the far side of the wall, spreading as it burns through.
 */""", """/**
 * Charges are drawn as their R6 models stuck flat on the face (the soft breach's frame of strips with its blinking
 * detonator, Thermite's big frame of canisters), mines as their item on the floor. A hard breach set off also
 * shows its cut line glowing on the far side of the wall, spreading as it flashes through.
 */"""),
])
print("breach client patched")
