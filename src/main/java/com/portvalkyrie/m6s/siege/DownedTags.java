package com.portvalkyrie.m6s.siege;

import com.mojang.logging.LogUtils;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * The hostage mode's contract with the datapack about downed players (PlayerRevive's bleeding), every server tick, for
 * the players in a Siege map (SiegeMode.arena):
 * <ul>
 *   <li>{@link #DOWN} ("m6s_down"): on every player bleeding (downed), off everyone else (and off every player outside
 *   a Siege map). The datapack counts only
 *   players without it as alive.</li>
 *   <li>{@link #REVIVE} ("m6s_revive"): put on by the datapack (every hs_in player at round start). A player with it who
 *   is bleeding is got up as PlayerRevive's own revive does (PlayerReviveServer.revive: its effects, its health after,
 *   its sound and PlayerRevivedEvent, the pose); then the tag goes, PlayerRevive or not.</li>
 * </ul>
 * PlayerRevive is no compile dependency: by reflection, and without it nobody bleeds (the revive tag only goes).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DownedTags {
    public static final String DOWN = "m6s_down";
    public static final String REVIVE = "m6s_revive";
    private static boolean looked;
    private static Method revive;

    private DownedTags() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) {
            return;
        }
        for (ServerPlayer p : new ArrayList<>(event.getServer().getPlayerList().getPlayers())) {
            if (!com.portvalkyrie.m6s.match.SiegeMode.arena(p.level())) {
                p.removeTag(DOWN);        // left the mode's map (downed or not): no stale tag elsewhere
                continue;
            }
            if (p.getTags().contains(REVIVE)) {
                if (p.isAlive() && Rappel.isBleeding(p)) {
                    revive(p);
                    p.setHealth(p.getMaxHealth());      // PlayerRevive는 체력 2로 일으킴: 새 라운드는 가득 찬 체력으로 시작함
                }
                p.removeTag(REVIVE);
            }
            boolean down = p.isAlive() && Rappel.isBleeding(p);
            if (down) {
                p.addTag(DOWN);
            } else {
                p.removeTag(DOWN);
            }
        }
    }

    /** PlayerRevive's own revive (PlayerReviveServer.revive), if it is there */
    private static void revive(Player p) {
        if (!looked) {
            looked = true;
            try {
                revive = Class.forName("team.creative.playerrevive.server.PlayerReviveServer").getMethod("revive", Player.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                revive = null;
                LogUtils.getLogger().warn("M6S: PlayerRevive's revive not found; m6s_revive only clears its tag", e);
            }
        }
        if (revive == null) {
            return;
        }
        try {
            revive.invoke(null, p);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogUtils.getLogger().warn("M6S: PlayerRevive's revive failed for {}", p.getGameProfile().getName(), e);
        }
    }
}
