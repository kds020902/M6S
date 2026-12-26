package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.PingClient;
import com.portvalkyrie.m6s.match.Pings;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The team's pings: the key pressed, the marker the team gets, the warning to someone scanned, the round's markers cleared. */
public final class PingMessages {
    private PingMessages() {
    }

    /** player -> server: the ping key */
    public record Ask() {
        public static void encode(Ask m, FriendlyByteBuf b) {
        }

        public static Ask decode(FriendlyByteBuf b) {
            return new Ask();
        }

        public static void handle(Ask m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Pings.ask(p));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /**
     * server -> the team: a marker on entity `id` (-1: on the spot), at `at` (where it was), for `ticks` (0: until the
     * round ends, Clear), Pings.SPOT, ENEMY or GADGET (then `icon` is the gadget's item, drawn with it; empty otherwise)
     */
    public record Mark(int id, Vec3 at, int ticks, int kind, ItemStack icon) {
        public static void encode(Mark m, FriendlyByteBuf b) {
            b.writeInt(m.id);
            b.writeDouble(m.at.x);
            b.writeDouble(m.at.y);
            b.writeDouble(m.at.z);
            b.writeVarInt(m.ticks);
            b.writeVarInt(m.kind);
            b.writeItem(m.icon);
        }

        public static Mark decode(FriendlyByteBuf b) {
            return new Mark(b.readInt(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readVarInt(), b.readVarInt(), b.readItem());
        }

        public static void handle(Mark m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> PingClient.mark(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> a player a drone or a camera has just scanned: the warning on their screen for `ticks` */
    public record Spotted(int ticks) {
        public static void encode(Spotted m, FriendlyByteBuf b) {
            b.writeVarInt(m.ticks);
        }

        public static Spotted decode(FriendlyByteBuf b) {
            return new Spotted(b.readVarInt());
        }

        public static void handle(Spotted m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> PingClient.spotted(m.ticks)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> everyone: the round is over, the markers kept for it go */
    public record Clear() {
        public static void encode(Clear m, FriendlyByteBuf b) {
        }

        public static Clear decode(FriendlyByteBuf b) {
            return new Clear();
        }

        public static void handle(Clear m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> PingClient.clearKept()));
            ctx.get().setPacketHandled(true);
        }
    }
}
