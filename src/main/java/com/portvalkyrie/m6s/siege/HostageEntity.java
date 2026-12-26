package com.portvalkyrie.m6s.siege;

import net.minecraft.ChatFormatting;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;


/**
 * The hostage. Kneels tied up (CAPTIVE) until an attacker holds Shift + right click on it for 1.5 s and carries it
 * on the shoulders (CARRIED: the carrier is slowed and can only fire pistols; sneak 1.5 s to put it down, DROPPED).
 * Shot to 0 health it goes DOWNED and bleeds out in 25 s unless an attacker holds right click on it for 3 s (the
 * bleeding pauses meanwhile), which gets it back up (CAPTIVE); hit while downed it dies. Holding = the client
 * repeating the interaction every 4 ticks while the button is down and the crosshair on the hostage.
 * In the hostage mode (the Siege controls on) the interact key does all three, held, with no sneak (siege/Interact:
 * {@link #keyHold}, {@link #putDown}), and the crouch no longer puts it down.
 * Carried, it rides the carrier over the right shoulder (the "carried" animation; hidden from the carrier's own
 * first-person view): the carrier's own client is told it rides them (vanilla only tells the others), and it is put
 * down standing on the ground, never in a block.
 * The datapack reads it through cod_var: #hs_att (1 red / 2 blue attack, 0 anyone may carry), #hs_state
 * (0 captive, 1 carried, 2 dropped, 3 downed, 4 dead) and #hs_kt, the team that killed it
 * (1 red, 2 blue, 3 an AI soldier, 0 unknown).
 */
public class HostageEntity extends PathfinderMob implements GeoEntity {
    public static final int CAPTIVE = 0, CARRIED = 1, DROPPED = 2, DOWNED = 3;
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(HostageEntity.class, EntityDataSerializers.INT);
    private static final RawAnimation KNEEL = RawAnimation.begin().thenLoop("animation.hostage.kneel");
    private static final RawAnimation CARRIED_A = RawAnimation.begin().thenLoop("animation.hostage.carried");
    private static final RawAnimation STAND = RawAnimation.begin().thenLoop("animation.hostage.stand");
    private static final RawAnimation DOWNED_A = RawAnimation.begin().thenLoop("animation.hostage.downed");
    /** the transitions into a loop (hostage.animation.json): each ends on its loop's first frame */
    private static final RawAnimation PICKED_UP = RawAnimation.begin().thenPlay("animation.hostage.pick_up")
            .thenPlay("animation.hostage.shoulder_settle").thenLoop("animation.hostage.carried");
    private static final RawAnimation PUT_DOWN = RawAnimation.begin().thenPlay("animation.hostage.put_down").thenLoop("animation.hostage.stand");
    private static final RawAnimation REVIVED = RawAnimation.begin().thenPlay("animation.hostage.revive").thenLoop("animation.hostage.kneel");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int bleed;
    private int sneak;
    private int killerTeam;
    /** died (die): #hs_state is 4, or the datapack's, and tick no longer writes it */
    private boolean dead;
    /** the hold in progress: who, carry (1) or revive (2), how far, and what must not change */
    private static final int CARRY = 1, REVIVE = 2;
    private static final int CARRY_TICKS = 30, REVIVE_TICKS = 60;
    private static final Map<UUID, Long> HURT = new HashMap<>();
    private static final Map<UUID, Long> HINTED = new HashMap<>();
    /** the carry or revive in progress (its target: CARRY or REVIVE), null when nobody holds on */
    private HoldJob<Integer> hold;
    /** that hold is the interact key's (kept going by the key, not by the use key's repeat) */
    private boolean holdKey;

    public HostageEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 20.0).add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STATE, CAPTIVE);
    }

    public int state() {
        return entityData.get(STATE);
    }

    private void setState(int s) {
        entityData.set(STATE, s);
        refreshDimensions();
        score("#hs_state", s);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STATE.equals(key)) {
            refreshDimensions();
        }
    }

    /** Carried, the hostage is only a token so the carrier's own shots and the doorways ignore it. */
    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return switch (state()) {
            case CARRIED -> EntityDimensions.scalable(0.3f, 0.3f);
            case DOWNED -> EntityDimensions.scalable(0.9f, 0.5f);
            default -> super.getDimensions(pose);
        };
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 6f));
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double d) {
        return false;
    }

    @Override
    public double getMyRidingOffset() {
        return 0.0;
    }

    /**
     * On or off a player: that player's own client must hear of it too. The server tells only the players tracking
     * the carrier, and a player doesn't track itself, so the carrier would see the hostage left on the ground.
     */
    @Override
    public boolean startRiding(Entity vehicle, boolean force) {
        boolean on = super.startRiding(vehicle, force);
        if (on && vehicle instanceof ServerPlayer p && p.connection != null) {
            p.connection.send(new ClientboundSetPassengersPacket(p));
        }
        return on;
    }

    @Override
    public void removeVehicle() {
        Entity was = getVehicle();
        super.removeVehicle();
        if (was instanceof ServerPlayer p && p.connection != null) {
            p.connection.send(new ClientboundSetPassengersPacket(p));
        }
    }

    /** On the shoulder: turned with the carrier's body, on both sides, so the carry sits the same for everyone. */
    @Override
    public void rideTick() {
        super.rideTick();
        if (getVehicle() instanceof LivingEntity v) {
            setYRot(v.yBodyRot);
            yRotO = v.yBodyRotO;
            yBodyRot = v.yBodyRot;
            yBodyRotO = v.yBodyRotO;
            yHeadRot = v.yBodyRot;
            yHeadRotO = v.yBodyRotO;
        }
    }

    private static int teamOf(Entity e) {
        if (e instanceof Player p) {
            Team t = p.getTeam();
            return t == null ? 0 : "red".equals(t.getName()) ? 1 : "blue".equals(t.getName()) ? 2 : 0;
        }
        return e != null && e.getTags().contains("cod_bot") ? 3 : 0;
    }

    private int readScore(String name) {
        if (level() instanceof ServerLevel sl) {
            Scoreboard sb = sl.getScoreboard();
            Objective o = sb.getObjective("cod_var");
            if (o != null && sb.hasPlayerScore(name, o)) {
                return sb.getOrCreatePlayerScore(name, o).getScore();
            }
        }
        return 0;
    }

    private void score(String name, int v) {
        if (level() instanceof ServerLevel sl) {
            Scoreboard sb = sl.getScoreboard();
            Objective o = sb.getObjective("cod_var");
            if (o != null) {
                sb.getOrCreatePlayerScore(name, o).setScore(v);
            }
        }
    }

    /** may handle the hostage now (carry, revive): the attacking side, or anyone when #hs_att is 0 (server side) */
    public static boolean mayCarry(Player p) {
        Scoreboard sb = p.level().getScoreboard();
        Objective o = sb.getObjective("cod_var");
        int att = o != null && sb.hasPlayerScore("#hs_att", o) ? sb.getOrCreatePlayerScore("#hs_att", o).getScore() : 0;
        return att == 0 || teamOf(p) == att;
    }

    /** a player was hurt (SiegeEvents): their hold on the hostage stops */
    public static void actorHurt(Player p) {
        HURT.put(p.getUUID(), p.level().getGameTime());
    }

    /** a player gone (logout): their hurt and hint times go with them */
    public static void forget(Player p) {
        HURT.remove(p.getUUID());
        HINTED.remove(p.getUUID());
    }

    /** the server stopped: no game time of this save may reach the next one (its clock may be lower) */
    public static void clearAll() {
        HURT.clear();
        HINTED.clear();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND || state() == CARRIED || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (level().isClientSide) {
            return InteractionResult.CONSUME;
        }
        int att = readScore("#hs_att");
        if (att != 0 && teamOf(player) != att) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.attackers_only"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.getPassengers().isEmpty()) {
            return InteractionResult.CONSUME;
        }
        long now = level().getGameTime();
        int mode = state() == DOWNED ? REVIVE : player.isShiftKeyDown() ? CARRY : 0;
        if (mode == 0) {
            Long last = HINTED.get(player.getUUID());
            if (last == null || now - last >= 40 || now < last) {
                HINTED.put(player.getUUID(), now);
                player.displayClientMessage(com.portvalkyrie.m6s.match.Lean.controls(player)     // in the mode: the interact key
                        ? Component.translatable("message.m6s.hostage.carry_hint_key", Component.keybind("key.m6s.interact"))
                        : Component.translatable("message.m6s.hostage.carry_hint", Component.keybind("key.sneak"), Component.keybind("key.use")), true);
            }
            return InteractionResult.CONSUME;
        }
        if (hold != null && !hold.player.getUUID().equals(player.getUUID()) && (holdKey || hold.sincePoke() <= 6)) {
            player.displayClientMessage(Component.translatable("message.m6s.hostage.busy"), true);
            return InteractionResult.CONSUME;
        }
        if (hold != null && holdKey) {
            return InteractionResult.CONSUME;      // their own hold by the key is on it already
        }
        if ((hold == null || !hold.player.getUUID().equals(player.getUUID()) || hold.target != mode) && player instanceof ServerPlayer sp) {
            hold = hold(sp, mode, false);
        }
        if (hold != null) {
            hold.poke();
        }
        return InteractionResult.CONSUME;
    }

    /**
     * The interact key held on it (siege/Interact, which has checked the look and the reach): revived when downed,
     * else carried, by whoever may; kept going by the key, with no sneak and no repeat of the use key.
     */
    public void keyHold(ServerPlayer p) {
        if (state() == CARRIED || !isAlive() || !p.getPassengers().isEmpty()) {
            return;
        }
        if (!mayCarry(p)) {
            p.displayClientMessage(Component.translatable("message.m6s.hostage.attackers_only"), true);
        } else if (hold == null) {
            hold = hold(p, state() == DOWNED ? REVIVE : CARRY, true);
        } else if (!hold.player.getUUID().equals(p.getUUID())) {
            p.displayClientMessage(Component.translatable("message.m6s.hostage.busy"), true);
        }
    }

    /** Off the carrier's shoulders, in front of them (the interact key's put-down; the crouch's out of the mode). */
    public void putDown(Player carrier) {
        if (!level().isClientSide && state() == CARRIED && getVehicle() == carrier) {
            drop(carrier, true);
        }
    }

    /**
     * The hold, each tick: still pressing, near, the same item and slot, the hostage as it was, not hurt since it
     * began (and sneaking, to carry; key: the interact key down and still looking at it instead); done when it has run
     * its time. The gauge shows it.
     */
    private HoldJob<Integer> hold(ServerPlayer starter, int mode, boolean key) {
        holdKey = key;
        UUID who = starter.getUUID();
        int state0 = state(), slot = starter.getInventory().selected;
        Item item = starter.getMainHandItem().getItem();
        return HoldJob.gauged(starter, mode, mode == CARRY ? CARRY_TICKS : REVIVE_TICKS, mode == CARRY ? "hostage_carry" : "hostage_revive")
                .check(h -> {
                    ServerPlayer p = current(who);
                    Long hurt = p == null ? null : HURT.get(who);
                    boolean ok = p != null && p.isAlive() && isAlive() && p.level() == level() && p.distanceTo(this) <= 2.5
                            && state() == state0 && p.getInventory().selected == slot && p.getMainHandItem().getItem() == item
                            && (key ? Interact.held(p) && Interact.looksAt(p, position().add(0, getBbHeight() / 2, 0))
                            : h.sincePoke() <= 6 && (mode != CARRY || p.isShiftKeyDown()))
                            && (hurt == null || hurt < h.start || hurt > level().getGameTime());   // later than now: stale (another save's clock)
                    return ok ? null : p == null ? HoldJob.End.DROPPED : HoldJob.End.CANCELLED;
                })
                .ended(e -> {
                    if (e == HoldJob.End.CANCELLED) {
                        HoldJob<Integer> h = hold;
                        h.closeGauge(true);
                        if (h.done() > 0) {
                            current(who).displayClientMessage(Component.translatable(mode == CARRY ? "message.m6s.hostage.carry_cancelled"
                                    : "message.m6s.hostage.revive_cancelled").withStyle(ChatFormatting.GRAY), true);
                        }
                    }
                    hold = null;
                })
                .done(() -> {
                    HoldJob<Integer> h = hold;
                    hold = null;
                    h.closeGauge(false);
                    done(current(who), mode);
                });
    }

    private ServerPlayer current(UUID who) {
        return level().getServer() == null ? null : level().getServer().getPlayerList().getPlayer(who);
    }

    private void tickHold(ServerLevel level) {
        if (hold != null) {
            hold.tick();
        }
    }

    /** the hold has run its time: carried off, or back on its feet */
    private void done(ServerPlayer p, int mode) {
        ServerLevel level = (ServerLevel) level();
        if (mode == CARRY) {
            startRiding(p, true);
            setState(CARRIED);
            sneak = 0;
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.ARMOR_EQUIP_LEATHER, SoundSource.PLAYERS, 1f, 0.8f);
            p.displayClientMessage(Component.translatable("message.m6s.hostage.carried",      // how it is put down: the key, or the crouch
                    Component.keybind(com.portvalkyrie.m6s.match.Lean.controls(p) ? "key.m6s.interact" : "key.sneak")), true);
        } else {
            setHealth(10f);
            bleed = 0;
            setState(CAPTIVE);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.6f, 1.4f);
            p.displayClientMessage(Component.translatable("message.m6s.hostage.revived").withStyle(ChatFormatting.GREEN), true);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            return;
        }
        if (level() instanceof ServerLevel sl) {
            tickHold(sl);
        }
        if (state() == CARRIED) {
            if (!(getVehicle() instanceof Player p) || !p.isAlive() || p.isSpectator() || com.portvalkyrie.m6s.rappel.Rappel.isBleeding(p)) {
                drop(getVehicle(), false);
            } else {
                if (tickCount % 10 == 0) {
                    p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 15, 0, false, false, false));
                }
                if (p.isShiftKeyDown() && !com.portvalkyrie.m6s.match.Lean.controls(p)) {   // in the mode: the interact key (putDown)
                    if (++sneak >= 30) {
                        drop(p, true);
                    }
                } else {
                    sneak = 0;
                }
            }
        }
        if (state() == DOWNED) {
            if (tickCount % 20 == 0 && level() instanceof ServerLevel sl) {
                sl.sendParticles(net.minecraft.core.particles.DustParticleOptions.REDSTONE, getX(), getY() + 0.2, getZ(), 3, 0.3, 0.05, 0.3, 0);
            }
            if (hold == null && --bleed <= 0) {   // someone reviving: the bleeding waits
                hurt(damageSources().generic(), 1000f);
            }
        }
        if (tickCount % 20 == 0 && isAlive() && !dead) {     // dead (die: 4) it never writes again
            score("#hs_state", state());
        }
    }

    /** Put down by the carrier (in front of them), or fallen off a carrier gone, dead or down (at their feet). */
    private void drop(Entity carrier, boolean putDown) {
        setState(DROPPED);
        release(carrier, putDown);
        if (putDown && carrier instanceof LivingEntity l) {
            l.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        }
        sneak = 0;
    }

    /**
     * Off the carrier, standing (or lying, downed) on the ground in front of them or at their feet: the first of a few
     * spots with room for it, let down onto what is under it; failing all, the carrier's feet.
     */
    private void release(Entity carrier, boolean inFront) {
        if (isPassenger()) {
            stopRiding();
        }
        Vec3 base = carrier != null ? carrier.position() : position();
        List<Vec3> tries = new ArrayList<>();
        if (carrier != null && inFront) {
            Vec3 f = carrier.getLookAngle().multiply(1, 0, 1);
            if (f.lengthSqr() > 1e-4) {
                f = f.normalize();
                tries.add(base.add(f.scale(0.8)));
                tries.add(base.add(f.scale(0.4)));
            }
        }
        tries.add(base);
        for (double[] o : new double[][]{{0.35, 0}, {-0.35, 0}, {0, 0.35}, {0, -0.35}}) {
            tries.add(base.add(o[0], 0, o[1]));
        }
        float yaw = carrier != null ? carrier.getYRot() + (inFront ? 180 : 0) : getYRot();
        for (Vec3 at : tries) {
            Vec3 rest = restOn(at);
            if (rest != null) {
                moveTo(rest.x, rest.y, rest.z, yaw, 0);
                return;
            }
        }
        moveTo(base.x, base.y, base.z, yaw, 0);
    }

    /** Its box put at `at` (half a block up, for a step) and let down onto what is under it, within 3 blocks; null if no room or no ground. */
    private Vec3 restOn(Vec3 at) {
        AABB box = getDimensions(getPose()).makeBoundingBox(at.add(0, 0.5, 0));
        if (!level().noCollision(this, box)) {
            return null;
        }
        for (int i = 0; i < 56; i++) {
            AABB lower = box.move(0, -1 / 16.0, 0);
            if (!level().noCollision(this, lower)) {
                return new Vec3(at.x, box.minY, at.z);
            }
            box = lower;
        }
        return null;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isInvulnerableTo(source)) {
            return false;
        }
        if (source.is(DamageTypes.GENERIC_KILL) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurt(source, amount);   // /kill (the datapack's clean-up), the void: really gone, not downed
        }
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.DROWN)
                || source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.FLY_INTO_WALL) || source.is(DamageTypes.STARVE)) {
            return false;
        }
        Entity src = source.getEntity();
        if (state() == CARRIED && src != null && src == getVehicle()) {
            return false;
        }
        int team = teamOf(src);
        if (state() != DOWNED && getHealth() - amount <= 0) {
            killerTeam = team;
            Entity carrier = getVehicle();
            setHealth(10f);
            bleed = 500;
            setState(DOWNED);
            if (carrier != null) {
                release(carrier, false);    // down off the shoulder, at the carrier's feet
            }
            playSound(SoundEvents.PLAYER_HURT, 1f, 0.8f);
            hurtTime = 10;
            return true;
        }
        if (state() == DOWNED && team != 0) {
            killerTeam = team;
        }
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        dead = true;
        if (source.is(DamageTypes.GENERIC_KILL)) {
            return;      // /kill: the datapack clearing it away, not a death in the round (it sets #hs_state itself)
        }
        int team = killerTeam != 0 ? killerTeam : teamOf(source.getEntity());
        score("#hs_kt", team);
        score("#hs_state", 4);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.PLAYER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.PLAYER_DEATH;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("HostageState", state() == CARRIED ? DROPPED : state());
        tag.putInt("Bleed", bleed);
        tag.putInt("KillerTeam", killerTeam);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(STATE, tag.getInt("HostageState"));
        bleed = tag.getInt("Bleed");
        killerTeam = tag.getInt("KillerTeam");
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "pose", 4, s -> s.setAndContinue(pose())));
    }

    /** the state the controller last saw (client; -1 before the first look) and what it plays for it */
    private int animState = -1;
    private RawAnimation animNow = KNEEL;

    /**
     * The state's loop, or on a change of state that has one, its short transition running into the loop: picked up
     * (pick_up, shoulder_settle, then carried), put down off the shoulder (put_down, then stand), revived (revive,
     * then kneel). First seen, or any other change: straight to the loop, over the controller's 4 ticks as before.
     */
    private RawAnimation pose() {
        int now = state();
        if (now != animState) {
            RawAnimation loop = switch (now) {
                case CARRIED -> CARRIED_A;
                case DROPPED -> STAND;
                case DOWNED -> DOWNED_A;
                default -> KNEEL;
            };
            animNow = animState < 0 ? loop
                    : now == CARRIED ? PICKED_UP
                    : now == DROPPED && animState == CARRIED ? PUT_DOWN
                    : now == CAPTIVE && animState == DOWNED ? REVIVED
                    : loop;
            animState = now;
        }
        return animNow;
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
