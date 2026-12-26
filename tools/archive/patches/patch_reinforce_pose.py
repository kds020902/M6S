"""One-off: the reinforcement's R6 motion in third person (arm poses) and first person (bare hands once the unit is down)."""
J = "E:/CurseForge/m6s-mod/src/main/java/com/portvalkyrie/m6s/client/KitClientExtensions.java"
s = open(J, encoding="utf-8").read()


def rep(a, b):
    global s
    assert s.count(a) == 1, (s.count(a), a[:90])
    s = s.replace(a, b)


rep(""" *   <li>Reinforcement: arms come up from low, pushing the panel up the wall, then shove it home as the struts
 *   kick out (on a floor: pressing down).</li>""",
    """ *   <li>Reinforcement, as in Siege: the folded unit is lowered to the foot of the wall, both arms push the slats up
 *   overhead, then the off hand braces on the panel while the main hand pulls the lever down along the ram, and
 *   the anchors' kick at the lock. On a floor: the plate is set down, spread out with both hands and pressed in.
 *   In first person the hands are bare once the unit is down (DeployClient draws them, posed by {@link #hands}).</li>""")
rep("""    private static final HumanoidModel.ArmPose REINFORCE = HumanoidModel.ArmPose.create("M6S_REINFORCE", true, (model, entity, arm) -> {
        float t = DeployClient.progress(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        boolean floor = DeployClient.kind(entity) == Deploys.Kind.FLOOR;
        float x = floor
                ? -0.55f - 0.35f * push(t) + knock(t, 0.6f) * 0.15f
                : -0.7f - 1.15f * Math.min(1, t / 0.6f) - knock(t, 0.6f) * 0.2f;
        pose(model, x - crouch(entity), 0.22f);
    });""", """    private static final HumanoidModel.ArmPose REINFORCE = HumanoidModel.ArmPose.create("M6S_REINFORCE", true, (model, entity, arm) -> {
        float t = DeployClient.progress(entity, Minecraft.getInstance().getFrameTime());
        if (t < 0) {
            return;
        }
        float c = crouch(entity);
        float kick = lockKick(t);
        if (DeployClient.kind(entity) == Deploys.Kind.FLOOR) {
            float down = Math.min(1, t / DeployClient.PLACED);
            float spread = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
            float x = -0.95f + 0.35f * down + 0.15f * kick;
            pose(model, x - c, 0.2f + 0.45f * spread);
            return;
        }
        float down = Math.min(1, t / DeployClient.PLACED);
        float up = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
        float pull = phase(t, DeployClient.RISE_TO, DeployClient.LOCK);
        float both = -0.75f + 0.3f * down - 2.0f * up;   // lowered with the unit, then pushing the slats up overhead
        float main = both + 1.25f * pull;                   // down onto the lever's handle and pulling it to the ram
        float off = both + 0.9f * pull;                     // flat on the panel at chest height
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart m = right ? model.rightArm : model.leftArm;
        ModelPart o = right ? model.leftArm : model.rightArm;
        float s = right ? 1 : -1;
        m.xRot = main - 0.12f * kick - c;
        o.xRot = off - 0.12f * kick - c;
        m.yRot = -s * (0.15f + 0.35f * pull);              // the pull sweeps in across the body
        o.yRot = s * (0.15f + 0.2f * pull);
        m.zRot = s * 0.06f;
        o.zRot = -s * 0.06f;
    });""")
rep("""    /** three knocks after `from` */""", """    /** 0..1 between a and b */
    private static float phase(float t, float a, float b) {
        return Math.max(0, Math.min(1, (t - a) / (b - a)));
    }

    /** the anchors' kick: a jolt right at the lock, dying away */
    private static float lockKick(float t) {
        float k = (t - DeployClient.LOCK) / 0.08f;
        return k < 0 || k > 1 ? 0 : (float) Math.sin(k * Math.PI);
    }

    /**
     * First person, once the folded unit is down: the bare arm's pose on top of vanilla's arm transform (as
     * ItemInHandRenderer.renderPlayerArm). Wall: both hands come in low, push up out of view as the slats rise,
     * then the off hand lies flat on the panel and the main hand pulls the lever down; floor: both hands low,
     * spreading the plate and pressing it in.
     */
    public static void hands(PoseStack ps, Deploys.Kind kind, float t, HumanoidArm arm, boolean main) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        float kick = lockKick(t);
        float dx, dy, dz, pitch;
        if (kind == Deploys.Kind.FLOOR) {
            float spread = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
            dx = -0.12f + 0.16f * spread;
            dy = -0.12f - 0.12f * spread - 0.05f * kick;
            dz = -0.2f;
            pitch = -35;
        } else {
            float up = phase(t, DeployClient.RISE_FROM, DeployClient.RISE_TO);
            float pull = phase(t, DeployClient.RISE_TO, DeployClient.LOCK);
            dx = -0.16f;
            dy = -0.2f + 0.75f * up * (1 - pull);
            dz = -0.18f + 0.04f * kick;
            pitch = 40 * up * (1 - pull);
            if (pull > 0) {
                if (main) {         // the lever: from up high down to the ram
                    dx = -0.05f;
                    dy += 0.35f * (1 - pull) - 0.12f * pull;
                } else {            // the hand on the slats
                    dx = -0.26f;
                    dy = 0.02f;
                }
            }
        }
        ps.translate(f * dx, dy, dz);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.translate(f * 0.64f, -0.6f, -0.72f);   // vanilla, no swing, fully equipped
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.translate(f * -1f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
    }

    /** three knocks after `from` */""")
rep("""        } else if (kind == Deploys.Kind.WALL) {
            float p = push(t);
            pose.translate(side * 0.14f, -0.95f + 0.6f * p, -0.62f - 0.22f * p - knock(t, 0.6f) * 0.06f);
            pose.mulPose(Axis.XP.rotationDegrees(-10f + 12f * p));
            pose.mulPose(Axis.YP.rotationDegrees(side * -10f));
        } else {
            float p = push(t);
            pose.translate(side * 0.14f, -0.42f - 0.28f * p - knock(t, 0.6f) * 0.05f, -0.7f - 0.12f * p);
            pose.mulPose(Axis.XP.rotationDegrees(-55f * p));
            pose.mulPose(Axis.YP.rotationDegrees(side * -10f));
        }""", """        } else {   // the folded unit goes down to the floor (after PLACED the hand is empty: DeployClient.onRenderHand)
            float p = Math.min(1, t / DeployClient.PLACED);
            pose.translate(side * (0.2f - 0.1f * p), -0.55f - 0.5f * p, -0.7f - 0.15f * p);
            pose.mulPose(Axis.XP.rotationDegrees(-15f * p));
            pose.mulPose(Axis.YP.rotationDegrees(side * -12f));
        }""")
rep("import net.minecraft.client.model.HumanoidModel;", "import net.minecraft.client.model.HumanoidModel;\nimport net.minecraft.client.model.geom.ModelPart;")
open(J, "w", encoding="utf-8").write(s)
print("pose patched")
