package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.match.Rounds;
import com.portvalkyrie.m6s.net.CueMessage;
import com.portvalkyrie.m6s.net.KitMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Rook's armour plates (R6), on the server: who may take one from an {@link ArmorPackEntity}, the hold that takes it,
 * and what it gives. The user's rules (2026-11-16):
 * <ul>
 *   <li>a pack holds {@link #PLATES}; whoever puts it down gets theirs as part of that (ArmorPackEntity.place);</li>
 *   <li>one plate a player a round, from any pack; +{@link #BONUS_DISPLAY} maximum health and as much health at once,
 *   on the 100-point scale health is shown on (20 hp = 100, so {@link #BONUS} hp);</li>
 *   <li>the defending side only (tag hs_def, or hs_tour on the map tour); out of a match, and in creative, anyone;</li>
 *   <li>the bonus goes when the round ends and when its wearer dies. Destroying the pack takes nothing back.</li>
 * </ul>
 * The bonus is one attribute modifier with a fixed id ({@link #PLATE_ID}), so a player can never have two, and it is
 * saved with the player: logging out and in again within the round neither loses nor doubles it. {@link #TAKEN} is who
 * has had theirs this round; a player who logs in with the modifier and is not in it (the round ended while they were
 * away, or the server restarted) loses it then.
 * <p>
 * Taking is a hold on the shared gauge ({@link #TAKE} ticks) with the pack's Entry / Interact / Exit clips along it
 * (Cues.PACK_TAKE). Everything is decided here, at the hold's last tick, in one call ({@link #grant}): the plate out of
 * the pack, the player marked and the health given together, so two players finishing in the same tick on the last
 * plate get one plate between them.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ArmorPlates {
    /** plates in a pack when it is put down */
    public static final int PLATES = 5;
    /** what a plate adds, on the 100-point scale, and how many of those points one hp is (vanilla's 20 hp shown as 100) */
    public static final int BONUS_DISPLAY = 30, DISPLAY_PER_HP = 5;
    /** the same in hp: 6 */
    public static final double BONUS = (double) BONUS_DISPLAY / DISPLAY_PER_HP;
    /** the hold, and the ticks of it its three clips begin at (Cues.PACK_TAKE; client/KitAnim lays the motion over them) */
    public static final int TAKE = 60, ENTRY = 0, INTERACT = 22, EXIT = 44;
    private static final double REACH = 3.5;
    public static final UUID PLATE_ID = UUID.fromString("6d367362-7031-4a70-9c61-74655f763031");
    private static final String PLATE_NAME = "m6s.armor_plate";

    /** who has had their plate this round (cleared at each round's start and end, and with the server) */
    private static final Set<UUID> TAKEN = new HashSet<>();
    private static final Map<UUID, HoldJob<ArmorPackEntity>> TAKING = new HashMap<>();
    /** each taker's sound bundle (CueMessage), by its number */
    private static final Map<UUID, Integer> CUE = new HashMap<>();
    /** every pack in a server level (joined, not yet left) */
    private static final Set<ArmorPackEntity> LIVE = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private ArmorPlates() {
    }

    /** wears a plate now (both sides: a player's own attribute modifiers are synced to their client) */
    public static boolean has(Player p) {
        AttributeInstance a = p.getAttribute(Attributes.MAX_HEALTH);
        return a != null && a.getModifier(PLATE_ID) != null;
    }

    /** on the side that may take plates: creative, or not an attacker and either a defender / on the tour or out of a match */
    private static boolean side(ServerPlayer p) {
        if (p.getAbilities().instabuild) {
            return true;
        }
        return !p.getTags().contains("hs_att") && (Interact.defends(p) || !Rounds.live());
    }

    /** why `p` gets no plate from `pack` now (a message key), or null */
    @Nullable
    private static String refusal(ServerPlayer p, ArmorPackEntity pack) {
        if (!side(p)) {
            return "message.m6s.plate.defenders_only";
        }
        if (has(p) || Rounds.live() && TAKEN.contains(p.getUUID())) {
            return "message.m6s.plate.already";
        }
        return pack.isRemoved() || pack.plates() <= 0 ? "message.m6s.plate.empty" : null;
    }

    /**
     * The one place a plate changes hands: checked, then the plate out of the pack, the player marked, the maximum up
     * and the health with it, all in this call. False (and nothing changed) when any check fails.
     */
    static boolean grant(ServerPlayer p, ArmorPackEntity pack) {
        if (!p.isAlive() || p.isSpectator() || refusal(p, pack) != null || !pack.takeOne()) {
            return false;
        }
        AttributeInstance a = p.getAttribute(Attributes.MAX_HEALTH);
        if (a == null) {
            return false;
        }
        a.removeModifier(PLATE_ID);                      // (never two: the id is the plate's own)
        a.addPermanentModifier(new AttributeModifier(PLATE_ID, PLATE_NAME, BONUS, AttributeModifier.Operation.ADDITION));
        p.setHealth((float) Math.min(p.getMaxHealth(), p.getHealth() + BONUS));
        TAKEN.add(p.getUUID());
        return true;
    }

    /** the plate comes off: the maximum back down, the health with it if it was above */
    private static void strip(ServerPlayer p) {
        AttributeInstance a = p.getAttribute(Attributes.MAX_HEALTH);
        if (a != null && a.getModifier(PLATE_ID) != null) {
            a.removeModifier(PLATE_ID);
            if (p.isAlive() && p.getHealth() > p.getMaxHealth()) {
                p.setHealth(p.getMaxHealth());
            }
        }
    }

    public static boolean busy(Player p) {
        return TAKING.containsKey(p.getUUID());
    }

    private static void say(ServerPlayer p, String key, ChatFormatting colour) {
        p.displayClientMessage(Component.translatable(key).withStyle(colour), true);
    }

    /**
     * The hold starts (or, by the use key's repeat, goes on). key: by the interact key (kept going by it and the look);
     * otherwise by sneaking and holding right click on the pack.
     */
    public static void take(ArmorPackEntity pack, ServerPlayer p, boolean key) {
        HoldJob<ArmorPackEntity> j = TAKING.get(p.getUUID());
        if (j != null) {
            if (j.target == pack) {
                j.poke();
            }
            return;
        }
        if (!p.isAlive() || p.isSpectator()) {
            return;
        }
        String no = refusal(p, pack);
        if (no != null) {
            say(p, no, ChatFormatting.GOLD);
            return;
        }
        int attempt = Cues.nextAttempt();
        CUE.put(p.getUUID(), attempt);
        M6SNet.sendAround(p, CueMessage.start(p.getId(), attempt, Cues.PACK_TAKE, pack.getX(), pack.getY() + 0.2, pack.getZ()));
        KitMessage.send(p, KitMessage.TAKE, pack);
        TAKING.put(p.getUUID(), HoldJob.gauged(p, pack, TAKE, "plate_take")
                .check(h -> {
                    if (pack.isRemoved()) {
                        return HoldJob.End.CANCELLED;          // shot from under the hand
                    }
                    if (pack.plates() <= 0) {
                        return HoldJob.End.CANCELLED;          // someone else had the last one first
                    }
                    boolean on = key ? Interact.held(p) && Interact.looksAt(p, pack.position()) : h.sincePoke() <= 6 && p.isShiftKeyDown();
                    return !on || !p.isAlive() || p.level() != pack.level() || p.position().distanceTo(pack.position()) > REACH
                            ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    boolean got = grant(p, pack);
                    stop(p, pack, !got);
                    if (!got) {
                        String why = refusal(p, pack);
                        say(p, why != null ? why : "message.m6s.plate.empty", ChatFormatting.GOLD);
                    }
                })
                .ended(e -> {
                    stop(p, pack, true);
                    say(p, pack.isRemoved() || pack.plates() > 0 ? "message.m6s.plate.cancelled" : "message.m6s.plate.empty", ChatFormatting.GRAY);
                }));
    }

    /** the hold is over: the gauge closes, the motion and the clips end (cancelled: cut; done: they ring out) */
    private static void stop(ServerPlayer p, Entity pack, boolean cancelled) {
        HoldJob<ArmorPackEntity> j = TAKING.remove(p.getUUID());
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
            KitMessage.send(now, cancelled ? KitMessage.TAKE_CANCEL : KitMessage.TAKE_DONE, pack);
        }
    }

    // ---------------------------------------------------------------- rounds, deaths, logins

    /** a round begins: nothing of the last one is left (its packs, who had a plate, the bonuses) */
    public static void roundStart(MinecraftServer server) {
        roundEnd(server);
        for (ArmorPackEntity e : new ArrayList<>(LIVE)) {
            e.discard();
        }
    }

    /** a round is over: every bonus goes (a player who is away loses theirs when they log in) */
    public static void roundEnd(MinecraftServer server) {
        TAKEN.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            strip(p);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer p) {
            HoldJob<ArmorPackEntity> j = TAKING.get(p.getUUID());
            if (j != null) {
                j.tick();
            }
        }
    }

    /**
     * Dead: the plate is gone with them (within a live round TAKEN still says they had theirs). Last in line and not
     * for cancelled deaths: PlayerRevive cancels the death of a player it puts down bleeding, and a downed player keeps
     * the plate until they really die.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            strip(p);
        }
    }

    /** a respawned player is a new one without the modifier; this only keeps a kept-attributes respawn from keeping it */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !event.isEndConquered()) {
            strip(p);
        }
    }

    /** back in: the saved modifier stays only if this round still has them down as having taken it */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && has(p) && !TAKEN.contains(p.getUUID())) {
            strip(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            HoldJob<ArmorPackEntity> j = TAKING.get(p.getUUID());
            if (j != null) {
                j.stop(HoldJob.End.DROPPED);
            }
            TAKING.remove(p.getUUID());
            CUE.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof ArmorPackEntity e) {
            LIVE.add(e);
        }
    }

    @SubscribeEvent
    public static void onLeave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof ArmorPackEntity e) {
            LIVE.remove(e);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        TAKEN.clear();
        TAKING.clear();
        CUE.clear();
        LIVE.clear();
    }
}
