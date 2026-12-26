package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.match.Footsteps;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 클라이언트 -> 서버: 느리게 걷기(왼쪽 Alt)를 시작했거나 끝냄. 다른 사람에게 들리는 발소리를 줄이는 데만 씀 */
public record SlowWalkMessage(boolean on) {
    public static void encode(SlowWalkMessage m, FriendlyByteBuf b) {
        b.writeBoolean(m.on);
    }

    public static SlowWalkMessage decode(FriendlyByteBuf b) {
        return new SlowWalkMessage(b.readBoolean());
    }

    public static void handle(SlowWalkMessage m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            ctx.get().enqueueWork(() -> Footsteps.slow(p, m.on));
        }
        ctx.get().setPacketHandled(true);
    }
}
