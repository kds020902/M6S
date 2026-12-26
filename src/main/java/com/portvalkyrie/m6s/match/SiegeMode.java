package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.ModeMessage;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * THE one answer to "is Siege (the hostage mode) on for this player" (2026-11-16), for the server and the client alike.
 * Every Siege-only thing asks it: the keys and the profile (client/SiegeKeys, LeanClient), the interact key
 * (siege/Interact), the vault (siege/Vault), the low crouch (match/LowCrouch), the gadgets' use and pick-up
 * (siege/GadgetEvents, GadgetItem, ShieldPickup, Deploys), the ping and the scan (match/Pings, match/Scan via
 * drone/Drones), the help and the hints.
 * <p>
 * The server's truth ({@link #active}): the player is in one of the Siege maps' dimensions ({@link #arena}) AND either on its map
 * tour (tag hs_tour) or in the mode while it runs (tag hs_in, scores #running 1 and #mode 3 or 4: match/Rounds). A
 * tag left on a player who went to another dimension does not count. match/Lean works it out every tick, tells the
 * player when it changes (LeanMessages.Controls, as before) and everyone who sees them ({@link ModeMessage}), and
 * clears what was going on when it goes off ({@link #left}).
 * <p>
 * The client's ({@link #on} on the client): the server's last word for that player AND that player in the hostage
 * dimension (so nothing lingers for a frame after a teleport out). A client setting never makes it true.
 * <p>
 * Kept on purpose, not Siege-only: the barrier pass-through for bullets (the maps' see-through walls), the shooting
 * range's own client flag (match/Range), the gadgets for a creative player outside the mode ({@link #gadgets}: map
 * building and testing), and everything of vanilla's and the other mods' (nothing here cancels another mod's event).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SiegeMode {
    /** 맵마다 차원 하나: 저택, 운하, 별장. 끝의 codmap:hostage는 나누기 전 통합 맵 (보관용) */
    private static final Set<ResourceKey<Level>> MAPS = Set.of(map("siege", "house"), map("siege", "kanal"), map("siege", "chalet"), map("codmap", "hostage"));

    private static ResourceKey<Level> map(String space, String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(space, path));
    }

    /** 시즈 경기 맵인지 */
    public static boolean arena(Level level) {
        return MAPS.contains(level.dimension());
    }

    /** client: the server's word for the local player (LeanMessages.Controls) */
    public static volatile boolean clientOn;
    /** client: the round is in its planning phase, by the round HUD's word (client/RoundClient, RoundMessage.PLAN) */
    public static volatile boolean clientPlanning;
    /** client: the other players the server said are in it (ModeMessage) */
    private static final Set<Integer> CLIENT_OTHERS = ConcurrentHashMap.newKeySet();

    private SiegeMode() {
    }

    /** the server's truth, worked out now (tags, dimension, scores) */
    public static boolean active(Player p) {
        if (!arena(p.level())) {
            return false;
        }
        Set<String> t = p.getTags();
        return t.contains("hs_tour") || t.contains("hs_in") && Rounds.running();
    }

    /**
     * Both sides: Siege is on for `p`. The server: what match/Lean last worked out (every tick, so what the client was
     * told). The client: what the server said, in the hostage dimension.
     */
    public static boolean on(Player p) {
        if (p == null) {
            return false;
        }
        if (!p.level().isClientSide) {
            return Lean.controls(p);
        }
        if (!arena(p.level())) {
            return false;
        }
        return isLocal(p) ? clientOn : CLIENT_OTHERS.contains(p.getId());
    }

    /**
     * the gadgets may be used and taken up: in the mode (not in its planning phase), or by a creative player anywhere
     * (map building, testing)
     */
    public static boolean gadgets(Player p) {
        return p != null && (p.getAbilities().instabuild || on(p) && !planning(p));
    }

    /**
     * Both sides: `p` is held by the round's planning phase (2026-11-26; the datapack's #hs_phase 5, match/Rounds):
     * a player of the mode in the hostage dimension, not creative, not spectating. They choose and buy; nothing of
     * Siege's is used (gadgets, their keys, the interact key's jobs, drones, cameras, the scan), no gun fires, no item
     * is used, nobody is hit (match/Planning), and their own client stands still (client/PlanClient). The key profile,
     * the lean and the weapon keys stay. The server: the scores and the tag. The client: the local player only, by the
     * round HUD's word.
     */
    public static boolean planning(Player p) {
        if (p == null || p.getAbilities().instabuild || p.isSpectator() || !arena(p.level())) {
            return false;
        }
        if (!p.level().isClientSide) {
            return Rounds.planning() && p.getTags().contains("hs_in");
        }
        return isLocal(p) && clientOn && clientPlanning;
    }

    private static boolean isLocal(Player p) {
        return p.isLocalPlayer();
    }

    // ---------------------------------------------------------------- the server's side

    /** match/Lean: it changed for `p`; everyone who sees them is told, the leftovers of the mode go when it went off */
    static void changed(ServerPlayer p, boolean on) {
        M6SNet.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> p), new ModeMessage(p.getId(), on));
        p.refreshDimensions();                      // the low crouch's size comes or goes with it (LowCrouch)
        if (!on) {
            left(p);
        }
    }

    /**
     * Out of the mode (or into another dimension, dead, gone): whatever of Siege was going on for this player stops in
     * one place. The holds (a gadget being set down, a shield or a gadget being taken up, a reinforcement or barricade
     * going up) stop at their next tick by their own checks (they ask {@link #gadgets} or the interact key) and say so;
     * here the rest: the interact key let go, the scan, the rope, a drone or a camera.
     */
    static void left(ServerPlayer p) {
        com.portvalkyrie.m6s.siege.Interact.release(p);
        com.portvalkyrie.m6s.siege.GadgetKeys.abort(p);        // a gadget the keys put in the hand: the weapon back (siege/HandSwap)
        com.portvalkyrie.m6s.match.Scan.release(p);
        if (!p.getAbilities().instabuild && com.portvalkyrie.m6s.rappel.Rappel.of(p) != null) {
            com.portvalkyrie.m6s.rappel.Rappel.detach(p, net.minecraft.world.phys.Vec3.ZERO, false);
        }
        if (com.portvalkyrie.m6s.cctv.Cctv.viewing(p)) {
            com.portvalkyrie.m6s.cctv.Cctv.back(p);
        }
        if (com.portvalkyrie.m6s.drone.Drones.isDroning(p)) {
            com.portvalkyrie.m6s.drone.Drones.stopDriving(p);
        }
    }

    /** someone comes into view: whether they are in it (their low crouch, their pose), on or off (no stale word stays) */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            M6SNet.sendTo(viewer, new ModeMessage(target.getId(), Lean.controls(target)));
        }
    }

    // ---------------------------------------------------------------- the client's side (called on the client thread)

    /** ModeMessage: another player is (or is no longer) in it */
    public static void clientOther(int entity, boolean on) {
        if (on) {
            CLIENT_OTHERS.add(entity);
        } else {
            CLIENT_OTHERS.remove(entity);
        }
    }

    /** the client left the world or the level: nobody is known to be in it */
    public static void clientClear() {
        CLIENT_OTHERS.clear();
        clientOn = false;
        clientPlanning = false;
    }
}
