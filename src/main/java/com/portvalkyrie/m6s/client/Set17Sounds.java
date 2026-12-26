package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import com.portvalkyrie.m6s.siege.ClusterGrenadeEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Two sounds of the user's selected set (2026-11-16) that live and die with an entity, so each client plays them on
 * the entity itself: begun once, stopped once when it is gone, never by sound id and never twice for one entity.
 * <ul>
 *   <li>the hard breach burning (ThermiteCharge_Activation): from the moment the charge is set off until it goes
 *   (its Explo, the server's, is played then; in the original that event stops the Activation the same way) or is
 *   removed any other way. A client that first sees the charge part way through its burn hears the clip from its start.</li>
 *   <li>a cluster grenade's fuse (ClusterCharge_Fuse_Lp, one of its variations, a loop): from its launch until it
 *   bursts.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class Set17Sounds {
    /** the hard breaches whose burn has been started, by entity id (kept until the charge is gone: once each) */
    private static final Map<Integer, Follow> BURNING = new HashMap<>();
    /** the cluster charges drilling through steel: the same burn on them, stopped when the drilling ends */
    private static final Map<Integer, Follow> DRILLING = new HashMap<>();

    private Set17Sounds() {
    }

    /** a sound on `entity`, moving with it, stopped when it is removed */
    private static final class Follow extends AbstractTickableSoundInstance {
        private final Entity entity;

        Follow(Entity entity, SoundEvent sound, boolean loop, float volume) {
            super(sound, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.entity = entity;
            this.looping = loop;
            this.delay = 0;
            this.volume = volume;
            x = entity.getX();
            y = entity.getY();
            z = entity.getZ();
        }

        @Override
        public void tick() {
            if (entity.isRemoved()) {
                stop();
                return;
            }
            x = entity.getX();
            y = entity.getY();
            z = entity.getZ();
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof ClusterGrenadeEntity g) {
            Minecraft.getInstance().getSoundManager().play(new Follow(g, M6S.S17_CLUSTER_FUSE.get(), true, 1f));
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            BURNING.clear();     // the sound engine has stopped everything with the world
            DRILLING.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        BURNING.values().removeIf(f -> f.entity.isRemoved());
        DRILLING.values().removeIf(f -> {
            boolean over = f.entity.isRemoved() || ((ChargeEntity) f.entity).state() != ChargeEntity.DRILLING;
            if (over) {
                mc.getSoundManager().stop(f);
            }
            return over;
        });
        for (ChargeEntity c : ClientEntities.CHARGES) {
            if (c.kind() == ChargeEntity.Kind.CLUSTER && c.state() == ChargeEntity.DRILLING && !c.isRemoved() && !DRILLING.containsKey(c.getId())) {
                Follow f = new Follow(c, M6S.S17_HARD_BURN.get(), false, 1.6f);
                DRILLING.put(c.getId(), f);
                mc.getSoundManager().play(f);
            }
            if (c.kind() == ChargeEntity.Kind.HARD && c.state() == ChargeEntity.SET_OFF && !c.isRemoved() && !BURNING.containsKey(c.getId())) {
                Follow f = new Follow(c, M6S.S17_HARD_BURN.get(), false, 1.6f);   // heard as far as the clip it replaces was
                BURNING.put(c.getId(), f);
                mc.getSoundManager().play(f);
            }
        }
    }

    private static void clear() {
        Minecraft mc = Minecraft.getInstance();
        BURNING.values().forEach(mc.getSoundManager()::stop);
        BURNING.clear();
        DRILLING.values().forEach(mc.getSoundManager()::stop);
        DRILLING.clear();
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }
}
