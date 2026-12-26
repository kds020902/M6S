package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.Knife;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 클라이언트 -> 서버: 근접 키로 대상(target)을 핫바 slot의 근접 무기로 공격함. 판정은 서버가 다시 함 (Knife.ask) */
public record KnifeMessage(int target, int slot) {
    public static void encode(KnifeMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.target);
        b.writeByte(m.slot);
    }

    public static KnifeMessage decode(FriendlyByteBuf b) {
        return new KnifeMessage(b.readVarInt(), b.readByte());
    }

    public static void handle(KnifeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            ctx.get().enqueueWork(() -> Knife.ask(p, m.target, m.slot));
        }
        ctx.get().setPacketHandled(true);
    }
}
