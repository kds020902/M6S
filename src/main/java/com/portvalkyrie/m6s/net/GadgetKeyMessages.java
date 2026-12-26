package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.GadgetKeyClient;
import com.portvalkyrie.m6s.siege.GadgetKeys;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The Siege gadget keys (net version 29): the client says a key went down or up, the server (siege/GadgetKeys) decides
 * everything and says what the client is to do with the item it just put in the hand.
 */
public final class GadgetKeyMessages {
    private GadgetKeyMessages() {
    }

    /** client -> server: Siege key `key` (GadgetKeys.UNIQUE, SECONDARY, DRONE, PRIMARY, SIDEARM) went down, or came up */
    public record Key(int key, boolean down) {
        public static void encode(Key m, FriendlyByteBuf b) {
            b.writeVarInt(m.key);
            b.writeBoolean(m.down);
        }

        public static Key decode(FriendlyByteBuf b) {
            return new Key(b.readVarInt(), b.readBoolean());
        }

        public static void handle(Key m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> GadgetKeys.key(p, m.key, m.down));
            }
            ctx.get().setPacketHandled(true);
        }
    }

    /**
     * server -> client, after the slots it changed: for key `key`, the item now in the main hand (`item`, its raw
     * registry id) is to be used this way: GadgetKeys.HOLD (held like the use key while the gadget key is), CLICK
     * (one use now), DRAW (nothing: it is drawn), or NONE (over: nothing on record any more).
     */
    public record State(int key, int mode, int item) {
        public static void encode(State m, FriendlyByteBuf b) {
            b.writeVarInt(m.key);
            b.writeVarInt(m.mode + 1);
            b.writeVarInt(m.item);
        }

        public static State decode(FriendlyByteBuf b) {
            return new State(b.readVarInt(), b.readVarInt() - 1, b.readVarInt());
        }

        public static void handle(State m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> GadgetKeyClient.state(m.key, m.mode, m.item)));
            ctx.get().setPacketHandled(true);
        }
    }
}
