package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.cctv.Cctv;
import com.portvalkyrie.m6s.client.CctvClient;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The security cameras' packets (cctv/Cctv, client/CctvClient). The keys (next, back, scan) go as the drone's actions
 * (DroneMessages.Action): the server knows which of the two the player is on.
 */
public final class CctvMessages {
    private CctvMessages() {
    }

    /**
     * server -> a watcher: you are on the camera at `pos` (its lens at `eye`, looking yaw / pitch; on a wall facing
     * `base`, or hanging; number `index` of `total` working ones; static for `still` ticks for `reason`, Cctv.DISABLED),
     * or on = false: back to your body.
     */
    public record View(boolean on, BlockPos pos, Vec3 eye, float yaw, float pitch, boolean wall, float base, int index, int total,
                       int still, int reason) {
        public static final View OFF = new View(false, BlockPos.ZERO, Vec3.ZERO, 0, 0, false, 0, 0, 0, 0, 0);

        public static void encode(View m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
            if (!m.on) {
                return;
            }
            b.writeBlockPos(m.pos);
            b.writeDouble(m.eye.x);
            b.writeDouble(m.eye.y);
            b.writeDouble(m.eye.z);
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
            b.writeBoolean(m.wall);
            b.writeFloat(m.base);
            b.writeVarInt(m.index);
            b.writeVarInt(m.total);
            b.writeVarInt(m.still);
            b.writeVarInt(m.reason);
        }

        public static View decode(FriendlyByteBuf b) {
            if (!b.readBoolean()) {
                return OFF;
            }
            return new View(true, b.readBlockPos(), new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readFloat(), b.readFloat(),
                    b.readBoolean(), b.readFloat(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt());
        }

        public static void handle(View m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CctvClient.view(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> a watcher: the camera is yours to turn now (it looks yaw / pitch), or no longer */
    public record Control(boolean control, float yaw, float pitch) {
        public static void encode(Control m, FriendlyByteBuf b) {
            b.writeBoolean(m.control);
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
        }

        public static Control decode(FriendlyByteBuf b) {
            return new Control(b.readBoolean(), b.readFloat(), b.readFloat());
        }

        public static void handle(Control m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CctvClient.control(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> the watchers who don't turn it: where the camera looks now */
    public record Rot(float yaw, float pitch) {
        public static void encode(Rot m, FriendlyByteBuf b) {
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
        }

        public static Rot decode(FriendlyByteBuf b) {
            return new Rot(b.readFloat(), b.readFloat());
        }

        public static void handle(Rot m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CctvClient.rot(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** server -> a watcher: static on the camera you are on for `ticks`, because it broke (Cctv.BROKEN) or was switched off (DISABLED) */
    public record Static(int ticks, int reason) {
        public static void encode(Static m, FriendlyByteBuf b) {
            b.writeVarInt(m.ticks);
            b.writeVarInt(m.reason);
        }

        public static Static decode(FriendlyByteBuf b) {
            return new Static(b.readVarInt(), b.readVarInt());
        }

        public static void handle(Static m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> CctvClient.still(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** the one turning a camera -> server: where they look */
    public record Look(float yaw, float pitch) {
        public static void encode(Look m, FriendlyByteBuf b) {
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
        }

        public static Look decode(FriendlyByteBuf b) {
            return new Look(b.readFloat(), b.readFloat());
        }

        public static void handle(Look m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Cctv.look(p, m.yaw, m.pitch));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
