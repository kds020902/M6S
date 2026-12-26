package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import java.util.UUID;

public final class ArcPack extends Entity implements ItemSupplier {
    private UUID owner, wire;
    private String team = "";
    private BlockPos anchor = BlockPos.ZERO;

    public ArcPack(EntityType<? extends ArcPack> type, Level l) {
        super(type, l);
    }

    private static boolean wall(ServerLevel l, BlockPos p) {
        var state = l.getBlockState(p);
        return state.getBlock() instanceof ReinforcedWallBlock || SoftWall.is(state) && SoftWall.reinforced(l, p);
    }

    static boolean place(ServerPlayer p) {
        ServerLevel l = p.serverLevel();
        var hit = (BlockHitResult) p.pick(4, 1, false);
        Vec3 aim = hit.getLocation();
        BarbedWireEntity wire = null;
        double best = Double.MAX_VALUE;
        for (var w : l.getEntitiesOfClass(BarbedWireEntity.class, p.getBoundingBox().inflate(5))) {
            var point = w.getBoundingBox().inflate(0.08).clip(p.getEyePosition(), aim);
            if (point.isEmpty() || w.enemy(p)) continue;
            double dist = point.get().distanceToSqr(p.getEyePosition());
            if (dist < best) {
                best = dist;
                wire = w;
            }
        }
        if (wire == null && (hit.getType() != HitResult.Type.BLOCK || !wall(l, hit.getBlockPos()))) {
            FieldKit.hint(p, "강화벽이나 아군 철조망을 조준하세요");
            return false;
        }
        ArcPack pack = new ArcPack(Siege.ARC_UNIT.get(), l);
        pack.owner = p.getUUID();
        pack.team = p.getTeam() == null ? "" : p.getTeam().getName();
        pack.anchor = wire == null ? hit.getBlockPos() : wire.blockPosition();
        pack.wire = wire == null ? null : wire.getUUID();
        Vec3 loc = wire == null ? aim.relative(hit.getDirection(), 0.24).add(0,-0.15,0) : wire.position().add(0,0.08,0);
        pack.setPos(loc);
        // 악어 클립이 강화벽이나 설치 방향을 향하게 회전
        pack.setYRot(wire == null && hit.getDirection().getAxis().isHorizontal()
                ? hit.getDirection().getOpposite().toYRot() : p.getYRot());
        if (!l.noCollision(pack, pack.getBoundingBox()) || !l.getEntitiesOfClass(ArcPack.class, pack.getBoundingBox().inflate(0.2)).isEmpty()) {
            FieldKit.hint(p, "장치를 놓을 공간이 부족합니다");
            return false;
        }
        if (!l.addFreshEntity(pack)) return false;
        pack.playSound(M6S.JAMMER_ON.get(), 1, 1.2f);
        return true;
    }

    public boolean enemy(Entity e) {
        return Placed.enemy(e, owner, team);
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel l)) return;
        AABB area;
        if (wire != null) {
            if (!(l.getEntity(wire) instanceof BarbedWireEntity w) || !w.isAlive()) {
                if (tickCount > 10) discard();
                return;
            }
            area = w.getBoundingBox().inflate(0.12);
        } else {
            if (!wall(l, anchor)) {
                discard();
                return;
            }
            area = new AABB(anchor).inflate(0.12, 1.1, 0.12);
            for (var c : l.getEntitiesOfClass(ChargeEntity.class, area.inflate(1))) {
                BlockPos q = c.anchor();
                if (q.getX() == anchor.getX() && q.getZ() == anchor.getZ()
                        && Math.abs(q.getY() - anchor.getY()) <= 1 && wall(l, q)) c.destroyed(l);
            }
        }
        if (tickCount % 5 != 0) return;
        Vec3 v = area.getCenter();
        l.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 5, area.getXsize()/3, area.getYsize()/3, area.getZsize()/3, 0.02);
        for (var e : l.getEntitiesOfClass(LivingEntity.class, area)) {
            if (e instanceof DroneEntity drone) {
                Entity user = drone.owner() == null ? null : l.getEntity(drone.owner());
                if (enemy(user)) drone.hurt(damageSources().generic(), 100);
            } else if (tickCount % 10 == 0 && enemy(e) && !e.isInvulnerable()) {
                e.hurt(damageSources().lightningBolt(), 1);
            }
        }
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || !Placed.breaks(source, this::enemy)) return false;
        if (!level().isClientSide) {
            playSound(M6S.JAMMER_OFF.get(), 1, 1);
            discard();
        }
        return true;
    }

    /** 다른 가젯처럼 1초 동안 눌러 회수함 */
    @Override public InteractionResult interact(Player p, InteractionHand hand) {
        if (!p.isShiftKeyDown() || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (p instanceof ServerPlayer sp) Trap.pick(this, sp, false);
        return InteractionResult.CONSUME;
    }

    @Override public boolean isPickable() { return true; }
    @Override public ItemStack getItem() { return new ItemStack(Siege.ARC.get()); }
    @Override protected void defineSynchedData() {}
    @Override protected void addAdditionalSaveData(CompoundTag t) {
        if (owner != null) t.putUUID("Owner", owner);
        if (wire != null) t.putUUID("Wire", wire);
        t.putString("Team", team);
        t.putLong("Anchor", anchor.asLong());
    }
    @Override protected void readAdditionalSaveData(CompoundTag t) {
        owner = t.hasUUID("Owner") ? t.getUUID("Owner") : null;
        wire = t.hasUUID("Wire") ? t.getUUID("Wire") : null;
        team = t.getString("Team");
        anchor = BlockPos.of(t.getLong("Anchor"));
    }
}
