package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.PryMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * R6: a defender takes their own side's barricade down. No item: in front of it on the room side, holding the rappel
 * key (Tab; RappelClient lets the place decide which) runs the shared gauge for 1 s with a crowbar out (PryClient,
 * the user's R6 screenshots): reached up and hooked over the barricade's top by HOOK (0.45 s), one hard yank down,
 * and at BREAK (0.75 s) the whole of it bursts off (Breakables.rip: every board in pieces, the straps stay), then
 * the arms come back down. Letting go, looking or walking away before the break cancels, as every hold.
 * Defenders are the tag hs_def (or creative); on the map tour (tag hs_tour) anyone may (the user).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BarricadePry {
    public static final int TICKS = 20;
    /** the crowbar hooked over the top (its clank on the boards), and the yank's break */
    public static final int HOOK = 9, BREAK = 15;
    private static final double REACH = 2.2;
    private static final Map<UUID, HoldJob<BlockPos>> JOBS = new HashMap<>();

    private BarricadePry() {
    }

    public static boolean busy(Player p) {
        return JOBS.containsKey(p.getUUID());
    }

    /** the barricade cell the player can pry at: looked at within reach, its boards still up, the player on its room side */
    public static BlockPos target(BlockGetter level, Player p) {
        Vec3 eye = p.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(REACH)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockState s = level.getBlockState(hit.getBlockPos());
        if (!BarricadeBlock.standing(s)) {
            return null;
        }
        Direction f = s.getValue(BarricadeBlock.FACING);
        Vec3 n = new Vec3(f.getStepX(), 0, f.getStepZ());
        return p.position().subtract(BarricadeBlock.plane(s, hit.getBlockPos())).dot(n) < 0 ? hit.getBlockPos() : null;
    }

    /** the rappel key pressed at a barricade */
    public static void start(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level) || busy(p) || Deploys.busy(p) || p.isPassenger() || p.isSpectator() || !p.isAlive()
                || p.isUsingItem()) {
            return;
        }
        BlockPos cell = target(level, p);
        if (cell == null) {
            return;
        }
        if (!p.getAbilities().instabuild && !p.getTags().contains("hs_def") && !p.getTags().contains("hs_tour")) {
            p.displayClientMessage(Component.translatable("message.m6s.barricade.defenders_only").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        Vec3 c = Vec3.atCenterOf(cell);
        Direction toward = level.getBlockState(cell).getValue(BarricadeBlock.FACING).getOpposite();
        HoldJob<BlockPos> job = HoldJob.gauged(p, cell, TICKS, "barricade_pry")
                .check(h -> {          // gone some other way: stopped quietly; walked or looked away: cancelled
                    if (h.done() >= BREAK) {
                        return p.isAlive() ? null : HoldJob.End.DROPPED;    // it is down: the arms just come back
                    }
                    if (!BarricadeBlock.standing(level.getBlockState(cell))) {
                        return HoldJob.End.DROPPED;
                    }
                    Vec3 to = c.subtract(p.getEyePosition()).normalize();
                    return !p.isAlive() || p.level() != level || p.isPassenger() || p.position().distanceTo(c) > REACH + 1.3
                            || p.getLookAngle().dot(to) < 0.45 ? HoldJob.End.CANCELLED : null;
                })
                .at(done -> {
                    if (done == HOOK) {
                        level.playSound(null, cell, M6S.BARRICADE_HIT.get(), SoundSource.PLAYERS, 0.7f, 1.1f);
                    } else if (done == BREAK && BarricadeBlock.standing(level.getBlockState(cell))) {
                        Breakables.rip(level, cell, toward);    // m6s:barricade_break, the boards in pieces (the straps stay)
                    }
                })
                .done(() -> {
                    stop(p, false);
                    p.displayClientMessage(Component.translatable("message.m6s.barricade.pried").withStyle(ChatFormatting.GREEN), true);
                })
                .ended(e -> stop(p, e == HoldJob.End.CANCELLED));
        JOBS.put(p.getUUID(), job);
        pose(p, cell);
    }

    /** the rappel key let go (after the break it just finishes) */
    public static void release(ServerPlayer p) {
        HoldJob<BlockPos> j = JOBS.get(p.getUUID());
        if (j != null && j.done() < BREAK) {
            j.stop(HoldJob.End.CANCELLED);
        }
    }

    /** on: the barricade cell it hooks (null: stopped) */
    private static void pose(ServerPlayer p, BlockPos cell) {
        M6SNet.sendAround(p, new PryMessage(p.getId(), cell != null,
                cell == null ? BlockPos.ZERO : cell));
    }

    private static void stop(ServerPlayer p, boolean cancelled) {
        HoldJob<BlockPos> j = JOBS.remove(p.getUUID());
        pose(p, null);
        if (j != null) {
            j.closeGauge(cancelled);
        }
        if (cancelled) {
            p.displayClientMessage(Component.translatable("message.m6s.barricade.pry_cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        HoldJob<BlockPos> j = JOBS.get(p.getUUID());
        if (j != null) {
            j.tick();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        JOBS.remove(event.getEntity().getUUID());
    }
}
