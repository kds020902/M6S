package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.model.data.ModelData;

/** The R6 drone: its baked model (wheels, body, camera eye, antenna) turned to where it drives; red when hit. */
public class DroneRenderer extends EntityRenderer<DroneEntity> {
    public static final ResourceLocation MODEL = new ResourceLocation(M6S.MODID, "entity/drone");
    public static final ResourceLocation SHOCK_MODEL = new ResourceLocation(M6S.MODID, "entity/shock_drone");
    private static final float SCALE = 0.3f / 0.45f;

    public DroneRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.17f;
    }

    @Override
    public void render(DroneEntity drone, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partialTick, drone.yBodyRotO, drone.yBodyRot)));
        pose.scale(SCALE, SCALE, SCALE);   // the model is drawn for a 0.45 drone; the drone is 0.3 x 0.18 now
        pose.translate(-0.5, 0, -0.5);
        float red = drone.hurtTime > 0 ? 0.6f : 1f;
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)),
                null, mc.getModelManager().getModel(drone.isShock() ? SHOCK_MODEL : MODEL), 1f, red, red, light,
                drone.hurtTime > 0 ? OverlayTexture.pack(0, true) : OverlayTexture.NO_OVERLAY, ModelData.EMPTY,
                RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        pose.popPose();
        super.render(drone, yaw, partialTick, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(DroneEntity drone) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
