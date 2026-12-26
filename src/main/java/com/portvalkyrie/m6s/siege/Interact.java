package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.Throttle;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.match.Lean;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R6's interact key (F), in the hostage mode only (the Siege controls on, match/Lean): holding it does the one thing
 * it can do with what the player looks at, the first of ({@link #find}, which the client asks too for its prompt):
 * <ol>
 *   <li>the hostage on the shoulders: put down (1.5 s; nothing else while carrying);</li>
 *   <li>a downed teammate (PlayerRevive): revived, by being one of its helpers for as long as the key is held;</li>
 *   <li>the hostage: revived when downed (3 s), else picked up (1.5 s), by whoever may carry it now;</li>
 *   <li>one's own side's gadget: a deployable shield, a trap, a signal disruptor, one's own drone or Kona station:
 *   picked up (1 s);</li>
 *   <li>an armour pack (Rook's): a plate taken from it (3 s, ArmorPlates), by a defender;</li>
 *   <li>a Black Mirror's canister, from the mirror's back: worked (1 s, BlackMirror.startEject: the glass is thrown out),
 *   by a defender or whoever put it there;</li>
 *   <li>a standing barricade from its room side: pried off (BarricadePry), by a defender;</li>
 *   <li>a doorway or window that takes a barricade: put up (3 s), by a defender, with no kit and nothing used up;</li>
 *   <li>a wooden wall or a hatch: reinforced (2 s), one panel from the team stock or tour inventory.</li>
 * </ol>
 * A defender here is the tag hs_def or hs_tour, or a creative player. The press picks and starts it; each is the hold
 * it always was (HoldJob, the shared gauge), kept going by {@link #held} instead of crouch, sneak or the use key's
 * repeat, so letting go cancels it. One at a time, and none on the rope, a seat, a drone or mid-swing.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Interact {
    public enum What { HOSTAGE_DOWN, MATE, HOSTAGE_REVIVE, HOSTAGE_CARRY, PICK_UP, PLATE, PRY, BARRICADE, WALL, HATCH, MIRROR_EJECT }

    /** what the key would do: on an entity, at a block (a shield's cell, a barricade's), or a deploy's plan */
    public record Target(What what, @Nullable Entity entity, @Nullable BlockPos pos, @Nullable Deploys.Plan plan) {
    }

    private static final double REACH = 3.0;
    private static final int PUT_DOWN = 30, DRONE_PICK = 20;
    /** a revive whose time is up stays a helper this much longer, for PlayerRevive's own count to finish */
    private static final int LINGER = 10;
    private static final ResourceLocation CLAYMORE = new ResourceLocation("superbwarfare", "claymore");
    private static final Throttle HINTS = new Throttle(20);

    /** players with the key down (the server's word) */
    private static final Set<UUID> HELD = new HashSet<>();
    /** the holds that are this class's own: putting the hostage down, a teammate's revive, one's drone picked up */
    private static final Map<UUID, HoldJob<Entity>> JOBS = new HashMap<>();
    /** helpers left on a teammate after their revive's time ran out: game time they come off */
    private static final Map<UUID, Long> LINGERING = new HashMap<>();

    private Interact() {
    }

    // ---------------------------------------------------------------- what the key would do (both sides)

    /** the hostage this player carries, or null */
    public static HostageEntity carried(Player p) {
        for (Entity e : p.getPassengers()) {
            if (e instanceof HostageEntity h) {
                return h;
            }
        }
        return null;
    }

    /** a tagged trap (the server knows the tag; a client only that it is SBW's claymore) */
    private static boolean trap(Entity e) {
        return CLAYMORE.equals(ForgeRegistries.ENTITY_TYPES.getKey(e.getType())) && (e.level().isClientSide || Trap.is(e));
    }

    /** still looking its way (a hold by the key stops when the player turns off it) */
    public static boolean looksAt(Player p, Vec3 at) {
        Vec3 to = at.subtract(p.getEyePosition());
        return to.lengthSqr() < 0.25 || p.getLookAngle().dot(to.normalize()) > 0.45;
    }

    /**
     * What the key would do for `p` now, or null. defends: may do the defenders' things (their tags, which a client is
     * told: LeanMessages.Controls); carries: may handle the hostage. World and player reads only, nothing of the
     * server's own state: the busy checks are the caller's ({@link #press}; the client's own for its prompt).
     */
    public static Target find(Level level, Player p, boolean defends, boolean carries) {
        HostageEntity load = carried(p);
        if (load != null) {
            return new Target(What.HOSTAGE_DOWN, load, null, null);
        }
        boolean free = defends || p.getAbilities().instabuild;
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(REACH));
        BlockHitResult block = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        Vec3 to = block.getType() == HitResult.Type.BLOCK ? block.getLocation() : end;
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, p, eye, to, new AABB(eye, to).inflate(1),
                x -> !x.isSpectator() && x.isPickable() && x.getRootVehicle() != p.getRootVehicle());
        Entity e = hit == null ? null : hit.getEntity();
        if (e instanceof Player mate && mate.isAlive() && Rappel.isBleeding(mate) && (p.getAbilities().instabuild || p.isAlliedTo(mate))) {
            return new Target(What.MATE, mate, null, null);
        }
        if (e instanceof HostageEntity h && h.isAlive() && h.state() != HostageEntity.CARRIED && carries && p.distanceTo(h) <= 2.5) {
            return new Target(h.state() == HostageEntity.DOWNED ? What.HOSTAGE_REVIVE : What.HOSTAGE_CARRY, h, null, null);
        }
        if (e instanceof ArmorPackEntity && free) {      // also when it is empty or the plate was had: the prompt and the press say so
            return new Target(What.PLATE, e, null, null);
        }
        if (e instanceof JammerEntity j && (free || p.getUUID().equals(j.owner()))
                || e instanceof KonaEntity k && (p.getAbilities().instabuild || p.getUUID().equals(k.owner()))
                || e instanceof DroneEntity d && d.isAlive() && d.ownedBy(p)
                || e instanceof BarbedWireEntity wire && wire.mayPick(p, defends)
                || e instanceof ArcPack && free
                || e instanceof ProximityMineEntity m && m.mayPick(p, defends)
                || e != null && trap(e) && (p.getAbilities().instabuild || (level.isClientSide ? !defends : p.getTags().contains("hs_att"))
                || p.getTags().contains("hs_tour") || e instanceof OwnableEntity o && p.getUUID().equals(o.getOwnerUUID()))) {
            return new Target(What.PICK_UP, e, null, null);
        }
        if (e == null && block.getType() == HitResult.Type.BLOCK) {
            BlockState s = level.getBlockState(block.getBlockPos());
            if (s.getBlock() instanceof DeployShieldBlock) {   // the free shield the look meets in that cell (siege/ShieldGeom)
                DeployShieldBlockEntity.Entry sh = ShieldOwners.hit(level, block.getBlockPos(), eye, end);
                if (sh != null && (free || level instanceof ServerLevel sl && p.getUUID().equals(ShieldOwners.of(sl).owner(sh.id())))) {
                    return new Target(What.PICK_UP, null, block.getBlockPos(), null);
                }
            }
        }
        if (e != null) {
            return null;                 // something else is in the way of the look
        }
        BlockPos canister = BlackMirror.aimedCanister(level, p);     // a Black Mirror's canister, before the wall behind it
        if (canister != null && (free || level instanceof ServerLevel sl && p.getUUID().equals(BlackMirror.owner(sl, canister)))) {
            return new Target(What.MIRROR_EJECT, null, canister, null);
        }
        if (free) {
            BlockPos bars = BarricadePry.target(level, p);
            if (bars != null) {
                return new Target(What.PRY, null, bars, null);
            }
            Deploys.Plan plan = Deploys.findBarricade(level, p, null);
            if (plan != null) {
                return new Target(What.BARRICADE, null, null, plan);
            }
        }
        if (free && (p.getAbilities().instabuild || Deploys.reinforcements(p) > 0)) {
            Deploys.Plan plan = Deploys.findReinforcement(level, p, null);
            if (plan != null) {
                return new Target(plan.kind() == Deploys.Kind.FLOOR ? What.HATCH : What.WALL, null, null, plan);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- the server's side

    /** may do the defenders' things with the key: a defender, or anyone on the map tour (creative is asked apart) */
    public static boolean defends(Player p) {
        return p.getTags().contains("hs_def") || p.getTags().contains("hs_tour");
    }

    /** the key is down (and the player in the mode): what keeps a hold started by it going */
    public static boolean held(Player p) {
        return HELD.contains(p.getUUID()) && Lean.controls(p);
    }

    /** hands and feet taken: nothing new starts */
    private static boolean busy(ServerPlayer p) {
        return !p.isAlive() || p.isSpectator() || p.isPassenger() || p.isUsingItem() || Rappel.of(p) != null || Rappel.isBleeding(p)
                || Drones.isDroning(p) || Sledge.swinging(p) || Deploys.busy(p) || ShieldPickup.busy(p) || Trap.busy(p) || Jammer.busy(p)
                || ArmorPlates.busy(p) || Kona.busy(p) || BlackMirror.busy(p)
                || JOBS.containsKey(p.getUUID());
    }

    /** The key went down (InteractMessage): the one thing it can do now starts, if there is one and the player is free. */
    public static void press(ServerPlayer p) {
        if (!Lean.controls(p) || com.portvalkyrie.m6s.match.SiegeMode.planning(p) || !HELD.add(p.getUUID()) || busy(p)) {
            return;                      // (the planning phase: the key does nothing, match/Planning)
        }
        ServerLevel level = p.serverLevel();
        boolean defends = defends(p);
        Target t = find(level, p, defends, HostageEntity.mayCarry(p));
        if (t == null) {
            if (defends || p.getAbilities().instabuild) {
                hint(level, p);
            }
            return;
        }
        switch (t.what) {
            case HOSTAGE_DOWN -> putDown(p, (HostageEntity) t.entity);
            case MATE -> revive(p, (Player) t.entity);
            case HOSTAGE_REVIVE, HOSTAGE_CARRY -> ((HostageEntity) t.entity).keyHold(p);
            case PICK_UP -> {
                if (t.entity instanceof JammerEntity j) {
                    Jammer.pick(j, p, true);
                } else if (t.entity instanceof KonaEntity k) {
                    Kona.pick(k, p, true);
                } else if (t.entity instanceof DroneEntity d) {
                    pickDrone(p, d);
                } else if (t.entity != null) {
                    Trap.pick(t.entity, p, true);
                } else {
                    ShieldPickup.start(level, p, t.pos, true);
                }
            }
            case PLATE -> ArmorPlates.take((ArmorPackEntity) t.entity, p, true);
            case PRY -> BarricadePry.start(p);
            case MIRROR_EJECT -> BlackMirror.startEject(p, t.pos);
            case BARRICADE, WALL, HATCH -> Deploys.start(level, p, t.plan, true);
        }
    }

    /** The key came up (or the player left the mode): whatever it was holding lets go at its next tick. */
    public static void release(ServerPlayer p) {
        if (HELD.remove(p.getUUID())) {
            BarricadePry.release(p);     // the pry is let go by a call, as the rappel key lets it go out of the mode
        }
    }

    /** Nothing to do where a defender pressed it: say why, when there is a why (a 3-wide door, no reinforcement left...). */
    private static void hint(ServerLevel level, ServerPlayer p) {
        String[] fail = new String[1];
        if (Deploys.findBarricade(level, p, fail) == null && fail[0] == null
                && Deploys.findReinforcement(level, p, fail) != null) {       // found, so all that is missing is the plate
            fail[0] = "message.m6s.reinforce.none";
        }
        if (fail[0] != null && HINTS.ready(p)) {
            p.displayClientMessage(Component.translatable(fail[0]).withStyle(ChatFormatting.GOLD), true);
        }
    }

    // ---------------------------------------------------------------- its own holds

    private static void own(ServerPlayer p, HoldJob<Entity> job) {
        JOBS.put(p.getUUID(), job);
    }

    private static void done(ServerPlayer p, boolean cancelled) {
        HoldJob<Entity> j = JOBS.remove(p.getUUID());
        if (j != null) {
            j.closeGauge(cancelled);
        }
    }

    /** the hostage off the shoulders (the key's way; out of the mode it is the 1.5 s crouch, HostageEntity.tick) */
    private static void putDown(ServerPlayer p, HostageEntity h) {
        own(p, HoldJob.gauged(p, (Entity) h, PUT_DOWN, "hostage_down")
                .check(j -> h.isRemoved() || carried(p) != h ? HoldJob.End.DROPPED : !held(p) || !p.isAlive() ? HoldJob.End.CANCELLED : null)
                .done(() -> {
                    done(p, false);
                    h.putDown(p);
                })
                .ended(e -> done(p, e == HoldJob.End.CANCELLED)));
    }

    /** one's own drone back in the bag */
    private static void pickDrone(ServerPlayer p, DroneEntity d) {
        own(p, HoldJob.gauged(p, (Entity) d, DRONE_PICK, "drone_pick")
                .check(j -> d.isRemoved() || !d.isAlive() ? HoldJob.End.DROPPED
                        : !held(p) || !p.isAlive() || p.distanceTo(d) > REACH + 1 || !looksAt(p, d.position()) ? HoldJob.End.CANCELLED : null)
                .done(() -> {
                    done(p, false);
                    d.pickUp(p);
                })
                .ended(e -> done(p, e == HoldJob.End.CANCELLED)));
    }

    /**
     * A downed teammate. PlayerRevive counts a bleeding player's revive up by itself, each tick, for every player on
     * its list of helpers (its own right click puts one on, walking 3 blocks off takes them off). The key puts the
     * player on that list for as long as it is held and takes them off when it is let go: PlayerRevive's own time
     * (5 s as configured), progress and revive, only held instead of toggled. The gauge runs over what is left of it.
     */
    private static void revive(ServerPlayer p, Player mate) {
        int left = Mates.ticksLeft(mate);
        if (left <= 0 || !Mates.help(p, mate)) {
            return;
        }
        LINGERING.remove(p.getUUID());
        own(p, HoldJob.gauged(p, (Entity) mate, left, "mate_revive")
                .check(j -> mate.isRemoved() || !mate.isAlive() || !Rappel.isBleeding(mate) ? HoldJob.End.DROPPED     // up again (or gone)
                        : !held(p) || !p.isAlive() || p.distanceTo(mate) > REACH || !looksAt(p, mate.position()) ? HoldJob.End.CANCELLED : null)
                .done(() -> {                // its time is up: PlayerRevive finishes within a tick or two
                    done(p, false);
                    LINGERING.put(p.getUUID(), p.level().getGameTime() + LINGER);
                })
                .ended(e -> {
                    done(p, e == HoldJob.End.CANCELLED);
                    Mates.leave(p);
                }));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        HoldJob<Entity> j = JOBS.get(p.getUUID());
        if (j != null) {
            j.tick();
        }
        Long until = LINGERING.get(p.getUUID());
        if (until != null && p.level().getGameTime() >= until) {
            LINGERING.remove(p.getUUID());
            Mates.leave(p);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        HELD.remove(id);
        if (JOBS.remove(id) != null || LINGERING.remove(id) != null) {
            Mates.leave(event.getEntity());
        }
    }

    /** PlayerRevive, by reflection (it is no compile dependency; without it nobody bleeds and none of this is reached). */
    private static final class Mates {
        private static boolean looked;
        private static Method getBleeding, revivingPlayers, getProgress, removeHelper;
        private static Object revive;
        private static Field required, perPlayer;

        private static boolean ready() {
            if (!looked) {
                looked = true;
                try {
                    Class<?> server = Class.forName("team.creative.playerrevive.server.PlayerReviveServer");
                    Class<?> bleeding = Class.forName("team.creative.playerrevive.api.IBleeding");
                    getBleeding = server.getMethod("getBleeding", Player.class);
                    removeHelper = server.getMethod("removePlayerAsHelper", Player.class);
                    revivingPlayers = bleeding.getMethod("revivingPlayers");
                    getProgress = bleeding.getMethod("getProgress");
                    Object config = Class.forName("team.creative.playerrevive.PlayerRevive").getField("CONFIG").get(null);
                    revive = config.getClass().getField("revive").get(config);
                    required = revive.getClass().getField("requiredReviveProgress");
                    perPlayer = revive.getClass().getField("progressPerPlayer");
                } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                    getBleeding = null;
                    com.mojang.logging.LogUtils.getLogger().warn("M6S: PlayerRevive's revive can't be driven by the interact key", e);
                }
            }
            return getBleeding != null;
        }

        /** ticks one helper still needs to get `mate` up, 0 when that can't be told */
        static int ticksLeft(Player mate) {
            if (!ready()) {
                return 0;
            }
            try {
                Object b = getBleeding.invoke(null, mate);
                float need = ((Number) required.get(revive)).floatValue() - ((Number) getProgress.invoke(b)).floatValue();
                float rate = ((Number) perPlayer.get(revive)).floatValue();
                return rate <= 0 ? 0 : Math.max(1, (int) Math.ceil(need / rate));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return 0;
            }
        }

        /** `p` becomes one of `mate`'s helpers (and nobody else's) */
        @SuppressWarnings("unchecked")
        static boolean help(Player p, Player mate) {
            try {
                removeHelper.invoke(null, p);
                List<Player> helpers = (List<Player>) revivingPlayers.invoke(getBleeding.invoke(null, mate));
                return helpers.add(p);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return false;
            }
        }

        static void leave(Player p) {
            if (!ready()) {
                return;
            }
            try {
                removeHelper.invoke(null, p);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // nothing to take off
            }
        }
    }
}
