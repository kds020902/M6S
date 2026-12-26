package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.cctv.Cctv;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.SpectateMessages;
import com.portvalkyrie.m6s.siege.GasCloud;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The hostage mode's dead (the datapack: spectator, tag hs_dead, until the next round): first {@link #CAM} ticks on
 * whoever killed them, with their name and weapon, then they watch their living teammates, left and right click to
 * go through them; attackers their team's drones as well, defenders the working security cameras ({@link #targets}).
 * Teammates and drones are the vanilla spectator camera (ServerPlayer.setCamera), so the datapack's spectator mode
 * stays as it is and the next round's gamemode takes them back out of it. A security camera is no entity: there the
 * spectator camera is let go and the player is put on the camera as a living defender would be (cctv/Cctv, which
 * also moves their unseen body to it); the clicks go on through the list from it, the drone key goes on through the
 * cameras alone, and sneak leaves it for the first teammate. A dead player turns a camera only while no living one is on it.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class KillCam {
    public static final int CAM = 60;

    private record Kill(Entity killer, Component name, ItemStack item, Component label, long at) {
    }

    private static final class Watch {
        long until;
        Entity on;
        /** the security camera watched instead of an entity (then `on` is null) */
        BlockPos cam;
        long switched;
    }

    private static final Map<UUID, Kill> KILLS = new HashMap<>();
    private static final Map<UUID, Watch> WATCHING = new HashMap<>();

    private KillCam() {
    }

    /** what the killer did it with: a blast or gas by its own name, anything else what they held */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.getTags().contains("hs_in")) {
            return;
        }
        DamageSource s = event.getSource();
        Entity killer = s.getEntity() != null ? s.getEntity() : s.getDirectEntity();
        if (killer == null || killer == p) {
            return;
        }
        boolean area = s.is(DamageTypeTags.IS_EXPLOSION) || s.getDirectEntity() instanceof GasCloud;
        ItemStack item = !area && killer instanceof LivingEntity l ? l.getMainHandItem().copy() : ItemStack.EMPTY;
        Component label = area && s.getDirectEntity() != null ? s.getDirectEntity().getDisplayName() : Component.empty();
        KILLS.put(p.getUUID(), new Kill(killer, killer.getDisplayName(), item, label, p.level().getGameTime()));
    }

    /** the kill cam is still running for this dead player: nothing else takes their view yet */
    public static boolean showing(ServerPlayer p) {
        Watch w = WATCHING.get(p.getUUID());
        return w != null && p.level().getGameTime() < w.until;
    }

    /**
     * Who and what a dead player can watch, in order: living teammates, then (attackers) the team's drones, then
     * (defenders) the working security cameras, each a BlockPos.
     */
    private static List<Object> targets(ServerPlayer p) {
        List<Object> out = new ArrayList<>();
        boolean guest = p.getTags().contains("sl_spec");       // 관전자는 양 팀을 모두 봄
        for (ServerPlayer mate : p.server.getPlayerList().getPlayers()) {
            if (mate != p && mate.isAlive() && !mate.isSpectator() && mate.getTags().contains("hs_in") && mate.level() == p.level()
                    && (guest || p.isAlliedTo(mate))) {
                out.add(mate);
            }
        }
        if (p.getTags().contains("hs_att")) {
            out.addAll(Drones.teamDrones(p));
        }
        if (p.getTags().contains("hs_def")) {
            out.addAll(Cctv.positions(p));
        }
        return out;
    }

    private static void watch(ServerPlayer p, Watch w, Object target) {
        w.switched = p.level().getGameTime();
        if (target instanceof BlockPos cam) {
            w.on = null;
            p.setCamera(null);           // the spectator camera lets go: the view is the security camera's
            w.cam = Cctv.openAt(p, cam) ? cam : null;
        } else {
            leaveCam(p, w);
            w.on = (Entity) target;
            p.setCamera(w.on);
        }
    }

    private static void leaveCam(ServerPlayer p, Watch w) {
        if (w.cam != null) {
            w.cam = null;
            Cctv.back(p);
        }
    }

    private static void say(ServerPlayer p, Watch w, List<Object> all) {
        Entity on = w.on;
        if (w.cam != null) {
            List<BlockPos> cams = Cctv.positions(p);
            M6SNet.sendTo(p, SpectateMessages.Show.cctv(Math.max(1, cams.indexOf(w.cam) + 1), Math.max(1, cams.size())));
        } else if (on == null) {
            M6SNet.sendTo(p, SpectateMessages.Show.nothing());
        } else {
            Entity who = on instanceof DroneEntity d && d.owner() != null && p.server.getPlayerList().getPlayer(d.owner()) != null
                    ? p.server.getPlayerList().getPlayer(d.owner()) : on;
            M6SNet.sendTo(p, SpectateMessages.Show.watching(who.getDisplayName(), on instanceof DroneEntity, all.indexOf(on) + 1, all.size()));
        }
    }

    /** the next one along (dir 1 or -1), or the first; nobody left: back to the spot they spectate from */
    private static void next(ServerPlayer p, Watch w, int dir) {
        List<Object> all = targets(p);
        if (all.isEmpty()) {
            leaveCam(p, w);
            if (w.on != null) {
                w.on = null;
                p.setCamera(null);
            }
        } else {
            int i = all.indexOf(w.cam != null ? w.cam : w.on);
            watch(p, w, all.get(i < 0 ? 0 : Math.floorMod(i + dir, all.size())));
        }
        say(p, w, all);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            long now = p.level().getGameTime();
            Watch w = WATCHING.get(id);
            if (!p.getTags().contains("hs_dead") && !p.getTags().contains("sl_spec") || !p.isSpectator() || !SiegeMode.arena(p.level())) {
                if (w != null) {
                    WATCHING.remove(id);
                    leaveCam(p, w);
                    p.setCamera(null);
                    M6SNet.sendTo(p, SpectateMessages.Show.OFF);
                }
                Kill k = KILLS.get(id);
                if (k != null && now - k.at > 40) {
                    KILLS.remove(id);           // never went on to spectate
                }
                continue;
            }
            if (w == null) {
                w = new Watch();
                WATCHING.put(id, w);
                Kill k = KILLS.remove(id);
                if (k != null && k.killer.isAlive() && k.killer.level() == p.level()) {
                    w.until = now + CAM;
                    watch(p, w, k.killer);
                    M6SNet.sendTo(p, SpectateMessages.Show.killcam(k.name, k.item, k.label, CAM));
                } else {
                    next(p, w, 1);
                }
                continue;
            }
            boolean lost = w.on != null && (w.on.isRemoved() || !w.on.isAlive() || w.on instanceof ServerPlayer t && t.isSpectator());
            if (now < w.until && !lost) {
                resend(p, w, now);
                continue;
            }
            // the security cameras: Cctv moves the player itself (the drone key's next camera, the next one after a
            // break) or takes them off (sneak, the last camera gone); what is watched here follows
            BlockPos cam = Cctv.viewed(p);
            if (w.until == 0 && cam != null && !cam.equals(w.cam)) {
                if (w.on != null) {             // opened with the drone key while watching a teammate
                    w.on = null;
                    p.setCamera(null);
                    Cctv.park(p);
                }
                w.cam = cam;
                say(p, w, targets(p));
            } else if (w.until == 0 && cam == null && w.cam != null) {
                w.cam = null;                   // off the cameras: the first teammate again (or whatever is first)
                next(p, w, 1);
            }
            if (w.until != 0 || lost) {         // the kill cam is over, or who they watched is gone
                w.until = 0;
                w.on = null;
                p.setCamera(null);
                next(p, w, 1);
            } else if (w.on == null && w.cam == null && now % 20 == 0) {
                next(p, w, 1);
            }
            resend(p, w, now);
        }
    }

    /** a target the client didn't know yet when it was told (it had to be teleported there first): told again */
    private static void resend(ServerPlayer p, Watch w, long now) {
        long since = now - w.switched;
        if (w.on != null && (since == 3 || since == 8)) {
            p.connection.send(new ClientboundSetCameraPacket(w.on));
        }
    }

    /** left or right click on the spectate view */
    public static void step(ServerPlayer p, int dir) {
        Watch w = WATCHING.get(p.getUUID());
        if (w != null && p.level().getGameTime() >= w.until) {
            next(p, w, dir);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        KILLS.remove(event.getEntity().getUUID());
        WATCHING.remove(event.getEntity().getUUID());
    }
}
