package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.drone.DroneEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.minecraftforge.network.NetworkHooks;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 시즈 철조망(Barbed Wire, Y9S2 사양):
 * - 바닥에 넓게 펼쳐지는 콘서티나 철조망(반경 0.95칸, 높이 0.36칸).
 * - 적 플레이어·적 AI가 안에서 이동하면 속도 약 50% 감소 + 달리기 해제 + 금속 긁힘 소리 + 이동 1초당 1.0 HP(5/100) 피해.
 * - 완전히 멈춰 서 있으면 피해와 소리가 발생하지 않음. 아군(수비팀)과 인질은 자유 통과.
 * - 총알은 통과하며 파괴 불가. 근접 공격 2타, 슬렛지 망치 1타, 폭발물 1타에 파괴됨.
 */
public class BarbedWireEntity extends Entity {
    /** 2칸 문(폭 2.0칸) 전체를 빈틈없이 덮도록 반경 1.15칸(지름 2.3칸) */
    public static final double RADIUS = 1.15;
    public static final float HEIGHT = 0.36f;
    private static final double MOVE_THRESHOLD_SQ = 0.015 * 0.015;
    private static final int DAMAGE_TICKS = 20;
    private static final float DAMAGE_AMOUNT = 1.0f; // 시즈 5/100 (마크 20HP 기준 1.0)

    private static final EntityDataAccessor<Optional<UUID>> OWNER =
            SynchedEntityData.defineId(BarbedWireEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> TEAM =
            SynchedEntityData.defineId(BarbedWireEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> HITS =
            SynchedEntityData.defineId(BarbedWireEntity.class, EntityDataSerializers.INT);

    // 서버 전용: 철조망 안에서 이동 중인 엔티티별 누적 이동 틱 및 직전 위치
    private final Map<UUID, Integer> moveTicks = new HashMap<>();
    private final Map<UUID, Vec3> lastPos = new HashMap<>();

    public BarbedWireEntity(EntityType<? extends BarbedWireEntity> type, Level level) {
        super(type, level);
    }

    public static BarbedWireEntity place(ServerLevel level, Vec3 at, Player owner) {
        BarbedWireEntity e = new BarbedWireEntity(Siege.BARBED_WIRE.get(), level);
        e.setPos(at.x, at.y, at.z);
        e.setYRot(owner.getYRot());
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        Team t = owner.getTeam();
        e.entityData.set(TEAM, t == null ? "" : t.getName());
        e.entityData.set(OPENED, level.getGameTime());
        if (!level.addFreshEntity(e)) return null;
        level.playSound(null, at.x, at.y, at.z, com.portvalkyrie.m6s.M6S.WIRE_OPEN.get(), SoundSource.BLOCKS, 0.9f, 1f);
        return e;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(TEAM, "");
        entityData.define(HITS, 0);
        entityData.define(OPENED, -1L);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public String team() {
        return entityData.get(TEAM);
    }

    public int hits() {
        return entityData.get(HITS);
    }

    public boolean enemy(@Nullable Entity e) {
        if (e == null || e instanceof HostageEntity || e.isSpectator()) {
            return false;
        }
        if (e instanceof Player p && p.isCreative()) {
            return false;
        }
        Team t = e.getTeam();
        if (e.getUUID().equals(owner())) {
            return !team().isEmpty() && t != null && !team().equals(t.getName());
        }
        return team().isEmpty() || t == null || !team().equals(t.getName());
    }

    private static final EntityDataAccessor<Long> OPENED =
            SynchedEntityData.defineId(BarbedWireEntity.class, EntityDataSerializers.LONG);

    public float opening(float pt) {
        long start = entityData.get(OPENED);
        return start < 0 ? 1 : net.minecraft.util.Mth.clamp((level().getGameTime() - start + pt) / 7f, 0f, 1f);
    }

    @Nullable
    public Direction rise() {
        var state = level().getBlockState(BlockPos.containing(getX(), getY() - 0.01, getZ()));
        return state.getBlock() instanceof StairBlock && state.getValue(StairBlock.HALF) == Half.BOTTOM
                ? state.getValue(StairBlock.FACING) : null;
    }

    private boolean inside(Entity e) {
        double dx = e.getX() - getX();
        double dz = e.getZ() - getZ();
        double dy = e.getY() - getY();
        Direction up = rise();
        if (up != null) dy -= dx * up.getStepX() + dz * up.getStepZ();
        // 계단·경사면 설치 시 위아래 단차까지 감속·피해가 이어지도록 세로 허용 폭 확보
        return dx * dx + dz * dz <= RADIUS * RADIUS && dy >= -0.75 && dy <= 0.85;
    }

    @Override
    public void tick() {
        super.tick();
        if (!onGround()) {
            setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            move(MoverType.SELF, getDeltaMovement());
        }

        double extra = rise() == null ? 0 : RADIUS;
        AABB box = new AABB(getX() - RADIUS, getY() - 0.75 - extra, getZ() - RADIUS,
                getX() + RADIUS, getY() + 0.85 + extra, getZ() + RADIUS);

        // 양측(클라+서버) 감속 적용: 로컬 플레이어 체감 끊김 방지
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, box, this::enemy)) {
            if (!inside(e)) {
                continue;
            }
            e.setSprinting(false);
            Vec3 v = e.getDeltaMovement();
            e.setDeltaMovement(v.x * 0.48, v.y, v.z * 0.48);
        }
        // 드론 통과 시 감속
        for (DroneEntity d : level().getEntitiesOfClass(DroneEntity.class, box)) {
            if (inside(d)) {
                Vec3 v = d.getDeltaMovement();
                d.setDeltaMovement(v.x * 0.55, v.y, v.z * 0.55);
            }
        }

        if (!(level() instanceof ServerLevel level)) {
            return;
        }

        // 서버 전용: 이동할 때만 Y9S2 피해(1초당 1.0 HP) 및 철조망 긁힘 소리 발생
        Map<UUID, Vec3> active = new HashMap<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, this::enemy)) {
            if (!e.isAlive() || !inside(e)) {
                continue;
            }
            UUID id = e.getUUID();
            Vec3 now = e.position();
            active.put(id, now);
            Vec3 prev = lastPos.get(id);
            if (prev != null) {
                double dx = now.x - prev.x;
                double dz = now.z - prev.z;
                if (dx * dx + dz * dz > MOVE_THRESHOLD_SQ) {
                    int t = moveTicks.getOrDefault(id, 0) + 1;
                    if (t % 8 == 1) {
                        level.playSound(null, now.x, now.y, now.z, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, 0.75f,
                                1.15f + level.random.nextFloat() * 0.25f);
                    }
                    if (t >= DAMAGE_TICKS) {
                        t = 0;
                        Entity src = Placed.causer(level, owner(), e);
                        DamageSource ds = src != null ? level.damageSources().indirectMagic(this, src)
                                : e.getUUID().equals(owner()) ? level.damageSources().magic() : level.damageSources().cactus();
                        e.hurt(ds, DAMAGE_AMOUNT);
                    }
                    moveTicks.put(id, t);
                }
            }
        }
        lastPos.keySet().retainAll(active.keySet());
        lastPos.putAll(active);
        moveTicks.keySet().retainAll(active.keySet());
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || !(level() instanceof ServerLevel level)) {
            return false;
        }
        // 총알·투사체는 철조망을 그대로 통과 (파괴 불가)
        if (source.is(DamageTypeTags.IS_PROJECTILE) || source.getDirectEntity() instanceof Projectile) {
            return false;
        }
        // 폭발물은 1타 즉시 파괴
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            shatter(level);
            return true;
        }
        // 슬렛지 망치는 1타 즉시 파괴
        Entity attacker = source.getDirectEntity();
        if (attacker instanceof LivingEntity le && le.getMainHandItem().is(Siege.SLEDGEHAMMER.get())) {
            shatter(level);
            return true;
        }
        // 일반 근접 공격은 2타 파괴 (1타: 금속 타격음 + 파편, 2타: 파괴)
        int next = hits() + 1;
        if (next >= 2) {
            shatter(level);
        } else {
            entityData.set(HITS, next);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.CHAIN_HIT, SoundSource.BLOCKS, 1.1f, 1.3f);
            level.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.2, getZ(), 6, 0.4, 0.1, 0.4, 0.08);
        }
        return true;
    }

    void shatter(ServerLevel level) {
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.2f, 0.9f);
        level.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.2, getZ(), 14, 0.55, 0.15, 0.55, 0.12);
        discard();
    }

    /** 폭발 반경 안의 철조망 일괄 파괴 (Breakables.blast에서 호출) */
    public static void blast(ServerLevel level, Vec3 c, float radius) {
        if (radius <= 0) {
            return;
        }
        double r = Math.max(radius, 1.5);
        for (BarbedWireEntity w : level.getEntitiesOfClass(BarbedWireEntity.class, new AABB(c, c).inflate(r))) {
            if (!w.isRemoved() && w.position().distanceTo(c) <= r + RADIUS * 0.5) {
                w.shatter(level);
            }
        }
    }

    public boolean mayPick(Player p, boolean defends) {
        return isAlive() && (p.isCreative() || p.getUUID().equals(owner()) || defends && !enemy(p));
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (player instanceof ServerPlayer p) {
            if (!mayPick(p, Interact.defends(p))) return InteractionResult.PASS;
            Trap.pick(this, p, false);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        entityData.set(TEAM, tag.getString("Team"));
        entityData.set(HITS, tag.getInt("Hits"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        UUID o = owner();
        if (o != null) {
            tag.putUUID("Owner", o);
        }
        tag.putString("Team", team());
        tag.putInt("Hits", hits());
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
