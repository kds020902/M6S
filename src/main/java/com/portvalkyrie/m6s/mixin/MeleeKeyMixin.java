package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.client.KnifeClient;
import com.tacz.guns.client.input.MeleeKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 근접 키(V): 앞에 적이 있으면 총 근접 대신 근접 무기로 공격함 */
@Mixin(value = MeleeKey.class, remap = false)
public abstract class MeleeKeyMixin {
    @Inject(method = "onMeleePress", at = @At("HEAD"), cancellable = true)
    private static void m6s$knife(CallbackInfoReturnable<Boolean> cir) {
        if (KnifeClient.press()) {
            cir.setReturnValue(true);
        }
    }
}
