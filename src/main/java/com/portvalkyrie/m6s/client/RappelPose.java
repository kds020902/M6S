package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.rappel.Hang;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.rappel.RappelGeo;
import com.portvalkyrie.m6s.rappel.RappelSeat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The upright rappeller's body, after R6: facing the wall, sitting back in the harness (the torso 20 degrees back from
 * upright, the hips off the wall), knees bent, both feet on the wall a little under the hips and a little apart; one
 * hand high on the rope, the other low at the hip on the brake. Moving: going down it pushes off and swings out a
 * little, coming back feet first (a bounce each 0.6 s, quicker the faster it goes; a fast drop slides with the feet
 * just off the wall); climbing, hand over hand with the feet stepping up the wall in turn; sideways, side steps; still,
 * a slight sway. The motions blend into one another, and into the seats' straight legs (entry, start, climb-out).
 * Everyone works it out from where the rappeller is and how it moves, so nothing is sent for it.
 * The vanilla legs have no knee: while it shows they are hidden and drawn here as a thigh (the leg's upper 6 px of
 * skin) and a shin (the lower 6), pants and leggings and boots the same way (the armor items are kept out of the
 * vanilla armor layer meanwhile). Armor with its own model (another mod's) is left to its layer, straight-legged.
 */
public final class RappelPose {
    /** the hip pivot over the feet, and a thigh's or a shin's length, blocks (the player model is drawn at 0.9375) */
    private static final float HIP = 12 * 0.9375f / 16, LEG = 6 * 0.9375f / 16;
    /** the torso back from upright, radians */
    private static final float LEAN = (float) Math.toRadians(20);
    /** the body drawn this much nearer the wall than the rappeller stands, so the bent legs reach it */
    private static final float IN = 0.08f;

    /** one rappeller's motion: its blend weights and where it is in its cycle (ticks) */
    static final class State {
        float phase, rate;
        float desc, fast, climb, side, idle = 1;
        /** 0: the seat's straight legs, 1: the pose */
        float on;
        boolean seen;
    }

    private static final Map<Integer, State> STATES = new HashMap<>();
    /** the leg armor kept out of the vanilla layer while a rappeller is drawn, by entity id */
    private static final Map<Integer, ItemStack[]> STASH = new HashMap<>();
    private static final Map<Integer, float[]> YAWS = new HashMap<>();

    private static ModelPart rightLeg, leftLeg, rightPants, leftPants, rightInner, leftInner, rightOuter, leftOuter, innerBody;
    private static HumanoidModel<?> plainInner, plainOuter;

    private RappelPose() {
    }

    // ---------------------------------------------------------------- the split legs
    /** a leg of 6 + 6 px: the thigh (the leg's upper skin, its top), with the shin (the lower skin, the sole) at the knee */
    private static ModelPart leg(int u, int v, float grow, boolean mirror, int w, int h, float x) {
        Set<Direction> sides = EnumSet.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
        Set<Direction> top = EnumSet.copyOf(sides);
        top.add(Direction.DOWN);       // a part's DOWN face is its top on screen
        ModelPart.Cube thigh = new ModelPart.Cube(u, v, -2, 0, -2, 4, 6, 4, grow, grow, grow, mirror, w, h, top);
        ModelPart.Cube shin = new ModelPart.Cube(u, v + 6, -2, 0, -2, 4, 6, 4, grow, grow, grow, mirror, w, h, sides);
        ModelPart.Cube sole = new ModelPart.Cube(u, v, -2, 0, -2, 4, 6, 4, grow, grow, grow, mirror, w, h, EnumSet.of(Direction.UP));
        ModelPart knee = new ModelPart(List.of(shin, sole), Map.of());
        knee.setPos(0, 6, 0);
        ModelPart part = new ModelPart(List.of(thigh), Map.of("shin", knee));
        part.setPos(x, 12, 0);
        return part;
    }

    private static void build() {
        if (rightLeg != null) {
            return;
        }
        rightLeg = leg(0, 16, 0, false, 64, 64, -1.9f);
        leftLeg = leg(16, 48, 0, false, 64, 64, 1.9f);
        rightPants = leg(0, 32, 0.25f, false, 64, 64, -1.9f);
        leftPants = leg(0, 48, 0.25f, false, 64, 64, 1.9f);
        rightInner = leg(0, 16, 0.5f, false, 64, 32, -1.9f);
        leftInner = leg(0, 16, 0.5f, true, 64, 32, 1.9f);
        rightOuter = leg(0, 16, 1.0f, false, 64, 32, -1.9f);
        leftOuter = leg(0, 16, 1.0f, true, 64, 32, 1.9f);
        innerBody = new ModelPart(List.of(new ModelPart.Cube(16, 16, -4, 0, -2, 8, 12, 4, 0.5f, 0.5f, 0.5f, false, 64, 32,
                EnumSet.allOf(Direction.class))), Map.of());
        Minecraft mc = Minecraft.getInstance();
        plainInner = new HumanoidModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_INNER_ARMOR));
        plainOuter = new HumanoidModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR));
    }

    // ---------------------------------------------------------------- motion, each client tick
    /** whether p is on a rope upright (the pose shows), and not upside down */
    static Hang upright(Player p) {
        Hang h = Rappel.CLIENT.get(p.getId());
        return h != null && !h.inverted() ? h : null;
    }

    /** 0: not looked for yet, 1: our animation is NEA's, -1: no NEA (or it would not take it) */
    private static int nea;

    /** every rappeller's motion one tick on (the local player's too, in first person, for the foot contacts) */
    static void tick(Minecraft mc) {
        if (nea == 0) {                  // once NEA is up (its loader is made in its own setup): ours over its animations
            nea = -1;
            if (net.minecraftforge.fml.ModList.get().isLoaded("notenoughanimations")) {
                try {
                    RappelNea.register();
                    nea = 1;
                } catch (Throwable t) {
                    com.mojang.logging.LogUtils.getLogger().warn("M6S: could not put the rappel pose over Not Enough Animations", t);
                }
            }
        }
        for (State s : STATES.values()) {
            s.seen = false;
        }
        for (Player p : mc.level.players()) {
            if (upright(p) == null) {
                continue;
            }
            State s = STATES.computeIfAbsent(p.getId(), k -> new State());
            s.seen = true;
            boolean seat = p.getVehicle() instanceof RappelSeat;
            double vy = p.getY() - p.yo, vh = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo);
            boolean fast = vy < -0.32;
            float tDesc = !seat && vy < -0.04 && !fast ? 1 : 0, tFast = !seat && fast ? 1 : 0, tClimb = !seat && vy > 0.04 ? 1 : 0;
            float tSide = !seat && vh > 0.03 && Math.abs(vy) <= 0.04 ? 1 : 0;
            float tIdle = 1 - Math.max(Math.max(tDesc, tFast), Math.max(tClimb, tSide));
            float k = 0.3f;
            s.desc += (tDesc - s.desc) * k;
            s.fast += (tFast - s.fast) * k;
            s.climb += (tClimb - s.climb) * k;
            s.side += (tSide - s.side) * k;
            s.idle += (tIdle - s.idle) * k;
            s.on += ((seat ? 0 : 1) - s.on) * 0.35f;
            float sum = s.desc + s.fast + s.climb + s.side + s.idle;
            float period = (s.desc * Mth.clamp(12 * 0.2f / (float) Math.max(0.12, -vy), 6, 14) + s.fast * 8 + s.climb * 10
                    + s.side * 10 + s.idle * 40) / Math.max(1e-3f, sum);
            s.rate = 1 / period;
            float was = s.phase;
            s.phase += s.rate;
            boolean wrapped = s.phase >= 1;
            if (wrapped) {
                s.phase -= 1;
            }
            RappelSound.slide(p, seat ? 0 : s.fast);
            if (!seat) {
                // a foot on the wall: each bounce's landing going down, each step climbing or sideways
                if (wrapped && s.desc > 0.5f) {
                    contact(p, 1f);
                } else if ((s.climb > 0.5f || s.side > 0.5f) && (wrapped || was < 0.5f && s.phase >= 0.5f)) {
                    contact(p, vh > 0.12 || vy > 0.15 ? 0.8f : 0.55f);
                }
            }
        }
        STATES.values().removeIf(s -> !s.seen);
        if (!STASH.isEmpty()) {          // a frame that never finished: give the armor back
            for (Map.Entry<Integer, ItemStack[]> e : STASH.entrySet()) {
                if (mc.level.getEntity(e.getKey()) instanceof Player p) {
                    restore(p, e.getValue());
                }
            }
            STASH.clear();
        }
    }

    /** a foot meets the wall */
    static void contact(Player p, float loud) {
        RappelSound.step(p, loud);
    }

    // ---------------------------------------------------------------- the pose, each frame
    /** where it is now: the blend of the motions at this frame */
    private static final class Pose {
        float out, lean = LEAN;
        float[] drop = new float[2], lateral = new float[2];
        float margin;
        float armR, armL, armRz, armLz;
    }

    private static Pose pose(State s, float pt) {
        float ph = s.phase + s.rate * pt;
        ph -= Mth.floor(ph);
        double tau = 2 * Math.PI * ph;
        float sum = Math.max(1e-3f, s.desc + s.fast + s.climb + s.side + s.idle);
        float wd = s.desc / sum, wf = s.fast / sum, wc = s.climb / sum, ws = s.side / sum, wi = s.idle / sum;
        Pose q = new Pose();
        // pushed off the wall: a bounce's swing out (0 at the landing), sliding a little off it, close in otherwise
        q.out = wd * 0.34f * (float) Math.sin(Math.PI * ph) + wf * 0.16f + wc * 0.03f + ws * 0.04f
                + wi * (0.03f + 0.02f * (float) Math.sin(tau));
        q.margin = wf * 0.14f + wd * 0.02f;
        float step = (float) Math.sin(tau);
        q.drop[0] = 0.25f - wc * 0.13f * Math.max(0, step) - ws * 0.05f * Math.max(0, step);     // right foot up a step
        q.drop[1] = 0.25f - wc * 0.13f * Math.max(0, -step) - ws * 0.05f * Math.max(0, -step);   // left foot
        q.lateral[0] = ws * 0.1f * step;
        q.lateral[1] = ws * 0.1f * step;
        q.lean = LEAN + wd * (float) Math.toRadians(8) * (float) Math.sin(Math.PI * ph) - wc * (float) Math.toRadians(6);
        // hands: high on the rope and low on the brake; climbing, hand over hand
        q.armR = (wd + wf + ws + wi) * -2.65f + wc * (-2.25f - 0.55f * step);
        q.armL = wd * (-0.15f - 0.2f * (float) Math.sin(Math.PI * ph)) + wf * -0.05f + (ws + wi) * -0.15f + wc * (-2.25f + 0.55f * step);
        q.armRz = (1 - wc) * 0.12f + wc * 0.05f;
        q.armLz = (1 - wc) * -0.22f - wc * 0.05f;
        return q;
    }

    /** the leg's thigh and knee angles (model radians: thigh xRot, the shin's bend), reaching for a foothold on the wall */
    private static float[] reach(float hipToWall, float drop, float margin, float lean) {
        double fx = hipToWall - margin, fy = drop;
        double d = Math.hypot(fx, fy);
        double beta = Math.atan2(fx, fy);       // from straight down, toward the wall
        double thigh, bend;
        if (d >= 2 * LEG * 0.995) {             // out of reach (swung out): the legs out toward the wall, a little bent
            bend = Math.toRadians(14);
            thigh = beta + bend / 2;
        } else {
            double alpha = Math.acos(d / (2 * LEG));
            thigh = beta + alpha;               // the knee up, the shin back down to the foothold
            bend = 2 * alpha;
        }
        return new float[]{(float) -(thigh - lean), (float) bend};
    }

    /** the way it faces: at the wall (the yaw that looks along -n) */
    private static float wallYaw(Vec3 n) {
        return (float) Math.toDegrees(Math.atan2(n.x, -n.z));
    }

    /** the held point's outward normal for player p on hang h */
    static Vec3 normal(Player p, Hang h) {
        RappelGeo.Held held = RappelGeo.hold(p.level(), h, p.position(), h.out0().getStepX(), h.out0().getStepZ());
        return held == null ? Vec3.atLowerCornerOf(h.out0().getNormal()) : held.normal();
    }

    /** how far out from where it stands the body is drawn (along the wall's normal; less than 0 is nearer the wall) */
    public static float shift(Player p, float pt) {
        State s = STATES.get(p.getId());
        if (s == null || p.getVehicle() instanceof RappelSeat) {
            return 0;
        }
        return (pose(s, pt).out - IN) * s.on;
    }

    /** the arms (none while a gun is out: its own pose), for the ROPE arm pose and NEA */
    static void arms(net.minecraft.world.entity.LivingEntity p, HumanoidModel<?> model, boolean right, boolean left) {
        State s = STATES.get(p.getId());
        if (s == null) {
            return;
        }
        Pose q = pose(s, Minecraft.getInstance().getFrameTime());
        if (right) {
            model.rightArm.xRot = q.armR;
            model.rightArm.yRot = -0.1f;
            model.rightArm.zRot = q.armRz;
        }
        if (left) {
            model.leftArm.xRot = q.armL;
            model.leftArm.yRot = 0.1f;
            model.leftArm.zRot = q.armLz;
        }
    }

    /**
     * Before the player is drawn: turned to the wall (the head kept within 80 degrees of it), drawn nearer the wall and
     * pushed off it with the motion, leaning back about the hips; the vanilla legs and pants hidden, the leg armor kept
     * out of its layer. Returns the pose stack pushes made (popped after the post).
     */
    static int pre(RenderPlayerEvent.Pre event, Hang h) {
        Player p = event.getEntity();
        State s = STATES.get(p.getId());
        if (s == null || s.on < 0.02f || p.isInvisible()) {
            return 0;
        }
        build();
        float pt = event.getPartialTick();
        Pose q = pose(s, pt);
        Vec3 n = normal(p, h);
        Vec3 t = new Vec3(-n.z, 0, n.x);
        float yaw = wallYaw(n);
        boolean seat = p.getVehicle() instanceof RappelSeat;
        if (!seat) {
            YAWS.put(p.getId(), new float[]{p.yBodyRot, p.yBodyRotO, p.yHeadRot, p.yHeadRotO});
            float head = yaw + Mth.clamp(Mth.wrapDegrees(Mth.rotLerp(pt, p.yHeadRotO, p.yHeadRot) - yaw), -80, 80);
            p.yBodyRot = p.yBodyRotO = yaw;
            p.yHeadRot = p.yHeadRotO = head;
        }
        PlayerModel<AbstractClientPlayer> model = event.getRenderer().getModel();
        model.rightLeg.visible = model.leftLeg.visible = model.rightPants.visible = model.leftPants.visible = false;
        stash(p);
        if (seat) {
            return 0;
        }
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        Vec3 off = n.scale((q.out - IN) * s.on);
        ps.translate(off.x, 0, off.z);
        ps.translate(0, HIP, 0);
        ps.mulPose(new org.joml.Quaternionf().rotateAxis(-q.lean * s.on, (float) t.x, 0, (float) t.z));
        ps.translate(0, -HIP, 0);
        return 1;
    }

    /** After the player: the split legs (skin, pants, leggings, boots) in the body's frame, then everything given back. */
    static void post(RenderPlayerEvent.Post event) {
        Player p = event.getEntity();
        ItemStack[] kept = STASH.remove(p.getId());
        float[] yaws = YAWS.remove(p.getId());
        State s = STATES.get(p.getId());
        Hang h = Rappel.CLIENT.get(p.getId());
        if (kept == null || s == null || h == null || rightLeg == null) {
            if (kept != null) {
                restore(p, kept);
            }
            if (yaws != null) {
                giveYaw(p, yaws);
            }
            return;
        }
        float pt = event.getPartialTick();
        Pose q = pose(s, pt);
        Vec3 n = normal(p, h);
        boolean seat = p.getVehicle() instanceof RappelSeat;
        float bodyYaw = seat ? Mth.rotLerp(pt, p.yBodyRotO, p.yBodyRot) : wallYaw(n);
        // the legs: reaching the wall from the hips (seated: blended toward the seat's straight legs)
        float hipToWall = (float) RappelGeo.OFF - IN + q.out;
        float[][] legs = new float[2][];
        for (int i = 0; i < 2; i++) {
            float[] r = reach(hipToWall, q.drop[i], q.margin, q.lean);
            float side = (i == 0 ? 1 : -1) * (0.2f + (float) Math.atan2(q.lateral[i], Math.max(0.2, hipToWall)));
            float thigh = Mth.lerp(s.on, -1.4137167f, r[0]);
            float bend = Mth.lerp(s.on, 0, r[1]);
            float splay = Mth.lerp(s.on, (i == 0 ? 1 : -1) * 0.31415927f, side);
            legs[i] = new float[]{thigh, bend, splay};
        }
        PoseStack ps = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        int overlay = LivingEntityRenderer.getOverlayCoords(p, 0);
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(180 - bodyYaw));
        ps.scale(-1, -1, 1);
        ps.scale(0.9375f, 0.9375f, 0.9375f);
        ps.translate(0, -1.501f, 0);
        if (p instanceof AbstractClientPlayer cp) {
            VertexConsumer skin = buffers.getBuffer(RenderType.entityTranslucent(cp.getSkinTextureLocation()));
            draw(rightLeg, legs[0], ps, skin, light, overlay, 1, 1, 1);
            draw(leftLeg, legs[1], ps, skin, light, overlay, 1, 1, 1);
            if (p.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG)) {
                draw(rightPants, legs[0], ps, skin, light, overlay, 1, 1, 1);
            }
            if (p.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG)) {
                draw(leftPants, legs[1], ps, skin, light, overlay, 1, 1, 1);
            }
        }
        armor(p, kept[0], EquipmentSlot.FEET, legs, ps, buffers, light);
        armor(p, kept[1], EquipmentSlot.LEGS, legs, ps, buffers, light);
        ps.popPose();
        restore(p, kept);
        if (yaws != null) {
            giveYaw(p, yaws);
        }
    }

    private static void giveYaw(Player p, float[] y) {
        p.yBodyRot = y[0];
        p.yBodyRotO = y[1];
        p.yHeadRot = y[2];
        p.yHeadRotO = y[3];
    }

    private static void draw(ModelPart leg, float[] a, PoseStack ps, VertexConsumer vc, int light, int overlay, float r, float g, float b) {
        leg.xRot = a[0];
        leg.yRot = a[2];
        leg.zRot = 0;
        leg.getChild("shin").xRot = a[1];
        leg.render(ps, vc, light, overlay, r, g, b, 1);
    }

    // ---------------------------------------------------------------- leg armor
    /** a plain armor item (drawn by the vanilla model): split here, so out of the vanilla layer while drawn */
    private static boolean splits(Player p, ItemStack stack, EquipmentSlot slot) {
        if (!(stack.getItem() instanceof ArmorItem a) || a.getEquipmentSlot() != slot) {
            return false;
        }
        build();
        HumanoidModel<?> plain = slot == EquipmentSlot.LEGS ? plainInner : plainOuter;
        return IClientItemExtensions.of(stack).getHumanoidArmorModel(p, stack, slot, plain) == plain;
    }

    /** the leg armor (feet, legs) out of the inventory for this frame */
    private static void stash(Player p) {
        if (STASH.containsKey(p.getId())) {
            return;
        }
        NonNullList<ItemStack> armor = p.getInventory().armor;
        ItemStack feet = armor.get(EquipmentSlot.FEET.getIndex()), legs = armor.get(EquipmentSlot.LEGS.getIndex());
        ItemStack[] kept = {splits(p, feet, EquipmentSlot.FEET) ? feet : ItemStack.EMPTY, splits(p, legs, EquipmentSlot.LEGS) ? legs : ItemStack.EMPTY};
        if (!kept[0].isEmpty()) {
            armor.set(EquipmentSlot.FEET.getIndex(), ItemStack.EMPTY);
        }
        if (!kept[1].isEmpty()) {
            armor.set(EquipmentSlot.LEGS.getIndex(), ItemStack.EMPTY);
        }
        STASH.put(p.getId(), kept);
    }

    private static void restore(Player p, ItemStack[] kept) {
        NonNullList<ItemStack> armor = p.getInventory().armor;
        if (!kept[0].isEmpty() && armor.get(EquipmentSlot.FEET.getIndex()).isEmpty()) {
            armor.set(EquipmentSlot.FEET.getIndex(), kept[0]);
        }
        if (!kept[1].isEmpty() && armor.get(EquipmentSlot.LEGS.getIndex()).isEmpty()) {
            armor.set(EquipmentSlot.LEGS.getIndex(), kept[1]);
        }
    }

    private static ResourceLocation texture(Player p, ItemStack stack, EquipmentSlot slot, String type) {
        ArmorItem item = (ArmorItem) stack.getItem();
        String name = item.getMaterial().getName(), domain = "minecraft";
        int i = name.indexOf(':');
        if (i != -1) {
            domain = name.substring(0, i);
            name = name.substring(i + 1);
        }
        String path = String.format(Locale.ROOT, "%s:textures/models/armor/%s_layer_%d%s.png", domain, name, slot == EquipmentSlot.LEGS ? 2 : 1,
                type == null ? "" : "_" + type);
        return new ResourceLocation(ForgeHooksClient.getArmorTexture(p, stack, path, slot, type));
    }

    /** leggings (and their waist) or boots, split like the legs: dyed, overlaid, glinting as the vanilla layer would */
    private static void armor(Player p, ItemStack stack, EquipmentSlot slot, float[][] legs, PoseStack ps, MultiBufferSource buffers, int light) {
        if (stack.isEmpty()) {
            return;
        }
        boolean inner = slot == EquipmentSlot.LEGS;
        ModelPart r = inner ? rightInner : rightOuter, l = inner ? leftInner : leftOuter;
        float cr = 1, cg = 1, cb = 1;
        boolean dyed = stack.getItem() instanceof DyeableLeatherItem;
        if (dyed) {
            int c = ((DyeableLeatherItem) stack.getItem()).getColor(stack);
            cr = (c >> 16 & 255) / 255f;
            cg = (c >> 8 & 255) / 255f;
            cb = (c & 255) / 255f;
        }
        for (String type : dyed ? new String[]{null, "overlay"} : new String[]{null}) {
            VertexConsumer vc = buffers.getBuffer(RenderType.armorCutoutNoCull(texture(p, stack, slot, type)));
            float k = type == null ? 1 : 0;
            float rr = Mth.lerp(k, 1, cr), gg = Mth.lerp(k, 1, cg), bb = Mth.lerp(k, 1, cb);
            draw(r, legs[0], ps, vc, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, rr, gg, bb);
            draw(l, legs[1], ps, vc, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, rr, gg, bb);
            if (inner) {
                innerBody.render(ps, vc, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, rr, gg, bb, 1);
            }
        }
        if (stack.hasFoil()) {
            VertexConsumer glint = buffers.getBuffer(RenderType.armorEntityGlint());
            draw(r, legs[0], ps, glint, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 1, 1, 1);
            draw(l, legs[1], ps, glint, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 1, 1, 1);
            if (inner) {
                innerBody.render(ps, glint, light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
            }
        }
    }

    static void clear() {
        STATES.clear();
        STASH.clear();
        YAWS.clear();
    }
}
