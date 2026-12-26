package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.UUID;

/**
 * The hostage mode's C4 is superbwarfare's (item superbwarfare:c4_bomb, entity superbwarfare:c4; the datapack's
 * hs/kit_sub hands it out tagged {Control:1b,hs_sub:1b}). Only that C4's blast is ours to sound, with the user's clip
 * (M6S.C4_BLAST); the battlefield's C4, every other superbwarfare explosion, its vehicles and its sounds.json are left
 * exactly as they are. Read from the 0.8.9.2 jar with javap:
 * <ul>
 *   <li>C4BombItem.use (m_7203_): the entity is made with its owner set and added to the level, then
 *   superbwarfare:c4_throw plays, then the stack shrinks. So as the entity joins, its thrower still holds the stack
 *   it came from: one tagged hs_sub marks the entity as the hostage mode's ({@link #TAG}, saved with it).</li>
 *   <li>DetonatorItem.use: superbwarfare:c4_detonator_click, then C4Entity.explode() for each of the player's.</li>
 *   <li>C4Entity.explode(): CustomExplosion.Builder.explode(), which ends in ParticleTool.spawnExplosionParticles ->
 *   ParticleTool.playExplosionSounds(type, level, pos): the one place the blast's sounds come from (every
 *   superbwarfare explosion goes through it). CustomExplosion's own GENERIC_EXPLODE is client side only.</li>
 *   <li>superbwarfare:c4_beep and c4_final are the timer bomb's countdown (C4Entity.tick, only when not Control): a
 *   remote C4 never plays them.</li>
 * </ul>
 * So: mixin/C4EntityMixin marks the time a tagged C4 spends in explode(), and mixin/SbwExplosionSoundMixin, at the
 * head of playExplosionSounds, swaps that one call for our one sound. If either mixin does not apply (another
 * superbwarfare version), nothing is marked or nothing is swapped, and the C4 sounds as superbwarfare made it.
 * The throw and the detonator's click stay superbwarfare's: see the hand-over notes.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class C4Compat {
    public static final String TAG = "m6s_hs_c4";
    private static final ResourceLocation C4 = new ResourceLocation("superbwarfare", "c4");
    private static final ResourceLocation C4_BOMB = new ResourceLocation("superbwarfare", "c4_bomb");
    /** the datapack's mark on the hostage mode's sub gadgets (hs/kit_sub) */
    private static final String KIT = "hs_sub";
    /** the tagged C4 inside explode() right now (server thread), or null */
    private static Entity exploding;

    private C4Compat() {
    }

    private static boolean kit(ItemStack stack) {
        return C4_BOMB.equals(ForgeRegistries.ITEMS.getKey(stack.getItem())) && stack.getTag() != null && stack.getTag().getBoolean(KIT);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (event.getLevel().isClientSide() || event.loadedFromDisk() || !(e instanceof OwnableEntity own)
                || !C4.equals(ForgeRegistries.ENTITY_TYPES.getKey(e.getType()))) {
            return;
        }
        UUID id = own.getOwnerUUID();
        Player thrower = id == null ? null : event.getLevel().getPlayerByUUID(id);
        if (thrower != null && (kit(thrower.getMainHandItem()) || kit(thrower.getOffhandItem()))) {
            e.addTag(TAG);
        }
    }

    /**
     * A client begins to see a hostage mode C4 (as it is thrown, as they come near, after a reload: the tag is saved):
     * it is told which entity that is, for the standing-by loop it plays there (client/C4IdleClient). The tag itself
     * is the server's alone.
     */
    @SubscribeEvent
    public static void onStartTracking(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
        Entity e = event.getTarget();
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer viewer && e.getTags().contains(TAG)
                && C4.equals(ForgeRegistries.ENTITY_TYPES.getKey(e.getType()))) {
            com.portvalkyrie.m6s.net.M6SNet.sendTo(viewer, new com.portvalkyrie.m6s.net.C4MarkMessage(e.getId()));
        }
    }

    /** C4Entity.explode() begins (C4EntityMixin) */
    public static void begin(Entity c4) {
        if (!c4.level().isClientSide() && c4.getTags().contains(TAG)) {
            exploding = c4;
        }
    }

    /** C4Entity.explode() returns */
    public static void end(Entity c4) {
        if (exploding == c4) {
            exploding = null;
        }
    }

    /**
     * superbwarfare is about to play an explosion's sounds (SbwExplosionSoundMixin). True: it is our C4's, the user's
     * blast has been played in their place, once, and superbwarfare's are to be skipped.
     */
    public static boolean replaceBlast() {
        Entity c4 = exploding;
        if (c4 == null || !(c4.level() instanceof ServerLevel level)) {
            return false;
        }
        exploding = null;
        level.playSound(null, c4.getX(), c4.getY(), c4.getZ(), M6S.C4_BLAST.get(), SoundSource.BLOCKS, 4f, 1f);
        return true;
    }

    /** never carried into another tick (explode() left by an exception) */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            exploding = null;
        }
    }
}
