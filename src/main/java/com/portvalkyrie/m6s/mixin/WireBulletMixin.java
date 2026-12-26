package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.BarbedWireEntity;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.EntityUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** TaCZ 총알이 철조망에 걸려 사라지지 않고 지나가게 함. 철조망이 피해를 안 받아도 맞은 것으로 쳐서 총알이 없어짐 */
@Mixin(value = EntityUtil.class, remap = false)
public abstract class WireBulletMixin {
    @Inject(method = "getHitResult", at = @At("HEAD"), cancellable = true)
    private static void m6s$wire(Projectile bullet, Entity e, Vec3 from, Vec3 to, CallbackInfoReturnable<EntityKineticBullet.EntityResult> ci) {
        if (e instanceof BarbedWireEntity) {
            ci.setReturnValue(null);
        }
    }
}
