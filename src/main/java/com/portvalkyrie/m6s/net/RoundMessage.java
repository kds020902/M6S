package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.client.RoundClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * server -> the hostage mode's players, twice a second: the round for the HUD (match/RoundHud); phase 0: it is over.
 * phase is the datapack's #hs_phase (1 prep, 2 action, 3 round over, 4 match over, {@link #PLAN} the planning phase)
 * except {@link #OVERTIME}, which RoundHud sends for the action phase in overtime (#hs_ot 1: the hostage carried past
 * the clock). stock: available shared reinforcements, -1 outside the defending team.
 * bar: the datapack's own hostage boss bar (codmap:hs), the one bar the HUD stands in for and hides; null if there is none.
 */
public record RoundMessage(int phase, int seconds, int round, int redWins, int blueWins, boolean redAttacks, int hostage,
                           int redAlive, int redAll, int blueAlive, int blueAll, UUID bar, int stock) {
    public static final RoundMessage OFF = new RoundMessage(0, 0, 0, 0, 0, true, 0, 0, 0, 0, 0, null, -1);
    /** phase: the planning phase (the datapack's own number, match/Rounds.PLAN); overtime (the HUD's alone) */
    public static final int PLAN = 5, OVERTIME = 6;

    public static void encode(RoundMessage m, FriendlyByteBuf b) {
        for (int v : new int[]{m.phase, m.seconds, m.round, m.redWins, m.blueWins, m.hostage, m.redAlive, m.redAll, m.blueAlive, m.blueAll}) {
            b.writeVarInt(v);
        }
        b.writeVarInt(m.stock);
        b.writeBoolean(m.redAttacks);
        b.writeBoolean(m.bar != null);
        if (m.bar != null) {
            b.writeUUID(m.bar);
        }
    }

    public static RoundMessage decode(FriendlyByteBuf b) {
        int phase = b.readVarInt(), seconds = b.readVarInt(), round = b.readVarInt(), red = b.readVarInt(), blue = b.readVarInt(),
                hostage = b.readVarInt(), ra = b.readVarInt(), rt = b.readVarInt(), ba = b.readVarInt(), bt = b.readVarInt();
        int stock = b.readVarInt();
        boolean redAttacks = b.readBoolean();
        return new RoundMessage(phase, seconds, round, red, blue, redAttacks, hostage, ra, rt, ba, bt, b.readBoolean() ? b.readUUID() : null, stock);
    }

    public static void handle(RoundMessage m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> RoundClient.update(m)));
        ctx.get().setPacketHandled(true);
    }
}
