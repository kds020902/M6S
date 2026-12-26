package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.siege.ArcPack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

/** 밴딧 CED-1 배터리: 바닥에 정자세로 앉혀 악어 클립이 벽/철조망을 향하게 그림 */
public final class ArcPackRenderer extends EntityRenderer<ArcPack> {
    public ArcPackRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.22f;
    }

    @Override
    public void render(ArcPack pack, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180f - pack.getYRot()));
        pose.translate(0.0, 0.225, 0.0);
        pose.scale(0.45f, 0.45f, 0.45f);
        Minecraft.getInstance().getItemRenderer().renderStatic(pack.getItem(), ItemDisplayContext.FIXED, light,
                OverlayTexture.NO_OVERLAY, pose, buffers, pack.level(), pack.getId());
        pose.popPose();
        super.render(pack, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(ArcPack pack) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
