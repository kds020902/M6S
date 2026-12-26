package com.portvalkyrie.m6s.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import com.portvalkyrie.m6s.client.SiegeMotionClient;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PlayerItemInHandLayer.class, remap = false)
public abstract class GuardLayerMixin {
    @Inject(method = {"m_117184_", "renderArmWithItem"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$guard(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm,
                           PoseStack ps, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (!(entity instanceof Player p) || !SiegeMotionClient.isGuard(stack) || p.isVisuallySwimming()
                || p.isFallFlying() || p.isSleeping() || p.isPassenger()) return;
        Minecraft mc = Minecraft.getInstance();
        ci.cancel();
        if (!SiegeMotionClient.isGuard(SiegeMotionClient.guard(p))) return;
        // 1인칭 몸통 모드에서 손 모델이 두 번 그려지는 것을 방지
        if (mc.getCameraEntity() == p && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;

        var model = ((PlayerItemInHandLayer<?, ?>)(Object)this).getParentModel();
        var head = model.getHead();
        boolean tower = stack.is(Siege.TOWER.get());
        boolean open = tower && stack.hasTag() && stack.getTag().getBoolean("Extended");
        boolean aim = !open && SiegeMotionClient.aimingGuard(p);
        float sign = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        float glass = open ? 4.15f : tower ? 4.1f : 4f;
        float width = open ? 1.70f : 1.65f;
        // 눈높이에 유리창을 맞추고 확장판은 발밑에서 멈춤
        float bottom = open ? 12.4f : tower ? 8f : 7.8f;
        float height = Mth.clamp((29.5f - head.y) / (glass + bottom), 1f, open ? 1.85f : width);
        ps.pushPose();
        try {
            ps.translate(head.x / 16f, head.y / 16f, head.z / 16f);
            ps.mulPose(Axis.ZP.rotation(head.zRot));
            ps.mulPose(Axis.YP.rotation(Mth.clamp(head.yRot, -0.25f, 0.25f)));
            ps.translate(0.025f * sign, (aim ? 3.5f : -5.5f) / 16f, -0.79f);
            if (aim) ps.mulPose(Axis.ZP.rotationDegrees(-18f * sign));
            ps.translate(0, glass * height / 16f, 0);
            ps.mulPose(Axis.ZP.rotationDegrees(180));
            ps.scale(width, height, width);
            mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY,
                    ps, buffers, p.level(), p.getId());
        } finally {
            ps.popPose();
        }
    }
}