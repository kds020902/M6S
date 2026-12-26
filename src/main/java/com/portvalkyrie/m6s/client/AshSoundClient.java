package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * The shooter's own shot of a marked Ash launcher (2026-11-25): the weapon bank's 3-channel shot (event 2630616041,
 * cache 2824345860; no attenuation on any of its mixers: the one the shooter hears), once, where and when TACZ would
 * have played the gun pack's (mixin/AshGunSoundMixin: after the client's own tests and AshRounds' refusal, so never for
 * a shot that is not fired). At the shooter's head, at the clip's own level. Everyone else hears the positional shot
 * the server sends (AshRounds.onShoot), which the shooter is left out of: never both.
 */
public final class AshSoundClient {
    private AshSoundClient() {
    }

    public static void ownShot(LivingEntity shooter) {
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(M6S.S17_ASH_FIRE_OWN.get(), SoundSource.PLAYERS, 1f, 1f,
                SoundInstance.createUnseededRandom(), shooter.getX(), shooter.getEyeY(), shooter.getZ()));
    }
}
