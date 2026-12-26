package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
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
 * Mute's signal disruptor (R6) on the floor: a small box with four aerials and a blinking lamp, humming quietly. What
 * it does to the other side's drones is {@link Jammer}'s (worked out from where the jammers are each tick: nothing is
 * kept on a drone, so one that is killed, picked up or moved leaves nothing behind). The other side breaks it with one
 * bullet or hit, anyone's explosion does; its placer, a defender or a creative player picks it back up.
 */
public class JammerEntity extends Entity {
    /** who put it down and their team then (clients show its field to that side only; entity tags are not synced) */
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(JammerEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(JammerEntity.class, EntityDataSerializers.STRING);

    public JammerEntity(EntityType<? extends JammerEntity> type, Level level) {
        super(type, level);
    }

    public static JammerEntity place(ServerLevel level, Vec3 at, ServerPlayer owner) {
        JammerEntity e = new JammerEntity(Siege.JAMMER.get(), level);
        e.setPos(at);
        e.setYRot(owner.getYRot());
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        Team t = owner.getTeam();
        e.entityData.set(TEAM, t == null ? "" : t.getName());
        level.addFreshEntity(e);
        level.playSound(null, at.x, at.y, at.z, M6S.JAMMER_ON.get(), SoundSource.PLAYERS, 0.6f, 1.4f);
        return e;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(TEAM, "");
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    /** the placer's team's name when it went down ("" for none, or a summoned one: then it is everyone's enemy) */
    public String team() {
        return entityData.get(TEAM);
    }

    /**
     * Not on the placer's side: anyone but the placer whose scoreboard team is not the jammer's (as the charges and
     * the mine tell sides apart). Nobody at all (a drone whose owner is gone) counts as the other side. The placer
     * too once they are on another team than it went down for (the map tour's side switch: one player tries both).
     */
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
            destroyed(false);
            return true;
        }
        return false;
    }

    /** broken: a puff of sparks (quiet: no sound, the hard breach has only the user's) */
    public void destroyed(boolean quiet) {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 12, 0.12, 0.1, 0.12, 0.2);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.2, getZ(), 6, 0.1, 0.05, 0.1, 0.01);
            if (!quiet) {
                level.playSound(null, getX(), getY(), getZ(), M6S.JAMMER_OFF.get(), SoundSource.PLAYERS, 0.8f, 1.3f);
            }
            discard();
        }
    }

    /** sneak and hold right click on it: picked back up (Jammer times it on the shared gauge) */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        Jammer.interact(this, player);
        return InteractionResult.CONSUME;
    }

    /** its field's ring is drawn from it (GadgetRenderer): in view whenever the ring is */
    @Override
    public AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(Jammer.RADIUS, 0.5, Jammer.RADIUS);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        entityData.set(TEAM, tag.getString("Team"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putString("Team", team());
    }
}
