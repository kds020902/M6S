package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;

/**
 * The jammer and the cluster charge as things made of parts (2026-11-16; the deployable shield was one of them until
 * it became its original mesh, client/ShieldMesh): each part is its own
 * model (tools/make_gadgets5_assets.py cuts them, the finished block and the item in the hand from one element list;
 * the pivots are G5Rig's), put together here from a few numbers, never scaled. Whoever draws one (the entity's renderer,
 * the block's deploy, the unit on its way from the hands: SetClient) draws it through here, so it is the same thing in
 * every state. The motions are all this mod's own design: there is no original animation data.
 */
final class G5 {
    /** the jammer's antennas: lying over the deck, and up (degrees about x; the reference stands them leaning back) */
    static final float JAM_ANT_DOWN = -90f, JAM_ANT_UP = 40f;
    /** its carry handles: as they rest on the floor, and up in the hands (degrees above level) */
    static final float JAM_HANDLE_REST = 20f, JAM_HANDLE_CARRY = 90f;
    private static final float PX = 1 / 16f;

    private static final List<ResourceLocation> MODELS = new ArrayList<>();
    static final ResourceLocation JAM_BODY = item("jammer_body"), JAM_ANTENNA = item("jammer_antenna"), JAM_HANDLE_L = item("jammer_handle_l"),
            JAM_HANDLE_R = item("jammer_handle_r"), JAM_LEVER = item("jammer_lever"), JAM_SCREEN_OFF = item("jammer_screen_off"),
            JAM_SCREEN_ON = item("jammer_screen_on"), JAM_LIGHT = item("jammer_light");
    static final ResourceLocation CLUSTER_BASE = item("cluster_charge_placed"), CLUSTER_PINS = item("cluster_charge_pins"),
            CLUSTER_DRUM = item("cluster_charge_drum"), CLUSTER_LIGHT = item("cluster_charge_light");
    static final ResourceLocation GAS_CANISTER = item("gas_canister"), GAS_LIGHT = item("gas_canister_light");

    private G5() {
    }

    private static ResourceLocation item(String name) {
        ResourceLocation id = new ResourceLocation(M6S.MODID, "item/" + name);
        MODELS.add(id);
        return id;
    }

    /** the part models, baked on their own (ClientSetup) since no block or item is one of them */
    static List<ResourceLocation> models() {
        return MODELS;
    }

    /**
     * A motion's track at tick t: keys {t0, v0, t1, v1, ...}, eased softly from each key to the next and held before
     * the first and after the last. (tools/gadgets5_preview.py reads the same tables from the sources.)
     */
    static float at(float[] keys, float t) {
        if (t <= keys[0]) {
            return keys[1];
        }
        for (int i = 0; i + 3 < keys.length; i += 2) {
            if (t < keys[i + 2]) {
                float u = (t - keys[i]) / (keys[i + 2] - keys[i]);
                return keys[i + 1] + (keys[i + 3] - keys[i + 1]) * u * u * (3 - 2 * u);
            }
        }
        return keys[keys.length - 1];
    }

    static VertexConsumer buffer(MultiBufferSource buffers) {
        return buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
    }

    static void part(PoseStack ps, MultiBufferSource buffers, ResourceLocation id, int light) {
        Minecraft mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(ps.last(), buffer(buffers), null, mc.getModelManager().getModel(id), 1f, 1f, 1f, light,
                OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
    }

    /** a turn about a pivot given in model px */
    private static void turn(PoseStack ps, Axis axis, float degrees, float x, float y, float z) {
        ps.translate(x * PX, y * PX, z * PX);
        ps.mulPose(axis.rotationDegrees(degrees));
        ps.translate(-x * PX, -y * PX, -z * PX);
    }

    /**
     * The jammer, its foot at the stack's (0.5, 0, 0.5), +z away from who set it down. ant: each antenna 0 (down over
     * the deck) .. 1 (up); handles: 0 as they rest .. 1 up for the carry; lever: 0 lying .. 1 thrown; on: the screen
     * lit; lamp: its lamp lit.
     */
    static void jammer(PoseStack ps, MultiBufferSource buffers, int light, float[] ant, float handles, float lever, boolean on, boolean lamp) {
        part(ps, buffers, JAM_BODY, light);
        float[] p = G5Rig.JAM_ANT_PIVOT;
        for (int i = 0; i < G5Rig.JAM_ANT_X.length; i++) {
            ps.pushPose();
            ps.translate(G5Rig.JAM_ANT_X[i] * PX, 0, 0);
            turn(ps, Axis.XP, JAM_ANT_DOWN + (JAM_ANT_UP - JAM_ANT_DOWN) * ant[i], p[0], p[1], p[2]);
            part(ps, buffers, JAM_ANTENNA, light);
            ps.popPose();
        }
        float[] h = G5Rig.JAM_HANDLE_PIVOT;
        float up = JAM_HANDLE_REST + (JAM_HANDLE_CARRY - JAM_HANDLE_REST) * handles;
        ps.pushPose();
        turn(ps, Axis.ZP, -up, h[0], h[1], h[2]);
        part(ps, buffers, JAM_HANDLE_L, light);
        ps.popPose();
        ps.pushPose();
        turn(ps, Axis.ZP, up, 16 - h[0], h[1], h[2]);
        part(ps, buffers, JAM_HANDLE_R, light);
        ps.popPose();
        float[] l = G5Rig.JAM_LEVER_PIVOT;
        ps.pushPose();
        turn(ps, Axis.XP, 90 * (1 - lever), l[0], l[1], l[2]);
        part(ps, buffers, JAM_LEVER, light);
        ps.popPose();
        part(ps, buffers, on ? JAM_SCREEN_ON : JAM_SCREEN_OFF, on ? LightTexture.FULL_BRIGHT : light);
        if (lamp) {
            part(ps, buffers, JAM_LIGHT, LightTexture.FULL_BRIGHT);
        }
    }

    /** where a jammer's handle grip is (model px {x, y, z}) with the handles `handles` up; right: the one at +x */
    static float[] jammerGrip(boolean right, float handles) {
        float[] h = G5Rig.JAM_HANDLE_PIVOT, g = G5Rig.JAM_HANDLE_GRIP;
        double a = Math.toRadians(JAM_HANDLE_REST + (JAM_HANDLE_CARRY - JAM_HANDLE_REST) * handles), len = h[0] - g[0];
        float x = (float) (h[0] - len * Math.cos(a)), y = (float) (h[1] + len * Math.sin(a));
        return new float[]{right ? 16 - x : x, y, g[2]};
    }

    /** where the jammer's lever's knob is (model px) with the lever `lever` thrown */
    static float[] jammerLever(float lever) {
        float[] p = G5Rig.JAM_LEVER_PIVOT, t = G5Rig.JAM_LEVER_TIP;
        double a = Math.toRadians(90 * (1 - lever)), len = t[1] - p[1];
        return new float[]{p[0], (float) (p[1] + len * Math.cos(a)), (float) (p[2] + len * Math.sin(a))};
    }

    /**
     * The cluster charge in its models' own space (GadgetRenderer puts it on the face). pins: 0 standing out .. 1
     * driven into the wall; spin: the drum's turn (degrees); sink: 0..1 of the drum gone into the base as its tube is
     * pushed through; kick: the drum's jolt out at a launch (px).
     */
    static void cluster(PoseStack ps, MultiBufferSource buffers, int light, float pins, float spin, float sink, float kick, boolean lamp) {
        part(ps, buffers, CLUSTER_BASE, light);
        ps.pushPose();
        ps.translate(0, 0, G5Rig.CLUSTER_PIN_OUT * (1 - pins) * PX);
        part(ps, buffers, CLUSTER_PINS, light);
        ps.popPose();
        ps.pushPose();
        ps.translate(0, 0, (kick - G5Rig.CLUSTER_SINK * sink) * PX);
        turn(ps, Axis.ZP, spin, 8, 8, 8);
        part(ps, buffers, CLUSTER_DRUM, light);
        ps.popPose();
        if (lamp) {
            part(ps, buffers, CLUSTER_LIGHT, LightTexture.FULL_BRIGHT);
        }
    }
}
