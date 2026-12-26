package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.C4Compat;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * superbwarfare's C4 (0.8.9.2: `public final void explode()`): the hostage mode's C4s (siege/C4Compat's tag) are
 * marked for as long as they are in explode(), so the one explosion sound call inside it can be told from every
 * other explosion's. Nothing about the explosion itself is touched.
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.C4Entity", remap = false)
public abstract class C4EntityMixin {
    @Inject(method = "explode", at = @At("HEAD"), require = 0)
    private void m6s$begin(CallbackInfo ci) {
        C4Compat.begin((Entity) (Object) this);
    }

    @Inject(method = "explode", at = @At("RETURN"), require = 0)
    private void m6s$end(CallbackInfo ci) {
        C4Compat.end((Entity) (Object) this);
    }
}
