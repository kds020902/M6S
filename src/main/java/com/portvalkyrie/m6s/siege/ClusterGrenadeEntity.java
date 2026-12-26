package com.portvalkyrie.m6s.siege;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * One of the cluster charge's grenades (R6's Fuze pucks): launched out of the wall's far face by
 * {@link ChargeEntity}, it falls, bounces off floors and walls (losing speed each time) and goes off {@link #FUSE}
 * ticks after its launch with what one bomblet always did ({@link ChargeEntity#bomblet}): everyone in reach is hurt,
 * the placer's own side and the hostage too. Nothing stops it once it is out. Both sides run the flight (the server's
 * is the one that counts); only the server sets it off.
 */
public class ClusterGrenadeEntity extends Entity {
    /** launch to blast, ticks */
    public static final int FUSE = 40;      // 2 s (the user, 2026-11-16: a second later)
    /** each tick: this much down, then this much of the speed kept */
    public static final double GRAVITY = 0.04, DRAG = 0.98;
    /** a bounce: this much of the speed into the surface comes back, this much along it is kept */
    public static final double BOUNCE = 0.45, SLIDE = 0.75;
    /** the puck's box, blocks */
    public static final float SIZE = 0.2f;

    @Nullable
    private UUID owner;
    private int fuse = FUSE;

    public ClusterGrenadeEntity(EntityType<? extends ClusterGrenadeEntity> type, Level level) {
        super(type, level);
    }

    /** a grenade whose middle starts at `from`, moving at `velocity` (blocks a tick), for the charge's placer */
    public static ClusterGrenadeEntity launch(ServerLevel level, Vec3 from, Vec3 velocity, @Nullable UUID owner) {
        ClusterGrenadeEntity e = new ClusterGrenadeEntity(Siege.CLUSTER_GRENADE.get(), level);
        e.owner = owner;
        e.setPos(from.x, from.y - SIZE / 2, from.z);
        e.setDeltaMovement(velocity);
        level.addFreshEntity(e);
        return e;
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    public void tick() {
        super.tick();
        Vec3 v = getDeltaMovement().add(0, -GRAVITY, 0);
        Vec3 before = position();
        move(MoverType.SELF, v);
        Vec3 moved = position().subtract(before);
        boolean bx = Math.abs(moved.x - v.x) > 1e-5, by = Math.abs(moved.y - v.y) > 1e-5, bz = Math.abs(moved.z - v.z) > 1e-5;
        if (bx || by || bz) {          // off a wall or the floor: back out of it slower, and slower along it
            v = new Vec3(bx ? -v.x * BOUNCE : v.x * SLIDE, by ? -v.y * BOUNCE : v.y * SLIDE, bz ? -v.z * BOUNCE : v.z * SLIDE);
        }
        setDeltaMovement(v.scale(DRAG));
        if (level() instanceof ServerLevel level) {
            if (--fuse <= 0) {
                ChargeEntity.bomblet(level, this, owner, position().add(0, SIZE / 2, 0));
                discard();
            }
        } else if (tickCount % 2 == 0) {
            level().addParticle(ParticleTypes.SMOKE, getX(), getY() + SIZE / 2, getZ(), 0, 0.01, 0);
        }
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    /** no footsteps or vibrations of its own as it slides: its sounds are the charge's clips */
    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.NONE;
    }

    /** the client flies it too: it starts with the launch speed */
    @Override
    public void recreateFromPacket(net.minecraft.network.protocol.game.ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        setDeltaMovement(packet.getXa(), packet.getYa(), packet.getZa());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            owner = tag.getUUID("Owner");
        }
        fuse = tag.contains("Fuse") ? tag.getInt("Fuse") : FUSE;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (owner != null) {
            tag.putUUID("Owner", owner);
        }
        tag.putInt("Fuse", fuse);
    }
}
