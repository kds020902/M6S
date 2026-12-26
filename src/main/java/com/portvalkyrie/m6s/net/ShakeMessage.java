package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.Shake;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** server -> a player near a breach charge going off: shake the camera, `strength` 0..1 */
public record ShakeMessage(float strength) {
    public static void encode(ShakeMessage m, FriendlyByteBuf b) {
        b.writeFloat(m.strength);
    }

    public static ShakeMessage decode(FriendlyByteBuf b) {
        return new ShakeMessage(b.readFloat());
    }

    public static void handle(ShakeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> Shake.start(m.strength)));
        ctx.get().setPacketHandled(true);
    }
}
