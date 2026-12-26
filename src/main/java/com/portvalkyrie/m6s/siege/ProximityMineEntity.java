package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.minecraftforge.network.NetworkHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 캅칸의 진입 차단 장치(EDD Mk II). 문틀·창틀에 붙어 맞은편까지 감지선을 침 (자리 계산은 Edd).
 * 붙인 뒤 1.5초 동안만 붉은 선이 보이고, 그 뒤 작동하면서 선이 사라짐. 적이 선을 지나면 터져 체력 62(100 기준)를 깎음.
 * 같은 틀에 붙은 것은 함께 터짐. 쏘거나 때리거나 폭발에 휘말리면 터지지 않고 부서짐.
 * 팀 "ai"는 AI 수비가 놓은 것으로 모든 플레이어에게 반응함.
 */
public class ProximityMineEntity extends Entity {
    public static final int ARM = 30;
    /** 하나가 깎는 체력: 100 기준 62 = 20 기준 12.4 (방어구 무시, 최대 체력과 상관없음) */
    public static final float DAMAGE = 12.4f;
    private static final int CLICK = 3;
    /** 감지선에서 이 거리까지는 온전한 피해, FAR에서 0 */
    private static final double FULL = 1.2, FAR = 2.5;

    private static final EntityDataAccessor<Integer> FACE = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOUNT = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> LENGTH = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> ARMED = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> TEAM = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(ProximityMineEntity.class, EntityDataSerializers.OPTIONAL_UUID);

    private int armed = ARM;
    private int trigger = -1;

    public ProximityMineEntity(EntityType<? extends ProximityMineEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public static ProximityMineEntity place(ServerLevel level, Edd.Spot spot, Player owner) {
        ProximityMineEntity e = new ProximityMineEntity(Siege.MINE.get(), level);
        Team t = owner.getTeam();
        e.entityData.set(OWNER, Optional.of(owner.getUUID()));
        e.entityData.set(TEAM, t == null ? "" : t.getName());
        e.stick(spot);
        level.addFreshEntity(e);
        return e;
    }

    private void stick(Edd.Spot s) {
        entityData.set(FACE, s.face().get3DDataValue());
        entityData.set(MOUNT, s.mount().get3DDataValue());
        entityData.set(LENGTH, s.length());
        setYRot(s.mount().toYRot());
        setPos(s.at());
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(FACE, -1);
        entityData.define(MOUNT, -1);
        entityData.define(LENGTH, 0f);
        entityData.define(ARMED, false);
        entityData.define(TEAM, "");
        entityData.define(OWNER, Optional.empty());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (FACE.equals(key) || MOUNT.equals(key)) {
            setBoundingBox(makeBoundingBox());
        }
    }

    /** 벽에서 통로 쪽 방향(레이저 방향), 아직 붙지 않았으면 null */
    @Nullable
    public Direction face() {
        int f = entityData.get(FACE);
        return f < 0 ? null : Direction.from3DDataValue(f);
    }

    /** 본체가 붙은 벽면의 바깥 법선(방쪽 앞면), 구버전 호환 시 face() 반환 */
    @Nullable
    public Direction mount() {
        int m = entityData.get(MOUNT);
        return m < 0 ? face() : Direction.from3DDataValue(m);
    }

    public float length() {
        return entityData.get(LENGTH);
    }

    public boolean isArmed() {
        return entityData.get(ARMED);
    }

    public ItemStack displayItem() {
        return new ItemStack(Siege.PROXIMITY_MINE.get());
    }

    /** 놓은 사람과 그때의 팀 이름 (없으면 ""). 핑(match/Gadgets)도 씀 */
    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public String team() {
        return entityData.get(TEAM);
    }

    /** 회수할 수 있는 사람: 놓은 사람, 같은 팀 수비, 크리에이티브 */
    public boolean mayPick(Player p, boolean defends) {
        return p.getAbilities().instabuild || p.getUUID().equals(owner())
                || defends && !team().equals("ai") && (team().isEmpty() || p.getTeam() != null && team().equals(p.getTeam().getName()));
    }

    /** 감지선에 걸리는 대상. 인질·드론·관전자·아군은 빠짐. 설치자도 다른 팀으로 옮겼으면 걸림 */
    private boolean enemy(Entity e) {
        if (!(e instanceof LivingEntity l) || !l.isAlive() || e instanceof HostageEntity || e.isSpectator()) {
            return false;
        }
        if (e instanceof Player p) {
            return !p.isCreative() && Placed.enemy(p, owner(), team());
        }
        Team t = e.getTeam();
        return e instanceof Enemy && !team().equals("ai") && (t == null || !team().equals(t.getName()));
    }

    /** 본체 측면에서 맞은편 틀까지의 감지선 */
    private AABB beam() {
        Direction f = face(), m = mount();
        Vec3 a = position();
        if (f == null || m == null) {
            return new AABB(a, a);
        }
        Vec3 start = m == f ? a : a.add(Vec3.atLowerCornerOf(m.getNormal()).scale(0.08)).add(Vec3.atLowerCornerOf(f.getNormal()).scale(Edd.HALF_W));
        return new AABB(start, start.add(Vec3.atLowerCornerOf(f.getNormal()).scale(length())));
    }

    @Override
    protected AABB makeBoundingBox() {
        Direction m = entityData == null ? null : mount();
        if (m == null) {
            return super.makeBoundingBox();
        }
        Vec3 n = Vec3.atLowerCornerOf(m.getNormal()), t = Vec3.atLowerCornerOf(m.getClockWise().getNormal()).scale(Edd.HALF_W), p = position();
        return new AABB(p.subtract(t).subtract(0, Edd.HALF_H, 0), p.add(t).add(n.scale(Edd.DEPTH)).add(0, Edd.HALF_H, 0));
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return isArmed() ? super.getBoundingBoxForCulling() : beam().inflate(0.3);
    }

    /** 밝기는 벽 앞 칸에서 잼. 붙은 자리는 벽 경계라 벽 속으로 잡히면 까맣게 보임 */
    @Override
    public Vec3 getLightProbePosition(float partialTick) {
        Direction m = mount();
        return m == null ? super.getLightProbePosition(partialTick) : position().add(Vec3.atLowerCornerOf(m.getNormal()).scale(0.3));
    }

    /** 붙은 벽이 아직 있는지 */
    private boolean held(ServerLevel level) {
        Direction m = mount();
        if (m == null) {
            return false;
        }
        Vec3 n = Vec3.atLowerCornerOf(m.getNormal()).scale(0.1);
        return level.clip(new ClipContext(position().add(n), position().subtract(n), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.BLOCK;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (face() == null) {            // 명령으로 바닥에 놓은 것 (AI 수비): 가까운 문틀에 붙임
            Edd.Spot s = Edd.near(level, position());
            if (s == null) {
                discard();
                return;
            }
            stick(s);
        }
        if (tickCount % 10 == 0 && !held(level)) {
            destroyByBlast();
            return;
        }
        if (armed > 0) {
            if (--armed == 0) {
                entityData.set(ARMED, true);
            }
            return;
        }
        if (trigger < 0) {
            // 세로 ±0.28칸 감지 폭: 발목·허리는 걷기/앉기 모두 감지, 머리 높이는 낮게 앉아 회피 가능
            AABB line = beam().inflate(0.06, 0.28, 0.06);
            if (!level.getEntitiesOfClass(LivingEntity.class, line, this::enemy).isEmpty()) {
                trigger = CLICK;
                level.playSound(null, getX(), getY(), getZ(), SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.PLAYERS, 1.5f, 1.6f);
            }
        } else if (--trigger <= 0) {
            explode(level);
        }
    }

    /** 같은 틀에 붙은 것 (다른 높이, 맞은편 포함) */
    private boolean together(ProximityMineEntity o) {
        return o.face() != null && o.team().equals(team()) && o.face().getAxis() == face().getAxis()
                && o.beam().inflate(0.45, 1.2, 0.45).intersects(beam().inflate(0.45, 1.2, 0.45));
    }

    private void explode(ServerLevel level) {
        List<ProximityMineEntity> all = level.getEntitiesOfClass(ProximityMineEntity.class, beam().inflate(3), o -> o == this || together(o));
        all.forEach(Entity::discard);        // 먼저 모두 치워서 앞 폭발이 옆의 것을 부수지 않게 함
        all.forEach(o -> o.blast(level));
    }

    private void blast(ServerLevel level) {
        AABB line = beam();
        Vec3 out = Vec3.atLowerCornerOf(face().getNormal()), c = position().add(out.scale(0.3));
        level.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 2, 0.2, 0.2, 0.2, 0);
        level.sendParticles(ParticleTypes.SMOKE, c.x, c.y, c.z, 12, 0.3, 0.3, 0.3, 0.03);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 2f, 1.3f);
        com.portvalkyrie.m6s.cctv.Cctv.blast(level, c, FAR);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, line.inflate(FAR), this::enemy)) {
            AABB b = e.getBoundingBox();
            double dx = Math.max(0, Math.max(line.minX - b.maxX, b.minX - line.maxX)), dy = Math.max(0, Math.max(line.minY - b.maxY, b.minY - line.maxY)),
                    dz = Math.max(0, Math.max(line.minZ - b.maxZ, b.minZ - line.maxZ)), d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Vec3 mid = b.getCenter();
            Vec3 near = new Vec3(Math.max(line.minX, Math.min(line.maxX, mid.x)), line.minY, Math.max(line.minZ, Math.min(line.maxZ, mid.z)));
            if (out.dot(near.subtract(position())) < 0.1) {
                near = position().add(out.scale(0.1));       // 벽 속에서 재지 않게 함
            }
            if (d >= FAR || d > 0 && level.clip(new ClipContext(near, mid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) {
                continue;
            }
            float lose = DAMAGE * (float) Math.min(1, (FAR - d) / (FAR - FULL));
            e.invulnerableTime = 0;
            e.hurt(level.damageSources().explosion(this, Placed.causer(level, owner(), e)), ChargeEntity.throughArmour(e, lose));
        }
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        Trap.interact(this, player, hand);
        return player.isShiftKeyDown() ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    /** 폭발에 휘말림: 터지지 않고 부서짐 */
    public void destroyByBlast() {
        destroyByBlast(false);
    }

    /** quiet: 소리 없이 (하드 브리처는 전용 소리만 남) */
    public void destroyByBlast(boolean quiet) {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY(), getZ(), 8, 0.1, 0.1, 0.1, 0.01);
            if (!quiet) {
                level.playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1f, 1.2f);
            }
            discard();
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && !isRemoved()) {
            Entity src = source.getEntity();
            if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                discard();
            } else if (source.getDirectEntity() instanceof Projectile || source.is(DamageTypeTags.IS_EXPLOSION) || src != null && enemy(src) || source.isCreativePlayer()) {
                destroyByBlast();
            }
        }
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(TEAM, tag.getString("Team"));
        entityData.set(OWNER, tag.hasUUID("Owner") ? Optional.of(tag.getUUID("Owner")) : Optional.empty());
        armed = tag.contains("Armed") ? tag.getInt("Armed") : ARM;
        entityData.set(ARMED, armed <= 0);
        if (tag.contains("Face")) {
            entityData.set(LENGTH, tag.getFloat("Length"));
            int f = tag.getInt("Face");
            entityData.set(FACE, f);
            entityData.set(MOUNT, tag.contains("Mount") ? tag.getInt("Mount") : f);
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Team", team());
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putInt("Armed", armed);
        if (face() != null) {
            tag.putInt("Face", entityData.get(FACE));
            tag.putInt("Mount", entityData.get(MOUNT));
            tag.putFloat("Length", length());
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
