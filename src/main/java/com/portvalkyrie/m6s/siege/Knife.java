package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.match.Lean;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.rappel.Rappel;
import me.xjqsh.lrtactical.api.LrTacticalAPI;
import me.xjqsh.lrtactical.api.item.IMeleeWeapon;
import me.xjqsh.lrtactical.api.melee.AttackResult;
import me.xjqsh.lrtactical.api.melee.MeleeAction;
import me.xjqsh.lrtactical.item.melee.CombatData;
import me.xjqsh.lrtactical.network.NetworkHandler;
import me.xjqsh.lrtactical.network.message.SMeleeAnimationSync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 근접 키(V)와 근접 무기의 규칙. 모든 모드에 적용함.
 * 적을 바라보면 핫바의 근접 무기로 공격하고, 허공·벽·아군·인질이면 총 근접 그대로임.
 * 근접 무기는 한 방에 죽임. 보스·아군·인질·보호 중인 대상(저항 5단계 이상)은 원래 피해만 받음.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Knife {
    /** 시선이 닿는 거리. 서버는 움직임과 지연을 봐서 더 넉넉하게 잡음 */
    public static final double REACH = 3.0;
    private static final double SLACK = 4.5;
    /** 다음 V 공격까지의 틱 */
    public static final int COOLDOWN = 20;

    private record Strike(int target, int slot, long at) {
    }

    private static final Map<UUID, Strike> STRIKES = new HashMap<>();
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private Knife() {
    }

    // ---------------------------------------------------------------- 양쪽에서 쓰는 판정

    /** 핫바에서 근접 무기가 있는 칸. 손에 든 것이 먼저임. 없으면 -1 */
    public static int slot(Player p) {
        Inventory inv = p.getInventory();
        if (IMeleeWeapon.of(inv.getSelected()) != null) {
            return inv.selected;
        }
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            if (IMeleeWeapon.of(inv.getItem(i)) != null) {
                return i;
            }
        }
        return -1;
    }

    /** V로 근접 무기를 쓸 대상인지: 살아 있는 적 (보스 포함) */
    public static boolean target(Player p, Entity e) {
        return e instanceof LivingEntity t && t != p && t.isAlive() && !t.isSpectator() && t.isPickable() && !(t instanceof ArmorStand)
                && !(t instanceof DroneEntity) && !friend(p, t);
    }

    /** 아군이나 인질 */
    private static boolean friend(Player p, LivingEntity t) {
        return t instanceof HostageEntity || p.isAlliedTo(t) || p.hasPassenger(t) || t.hasPassenger(p)
                || t instanceof OwnableEntity o && p.getUUID().equals(o.getOwnerUUID());
    }

    private static boolean boss(LivingEntity t) {
        var id = ForgeRegistries.ENTITY_TYPES.getKey(t.getType());
        return t.getTags().contains("pve_boss") || t.getType().is(Tags.EntityTypes.BOSSES) || id != null && "tagilla".equals(id.getNamespace());
    }

    /** 근접 무기를 쓸 수 있는 상태인지 */
    public static boolean able(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isUsingItem() && !SiegeMode.planning(p) && !Drones.isDroning(p)
                && Interact.carried(p) == null && !Deploys.busy(p);
    }

    /** 바라보는 곳의 가장 가까운 대상. 벽 뒤나 아군 뒤면 null */
    public static LivingEntity look(Player p) {
        Vec3 eye = Lean.eye(p);
        Vec3 end = eye.add(p.getLookAngle().scale(REACH));
        HitResult wall = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS) {
            end = wall.getLocation();
        }
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : p.level().getEntities(p, new AABB(eye, end).inflate(1), e -> e instanceof LivingEntity && !e.isSpectator() && e.isAlive() && e.isPickable())) {
            AABB box = e.getBoundingBox().inflate(0.2);
            Optional<Vec3> at = box.clip(eye, end);
            double d = box.contains(eye) ? 0 : at.map(eye::distanceTo).orElse(Double.MAX_VALUE);
            if (d < bestD) {
                best = e;
                bestD = d;
            }
        }
        return best != null && target(p, best) ? (LivingEntity) best : null;
    }

    // ---------------------------------------------------------------- 서버의 공격

    public static void ask(ServerPlayer p, int id, int slot) {
        long now = p.serverLevel().getGameTime();
        Long last = LAST.get(p.getUUID());
        if (last != null && now >= last && now - last < COOLDOWN - 3 || slot < 0 || slot >= Inventory.getSelectionSize() || !able(p)
                || Rappel.of(p) != null || Rappel.isBleeding(p) || IMeleeWeapon.of(p.getInventory().getItem(slot)) == null || !reaches(p, p.level().getEntity(id))) {
            return;
        }
        LAST.put(p.getUUID(), now);
        p.getInventory().selected = slot;
        ItemStack stack = p.getInventory().getItem(slot);
        IMeleeWeapon weapon = IMeleeWeapon.of(stack);
        // 무기를 든 뒤 공격력이 바뀌는 데 한 틱이 걸려 적어도 2틱 뒤에 맞음
        STRIKES.put(p.getUUID(), new Strike(id, slot, now + Math.max(2, weapon.getAttackDelay(p, stack, MeleeAction.LEFT, 0))));
        NetworkHandler.sendToTrackingEntityAndSelf(p, new SMeleeAnimationSync(p.getId(), MeleeAction.LEFT, 0, weapon.getId(stack)));
    }

    /** 대상이 아직 닿는 곳에, 앞쪽에, 벽 없이 있는지 */
    private static boolean reaches(ServerPlayer p, Entity e) {
        if (e == null || !target(p, e)) {
            return false;
        }
        Vec3 eye = Lean.eye(p);
        AABB box = e.getBoundingBox();
        Vec3 near = new Vec3(Math.max(box.minX, Math.min(eye.x, box.maxX)), Math.max(box.minY, Math.min(eye.y, box.maxY)), Math.max(box.minZ, Math.min(eye.z, box.maxZ)));
        if (near.distanceTo(eye) > SLACK) {
            return false;
        }
        Vec3 to = box.getCenter().subtract(eye);
        if (!box.inflate(0.3).contains(eye) && p.getLookAngle().dot(to.normalize()) < 0.3 && box.inflate(0.5).clip(eye, eye.add(p.getLookAngle().scale(SLACK))).isEmpty()) {
            return false;
        }
        return clear(p, eye, near) || clear(p, eye, box.getCenter()) || clear(p, eye, e.getEyePosition());
    }

    private static boolean clear(Player p, Vec3 from, Vec3 to) {
        return p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    private static void strike(ServerPlayer p, Strike s) {
        ItemStack stack = p.getMainHandItem();
        IMeleeWeapon weapon = IMeleeWeapon.of(stack);
        Entity e = p.level().getEntity(s.target);
        if (weapon == null || p.getInventory().selected != s.slot || !able(p) || Rappel.isBleeding(p) || !reaches(p, e)) {
            return;
        }
        LrTacticalAPI.getMeleeIndex(stack).ifPresent(index -> {
            CombatData data = index.getData().getAttackInfo();
            CombatData.MeleeAttackInfo info = data == null ? null : data.getAttackInfo(MeleeAction.LEFT, 0);
            if (info == null) {
                return;
            }
            String action = MeleeAction.LEFT.getId();
            IMeleeWeapon.playMeleeSound(p, index.getId(), action, 2f, 1f, true);
            AttackResult r = weapon.performAttack(p, e, stack, (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) * info.getFactor(), info.getKnockback());
            if (r.hit()) {
                String key = r.kill() ? "kill" : r.crit() ? "crit" : action + "_hit";
                IMeleeWeapon.playMeleeSound(p, index.getId(), key, 2f, 1f, true);
                IMeleeWeapon.playMeleeSoundToAttacker(p, index.getId(), key + "_feedback", 2f, 1f);
            }
        });
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p)) {
            return;
        }
        Strike s = STRIKES.get(p.getUUID());
        if (s != null && p.serverLevel().getGameTime() >= s.at) {
            STRIKES.remove(p.getUUID());
            strike(p, s);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        STRIKES.remove(event.getEntity().getUUID());
        LAST.remove(event.getEntity().getUUID());
    }

    // ---------------------------------------------------------------- 한 방

    /** 근접 무기를 든 플레이어가 직접 때린 것이고, 한 방에 죽는 대상인지 */
    private static boolean lethal(DamageSource src, LivingEntity t) {
        if (t.level().isClientSide || !src.is(DamageTypes.PLAYER_ATTACK) || !(src.getEntity() instanceof Player p) || src.getDirectEntity() != p
                || IMeleeWeapon.of(p.getMainHandItem()) == null || !target(p, t) || boss(t)) {
            return false;
        }
        var res = t.getEffect(MobEffects.DAMAGE_RESISTANCE);
        return res == null || res.getAmplifier() < 4;
    }

    /** 방금 맞은 뒤의 짧은 무적에도 막히지 않게 함 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(LivingAttackEvent event) {
        if (lethal(event.getSource(), event.getEntity())) {
            event.getEntity().invulnerableTime = 0;
        }
    }

    /** 방어구·흡수 체력을 다 셈한 뒤 남은 체력보다 크게 함 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        LivingEntity t = event.getEntity();
        if (lethal(event.getSource(), t)) {
            event.setAmount(Math.max(event.getAmount(), t.getHealth() + 10));
            if (t instanceof ServerPlayer p && !Rappel.isBleeding(p) && revive(p, "forceBledOut")) {
                BLED.add(p);
            }
        }
    }

    // ---------------------------------------------------------------- PlayerRevive: 쓰러지지 않고 바로 죽음

    /** 쓰러짐을 건너뛰게 표시한 플레이어. 죽었든 살았든 곧바로 표시를 지움 */
    private static final Set<ServerPlayer> BLED = new HashSet<>();
    private static Method getBleeding;
    private static boolean looked;

    private static boolean revive(ServerPlayer p, String method) {
        try {
            if (!looked) {
                looked = true;
                getBleeding = Class.forName("team.creative.playerrevive.server.PlayerReviveServer").getMethod("getBleeding", Player.class);
            }
            if (getBleeding == null) {
                return false;
            }
            getBleeding.getReturnType().getMethod(method).invoke(getBleeding.invoke(null, p));
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;                // 모드가 없거나 다른 버전이면 원래대로 쓰러짐
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && BLED.remove(p)) {
            revive(p, "revive");
        }
    }

    /** 불사의 토템 등으로 죽지 않은 경우: PlayerRevive가 틱에서 죽이기 전에 지움 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onVictimTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.START && event.player instanceof ServerPlayer p && BLED.remove(p)) {
            revive(p, "revive");
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !BLED.isEmpty()) {
            BLED.forEach(p -> revive(p, "revive"));
            BLED.clear();
        }
    }

    /** 월드를 닫으면 시각으로 기억한 것을 비움 */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STRIKES.clear();
        LAST.clear();
        BLED.clear();
    }
}
