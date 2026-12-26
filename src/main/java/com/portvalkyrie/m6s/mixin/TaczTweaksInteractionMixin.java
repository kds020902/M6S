package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.BulletFlags;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Constructor;

/**
 * tacz-tweaks decides per block whether a bullet pierces or breaks it (immersive_ballistic tags our blocks as wood,
 * concrete, stone and metal, with "dynamic_damage" breaking). Our blocks follow M6S's rules instead, the whole handler
 * replaced (so it breaks nothing, counts no pierce and adds no damage modifier): wood and barricades let the bullet
 * through (it plays its pierce effects where the bullet went in; M6S does the damage, Breakables.bulletPass), an
 * explosive round goes through nothing of ours (it bursts on what it meets, TACZ's onHitBlock), a Black Mirror's glass
 * stops it and the wood left round the window lets it through (Breakables.tweaksPierce), everything else of ours stops
 * it with a bullet hole.
 */
@Pseudo
@Mixin(targets = "me.muksc.tacztweaks.data.manager.BulletInteractionManager", remap = false)
public abstract class TaczTweaksInteractionMixin {
    private static Constructor<?> m6s$result;

    @Inject(method = "handleBlockInteraction", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$ourBlocks(EntityKineticBullet bullet, BlockHitResult hit, BlockState state, CallbackInfoReturnable<Object> cir) {
        // an Ash round (siege/AshRounds) stops on whatever block it meets and breaks nothing by tacz-tweaks' rules
        Boolean pierce = com.portvalkyrie.m6s.siege.AshRounds.isAsh(bullet) ? Boolean.FALSE
                : Breakables.tweaksPierce(bullet.level(), hit, state, BulletFlags.explosive(bullet));
        if (com.portvalkyrie.m6s.siege.GrenadeDebug.on() && com.portvalkyrie.m6s.siege.GrenadeDebug.watched(bullet, BulletFlags.explosive(bullet))) {
            com.portvalkyrie.m6s.siege.GrenadeDebug.row(bullet.level(), "tweaks", "by=" + com.portvalkyrie.m6s.siege.GrenadeDebug.who(bullet)
                    + " block=" + com.portvalkyrie.m6s.siege.GrenadeDebug.block(state) + " pos=" + hit.getBlockPos().toShortString()
                    + " handleBlockInteraction -> " + (pierce == null ? "not ours: tacz-tweaks' own rules" : "pierce=" + pierce));
        }
        if (pierce == null) {
            return;
        }
        try {
            if (m6s$result == null) {
                m6s$result = Class.forName("me.muksc.tacztweaks.data.manager.BulletInteractionManager$InteractionResult")
                        .getConstructor(boolean.class, boolean.class);
            }
            cir.setReturnValue(m6s$result.newInstance(pierce, false));   // (pierce, broke)
        } catch (ReflectiveOperationException ignored) {
            // leave it to tacz-tweaks; the BreakEvent veto still keeps our blocks standing
        }
    }
}
