package com.portvalkyrie.m6s.net;

import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.HostageEntity;
import com.portvalkyrie.m6s.siege.Knife;
import com.portvalkyrie.m6s.siege.Melee;
import com.portvalkyrie.m6s.siege.Siege;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** V키 방패 밀치기 요청 (칼 대신 방패로만 밀침) */
public final class ShieldBashMessage {
    private static final Map<UUID, Long> LAST = new HashMap<>();
    private static final int COOLDOWN = Knife.COOLDOWN;
    private static final double RANGE = Knife.REACH;
    private static final float DAMAGE = 12.0f;

    public ShieldBashMessage() {
    }

    public static void encode(ShieldBashMessage msg, FriendlyByteBuf buf) {
    }

    public static ShieldBashMessage decode(FriendlyByteBuf buf) {
        return new ShieldBashMessage();
    }

    public static void handle(ShieldBashMessage msg, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context c = ctx.get();
        c.enqueueWork(() -> {
            ServerPlayer p = c.getSender();
            if (p == null || !p.isAlive() || p.isSpectator() || Drones.isDroning(p)
                    || Rappel.isBleeding(p) || SiegeMode.planning(p)) {
                return;
            }
            ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
            ItemStack shield = main.is(Siege.FLARE.get()) || main.is(Siege.TOWER.get()) ? main
                    : off.is(Siege.FLARE.get()) || off.is(Siege.TOWER.get()) ? off : ItemStack.EMPTY;
            if (shield.isEmpty()) {
                return;
            }
            // 몽타뉴 확장 중에는 밀치기 불가
            if (shield.is(Siege.TOWER.get()) && shield.hasTag() && shield.getTag().getBoolean("Extended")) {
                return;
            }
            long now = p.serverLevel().getGameTime();
            Long prev = LAST.get(p.getUUID());
            if (prev != null && now >= prev && now - prev < COOLDOWN) {
                return;
            }
            LAST.put(p.getUUID(), now);

            Vec3 eye = p.getEyePosition();
            Vec3 look = p.getLookAngle();
            boolean hitEntity = false;
            for (LivingEntity t : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(RANGE))) {
                if (t == p || !t.isAlive() || t.isSpectator() || t instanceof ArmorStand || t instanceof HostageEntity) {
                    continue;
                }
                if (p.isAlliedTo(t) || t instanceof OwnableEntity o && p.getUUID().equals(o.getOwnerUUID())) {
                    continue;
                }
                Vec3 delta = t.getEyePosition().subtract(eye);
                if (delta.lengthSqr() > RANGE * RANGE || delta.normalize().dot(look) < 0.45 || !p.hasLineOfSight(t)) {
                    continue;
                }
                hitEntity = true;
                t.hurt(p.damageSources().playerAttack(p), DAMAGE);
                Vec3 push = delta.multiply(1, 0, 1).normalize();
                t.setDeltaMovement(push.x * 0.9, 0.28, push.z * 0.9);
                t.hurtMarked = true;
                t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 14, 2, false, false));
            }
            // 적이 없으면 바라보는 바리케이드·나무 벽·가젯 등 기존 근접 파괴 로직 호출
            if (!hitEntity) {
                Melee.swing(p);
            }
        });
        c.setPacketHandled(true);
    }
}
