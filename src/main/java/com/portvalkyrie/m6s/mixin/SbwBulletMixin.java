package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.cctv.Cctv;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * superbwarfare's bullets against a security camera: its ProjectileEntity is a vanilla Projectile that calls its own
 * onHitBlock (m_8060_) without posting Forge's ProjectileImpactEvent (read from its 0.8.9.2 jar), so the camera's
 * break is hooked on that call. One bullet and the camera is broken (cctv/Cctv), like TACZ's (Breakables.bulletPass).
 * If the class or the method is not there (another version, no superbwarfare), nothing is hooked.
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.ProjectileEntity", remap = false)
public abstract class SbwBulletMixin {
    @Inject(method = "m_8060_", at = @At("HEAD"), require = 0)
    private void m6s$camera(BlockHitResult hit, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            Cctv.destroy(level, hit.getBlockPos());
        }
    }
}
