package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.cctv.Cctv;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The hostage mode's rounds as the mod sees them. The datapack runs them and says nothing to the mod, so this reads
 * what RoundHud reads (cod_var: #running, #mode 3 or 4, #hs_phase, #hs_round) every tick and calls what has to happen
 * at a round's start ({@link #started}) and at its end ({@link #ended}), once each: a start when the phase comes to
 * 5, 1 or 2 with no round open (or the round number moved on), an end when the phase reaches 3 or the mode stops.
 * Whatever a later mode needs at those moments goes into those two methods.
 * <p>
 * #hs_phase as the datapack writes it (pv/gen_map.py, 2026-11-26): 0 between rounds (the map being rebuilt) and outside
 * the mode, {@link #PLAN} 5 the planning phase (spawn, hostage room, loadout: nobody moves, nothing is used), 1 the
 * preparation, 2 the action (with #hs_ot 1: overtime, the hostage on an attacker's shoulders past the clock), 3 the
 * round over, 4 the match over. A round runs 5 -> 1 -> 2 -> 3, so it opens with its planning phase.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Rounds {
    /** #hs_phase of the planning phase: before the preparation, the round already open */
    public static final int PLAN = 5;
    private static boolean live;
    /** the planning phase is on (#hs_phase 5 in the running mode): match/SiegeMode.planning */
    private static boolean planning;
    /** the mode is running at all (#running 1, #mode 3 or 4), whatever its phase: match/SiegeMode */
    private static boolean running;
    /** a round has started and not ended yet; its number */
    private static boolean open;
    private static int round;

    private Rounds() {
    }

    /** the hostage mode is on (#running 1 and #mode 3 or 4), in any phase or between rounds */
    public static boolean running() {
        return running;
    }

    /** the hostage mode is running (any phase of a round) */
    public static boolean live() {
        return live;
    }

    /** the round's planning phase: everyone held where they stand, no gadget, gun, drone or camera (match/SiegeMode.planning) */
    public static boolean planning() {
        return planning;
    }

    private static int score(Scoreboard sb, Objective o, String name) {
        return sb.hasPlayerScore(name, o) ? sb.getOrCreatePlayerScore(name, o).getScore() : 0;
    }

    /** 지난 틱의 단계 */
    private static int before;

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        Scoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective("cod_var");
        int mode = o == null ? 0 : score(sb, o, "#mode");
        int phase = o == null ? 0 : score(sb, o, "#hs_phase");
        int now = o == null ? 0 : score(sb, o, "#hs_round");
        running = o != null && score(sb, o, "#running") == 1 && (mode == 3 || mode == 4);
        live = running && phase >= 1;
        planning = running && phase == PLAN;
        boolean playing = live && (phase < 3 || phase == PLAN);
        if (open && (!playing || now != round)) {
            open = false;
            ended(server);
        }
        if (playing && !open) {
            open = true;
            round = now;
            started(server);
        }
        if (running && phase == 1 && before != 1) {
            server.getPlayerList().getPlayers().stream().filter(p -> p.getTags().contains("hs_in")).forEach(Rounds::fill);
        }
        before = phase;
    }

    /** 준비 단계 시작: 지난 라운드에 쏘던 총이 그대로 남으므로 탄창을 채움 (애쉬 발사기는 제 규칙대로) */
    private static void fill(net.minecraft.server.level.ServerPlayer p) {
        for (net.minecraft.world.item.ItemStack s : p.getInventory().items) {
            com.tacz.guns.api.item.IGun gun = com.tacz.guns.api.item.IGun.getIGunOrNull(s);
            if (gun == null || s.getTag() != null && s.getTag().contains("M6sAsh")) {
                continue;
            }
            com.tacz.guns.api.TimelessAPI.getCommonGunIndex(gun.getGunId(s)).ifPresent(i -> {
                int full = com.tacz.guns.util.AttachmentDataUtils.getAmmoCountWithAttachment(s, i.getGunData());
                if (gun.getCurrentAmmoCount(s) < full) {
                    gun.setCurrentAmmoCount(s, full);
                }
            });
        }
    }

    /** a round begins (its planning phase, the map just rebuilt): the cameras shot last round work again */
    private static void started(MinecraftServer server) {
        Pings.roundOver(server);       // nothing of an earlier round is left on anyone's screen
        com.portvalkyrie.m6s.siege.GadgetKeys.roundReset(server);    // a gadget the keys put in a hand: back before the round's kit counts
        Cctv.roundStart(server);
        com.portvalkyrie.m6s.siege.ArmorPlates.roundStart(server);   // last round's packs, plates taken and health bonuses go
        com.portvalkyrie.m6s.siege.Kona.roundStart(server);          // last round's stations go
        com.portvalkyrie.m6s.siege.BlackMirror.roundStart(server);   // last round's mirrors go: their wall cells are wall again
        com.portvalkyrie.m6s.siege.ShieldOwners.roundStart(server);  // shields rebuilt over: their records go
        com.portvalkyrie.m6s.siege.AdrenalSurge.roundReset(server);  // no surge carries over; 3 uses again
        com.portvalkyrie.m6s.siege.AshRounds.roundReset(server);     // no stuck round carries over; 3 shots again
        com.portvalkyrie.m6s.siege.GasCanisterEntity.roundReset(server);   // no gas canister waits on from an earlier round
        com.portvalkyrie.m6s.siege.softwall.SoftWall.roundStart(server);   // the pilot soft walls whole again (their records and a round's steel; the map's own steel stays)
    }

    /** a round is over (won, lost, or the mode stopped): the marks that were kept for it go */
    private static void ended(MinecraftServer server) {
        Pings.roundOver(server);
        com.portvalkyrie.m6s.siege.GadgetKeys.roundReset(server);
        com.portvalkyrie.m6s.siege.ArmorPlates.roundEnd(server);     // the +30 is a round's: it does not carry over
        com.portvalkyrie.m6s.siege.AdrenalSurge.roundReset(server);  // surges stop with the round
        com.portvalkyrie.m6s.siege.AshRounds.roundReset(server);     // a round still stuck goes without a blast
        com.portvalkyrie.m6s.siege.GasCanisterEntity.roundReset(server);   // a gas canister still waiting goes without gas
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        live = open = running = planning = false;
        before = 0;
    }
}
