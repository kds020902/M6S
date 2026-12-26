package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.TerminalClient;
import com.portvalkyrie.m6s.match.SiegeLobby;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.function.Supplier;

/** 전술 단말기 화면 (match/SiegeLobby, client/TerminalClient) */
public final class TerminalMessages {
    private TerminalMessages() {
    }

    /** 서버 -> 사람: 단말기에 보일 상태. open이면 화면을 엶. sure: 0 자유 선택, 1 임시 배정, 2 확정 */
    public record State(boolean open, int ctx, int side, int op, int sub, int sub2, int left, int map, int[] votes, int myVote,
                        int ready, int all, boolean isReady, int sure, Map<Integer, String> taken) {
        public static void encode(State m, FriendlyByteBuf b) {
            b.writeBoolean(m.open);
            b.writeVarInt(m.ctx).writeVarInt(m.side).writeVarInt(m.op).writeVarInt(m.sub).writeVarInt(m.sub2).writeVarInt(m.left).writeVarInt(m.map);
            b.writeVarIntArray(m.votes);
            b.writeVarInt(m.myVote).writeVarInt(m.ready).writeVarInt(m.all);
            b.writeBoolean(m.isReady);
            b.writeVarInt(m.sure);
            b.writeMap(m.taken, FriendlyByteBuf::writeVarInt, FriendlyByteBuf::writeUtf);
        }

        public static State decode(FriendlyByteBuf b) {
            return new State(b.readBoolean(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readVarIntArray(3), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readVarInt(),
                    b.readMap(FriendlyByteBuf::readVarInt, FriendlyByteBuf::readUtf));
        }

        public static void handle(State m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> TerminalClient.state(m)));
            ctx.get().setPacketHandled(true);
        }
    }

    /** 사람 -> 서버: 단말기에서 고른 것 (SiegeLobby.DO_*). 서버가 다시 검사함 */
    public record Act(int what, int value) {
        public static void encode(Act m, FriendlyByteBuf b) {
            b.writeByte(m.what);
            b.writeByte(m.value);
        }

        public static Act decode(FriendlyByteBuf b) {
            return new Act(b.readByte(), b.readByte());
        }

        public static void handle(Act m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer p = ctx.get().getSender();
            if (p != null) {
                ctx.get().enqueueWork(() -> SiegeLobby.act(p, m.what, m.value));
            }
            ctx.get().setPacketHandled(true);
        }
    }
}
