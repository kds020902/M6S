package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.client.AshSoundClient;
import com.portvalkyrie.m6s.siege.AshRounds;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The gun pack's own shot and reload sounds of a MARKED Ash launcher (siege/AshRounds.marked: the stack in the hand of
 * the one the sound is for), on the holder's own client, where TACZ 1.2.0 plays them: client/gameplay/LocalPlayerShoot
 * calls SoundPlayManager.playShootSound (playSilenceSound with a silencer on) once a shot, after its own tests and the
 * client's GunShootEvent / GunFireEvent (which AshRounds.onShoot refuses when the server would); LocalPlayerReload
 * calls playReloadSound once a reload. Each looks the clip up by name in the gun's display ("shoot", "silence",
 * "reload_empty" / "reload_tactical") and plays it: those three calls are the whole of it for this gun (its animation
 * has no sound keys, TACZ's scripts play none). For a marked launcher they do nothing; the shot's is replaced, at that
 * same moment, by the round's own clip (client/AshSoundClient.ownShot), and the reload's comes from the server
 * (Cues.ASH_RELOAD). The same gun unmarked, every other gun, and every other sound of the marked one (draw, put away,
 * inspect, dry fire, melee): untouched. What TACZ sends the other players is mixin/AshGunSoundSendMixin's.
 * <p>
 * TACZ's own method names (not obfuscated); not required: without it the pack's sounds play as well, nothing breaks.
 */
@Mixin(value = SoundPlayManager.class, remap = false)
public abstract class AshGunSoundMixin {
    @Inject(method = "playShootSound", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$ashShot(LivingEntity entity, GunDisplayInstance display, GunData data, CallbackInfo ci) {
        if (AshRounds.marked(entity.getMainHandItem())) {
            AshSoundClient.ownShot(entity);
            ci.cancel();
        }
    }

    @Inject(method = "playSilenceSound", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$ashSilencedShot(LivingEntity entity, GunDisplayInstance display, GunData data, CallbackInfo ci) {
        if (AshRounds.marked(entity.getMainHandItem())) {
            AshSoundClient.ownShot(entity);
            ci.cancel();
        }
    }

    @Inject(method = "playReloadSound", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$ashReload(LivingEntity entity, GunDisplayInstance display, boolean empty, CallbackInfo ci) {
        if (AshRounds.marked(entity.getMainHandItem())) {
            ci.cancel();
        }
    }
}
