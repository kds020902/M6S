package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
import me.xjqsh.lrtactical.api.item.IThrowable;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * R6 Smoke's remote gas grenade, lying where it landed (2026-11-26, the user's decision: thrown, it sticks and waits;
 * its owner sets it off; only then the cloud). The thrown grenade is still lrtactical's throwable
 * (data/m6s/index/throwable/gas_grenade.json); where that stops, {@link GasCloud#onLeave} puts one of these down.
 * <ul>
 *   <li><b>Waiting</b>: the canister on the floor (it falls if it stopped in the air or the floor under it goes), its
 *   lamp blinking slowly. No gas. It waits until it is set off, broken, or the round starts or ends
 *   ({@link #roundReset}); its owner dying or leaving changes nothing but that nobody can set it off.</li>
 *   <li><b>Jammed</b> (a waiting one in an enemy signal disruptor's field: Jammer.blocks, by the entity type's tag
 *   m6s:electronic): the lamp flickers fast, red sparks; its owner's press does not reach it. Clear again the tick it
 *   is out of the field or the jammer is gone.</li>
 *   <li><b>Triggered</b>: its owner's press reached it. {@link #FUSE} ticks later (the Trigger clip's click is 0.39 s
 *   into it) it bursts: the canister becomes the {@link GasCloud} (as before: 10 s, the same damage, flood and
 *   immunities), ToxicSmoke_Explo_V2 and the cloud's loops begin there. A jammer no longer stops it.</li>
 *   <li><b>Broken</b>: one bullet or hit from the other side, anyone's blast or a creative player's hit: gone, no
 *   cloud, no sound (the set has no clip for it), its owner told. Its own side's shots do nothing.</li>
 * </ul>
 * Which one a press sets off ({@link #detonate}): of the owner's waiting canisters that are not jammed, the one
 * nearest the crosshair among those in view (within {@link #VIEW_DEG} degrees of the look, nothing solid between);
 * none in view: the oldest. All of them jammed: refused (the red line, the refusal's knock), all stay.
 * <p>
 * 독가스가 이미 나가 있으면 추가 투척 없이 기폭함.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class GasCanisterEntity extends Entity {
    /** from the press to the burst, in ticks */
    public static final int FUSE = 8;
    /** "in view" for the press: this many degrees off the crosshair at most */
    public static final double VIEW_DEG = 20;
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(GasCanisterEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    /** in an enemy jammer's field right now (worked out every tick, never saved) */
    private static final EntityDataAccessor<Boolean> JAMMED = SynchedEntityData.defineId(GasCanisterEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> TRIGGERED = SynchedEntityData.defineId(GasCanisterEntity.class, EntityDataSerializers.BOOLEAN);
    /** 벽·천장·바닥에 부착된 상태 여부 */
    private static final EntityDataAccessor<Boolean> STUCK = SynchedEntityData.defineId(GasCanisterEntity.class, EntityDataSerializers.BOOLEAN);
    /** oldest first */
    public static final Comparator<GasCanisterEntity> ORDER = Comparator.<GasCanisterEntity>comparingLong(c -> c.placed).thenComparingInt(Entity::getId);

    /** the thrower's team's name when it landed ("" for none): whose gadget it is (match/Gadgets, who may break it) */
    private String team = "";
    private long placed;
    private int fuse = -1;
    /** 투척 비행 중 여부 (착지·부착 시 false로 전환) */
    private boolean thrown;
    private int flightTicks;

    public GasCanisterEntity(EntityType<? extends GasCanisterEntity> type, Level level) {
        super(type, level);
    }

    /** 독립 아이템 m6s:gas_grenade 여부 확인 */
    public static boolean grenade(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Siege.GAS_GRENADE_ITEM.get())
                || stack.getItem() instanceof IThrowable t && GasCloud.GRENADE.equals(t.getId(stack)));
    }

    /** 독립 원격 독가스 아이템 투척: 포물선 비행 후 첫 바닥·벽 접촉 지점에 부착됨 */
    public static boolean throwFrom(ServerLevel level, ServerPlayer p) {
        if (!waiting(level, p.getUUID()).isEmpty()) return false;
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 at = eye.add(look.scale(0.35)).subtract(0, 0.15, 0);
        GasCanisterEntity e = new GasCanisterEntity(Siege.GAS_CANISTER.get(), level);
        e.setPos(at);
        e.setYRot(p.getYRot());
        e.entityData.set(OWNER, Optional.of(p.getUUID()));
        Team t = p.getTeam();
        e.team = t == null ? "" : t.getName();
        e.placed = level.getGameTime();
        e.thrown = true;
        e.flightTicks = 0;
        e.setDeltaMovement(look.scale(0.82).add(0, 0.08, 0));
        return level.addFreshEntity(e);
    }

    public static GasCanisterEntity place(ServerLevel level, Vec3 at, @Nullable Entity owner, float yaw) {
        GasCanisterEntity e = new GasCanisterEntity(Siege.GAS_CANISTER.get(), level);
        e.setPos(at);
        e.setYRot(yaw);
        if (owner != null) {
            e.entityData.set(OWNER, Optional.of(owner.getUUID()));
            Team t = owner.getTeam();
            e.team = t == null ? "" : t.getName();
        }
        e.placed = level.getGameTime();
        level.addFreshEntity(e);
        return e;
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(JAMMED, false);
        entityData.define(TRIGGERED, false);
        entityData.define(STUCK, false);
    }

    @Nullable
    public UUID owner() {
        return entityData.get(OWNER).orElse(null);
    }

    public String team() {
        return team;
    }

    public boolean jammed() {
        return entityData.get(JAMMED);
    }

    /** its owner's press reached it: it bursts within FUSE ticks */
    public boolean triggered() {
        return entityData.get(TRIGGERED);
    }

    /** 던질 당시 팀이 아닌 사람. 던진 사람도 다른 팀으로 옮겼으면 적 */
    public boolean enemy(@Nullable Entity by) {
        return by != null && Placed.enemy(by, owner(), team);
    }

    /** seen from as far as the cloud's canister is (GadgetRenderer draws both), not the few blocks its small box would give */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 48 * 48;
    }

    @Override
    public void tick() {
        super.tick();
        if (thrown) {
            Vec3 v = getDeltaMovement();
            move(MoverType.SELF, v);
            if (horizontalCollision || verticalCollision || ++flightTicks > 80) {
                thrown = false;
                setDeltaMovement(Vec3.ZERO);
                setNoGravity(true);
                entityData.set(STUCK, true);
                if (level() instanceof ServerLevel sl) {
                    sl.playSound(null, getX(), getY(), getZ(), M6S.S17_GAS_STICK.get(), SoundSource.PLAYERS, 1f, 1f);
                }
            } else {
                setDeltaMovement(v.x * 0.99, v.y * 0.99 - 0.045, v.z * 0.99);
            }
        } else if (entityData.get(STUCK)) {
            setDeltaMovement(Vec3.ZERO);
            // 부착된 벽·바닥·천장이 부서지면 부착 해제 후 낙하함
            if (tickCount % 10 == 0 && level().noCollision(this, getBoundingBox().inflate(0.08))) {
                entityData.set(STUCK, false);
                setNoGravity(false);
                setOnGround(false);
            }
        } else {
            if (tickCount % 10 == 0 && onGround() && level().noCollision(this, getBoundingBox().move(0, -0.06, 0))) {
                setOnGround(false);        // the floor under it went
            }
            if (!onGround()) {             // it stopped in the air (the grenade's time ran out), or lost its floor
                setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
                move(MoverType.SELF, getDeltaMovement());
            }
        }
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (fuse >= 0) {
            if (--fuse <= 0) {
                burst(level);
            }
            return;
        }
        UUID who = owner();
        boolean jam = Jammer.blocks(this, who == null ? null : level.getPlayerByUUID(who));   // the one test (siege/Jammer)
        if (jam != jammed()) {
            entityData.set(JAMMED, jam);
        }
        if (jam && tickCount % 10 == 0) {
            level.sendParticles(DustParticleOptions.REDSTONE, getX(), getY() + 0.12, getZ(), 2, 0.06, 0.04, 0.06, 0);
        }
    }

    // ---------------------------------------------------------------- set off

    /** the waiting (not yet triggered) canisters `owner` threw, oldest first */
    public static List<GasCanisterEntity> waiting(ServerLevel level, UUID owner) {
        List<GasCanisterEntity> out = new ArrayList<>(level.getEntities(Siege.GAS_CANISTER.get(), c -> !c.isRemoved() && !c.triggered() && owner.equals(c.owner())));
        out.sort(ORDER);
        return out;
    }

    /**
     * The owner's press: one of their waiting canisters is triggered (the class comment says which). False: none out,
     * the presser dead, downed or spectating (nothing said), or every one of them jammed (refused, said).
     */
    public static boolean detonate(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || Rappel.isBleeding(p)) {
            return false;
        }
        ServerLevel level = p.serverLevel();
        List<GasCanisterEntity> mine = waiting(level, p.getUUID());
        if (mine.isEmpty()) {
            return false;
        }
        mine.removeIf(c -> Jammer.blocks(c, p));
        if (mine.isEmpty()) {
            GadgetItem.tell(level, p, "message.m6s.gadget.jammed", true);
            return false;
        }
        GasCanisterEntity pick = aimed(p, mine);
        if (pick == null) {
            pick = mine.get(0);
        }
        pick.entityData.set(TRIGGERED, true);
        pick.entityData.set(JAMMED, false);
        pick.fuse = FUSE;
        // the selected set's ToxicSmoke_Trigger, whole, at the presser (its click 0.39 s in is the burst: FUSE)
        level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), M6S.S17_GAS_TRIGGER.get(), SoundSource.PLAYERS, 0.8f, 1f);
        return true;
    }

    /** of `of`, the one nearest the presser's crosshair among those in view; null: none is */
    @Nullable
    private static GasCanisterEntity aimed(ServerPlayer p, List<GasCanisterEntity> of) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        double best = Math.cos(Math.toRadians(VIEW_DEG));
        GasCanisterEntity out = null;
        for (GasCanisterEntity c : of) {
            Vec3 at = c.position().add(0, 0.1, 0);
            Vec3 to = at.subtract(eye);
            double d = to.length();
            double cos = d < 1.0e-4 ? 1 : to.dot(look) / d;
            if (cos < best || p.level().clip(new ClipContext(eye, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) {
                continue;
            }
            best = cos;
            out = c;
        }
        return out;
    }

    /** the gas comes out: the cloud where the canister lies (its canister is drawn on under it), the burst's sound */
    private void burst(ServerLevel level) {
        GasCloud cloud = GasCloud.at(level, position(), owner(), team);
        cloud.setYRot(getYRot());
        level.addFreshEntity(cloud);
        // ToxicSmoke_Explo_V2, as loud and as far as lrtactical played it at the landing (its "death" sound, volume 16)
        level.playSound(null, getX(), getY(), getZ(), M6S.S17_GAS_EXPLO.get(), SoundSource.PLAYERS, 16f, 1f);
        discard();
    }

    // ---------------------------------------------------------------- broken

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

    /** broken: a puff, no gas and no sound (nothing in the user's set is this); its thrower is told */
    public void destroyed() {
        if (level() instanceof ServerLevel level && !isRemoved()) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.1, getZ(), 6, 0.08, 0.05, 0.08, 0.1);
            level.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.1, getZ(), 6, 0.1, 0.05, 0.1, 0.01);
            UUID who = owner();
            Player p = who == null ? null : level.getPlayerByUUID(who);
            if (p != null) {
                GadgetItem.tell(level, p, "message.m6s.gas.destroyed", false);
            }
            discard();
        }
    }

    /** a round begins or ends (match/Rounds): no canister waits on into the next one (a cloud already out runs its time) */
    public static void roundReset(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (GasCanisterEntity c : new ArrayList<>(level.getEntities(Siege.GAS_CANISTER.get(), c -> !c.isRemoved()))) {
                c.discard();
            }
        }
    }

    // ---------------------------------------------------------------- the press without the Siege keys

    /** `p` has a waiting canister out, as far as this side knows (a client: among those it has been sent) */
    private static boolean out(Level level, Player p) {
        return !level.getEntities(Siege.GAS_CANISTER.get(), p.getBoundingBox().inflate(160),
                c -> !c.isRemoved() && !c.triggered() && p.getUUID().equals(c.owner())).isEmpty();
    }

    /** 독가스 수류탄을 직접 사용할 때도 같은 순서로 처리 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        Player p = event.getEntity();
        if (!grenade(event.getItemStack()) || !out(event.getLevel(), p)) {
            return;
        }
        if (p instanceof ServerPlayer sp) {
            if (!com.portvalkyrie.m6s.match.SiegeMode.planning(sp)) detonate(sp);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);   // taken, no swing
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("Owner")) {
            entityData.set(OWNER, Optional.of(tag.getUUID("Owner")));
        }
        team = tag.getString("Team");
        placed = tag.getLong("Placed");
        if (tag.contains("Fuse")) {
            fuse = tag.getInt("Fuse");
            entityData.set(TRIGGERED, fuse >= 0);
        }
        boolean st = tag.getBoolean("Stuck");
        entityData.set(STUCK, st);
        setNoGravity(st);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (owner() != null) {
            tag.putUUID("Owner", owner());
        }
        tag.putString("Team", team);
        tag.putLong("Placed", placed);
        if (fuse >= 0) {
            tag.putInt("Fuse", fuse);
        }
        tag.putBoolean("Stuck", entityData.get(STUCK));
    }
}
