package com.portvalkyrie.m6s.siege;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The cluster charge's drill tip, out of the far face of a reinforced wall while the charge drills through it
 * ({@link ChargeEntity#DRILLING}): the small part the defenders can shoot or hit (the charge itself is on the other
 * side of the steel). Breaking it breaks the charge, which still gets one grenade through
 * ({@link ChargeEntity#destroyed}). It lasts as long as its charge drills, and is never saved.
 */
public class ClusterDrillEntity extends Entity {
    /** the wall face the charge is on: the tip points the other way */
    private static final EntityDataAccessor<Direction> FACE = SynchedEntityData.defineId(ClusterDrillEntity.class, EntityDataSerializers.DIRECTION);
    /** its box, blocks, and how far its middle stands out of the far face */
    public static final float SIZE = 0.3f;
    public static final double OUT = 0.14;

    @Nullable
    private UUID charge;

    public ClusterDrillEntity(EntityType<? extends ClusterDrillEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** the tip of `c`, straight through the wall from it */
    public static ClusterDrillEntity spawn(ServerLevel level, ChargeEntity c) {
        ClusterDrillEntity e = new ClusterDrillEntity(Siege.CLUSTER_DRILL.get(), level);
        Direction f = c.face();
        e.charge = c.getUUID();
        e.entityData.set(FACE, f);
        Vec3 at = c.farFrame().subtract(new Vec3(f.getStepX(), f.getStepY(), f.getStepZ()).scale(OUT));
        e.setPos(at.x, at.y - SIZE / 2, at.z);
        level.addFreshEntity(e);
        return e;
    }

    public Direction face() {
        return entityData.get(FACE);
    }

    /** the charge it belongs to while that one drills, or null */
    @Nullable
    public ChargeEntity charge() {
        return charge != null && level() instanceof ServerLevel level && level.getEntity(charge) instanceof ChargeEntity c
                && !c.isRemoved() && c.state() == ChargeEntity.DRILLING ? c : null;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(FACE, Direction.NORTH);
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel && charge() == null) {   // through, broken, or its wall is gone
            discard();
        }
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    /** a shot or hit from the other side: the charge is broken (ChargeEntity's own rule of who may) */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return hit(source.getEntity());
    }

    /** `by` breaks the tip, and the charge with it; false when they may not (its own side) */
    public boolean hit(@Nullable Entity by) {
        ChargeEntity c = charge();
        if (!(level() instanceof ServerLevel level) || isRemoved() || c == null || !c.enemy(by)) {
            return false;
        }
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, getX(), getY() + SIZE / 2, getZ(), 10, 0.08, 0.08, 0.08, 0.3);
        c.destroyed(level);
        discard();
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
