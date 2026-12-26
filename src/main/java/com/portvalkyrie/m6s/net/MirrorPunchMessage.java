package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.siege.Melee;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * client -> server (2026-11-17): the player left-clicked cell `pos` of a Black Mirror and its client may not send the
 * left click itself (adventure mode, the held item has no CanDestroy for it: client/MirrorPunchClient). The server takes
 * it as a punch (Melee.punch: the cell must be a mirror's, within reach; its own ray from the eyes decides where it
 * lands).
 */
public record MirrorPunchMessage(BlockPos pos) {
    public static void encode(MirrorPunchMessage m, FriendlyByteBuf b) {
        b.writeBlockPos(m.pos);
    }

    public static MirrorPunchMessage decode(FriendlyByteBuf b) {
        return new MirrorPunchMessage(b.readBlockPos());
    }

    public static void handle(MirrorPunchMessage m, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer p = ctx.get().getSender();
        if (p != null) {
            ctx.get().enqueueWork(() -> Melee.punch(p, m.pos));
        }
        ctx.get().setPacketHandled(true);
    }
}
