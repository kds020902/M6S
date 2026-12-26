package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.HoldGauge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> the player: a hold the server times (the hostage carry and revive, the shield pick-up, the mine arming)
 * on the shared progress gauge (HoldGauge): started (`key` names it, hud.m6s.gauge.&lt;key&gt;, over `ticks`), done, or
 * cancelled.
 */
public record GaugeMessage(int action, String key, int ticks) {
    public static final int START = 0, DONE = 1, CANCEL = 2;

    public static void start(ServerPlayer p, String key, int ticks) {
        M6SNet.sendTo(p, new GaugeMessage(START, key, ticks));
    }

    public static void stop(ServerPlayer p, boolean cancelled) {
        M6SNet.sendTo(p, new GaugeMessage(cancelled ? CANCEL : DONE, "", 0));
    }

    public static void encode(GaugeMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.action);
        b.writeUtf(m.key, 64);
        b.writeVarInt(m.ticks);
    }

    public static GaugeMessage decode(FriendlyByteBuf b) {
        return new GaugeMessage(b.readVarInt(), b.readUtf(64), b.readVarInt());
    }

    public static void handle(GaugeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            if (m.action == START) {
                HoldGauge.timed(m.key, Component.translatable("hud.m6s.gauge." + m.key), m.ticks);
            } else {
                HoldGauge.stop(m.action == CANCEL);
            }
        }));
        ctx.get().setPacketHandled(true);
    }
}
