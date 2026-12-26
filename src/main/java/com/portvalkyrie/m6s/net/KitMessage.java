package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.KitClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> everyone who can see the player: what they are doing with an armour pack or a Kona station that only the
 * server times (2026-11-16; client/KitClient shows it): a plate being taken from pack `target`, or station `target`
 * being taken up; begun, let go, or done. A station taken up is gone from the world when DONE arrives, so that message
 * carries where it stood and how it was turned (it comes up into the taker's hands from there).
 */
public record KitMessage(int player, int action, int target, double x, double y, double z, float yaw) {
    public static final int TAKE = 0, TAKE_CANCEL = 1, TAKE_DONE = 2, PICK = 3, PICK_CANCEL = 4, PICK_DONE = 5;

    public static void send(ServerPlayer p, int action, Entity target) {
        M6SNet.sendAround(p,
                new KitMessage(p.getId(), action, target.getId(), target.getX(), target.getY(), target.getZ(), target.getYRot()));
    }

    public static void encode(KitMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.player);
        b.writeByte(m.action);
        b.writeVarInt(m.target);
        b.writeDouble(m.x);
        b.writeDouble(m.y);
        b.writeDouble(m.z);
        b.writeFloat(m.yaw);
    }

    public static KitMessage decode(FriendlyByteBuf b) {
        return new KitMessage(b.readVarInt(), b.readByte(), b.readVarInt(), b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat());
    }

    public static void handle(KitMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> KitClient.message(m)));
        ctx.get().setPacketHandled(true);
    }
}
