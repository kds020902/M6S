package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.match.LowCrouch;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * The low crouch seen from outside (match/LowCrouch: the size and the eyes are the server's, this is only the picture
 * of them): a deep squat whose head stays under the low box's top. Posed on the model after setupAnim (vanilla's crouch,
 * Not Enough Animations', TACZ's arms), before the lean's tilt and before anything is drawn (mixin/LeanRenderMixin), and
 * put back after the render, as the lean does.
 * <p>
 * The model (px, y down, the renderer's 0.9375 scale and the crouch's 0.125 drop: world y = 0.9375 (1.501 - y / 16) - 0.125):
 * the neck at y {@link #NECK} (the head's top 8 px above it: 1.165 in the world, the box is 1.15 with the hat's half
 * pixel over); the body tipped {@link #BODY} rad forward from the neck, so the hips are 12 cos(BODY) under it and
 * 12 sin(BODY) behind; the legs from the hips forward and down {@link #LEGS} rad, so the feet are on the floor:
 * 12 cos(BODY) + 12 cos(LEGS) = 21.88 - NECK; all of it {@link #SHIFT} forward, so the squat sits on the box's 0.6
 * depth (hips 0.39 behind its middle, feet 0.28 and the face 0.35 in front; the box's half is 0.3: a few cm of picture
 * stick out, as vanilla's crouch does). The arms ride the shoulders round the same turn and keep their own
 * aim (a gun stays pointed where the player looks); the head keeps its look. Single-segment legs have no knee: the
 * squat is drawn with straight thighs-and-shins angled forward, spread a little.
 */
public final class LowCrouchClient {
    static final float NECK = 10f, BODY = 0.8f, LEGS = 1.27f, SPREAD = 0.1f;
    /** the whole squat moved this far forward (px, model z): hips 0.39 behind, feet 0.28 and the face 0.35 in front of the box's middle */
    static final float SHIFT = -2.0f;

    private static final ModelPart[] PARTS = new ModelPart[12];
    private static final float[] WAS = new float[12 * 6];
    private static int saved;

    private LowCrouchClient() {
    }

    /** LeanRenderMixin, right after setupAnim: the squat on the posed model (never a screen's figure) */
    public static void pose(LivingEntity e, EntityModel<?> model) {
        restore();
        if (!(e instanceof Player p) || !(model instanceof HumanoidModel<?> m) || LeanClient.inScreen() || !LowCrouch.low(p)) {
            return;
        }
        save(m.head);
        save(m.hat);
        save(m.body);
        save(m.rightArm);
        save(m.leftArm);
        save(m.rightLeg);
        save(m.leftLeg);
        float c = Mth.cos(BODY), s = Mth.sin(BODY);
        m.head.y = NECK;
        m.head.z = SHIFT;
        m.body.y = NECK;
        m.body.z = SHIFT;
        m.body.xRot = BODY;
        for (ModelPart arm : new ModelPart[]{m.rightArm, m.leftArm}) {
            arm.y = NECK + 2 * c;                    // the shoulder, 2 px under the neck on the body, turned with it
            arm.z = SHIFT + 2 * s;
        }
        float hipY = NECK + 12 * c, hipZ = SHIFT + 12 * s;
        for (int side = 0; side < 2; side++) {
            ModelPart leg = side == 0 ? m.rightLeg : m.leftLeg;
            float walk = leg.xRot;                   // vanilla's walking swing, a little of it kept
            leg.y = hipY;
            leg.z = hipZ;
            leg.xRot = -LEGS + 0.25f * walk;
            leg.yRot = 0;
            leg.zRot = (side == 0 ? 1 : -1) * SPREAD;
        }
        m.hat.copyFrom(m.head);
        if (m instanceof PlayerModel<?> pm) {
            save(pm.jacket);
            save(pm.rightSleeve);
            save(pm.leftSleeve);
            save(pm.rightPants);
            save(pm.leftPants);
            pm.jacket.copyFrom(m.body);
            pm.rightSleeve.copyFrom(m.rightArm);
            pm.leftSleeve.copyFrom(m.leftArm);
            pm.rightPants.copyFrom(m.rightLeg);
            pm.leftPants.copyFrom(m.leftLeg);
        }
    }

    private static void save(ModelPart part) {
        if (saved >= PARTS.length) {
            return;
        }
        PARTS[saved] = part;
        int o = saved * 6;
        WAS[o] = part.x;
        WAS[o + 1] = part.y;
        WAS[o + 2] = part.z;
        WAS[o + 3] = part.xRot;
        WAS[o + 4] = part.yRot;
        WAS[o + 5] = part.zRot;
        saved++;
    }

    /** the render is over (layers too): the shared model's parts back as setupAnim left them */
    public static void restore() {
        for (int i = saved - 1; i >= 0; i--) {
            ModelPart part = PARTS[i];
            int o = i * 6;
            part.x = WAS[o];
            part.y = WAS[o + 1];
            part.z = WAS[o + 2];
            part.xRot = WAS[o + 3];
            part.yRot = WAS[o + 4];
            part.zRot = WAS[o + 5];
            PARTS[i] = null;
        }
        saved = 0;
    }
}
