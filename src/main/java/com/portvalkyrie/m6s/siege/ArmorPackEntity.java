package com.portvalkyrie.m6s.siege;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Rook's armour pack (R6) on the floor: the bag, its cover open, {@link ArmorPlates#PLATES} plates in it when it is put
 * down. Who may take one, what a plate does and how long taking it takes is {@link ArmorPlates}'s; this is the thing
 * itself: how many are left (synced: the prompt and the bag's look read it), whose it is, and how it breaks. It breaks
 * as the signal disruptor does: one bullet or hit from the other side, or any blast. It is never picked back up and
 * never refilled; plates already taken stay taken when it is destroyed.
 */
public class ArmorPackEntity extends Entity {
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(ArmorPackEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(ArmorPackEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> PLATES = SynchedEntityData.defineId(ArmorPackEntity.class, EntityDataSerializers.INT);

    public ArmorPackEntity(EntityType<? extends ArmorPackEntity> type, Level level) {
        super(type, level);
    }

    /**
     * Put down by `owner`, full; then, as part of putting it down, the owner's own plate (the same grant a hold ends
     * in, with the same checks: none if they had theirs this round already), so it shows one fewer at once.
     */
    public static ArmorPackEntity place(ServerLevel level, Vec3 at, ServerPlayer owner) {
        ArmorPackEntity e = new ArmorPackEntity(Siege.ARMOR_PACK.get(), level);
        e.setPos(at);
        e.setYRot(owner.getYRot());
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        Team t = owner.getTeam();
        e.entityData.set(TEAM, t == null ? "" : t.getName());
        e.entityData.set(PLATES, ArmorPlates.PLATES);
        level.addFreshEntity(e);
        ArmorPlates.grant(owner, e);
        return e;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(TEAM, "");
        entityData.define(PLATES, ArmorPlates.PLATES);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public String team() {
        return entityData.get(TEAM);
    }

    /** plates left in it */
    public int plates() {
        return entityData.get(PLATES);
    }

    /** one plate out (the server's, from ArmorPlates.grant alone); false when there is none */
    boolean takeOne() {
        int n = plates();
        if (level().isClientSide || isRemoved() || n <= 0) {
            return false;
        }
        entityData.set(PLATES, n - 1);
        return true;
    }

    /** not on the placer's side (JammerEntity.enemy's rule) */
    public boolean enemy(@Nullable Entity e) {
        return Placed.enemy(e, owner(), team());
    }

    @Override
    public void tick() {
        super.tick();
        if (!onGround()) {             // the floor under it went
            setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            move(MoverType.SELF, getDeltaMovement());
        }
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    /** 방탄 속성이 없으므로 총알·폭발·적 근접에 파괴됨 */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level() instanceof ServerLevel && !isRemoved() && Placed.breaks(source, this::enemy)) {
            destroyed();
            return true;
        }
        return false;
    }

    /** broken: a puff of dust and scraps, and no sound (the selected set has no clip of the pack being destroyed) */
    public void destroyed() {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.15, getZ(), 10, 0.25, 0.08, 0.12, 0.02);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.15, getZ(), 6, 0.2, 0.05, 0.1, 0.01);
            discard();
        }
    }

    /** out of the hostage mode's keys: sneak and hold right click on it to take a plate (ArmorPlates times it on the shared gauge) */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer p) {
            ArmorPlates.take(this, p, false);
        }
        return InteractionResult.CONSUME;
    }

    /** its open cover stands above its box (client/KitRenderer) */
    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(0.3, 0.45, 0.3);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        entityData.set(TEAM, tag.getString("Team"));
        entityData.set(PLATES, tag.contains("Plates") ? Mth.clamp(tag.getInt("Plates"), 0, ArmorPlates.PLATES) : ArmorPlates.PLATES);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putString("Team", team());
        tag.putInt("Plates", plates());
    }
}
