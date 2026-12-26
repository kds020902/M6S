package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import com.portvalkyrie.m6s.siege.ClusterDrillEntity;
import com.portvalkyrie.m6s.siege.ClusterGrenadeEntity;
import com.portvalkyrie.m6s.siege.Jammer;
import com.portvalkyrie.m6s.siege.JammerEntity;
import com.portvalkyrie.m6s.siege.ProximityMineEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Charges are drawn as their R6 models stuck flat on the face (the soft breach's frame of strips with its blinking
 * detonator, Thermite's big frame of canisters), the EDD by client/EddClient. A hard breach set off also
 * shows its cut line glowing on the far side of the wall, spreading as it burns through. The signal disruptor is its
 * model on the floor with a blinking lamp, and for its own side up close a faint ring where its field ends.
 */
public class GadgetRenderer<T extends Entity> extends EntityRenderer<T> {
    public static final ResourceLocation BREACH_MODEL = new ResourceLocation(M6S.MODID, "item/breach_charge_placed");
    public static final ResourceLocation HARD_MODEL = new ResourceLocation(M6S.MODID, "item/hard_breach_placed");
    /** the detonator / igniter light of each, drawn full bright when lit */
    public static final ResourceLocation BREACH_LIGHT = new ResourceLocation(M6S.MODID, "item/breach_charge_light");
    public static final ResourceLocation HARD_LIGHT = new ResourceLocation(M6S.MODID, "item/hard_breach_light");
    /** the cluster's grenade (a dark puck), its red lamp, and the drill tip it pushes through steel */
    public static final ResourceLocation GRENADE_MODEL = new ResourceLocation(M6S.MODID, "item/cluster_grenade");
    public static final ResourceLocation GRENADE_LIGHT = new ResourceLocation(M6S.MODID, "item/cluster_grenade_light");
    public static final ResourceLocation DRILL_MODEL = new ResourceLocation(M6S.MODID, "item/cluster_drill_tip");
    private static final ResourceLocation MOLTEN = new ResourceLocation(M6S.MODID, "textures/entity/molten.png");
    /** the cluster's drum while it drills (degrees a tick), each grenade's turn of it, and its jolt out at a launch (px) */
    private static final float DRILL_SPIN = 40f, SHOT_TURN = 72f, SHOT_KICK = 0.8f;
    /** each cluster charge's state as last drawn: {state, the tick it was first seen in it, 1 once it has drilled} */
    private static final java.util.Map<Integer, int[]> CLUSTERS = new java.util.HashMap<>();
    private static final float[] ANTENNAS_UP = {1, 1, 1, 1};
    private static final ResourceLocation FIELD = new ResourceLocation(M6S.MODID, "textures/entity/jam_field.png");
    /** the field's ring: how near its own side sees it from, its segments, its width */
    private static final double FIELD_SEEN = 6;
    private static final int FIELD_PARTS = 24;
    private static final double FIELD_WIDTH = 0.05;

    private final ItemRenderer items;

    public GadgetRenderer(EntityRendererProvider.Context context) {
        super(context);
        items = context.getItemRenderer();
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        if (entity instanceof ChargeEntity c) {
            charge(c, partialTick, pose, buffers, light);
        } else if (entity instanceof ProximityMineEntity m) {
            EddClient.render(m, pose, buffers, light);
        } else if (entity instanceof JammerEntity j) {
            jammer(j, partialTick, pose, buffers, light);
        } else if (entity instanceof ClusterGrenadeEntity g) {
            grenade(g, partialTick, pose, buffers, light);
        } else if (entity instanceof ClusterDrillEntity d) {
            drill(d, partialTick, pose, buffers, light);
        } else if (entity instanceof com.portvalkyrie.m6s.siege.GasCloud g) {
            canister(g, (g.tickCount / 6) % 2 == 0, pose, buffers, light);
        } else if (entity instanceof com.portvalkyrie.m6s.siege.GasCanisterEntity g) {
            // waiting: a slow blink; in an enemy jammer's field: a fast flicker; its owner's press has reached it: lit
            canister(g, g.triggered() || (g.tickCount / (g.jammed() ? 2 : 10)) % 2 == 0, pose, buffers, light);
        }
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    /** Model space: the charge lies in x-y, its front towards +z; turn +z to the face it is stuck on. */
    static void faceTo(PoseStack pose, Direction face) {
        switch (face) {
            case UP -> pose.mulPose(Axis.XP.rotationDegrees(-90));
            case DOWN -> pose.mulPose(Axis.XP.rotationDegrees(90));
            default -> pose.mulPose(Axis.YP.rotationDegrees(-face.toYRot()));
        }
    }

    private void charge(ChargeEntity c, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        Direction face = c.face();
        float size = c.kind() == ChargeEntity.Kind.CLUSTER ? 0.8f : 1f;   // the breach models are 1 x 1.5 blocks as they are
        ResourceLocation id = c.kind() == ChargeEntity.Kind.HARD ? HARD_MODEL : BREACH_MODEL;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        pose.pushPose();
        faceTo(pose, face);
        if (c.state() == ChargeEntity.DRILLING) {   // the cluster drilling through steel: it shakes on the face
            float t = c.tickCount + partialTick;
            pose.translate(0.012 * Math.sin(t * 2.9), 0.012 * Math.cos(t * 3.7), 0);
        }
        pose.translate(0, 0, -0.03);           // back flat on the wall surface
        pose.scale(size, size, size);
        pose.translate(-0.5, -0.5, -7 / 16.0);  // the models' backs are at z = 7
        if (c.kind() == ChargeEntity.Kind.CLUSTER) {   // its own parts, moved by what it is doing
            cluster(c, partialTick, pose, buffers, light);
            pose.popPose();
            return;
        }
        BakedModel model = mc.getModelManager().getModel(id);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, model, 1f, 1f, 1f, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        boolean blink = switch (c.state()) {
            case ChargeEntity.WAITING -> (c.tickCount / (c.jammed() ? 2 : 10)) % 2 == 0;   // armed, waiting for the detonator (jammed: a fast flicker)
            case ChargeEntity.SET_OFF -> true;
            default -> (c.tickCount / 5) % 2 == 0;
        };
        if (blink) {
            ResourceLocation lit = c.kind() == ChargeEntity.Kind.HARD ? HARD_LIGHT : BREACH_LIGHT;
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, mc.getModelManager().getModel(lit),
                    1f, 1f, 1f, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        }
        pose.popPose();
        if (c.kind() == ChargeEntity.Kind.HARD && c.state() == ChargeEntity.SET_OFF) {   // burning through once set off
            cutLine(c, face, partialTick, pose, buffers);
        }
    }

    /**
     * The cluster charge on its face, as its hold left it (the pins in, the drum a quarter round: SetClient), then by
     * its state. Waiting: its lamp blinks. DRILLING: the drum spins and sinks into the base as the tube goes through
     * the steel (over ChargeEntity.DRILL ticks from when it was first seen drilling), the lamp flickering. FIRING: the
     * drum turns a fifth and jolts at each grenade (one every GRENADE_GAP from the first), the lamp lit.
     */
    private static void cluster(ChargeEntity c, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        int[] s = CLUSTERS.get(c.getId());
        if (s == null || s[0] != c.state()) {
            if (CLUSTERS.size() > 256) {
                CLUSTERS.clear();
            }
            s = new int[]{c.state(), c.tickCount, s != null && (s[2] == 1 || s[0] == ChargeEntity.DRILLING) ? 1 : 0};
            CLUSTERS.put(c.getId(), s);
        }
        float age = Math.max(0, c.tickCount - s[1] + partialTick), spin = 90, sink = 0, kick = 0;
        boolean lamp;
        switch (c.state()) {
            case ChargeEntity.DRILLING -> {
                spin = 90 + age * DRILL_SPIN;
                sink = Math.min(1, age / ChargeEntity.DRILL);
                lamp = (c.tickCount / 2) % 2 == 0;
            }
            case ChargeEntity.FIRING -> {
                sink = s[2];
                float n = (age - (s[2] == 1 ? 1 : ChargeEntity.FIRST_GRENADE)) / ChargeEntity.GRENADE_GAP;   // grenades out, and into the gap
                float since = n < 0 ? 99 : (n - (int) n) * ChargeEntity.GRENADE_GAP;
                spin = 90 + SHOT_TURN * (n < 0 ? 0 : (int) n + com.portvalkyrie.m6s.Anim.easeOut(since / 3));
                kick = SHOT_KICK * com.portvalkyrie.m6s.Anim.kick(since, 0);
                lamp = true;
            }
            case ChargeEntity.WAITING -> lamp = (c.tickCount / (c.jammed() ? 2 : 10)) % 2 == 0;
            case ChargeEntity.SET_OFF -> lamp = true;
            default -> lamp = (c.tickCount / 5) % 2 == 0;
        }
        G5.cluster(pose, buffers, light, 1, spin, sink, kick, lamp);
    }

    /**
     * Smoke's canister where it landed, lying on its side: waiting for its thrower's press (GasCanisterEntity), then
     * under its cloud for as long as that lasts (GasCloud, which takes over the canister's place and turn: the yaw
     * both were given, so nothing jumps when the gas comes out). lamp: its light is on this frame.
     */
    private static void canister(Entity g, boolean lamp, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-g.getYRot()));
        pose.translate(0, G5Rig.GAS_RADIUS / 16, 0);
        pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.translate(-0.5, -G5Rig.GAS_HEIGHT / 32, -0.5);
        G5.part(pose, buffers, G5.GAS_CANISTER, light);
        if (lamp) {
            G5.part(pose, buffers, G5.GAS_LIGHT, LightTexture.FULL_BRIGHT);
        }
        pose.popPose();
    }

    /** The cluster's grenade in flight: a small dark puck tumbling about its middle, its red lamp blinking fast. */
    private void grenade(ClusterGrenadeEntity g, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        float t = g.tickCount + partialTick;
        pose.pushPose();
        pose.translate(0, ClusterGrenadeEntity.SIZE / 2, 0);
        pose.mulPose(Axis.YP.rotationDegrees(t * 40));
        pose.mulPose(Axis.XP.rotationDegrees(t * 25));
        pose.translate(-0.5, -0.5, -0.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, mc.getModelManager().getModel(GRENADE_MODEL), 1f, 1f, 1f, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        if ((g.tickCount / 2) % 2 == 0) {
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, mc.getModelManager().getModel(GRENADE_LIGHT),
                    1f, 1f, 1f, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        }
        pose.popPose();
    }

    /** The drill tip out of the far face of the steel: pointing away from the charge's side, spinning. */
    private void drill(ClusterDrillEntity d, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        pose.pushPose();
        pose.translate(0, ClusterDrillEntity.SIZE / 2, 0);
        faceTo(pose, d.face().getOpposite());     // the model's +z is the way the tip points
        pose.mulPose(Axis.ZP.rotationDegrees((d.tickCount + partialTick) * 60));
        pose.translate(-0.5, -0.5, -0.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), vc, null, mc.getModelManager().getModel(DRILL_MODEL), 1f, 1f, 1f, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        pose.popPose();
    }

    /**
     * The disruptor as it sits (its foot at the entity, turned as it was put down): antennas up, lever thrown, screen
     * lit, its lamp blinking; while someone takes it up, as far folded and lifted as that is (SetClient.jam). Then its field.
     */
    private void jammer(JammerEntity j, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        SetClient.JamPose p = SetClient.jam(j, partialTick);
        boolean lamp = (j.tickCount / 10) % 2 == 0;
        pose.pushPose();
        if (p == null) {
            pose.mulPose(Axis.YP.rotationDegrees(-j.getYRot()));
            pose.translate(-0.5, 0, -0.5);
            G5.jammer(pose, buffers, light, ANTENNAS_UP, 0, 1, true, lamp);
        } else {
            pose.translate(p.offset().x, p.offset().y, p.offset().z);
            pose.mulPose(p.rot());
            pose.translate(-0.5, 0, -0.5);
            G5.jammer(pose, buffers, light, p.ant(), p.handles(), p.lever(), p.on(), p.on() && lamp);
        }
        pose.popPose();
        field(j, partialTick, pose, buffers);
    }

    /**
     * R6's blue light, kept cheap: a thin ring on the floor at the field's edge, pulsing a little, for the placer and
     * their scoreboard team only (the jammer carries both) and only within FIELD_SEEN of it, fading in as they near.
     */
    private static void field(JammerEntity j, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        boolean mine = mc.player.getUUID().equals(j.owner())
                || !j.team().isEmpty() && mc.player.getTeam() != null && j.team().equals(mc.player.getTeam().getName());
        double d = mc.player.distanceTo(j);
        if (!mine || d >= FIELD_SEEN) {
            return;
        }
        float pulse = 0.8f + 0.2f * (float) Math.sin((j.tickCount + partialTick) * 0.15);
        int alpha = (int) (110 * Math.min(1, (FIELD_SEEN - d) / 2) * pulse);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(FIELD));
        Vec3 up = new Vec3(0, 1, 0);
        double r = Jammer.RADIUS - FIELD_WIDTH, half = Math.PI / FIELD_PARTS;
        for (int i = 0; i < FIELD_PARTS; i++) {
            double a = 2 * half * i;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), along = new Vec3(-out.z, 0, out.x);
            quad(pose, vc, out.scale(r).add(0, 0.03, 0), along.scale(r * Math.tan(half)), out.scale(FIELD_WIDTH), up, 90, 170, 255, alpha);
        }
    }

    /**
     * Thermite's tell: the outline of its frame glowing orange on the far face of the wall, straight through from where
     * it sits (as wide and high as the device), each side burning out from its middle to the corners as the charge
     * burns. Drawn just off the far face, so from the near side the wall hides it. (The hole it opens is bigger.)
     */
    private static void cutLine(ChargeEntity c, Direction face, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        float b = c.burn(partialTick);
        Vec3 n = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        Vec3 far = c.farFrame().subtract(n.scale(0.012)).subtract(c.position());
        Vec3[] uv = ChargeEntity.planeAxes(face);
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(MOLTEN));
        float pulse = 0.75f + 0.25f * (float) Math.sin((c.tickCount + partialTick) * 0.6);
        int alpha = (int) (255 * Math.min(1f, 0.35f + b) * pulse);
        double hu = ChargeEntity.FRAME_U, hv = ChargeEntity.FRAME_V, w = 0.06, grow = Math.min(1f, b * 1.25f);
        Vec3 out = n.scale(-1);
        // the four sides, each a strip growing from its midpoint
        segment(pose, vc, far, uv[0], uv[1], 0, hv, hu * grow, w, out, alpha);
        segment(pose, vc, far, uv[0], uv[1], 0, -hv, hu * grow, w, out, alpha);
        segment(pose, vc, far, uv[1], uv[0], 0, hu, hv * grow, w, out, alpha);
        segment(pose, vc, far, uv[1], uv[0], 0, -hu, hv * grow, w, out, alpha);
        // a faint heat glow inside it
        quad(pose, vc, far, uv[0].scale(hu), uv[1].scale(hv), out, (int) (alpha * 0.18f * b));
    }

    /** A strip along `along` centred at offset `at` across, half-length len, half-width w, in the far plane. */
    private static void segment(PoseStack pose, VertexConsumer vc, Vec3 far, Vec3 along, Vec3 across, double mid, double at, double len,
                                double w, Vec3 normal, int alpha) {
        Vec3 c = far.add(along.scale(mid)).add(across.scale(at));
        quad(pose, vc, c, along.scale(len), across.scale(w), normal, alpha);
    }

    private static void quad(PoseStack pose, VertexConsumer vc, Vec3 c, Vec3 a, Vec3 b, Vec3 normal, int alpha) {
        quad(pose, vc, c, a, b, normal, 255, 255, 255, alpha);
    }

    /** a flat piece c +- a +- b, both ways round, full bright, in this colour */
    private static void quad(PoseStack pose, VertexConsumer vc, Vec3 c, Vec3 a, Vec3 b, Vec3 normal, int red, int green, int blue, int alpha) {
        Matrix4f m = pose.last().pose();
        Matrix3f nm = pose.last().normal();
        Vec3[] corners = {c.subtract(a).subtract(b), c.add(a).subtract(b), c.add(a).add(b), c.subtract(a).add(b)};
        float[][] uvs = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        for (int i = 0; i < 4; i++) {
            Vec3 p = corners[i];
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(red, green, blue, alpha).uv(uvs[i][0], uvs[i][1])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(nm, (float) normal.x, (float) normal.y, (float) normal.z).endVertex();
        }
        for (int i = 3; i >= 0; i--) {   // both windings, so it shows whichever way the wall faces
            Vec3 p = corners[i];
            vc.vertex(m, (float) p.x, (float) p.y, (float) p.z).color(red, green, blue, alpha).uv(uvs[i][0], uvs[i][1])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(nm, (float) -normal.x, (float) -normal.y, (float) -normal.z).endVertex();
        }
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
