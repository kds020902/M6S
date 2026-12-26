package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Rounds;
import com.portvalkyrie.m6s.net.AbilityMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Finka's Adrenal Surge (R6, attackers; 2026-11-16), on the server. The item ({@link AdrenalSurgeItem}) is pressed
 * once (right click, no hold, no placed device) and this decides everything:
 * <ul>
 *   <li>who: in a match (the hostage mode running, the presser tagged hs_in and not creative) only an attacker (hs_att)
 *   may press, and every living attacker of that match in the same dimension gets it, the presser too, at any distance:
 *   not the defenders, the hostage, spectators or the dead (hs_dead), the lobby, another dimension, nor a downed
 *   (bleeding) attacker, who is not got up either. Out of a match, or in creative: the presser alone (to try it);</li>
 *   <li>how often: {@link #USES} a round a player, counted here by player and round (the item holds no count: dropping
 *   it, picking up another, logging out and in gives nothing back). Out of a match or in creative: no count;</li>
 *   <li>what: {@link #BONUS_DISPLAY} temporary health on the 100-point scale health is shown on
 *   (ArmorPlates.DISPLAY_PER_HP of those to one hp: {@link #BONUS} hp) as absorption, for {@link #DURATION} ticks. It
 *   never stacks on itself: a second surge on someone already under one replaces it (the extra health back to its full
 *   amount, the time from the start again). When it ends only what is left of its own amount is taken away (damage eats
 *   absorption first). Nothing else changes: no maximum health (Rook's +30 is a maximum health modifier of ArmorPlates and is not touched),
 *   no speed, recoil or damage;</li>
 *   <li>when not: a press while the presser is under a surge or within {@link #COOLDOWN} ticks of their last one is
 *   refused, with a short red message, and costs nothing;</li>
 *   <li>jammed (2026-11-26, the item's tag m6s:electronic, siege/Jammer): a presser standing in an enemy signal
 *   disruptor's field is refused (nothing counted); a teammate standing in one does not receive that surge.</li>
 * </ul>
 * It ends at its time, on death, with the round (its start and its end), on logging out and on a change of dimension.
 * What is left of the extra health is kept with the player's own data ({@link #KEY}) so that a log-in that finds an
 * old one (the server stopped meanwhile) takes it away.
 * <p>
 * Sound (the selected set's three clips; nothing stands in for anything): Start once at the presser when the server
 * accepts the press; Loop_Intro then Loop_Main on each player it is given to, one of each, begun and stopped on every
 * client by {@link AbilityMessages.Surge} (client/AbilityClient). The set's Stop event is that stop, not a clip.
 * <p>
 * There is no arm or press animation: the supplied Finka data has no device of its own to press, and pressing empty air
 * is not a finished motion. The presser's HUD flashes instead (client/AbilityClient).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AdrenalSurge {
    /** uses a round a player (in a match) */
    public static final int USES = 3;
    /** how long it lasts and how long after a press the presser has to wait, in ticks */
    public static final int DURATION = 10 * 20, COOLDOWN = 18 * 20;
    /** the extra health on the 100-point scale, and the same in hp (4) */
    public static final int BONUS_DISPLAY = 20;
    public static final float BONUS = (float) BONUS_DISPLAY / ArmorPlates.DISPLAY_PER_HP;
    /** what is left of a surge's extra health, kept in the player's own data */
    private static final String KEY = "m6s_surge";

    /** a surge on one player: when it ends (server ticks) and how much of its extra health it gave */
    private record Buff(long until, float granted) {
    }

    private static final Map<UUID, Buff> ACTIVE = new HashMap<>();
    /** uses this round, by presser (cleared with the round) */
    private static final Map<UUID, Integer> USED = new HashMap<>();
    /** server tick at which each presser may press again */
    private static final Map<UUID, Long> READY = new HashMap<>();

    /** the client's own numbers, as the server last said (AbilityMessages.Status): uses left (-1 no count) */
    public static volatile int clientUses = USES;

    private AdrenalSurge() {
    }

    /** the presser is in a match for this: the mode running, them in it, not creative */
    static boolean inMatch(ServerPlayer p) {
        return Rounds.live() && p.getTags().contains("hs_in") && !p.getAbilities().instabuild;
    }

    private static long now(MinecraftServer server) {
        return server.getTickCount();
    }

    /** uses left this round (-1: not counted) */
    public static int usesLeft(ServerPlayer p) {
        return inMatch(p) ? Math.max(0, USES - USED.getOrDefault(p.getUUID(), 0)) : -1;
    }

    /** ticks until the presser may press again (0: now) */
    public static int cooldown(ServerPlayer p) {
        Long r = READY.get(p.getUUID());
        return r == null ? 0 : (int) Math.max(0, r - now(p.server));
    }

    private static void refuse(ServerPlayer p, Component why) {
        p.displayClientMessage(why.copy().withStyle(ChatFormatting.RED), true);
    }

    /** the press (AdrenalSurgeItem.use, server side): checked, then given to everyone it is for, once */
    public static void press(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || Rappel.isBleeding(p)) {
            return;
        }
        boolean match = inMatch(p);
        if (match && !p.getTags().contains("hs_att")) {
            refuse(p, Component.translatable("message.m6s.surge.attackers_only"));
            return;
        }
        if (ACTIVE.containsKey(p.getUUID())) {
            refuse(p, Component.translatable("message.m6s.surge.active"));
            return;
        }
        int wait = cooldown(p);
        if (wait > 0) {
            refuse(p, Component.translatable("message.m6s.surge.cooldown", (wait + 19) / 20));
            return;
        }
        if (match && usesLeft(p) <= 0) {
            refuse(p, Component.translatable("message.m6s.surge.no_uses"));
            return;
        }
        // the signal disruptor (2026-11-26; Jammer.blocks, the one test, by the item's tag m6s:electronic): the presser
        // in an enemy field cannot start it (refused: no use counted, no wait begun)...
        ItemStack device = new ItemStack(Siege.ADRENAL_SURGE.get());
        if (Jammer.refuseUse(p, device)) {
            return;
        }
        if (match) {
            USED.merge(p.getUUID(), 1, Integer::sum);
        }
        READY.put(p.getUUID(), now(p.server) + COOLDOWN);
        List<ServerPlayer> to = new ArrayList<>(match ? team(p) : List.of(p));
        // ...and a teammate standing in one does not receive it (they are told, once, in red; the others get it)
        to.removeIf(t -> {
            if (t == p || !Jammer.blocksUse(t, device)) {
                return false;
            }
            t.sendSystemMessage(Component.translatable("message.m6s.jam.surge_missed").withStyle(ChatFormatting.RED));
            return true;
        });
        for (ServerPlayer t : to) {
            give(t);
        }
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), M6S.S17_ADRENAL_START.get(), SoundSource.PLAYERS, 1f, 1f);
        status(p, to.size());
    }

    /** every attacker of the presser's match who can take it: alive, playing, not downed, in the presser's dimension */
    private static List<ServerPlayer> team(ServerPlayer p) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer t : p.server.getPlayerList().getPlayers()) {
            if (t.level() == p.level() && t.isAlive() && !t.isSpectator() && t.getTags().contains("hs_in") && t.getTags().contains("hs_att")
                    && !t.getTags().contains("hs_dead") && !Rappel.isBleeding(t)) {
                out.add(t);
            }
        }
        if (!out.contains(p)) {
            out.add(p);
        }
        return out;
    }

    /** a surge on `t`: one, never two (one already there is taken off first) */
    private static void give(ServerPlayer t) {
        take(t);
        t.setAbsorptionAmount(t.getAbsorptionAmount() + BONUS);
        ACTIVE.put(t.getUUID(), new Buff(now(t.server) + DURATION, BONUS));
        t.getPersistentData().putFloat(KEY, BONUS);
        M6SNet.sendAround(t, new AbilityMessages.Surge(t.getId(), DURATION));
    }

    /** what is left of a surge's extra health comes off (never more than it gave), if it has one; its sounds stop */
    private static void end(ServerPlayer t) {
        if (ACTIVE.containsKey(t.getUUID())) {
            take(t);
            M6SNet.sendAround(t, new AbilityMessages.Surge(t.getId(), 0));
        }
    }

    private static void take(ServerPlayer t) {
        Buff b = ACTIVE.remove(t.getUUID());
        CompoundTag d = t.getPersistentData();
        float granted = b != null ? b.granted : d.contains(KEY) ? d.getFloat(KEY) : 0;
        d.remove(KEY);
        if (granted > 0) {
            t.setAbsorptionAmount(Math.max(0, t.getAbsorptionAmount() - granted));
        }
    }

    /** the presser's numbers to their client (flash: how many it was given to, -1 none) */
    public static void status(ServerPlayer p, int flash) {
        AbilityMessages.Status.send(p, flash);
    }

    // ---------------------------------------------------------------- time, rounds, deaths, logins

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        long t = now(server);
        for (Map.Entry<UUID, Buff> e : new ArrayList<>(ACTIVE.entrySet())) {
            if (t < e.getValue().until) {
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) {
                end(p);
            } else {
                ACTIVE.remove(e.getKey());
            }
        }
    }

    /** a round begins or ends: every surge stops, the uses and the waits start again */
    public static void roundReset(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            end(p);
        }
        ACTIVE.clear();
        USED.clear();
        READY.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            status(p, -1);
        }
    }

    /** really dead (not PlayerRevive's bleeding, which cancels the death): the surge goes */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            end(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            end(p);
        }
    }

    /** back in: an old surge's extra health still saved with them (the server stopped while it ran) comes off */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            if (!ACTIVE.containsKey(p.getUUID()) && p.getPersistentData().contains(KEY)) {
                take(p);
            }
            status(p, -1);
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            end(p);
            status(p, -1);
        }
    }

    /** someone starts seeing a player under a surge: their client starts its sound where it is now */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && event.getTarget() instanceof ServerPlayer t) {
            Buff b = ACTIVE.get(t.getUUID());
            if (b != null) {
                M6SNet.sendTo(viewer, new AbilityMessages.Surge(t.getId(), (int) Math.max(1, b.until - now(t.server))));
            }
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
        USED.clear();
        READY.clear();
    }
}
