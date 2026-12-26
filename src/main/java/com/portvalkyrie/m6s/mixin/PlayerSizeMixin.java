package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.match.LowCrouch;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Siege's low crouch (match/LowCrouch): Player.getDimensions(CROUCHING) and Player.getStandingEyeHeight(CROUCHING, ...)
 * give the low crouch's box and eyes while it applies, on both sides. getDimensions is what refreshDimensions sizes
 * the entity by AND what canEnterPose tests (so standing up needs the standing box's room, and the low crouch is kept
 * where only it fits). The project has no refmap, so the targets are the runtime (SRG) names: getDimensions m_6972_,
 * getStandingEyeHeight m_6431_. Not required: without them the crouch is vanilla's (the pose still changes).
 */
@Mixin(value = Player.class, remap = false)
public abstract class PlayerSizeMixin {
    @Inject(method = "m_6972_(Lnet/minecraft/world/entity/Pose;)Lnet/minecraft/world/entity/EntityDimensions;", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void m6s$lowCrouchSize(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        EntityDimensions d = LowCrouch.size((Player) (Object) this, pose);
        if (d != null) {
            cir.setReturnValue(d);
        }
    }

    @Inject(method = "m_6431_(Lnet/minecraft/world/entity/Pose;Lnet/minecraft/world/entity/EntityDimensions;)F", at = @At("HEAD"),
            cancellable = true, require = 0)
    private void m6s$lowCrouchEyes(Pose pose, EntityDimensions dims, CallbackInfoReturnable<Float> cir) {
        float eye = LowCrouch.eye((Player) (Object) this, pose);
        if (!Float.isNaN(eye)) {
            cir.setReturnValue(eye);
        }
    }
}
