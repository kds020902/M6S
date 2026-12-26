package com.portvalkyrie.m6s.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.portvalkyrie.m6s.client.ArmThin;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The first-person arm: PlayerRenderer.renderHand (m_117775_), which vanilla's hands, the map's, TaCZ's gun hands
 * (RenderHelper.renderFirstPersonArm -> renderRightHand/renderLeftHand) and M6S's renderRightHand calls all go
 * through. While it draws, client/ArmThin narrows a wide arm about the hand's middle instead of against the body, so
 * the grips fitted to the wide hand still sit in the middle of the 3 px one. The project has no refmap: runtime (SRG)
 * names. Not required: without it the arms are still 3 px, only half a pixel off the grips' middle (as a slim skin's).
 */
@Mixin(value = PlayerRenderer.class, remap = false)
public abstract class ArmThinHandMixin {
    private static final String RENDER_HAND = "m_117775_(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V";

    @Inject(method = RENDER_HAND, at = @At("HEAD"), require = 0)
    private void m6s$handPassStart(PoseStack ps, MultiBufferSource buffers, int light, AbstractClientPlayer player, ModelPart arm, ModelPart sleeve, CallbackInfo ci) {
        ArmThin.ensure(((PlayerRenderer) (Object) this).getModel());
        ArmThin.beginHand();
    }

    @Inject(method = RENDER_HAND, at = @At("RETURN"), require = 0)
    private void m6s$handPassEnd(PoseStack ps, MultiBufferSource buffers, int light, AbstractClientPlayer player, ModelPart arm, ModelPart sleeve, CallbackInfo ci) {
        ArmThin.endHand();
    }
}
