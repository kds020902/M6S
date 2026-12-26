package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.cctv.Cctv;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.drone.Drones;
import com.portvalkyrie.m6s.match.Gadgets;
import com.portvalkyrie.m6s.match.SiegeMode;
import com.portvalkyrie.m6s.rappel.Rappel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = M6S.MODID)
public final class FieldKit extends Item {
    final int id;

    FieldKit(int id, int count) {
        super(new Properties().stacksTo(count));
        this.id = id;
    }

    /** 방패를 드는 오퍼 (블리츠 22, 몽타뉴 23) */
    static boolean shieldOp(int id) {
        return id == 22 || id == 23;
    }

    private static boolean ready(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !Rappel.isBleeding(p)
                && SiegeMode.gadgets(p) && !SiegeMode.planning(p);
    }

    private static boolean shield(ItemStack s) {
        return s.is(Siege.FLARE.get()) || s.is(Siege.TOWER.get());
    }

    public static ItemStack held(Player p) {
        return shield(p.getOffhandItem()) && (p.getMainHandItem().isEmpty() || GadgetKeys.pistol(p.getMainHandItem()))
                ? p.getOffhandItem() : p.getMainHandItem();
    }

    private static void equip(ServerPlayer p, int slot, ItemStack stack) {
        var inv = p.getInventory();
        if (!p.getOffhandItem().isEmpty() && p.getOffhandItem() != stack) {
            hint(p, "방패를 들려면 보조 손을 비워 주세요");
            return;
        }
        int gun = GadgetKeys.weaponSlot(p, false);
        if (gun < 0 || !GadgetKeys.pistol(inv.getItem(gun))) gun = -1;
        if (gun < 0 && slot >= 9 && !p.getMainHandItem().isEmpty()) {
            hint(p, "권총이나 빈 단축바 칸이 필요합니다");
            return;
        }
        if (p.isUsingItem()) p.releaseUsingItem();
        if (slot < inv.items.size()) {
            inv.setItem(slot, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.OFF_HAND, stack);
            stack.getOrCreateTag().putInt("GuardSlot", slot);
        }
        if (gun >= 9) inv.pickSlot(gun);
        else if (gun >= 0) inv.selected = gun;
        else if (slot < 9) inv.selected = slot;
        p.connection.send(new ClientboundSetCarriedItemPacket(inv.selected));
        p.inventoryMenu.broadcastChanges();
        p.playSound(M6S.S17_SHIELD_EQUIP.get(), 0.8f, 1);
    }

    static void select(ServerPlayer p, int id) {
        if (p.getOffhandItem().getItem() instanceof FieldKit k && k.id == id && shield(p.getOffhandItem())) {
            if (held(p) == p.getOffhandItem()) k.activate(p, p.getOffhandItem());
            else equip(p, net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, p.getOffhandItem());
            return;
        }
        var inv = p.getInventory();
        for (int i = 0; i < inv.items.size(); ++i) {
            ItemStack stack = inv.getItem(i);
            if (!(stack.getItem() instanceof FieldKit kit) || kit.id != id) continue;
            if (shield(stack)) {
                equip(p, i, stack);
                return;
            }
            kit.activate(p, stack);
            return;
        }
        hint(p, "남은 전용 장비가 없습니다");
    }

    static void hint(ServerPlayer p, String message) {
        p.displayClientMessage(Component.literal(message), true);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND && !shield(stack)) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer p) activate(p, stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private void activate(ServerPlayer p, ItemStack stack) {
        if (!p.getAbilities().instabuild && p.getTags().contains("hs_in") && GadgetKeys.score(p,"hs_ab") != id) return;
        if (!ready(p) || Drones.isDroning(p) || p.getCooldowns().isOnCooldown(this)) return;
        if (id == 21 || id == 24) {
            if (!(id == 21 ? Drones.deploy(p, stack) : ArcPack.place(p))) return;
            if (!p.isCreative()) stack.shrink(1);
            p.getCooldowns().addCooldown(this, 8);
            if (id == 21) hint(p, "감전 드론 · 우클릭으로 전기탄 발사");
            return;
        }
        if (stack != held(p)) return;
        var tag = stack.getOrCreateTag();
        if (id == 23) {
            boolean open = !tag.getBoolean("Extended");
            tag.putBoolean("Extended", open);
            p.getCooldowns().addCooldown(this, 10);
            p.playSound(open ? M6S.TOWER_OPEN.get() : M6S.S17_SHIELD_UNEQUIP.get(), 1, 1);
            hint(p, open ? "방패 확장 · 이동 속도 감소" : "방패 접힘");
            return;
        }
        int used = tag.getInt("Flashes");
        if (used >= 4 && !p.isCreative()) {
            hint(p, "섬광 소진");
            return;
        }
        if (!p.isCreative()) tag.putInt("Flashes", ++used);
        p.getCooldowns().addCooldown(this, 100);
        var l = p.serverLevel();
        Vec3 eye = p.getEyePosition(), dir = p.getLookAngle(), at = eye.add(dir.scale(0.6));
        l.sendParticles(ParticleTypes.FLASH, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        l.playSound(null, p.blockPosition(), M6S.FLARE_FIRE.get(), SoundSource.PLAYERS, 1, 1.4f);
        for (var e : l.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(6))) {
            Vec3 delta = e.getEyePosition().subtract(eye);
            if (e == p || e.isSpectator() || p.isAlliedTo(e) || delta.lengthSqr() > 36
                    || delta.normalize().dot(dir) < 0.5 || !p.hasLineOfSight(e)) continue;
            int ticks = delta.normalize().dot(e.getLookAngle()) < -0.25 ? 50 : 12;
            e.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, ticks, 19, false, false));
        }
        hint(p, "남은 섬광 " + (4 - used));
    }

    private static boolean extended(ItemStack s) {
        return s.is(Siege.TOWER.get()) && s.hasTag() && s.getTag().getBoolean("Extended");
    }

    @Override
    public void inventoryTick(ItemStack s, Level l, Entity e, int slot, boolean selected) {
        if (l.isClientSide || !(e instanceof ServerPlayer p) || !shield(s)) return;
        if (selected && p.getMainHandItem() == s && p.getOffhandItem().isEmpty() && ready(p)
                && !Drones.isDroning(p) && (p.isCreative() || !p.getTags().contains("hs_in") || GadgetKeys.score(p,"hs_ab") == id)) {
            equip(p, slot, s);
            return;
        }
        // 전환 시 빈 원래 칸으로만 복귀
        if (p.getOffhandItem() == s && held(p) != s && !GadgetKeys.swappingPistol(p) && s.hasTag() && s.getTag().contains("GuardSlot")) {
            int home = s.getTag().getInt("GuardSlot");
            var inv = p.getInventory();
            if (home >= 0 && home < inv.items.size() && home != inv.selected && inv.getItem(home).isEmpty()) {
                s.getTag().remove("GuardSlot");
                s.getTag().remove("Extended");
                p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                inv.setItem(home, s);
                p.inventoryMenu.broadcastChanges();
                return;
            }
        }
        if (!extended(s)) return;
        if (held(p) != s || !ready(p) || Drones.isDroning(p)) {
            s.getOrCreateTag().remove("Extended");
        } else if (p.tickCount % 5 == 0) {
            p.setSprinting(false);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 7, 2, false, false));
        }
    }

    @SubscribeEvent
    public static void shoot(com.tacz.guns.api.event.common.GunShootEvent event) {
        if (event.getShooter() instanceof Player p && extended(held(p))) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent e) {
        if (extended(held(e.getEntity()))) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void block(LivingAttackEvent ev) {
        if (!(ev.getEntity() instanceof ServerPlayer p) || !ready(p) || Drones.isDroning(p)) return;
        ItemStack s = held(p);
        if (!p.getAbilities().instabuild && p.getTags().contains("hs_in") && s.getItem() instanceof FieldKit kit && GadgetKeys.score(p, "hs_ab") != kit.id) return;
        if (!s.is(Siege.FLARE.get()) && !s.is(Siege.TOWER.get())) return;
        var src = ev.getSource();
        if (src.is(DamageTypeTags.IS_EXPLOSION) || !(src.is(DamageTypeTags.IS_PROJECTILE)
                || src.getDirectEntity() instanceof Projectile || src.getDirectEntity() instanceof LivingEntity)) return;
        Entity attacker = src.getEntity();
        Vec3 from = attacker != null ? attacker.getEyePosition() : src.getSourcePosition();
        if (from == null) return;
        Vec3 delta = from.subtract(p.getEyePosition());
        boolean full = extended(s);
        if (delta.multiply(1, 0, 1).normalize().dot(p.getLookAngle().multiply(1, 0, 1).normalize()) < (full ? 0.35 : 0.71)) return;
        if (Math.abs(delta.normalize().y) > (full ? 0.8 : 0.5)) return;
        if (!full && src.getDirectEntity() instanceof Projectile shot && !p.isCrouching()
                && shot.getY() < p.getY() + 0.48 && shot.distanceToSqr(p) < 4) return;
        ev.setCanceled(true);
        p.playSound(SoundEvents.SHIELD_BLOCK, 0.65f, 1);
    }

    public static void zap(ServerPlayer p, DroneEntity d) {
        if (d == null || !ready(p) || d.jammed() || !d.ownedBy(p) || !d.getPersistentData().getBoolean("m6sShock")) return;
        var l = p.serverLevel();
        var t = d.getPersistentData();
        long now = l.getGameTime();
        if (now < t.getLong("FireAt")) return;
        long debt = Math.max(0, t.getLong("Refill") - now);
        if (debt > 400) {
            hint(p, "전기탄 충전 중");
            return;
        }
        t.putLong("FireAt", now + 15);
        t.putLong("Refill", now + debt + 200);
        Vec3 a = d.getEyePosition(), ray = d.lookVector().scale(12);
        BlockHitResult wall = l.clip(new ClipContext(a, a.add(ray), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, d));
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(l, d, a, wall.getLocation(),
                d.getBoundingBox().expandTowards(ray).inflate(1), e -> e != p && e != d && e.isAlive()
                        && !e.isSpectator() && (Gadgets.is(e) || e instanceof LivingEntity), 0.04f);
        Vec3 end = hit == null ? wall.getLocation() : hit.getLocation();
        for (int i = 1; i <= 18; i++) {
            Vec3 v = a.lerp(end, i / 18.0);
            l.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 1, 0, 0, 0, 0);
        }
        d.playSound(M6S.JAMMER_ON.get(), 0.75f, 1.8f);
        hint(p, "전기탄 " + (2 - (debt + 199) / 200) + " / 3");
        if (hit == null) {
            if (wall.getType() == HitResult.Type.BLOCK) Cctv.destroy(l, wall.getBlockPos());
            return;
        }
        Entity target = hit.getEntity();
        if (target instanceof BarbedWireEntity || p.isAlliedTo(target)) return;
        if (Gadgets.is(target)) {
            if (Gadgets.enemy(p, target)) target.hurt(l.damageSources().thrown(d, p), 2);
        } else {
            // 감전은 상대를 밀지 않음
            Vec3 still = target.getDeltaMovement();
            target.hurt(l.damageSources().thrown(d, p), 1);
            target.setDeltaMovement(still);
        }
    }
}
