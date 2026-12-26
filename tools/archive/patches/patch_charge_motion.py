"""One-off: the charge-planting motion (third-person pose, first-person transform) in KitClientExtensions."""
p = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/client/KitClientExtensions.java"
s = open(p, encoding="utf-8").read()


def rep(a, b, n=1):
    global s
    assert s.count(a) == n, (s.count(a), a[:90])
    s = s.replace(a, b)


rep(''' *   <li>Reinforcement: arms come up from low, pushing the panel up the wall, then shove it home as the struts
 *   kick out (on a floor: pressing down).</li>
 * </ul>''', ''' *   <li>Reinforcement: arms come up from low, pushing the panel up the wall, then shove it home as the struts
 *   kick out (on a floor: pressing down).</li>
 *   <li>Charges, while right click is held on the wall (vanilla item use): both hands raise the charge to the wall
 *   and press it on, with a last push as it sticks.</li>
 * </ul>''')
rep('''    private KitClientExtensions() {
    }''', '''    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {
        float t = plant(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float x = -0.75f - 0.85f * Math.min(1, t / 0.55f) - knock(t, 0.7f) * 0.18f;
        pose(model, x - crouch(entity), 0.28f);
    });

    private KitClientExtensions() {
    }

    /** 0..1 of a charge being held against a wall, -1 when the entity is not holding one there */
    private static float plant(LivingEntity e, float partialTick) {
        ItemStack using = e.getUseItem();
        if (!e.isUsingItem() || !(using.getItem() instanceof GadgetItem g) || !g.isCharge()) {
            return -1;
        }
        float done = GadgetItem.HOLD - e.getUseItemRemainingTicks() + partialTick;
        return Math.max(0, Math.min(1, done / GadgetItem.HOLD));
    }''')
rep('''    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        Deploys.Kind kind = DeployClient.kind(entity);''', '''    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        if (plant(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return PLANT;
        }
        Deploys.Kind kind = DeployClient.kind(entity);''')
rep('''        Deploys.Kind kind = DeployClient.kind(player);
        float t = DeployClient.progress(player, partialTick);
        if (kind == null || t < 0) {
            return false;
        }
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;''', '''        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float p0 = plant(player, partialTick);
        if (p0 >= 0 && player.getUseItem() == stack) {   // raise the charge to the wall, then press it on
            float reach = Math.min(1, p0 / 0.55f);
            float press = knock(p0, 0.7f);
            pose.translate(side * (0.3f - 0.22f * reach), -0.62f + 0.4f * reach, -0.6f - 0.4f * reach - press * 0.06f);
            pose.mulPose(Axis.XP.rotationDegrees(-25f + 25f * reach));
            pose.mulPose(Axis.YP.rotationDegrees(side * (-35f + 30f * reach)));
            return true;
        }
        Deploys.Kind kind = DeployClient.kind(player);
        float t = DeployClient.progress(player, partialTick);
        if (kind == null || t < 0) {
            return false;
        }''')
rep('''import com.portvalkyrie.m6s.siege.Deploys;''', '''import com.portvalkyrie.m6s.siege.Deploys;
import com.portvalkyrie.m6s.siege.GadgetItem;''')
open(p, "w", encoding="utf-8").write(s)
print("ok")
