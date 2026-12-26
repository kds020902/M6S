package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.Interact;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * client -> server: the interact key went down, or came up (siege/Interact decides what it does, from what the player
 * looks at when it goes down, and keeps that going until it comes up)
 */
public record InteractMessage(boolean down) {
    public static void encode(InteractMessage m, FriendlyByteBuf b) {
        b.writeBoolean(m.down);
    }

    public static InteractMessage decode(FriendlyByteBuf b) {
        return new InteractMessage(b.readBoolean());
    }

    public static void handle(InteractMessage m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            ctx.get().enqueueWork(() -> {
                if (m.down) {
                    Interact.press(p);
                } else {
                    Interact.release(p);
                }
            });
        }
        ctx.get().setPacketHandled(true);
    }
}
