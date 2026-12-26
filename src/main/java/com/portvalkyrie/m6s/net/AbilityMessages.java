package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.AbilityClient;
import com.portvalkyrie.m6s.siege.AdrenalSurge;
import com.portvalkyrie.m6s.siege.AshRounds;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Finka's Adrenal Surge and Ash's rounds (siege/AdrenalSurge, siege/AshRounds), server to client (client/AbilityClient) */
public final class AbilityMessages {
    private AbilityMessages() {
    }

    /**
     * To a player and everyone who sees them: a surge on that entity with `ticks` left (its Loop_Intro then Loop_Main
     * begin if they are not playing yet), or 0: it is over (they stop: the set's Stop event).
     */
    public record Surge(int entity, int ticks) {
        public static void encode(Surge m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeVarInt(m.ticks);
        }

        public static Surge decode(FriendlyByteBuf b) {
            return new Surge(b.readVarInt(), b.readVarInt());
        }

        public static void handle(Surge m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> AbilityClient.surge(m.entity, m.ticks)));
            ctx.get().setPacketHandled(true);
        }
    }

    /**
     * To one player, their own numbers: surge uses left this round (-1 not counted), ticks until they may press again,
     * whether they may fire a marked Ash launcher and its shots left (-1 not counted); flash: their press was just
     * accepted and given to that many (-1: no press).
     */
    public record Status(int surgeUses, int surgeWait, boolean ashAllowed, int ashLeft, int flash) {
        public static void send(ServerPlayer p, int flash) {
            M6SNet.sendTo(p, new Status(AdrenalSurge.usesLeft(p), AdrenalSurge.cooldown(p), AshRounds.allowed(p), AshRounds.left(p), flash));
            AshRounds.sent(p);
        }

        public static void encode(Status m, FriendlyByteBuf b) {
            b.writeVarInt(m.surgeUses + 1);
            b.writeVarInt(m.surgeWait);
            b.writeBoolean(m.ashAllowed);
            b.writeVarInt(m.ashLeft + 1);
            b.writeVarInt(m.flash + 1);
        }

        public static Status decode(FriendlyByteBuf b) {
            return new Status(b.readVarInt() - 1, b.readVarInt(), b.readBoolean(), b.readVarInt() - 1, b.readVarInt() - 1);
        }

        public static void handle(Status m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                AdrenalSurge.clientUses = m.surgeUses;
                AshRounds.clientAllowed = m.ashAllowed;
                AshRounds.clientLeft = m.ashLeft;
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> AbilityClient.status(m.surgeWait, m.flash));
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
