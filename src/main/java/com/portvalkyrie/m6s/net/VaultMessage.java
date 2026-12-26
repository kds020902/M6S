package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.Vault;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** client -> server: Space up close at a window or a broken-through barricade, vault through it (siege/Vault looks again) */
public record VaultMessage() {
    public static void encode(VaultMessage m, FriendlyByteBuf b) {
    }

    public static VaultMessage decode(FriendlyByteBuf b) {
        return new VaultMessage();
    }

    public static void handle(VaultMessage m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            ctx.get().enqueueWork(() -> Vault.start(p));
        }
        ctx.get().setPacketHandled(true);
    }
}
