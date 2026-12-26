package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.LeanClient;
import com.portvalkyrie.m6s.match.Lean;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The lean's packets (match/Lean): the Siege controls switched on or off for a player, their lean keys, who leans which way. */
public final class LeanMessages {
    private LeanMessages() {
    }

    /**
     * server -> the player: they are in the hostage mode (or its tour) now, or out of it: Siege's lean and keys on, or
     * off; and what the interact key may do for them there (the client's prompt; entity tags and scores are not
     * synced): the defenders' things (barricades, prying, their gadgets), handling the hostage
     */
    public record Controls(boolean on, boolean defends, boolean carries) {
        public static void encode(Controls m, FriendlyByteBuf b) {
            b.writeByte((m.on ? 1 : 0) | (m.defends ? 2 : 0) | (m.carries ? 4 : 0));
        }

        public static Controls decode(FriendlyByteBuf b) {
            int k = b.readByte();
            return new Controls((k & 1) != 0, (k & 2) != 0, (k & 4) != 0);
        }

        public static void handle(Controls m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> LeanClient.controls(m.on, m.defends, m.carries)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** player -> server, when it changes: leaning left (-1), right (1), or not (0) */
    public record Ask(int dir) {
        public static void encode(Ask m, FriendlyByteBuf b) {
            b.writeByte(m.dir);
        }

        public static Ask decode(FriendlyByteBuf b) {
            return new Ask(b.readByte());
        }

        public static void handle(Ask m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Lean.ask(p, m.dir));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> the player and everyone tracking them: `entity` leans this way now (to the player: also a refusal) */
    public record Sync(int entity, int dir) {
        public static void encode(Sync m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeByte(m.dir);
        }

        public static Sync decode(FriendlyByteBuf b) {
            return new Sync(b.readVarInt(), b.readByte());
        }

        public static void handle(Sync m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> LeanClient.sync(m.entity, m.dir)));
            ctx.get().setPacketHandled(true);
        }
    }
}
