package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.match.SiegeMode;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.shooter.ShooterDataHolder;
import com.tacz.guns.item.ModernKineticGunItem;
import com.tacz.guns.util.HitboxHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** TACZ 샷건 카테고리 분산도 조정: 전체 모드 지향사격 +40%, 시즈 모드 이동 사격 +50% */
@Mixin(value = ModernKineticGunItem.class, remap = false)
public abstract class ShotgunSpreadMixin {
    // 실수 인자 순서: 속도, 탄퍼짐, 위아래 각도, 좌우 각도
    @ModifyVariable(method = "doBulletSpread", at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
    private float m6s$spread(float spread, ShooterDataHolder data, ItemStack gun, LivingEntity shooter, Projectile bullet, int count, float speed,
                             float same, float pitch, float yaw) {
        IGun g = IGun.getIGunOrNull(gun);
        if (g == null || !TimelessAPI.getCommonGunIndex(g.getGunId(gun)).map(i -> "shotgun".equals(i.getType())).orElse(false)) {
            return spread;
        }
        float out = spread;
        // 전체 모드 공통: 지향사격 시 분산도 40% 증가
        if (data == null || !data.isAiming && data.aimingProgress < 0.5f) {
            out *= 1.4f;
        }
        // 시즈 모드 이동 사격 시 추가 분산
        if (shooter instanceof ServerPlayer p && SiegeMode.on(p) && m6s$moving(p)) {
            out *= 1.5f;
        }
        return out;
    }

    // TACZ가 이동 중으로 보는 기준과 같음
    private static boolean m6s$moving(ServerPlayer p) {
        return HitboxHelper.getPlayerVelocity(p).length() > 0.05;
    }
}
