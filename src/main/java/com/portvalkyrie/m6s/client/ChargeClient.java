package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.Anim;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.ChargeMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The breach charges' R6 detonator and hold, on the client.
 * <ul>
 *   <li>Every tick each player's waiting charges (the cluster's too) are counted from the world. With one of theirs on a wall, the charge
 *   item in their hand is its detonator ({@link #detonator}, the m6s:detonator model predicate).</li>
 *   <li>A fresh press of the use key with a detonator in the main hand sends {@link ChargeMessages.Detonate} (one
 *   charge a press: held down it sends nothing more) and the thumb clicks its button.</li>
 *   <li>A charge held to a wall is drawn on the spot from the moment the hands let go of it (m6s:placing): the soft
 *   breach unfolding up the wall, then both bare hands smoothing it on; the hard breach pressed on, then its four
 *   corners.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ChargeClient {
    public static final ResourceLocation BREACH_LOWER = new ResourceLocation(M6S.MODID, "item/breach_charge_lower");
    public static final ResourceLocation BREACH_UPPER = new ResourceLocation(M6S.MODID, "item/breach_charge_upper");
    public static final ResourceLocation DETONATOR = new ResourceLocation(M6S.MODID, "item/charge_detonator_body");
    public static final ResourceLocation BUTTON = new ResourceLocation(M6S.MODID, "item/charge_detonator_button");
    public static final ResourceLocation LED = new ResourceLocation(M6S.MODID, "item/charge_detonator_led");
    /** the soft breach's fold line in model units (the generator's FOLD_Y, FOLD_Z) */
    private static final float FOLD_Y = 8, FOLD_Z = 9.7f;
    /** the thumb's click: ticks down and back up */
    private static final int PRESS = 6;

    /** player entity id -> their waiting charges by kind */
    private static final Map<Integer, int[]> COUNTS = new HashMap<>();
    /** player entity id -> game time of their last detonator press */
    private static final Map<Integer, Long> PRESSED = new HashMap<>();
    /** charges seen set off (each is a press of its placer's) */
    private static final Set<Integer> SEEN = new HashSet<>();
    /** player entity id -> the spot of the charge they are holding to a wall */
    private static final Map<Integer, Spot> SPOTS = new HashMap<>();
    /** charges just put on, drawn until the real one shows up */
    private static final List<Spot> LANDING = new ArrayList<>();
    /** the use key has stayed down since the local player's last press */
    private static boolean useHeld;
    /** our own first-person arms are being drawn (the third-person arm poses keep out of it) */
    private static boolean handPass;

    private static final class Spot {
        final Vec3 at;
        final Direction face;
        final ChargeEntity.Kind kind;
        final BlockPos light;
        float done;
        long until;

        Spot(Vec3 at, Direction face, ChargeEntity.Kind kind) {
            this.at = at;
            this.face = face;
            this.kind = kind;
            this.light = BlockPos.containing(at.add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5));
        }
    }

    private ChargeClient() {
    }

    public static List<ResourceLocation> models() {
        return List.of(BREACH_LOWER, BREACH_UPPER, DETONATOR, BUTTON, LED);
    }

    public static boolean handPass() {
        return handPass;
    }

    /** this player's charges of `kind` waiting on walls */
    public static int waiting(Entity player, ChargeEntity.Kind kind) {
        int[] n = COUNTS.get(player.getId());
        return n == null ? 0 : n[kind.ordinal()];
    }

    /** the breach charge `e` is holding to a wall, or null */
    public static GadgetItem holding(LivingEntity e) {
        return e.isUsingItem() && e.getUseItem().getItem() instanceof GadgetItem g && g.padded() ? g : null;
    }

    /** ticks of the hold done */
    public static float done(LivingEntity e, float partialTick) {
        GadgetItem g = holding(e);
        return g == null ? -1 : g.holdTicks() - e.getUseItemRemainingTicks() + partialTick;
    }

    /** the charge item in this entity's hand is its detonator: one of theirs waits on a wall (and no other is being put on) */
    public static boolean detonator(LivingEntity e, ItemStack stack) {
        return stack.getItem() instanceof GadgetItem g && g.detonated() && holding(e) == null
                && !(e.isUsingItem() && e.getUseItem().getItem() == g) && waiting(e, g.chargeKind()) > 0;   // the cluster has no pad: its own hold
    }

    /** the charge in hand has gone onto the wall, the hold goes on with the hands on it */
    public static boolean placing(LivingEntity e, ItemStack stack) {
        GadgetItem g = holding(e);
        return g != null && stack.getItem() == g && done(e, 0) >= g.contactTick();
    }

    /** 0 -> 1 -> 0 over the thumb's click (the button down, then back up); 0 when not pressing */
    public static float press(Entity e, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        Long at = PRESSED.get(e.getId());
        if (at == null || mc.level == null) {
            return 0;
        }
        float p = (mc.level.getGameTime() - at + partialTick) / PRESS;
        return p < 0 || p > 1 ? 0 : p < 0.35f ? p / 0.35f : 1 - (p - 0.35f) / 0.65f;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null || mc.player == null) {
            clear();
            return;
        }
        long now = mc.level.getGameTime();
        COUNTS.clear();
        Set<Integer> live = new HashSet<>();
        for (ChargeEntity c : ClientEntities.CHARGES) {
            if (c.isRemoved() || c.owner() == null) {
                continue;
            }
            Player owner = mc.level.getPlayerByUUID(c.owner());
            if (owner == null) {
                continue;
            }
            if (c.state() == ChargeEntity.WAITING) {
                COUNTS.computeIfAbsent(owner.getId(), k -> new int[ChargeEntity.Kind.values().length])[c.kind().ordinal()]++;
            } else if (c.state() >= ChargeEntity.SET_OFF) {   // set off (the cluster: drilling or firing too)
                live.add(c.getId());
                if (SEEN.add(c.getId()) && owner != mc.player) {
                    PRESSED.put(owner.getId(), now);   // another player's thumb
                }
            }
        }
        SEEN.retainAll(live);
        PRESSED.values().removeIf(t -> now - t > 40 || t > now);
        if (!mc.options.keyUse.isDown()) {
            useHeld = false;
        }
        // where each player holds a charge (pinned when the hold starts), and the ones just put on
        for (Player p : mc.level.players()) {
            GadgetItem g = holding(p);
            Spot s = SPOTS.get(p.getId());
            if (g != null) {
                if (s == null) {
                    HitResult hit = com.portvalkyrie.m6s.siege.Breakables.underCovering(mc.level, p.pick(GadgetItem.CHARGE_REACH + 0.5, 1f, false));
                    if (hit instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
                        Direction f = b.getDirection();
                        Vec3 c = ChargeEntity.attachmentPoint(mc.level, b.getBlockPos(), f, g.chargeKind(), b.getLocation());   // as it will be placed
                        s = new Spot(c, f, g.chargeKind());
                        SPOTS.put(p.getId(), s);
                    }
                }
                if (s != null) {
                    s.done = done(p, 0);
                }
            } else if (s != null) {
                SPOTS.remove(p.getId());
                if (s.done >= (s.kind == ChargeEntity.Kind.HARD ? GadgetItem.HARD_HOLD : GadgetItem.HOLD) - 2) {   // put on, not let go
                    s.until = now + 10;
                    LANDING.add(s);
                }
            }
        }
        SPOTS.keySet().removeIf(id -> !(mc.level.getEntity(id) instanceof Player));
        LANDING.removeIf(s -> now > s.until || arrived(mc, s));
    }

    private static boolean arrived(Minecraft mc, Spot s) {
        return !mc.level.getEntitiesOfClass(ChargeEntity.class, new net.minecraft.world.phys.AABB(s.at, s.at).inflate(0.3)).isEmpty();
    }

    private static void clear() {
        COUNTS.clear();
        PRESSED.clear();
        SEEN.clear();
        SPOTS.clear();
        LANDING.clear();
        useHeld = false;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    /**
     * The use key with a detonator in the main hand: no vanilla use at all, and on a fresh press the detonator's
     * message. Sneaking with a charge left in the stack it goes through, so the hold puts one more on.
     */
    @SubscribeEvent
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || p == null || mc.level == null) {
            return;
        }
        ItemStack held = p.getMainHandItem();
        if (!(held.getItem() instanceof GadgetItem g) || !g.detonated()) {
            return;
        }
        int n = waiting(p, g.chargeKind());
        if (n == 0) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (!useHeld) {
            useHeld = true;
            if (!allJammed(p, g.chargeKind())) {   // every one of them in an enemy jammer's field: no thumb, the server's refusal is all there is
                PRESSED.put(p.getId(), mc.level.getGameTime());
            }
            M6SNet.sendToServer(new ChargeMessages.Detonate(g.chargeKind().ordinal()));
        }
    }

    /** every waiting charge of `kind` this player put on is jammed (the server's own flag on each): a press will be refused */
    private static boolean allJammed(Player p, ChargeEntity.Kind kind) {
        boolean any = false;
        for (ChargeEntity c : ClientEntities.CHARGES) {
            if (c.waitsFor(p.getUUID(), kind)) {
                if (!c.jammed()) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    // ---------------------------------------------------------------- first person

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            return;
        }
        float pt = event.getPartialTick();
        GadgetItem g = holding(p);
        if (g != null && done(p, pt) >= g.contactTick()) {   // the charge is on the wall: both bare hands on it
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND) {
                for (HumanoidArm arm : HumanoidArm.values()) {
                    float[] o = g.chargeKind() == ChargeEntity.Kind.HARD ? hardHand(arm, done(p, pt)) : breachHand(done(p, pt));
                    PoseStack ps = event.getPoseStack();
                    ps.pushPose();
                    float f = arm == HumanoidArm.RIGHT ? 1 : -1;
                    armTransform(ps, arm, o[0], o[1], o[2]);
                    roll(ps, f, f * -60);              // palms to the wall
                    renderArm(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, arm);
                    ps.popPose();
                }
            }
            return;
        }
        if (event.getHand() == InteractionHand.MAIN_HAND && detonator(p, event.getItemStack())) {
            event.setCanceled(true);
            PoseStack ps = event.getPoseStack();
            ps.pushPose();
            detonatorInHand(mc, ps, event.getMultiBufferSource(), event.getPackedLight(), p, p.getMainArm(), event.getEquipProgress(), press(p, pt));
            ps.popPose();
        }
    }

    /** vanilla's first-person bare arm (ItemInHandRenderer.renderPlayerArm, no swing, fully equipped), moved by (dx, dy, dz); dx < 0 is inwards */
    static void armTransform(PoseStack ps, HumanoidArm arm, float dx, float dy, float dz) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        ps.translate(f * dx, dy, dz);
        ps.translate(f * 0.64f, -0.6f, -0.72f);
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.translate(f * -1f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
    }

    /** the arm turned about its own length (from the shoulder pivot, past the idle bob's tilt), in degrees */
    static void roll(PoseStack ps, float f, float deg) {
        ps.translate(f * -5 / 16f, 2 / 16f, 0);
        ps.mulPose(Axis.ZP.rotation(0.1f * f));
        ps.mulPose(Axis.YP.rotationDegrees(deg));
        ps.mulPose(Axis.ZP.rotation(-0.1f * f));
        ps.translate(f * 5 / 16f, -2 / 16f, 0);
    }

    static void renderArm(Minecraft mc, PoseStack ps, MultiBufferSource buffers, int light, AbstractClientPlayer p, HumanoidArm arm) {
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(p);
        handPass = true;
        try {
            if (arm == HumanoidArm.RIGHT) {
                renderer.renderRightHand(ps, buffers, light, p);
            } else {
                renderer.renderLeftHand(ps, buffers, light, p);
            }
        } finally {
            handPass = false;
        }
    }

    /**
     * R6's detonator in the bare hand, low on the main side: the clicker upright in the fist, the thumb's button on
     * top; the press dips the hand, pushes the button in and lights the lamp.
     */
    private static void detonatorInHand(Minecraft mc, PoseStack ps, MultiBufferSource buffers, int light, LocalPlayer p, HumanoidArm arm,
                                        float equip, float k) {
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        armTransform(ps, arm, -0.06f, 0.05f - 0.6f * equip - 0.015f * k, -0.01f * k);
        roll(ps, f, f * 60);   // thumb up
        renderArm(mc, ps, buffers, light, p, arm);
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(p);
        (arm == HumanoidArm.RIGHT ? renderer.getModel().rightArm : renderer.getModel().leftArm).translateAndRotate(ps);
        boolean slim = "slim".equals(p.getModelName());
        ps.translate(f * (slim ? -0.5f : -1f) / 16f, 8.5f / 16f, -3.5f / 16f);   // on the fist, the thumb's side
        ps.mulPose(Axis.XP.rotationDegrees(-90));
        ps.mulPose(Axis.YP.rotationDegrees(180));
        ps.scale(0.9f, 0.9f, 0.9f);
        ps.translate(-0.5f, -0.5f, -0.5f);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        model(mc, ps, vc, DETONATOR, light);
        ps.pushPose();
        ps.translate(0, -0.6f / 16f * k, 0);
        model(mc, ps, vc, BUTTON, light);
        ps.popPose();
        if (k > 0 || (p.tickCount / 10) % 2 == 0) {   // armed: the lamp blinks; the press lights it
            model(mc, ps, vc, LED, LightTexture.FULL_BRIGHT);
        }
    }

    private static void model(Minecraft mc, PoseStack ps, VertexConsumer vc, ResourceLocation id, int light) {
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), vc, null, mc.getModelManager().getModel(id), 1f, 1f, 1f, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
    }

    /**
     * The soft breach's hands (both alike), from the moment it touches the wall: up with the top half as it unfolds,
     * smoothing it down and outwards, then away. {dx, dy, dz}
     */
    private static float[] breachHand(float t) {
        float up = Anim.easeInOut(Anim.phase(t, GadgetItem.BREACH_CONTACT, GadgetItem.BREACH_UNFOLDED));
        float down = Anim.phase(t, GadgetItem.BREACH_UNFOLDED, GadgetItem.BREACH_SMOOTHED);
        float away = Anim.phase(t, GadgetItem.BREACH_SMOOTHED, GadgetItem.HOLD);
        float dx = -0.1f + 0.07f * down;
        float dy = 0.06f + 0.3f * up - 0.3f * down - 0.2f * away;
        float dz = -0.03f - 0.02f * (float) Math.sin(down * Math.PI * 2);
        return new float[]{dx, dy, dz};
    }

    /**
     * The hard breach's hands: both press its middle, then each corner in turn (left top, right top, left bottom,
     * right bottom) with that hand while the other rests on it, then away. {dx, dy, dz}
     */
    private static float[] hardHand(HumanoidArm arm, float t) {
        boolean left = arm == HumanoidArm.LEFT;
        float middle = 1 - Anim.phase(t, GadgetItem.HARD_CORNERS[0] - 4, GadgetItem.HARD_CORNERS[0] - 2);
        float dx = -0.08f - 0.04f * middle, dy = 0.08f + 0.02f * middle, dz = -0.02f - 0.03f * Anim.kick(t, GadgetItem.HARD_CONTACT + 2);
        for (int i = 0; i < 4; i++) {
            if ((i % 2 == 0) != left) {
                continue;
            }
            int peak = GadgetItem.HARD_CORNERS[i];
            float w = t < peak ? Anim.phase(t, peak - 4, peak) : 1 - Anim.phase(t, peak + 1, peak + 3);
            w = Anim.easeInOut(w);
            dx += w * (0.03f - dx);
            dy += w * ((i < 2 ? 0.42f : 0.02f) - dy);
            dz -= 0.05f * Anim.kick(t, peak - 1);
        }
        dy -= 0.25f * Anim.phase(t, GadgetItem.HARD_DONE, GadgetItem.HARD_HOLD);
        return new float[]{dx, dy, dz};
    }

    // ---------------------------------------------------------------- the charge on the wall during the hold

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || SPOTS.isEmpty() && LANDING.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        for (Map.Entry<Integer, Spot> en : SPOTS.entrySet()) {
            if (mc.level.getEntity(en.getKey()) instanceof LivingEntity p && holding(p) != null) {
                float t = done(p, pt);
                if (t >= holding(p).contactTick()) {
                    pad(mc, event.getPoseStack(), vc, event.getCamera().getPosition(), en.getValue(), t);
                }
            }
        }
        for (Spot s : LANDING) {
            pad(mc, event.getPoseStack(), vc, event.getCamera().getPosition(), s, 1000);
        }
        buffers.endBatch(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
    }

    /** the charge flat on its face as GadgetRenderer draws it; the soft breach's top half unfolding up from over the bottom one */
    private static void pad(Minecraft mc, PoseStack ps, VertexConsumer vc, Vec3 cam, Spot s, float t) {
        int light = LevelRenderer.getLightColor(mc.level, s.light);
        ps.pushPose();
        ps.translate(s.at.x - cam.x, s.at.y - cam.y, s.at.z - cam.z);
        GadgetRenderer.faceTo(ps, s.face);
        ps.translate(0, 0, -0.03);
        ps.translate(-0.5, -0.5, -7 / 16.0);
        if (s.kind == ChargeEntity.Kind.HARD) {
            model(mc, ps, vc, GadgetRenderer.HARD_MODEL, light);
        } else {
            model(mc, ps, vc, BREACH_LOWER, light);
            float open = Anim.easeInOut(Anim.phase(t, GadgetItem.BREACH_CONTACT, GadgetItem.BREACH_UNFOLDED));
            ps.translate(0, FOLD_Y / 16f, FOLD_Z / 16f);
            ps.mulPose(Axis.XP.rotationDegrees(180 * (1 - open)));
            ps.translate(0, -FOLD_Y / 16f, -FOLD_Z / 16f);
            model(mc, ps, vc, BREACH_UPPER, light);
        }
        ps.popPose();
    }
}
