package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * Thunderbird's Kona station (R6) on the floor. When it is ready it treats ONE ally at a time: the one within
 * {@link #RANGE} blocks it can see (no wall or floor between), alive, not downed and below their maximum health (which
 * includes Rook's plate), the lowest on health first, then the nearest. Treating gives {@link #HEAL_DISPLAY} points on
 * the 100-point scale at once, never past the maximum, and the station is then down for {@link #COOLDOWN} ticks.
 * Never an enemy, the hostage (not a player), a spectator, or anyone in another level.
 * <p>
 * The four numbers are the user's accepted defaults, not measurements of Siege. Downed players (PlayerRevive's
 * bleeding) are passed over: the station does not get anyone up.
 * <p>
 * Whose it is and how it breaks are the signal disruptor's rules (one bullet or hit from the other side, any blast).
 * Its owner takes it back up ({@link Kona}); what is left of its cooldown goes onto the item and comes back with it,
 * so putting it down again never resets it. A destroyed one leaves nothing to take up.
 */
public class KonaEntity extends Entity {
    /** how far it treats, blocks (from its top to the middle of the player) */
    public static final double RANGE = 4.0;
    /** what one treatment gives, on the 100-point scale (ArmorPlates.DISPLAY_PER_HP of those to one hp: 6 hp) */
    public static final int HEAL_DISPLAY = 30;
    public static final float HEAL = (float) HEAL_DISPLAY / ArmorPlates.DISPLAY_PER_HP;
    /** ticks it is down after treating someone: 35 s */
    public static final int COOLDOWN = 35 * 20;
    /** ticks after it is set down before it can treat: its Deploy clip's last hit (Cues.KONA_SET) */
    public static final int ARM = 20;
    /** how often a ready one looks for someone, ticks */
    private static final int LOOK = 5;
    /** ticks after a treatment its Deactivate clip plays and its lamp goes from the flash to the cooling colour */
    public static final int SETTLE = 22;

    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(KonaEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(KonaEntity.class, EntityDataSerializers.STRING);
    /** the game time it is ready again at (0: ready now); clients read it for the lamp, the look-at line and the coming-back-up clip */
    private static final EntityDataAccessor<Long> READY_AT = SynchedEntityData.defineId(KonaEntity.class, EntityDataSerializers.LONG);
    /** the game time of its last treatment (0: none yet): the lamp's flash */
    private static final EntityDataAccessor<Long> TREATED_AT = SynchedEntityData.defineId(KonaEntity.class, EntityDataSerializers.LONG);

    /** the game time its Deactivate clip is due at (0: none) */
    private long settleAt;

    public KonaEntity(EntityType<? extends KonaEntity> type, Level level) {
        super(type, level);
    }

    /** cooldown: ticks of cooldown the item carried (Kona.cooldown); never less than ARM */
    public static KonaEntity place(ServerLevel level, Vec3 at, ServerPlayer owner, int cooldown) {
        KonaEntity e = new KonaEntity(Siege.KONA.get(), level);
        e.setPos(at);
        e.setYRot(owner.getYRot());
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        Team t = owner.getTeam();
        e.entityData.set(TEAM, t == null ? "" : t.getName());
        e.entityData.set(READY_AT, level.getGameTime() + Math.max(ARM, cooldown));
        level.addFreshEntity(e);
        return e;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(TEAM, "");
        entityData.define(READY_AT, 0L);
        entityData.define(TREATED_AT, 0L);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public String team() {
        return entityData.get(TEAM);
    }

    /** ticks until it can treat again (0: ready) */
    public int remaining() {
        long at = entityData.get(READY_AT);
        return at == 0 ? 0 : (int) Math.max(0, Math.min(Integer.MAX_VALUE, at - level().getGameTime()));
    }

    /** ticks since it last treated someone, or -1 */
    public int sinceTreated() {
        long at = entityData.get(TREATED_AT);
        return at == 0 ? -1 : (int) Math.max(0, Math.min(Integer.MAX_VALUE, level().getGameTime() - at));
    }

    /** not on the placer's side (JammerEntity.enemy's rule) */
    public boolean enemy(@Nullable Entity e) {
        return Placed.enemy(e, owner(), team());
    }

    /** on its side: its placer (while still on the team it went down for), or anyone on that scoreboard team */
    public boolean ally(Player p) {
        return !enemy(p);
    }

    /** where it treats from: just above its box */
    private Vec3 top() {
        return position().add(0, 0.28, 0);
    }

    private boolean sees(Vec3 to) {
        return level().clip(new ClipContext(top(), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    /** `p` could be treated now: an ally, here, alive, up, hurt, near and in sight (their middle or their eyes) */
    private boolean treatable(ServerPlayer p) {
        if (p.level() != level() || !p.isAlive() || p.isSpectator() || !ally(p) || Rappel.isBleeding(p)
                || p.getHealth() >= p.getMaxHealth() - 0.01f) {
            return false;
        }
        Vec3 mid = p.position().add(0, p.getBbHeight() / 2, 0);
        return mid.distanceTo(top()) <= RANGE && (sees(mid) || sees(p.getEyePosition()));
    }

    /** the one it would treat now: the lowest on health, then the nearest, then by id (always the same answer); or null */
    @Nullable
    private ServerPlayer target(ServerLevel level) {
        ServerPlayer best = null;
        for (ServerPlayer p : level.players()) {
            if (!treatable(p)) {
                continue;
            }
            if (best == null) {
                best = p;
                continue;
            }
            int c = Float.compare(p.getHealth(), best.getHealth());
            if (c == 0) {
                c = Double.compare(p.distanceToSqr(this), best.distanceToSqr(this));
            }
            if (c == 0) {
                c = p.getUUID().compareTo(best.getUUID());
            }
            if (c < 0) {
                best = p;
            }
        }
        return best;
    }

    /** one treatment: the health at once (to the maximum at most), the cooldown, its Activated clip, a line of sparks to them */
    private void treat(ServerLevel level, ServerPlayer p) {
        long now = level.getGameTime();
        p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + HEAL));
        entityData.set(READY_AT, now + COOLDOWN);
        entityData.set(TREATED_AT, now);
        settleAt = now + SETTLE;
        level.playSound(null, getX(), getY() + 0.2, getZ(), M6S.S17_KONA_ACTIVATED.get(), SoundSource.PLAYERS, 1f, 1f);
        Vec3 from = top(), to = p.position().add(0, p.getBbHeight() * 0.6, 0);
        int n = Math.max(2, (int) (from.distanceTo(to) * 4));
        for (int i = 1; i <= n; i++) {
            Vec3 at = from.lerp(to, i / (double) n);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, at.x, at.y, at.z, 1, 0.02, 0.02, 0.02, 0);
        }
        level.sendParticles(ParticleTypes.HEART, to.x, to.y + 0.5, to.z, 3, 0.25, 0.15, 0.25, 0);
    }

    @Override
    public void tick() {
        super.tick();
        if (!onGround()) {             // the floor under it went
            setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            move(MoverType.SELF, getDeltaMovement());
        }
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        if (settleAt != 0 && now >= settleAt) {
            settleAt = 0;
            level.playSound(null, getX(), getY() + 0.2, getZ(), M6S.S17_KONA_DEACTIVATE.get(), SoundSource.PLAYERS, 1f, 1f);
        }
        long at = entityData.get(READY_AT);
        if (at != 0 && now >= at) {
            entityData.set(READY_AT, 0L);
            at = 0;
        }
        // (no new treatment while its owner is taking it up: Kona.picking)
        if (at == 0 && tickCount % LOOK == 0 && !Kona.picking(this)) {
            ServerPlayer p = target(level);
            if (p != null) {
                treat(level, p);
            }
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

    /** broken (quiet: no sound, the hard breach has only the user's): sparks, its Destruction clip, and nothing left to take up */
    public void destroyed(boolean quiet) {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.2, getZ(), 12, 0.12, 0.1, 0.12, 0.2);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.2, getZ(), 6, 0.1, 0.05, 0.1, 0.01);
            if (!quiet) {
                level.playSound(null, getX(), getY(), getZ(), M6S.S17_KONA_DESTRUCTION.get(), SoundSource.PLAYERS, 1f, 1f);
            }
            discard();
        }
    }

    /** out of the hostage mode's keys: its owner sneaks and holds right click on it to take it up (Kona times it) */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!player.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer p) {
            Kona.pick(this, p, false);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        entityData.set(TEAM, tag.getString("Team"));
        int left = tag.getInt("Cooldown");
        entityData.set(READY_AT, left > 0 ? level().getGameTime() + left : 0L);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putString("Team", team());
        tag.putInt("Cooldown", remaining());
    }
}
