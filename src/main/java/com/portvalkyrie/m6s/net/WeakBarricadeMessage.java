package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.BarricadeFists;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** 서버 -> 클라이언트: 근접 두 번을 맞아 넘을 수 있는 바리케이드 칸 전체 (siege/BarricadeFists) */
public record WeakBarricadeMessage(long[] cells) {
    public static void encode(WeakBarricadeMessage m, FriendlyByteBuf b) {
        b.writeLongArray(m.cells);
    }

    public static WeakBarricadeMessage decode(FriendlyByteBuf b) {
        return new WeakBarricadeMessage(b.readLongArray());
    }

    public static void handle(WeakBarricadeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> BarricadeFists.client(m.cells)));
        ctx.get().setPacketHandled(true);
    }
}
