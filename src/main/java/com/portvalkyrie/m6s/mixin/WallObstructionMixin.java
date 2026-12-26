package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.match.WallRaise;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tacz-Animation-Additions' wall check (TaczWallObstructionCommon.isMuzzleObstructed(LivingEntity, double): public
 * static boolean, read from its 1.2.13 jar) answered by match/WallRaise: half the reach to raise, 0.6 to lower. It is
 * the one method the first-person raise, the third-person pose and the server's shot block all call, on both sides,
 * so the mixin is a common one. The mod's own on/off (enableTaczWallObstruction) is checked by its callers before
 * they ask and is left to them. If the class or the method is not there (no such mod, another version), nothing is
 * hooked.
 */
@Pseudo
@Mixin(targets = "com.locknar.taczammocheck.tactical.TaczWallObstructionCommon", remap = false)
public abstract class WallObstructionMixin {
    @Inject(method = "isMuzzleObstructed(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$halfReach(LivingEntity entity, double length, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(WallRaise.obstructed(entity, length));
    }
}
