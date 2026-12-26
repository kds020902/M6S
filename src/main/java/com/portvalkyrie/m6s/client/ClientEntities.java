package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.siege.ChargeEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * The client's charges, drones and jammers, kept as they join and leave its world, so ChargeClient, DroneSound and
 * JamClient read a handful of entities instead of going through every loaded one each tick.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientEntities {
    public static final Set<ChargeEntity> CHARGES = Collections.newSetFromMap(new IdentityHashMap<>());
    public static final Set<DroneEntity> DRONES = Collections.newSetFromMap(new IdentityHashMap<>());
    public static final Set<com.portvalkyrie.m6s.siege.JammerEntity> JAMMERS = Collections.newSetFromMap(new IdentityHashMap<>());

    private ClientEntities() {
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof ChargeEntity c) {
            CHARGES.add(c);
        } else if (event.getEntity() instanceof DroneEntity d) {
            DRONES.add(d);
        } else if (event.getEntity() instanceof com.portvalkyrie.m6s.siege.JammerEntity j) {
            JAMMERS.add(j);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            CHARGES.remove(event.getEntity());
            DRONES.remove(event.getEntity());
            JAMMERS.remove(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            CHARGES.clear();
            DRONES.clear();
            JAMMERS.clear();
        }
    }
}
