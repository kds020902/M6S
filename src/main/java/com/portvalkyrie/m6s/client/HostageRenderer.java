package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.HostageEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** The hostage; not drawn for its own carrier in first person, where it would sit right in front of the camera. */
public class HostageRenderer extends GeoEntityRenderer<HostageEntity> {
    public HostageRenderer(EntityRendererProvider.Context context) {
        super(context, new DefaultedEntityGeoModel<>(new ResourceLocation(M6S.MODID, "hostage"), false));
        shadowRadius = 0.4f;
    }

    @Override
    public void render(HostageEntity entity, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        if (entity.getVehicle() != null && entity.getVehicle() == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    @Override
    protected float getDeathMaxRotation(HostageEntity entity) {
        return 0f;
    }
}
