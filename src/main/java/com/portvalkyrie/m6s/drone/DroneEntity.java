package com.portvalkyrie.m6s.drone;

import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * R6's drone: a little two-wheeled rover with a camera eye and an antenna. Its owner drives it from the camera
 * (Drones on the server, DroneClient on the client); the server moves it from the owner's input. Bullets hit
 * it (TACZ picks any pickable, living entity): any hit at all and it pops.
 */
public class DroneEntity extends LivingEntity {
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(DroneEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    /** in an enemy jammer's field right now (siege/Jammer; worked out every tick, never saved): its camera shows static */
    private static final EntityDataAccessor<Boolean> JAMMED = SynchedEntityData.defineId(DroneEntity.class, EntityDataSerializers.BOOLEAN);
    /** 트위치 감전 드론 여부 (클라이언트 렌더러 모델 분기용) */
    private static final EntityDataAccessor<Boolean> SHOCK = SynchedEntityData.defineId(DroneEntity.class, EntityDataSerializers.BOOLEAN);
    /** blocks per tick-ish (vanilla ground physics): about 7 blocks/s flat out */
    public static final double SPEED = 0.16;
    private static final int JUMP_COOLDOWN = 30;
    /**
     * The throw (right click with the item, Drones.deploy), between the pack's two throwables. Read from their jars:
     * Superb Warfare's C4 leaves the hand at 0.5 blocks/tick along the look, falls 0.05/tick^2 with 0.99 drag a tick;
     * LesRaisins Tactical's M67 grenade at 1.1 (initial_speed, shootFromRotation), 0.07 gravity, 0.99 drag. Flat from
     * the eye that is about 4.3 blocks (C4) and 8.5 (grenade); at 30 degrees up 6.4 and 16.6. The drone: 6.2 and 11.5.
     */
    public static final double THROW_SPEED = 0.8;
    public static final double THROW_GRAVITY = 0.06;
    public static final double THROW_DRAG = 0.99;
    /** what is left of the speed into a wall; of the fall off the floor (and of the slide along it) at a bounce */
    private static final double WALL_BOUNCE = 0.35;
    private static final double FLOOR_BOUNCE = 0.3;
    private static final double FLOOR_SLIDE = 0.6;
    /** falling slower than this onto the floor, it stays down: it has settled */
    private static final double SETTLE_SPEED = 0.12;
    /** it switches on after this long in the air whatever happens (stuck on a ledge, in water) */
    private static final int MAX_FLIGHT = 60;
    /**
     * The selected set's sounds (2026-11-16), each a High and a Low event in the original. A thrown drone's knock on a
     * wall or bounce off the floor (GDrone_Impact): High from this speed into the surface, blocks a tick. A driven
     * drone coming down from a hop or off a ledge (GDrone_Land): nothing under LAND_MIN blocks of fall (a step, a
     * slab), High from LAND_HIGH.
     */
    private static final double IMPACT_MIN = 0.05, IMPACT_HIGH = 0.4;
    private static final float LAND_MIN = 0.6f, LAND_HIGH = 2f;

    float inForward;
    float inStrafe;
    boolean inJump;
    float inYaw;
    float inPitch;
    /** game time of the last input from the owner; stale input stops the wheels */
    long inputAt = Long.MIN_VALUE;
    private int jumpCooldown;
    private int orphanTicks;
    /** in the air after a throw (server only): its own arc and bounces, then it settles and switches on (Drones.landed) */
    private boolean thrown;
    private int flightTicks;

    public DroneEntity(EntityType<? extends DroneEntity> type, Level level) {
        super(type, level);
        setMaxUpStep(0.5f);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes().add(Attributes.MAX_HEALTH, 12.0).add(Attributes.MOVEMENT_SPEED, SPEED)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.4);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(OWNER, Optional.empty());
        entityData.define(JAMMED, false);
        entityData.define(SHOCK, false);
    }

    public boolean isShock() {
        return entityData.get(SHOCK);
    }

    public void setShock(boolean shock) {
        entityData.set(SHOCK, shock);
    }

    /** its signal is jammed: it won't move, scan or ping until it is out of the field (or the jammer is gone) */
    public boolean jammed() {
        return entityData.get(JAMMED);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public void setOwner(UUID id) {
        entityData.set(OWNER, Optional.ofNullable(id));
    }

    public boolean ownedBy(Player p) {
        return p.getUUID().equals(owner());
    }

    /** Where the camera looks: the owner's mouse look while driving. */
    public Vec3 lookVector() {
        return Vec3.directionFromRotation(getXRot(), getYRot());
    }

    void input(float forward, float strafe, boolean jump, float yaw, float pitch) {
        if (!Float.isFinite(forward) || !Float.isFinite(strafe) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return;     // a NaN or infinity would stick in its position and rotation: the packet is dropped
        }
        inForward = Math.max(-1, Math.min(1, forward));
        inStrafe = Math.max(-1, Math.min(1, strafe));
        inJump = jump;
        inYaw = yaw;
        inPitch = Math.max(-90, Math.min(30, pitch));
        inputAt = level().getGameTime();
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel sl) {
            UUID o = owner();
            ServerPlayer p = o == null ? null : sl.getServer().getPlayerList().getPlayer(o);
            orphanTicks = p == null || p.level() != level() ? orphanTicks + 1 : 0;
            boolean jam = com.portvalkyrie.m6s.siege.Jammer.blocks(this, p);   // the one test: electronic (the tag) and in an enemy field
            if (jam != jammed()) {
                entityData.set(JAMMED, jam);
            }
            if (orphanTicks > 40) {   // owner gone (left, other dimension, server restart)
                discard();
            }
        }
    }

    /** thrown off at this velocity (blocks/tick): it flies its arc until it settles */
    void launch(Vec3 velocity) {
        thrown = true;
        flightTicks = 0;
        setMaxUpStep(0);        // no stepping up onto a ledge mid-flight: it bounces off
        setDeltaMovement(velocity);
    }

    @Override
    public void travel(Vec3 input) {
        if (!thrown || level().isClientSide) {
            super.travel(input);
            return;
        }
        Vec3 v = getDeltaMovement();
        Vec3 from = position();
        move(net.minecraft.world.entity.MoverType.SELF, v);
        Vec3 moved = position().subtract(from);
        double vx = v.x, vy = v.y, vz = v.z;
        double knock = 0;                     // the speed it met a surface at this tick (its settling is not one: Drones.landed)
        if (horizontalCollision) {            // off a wall: back the other way, slower
            if (Math.abs(moved.x - v.x) > 1.0E-4) {
                knock = Math.max(knock, Math.abs(v.x));
                vx = -vx * WALL_BOUNCE;
            }
            if (Math.abs(moved.z - v.z) > 1.0E-4) {
                knock = Math.max(knock, Math.abs(v.z));
                vz = -vz * WALL_BOUNCE;
            }
        }
        boolean settled = false;
        if (verticalCollision) {
            if (v.y < 0) {
                if (-v.y > SETTLE_SPEED) {    // a bounce off the floor
                    knock = Math.max(knock, -v.y);
                    vy = -v.y * FLOOR_BOUNCE;
                    vx *= FLOOR_SLIDE;
                    vz *= FLOOR_SLIDE;
                } else {
                    settled = true;
                }
            } else {
                vy = 0;                       // a ceiling
            }
        }
        if (knock >= IMPACT_MIN) {             // GDrone_Impact_High or _Low: a layer of one clip and one of five
            boolean high = knock >= IMPACT_HIGH;
            level().playSound(null, getX(), getY(), getZ(), (high ? com.portvalkyrie.m6s.M6S.S17_DRONE_IMPACT_HIGH_A
                    : com.portvalkyrie.m6s.M6S.S17_DRONE_IMPACT_LOW_A).get(), SoundSource.PLAYERS, 0.7f, 1f);
            level().playSound(null, getX(), getY(), getZ(), (high ? com.portvalkyrie.m6s.M6S.S17_DRONE_IMPACT_HIGH_B
                    : com.portvalkyrie.m6s.M6S.S17_DRONE_IMPACT_LOW_B).get(), SoundSource.PLAYERS, 0.7f, 1f);
        }
        if (settled || ++flightTicks > MAX_FLIGHT) {
            thrown = false;
            setMaxUpStep(0.5f);
            setDeltaMovement(vx * 0.3, Math.min(0, vy), vz * 0.3);   // the wheels' own friction takes the rest
            calculateEntityAnimation(false);
            Drones.landed(this);
            return;
        }
        setDeltaMovement(vx * THROW_DRAG, vy * THROW_DRAG - THROW_GRAVITY, vz * THROW_DRAG);
        calculateEntityAnimation(false);
    }

    @Override
    public void aiStep() {
        boolean driven = !thrown && !level().isClientSide && level().getGameTime() - inputAt <= 4 && !jammed() && Drones.controlledBy(this) != null;
        if (driven) {
            setYRot(inYaw);
            yBodyRot = inYaw;
            yHeadRot = inYaw;
            setXRot(inPitch);
            xxa = inStrafe;
            zza = inForward;
            if (inJump && onGround() && jumpCooldown == 0) {
                // 시선 피치(-90 위 ~ +30 아래)에 따라 점프 높이와 전방 도약을 조절함 (R6 드론 물리)
                double up = Math.max(0.0, -inPitch) / 90.0;
                double down = Math.max(0.0, inPitch) / 30.0;
                double vy = 0.42 + 0.26 * up - 0.14 * down;
                double horiz = 0.34 * Math.cos(Math.toRadians(Math.max(0.0, -inPitch))) * (1.0 - 0.5 * down);
                double yawRad = Math.toRadians(inYaw);
                Vec3 cur = getDeltaMovement();
                setDeltaMovement(cur.x - Math.sin(yawRad) * horiz, vy, cur.z + Math.cos(yawRad) * horiz);
                hasImpulse = true;
                jumpCooldown = JUMP_COOLDOWN;
                playSound((getPersistentData().getBoolean("m6sShock") ? com.portvalkyrie.m6s.M6S.SHOCK_JUMP : com.portvalkyrie.m6s.M6S.DRONE_JUMP).get(), 0.6f, 0.95f + random.nextFloat() * 0.1f);
            }
        } else if (!level().isClientSide) {
            xxa = 0;
            zza = 0;
        }
        if (jumpCooldown > 0) {
            jumpCooldown--;
        }
        setSpeed((float) getAttributeValue(Attributes.MOVEMENT_SPEED));
        jumping = false;
        super.aiStep();
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || !ownedBy(player)) {
            return InteractionResult.PASS;
        }
        if (!level().isClientSide) {
            pickUp(player);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    /** picked back up by its owner (sneak + right click; in the hostage mode the interact key held on it, siege/Interact) */
    public void pickUp(Player player) {
        if (level().isClientSide || isRemoved() || !ownedBy(player)) {
            return;
        }
        ItemStack back = new ItemStack(getPersistentData().getBoolean("m6sShock") ? Siege.SHOCK.get() : Siege.DRONE_ITEM.get());
        if (back.is(Siege.SHOCK.get())) {
            var data = getPersistentData();
            for (String key : new String[]{"Refill", "FireAt", "sg"}) {
                if (data.contains(key)) back.getOrCreateTag().put(key, data.get(key).copy());
            }
        }
        if (!player.getInventory().add(back)) {
            player.drop(back, false);
        }
        Drones.release(this);
        playSound(SoundEvents.ITEM_PICKUP, 0.8f, 0.8f);
        discard();
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel sl) {
            Vec3 c = position().add(0, 0.15, 0);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y, c.z, 14, 0.15, 0.1, 0.15, 0.25);
            sl.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 6, 0.1, 0.1, 0.1, 0.02);
            sl.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 1, 0, 0, 0, 0);
            sl.playSound(null, c.x, c.y, c.z, SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 0.8f);
            sl.playSound(null, c.x, c.y, c.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 0.5f, 1.6f);
            // the selected set's GDrone_Deactivate (in the original it also stops the drone's every loop), with what was there
            sl.playSound(null, c.x, c.y, c.z, com.portvalkyrie.m6s.M6S.S17_DRONE_DEACTIVATE.get(), SoundSource.PLAYERS, 1f, 1f);
            Drones.destroyed(this);
        }
    }

    /** gone at once, no tipping-over death animation */
    @Override
    protected void tickDeath() {
        if (!level().isClientSide && !isRemoved()) {
            remove(RemovalReason.KILLED);
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) {
            Drones.release(this);
        }
        super.remove(reason);
    }

    /**
     * No fall damage. A driven drone coming down (a hop, a ledge): the selected set's GDrone_Land, High or Low by the
     * fall, its two random groups together. Never the throw: its bounces are GDrone_Impact (travel) and where it comes
     * to rest the user's own clip (Drones.landed).
     */
    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        if (!level().isClientSide && !thrown && isAlive() && distance >= LAND_MIN) {
            boolean high = distance >= LAND_HIGH;
            level().playSound(null, getX(), getY(), getZ(), (high ? com.portvalkyrie.m6s.M6S.S17_DRONE_LAND_HIGH_A
                    : com.portvalkyrie.m6s.M6S.S17_DRONE_LAND_LOW_A).get(), SoundSource.PLAYERS, 0.7f, 1f);
            level().playSound(null, getX(), getY(), getZ(), (high ? com.portvalkyrie.m6s.M6S.S17_DRONE_LAND_HIGH_B
                    : com.portvalkyrie.m6s.M6S.S17_DRONE_LAND_LOW_B).get(), SoundSource.PLAYERS, 0.7f, 1f);
        }
        return false;
    }

    /** One hit of anything (bullet, melee, blast, fire, a mine) and it is gone; falls and squeezing don't count. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || amount <= 0 || isInvulnerableTo(source) || isDeadOrDying()
                || source.is(net.minecraft.tags.DamageTypeTags.IS_FALL) || source.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL)
                || source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)) {
            return false;
        }
        invulnerableTime = 0;
        return super.hurt(source, getMaxHealth() * 100f);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.IRON_GOLEM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.ITEM_BREAK;
    }

    @Override
    protected float getSoundVolume() {
        return 0.5f;
    }

    @Override
    public float getVoicePitch() {
        return 1.8f;
    }

    @Override
    public Iterable<ItemStack> getArmorSlots() {
        return List.of();
    }

    @Override
    public ItemStack getItemBySlot(EquipmentSlot slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
    }

    @Override
    public HumanoidArm getMainArm() {
        return HumanoidArm.RIGHT;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        UUID o = owner();
        if (o != null) {
            tag.putUUID("Owner", o);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("Owner")) {
            setOwner(tag.getUUID("Owner"));
        }
        if (getPersistentData().getBoolean("m6sShock")) {
            setShock(true);
        }
    }
}
