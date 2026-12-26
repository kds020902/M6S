package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.RappelClient;
import com.portvalkyrie.m6s.rappel.Hang;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The rappel's packets: who hangs where (to the rappeller and everyone who sees them) and the rappeller's keys. */
public final class RappelMessages {
    private RappelMessages() {
    }

    /** server -> clients: player `entity` hangs on `hang`, or let go (hang null) */
    public record Sync(int entity, Hang hang) {
        public static void encode(Sync m, FriendlyByteBuf b) {
            b.writeVarInt(m.entity);
            b.writeBoolean(m.hang != null);
            if (m.hang != null) {
                m.hang.write(b);
            }
        }

        public static Sync decode(FriendlyByteBuf b) {
            int id = b.readVarInt();
            return new Sync(id, b.readBoolean() ? Hang.read(b) : null);
        }

        public static void handle(Sync m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RappelClient.sync(m.entity, m.hang)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** player -> server: a rappel key (Rappel.ATTACH, FLIP, RELEASE) */
    public record Action(int action) {
        public static void encode(Action m, FriendlyByteBuf b) {
            b.writeVarInt(m.action);
        }

        public static Action decode(FriendlyByteBuf b) {
            return new Action(b.readVarInt());
        }

        public static void handle(Action m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Rappel.action(p, m.action));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /** rappeller -> server, every tick on the rope: forward/back, strafe, and the jump, sneak and sprint keys */
    public record Input(float forward, float strafe, boolean jump, boolean sneak, boolean sprint) {
        public static void encode(Input m, FriendlyByteBuf b) {
            b.writeFloat(m.forward);
            b.writeFloat(m.strafe);
            b.writeByte((m.jump ? 1 : 0) | (m.sneak ? 2 : 0) | (m.sprint ? 4 : 0));
        }

        public static Input decode(FriendlyByteBuf b) {
            float f = b.readFloat(), s = b.readFloat();
            int k = b.readByte();
            return new Input(f, s, (k & 1) != 0, (k & 2) != 0, (k & 4) != 0);
        }

        public static void handle(Input m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> Rappel.input(p, m));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
