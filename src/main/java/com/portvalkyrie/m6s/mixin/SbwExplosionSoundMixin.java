package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.C4Compat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * superbwarfare's explosion sounds (0.8.9.2: `private final void playExplosionSounds(ParticleType, ServerLevel, Vec3)`
 * of the ParticleTool object, called from spawnExplosionParticles for every explosion of the mod). Only while a
 * hostage mode C4 is inside its explode() (C4Compat) is this one call swapped for the user's blast; at any other time
 * it runs untouched, so vehicles, shells, grenades and the battlefield's C4 sound as they always did.
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.tools.ParticleTool", remap = false)
public abstract class SbwExplosionSoundMixin {
    @Inject(method = "playExplosionSounds", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$hostageC4(CallbackInfo ci) {
        if (C4Compat.replaceBlast()) {
            ci.cancel();
        }
    }
}
