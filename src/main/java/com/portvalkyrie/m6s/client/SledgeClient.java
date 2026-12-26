package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.Anim;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.SledgeMessages;
import com.portvalkyrie.m6s.siege.Sledge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * The breaching hammer on the client (siege/Sledge decides everything): with it in the main hand the attack key is its
 * swing and nothing of vanilla's (no mining, no punch), one swing a press. The local player's starts at the press, so
 * it is felt at once; everyone else's when the server says.
 * <p>
 * The motion follows R6 Sledge's Caber, two of them, picked by the look as the swing begins ({@link #FLOOR_PITCH}):
 * <ul>
 *   <li>at a wall: a heavy two-handed swing, the hammer drawn up over the right shoulder (the main hand's side) and
 *   brought down diagonally across to the lower left;</li>
 *   <li>at the floor (looking down): straight up overhead and slammed straight down in front.</li>
 * </ul>
 * Both in first person (the item's transform in the hand) and third person (both arms' pose). One timeline for both
 * ({@link Sledge#TICKS} and {@link Sledge#IMPACT} unchanged): a slow, soft wind-up to the top by {@link #TOP_AT}, a
 * little more draw-back until {@link #STRIKE_AT}, the blow quickening to the head landing at IMPACT, a jolt off the
 * surface, a beat on it until {@link #SETTLE}, and the hammer brought back to the carry by the end.
 * <p>
 * 2026-11-16 (looks only; Sledge's ticks, reach and hit are untouched): the hammer is carried in both hands, across the
 * body ({@link #FP_REST}, {@link #TP_REST}), and comes up into that carry over {@link #DRAW} ticks when it is taken
 * out. In first person both own arms are drawn on its handle ({@link #onRenderHand}): the main hand low on the grip,
 * the other on the sleeve under the head, sliding up to the head as the hammer is raised and back down the handle as
 * the blow goes in ({@link #slide}). The order (draw, ready, swing, contact, recover) is this mod's own design.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SledgeClient {
    /** looking down at least this far (degrees) as the swing begins: the floor's overhead slam */
    static final float FLOOR_PITCH = 45f;
    /** the timeline, ticks: at the top; the blow begins; the head lands (Sledge.IMPACT); leaves the surface; done */
    private static final float TOP_AT = 3.5f, STRIKE_AT = 4.5f, IMPACT = Sledge.IMPACT, SETTLE = 7f, END = Sledge.TICKS;

    /*
     * First person, right hand (the left hand's mirrored): {x, y, z} off vanilla's held item (blocks), then turns about
     * x, y, z (degrees). Third person, right-handed: {right arm x, y, z, left arm x, y, z} (radians, the model's own:
     * x negative raises an arm forward and up, y positive points it to the body's right, z negative leans a raised arm
     * to the right).
     */
    private static final float[] FP_REST = {-0.20f, -0.04f, 0f, 0f, 0f, 26f};               // the carry: across the body, the head up to the off hand's side
    private static final float[] FP_WALL_TOP = {0.16f, 0.40f, 0.20f, 50f, -10f, -35f};      // up over the right shoulder, head back
    private static final float[] FP_WALL_HIT = {-0.46f, -0.30f, -0.30f, -70f, 12f, 42f};    // down across to the lower left
    private static final float[] FP_FLOOR_TOP = {-0.30f, 0.46f, 0.24f, 72f, 0f, 0f};        // overhead, in the middle
    private static final float[] FP_FLOOR_HIT = {-0.32f, -0.36f, -0.12f, -98f, 0f, 0f};     // straight down in front
    private static final float[] TP_REST = {-0.9f, -0.1f, 0.06f, -0.78f, 0.55f, -0.06f};      // the carry: both hands on the handle
    private static final float[] TP_WALL_TOP = {-2.75f, -0.15f, -0.40f, -2.65f, 0.35f, -0.65f};
    private static final float[] TP_WALL_HIT = {-0.55f, -0.60f, 0.05f, -0.45f, -0.20f, 0.10f};
    private static final float[] TP_FLOOR_TOP = {-2.95f, 0f, 0.22f, -2.95f, 0f, -0.22f};
    private static final float[] TP_FLOOR_HIT = {-0.55f, -0.30f, 0f, -0.55f, 0.30f, 0f};

    /**
     * A swing: the game time it began here, and whether it is the floor's. The local player's own starts at the press
     * (seq: its number) and is then put on the server's clock by the answer: from the moment it comes (syncAt, the
     * swing then syncV ticks in) the rest of the wind-up is paced so that the head lands at serverAt + IMPACT, when the
     * server's hit and its effects do; from the impact on it runs on the server's ticks. A refused one is taken back
     * from where it was (abortAt, abortV) over ABORT ticks.
     */
    private static final class Swing {
        final long at;
        final boolean floor;
        final int seq;
        boolean synced;
        long serverAt, syncAt;
        float syncV;
        long abortAt = -1;
        float abortV;

        Swing(long at, boolean floor, int seq) {
            this.at = at;
            this.floor = floor;
            this.seq = seq;
        }

        /** ticks into the swing as it shows, at game time `clock` (with the partial tick) */
        float shown(float clock) {
            if (abortAt >= 0) {
                return abortV;
            }
            if (!synced) {
                return clock - at;
            }
            float land = serverAt + IMPACT;
            if (clock >= land || land - syncAt < 0.5f) {
                return clock - serverAt;
            }
            return syncV + (IMPACT - syncV) * Math.max(0, clock - syncAt) / (land - syncAt);
        }

        /** the last game time it can still show at */
        long until() {
            return abortAt >= 0 ? abortAt + ABORT : Math.max(at, synced ? serverAt : at) + Sledge.TICKS;
        }
    }

    /** ticks a refused swing takes to come back to the carry */
    private static final int ABORT = 3;
    /** ticks the hammer takes to come up into the carry when it is taken out, and how far it is tipped forward as it starts (degrees) */
    static final float DRAW = 6f, DRAW_TIP = 35f, DRAW_DROP = 0.35f;
    /** entity id -> the game time it took the hammer out (while it holds it) */
    private static final Map<Integer, Long> HELD = new HashMap<>();
    /** our own first-person arms: where each lies back to from its hand (the view's space), how deep the handle sits in the fist */
    static final float[] FP_SHOULDER = {0.42f, -0.8f, 0.25f};
    static final float FP_FIST = 0.05f;
    /** the local player's presses, counted (SledgeMessages.Swing.seq) */
    private static int presses;

    /** entity id -> its swing */
    private static final Map<Integer, Swing> SWINGS = new HashMap<>();
    /** the attack key has stayed down since the local player's last press */
    private static boolean attackHeld;

    private SledgeClient() {
    }

    /**
     * The server's word that this entity swings, begun at its game time `start`. One's own is already going from the
     * press: if this answers that press (seq) it is put on the server's clock (Swing.shown), unless the blow has
     * already begun here (a very late answer) or the clocks are too far apart to mean anything.
     */
    public static void swung(int entity, int seq, long start) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        long now = mc.level.getGameTime();
        Swing mine = mc.player != null && mc.player.getId() == entity ? SWINGS.get(entity) : null;
        if (mine != null && mine.abortAt < 0 && ticks(mc.player, 0) >= 0) {
            float v = mine.shown(now);
            if (mine.seq == seq && !mine.synced && v < STRIKE_AT && Math.abs(start - mine.at) <= Sledge.TICKS) {
                mine.synced = true;
                mine.serverAt = start;
                mine.syncAt = now;
                mine.syncV = v;
            }
            return;
        }
        Entity e = mc.level.getEntity(entity);
        // someone else's (or one's own that was not started here): on the server's tick, as near as this clock knows it
        SWINGS.put(entity, new Swing(Math.abs(start - now) <= 5 ? start : now, e != null && e.getXRot() >= FLOOR_PITCH, -1));
    }

    /** the server refused press `seq`: the swing it started here is taken back (unless its blow is already out) */
    public static void rejected(int seq) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        Swing mine = SWINGS.get(mc.player.getId());
        if (mine == null || mine.seq != seq || mine.synced || mine.abortAt >= 0) {
            return;
        }
        long now = mc.level.getGameTime();
        float v = mine.shown(now);
        if (v >= 0 && v < STRIKE_AT) {
            mine.abortV = v;
            mine.abortAt = now;
        }
    }

    /** ticks into this entity's swing as it shows, -1 when it is not swinging */
    static float ticks(Entity e, float partial) {
        Swing s = SWINGS.get(e.getId());
        if (s == null) {
            return -1;
        }
        long now = e.level().getGameTime();
        if (s.abortAt >= 0 && now + partial - s.abortAt >= ABORT) {
            return -1;
        }
        float k = s.shown(now + partial);
        return k < 0 || k >= Sledge.TICKS ? -1 : k;
    }

    /** 0..1: how far a refused swing has come back to the carry (0 for any other) */
    private static float back(Entity e, float partial) {
        Swing s = SWINGS.get(e.getId());
        return s == null || s.abortAt < 0 ? 0 : Anim.easeInOut((e.level().getGameTime() + partial - s.abortAt) / ABORT);
    }

    /** 1 as the hammer is taken out .. 0 once it is in the carry */
    static float drawing(Entity e, float partial) {
        Long at = HELD.get(e.getId());
        return at == null ? 0 : 1 - Anim.easeOut((e.level().getGameTime() - at + partial) / DRAW);
    }

    /**
     * 0..1: how far up the handle the off hand is, at tick k of a swing (-1: none): on the sleeve in the carry, up
     * under the head as the hammer is raised, back down the handle as the blow goes in.
     */
    static float slide(float k) {
        if (k < 0 || k >= IMPACT) {
            return 0;
        }
        if (k < TOP_AT) {
            return Anim.easeInOut(k / TOP_AT);
        }
        float u = Anim.phase(k, STRIKE_AT, IMPACT);
        return 1 - u * u;
    }

    /** our own first-person arms are on the hammer (FirstPersonCompat) */
    static boolean drawsHands(net.minecraft.world.entity.player.Player p) {
        return Sledge.holds(p);
    }

    private static boolean floor(Entity e) {
        Swing s = SWINGS.get(e.getId());
        return s != null && s.floor;
    }

    /** where the swing is at tick k between the carry, the top and the hit: into out */
    private static float[] blend(float[] rest, float[] top, float[] hit, float k, float[] out) {
        if (k < TOP_AT) {                                   // the wind-up: slow and soft at both ends
            return lerp(rest, top, Anim.easeInOut(k / TOP_AT), out);
        }
        if (k < STRIKE_AT) {                                // a little further back, gathering for the blow
            return lerp(top, hit, -0.07f * Mth.sin((float) Math.PI * Anim.phase(k, TOP_AT, STRIKE_AT)), out);
        }
        if (k < IMPACT) {                                   // the blow, quickening all the way in
            float u = Anim.phase(k, STRIKE_AT, IMPACT);
            return lerp(top, hit, u * u, out);
        }
        if (k < SETTLE) {                                   // on the surface a beat
            return lerp(hit, hit, 0, out);
        }
        return lerp(hit, rest, Anim.easeInOut(Anim.phase(k, SETTLE, END)), out);   // back to the carry
    }

    private static float[] lerp(float[] a, float[] b, float t, float[] out) {
        for (int i = 0; i < out.length; i++) {
            out[i] = a[i] + (b[i] - a[i]) * t;
        }
        return out;
    }

    /** The attack key with the hammer out: never vanilla's attack; a fresh press swings (the server is asked). */
    @SubscribeEvent
    public static void onAttackKey(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (!event.isAttack() || p == null || mc.level == null || !Sledge.holds(p)) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (GadgetKeyClient.holdingUnique() || attackHeld) {
            return;
        }
        attackHeld = true;
        if (ticks(p, 0) < 0 && !p.isSpectator() && !p.isPassenger() && !p.isUsingItem() && !DroneClient.away() && DeployClient.kind(p) == null) {
            int seq = ++presses;
            SWINGS.put(p.getId(), new Swing(mc.level.getGameTime(), p.getXRot() >= FLOOR_PITCH, seq));   // at once; the answer sets its clock
            M6SNet.sendToServer(new SledgeMessages.Swing(seq));
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            SWINGS.clear();
            HELD.clear();
            return;
        }
        if (!mc.options.keyAttack.isDown()) {
            attackHeld = false;
        }
        long now = mc.level.getGameTime();
        SWINGS.values().removeIf(s -> now > s.until() || s.at > now + 5);
        HELD.keySet().removeIf(id -> !(mc.level.getEntity(id) instanceof net.minecraft.world.entity.player.Player p) || !Sledge.holds(p));
        for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
            if (Sledge.holds(p)) {
                HELD.putIfAbsent(p.getId(), now);
            }
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            SWINGS.clear();
            HELD.clear();
        }
    }

    private static void arm(ModelPart part, float x, float y, float z) {
        part.xRot = x;
        part.yRot = y;
        part.zRot = z;
    }

    /** third person: both hands on the handle, over the shoulder and across (a wall) or overhead and down (the floor) */
    private static final HumanoidModel.ArmPose SWING = HumanoidModel.ArmPose.create("M6S_SLEDGE", true, (model, entity, arm) -> {
        float k = ticks(entity, Minecraft.getInstance().getFrameTime());
        if (k < 0) {                                        // the carry: both hands on the handle, coming up as it is taken out
            float w = 1 - drawing(entity, Minecraft.getInstance().getFrameTime()), c = entity.isCrouching() ? 0.4f : 0f;
            boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
            ModelPart m = right ? model.rightArm : model.leftArm, o = right ? model.leftArm : model.rightArm;
            float s = right ? 1 : -1;
            arm(m, Mth.lerp(w, m.xRot, TP_REST[0] - c), Mth.lerp(w, m.yRot, s * TP_REST[1]), Mth.lerp(w, m.zRot, s * TP_REST[2]));
            arm(o, Mth.lerp(w, o.xRot, TP_REST[3] - c), Mth.lerp(w, o.yRot, s * TP_REST[4]), Mth.lerp(w, o.zRot, s * TP_REST[5]));
            return;
        }
        boolean fl = floor(entity);
        float[] f = blend(TP_REST, fl ? TP_FLOOR_TOP : TP_WALL_TOP, fl ? TP_FLOOR_HIT : TP_WALL_HIT, k, new float[6]);
        lerp(f, TP_REST, back(entity, Minecraft.getInstance().getFrameTime()), f);     // a refused one: back to the carry
        float c = (entity.isCrouching() ? 0.4f : 0f) + 0.18f * Anim.kick(k, IMPACT);   // crouching adds it afterwards; the jolt off the surface
        if (entity.getMainArm() == HumanoidArm.RIGHT) {
            arm(model.rightArm, f[0] - c, f[1], f[2]);
            arm(model.leftArm, f[3] - c, f[4], f[5]);
        } else {                                            // the left-handed: the same, mirrored
            arm(model.leftArm, f[0] - c, -f[1], -f[2]);
            arm(model.rightArm, f[3] - c, -f[4], -f[5]);
        }
    });

    /** the hammer's own motions: the swing's arm pose, and its arc in the first-person hand */
    public static final IClientItemExtensions EXTENSIONS = new IClientItemExtensions() {
        @Override
        public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
            if (hand != InteractionHand.MAIN_HAND) {
                return null;
            }
            // the swing always; the two-handed carry while nothing else has the body (a rope, a seat, swimming, a deploy)
            return ticks(entity, 0) >= 0 || !entity.isPassenger() && !entity.isSwimming() && !entity.isFallFlying() && !entity.isSleeping()
                    && DeployClient.kind(entity) == null ? SWING : null;
        }

        @Override
        public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack stack, float partialTick,
                                               float equipProcess, float swingProcess) {
            if (player.getMainHandItem() != stack) {
                return false;
            }
            place(pose, player, arm == HumanoidArm.RIGHT ? 1 : -1, partialTick, equipProcess);
            return true;
        }
    };

    /** the hammer in the first-person hand: the carry, the swing's arc over it, coming up as it is taken out */
    private static void place(PoseStack pose, LocalPlayer player, int side, float partialTick, float equipProcess) {
        float k = ticks(player, partialTick);
        float[] f = FP_REST;
        float jolt = 0;
        if (k >= 0) {
            boolean fl = floor(player);
            f = blend(FP_REST, fl ? FP_FLOOR_TOP : FP_WALL_TOP, fl ? FP_FLOOR_HIT : FP_WALL_HIT, k, new float[6]);
            lerp(f, FP_REST, back(player, partialTick), f);     // a refused one: back to the carry
            jolt = Anim.kick(k, IMPACT);                    // the head bounces back off what it hit
        }
        float draw = drawing(player, partialTick);
        pose.translate(side * 0.56f, -0.52f - 0.6f * equipProcess - DRAW_DROP * draw, -0.72f);   // vanilla's held item, no swing
        pose.translate(side * f[0], f[1] + 0.05f * jolt, f[2]);
        pose.mulPose(Axis.XP.rotationDegrees(f[3] + 8f * jolt - DRAW_TIP * draw));
        pose.mulPose(Axis.YP.rotationDegrees(side * f[4]));
        pose.mulPose(Axis.ZP.rotationDegrees(side * f[5]));
    }

    /**
     * First person: our own two arms on the handle, each with its fist round the point it holds (G5Rig's grips, taken
     * through the very transform the hammer is about to be drawn with) and lying back to a shoulder below the view.
     * The hammer itself is still the game's to draw (nothing is cancelled). After DeployClient's and the other hand
     * renderers: whatever cancels the hand pass (a deploy, a vault, a pick-up) leaves none of this.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOW)
    public static void onRenderHand(net.minecraftforge.client.event.RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || event.getHand() != InteractionHand.MAIN_HAND || !Sledge.holds(p) || event.getItemStack() != p.getMainHandItem()) {
            return;
        }
        float partial = event.getPartialTick();
        HumanoidArm main = p.getMainArm();
        int side = main == HumanoidArm.RIGHT ? 1 : -1;
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        place(ps, p, side, partial, event.getEquipProgress());
        mc.getItemRenderer().getModel(event.getItemStack(), p.level(), p, 0).applyTransform(side > 0
                ? net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND, ps, side < 0);
        ps.translate(-0.5f, -0.5f, -0.5f);
        org.joml.Matrix4f m = new org.joml.Matrix4f(ps.last().pose());
        ps.popPose();
        float high = Mth.lerp(slide(ticks(p, partial)), G5Rig.SLEDGE_GRIP_HIGH, G5Rig.SLEDGE_GRIP_TOP);
        fist(mc, event, p, main, m.transformPosition(new org.joml.Vector3f(0.5f, G5Rig.SLEDGE_GRIP_LOW / 16, 0.5f)), side);
        if (p.getOffhandItem().isEmpty()) {                 // something in the other hand: the game draws that hand itself
            fist(mc, event, p, main.getOpposite(), m.transformPosition(new org.joml.Vector3f(0.5f, high / 16, 0.5f)), -side);
        }
    }

    private static void fist(Minecraft mc, net.minecraftforge.client.event.RenderHandEvent event, LocalPlayer p, HumanoidArm arm, org.joml.Vector3f grip, int sx) {
        org.joml.Vector3f dir = new org.joml.Vector3f(grip).sub(sx * FP_SHOULDER[0], FP_SHOULDER[1], FP_SHOULDER[2]).normalize();
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.last().pose().identity();
        ps.last().normal().identity();
        ps.translate(grip.x + dir.x * FP_FIST, grip.y + dir.y * FP_FIST, grip.z + dir.z * FP_FIST);
        ps.mulPose(new org.joml.Quaternionf().rotationTo(0, 1, 0, dir.x, dir.y, dir.z));
        DeployClient.arm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, arm);
        ps.popPose();
    }
}
