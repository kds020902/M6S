package com.portvalkyrie.m6s.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.portvalkyrie.m6s.siege.Siege;
import com.tacz.guns.client.model.functional.LeftHandRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 방패 착용 중 1인칭 TACZ 총기 왼팔 렌더를 숨겨 오른손 한손 파지로 보이게 함 */
@Mixin(value = LeftHandRender.class, remap = false)
public abstract class LeftHandRenderMixin {
    @Unique
    private static boolean m6s$shieldEquipped() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return false;
        }
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        return main.is(Siege.FLARE.get()) || main.is(Siege.TOWER.get())
                || off.is(Siege.FLARE.get()) || off.is(Siege.TOWER.get());
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/item/ItemDisplayContext;II)V",
            at = @At("HEAD"), cancellable = true)
    private void m6s$hideLeftHand5(PoseStack poseStack, VertexConsumer buffer, ItemDisplayContext ctx,
                                   int light, int overlay, CallbackInfo ci) {
        if (ctx.firstPerson() && m6s$shieldEquipped()) {
            ci.cancel();
        }
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/item/ItemDisplayContext;IILnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"), cancellable = true)
    private void m6s$hideLeftHand6(PoseStack poseStack, VertexConsumer buffer, ItemDisplayContext ctx,
                                   int light, int overlay, MultiBufferSource buffers, CallbackInfo ci) {
        if (ctx.firstPerson() && m6s$shieldEquipped()) {
            ci.cancel();
        }
    }
}
