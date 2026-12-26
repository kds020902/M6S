package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.Anim;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.siege.Deploys;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

/**
 * The R6 motion while a barricade or reinforcement goes up (progress and kind from DeployClient), third person
 * through two-handed arm poses, first person by moving the held item.
 * <ul>
 *   <li>Barricade: both arms lift the boards to the top of the frame, then pull them down with three knocks.</li>
 *   <li>Reinforcement (wall and hatch): each arm is aimed at the point of the unit its hand is on
 *   (DeployClient.contact): the folded unit carried and set down, its top frame raised (the hatch's panels pressed
 *   flat), the main hand over to the lock lever and round with it, the off hand braced. The same points the
 *   installer's own first-person hands are drawn on (DeployClient.ownHands), so both views show one motion.</li>
 *   <li>Charges, while right click is held on the wall (vanilla item use): both hands raise the charge to the wall
 *   and press it on, with a last push as it sticks. The breach charges (R6): once on the wall (ChargeClient draws
 *   it there) the soft breach's hands follow its top half up and smooth it down, the hard breach's press its middle
 *   and then each corner.</li>
 *   <li>The breach charges' detonator: held out in front, a dip of the arm at each press.</li>
 *   <li>The trap, held on the floor: taken out, set down, the switch pressed, the hands back ({@link #floorSet}), in
 *   both views.</li>
 *   <li>The jammer, the deployable shield and the cluster charge (2026-11-16): the item goes down out of view, then the
 *   unit is a thing in the world (SetClient) and each arm is aimed at the point of it its hand is on ({@link #SET}),
 *   as a reinforcement's are.</li>
 * </ul>
 */
public final class KitClientExtensions implements IClientItemExtensions {
    public static final KitClientExtensions INSTANCE = new KitClientExtensions();

    /**
     * R6's barricade: both arms bring the roll up overhead to the top of the frame (by SLAP), push it down as it unrolls
     * (to DOWN); then the left hand flat on the boards and the right one up with the nail gun, kicking at each shot;
     * the gun away, a fist knock on the boards (KNOCK), and the arms down.
     */
    private static final HumanoidModel.ArmPose BARRICADE = HumanoidModel.ArmPose.create("M6S_BARRICADE", true, (model, entity, arm) -> {
        float t = DeployClient.progress(entity, Minecraft.getInstance().getFrameTime());
        if (t >= 0) {
            barricadeArms(model, entity, t);
        }
    });

    /**
     * A cancelled barricade (DeployClient.handsBack): the arms from where they stopped back to the pose they would
     * have anyway (what the model holds when a pose is asked for: the walk's swing). Each arm on its own call, as the
     * model asks for the right and the left one in turn.
     */
    static final HumanoidModel.ArmPose BARRICADE_BACK = HumanoidModel.ArmPose.create("M6S_BARRICADE_BACK", true, (model, entity, arm) -> {
        float[] back = DeployClient.handsBack(entity, Minecraft.getInstance().getFrameTime());
        if (back == null) {
            return;
        }
        ModelPart mine = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        ModelPart other = arm == HumanoidArm.RIGHT ? model.leftArm : model.rightArm;
        float mx = mine.xRot, my = mine.yRot, mz = mine.zRot, ox = other.xRot, oy = other.yRot, oz = other.zRot;
        barricadeArms(model, entity, back[0]);
        float w = Anim.easeInOut(back[1]);
        mine.xRot = Mth.lerp(w, mine.xRot, mx);
        mine.yRot = Mth.lerp(w, mine.yRot, my);
        mine.zRot = Mth.lerp(w, mine.zRot, mz);
        other.xRot = ox;
        other.yRot = oy;
        other.zRot = oz;
    });

    private static void barricadeArms(HumanoidModel<?> model, LivingEntity entity, float t) {
        float k = t * Deploys.Kind.BARRICADE.duration, c = crouch(entity);
        if (k < DeployClient.DOWN) {
            float x = k < DeployClient.SLAP ? -0.9f - 1.8f * Anim.easeInOut(k / DeployClient.SLAP)
                    : -2.7f + 1.8f * Anim.easeInOut((k - DeployClient.SLAP) / (DeployClient.DOWN - DeployClient.SLAP));
            pose(model, x - c, 0.3f);
            return;
        }
        float recoil = Anim.kick(k, DeployClient.SHOT1) + Anim.kick(k, DeployClient.SHOT2);
        float r;
        if (k < DeployClient.GUN_AWAY) {        // aiming the gun at the boards, kicked up at each shot
            r = -1.55f - 0.35f * recoil;
        } else if (k < DeployClient.KNOCK - 2) {
            r = -0.6f;
        } else {                                // the fist, then down
            r = -1.45f + 0.2f * Anim.kick(k, DeployClient.KNOCK) + 0.85f * Anim.phase(k, DeployClient.KNOCK + 3, 60);
        }
        float l = -1.35f + 0.75f * Anim.phase(k, DeployClient.KNOCK + 3, 60);   // braced flat on the boards
        model.rightArm.xRot = r - c;
        model.leftArm.xRot = l - c;
        model.rightArm.yRot = -0.15f;
        model.leftArm.yRot = 0.45f;
        model.rightArm.zRot = 0.06f;
        model.leftArm.zRot = -0.06f;
    }

    /**
     * A reinforcement, third person: each arm aimed from its shoulder at the point of the unit its hand is on
     * (DeployClient.contact, the same points as the installer's first-person hands), with the anchors' kick at the
     * lock; from SETTLED the arms ease back to the pose they would have anyway.
     */
    private static final HumanoidModel.ArmPose REINFORCE = HumanoidModel.ArmPose.create("M6S_REINFORCE", true, (model, entity, arm) -> {
        float partial = Minecraft.getInstance().getFrameTime();
        float t = DeployClient.progress(entity, partial);
        if (t < 0) {
            return;
        }
        float back = Anim.easeInOut(Anim.phase(t, DeployClient.SETTLED, 1));
        float kick = DeployClient.lockKick(t);
        float yaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot) * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yaw), fz = Mth.cos(yaw);            // the body's front; its right is (-fz, fx)
        for (HumanoidArm side : HumanoidArm.values()) {
            net.minecraft.world.phys.Vec3 to = DeployClient.contact(entity, t, side, partial);
            if (to == null) {
                continue;
            }
            float sr = side == HumanoidArm.RIGHT ? 1 : -1;
            net.minecraft.world.phys.Vec3 shoulder = entity.getPosition(partial).add(-fz * 0.31 * sr, entity.isCrouching() ? 1.1 : 1.38, fx * 0.31 * sr);
            net.minecraft.world.phys.Vec3 d = to.subtract(shoulder);
            double fwd = Math.max(0.05, d.x * fx + d.z * fz), lat = d.x * -fz + d.z * fx;
            float x = (float) -Math.atan2(Math.hypot(fwd, lat), -d.y) - 0.1f * kick;      // 0 down, -pi/2 level, -pi up
            float y = Mth.clamp((float) Math.atan2(lat, fwd), -1.1f, 1.1f);               // toward the body's right
            ModelPart part = side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            part.xRot = Mth.lerp(back, x - crouch(entity), part.xRot);
            part.yRot = Mth.lerp(back, y, part.yRot);
            part.zRot = Mth.lerp(back, sr * 0.06f, part.zRot);
        }
    });

    /**
     * The trap's and the jammer's hold (GadgetItem.HOLD ticks), in four parts: taken out to the chest (by FLOOR_OUT),
     * set down in front of the feet (FLOOR_CONTACT: the server's thud is at HOLD / 2), its switch worked with the main
     * hand (two presses), and from FLOOR_BACK the hands coming back as it is left on the floor.
     */
    public static final int FLOOR_OUT = 4, FLOOR_CONTACT = 10, FLOOR_PRESS1 = 12, FLOOR_PRESS2 = 15, FLOOR_BACK = 17;

    /** ticks into a trap's or a jammer's hold, -1 when the entity is not putting one down */
    static float floorSet(LivingEntity e, float partialTick) {
        if (!e.isUsingItem() || !(e.getUseItem().getItem() instanceof GadgetItem g)
                || g.type() != GadgetItem.Type.TRAP && g.type() != GadgetItem.Type.JAMMER) {
            return -1;
        }
        return Math.max(0, g.holdTicks() - e.getUseItemRemainingTicks() + partialTick);
    }

    /** setting the trap (or the jammer) down, third person: both arms through the four parts of floorSet */
    private static final HumanoidModel.ArmPose TRAP = HumanoidModel.ArmPose.create("M6S_TRAP", true, (model, entity, arm) -> {
        float k = floorSet(entity, Minecraft.getInstance().getFrameTime()), c = crouch(entity);
        if (k < 0) {
            pose(model, -0.7f - c, 0.25f);
            return;
        }
        float out = Anim.easeOut(Anim.phase(k, 0, FLOOR_OUT));
        float down = Anim.easeInOut(Anim.phase(k, FLOOR_OUT, FLOOR_CONTACT));
        float press = Anim.kick(k, FLOOR_PRESS1) + Anim.kick(k, FLOOR_PRESS2);
        float back = Anim.easeInOut(Anim.phase(k, FLOOR_BACK, GadgetItem.HOLD));
        float both = -0.35f - 0.75f * out + 0.5f * down;          // up to the chest, then low in front of the feet
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart m = right ? model.rightArm : model.leftArm;
        ModelPart o = right ? model.leftArm : model.rightArm;
        float s = right ? 1 : -1;
        float steady = Anim.phase(k, FLOOR_CONTACT, FLOOR_PRESS1);   // the off hand stays on it while the main one works
        m.xRot = both + 0.1f * press + 0.3f * back - c;
        o.xRot = both - 0.06f * steady + 0.36f * back - c;
        m.yRot = -s * (0.3f - 0.15f * down);
        o.yRot = s * (0.3f - 0.12f * down);
        m.zRot = s * 0.06f;
        o.zRot = -s * 0.06f;
    });

    /**
     * The jammer, the shield or the cluster charge set down or taken up, third person: each arm aimed from its shoulder
     * at the point of the unit its hand is on (SetClient.contact: the same points the installer's own first-person
     * hands are drawn on), as far as the hands are on it (SetClient.hands); otherwise the arms are left as they are.
     */
    static final HumanoidModel.ArmPose SET = HumanoidModel.ArmPose.create("M6S_SET", true, (model, entity, arm) -> {
        float partial = Minecraft.getInstance().getFrameTime();
        float w = SetClient.hands(entity, partial);
        if (w <= 0) {
            return;
        }
        float yaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot) * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yaw), fz = Mth.cos(yaw);            // the body's front; its right is (-fz, fx)
        for (HumanoidArm side : HumanoidArm.values()) {
            net.minecraft.world.phys.Vec3 to = SetClient.contact(entity, side, partial);
            if (to == null) {
                continue;
            }
            float sr = side == HumanoidArm.RIGHT ? 1 : -1;
            net.minecraft.world.phys.Vec3 shoulder = entity.getPosition(partial).add(-fz * 0.31 * sr, entity.isCrouching() ? 1.1 : 1.38, fx * 0.31 * sr);
            net.minecraft.world.phys.Vec3 d = to.subtract(shoulder);
            double fwd = Math.max(0.05, d.x * fx + d.z * fz), lat = d.x * -fz + d.z * fx;
            float x = (float) -Math.atan2(Math.hypot(fwd, lat), -d.y);                    // 0 down, -pi/2 level, -pi up
            float y = Mth.clamp((float) Math.atan2(lat, fwd), -1.1f, 1.1f);               // toward the body's right
            ModelPart part = side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            part.xRot = Mth.lerp(w, part.xRot, x - crouch(entity));
            part.yRot = Mth.lerp(w, part.yRot, y);
            part.zRot = Mth.lerp(w, part.zRot, sr * 0.06f);
        }
    });

    private static final HumanoidModel.ArmPose PLANT = HumanoidModel.ArmPose.create("M6S_PLANT", true, (model, entity, arm) -> {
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
            pose(model, -0.75f - 0.85f * Anim.easeInOut(k / g.contactTick()) - c, 0.28f);
            return;
        }
        if (g.chargeKind() == com.portvalkyrie.m6s.siege.ChargeEntity.Kind.BREACH) {
            float up = Anim.phase(k, GadgetItem.BREACH_CONTACT, GadgetItem.BREACH_UNFOLDED);
            float down = Anim.phase(k, GadgetItem.BREACH_UNFOLDED, GadgetItem.BREACH_SMOOTHED);
            float away = Anim.phase(k, GadgetItem.BREACH_SMOOTHED, GadgetItem.HOLD);
            pose(model, -1.6f - 0.35f * up + 0.45f * down + 0.7f * away - c, 0.28f + 0.15f * down);
            return;
        }
        // the hard breach: both on its middle, then a corner each in turn, then down
        float away = Anim.phase(k, GadgetItem.HARD_DONE, GadgetItem.HARD_HOLD);
        for (HumanoidArm side : HumanoidArm.values()) {
            boolean left = side == HumanoidArm.LEFT;
            float x = -1.55f, spread = 0.3f;
            for (int i = 0; i < 4; i++) {
                if ((i % 2 == 0) != left) {
                    continue;
                }
                int peak = GadgetItem.HARD_CORNERS[i];
                float w = Anim.easeInOut(k < peak ? Anim.phase(k, peak - 4, peak) : 1 - Anim.phase(k, peak + 1, peak + 3));
                x += w * ((i < 2 ? -1.95f : -1.25f) - x) - 0.12f * Anim.kick(k, peak - 1);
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
    });

    private KitClientExtensions() {
    }

    /** 0..1 of a charge being held against a wall, -1 when the entity is not holding one there */
    private static float plant(LivingEntity e, float partialTick) {
        ItemStack using = e.getUseItem();
        if (!e.isUsingItem() || !(using.getItem() instanceof GadgetItem g) || !g.isCharge() && g.type() != GadgetItem.Type.MINE) {
            return -1;
        }
        float done = g.holdTicks() - e.getUseItemRemainingTicks() + partialTick;
        return Math.max(0, Math.min(1, done / g.holdTicks()));
    }

    private static void pose(HumanoidModel<?> model, float x, float spread) {
        model.rightArm.xRot = x;
        model.leftArm.xRot = x;
        model.rightArm.yRot = -spread;
        model.leftArm.yRot = spread;
        model.rightArm.zRot = 0.06f;
        model.leftArm.zRot = -0.06f;
    }

    /** crouching adds 0.4 to the arms afterwards */
    private static float crouch(LivingEntity e) {
        return e.isCrouching() ? 0.4f : 0f;
    }

    /**
     * First person, a barricade's bare arms: the pose on top of vanilla's arm transform (as
     * ItemInHandRenderer.renderPlayerArm). A reinforcement's hands are not posed here: DeployClient.ownHands puts
     * them on the unit itself.
     */
    public static void hands(PoseStack ps, Deploys.Kind kind, float t, HumanoidArm arm, boolean main) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        float dx, dy, dz, pitch;
        if (kind == Deploys.Kind.BARRICADE) {
            // the vanilla arm, moved a little (DeployClient draws it as the reinforcement's bare arms): both hands up to
            // the top of the frame and down with the boards; then the left hand braced, the right one with the nail gun
            // (two kicks), the gun away, a fist knock, and down
            float k = t * Deploys.Kind.BARRICADE.duration;
            boolean right = arm == HumanoidArm.RIGHT;
            if (k < DeployClient.DOWN) {
                float up = k < DeployClient.SLAP ? Anim.easeInOut(k / DeployClient.SLAP)
                        : 1 - Anim.easeInOut((k - DeployClient.SLAP) / (DeployClient.DOWN - DeployClient.SLAP));
                dx = -0.06f;
                dy = -0.12f + 0.14f * up;
                dz = -0.06f - 0.02f * Anim.kick(k, DeployClient.SLAP);
                pitch = 6 * up;
            } else if (!right) {
                float off = Anim.phase(k, DeployClient.KNOCK + 3, 60);
                dx = -0.1f;
                dy = -0.06f - 0.25f * off;
                dz = -0.08f;
                pitch = 4;
            } else if (k < DeployClient.GUN_AWAY) {
                float recoil = Anim.kick(k, DeployClient.SHOT1) + Anim.kick(k, DeployClient.SHOT2);
                dx = -0.04f;
                dy = -0.02f + 0.02f * recoil;
                dz = -0.06f + 0.04f * recoil;
                pitch = 3 + 6 * recoil;
            } else if (k < DeployClient.KNOCK - 2) {
                dx = -0.04f;
                dy = -0.3f;
                dz = -0.06f;
                pitch = 0;
            } else {
                float punch = Anim.kick(k, DeployClient.KNOCK), off = Anim.phase(k, DeployClient.KNOCK + 3, 60);
                dx = -0.04f;
                dy = -0.04f - 0.25f * off;
                dz = -0.08f - 0.06f * punch;
                pitch = 3;
            }
        } else {
            dx = dy = dz = pitch = 0;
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

    /** three knocks after `from` */
    private static float knock(float t, float from) {
        if (t < from) {
            return 0;
        }
        return (float) Math.max(0, Math.sin((t - from) / (1 - from) * Math.PI * 3));
    }

    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        if (SetClient.lowering(entity, 0) >= 0 ? entity.getUsedItemHand() == hand : hand == InteractionHand.MAIN_HAND && SetClient.hands(entity, 0) > 0) {
            return SET;      // set down (the whole hold), or a unit folding back into the hands
        }
        if (entity.isUsingItem() && entity.getUsedItemHand() == hand && entity.getUseItem().getItem() instanceof GadgetItem g
                && (g.type() == GadgetItem.Type.TRAP || g.type() == GadgetItem.Type.JAMMER)) {
            return TRAP;
        }
        if (plant(entity, 0) >= 0 && entity.getUsedItemHand() == hand) {
            return PLANT;
        }
        if (hand == InteractionHand.MAIN_HAND && ChargeClient.detonator(entity, stack)) {
            return DETONATOR;
        }
        Deploys.Kind kind = DeployClient.kind(entity);
        if (kind == null || DeployClient.progress(entity, 0) < 0) {
            return null;
        }
        return kind == Deploys.Kind.BARRICADE ? BARRICADE : REINFORCE;
    }

    @Override
    public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack, float partialTick,
                                           float equipProcess, float swingProcess) {
        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float low = SetClient.lowering(player, partialTick);
        if (low >= 0 && player.getUseItem() == stack) {
            // the jammer, the shield, the cluster charge: down out of view as any weapon goes; from then the unit is in
            // the world and the hands are SetClient's
            pose.translate(side * 0.56f, -0.52f - 0.8f * low * low, -0.72f);
            pose.mulPose(Axis.XP.rotationDegrees(-12f * low));
            return true;
        }
        float fs = floorSet(player, partialTick);
        if (fs >= 0 && player.getUseItem() == stack) {
            // the trap, the jammer: out to the middle of the view, down to the floor in front, pressed twice, and the
            // hand lets go (it drops out of view as the real one appears on the floor)
            float out = Anim.easeOut(Anim.phase(fs, 0, FLOOR_OUT));
            float down = Anim.easeInOut(Anim.phase(fs, FLOOR_OUT, FLOOR_CONTACT));
            float press = Anim.kick(fs, FLOOR_PRESS1) + Anim.kick(fs, FLOOR_PRESS2);
            float back = Anim.phase(fs, FLOOR_BACK, GadgetItem.HOLD);
            pose.translate(side * (0.56f - 0.3f * out - 0.08f * down), -0.52f + 0.1f * out - 0.34f * down - 0.035f * press - 0.3f * back * back,
                    -0.72f - 0.2f * down - 0.02f * press);
            pose.mulPose(Axis.XP.rotationDegrees(-30f * down - 4f * press));
            pose.mulPose(Axis.YP.rotationDegrees(side * -18f * out));
            return true;
        }
        float p0 = plant(player, partialTick);
        if (p0 >= 0 && player.getUseItem() == stack) {   // raise the charge to the wall, then press it on
            if (stack.getItem() instanceof GadgetItem gm && gm.type() == GadgetItem.Type.MINE) {
                // 캅칸 EDD: 0~0.70 전동 드릴로 진동하며 나사 박기, 0.70~1.00 드릴 내리고 접힌 본체 펴기
                if (p0 < 0.70f) {
                    float d = p0 / 0.70f;
                    float vib = (float) Math.sin(p0 * 95.0) * 0.012f;
                    pose.translate(side * (0.42f - 0.16f * d) + vib, -0.44f + 0.20f * Math.min(1f, d * 2f) + vib * 0.6f, -0.62f - 0.24f * d);
                    pose.mulPose(Axis.XP.rotationDegrees(-6f + vib * 40f));
                    pose.mulPose(Axis.YP.rotationDegrees(side * (-14f + 10f * d)));
                } else {
                    float u = (p0 - 0.70f) / 0.30f;
                    float flip = (float) Math.sin(u * Math.PI);
                    pose.translate(side * (0.26f + 0.14f * u), -0.24f - 0.22f * u + 0.06f * flip, -0.86f + 0.18f * u - 0.05f * flip);
                    pose.mulPose(Axis.XP.rotationDegrees(-6f - 28f * u + 12f * flip));
                    pose.mulPose(Axis.YP.rotationDegrees(side * (-4f - 18f * u)));
                }
                return true;
            }
            GadgetItem g = ChargeClient.holding(player);   // a breach charge: up to the wall by the contact (then ChargeClient's hands)
            float reach = g != null ? Anim.easeInOut(ChargeClient.done(player, partialTick) / g.contactTick()) : Math.min(1, p0 / 0.55f);
            float press = g != null ? 0 : knock(p0, 0.7f);
            pose.translate(side * (0.3f - 0.22f * reach), -0.62f + 0.4f * reach, -0.6f - 0.4f * reach - press * 0.06f);
            pose.mulPose(Axis.XP.rotationDegrees(-25f + 25f * reach));
            pose.mulPose(Axis.YP.rotationDegrees(side * (-35f + 30f * reach)));
            return true;
        }
        Deploys.Kind kind = DeployClient.kind(player);
        float t = DeployClient.progress(player, partialTick);
        if (kind == null || t < 0) {
            return false;
        }
        // the reinforcement kit goes down out of view as any weapon does (by LOWER; from then the unit is in the world
        // and the hands are DeployClient's, as a barricade's are the whole time: DeployClient.onRenderHand)
        float p = Math.min(1, t / DeployClient.LOWER);
        pose.translate(side * (0.2f - 0.1f * p), -0.55f - 0.5f * p, -0.7f - 0.15f * p);
        pose.mulPose(Axis.XP.rotationDegrees(-15f * p));
        pose.mulPose(Axis.YP.rotationDegrees(side * -12f));
        return true;
    }
}
