package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.match.SiegeMode;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * server -> those who see a player (2026-11-16, match/SiegeMode): that player is in the Siege mode now, or out of it, so
 * their low crouch (size, eye height, pose: match/LowCrouch) is the same on every screen as on the server. The player
 * themselves is told by LeanMessages.Controls.
 */
public record ModeMessage(int entity, boolean on) {
    public static void encode(ModeMessage m, FriendlyByteBuf b) {
        b.writeVarInt(m.entity);
        b.writeBoolean(m.on);
    }

    public static ModeMessage decode(FriendlyByteBuf b) {
        return new ModeMessage(b.readVarInt(), b.readBoolean());
    }

    public static void handle(ModeMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> Client.apply(m)));
        ctx.get().setPacketHandled(true);
    }

    private static final class Client {
        static void apply(ModeMessage m) {
            SiegeMode.clientOther(m.entity, m.on);
            Minecraft mc = Minecraft.getInstance();
            Entity e = mc.level == null ? null : mc.level.getEntity(m.entity);
            if (e != null) {
                e.refreshDimensions();
            }
        }
    }
}
