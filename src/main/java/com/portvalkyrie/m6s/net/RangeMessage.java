package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.match.Range;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> one player: whether they are on the lobby's shooting range now (match/Range) */
public record RangeMessage(boolean in) {
    public static void encode(RangeMessage m, FriendlyByteBuf b) {
        b.writeBoolean(m.in);
    }

    public static RangeMessage decode(FriendlyByteBuf b) {
        return new RangeMessage(b.readBoolean());
    }

    public static void handle(RangeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> Range.clientIn = m.in);
        ctx.get().setPacketHandled(true);
    }
}
