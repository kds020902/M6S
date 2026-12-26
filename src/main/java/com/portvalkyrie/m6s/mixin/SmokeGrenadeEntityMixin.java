package com.portvalkyrie.m6s.mixin;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * lrtactical 연막탄(SmokeGrenadeEntity)의 기존 몽글몽글 SMOKE_CLOUD 파티클 스폰을 막고
 * client/SiegeSmokeClient의 최신 시즈식 볼류메트릭 연막 렌더러로 대체함.
 */
@Pseudo
@Mixin(targets = "me.xjqsh.lrtactical.entity.SmokeGrenadeEntity", remap = false)
public abstract class SmokeGrenadeEntityMixin {
    @Redirect(method = "m_8119_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_6493_(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V"), require = 0)
    private void m6s$skipOldSmoke(Level level, ParticleOptions opts, boolean force, double x, double y, double z, double vx, double vy, double vz) {
        // SiegeSmokeClient가 최신 시즈식 연막을 직접 그림
    }
}
