package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.C4IdleClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> a player who begins to see a hostage mode C4 (siege/C4Compat.onStartTracking): that entity is one. The
 * client plays its standing-by loop there for as long as it has the entity (client/C4IdleClient).
 */
public record C4MarkMessage(int entityId) {
    public static void encode(C4MarkMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.entityId);
    }

    public static C4MarkMessage decode(FriendlyByteBuf b) {
        return new C4MarkMessage(b.readVarInt());
    }

    public static void handle(C4MarkMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> C4IdleClient.mark(m.entityId)));
        ctx.get().setPacketHandled(true);
    }
}
