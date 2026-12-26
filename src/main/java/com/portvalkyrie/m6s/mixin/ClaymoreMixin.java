package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.Trap;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * superbwarfare's claymore, for the ones our trap item put down (tagged, siege/Trap) and no others: the blast and the
 * pick-up are ours, shot it only disarms, the hostage and drones walk past it.
 */
@Pseudo
@Mixin(targets = "com.atsuishio.superbwarfare.entity.projectile.ClaymoreEntity", remap = false)
public abstract class ClaymoreMixin {
    @Inject(method = "triggerExplode", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$blast(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (Trap.is(self)) {
            ci.cancel();
            Trap.blast(self);
        }
    }

    @Inject(method = "destroy", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$shot(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (Trap.is(self)) {
            ci.cancel();
            Trap.disarm(self);
        }
    }

    @Inject(method = "m_6096_", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$pick(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        Entity self = (Entity) (Object) this;
        if (Trap.is(self)) {
            Trap.interact(self, player, hand);
            cir.setReturnValue(InteractionResult.CONSUME);
        }
    }

    /*
     * 감지 판정. SBW는 "설치자 본인 제외 → 앉음 제외 → 아군 제외" 순인데, 우리 것은 설치 당시 팀만 보게
     * 아래 셋을 바꿈 (설치자 없음 + friendly_mines 켜짐 = 남은 대상은 모두 작동).
     * 태그는 클라로 안 넘어가므로 클라는 터뜨리지 않고 서버 판정만 따름.
     */
    @Redirect(method = "m_8119_", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_6144_()Z"), require = 0)
    private boolean m6s$passes(Entity e) {
        Entity self = (Entity) (Object) this;
        if (e.level().isClientSide) {
            return true;
        }
        return Trap.is(self) ? !Trap.trips(self, e) : e.isShiftKeyDown();
    }

    @Redirect(method = "m_8119_", at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/projectile/ClaymoreEntity;m_269323_()Lnet/minecraft/world/entity/LivingEntity;"), require = 0)
    private LivingEntity m6s$noOwner(@Coerce Entity claymore) {
        return Trap.is(claymore) ? null : ((OwnableEntity) claymore).getOwner();
    }

    @Redirect(method = "m_8119_", at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/ForgeConfigSpec$BooleanValue;get()Ljava/lang/Object;"), require = 0)
    private Object m6s$mines(ForgeConfigSpec.BooleanValue friendly) {
        return Trap.is((Entity) (Object) this) ? Boolean.TRUE : friendly.get();
    }
}
