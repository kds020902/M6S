package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.RoundMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Feeds the round HUD (client/RoundClient) from the datapack, twice a second, to the players in the hostage mode (tag
 * hs_in) and nobody else: the scores #running, #mode (3 players, 4 against AI), #hs_phase (5 planning, 1 prep, 2
 * action, 3 round over, 4 match over), #hs_ot (1: the action phase in overtime, sent as RoundMessage.OVERTIME), #hs_t
 * (seconds left), #hs_round, #hs_rr, #hs_rb (rounds won, red and blue), #hs_att (1 red attacks, 2 blue)
 * and #hs_state (HostageEntity's) in cod_var; the tags hs_att, hs_def and hs_dead on players, spectators counting
 * as dead, and hs_def on the AI's pillagers.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RoundHud {
    /** the datapack's hostage boss bar (pv/gen_map.py: bossbar add codmap:hs) */
    private static final net.minecraft.resources.ResourceLocation BAR = new net.minecraft.resources.ResourceLocation("codmap", "hs");
    private static boolean on;
    /** the AI defenders at the round's start: the most seen alive this round */
    private static int aiTotal, aiRound = -1;

    private RoundHud() {
    }

    private static int score(Scoreboard sb, Objective o, String name) {
        return sb.hasPlayerScore(name, o) ? sb.getOrCreatePlayerScore(name, o).getScore() : 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 10 != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        Scoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective("cod_var");
        int mode = o == null ? 0 : score(sb, o, "#mode");
        int phase = o == null ? 0 : score(sb, o, "#hs_phase");
        List<ServerPlayer> in = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getTags().contains("hs_in")) {
                in.add(p);
            }
        }
        boolean live = o != null && score(sb, o, "#running") == 1 && (mode == 3 || mode == 4) && phase >= 1 && !in.isEmpty();
        if (!live) {
            if (on) {
                on = false;
                server.getPlayerList().getPlayers().forEach(p -> M6SNet.sendTo(p, RoundMessage.OFF));
            }
            return;
        }
        on = true;
        int attAlive = 0, attAll = 0, defAlive = 0, defAll = 0;
        for (ServerPlayer p : in) {
            boolean up = p.isAlive() && !p.isSpectator() && !p.getTags().contains("hs_dead");
            if (p.getTags().contains("hs_att")) {
                attAll++;
                attAlive += up ? 1 : 0;
            } else if (p.getTags().contains("hs_def")) {
                defAll++;
                defAlive += up ? 1 : 0;
            }
        }
        int round = score(sb, o, "#hs_round");
        if (mode == 4) {
            ServerLevel level = in.get(0).serverLevel();
            int ai = level.getEntities(EntityTypeTest.forClass(Pillager.class), p -> p.isAlive() && p.getTags().contains("hs_def")).size();
            if (round != aiRound) {
                aiRound = round;
                aiTotal = 0;
            }
            aiTotal = Math.max(aiTotal, ai);
            defAlive = ai;
            defAll = aiTotal;
        }
        boolean redAttacks = score(sb, o, "#hs_att") != 2;
        net.minecraft.server.bossevents.CustomBossEvent bar = server.getCustomBossEvents().get(BAR);   // the bar our HUD replaces
        int shown = phase == 2 && score(sb, o, "#hs_ot") == 1 ? RoundMessage.OVERTIME : phase;   // overtime: the hostage carried past the clock
        for (ServerPlayer p : in) {
            int stock = com.portvalkyrie.m6s.siege.Deploys.teamStock(p);
            RoundMessage m = new RoundMessage(shown, score(sb, o, "#hs_t"), round, score(sb, o, "#hs_rr"), score(sb, o, "#hs_rb"), redAttacks,
                score(sb, o, "#hs_state"), redAttacks ? attAlive : defAlive, redAttacks ? attAll : defAll,
                redAttacks ? defAlive : attAlive, redAttacks ? defAll : attAll, bar == null ? null : bar.getId(), stock);
            M6SNet.sendTo(p, m);
        }
    }
}
