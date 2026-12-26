package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import me.xjqsh.lrtactical.entity.ThrowableItemEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * R6 Smoke's gas: the gas grenade (a data-defined lrtactical throwable, data/m6s/index/throwable/gas_grenade.json, that
 * stops on the first floor it lands on) leaves a canister that waits (GasCanisterEntity); set off by its thrower, the
 * canister leaves this behind (2026-11-26: until then the landing itself did). A yellow cloud the size of the pack's smoke for 10 s
 * that fills what is open from where it landed: a flood through the cells, shut out by walls and closed doors, on
 * through open doors, holes and the gap under a barricade, at full size from the start (2026-12-26) and worked out
 * again as walls fall, by both sides from the same blocks (SiegeSmokeClient draws it). Everyone in it loses {@link #DAMAGE} a second, armour no help,
 * teammates too; the thrower is immune (R6) unless moved to the other team since, the hostage and drones aren't touched.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class GasCloud extends Entity {
    public static final ResourceLocation GRENADE = new ResourceLocation(M6S.MODID, "gas_grenade");
    private static final ResourceKey<DamageType> GAS = ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(M6S.MODID, "gas"));
    /** the cloud's life (ticks) */
    public static final int LIFE = 200;
    /** literal HP a second (players have 20) */
    public static final float DAMAGE = 1.5f;
    /** as far as it reaches: across, up, down (the pack's smoke), and in steps along the way there */
    private static final double RX = 5, UP = 4, DOWN = 2;
    private static final int STEPS = 10;

    private UUID owner;
    private String team = "";
    private final List<BlockPos> cells = new ArrayList<>();

    public GasCloud(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        setInvisible(true);
    }

    public static GasCloud at(ServerLevel level, Vec3 pos, UUID owner, String team) {
        GasCloud c = new GasCloud(Siege.GAS_CLOUD.get(), level);
        c.setPos(pos);
        c.owner = owner;
        c.team = team;
        return c;
    }

    /**
     * The gas grenade's landing (the throwable ends on the first floor it meets, or when its time is up): the canister
     * stays where it stopped and waits for its thrower's press (GasCanisterEntity, 2026-11-26). No gas yet.
     */
    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ThrowableItemEntity g)
                || g.getRemovalReason() != RemovalReason.DISCARDED) {
            return;
        }
        if (!GasCanisterEntity.grenade(g.getItem())) {
            return;
        }
        Vec3 at = g.position();
        Entity by = g.getOwner();
        float yaw = level.random.nextFloat() * 360f;
        level.getServer().tell(new TickTask(level.getServer().getTickCount(), () -> {
            GasCanisterEntity.place(level, at, by, yaw);
            // the canister stops where it landed: the selected set's ToxicSmoke_Stick (one of its four). The burst's
            // Explo_V2 is no longer the grenade's "death" sound here: GasCanisterEntity plays it when it is set off.
            level.playSound(null, at.x, at.y, at.z, M6S.S17_GAS_STICK.get(), SoundSource.PLAYERS, 1f, 1f);
        }));
    }

    /** its canister is drawn where it landed (GadgetRenderer): in view from 48 blocks, not the few its point of a box would give */
    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 48 * 48;
    }

    /** the cells the gas is in now (both sides) */
    public List<BlockPos> cells() {
        return cells;
    }

    @Override
    public void tick() {
        super.tick();
        if (tickCount % 20 == 1) {      // 첫 틱에 바로 다 퍼짐, 이후 벽 파괴 반영
            flood(level(), BlockPos.containing(getX(), getY() + 0.1, getZ()), cells);
        }
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (tickCount % 20 == 0) {
            hurtInside(level);
        }
        if (tickCount >= LIFE) {
            level.playSound(null, getX(), getY(), getZ(), SoundEvent.createVariableRangeEvent(new ResourceLocation("lrtactical", "entity.grenade.smoke.end")),
                    SoundSource.PLAYERS, 1f, 1f);
            discard();
        }
    }

    private void hurtInside(ServerLevel level) {
        java.util.Set<BlockPos> in = new java.util.HashSet<>(cells);
        var type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(GAS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(blockPosition()).inflate(RX + 1, UP + 2, RX + 1))) {
            // 던진 사람은 면역. 다른 팀으로 옮긴 뒤에는 맞음
            if (!e.isAlive() || e instanceof HostageEntity || e instanceof DroneEntity || e instanceof ArmorStand
                    || e.getUUID().equals(owner) && !Placed.enemy(e, owner, team)) {
                continue;
            }
            if (in.contains(BlockPos.containing(e.getX(), e.getY() + 0.1, e.getZ())) || in.contains(BlockPos.containing(e.getEyePosition()))) {
                e.hurt(new DamageSource(type, this, Placed.causer(level, owner, e)), DAMAGE);
            }
        }
    }

    /** the flood from `start` */
    private static void flood(BlockGetter level, BlockPos start, List<BlockPos> out) {
        out.clear();
        Map<BlockPos, Integer> seen = new HashMap<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        seen.put(start, 0);
        todo.add(start);
        while (!todo.isEmpty()) {
            BlockPos p = todo.poll();
            out.add(p);
            int steps = seen.get(p);
            if (steps >= STEPS) {
                continue;
            }
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                double dx = n.getX() - start.getX(), dy = n.getY() - start.getY(), dz = n.getZ() - start.getZ();
                double ry = dy > 0 ? UP : DOWN;
                if (seen.containsKey(n) || (dx * dx + dz * dz) / (RX * RX) + dy * dy / (ry * ry) > 1 || shut(level, p, d)
                        || shut(level, n, d.getOpposite())) {
                    continue;
                }
                seen.put(n, steps + 1);
                todo.add(n);
            }
        }
    }

    /**
     * Nothing gets from this cell's middle out through its face d: a wall, a shut door or hatch, a full barricade, a
     * pane, a carpet going down. (Rays from the middle to the face; only part-blocks need them.)
     */
    private static boolean shut(BlockGetter level, BlockPos pos, Direction d) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof FloorJoistsBlock) {
            return com.portvalkyrie.m6s.siege.softwall.SoftFloor.gasShut(level, pos, d);   // 판이 남았으면 막힘, 뚫린 만큼 새어 나감
        }
        VoxelShape v = s.getCollisionShape(level, pos);
        if (v.isEmpty()) {
            return false;
        }
        if (v == Shapes.block()) {
            return true;
        }
        Vec3 c = Vec3.atCenterOf(pos), n = Vec3.atLowerCornerOf(d.getNormal());
        Vec3 a = n.x != 0 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0), b = n.z != 0 ? new Vec3(0, 1, 0) : new Vec3(0, 0, 1);
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                Vec3 from = c.add(a.scale(-0.375 + 0.25 * i)).add(b.scale(-0.375 + 0.25 * j));
                if (v.clip(from, from.add(n.scale(0.51)), pos) == null) {
                    return false;           // a way past it
                }
            }
        }
        return true;
    }

    @Override
    protected void defineSynchedData() {
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
