package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.ShieldMessages;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Taking a deployable shield back up, as in R6: hold sneak + right click on it for 1 s (the use key repeats every 4
 * ticks while held, so a gap of more than 6 ticks is a let-go), bent over it, the shared gauge; then it comes up into
 * the hands (SetClient draws that: its plates slide back up into the top one first) and the kit comes back (to the
 * empty hand, else the inventory, else at the feet). Its placer (ShieldOwners), a defender (tag hs_def or hs_tour:
 * Interact.defends) or a creative player may. In the hostage mode the interact key does the same without the sneak
 * (siege/Interact): held, looking at it, for the same second.
 * <p>
 * 2026-11-16, free placement: a pick-up is of one shield by its id (the one the look meets in the cell clicked:
 * ShieldOwners.hit), whatever cells it stands in. Two players on the same shield: the first to finish takes it
 * (ShieldOwners.remove is one server call), the other's hold finds it gone and stops quietly; one kit comes back.
 * Outside the Siege mode (and not creative) it is not started, and one under way stops (match/SiegeMode).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ShieldPickup {
    public static final int TICKS = 20;
    /** each player's pick-up: the shield's id, held while the use key repeats on it */
    private static final Map<UUID, HoldJob<Long>> JOBS = new HashMap<>();

    private ShieldPickup() {
    }

    public static boolean busy(net.minecraft.world.entity.player.Player p) {
        return JOBS.containsKey(p.getUUID());
    }

    /** sneak + right click on it (the use key repeating) */
    static void click(ServerLevel level, ServerPlayer player, BlockPos hit) {
        start(level, player, hit, false);
    }

    /** key: by the interact key, kept going by it and the look instead of the sneak and the use key's repeat */
    static void start(ServerLevel level, ServerPlayer player, BlockPos hit, boolean key) {
        if (!(level.getBlockState(hit).getBlock() instanceof DeployShieldBlock) || !SiegeMode.gadgets(player)) {
            return;
        }
        Vec3 eye = player.getEyePosition();
        DeployShieldBlockEntity.Entry shield = ShieldOwners.hit(level, hit, eye, eye.add(player.getLookAngle().scale(6)));
        if (shield == null) {
            return;                                    // an old shield not migrated yet (next tick)
        }
        long id = shield.id();
        ShieldGeom.Pose pose = shield.pose();
        HoldJob<Long> j = JOBS.get(player.getUUID());
        if (j != null && j.target == id) {
            j.poke();
            return;
        }
        UUID owner = ShieldOwners.of(level).owner(id);
        if (!player.getAbilities().instabuild && !Interact.defends(player) && !player.getUUID().equals(owner)) {
            player.displayClientMessage(Component.translatable("message.m6s.shield.not_yours").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        Vec3 mid = pose.middle();
        HoldJob<Long> job = HoldJob.gauged(player, id, TICKS, "shield_pick")
                .check(h -> {   // the shield gone (taken by another, knocked down): stopped quietly; let go, stood up, walked off, out of the mode: cancelled
                    if (ShieldOwners.of((ServerLevel) player.level()).get(id) == null) {
                        return HoldJob.End.DROPPED;
                    }
                    boolean on = key ? Interact.held(player) && Interact.looksAt(player, mid)
                            : h.sincePoke() <= 6 && player.isShiftKeyDown();
                    return !on || !player.isAlive() || !SiegeMode.gadgets(player) || player.position().distanceTo(mid) > 4
                            ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> take((ServerLevel) player.level(), player, id))
                .ended(e -> stop(player, e == HoldJob.End.CANCELLED));
        JOBS.put(player.getUUID(), job);
        level.playSound(null, BlockPos.containing(mid), SoundEvents.ARMOR_EQUIP_IRON, SoundSource.PLAYERS, 0.8f, 0.8f);
        M6SNet.sendAround(player, new ShieldMessages.Pick(player.getId(), true, id, pose));
    }

    private static void stop(ServerPlayer player, boolean cancelled) {
        HoldJob<Long> j = JOBS.remove(player.getUUID());
        M6SNet.sendAround(player, new ShieldMessages.Pick(player.getId(), false));
        if (j != null) {
            j.closeGauge(cancelled);
        }
        if (cancelled) {
            player.displayClientMessage(Component.translatable("message.m6s.shield.pick_cancelled").withStyle(ChatFormatting.GRAY), true);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel)) {
            return;
        }
        HoldJob<Long> j = JOBS.get(player.getUUID());
        if (j != null) {
            j.tick();
        }
    }

    /** the shield folds away (every cell of it) and the kit comes back, once: only the one whose take finds it there */
    private static void take(ServerLevel level, ServerPlayer player, long id) {
        stop(player, false);
        ShieldOwners.Placed placed = ShieldOwners.of(level).get(id);
        if (placed == null || !ShieldOwners.remove(level, id)) {
            return;                                    // taken a moment ago by someone else: nothing comes back
        }
        ShieldGeom.Pose pose = placed.pose();
        Vec3 mid = pose.middle();
        M6SNet.CHANNEL.send(PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(mid.x, mid.y, mid.z, 48, level.dimension())),
                new ShieldMessages.Fold(id, pose));
        ItemStack kit = new ItemStack(Siege.SHIELD_KIT.get());
        Placed.giveBack(player, kit);
        // the selected set's DeployableShield_PickUp (one of its three), as it leaves the floor
        level.playSound(null, BlockPos.containing(mid), M6S.S17_SHIELD_PICKUP.get(), SoundSource.PLAYERS, 1f, 1f);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        JOBS.remove(event.getEntity().getUUID());
    }
}
