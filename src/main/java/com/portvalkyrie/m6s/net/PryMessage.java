package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.PryClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> the player and everyone tracking them: they started prying the barricade at `cell` off (the crowbar
 * hooked over its top, PryClient), or stopped
 */
public record PryMessage(int entity, boolean on, BlockPos cell) {
    public static void encode(PryMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.entity);
        b.writeBoolean(m.on);
        b.writeBlockPos(m.cell);
    }

    public static PryMessage decode(FriendlyByteBuf b) {
        return new PryMessage(b.readVarInt(), b.readBoolean(), b.readBlockPos());
    }

    public static void handle(PryMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> PryClient.pry(m.entity, m.on, m.cell)));
        ctx.get().setPacketHandled(true);
    }
}
