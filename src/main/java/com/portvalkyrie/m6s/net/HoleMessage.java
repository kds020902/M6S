package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.WallHoles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> clients: wall cells broken out (siege/WallHoles), so the barricade prompt knows a hole from a doorway. reset: the whole set. */
public record HoleMessage(boolean reset, long[] cells, long[] wood, long[] removed) {
    public static void encode(HoleMessage m, FriendlyByteBuf b) {
        b.writeBoolean(m.reset);
        b.writeLongArray(m.cells);
        b.writeLongArray(m.wood);
        b.writeLongArray(m.removed);
    }

    public static HoleMessage decode(FriendlyByteBuf b) {
        return new HoleMessage(b.readBoolean(), b.readLongArray(), b.readLongArray(), b.readLongArray());
    }

    public static void handle(HoleMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> WallHoles.clientUpdate(m.reset, m.cells, m.wood, m.removed)));
        ctx.get().setPacketHandled(true);
    }
}
