package com.portvalkyrie.m6s.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.client.LeanClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The lean's upper body (client/LeanClient), and before it the low crouch's squat (client/LowCrouchClient, 2026-11-16): right after LivingEntityRenderer.render has posed the model (setupAnim,
 * with Not Enough Animations' and TACZ's poses in it) and before anything of it is drawn, the head, body and arms are
 * turned about the hips (never for a figure a screen draws, such as the inventory's: LeanClient.poseUpperBody); at
 * the end of the render they are put back. Forge has no event between the two. The project
 * has no refmap, so the targets are the runtime (SRG) names: render m_7392_, setupAnim m_6973_. Not required: if
 * another mod rewrote the method, the lean still rolls and shifts the camera, only the third-person tilt is missing.
 */
@Mixin(value = LivingEntityRenderer.class, remap = false)
public abstract class LeanRenderMixin {
    private static final String RENDER = "m_7392_(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = RENDER, require = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/model/EntityModel;m_6973_(Lnet/minecraft/world/entity/Entity;FFFFF)V"))
    private void m6s$leanUpperBody(LivingEntity entity, float yaw, float partial, PoseStack ps, MultiBufferSource buffers, int light, CallbackInfo ci) {
        var model = ((LivingEntityRenderer<?, ?>) (Object) this).getModel();
        com.portvalkyrie.m6s.client.SiegeMotionClient.pose(entity, model, partial); // 시즈 3인칭 전술 모션 (방패·주총·권총)
        com.portvalkyrie.m6s.client.LowCrouchClient.pose(entity, model);            // 로우 크라우치 스쿼트
        LeanClient.poseUpperBody(entity, model, partial);                           // Q/E 기울이기
    }

    @Inject(method = RENDER, require = 0, at = @At("RETURN"))
    private void m6s$leanRestore(LivingEntity entity, float yaw, float partial, PoseStack ps, MultiBufferSource buffers, int light, CallbackInfo ci) {
        LeanClient.restoreUpperBody();
        com.portvalkyrie.m6s.client.LowCrouchClient.restore();
        com.portvalkyrie.m6s.client.SiegeMotionClient.restore();
    }
}
