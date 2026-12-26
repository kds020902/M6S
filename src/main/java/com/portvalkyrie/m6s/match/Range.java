package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.RangeMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The lobby's shooting range, client side too. The datapack tags players on the range "pv_range" (hub/range), but entity
 * tags live on the server only, and TACZ asks GunShootEvent on the client first: the client must know as well, or it
 * refuses every shot on the range (the user, 2026-11-12: "사격장 좌클 안됨"). The server tells each player when their
 * state changes, and again on login and on every change of dimension.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Range {
    /** the client's own state, as the server last said (false until told) */
    public static volatile boolean clientIn;
    private static final Map<UUID, Boolean> SENT = new HashMap<>();

    private Range() {
    }

    public static boolean in(ServerPlayer p) {
        return p.getTags().contains(com.portvalkyrie.m6s.siege.SiegeEvents.RANGE_TAG);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        boolean now = in(p);
        Boolean was = SENT.get(p.getUUID());
        if (was == null || was != now) {
            send(p, now);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p, in(p));
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p, in(p));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }

    private static void send(ServerPlayer p, boolean in) {
        SENT.put(p.getUUID(), in);
        M6SNet.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new RangeMessage(in));
    }
}
