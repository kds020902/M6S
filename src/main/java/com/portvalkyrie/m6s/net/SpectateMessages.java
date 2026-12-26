package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.SpectateClient;
import com.portvalkyrie.m6s.match.KillCam;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The dead's view (match/KillCam): what they are looking at, and their clicks to change it. */
public final class SpectateMessages {
    private SpectateMessages() {
    }

    /** server -> a dead player: the kill cam, or who they watch (index of total), or nobody, or it is over */
    public record Show(int kind, Component who, ItemStack item, Component label, int ticks, int index, int total) {
        public static final int OFF_KIND = 0, KILLCAM = 1, WATCHING = 2, NOTHING = 3, DRONE = 4, CCTV = 5;
        public static final Show OFF = new Show(OFF_KIND, Component.empty(), ItemStack.EMPTY, Component.empty(), 0, 0, 0);

        public static Show killcam(Component who, ItemStack item, Component label, int ticks) {
            return new Show(KILLCAM, who, item, label, ticks, 0, 0);
        }

        public static Show watching(Component who, boolean drone, int index, int total) {
            return new Show(drone ? DRONE : WATCHING, who, ItemStack.EMPTY, Component.empty(), 0, index, total);
        }

        /** on a security camera, number `index` of the `total` working ones */
        public static Show cctv(int index, int total) {
            return new Show(CCTV, Component.empty(), ItemStack.EMPTY, Component.empty(), 0, index, total);
        }

        public static Show nothing() {
            return new Show(NOTHING, Component.empty(), ItemStack.EMPTY, Component.empty(), 0, 0, 0);
        }

        public static void encode(Show m, FriendlyByteBuf b) {
            b.writeVarInt(m.kind);
            b.writeComponent(m.who);
            b.writeItem(m.item);
            b.writeComponent(m.label);
            b.writeVarInt(m.ticks);
            b.writeVarInt(m.index);
            b.writeVarInt(m.total);
        }

        public static Show decode(FriendlyByteBuf b) {
            return new Show(b.readVarInt(), b.readComponent(), b.readItem(), b.readComponent(), b.readVarInt(), b.readVarInt(), b.readVarInt());
        }

        public static void handle(Show m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> SpectateClient.show(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** dead player -> server: left (1) or right (-1) click */
    public record Step(int dir) {
        public static void encode(Step m, FriendlyByteBuf b) {
            b.writeByte(m.dir);
        }

        public static Step decode(FriendlyByteBuf b) {
            return new Step(b.readByte());
        }

        public static void handle(Step m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> KillCam.step(p, m.dir >= 0 ? 1 : -1));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
