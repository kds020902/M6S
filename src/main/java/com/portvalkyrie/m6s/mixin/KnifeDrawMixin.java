package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.client.KnifeClient;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 근접 키로 칼을 꺼낼 때는 총을 집어넣는 모션을 기다리지 않고 바로 보이게 함 (TaCZ에 든 1인칭 라이브러리) */
@Pseudo
@Mixin(targets = "com.github.mcmodderanchor.simplebedrockmodel.v1.client.handler.FirstPersonRenderHandler", remap = false)
public abstract class KnifeDrawMixin {
    @Inject(method = "calculateSheatheDuration", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$quick(ItemStack stack, CallbackInfoReturnable<Long> cir) {
        if (KnifeClient.quick()) {
            cir.setReturnValue(0L);
        }
    }
}
