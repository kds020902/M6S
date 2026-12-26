package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.ShieldClient;
import com.portvalkyrie.m6s.siege.ShieldGeom;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The deployable shield for clients (2026-11-16, free placement: version 27 of the channel): who is bent over one and
 * which (the pose; the shield's id and place, so its plates can be drawn sliding up), one folding away (by id and
 * place), and the place the server pinned for a set-down that has begun (so every screen draws it going to exactly
 * where the block will stand).
 */
public final class ShieldMessages {
    private ShieldMessages() {
    }

    private static void writePose(FriendlyByteBuf b, ShieldGeom.Pose p) {
        b.writeDouble(p.x());
        b.writeDouble(p.y());
        b.writeDouble(p.z());
        b.writeFloat(p.yaw());
    }

    private static ShieldGeom.Pose readPose(FriendlyByteBuf b) {
        return new ShieldGeom.Pose(b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat());
    }

    /** player `entity` is (or stopped) picking a shield up; shield: its id (0: not a shield, Jammer sends this too) and place */
    public record Pick(int entity, boolean on, long shield, ShieldGeom.Pose pose) {
        public Pick(int entity, boolean on) {
            this(entity, on, 0, null);
        }

        public static void encode(Pick m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeBoolean(m.on);
            b.writeVarLong(m.pose == null ? 0 : m.shield);
            if (m.pose != null && m.shield != 0) {
                writePose(b, m.pose);
            }
        }

        public static Pick decode(FriendlyByteBuf b) {
            int e = b.readVarInt();
            boolean on = b.readBoolean();
            long id = b.readVarLong();
            return new Pick(e, on, id, id != 0 ? readPose(b) : null);
        }

        public static void handle(Pick m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ShieldClient.pick(m.entity, m.on, m.shield, m.pose)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** the shield `id` standing at `pose` folds away: picked up */
    public record Fold(long id, ShieldGeom.Pose pose) {
        public static void encode(Fold m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            writePose(b, m.pose);
        }

        public static Fold decode(FriendlyByteBuf b) {
            return new Fold(b.readVarLong(), readPose(b));
        }

        public static void handle(Fold m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ShieldClient.fold(m.id, m.pose)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** player `entity` began setting a shield down: it will stand at `pose` (the server's, pinned for the whole hold) */
    public record Plan(int entity, ShieldGeom.Pose pose) {
        public static void encode(Plan m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            writePose(b, m.pose);
        }

        public static Plan decode(FriendlyByteBuf b) {
            return new Plan(b.readVarInt(), readPose(b));
        }

        public static void handle(Plan m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ShieldClient.plan(m.entity, m.pose)));
            ctx.get().setPacketHandled(true);
        }
    }
}
