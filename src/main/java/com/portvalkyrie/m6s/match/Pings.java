package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.Throttle;
import com.portvalkyrie.m6s.cctv.Cctv;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.PingMessages;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The team's pings: the ping key marks what the player looks at, from their body or through the drone or the security
 * camera they are on ({@link #view}), for their own team only: a marker with its distance through walls for
 * {@link #TICKS} (client/PingClient). Enemies red, an enemy's deployed gadget red with its item's picture
 * (match/Gadgets), anything else yellow. A scan (match/Scan) marks with the same markers; the one mark that outlasts
 * {@link #TICKS} is an objective scanned by an attackers' drone, kept until the round ends ({@link #keep}).
 */
public final class Pings {
    /** how long a mark stays: 3 s, a ping's and a scan's alike */
    public static final int TICKS = 60;
    public static final int SPOT = 0, ENEMY = 1, GADGET = 2, ALLY_GADGET = 3;
    private static final double RANGE = 96;
    /** the ping key again after half a second */
    private static final Throttle COOLDOWN = new Throttle(10);

    /**
     * What a player looks through instead of their own eyes: `from` the drone (null on a camera), where it is and
     * looks, `blocked` no signal now (jammed, switched off, broken: nothing goes out), `drone` or camera, and `key`
     * naming it (the drone, the camera's place) for telling one from another.
     */
    public record View(@Nullable Entity from, Vec3 eye, Vec3 look, boolean blocked, boolean drone, Object key) {
    }

    /** a mark kept until the round ends: the team it is for (by name; "" the one player `by`), on what, where it was */
    private record Kept(String team, java.util.UUID by, int entity, Vec3 at, int kind) {
    }

    private static final List<Kept> KEPT = new ArrayList<>();

    private Pings() {
    }

    /** the drone the player drives or the camera they are on, or null: their own eyes */
    @Nullable
    public static View view(ServerPlayer p) {
        DroneEntity d = Drones.driven(p);
        if (d != null) {
            return new View(d, d.getEyePosition(), d.lookVector(), d.jammed(), true, d);
        }
        return Cctv.view(p);
    }

    /** the ping key */
    public static void ask(ServerPlayer p) {
        if (!SiegeMode.on(p)) {          // Siege's ping: only in the mode (match/SiegeMode); a packet from outside it is dropped
            return;
        }
        View v = view(p);
        if (v == null && (p.isSpectator() || !p.isAlive()) || !COOLDOWN.ready(p)) {     // the dead only through a camera
            return;
        }
        ServerLevel level = p.serverLevel();
        if (v != null && v.blocked()) {       // no signal: nothing goes out
            p.displayClientMessage(Component.translatable(v.drone() ? "message.m6s.drone.jammed" : "message.m6s.cctv.no_signal")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        Entity from = v != null && v.from() != null ? v.from() : p;
        Vec3 eye = v != null ? v.eye() : Lean.eye(p);      // where the view is, leaning
        Vec3 look = v != null ? v.look() : p.getLookAngle();
        Vec3 end = eye.add(look.scale(RANGE));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, from));
        boolean hitBlock = block.getType() != HitResult.Type.MISS;
        if (hitBlock) {
            end = block.getLocation();
        }
        AABB box = new AABB(eye, end).inflate(1);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, from, eye, end, box,
                e -> e != from && e != p && !e.isSpectator() && (Gadgets.is(e) || e instanceof LivingEntity && e.isPickable()));
        if (hit != null) {
            Entity e = hit.getEntity();
            if (Gadgets.is(e)) {
                // 시즈 Ping 2.0: 적군 가젯은 빨간색, 아군 가젯은 파란색 아이콘·이름 표시
                send(p, e.getId(), top(e), Gadgets.enemy(p, e) ? GADGET : ALLY_GADGET, Gadgets.icon(e), TICKS);
            } else {
                mark(p, e, enemy(p, e) ? ENEMY : SPOT);
            }
        } else if (hitBlock) {
            BlockPos at = block.getBlockPos();
            Gadgets.BlockMark gadget = Gadgets.block(p, level, at);
            if (gadget != null) {
                send(p, -1, Vec3.atCenterOf(at).add(0, 0.3, 0), gadget.enemy() ? GADGET : ALLY_GADGET, gadget.icon(), TICKS);
            } else {
                send(p, -1, end, SPOT, ItemStack.EMPTY, TICKS);
            }
        }
    }

    /** on the other team, or a monster */
    public static boolean enemy(Player p, Entity e) {
        Team mine = p.getTeam();
        if (e instanceof DroneEntity d) {
            Player owner = d.owner() == null ? null : p.level().getPlayerByUUID(d.owner());
            return owner != null && owner != p && !allied(mine, owner.getTeam());
        }
        return e instanceof Enemy || e instanceof Player other && !allied(mine, other.getTeam());
    }

    private static boolean allied(Team a, Team b) {
        return a != null && b != null && a.isAlliedTo(b);
    }

    private static Vec3 top(Entity e) {
        return e.position().add(0, e.getBbHeight(), 0);
    }

    public static void mark(ServerPlayer from, Entity target, int kind) {
        send(from, target.getId(), top(target), kind, ItemStack.EMPTY, TICKS);
    }

    /** a scan's mark on an objective (yellow): for {@link #TICKS}, or kept on the team's screens until the round ends */
    public static void objective(ServerPlayer from, Objectives.Target o, boolean keep) {
        int id = o.entity() == null ? -1 : o.entity().getId();
        if (keep) {
            Team t = from.getTeam();
            String team = t == null ? "" : t.getName();
            KEPT.removeIf(k -> k.team.equals(team) && (!team.isEmpty() || k.by.equals(from.getUUID()))
                    && (id >= 0 ? k.entity == id : k.entity < 0 && k.at.distanceToSqr(o.at()) < 1));
            KEPT.add(new Kept(team, from.getUUID(), id, o.at(), SPOT));
        }
        send(from, id, o.at(), SPOT, ItemStack.EMPTY, keep ? 0 : TICKS);
    }

    /** the round is over (or a new one begins): the kept marks go, from the list and from every screen */
    public static void roundOver(MinecraftServer server) {
        KEPT.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            M6SNet.sendTo(p, new PingMessages.Clear());
        }
    }

    /** a player whose client has lost its marks (joined again, changed dimension): their team's kept ones once more */
    public static void resend(ServerPlayer p) {
        Team t = p.getTeam();
        for (Kept k : KEPT) {
            if (k.team.isEmpty() ? k.by.equals(p.getUUID()) : t != null && k.team.equals(t.getName())) {
                M6SNet.sendTo(p, new PingMessages.Mark(k.entity, k.at, 0, k.kind, ItemStack.EMPTY));
            }
        }
    }

    /** the pinger and their team, everyone in the same scoreboard team; ticks 0: until the round ends */
    private static void send(ServerPlayer from, int entity, Vec3 at, int kind, ItemStack icon, int ticks) {
        for (ServerPlayer mate : from.server.getPlayerList().getPlayers()) {
            if (mate == from || allied(from.getTeam(), mate.getTeam())) {
                M6SNet.sendTo(mate, new PingMessages.Mark(entity, at, ticks, kind, icon));
            }
        }
    }
}
