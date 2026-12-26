package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.SledgeClient;
import com.portvalkyrie.m6s.siege.Sledge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The breaching hammer's packets: the attack key with it out (numbered by the client), the swing it starts for
 * everyone who sees it (with that number and the server tick it began at, so the swinger's own, already running
 * swing can be put on the server's clock), and the refusal of a press that started nothing.
 */
public final class SledgeMessages {
    private SledgeMessages() {
    }

    /** client -> server: the attack key pressed with the hammer in the main hand (siege/Sledge decides the rest) */
    public record Swing(int seq) {
        public static void encode(Swing m, FriendlyByteBuf b) {
            b.writeVarInt(m.seq);
        }

        public static Swing decode(FriendlyByteBuf b) {
            return new Swing(b.readVarInt());
        }

        public static void handle(Swing m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Sledge.swing(p, m.seq));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /**
     * server -> the player and everyone tracking them: their swing began at game time `start` (the head lands
     * Sledge.IMPACT ticks after it); seq: the press it answers (the swinger's own count, nothing to anyone else)
     */
    public record Swung(int entity, int seq, long start) {
        public static void encode(Swung m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeVarInt(m.seq);
            b.writeVarLong(m.start);
        }

        public static Swung decode(FriendlyByteBuf b) {
            return new Swung(b.readVarInt(), b.readVarInt(), b.readVarLong());
        }

        public static void handle(Swung m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> SledgeClient.swung(m.entity, m.seq, m.start)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> the player: press `seq` started no swing (their own, already running one is taken back) */
    public record Rejected(int seq) {
        public static void encode(Rejected m, FriendlyByteBuf b) {
            b.writeVarInt(m.seq);
        }

        public static Rejected decode(FriendlyByteBuf b) {
            return new Rejected(b.readVarInt());
        }

        public static void handle(Rejected m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> SledgeClient.rejected(m.seq)));
            ctx.get().setPacketHandled(true);
        }
    }
}
