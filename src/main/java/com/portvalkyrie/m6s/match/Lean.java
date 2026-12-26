package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.net.LeanMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.HostageEntity;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Siege's lean and its controls, only in the hostage mode. A player in the mode or on its map tour (the datapack's
 * tags hs_in, hs_tour) gets "Siege controls on" (LeanMessages.Controls, sent when it changes; their client then takes
 * the lean keys and puts the Siege key profile on, client/LeanClient, client/SiegeKeys), and off again the moment the
 * tags go.
 * Leaning (a lean key toggles it: once over, again upright, the other key over the other way), on the feet or on the
 * rope (R6: in any stance, even rappelling upside down): the eyes go {@link #SHIFT} to that side and the view rolls
 * {@link #ROLL}, eased over {@link #EASE} ticks, never through a wall ({@link #shift}); seen from outside the upper body
 * tilts {@link #TORSO_TILT} from the hips, the legs planted (client/LeanClient). The client says which way it leans (LeanMessages.Ask);
 * the server keeps it, checks it may ({@link #allowed}), tells everyone who sees the player (the body tilts) and
 * works out the shift itself: TACZ's bullets, born at the shooter's eye, start that much to the side, and so do the
 * hammer's and the ping's rays ({@link #eye}).
 * The hitbox does not lean: vanilla has one box per entity and bullets are tested against it where it stands.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Lean {
    /*
     * Ubisoft publishes no numbers for Siege's lean; these are the user's (2026-11-12), to tune here. SHIFT is both the
     * first-person camera's and the server's eye (bullets, the hammer, pings), so they always agree; a 20 degree turn
     * of the upper body about the hips takes the head about as far (0.92 blocks hips to eyes x sin 20 = 0.31).
     */
    /** how far the eyes (first-person camera, bullets) go sideways at a full lean, blocks */
    public static final double SHIFT = 0.35;
    /** the first-person view's roll at a full lean, degrees */
    public static final float ROLL = 10f;
    /** the upper body's tilt from the hips at a full lean, degrees (third person; the legs stay planted) */
    public static final float TORSO_TILT = 20f;
    /** the ticks a lean takes to go over or come back */
    public static final int EASE = 4;
    /** the eye is kept this far off anything solid (the camera's near plane must not reach into it) */
    private static final double MARGIN = 0.1;

    private static final class State {
        /** the client has been told its Siege controls are on; and that it may do the defenders' things, handle the hostage */
        boolean controls, defends, carries;
        /** -1 left, 0, 1 right; and how far over it is by now (eased as the client eases it) */
        int dir;
        float amount;
    }

    private static final Map<UUID, State> SERVER = new HashMap<>();

    private Lean() {
    }

    /**
     * in the hostage mode or on its map tour (server side: entity tags are not synced). 2026-11-16: match/SiegeMode's
     * one answer (the hostage dimension, the tags and the running mode's scores), no longer the tags alone.
     */
    public static boolean inMode(Player p) {
        return SiegeMode.active(p);
    }

    /**
     * May lean now: on their feet (standing or crouched, not sprinting) or on the rope (upright or upside down, R6), not
     * on a seat (the vault, a window entry), not driving a drone, not carrying the hostage. Both sides ask.
     */
    public static boolean allowed(Player p) {
        boolean rope = Rappel.of(p) != null;
        return p.isAlive() && !p.isSpectator() && !p.isPassenger() && !Drones.isDroning(p)
                && (rope || !p.isSprinting() && (p.getPose() == Pose.STANDING || p.getPose() == Pose.CROUCHING))
                && p.getPassengers().stream().noneMatch(e -> e instanceof HostageEntity);
    }

    /**
     * The player's own right, as a sign on {@link #right}: hanging upside down (rolled over about the way they face,
     * the view rolled with them) their right hand is on the world's other side. So E always leans to the screen's right
     * in first person, upright or inverted.
     */
    public static int side(Entity e) {
        com.portvalkyrie.m6s.rappel.Hang h = e instanceof Player p ? Rappel.of(p) : null;
        return h != null && h.inverted() ? -1 : 1;
    }

    /** the level way to the right of someone facing `yaw` (degrees) */
    public static Vec3 right(float yaw) {
        double r = Math.toRadians(yaw);
        return new Vec3(-Math.cos(r), 0, -Math.sin(r));
    }

    /**
     * Where a lean of `amount` (-1 left .. 1 right) takes the eye from `eye`: SHIFT to that side, stopped short of
     * anything with a body (eight rays from the corners of a small box round the eye, as vanilla keeps its
     * third-person camera out of walls). World reads only: the client's camera and the server's bullets agree.
     */
    public static Vec3 shift(Entity e, Vec3 eye, float yaw, float amount) {
        if (Math.abs(amount) < 1e-3f) {
            return Vec3.ZERO;
        }
        Vec3 dir = right(yaw).scale(Math.signum(amount) * side(e));
        double want = SHIFT * Math.min(1, Math.abs(amount)), reach = want;
        for (int i = 0; i < 8; i++) {
            Vec3 from = eye.add(((i & 1) * 2 - 1) * MARGIN, ((i >> 1 & 1) * 2 - 1) * MARGIN, ((i >> 2 & 1) * 2 - 1) * MARGIN);
            HitResult hit = e.level().clip(new ClipContext(from, from.add(dir.scale(want)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
            if (hit.getType() != HitResult.Type.MISS) {
                reach = Math.min(reach, hit.getLocation().distanceTo(from));
            }
        }
        return dir.scale(reach);
    }

    // ---------------------------------------------------------------- the server's side

    /** the server has this player's Siege controls on (in the mode or on its tour) */
    public static boolean controls(Player p) {
        State s = SERVER.get(p.getUUID());
        return s != null && s.controls;
    }

    /** the server's word for how far `p` leans now, -1..1 */
    public static float amount(Player p) {
        State s = SERVER.get(p.getUUID());
        return s == null ? 0 : s.amount;
    }

    /** where p's eyes are, leaning (server side): the start of what they aim (bullets, the hammer, a ping) */
    public static Vec3 eye(Player p) {
        Vec3 eye = p.getEyePosition();
        return eye.add(shift(p, eye, p.getYRot(), amount(p)));
    }

    /** the client's lean keys: taken in the mode when they may lean; a refusal is told back so the client stands up */
    public static void ask(ServerPlayer p, int dir) {
        State s = SERVER.computeIfAbsent(p.getUUID(), k -> new State());
        int now = dir == 0 || !inMode(p) || !allowed(p) ? 0 : Integer.signum(dir);
        if (now != s.dir) {
            set(p, s, now);
        } else if (now != Integer.signum(dir)) {
            M6SNet.sendTo(p, new LeanMessages.Sync(p.getId(), 0));
        }
    }

    private static void set(ServerPlayer p, State s, int dir) {
        s.dir = dir;
        M6SNet.sendAround(p, new LeanMessages.Sync(p.getId(), dir));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        State s = SERVER.computeIfAbsent(p.getUUID(), k -> new State());
        {                                                            // into the mode, out of it, or another side in it (every tick: SiegeMode.on reads it)
            boolean on = inMode(p), defends = on && com.portvalkyrie.m6s.siege.Interact.defends(p), carries = on && HostageEntity.mayCarry(p);
            if (on != s.controls || defends != s.defends || carries != s.carries) {
                boolean was = s.controls;
                s.controls = on;
                s.defends = defends;
                s.carries = carries;
                M6SNet.sendTo(p, new LeanMessages.Controls(on, defends, carries));
                if (on != was) {
                    SiegeMode.changed(p, on);                        // the others told, the low crouch's size, the leftovers cleared
                }
            }
        }
        if (s.dir != 0 && (!s.controls || !allowed(p))) {
            set(p, s, 0);
        }
        s.amount += Math.max(-1f / EASE, Math.min(1f / EASE, s.dir - s.amount));
    }

    /** a new dimension: the client is told afresh (it may have missed the tags going on the way) */
    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            State s = SERVER.computeIfAbsent(p.getUUID(), k -> new State());
            boolean was = s.controls;
            s.controls = inMode(p);
            s.defends = s.controls && com.portvalkyrie.m6s.siege.Interact.defends(p);
            s.carries = s.controls && HostageEntity.mayCarry(p);
            M6SNet.sendTo(p, new LeanMessages.Controls(s.controls, s.defends, s.carries));
            if (was != s.controls) {
                SiegeMode.changed(p, s.controls);
            } else if (!s.controls) {
                SiegeMode.left(p);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            SiegeMode.left(p);
        }
        SERVER.remove(event.getEntity().getUUID());
    }

    /** dead: nothing of the mode is left going (the controls themselves follow the tags and the dimension) */
    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            SiegeMode.left(p);
        }
    }

    /** someone comes into view of a leaning player */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer viewer) {
            State s = SERVER.get(target.getUUID());
            if (s != null && s.dir != 0) {
                M6SNet.sendTo(viewer, new LeanMessages.Sync(target.getId(), s.dir));
            }
        }
    }

    /**
     * TACZ makes a bullet at its shooter's eye (EntityKineticBullet's constructor: x, eye y, z) and adds it to the
     * level: here, before it is in (and before its spawn packet), it is moved to the leaning eye, so it flies from where
     * the shooter's view is. Its direction is untouched.
     */
    @SubscribeEvent
    public static void onBullet(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityKineticBullet bullet)
                || !(bullet.getOwner() instanceof ServerPlayer p) || amount(p) == 0) {
            return;
        }
        Vec3 off = shift(p, p.getEyePosition(), p.getYRot(), amount(p));
        if (off.lengthSqr() > 1e-6) {
            Vec3 at = bullet.position().add(off);
            bullet.setPos(at);
            bullet.xo = bullet.xOld = at.x;
            bullet.yo = bullet.yOld = at.y;
            bullet.zo = bullet.zOld = at.z;
        }
    }
}
