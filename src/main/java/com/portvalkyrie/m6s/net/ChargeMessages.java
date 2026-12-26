package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.ChargeEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The breach charges' detonator (R6). */
public final class ChargeMessages {
    private ChargeMessages() {
    }

    /** player -> server: a fresh press of the detonator in the main hand, for charges of `kind` (one per press) */
    public record Detonate(int kind) {
        public static void encode(Detonate m, FriendlyByteBuf b) {
            b.writeVarInt(m.kind);
        }

        public static Detonate decode(FriendlyByteBuf b) {
            return new Detonate(b.readVarInt());
        }

        public static void handle(Detonate m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null && m.kind >= 0 && m.kind < ChargeEntity.Kind.values().length) {
                ctx.get().enqueueWork(() -> ChargeEntity.detonateNext(p, ChargeEntity.Kind.values()[m.kind]));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
