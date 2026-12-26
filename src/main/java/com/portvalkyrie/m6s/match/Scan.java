package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.PingMessages;
import com.portvalkyrie.m6s.siege.HoldJob;
import com.portvalkyrie.m6s.siege.HostageEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The scan, the drone's and the security camera's alike: the scan key held for {@link #TICKS} on the shared gauge
 * (HoldJob.gauged, hud.m6s.gauge.scan), then everything of the other side in the picture is marked for the team for
 * Pings.TICKS: enemy players (and, against the AI, its defenders) and the objective structures (match/Objectives),
 * within {@link #RANGE}, inside the cone {@link #CONE} around the look, with a clear line to their eyes or their
 * middle. Each player marked is told so on their own screen (PingMessages.Spotted). An objective scanned by an
 * attackers' drone while a round runs stays marked for the attackers until the round ends (Pings.objective); the
 * hostage seen that way is also the datapack's intel (#hs_spot), as it always was.
 * Letting go of the key, or the signal going (a jammer, a camera switched off), cancels it; changing or leaving the
 * view drops it quietly.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Scan {
    public static final int TICKS = 20;
    public static final double RANGE = 48;
    /** cos 35 degrees: about what is on the screen, short of its corners */
    public static final double CONE = 0.819;
    /** how long the one scanned is warned */
    public static final int WARN = 60;
    private static final Map<UUID, HoldJob<Object>> JOBS = new HashMap<>();
    private static final com.portvalkyrie.m6s.Throttle HINTS = new com.portvalkyrie.m6s.Throttle(20);

    private Scan() {
    }

    private static void tell(ServerPlayer p, String key, ChatFormatting color) {
        if (HINTS.ready(p)) {
            p.displayClientMessage(Component.translatable(key).withStyle(color), true);
        }
    }

    /** the scan key went down */
    public static void start(ServerPlayer p) {
        Pings.View v = Pings.view(p);
        if (v == null || JOBS.containsKey(p.getUUID())) {
            return;
        }
        if (v.blocked()) {
            tell(p, v.drone() ? "message.m6s.drone.jammed" : "message.m6s.cctv.no_signal", ChatFormatting.RED);
            return;
        }
        Object on = v.key();
        JOBS.put(p.getUUID(), HoldJob.gauged(p, on, TICKS, "scan")
                .check(h -> {          // on something else or nothing: stopped quietly; no signal any more: cancelled
                    Pings.View now = Pings.view(p);
                    if (now == null || !now.key().equals(on)) {
                        return HoldJob.End.DROPPED;
                    }
                    return now.blocked() ? HoldJob.End.CANCELLED : null;
                })
                .done(() -> {
                    stop(p, false);
                    finish(p);
                })
                .ended(e -> stop(p, e == HoldJob.End.CANCELLED)));
    }

    /** the scan key let go */
    public static void release(ServerPlayer p) {
        HoldJob<Object> j = JOBS.get(p.getUUID());
        if (j != null) {
            j.stop(HoldJob.End.CANCELLED);
        }
    }

    private static void stop(ServerPlayer p, boolean cancelled) {
        HoldJob<Object> j = JOBS.remove(p.getUUID());
        if (j != null) {
            j.closeGauge(cancelled);
        }
    }

    /** in the picture: near enough, inside the cone, and nothing solid between the lens and it */
    private static boolean sees(ServerLevel level, ServerPlayer p, Pings.View v, Vec3... points) {
        for (Vec3 at : points) {
            Vec3 to = at.subtract(v.eye());
            double d = to.length();
            if (d <= RANGE && d > 1e-3 && to.scale(1 / d).dot(v.look()) >= CONE
                    && level.clip(new ClipContext(v.eye(), at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
                return true;
            }
        }
        return false;
    }

    private static void finish(ServerPlayer p) {
        Pings.View v = Pings.view(p);
        if (v == null || v.blocked()) {
            return;
        }
        ServerLevel level = p.serverLevel();
        int found = 0;
        boolean ai = !p.getTags().contains("hs_def");      // the AI's defenders (pillagers tagged hs_def) are the attackers' enemies
        for (Entity e : level.getEntities(v.from(), new AABB(v.eye(), v.eye()).inflate(RANGE), x -> x != p && x.isAlive() && !x.isSpectator())) {
            boolean enemy = e instanceof Player ? Pings.enemy(p, e) : ai && e instanceof Mob && e.getTags().contains("hs_def");
            if (!enemy || !sees(level, p, v, e.getEyePosition(), e.position().add(0, e.getBbHeight() / 2, 0))) {
                continue;
            }
            found++;
            Pings.mark(p, e, Pings.ENEMY);
            if (e instanceof ServerPlayer seen) {
                M6SNet.sendTo(seen, new PingMessages.Spotted(WARN));
            }
        }
        boolean attackers = v.from() instanceof DroneEntity d && Drones.attackers(p.server, d);
        for (Objectives.Target o : Objectives.near(level, v.eye(), RANGE)) {
            Vec3 mid = o.entity() == null ? o.at() : o.entity().position().add(0, o.entity().getBbHeight() / 2, 0);
            if (!sees(level, p, v, o.at(), mid)) {
                continue;
            }
            found++;
            Pings.objective(p, o, attackers && Rounds.live());
            if (attackers && o.entity() instanceof HostageEntity) {     // the datapack's intel, as the camera's sight gives it
                Scoreboard sb = p.server.getScoreboard();
                Objective obj = sb.getObjective("cod_var");
                if (obj != null) {
                    sb.getOrCreatePlayerScore("#hs_spot", obj).setScore(1);
                }
            }
        }
        if (found == 0) {
            if (v.from() instanceof DroneEntity d) {     // the drone's own "nothing there" tick, as before; a camera has no sound for it
                level.playSound(null, d.blockPosition(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.5f, 0.6f);
            }
            tell(p, "message.m6s.drone.no_target", ChatFormatting.GRAY);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            new ArrayList<>(JOBS.values()).forEach(HoldJob::tick);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        JOBS.remove(event.getEntity().getUUID());
    }

    /** a client that has lost its marks gets the ones kept for the round again */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Pings.resend(p);
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Pings.resend(p);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        JOBS.clear();
    }
}
