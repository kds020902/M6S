package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.DeployClient;
import com.portvalkyrie.m6s.siege.Deploys;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;

import java.util.function.Supplier;

/**
 * A player started putting up a barricade or a reinforcement over these cells (kind non-null, duration > 0), or
 * stopped (kind null; duration -1 when cancelled, 0 when it went up). dir: the way a barricade's boards run (east =
 * x, south = z) or the reinforcement's defenders' side (up for a floor). attempt: the server's number for this one
 * deploy, the same in its start and its stop, so a stop can only end the sounds of the deploy it belongs to.
 */
public record DeployMessage(int entityId, int attempt, Deploys.Kind kind, List<BlockPos> cells, Direction dir, int duration) {
    public static DeployMessage stop(int entityId, int attempt, boolean cancelled) {
        return new DeployMessage(entityId, attempt, null, List.of(), Direction.NORTH, cancelled ? -1 : 0);
    }

    public static void encode(DeployMessage m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.entityId);
        buf.writeVarInt(m.attempt);
        buf.writeVarInt(m.kind == null ? -1 : m.kind.ordinal());
        buf.writeVarInt(m.cells.size());
        for (BlockPos p : m.cells) {
            buf.writeBlockPos(p);
        }
        buf.writeEnum(m.dir);
        buf.writeVarInt(m.duration);
    }

    public static DeployMessage decode(FriendlyByteBuf buf) {
        int id = buf.readVarInt();
        int attempt = buf.readVarInt();
        int k = buf.readVarInt();
        int n = Math.min(64, buf.readVarInt());
        List<BlockPos> cells = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            cells.add(buf.readBlockPos());
        }
        Direction dir = buf.readEnum(Direction.class);
        int duration = buf.readVarInt();
        Deploys.Kind[] kinds = Deploys.Kind.values();
        return new DeployMessage(id, attempt, k >= 0 && k < kinds.length ? kinds[k] : null, cells, dir, duration);
    }

    public static void handle(DeployMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DeployClient.handle(m)));
        ctx.get().setPacketHandled(true);
    }
}
