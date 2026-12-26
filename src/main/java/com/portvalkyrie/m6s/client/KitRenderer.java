package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.client.mesh.MeshRenderTypes;
import com.portvalkyrie.m6s.client.mesh.MeshRenderer;
import com.portvalkyrie.m6s.siege.ArmorPackEntity;
import com.portvalkyrie.m6s.siege.KonaEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Rook's armour pack and the Kona station where they stand: each its original mesh at the entity's feet, its back to
 * where its placer stood (KitAnim.stand: the pose a set-down ends in, so the hand-off from client/KitClient's unit is
 * the same mesh in the same place).
 * <ul>
 *   <li>The pack: its cover open (KitAnim.LID_OPEN), and of the mesh's two plates as many as the number left calls
 *   for, less one that is in a taker's hands right now (KitClient.plateOut).</li>
 *   <li>The station: as supplied, and a small lamp on its top (not part of the original mesh: a 0.03 block cube): green
 *   and lit when it is ready, white and blinking for a second after it has treated someone, dim amber while it is down,
 *   blinking in its last five seconds.</li>
 * </ul>
 */
public class KitRenderer<T extends Entity> extends EntityRenderer<T> {
    private static final float LAMP = 0.015f;

    public KitRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(T entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - entity.getYRot()));
        if (entity instanceof ArmorPackEntity p) {
            KitClient.pack(pose, buffers, light, KitAnim.LID_OPEN, p.plates(), KitClient.plateOut(p, partialTick), 1f);
        } else if (entity instanceof KonaEntity k) {
            MeshRenderer.draw(KitClient.mesh(true), pose, buffers, light, OverlayTexture.NO_OVERLAY, null, 1f);
            lamp(k, pose, buffers, light);
        }
        pose.popPose();
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    private static void lamp(KonaEntity k, PoseStack pose, MultiBufferSource buffers, int light) {
        int left = k.remaining(), since = k.sinceTreated();
        float r, g, b;
        boolean lit;
        if (left <= 0) {                                             // ready
            r = 0.25f;
            g = 0.95f;
            b = 0.45f;
            lit = true;
        } else if (since >= 0 && since < KonaEntity.SETTLE) {        // it has just treated someone
            lit = k.tickCount / 2 % 2 == 0;
            r = g = b = lit ? 1f : 0.35f;
        } else {                                                     // down (or arming): dim, blinking as it comes back up
            lit = left <= 100 && k.tickCount / 5 % 2 == 0;
            r = lit ? 1f : 0.45f;
            g = lit ? 0.7f : 0.28f;
            b = lit ? 0.2f : 0.08f;
        }
        Vector3f at = KitClient.mesh(true).point("lamp");
        VertexConsumer vc = buffers.getBuffer(MeshRenderTypes.cutout(MeshRenderTypes.WHITE, false));     // both sides: seen whichever way a face is wound
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();
        int l = lit ? LightTexture.FULL_BRIGHT : light;
        float x0 = at.x - LAMP, x1 = at.x + LAMP, y0 = at.y, y1 = at.y + 2 * LAMP, z0 = at.z - LAMP, z1 = at.z + LAMP;
        quad(vc, m, n, r, g, b, l, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);     // top
        quad(vc, m, n, r, g, b, l, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);     // +z
        quad(vc, m, n, r, g, b, l, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0);     // -z
        quad(vc, m, n, r, g, b, l, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1);     // +x
        quad(vc, m, n, r, g, b, l, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);     // -x
    }

    /** one face, its normal straight up whatever way it looks (a lamp is as bright from every side) */
    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f n, float r, float g, float b, int light, float... c) {
        for (int i = 0; i < 12; i += 3) {
            vc.vertex(m, c[i], c[i + 1], c[i + 2]).color(r, g, b, 1f).uv(0.5f, 0.5f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(n, 0, 1, 0).endVertex();
        }
    }

    @Override
    public ResourceLocation getTextureLocation(T entity) {
        return MeshRenderTypes.WHITE;
    }
}
