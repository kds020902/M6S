package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.CueMessage;
import com.portvalkyrie.m6s.net.KitMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Kona station's pick-up and what its item carries (the station itself: {@link KonaEntity}). Its owner (or a
 * creative player) holds the interact key on it, or sneaks and holds right click, for {@link #PICK} ticks on the shared
 * gauge, with its PickUp clip (Cues.KONA_PICK). While that hold runs the station treats nobody. When it is done the
 * station is removed and its item handed back in the same call, once, with what was left of its cooldown in the item's
 * tag ({@link #COOLDOWN_TAG}, ticks, standing still while it is carried), so setting it down again starts from there.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Kona {
    public static final int PICK = 20;
    public static final String COOLDOWN_TAG = "KonaCooldown";
    private static final double REACH = 4;
    private static final Map<UUID, HoldJob<KonaEntity>> PICKING = new HashMap<>();
    private static final Map<UUID, Integer> CUE = new HashMap<>();
    /** every station in a server level (joined, not yet left) */
    private static final Set<KonaEntity> LIVE = Collections.newSetFromMap(new IdentityHashMap<>());

    private Kona() {
    }

    /** ticks of cooldown this station item still carries */
    public static int cooldown(ItemStack stack) {
        return stack.hasTag() ? Math.max(0, Math.min(KonaEntity.COOLDOWN, stack.getTag().getInt(COOLDOWN_TAG))) : 0;
    }

    public static boolean busy(Player p) {
        return PICKING.containsKey(p.getUUID());
    }

    /** someone is taking this one up right now */
    static boolean picking(KonaEntity k) {
        for (HoldJob<KonaEntity> j : PICKING.values()) {
            if (j.target == k && !j.over()) {
                return true;
            }
        }
        return false;
    }

    /** key: by the interact key (kept going by it and the look); otherwise by the sneak and the use key's repeat */
    static void pick(KonaEntity kona, ServerPlayer p, boolean key) {
        HoldJob<KonaEntity> j = PICKING.get(p.getUUID());
        if (j != null) {
            if (j.target == kona) {
                j.poke();
            }
            return;
        }
        if (!p.isAlive() || p.isSpectator() || kona.isRemoved()) {
            return;
        }
        if (!p.getAbilities().instabuild && !p.getUUID().equals(kona.owner())) {
            p.displayClientMessage(Component.translatable("message.m6s.kona.not_yours").withStyle(ChatFormatting.GOLD), true);
            return;
        }
        if (picking(kona)) {
            return;                              // one taker at a time: it can only be handed back once
        }
        int attempt = Cues.nextAttempt();
        CUE.put(p.getUUID(), attempt);
        M6SNet.sendAround(p, CueMessage.start(p.getId(), attempt, Cues.KONA_PICK, kona.getX(), kona.getY() + 0.2, kona.getZ()));
        KitMessage.send(p, KitMessage.PICK, kona);
        PICKING.put(p.getUUID(), HoldJob.gauged(p, kona, PICK, "kona_pick")
                .check(h -> {
                    if (kona.isRemoved()) {
                        return HoldJob.End.CANCELLED;          // destroyed under the hands: nothing comes back
                    }
                    boolean on = key ? Interact.held(p) && Interact.looksAt(p, kona.position()) : h.sincePoke() <= 6 && p.isShiftKeyDown();
                    return !on || !p.isAlive() || p.level() != kona.level() || p.position().distanceTo(kona.position()) > REACH
                            ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    if (kona.isRemoved()) {                     // (checked a tick ago; never handed back twice or after it broke)
                        stop(p, kona, true);
                        return;
                    }
                    int left = kona.remaining();
                    stop(p, kona, false);
                    kona.discard();
                    ItemStack item = new ItemStack(Siege.KONA_ITEM.get());
                    if (left > 0) {
                        item.getOrCreateTag().putInt(COOLDOWN_TAG, left);
                    }
                    Placed.giveBack(p, item);
                })
                .ended(e -> {
                    stop(p, kona, true);
                    p.displayClientMessage(Component.translatable("message.m6s.kona.pick_cancelled").withStyle(ChatFormatting.GRAY), true);
                }));
    }

    private static void stop(ServerPlayer p, KonaEntity kona, boolean cancelled) {
        HoldJob<KonaEntity> j = PICKING.remove(p.getUUID());
        if (j == null) {
            return;
        }
        j.closeGauge(cancelled);
        ServerPlayer now = p.server.getPlayerList().getPlayer(p.getUUID());
        Integer attempt = CUE.remove(p.getUUID());
        if (now != null) {
            if (attempt != null) {
                M6SNet.sendAround(now, CueMessage.stop(now.getId(), attempt, cancelled));
            }
            KitMessage.send(now, cancelled ? KitMessage.PICK_CANCEL : KitMessage.PICK_DONE, kona);
        }
    }

    /** a round begins: last round's stations go (their items were the last round's too) */
    public static void roundStart(MinecraftServer server) {
        for (KonaEntity e : new ArrayList<>(LIVE)) {
            e.discard();
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p) {
            HoldJob<KonaEntity> j = PICKING.get(p.getUUID());
            if (j != null) {
                j.tick();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PICKING.remove(event.getEntity().getUUID());
        CUE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof KonaEntity k) {
            LIVE.add(k);
        }
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof KonaEntity k) {
            LIVE.remove(k);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        PICKING.clear();
        CUE.clear();
        LIVE.clear();
    }
}
