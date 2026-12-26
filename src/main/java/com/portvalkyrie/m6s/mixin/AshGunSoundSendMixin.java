package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.AshRounds;
import com.tacz.guns.sound.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The gun pack's shot of a MARKED Ash launcher, for everyone but the shooter: TACZ 1.2.0's server sends it from
 * ModernKineticGunScriptAPI.shootOnce through this one method (a ServerMessageSound to each player near, who then plays
 * the display's "shoot_3p" or "silence_3p"; tacz-tweaks can make that "shoot" / "silence"). When the shooter is a
 * player holding a marked launcher (siege/AshRounds.marked) and the name is one of those four, nothing is sent: they hear
 * the round's own shot instead (AshRounds.onShoot). Any other sound name, the same gun unmarked, every other gun, and a
 * shooter that is not a player: sent as always. (TACZ sends no reload sound to others: there is nothing to keep off.)
 * <p>
 * TACZ's own method name (not obfuscated); not required: without it the others hear the pack's shot as well.
 */
@Mixin(value = SoundManager.class, remap = false)
public abstract class AshGunSoundSendMixin {
    @Inject(method = "sendSoundToNearby", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$ashShot(LivingEntity entity, int distance, ResourceLocation gunId, ResourceLocation gunDisplayId, String name,
                                    float volume, float pitch, CallbackInfo ci) {
        if (entity instanceof ServerPlayer && (SoundManager.SHOOT_3P_SOUND.equals(name) || SoundManager.SILENCE_3P_SOUND.equals(name)
                || SoundManager.SHOOT_SOUND.equals(name) || SoundManager.SILENCE_SOUND.equals(name)) && AshRounds.marked(entity.getMainHandItem())) {
            ci.cancel();
        }
    }
}
