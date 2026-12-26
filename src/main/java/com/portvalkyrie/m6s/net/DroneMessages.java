package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.DroneClient;
import com.portvalkyrie.m6s.drone.Drones;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The drone's packets: who watches which drone, the driver's input, the driver's actions. */
public final class DroneMessages {
    private DroneMessages() {
    }

    /** server -> driver: watch and drive drone `id` (number `index` of `total`), or id -1: back to your body */
    public record View(int id, int index, int total) {
        public static void encode(View m, FriendlyByteBuf b) {
            b.writeInt(m.id);
            b.writeVarInt(m.index);
            b.writeVarInt(m.total);
        }

        public static View decode(FriendlyByteBuf b) {
            return new View(b.readInt(), b.readVarInt(), b.readVarInt());
        }

        public static void handle(View m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DroneClient.view(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** driver -> server, every tick while driving: wheels, jump, camera look */
    public record Input(float forward, float strafe, boolean jump, float yaw, float pitch) {
        public static void encode(Input m, FriendlyByteBuf b) {
            b.writeFloat(m.forward);
            b.writeFloat(m.strafe);
            b.writeBoolean(m.jump);
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
        }

        public static Input decode(FriendlyByteBuf b) {
            return new Input(b.readFloat(), b.readFloat(), b.readBoolean(), b.readFloat(), b.readFloat());
        }

        public static void handle(Input m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Drones.input(p, m.forward, m.strafe, m.jump, m.yaw, m.pitch));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /** driver -> server: 0 back to the body, 1 next drone (or reconnect), 2 the scan's left click down, 3 let go */
    public record Action(int action) {
        public static final int BACK = 0;
        public static final int NEXT = 1, ZAP = 4;
        public static final int SCAN = 2;
        public static final int SCAN_OFF = 3;

        public static void encode(Action m, FriendlyByteBuf b) {
            b.writeVarInt(m.action);
        }

        public static Action decode(FriendlyByteBuf b) {
            return new Action(b.readVarInt());
        }

        public static void handle(Action m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Drones.action(p, m.action));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
