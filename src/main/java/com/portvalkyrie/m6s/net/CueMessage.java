package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.SoundCues;
import com.portvalkyrie.m6s.siege.Cues;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> everyone who can see the player: their gadget install (a charge held on a wall) began, was cancelled or
 * went through. `attempt` names that one install, so a late cancel can only ever stop its own sounds
 * (client/SoundCues). x y z: where it sounds from (the block held on).
 */
public record CueMessage(int entityId, int attempt, int action, int set, double x, double y, double z) {
    public static final int START = 0, CANCEL = 1, DONE = 2;

    public static CueMessage start(int entityId, int attempt, Cues set, double x, double y, double z) {
        return new CueMessage(entityId, attempt, START, set.ordinal(), x, y, z);
    }

    public static CueMessage stop(int entityId, int attempt, boolean cancelled) {
        return new CueMessage(entityId, attempt, cancelled ? CANCEL : DONE, 0, 0, 0, 0);
    }

    public static void encode(CueMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.entityId);
        b.writeVarInt(m.attempt);
        b.writeByte(m.action);
        if (m.action == START) {
            b.writeByte(m.set);
            b.writeDouble(m.x);
            b.writeDouble(m.y);
            b.writeDouble(m.z);
        }
    }

    public static CueMessage decode(FriendlyByteBuf b) {
        int id = b.readVarInt(), attempt = b.readVarInt(), action = b.readByte();
        return action == START ? new CueMessage(id, attempt, action, b.readByte(), b.readDouble(), b.readDouble(), b.readDouble())
                : new CueMessage(id, attempt, action, 0, 0, 0, 0);
    }

    public static void handle(CueMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
            Cues[] sets = Cues.values();
            if (m.action == START) {
                if (m.set >= 0 && m.set < sets.length) {
                    if (sets[m.set].cues.length > 0) {     // a control cue (no sound) only moves hands below
                        SoundCues.start(m.entityId, m.attempt, sets[m.set], m.x, m.y, m.z);
                    }
                    if (sets[m.set] == Cues.MIRROR_SET) {     // where a Black Mirror's put-in sounds from also says where it goes (BlackMirror.cuePoint)
                        com.portvalkyrie.m6s.client.MirrorClient.cue(m.entityId, m.x, m.y, m.z);
                    } else if (sets[m.set] == Cues.MIRROR_EJECT) {     // a canister worked by hand: the point is its valve
                        com.portvalkyrie.m6s.client.MirrorClient.ejectStart(m.entityId, m.attempt, m.x, m.y, m.z);
                    }
                }
            } else if (m.action == CANCEL) {
                SoundCues.cancel(m.entityId, m.attempt);
                com.portvalkyrie.m6s.client.MirrorClient.ejectStop(m.entityId, m.attempt, true);
            } else {
                SoundCues.done(m.entityId, m.attempt);
                com.portvalkyrie.m6s.client.MirrorClient.ejectStop(m.entityId, m.attempt, false);
            }
        }));
        ctx.get().setPacketHandled(true);
    }
}
