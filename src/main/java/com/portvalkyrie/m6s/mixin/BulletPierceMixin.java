package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.BulletFlags;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.api.TimelessAPI;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Bullets damage the hostage map's wood and barricades they pass. The step a bullet is about to trace this tick
 * (its position and motion at the HEAD of onBulletTick) is walked against the blocks it crosses. Not at RETURN:
 * tacz-tweaks cancels onBulletTick right after its own block ray trace. The bullet's wall damage is worked out
 * once from its damage, ammo and the gun's pellet count (Breakables.BulletWall): this is the one place a bullet
 * damages our walls (the traces only say where it meets them: BlockRayTraceMixin, TaczTweaksInteractionMixin).
 * It also tells the traces whether it is an explosive round (siege/BulletFlags).
 * <p>
 * 2026-11-17 (check 10): an explosive round's whole step this tick (its position to its position plus its motion, the
 * segment TACZ's own trace takes next) is judged here first ({@link #m6s$net}, Breakables.grenadeContact): when the first
 * thing on it is our wood, floor, hatch or barricade, the round is burst there by TACZ's own onHitBlock (its event, its
 * explosion at the contact, gone), and TACZ's tick is not run, so it can never fly on through; anything else first (an
 * entity, concrete, a joist's beam, a mirror, steel) is left to TACZ's trace as before. Not when its delay ran out this
 * tick (TACZ bursts it where it is) and never on a client (TACZ's onBulletTick is the server's only, so no second blast).
 * siege/GrenadeDebug's spawn, net and hit rows are written here.
 */
@Mixin(value = EntityKineticBullet.class, remap = false)
public abstract class BulletPierceMixin implements BulletFlags {
    @Shadow
    private ResourceLocation gunId;
    @Shadow
    private boolean explosion;
    @Shadow
    private int explosionDelayCount;
    /** TACZ's 1 / (projectiles of the shot) on each of them (applyShotgunDamageSpread), 1 for a single round */
    @Shadow
    private float damageModifier;
    @Unique
    private boolean m6s$seen;

    @Shadow
    protected abstract void onHitBlock(net.minecraft.world.phys.BlockHitResult result, Vec3 startVec, Vec3 endVec);
    @Unique
    private final Breakables.BulletWall m6s$wall = new Breakables.BulletWall();

    @Override
    public boolean m6s$explosive() {
        return explosion;
    }

    @Override
    public Breakables.BulletWall m6s$wall() {
        return m6s$wall;
    }

    /**
     * A bullet made from a marked Ash launcher (siege/AshRounds.marked: the stack TACZ fires it from) is tagged as Ash's
     * round, on the server, before its first tick. The constructor every bullet of a gun goes through (TACZ's own
     * public ones call it); its descriptor has class names only, the same at run time.
     */
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;"
            + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;"
            + "Lnet/minecraft/resources/ResourceLocation;ZLcom/tacz/guns/resource/pojo/data/gun/GunData;Lcom/tacz/guns/resource/pojo/data/gun/BulletData;)V",
            at = @At("RETURN"))
    private void m6s$markAsh(net.minecraft.world.entity.EntityType<?> type, net.minecraft.world.level.Level level, net.minecraft.world.entity.LivingEntity shooter,
                             net.minecraft.world.item.ItemStack gun, ResourceLocation ammo, ResourceLocation gunId, ResourceLocation display, boolean tracer,
                             com.tacz.guns.resource.pojo.data.gun.GunData gunData, com.tacz.guns.resource.pojo.data.gun.BulletData bulletData, CallbackInfo ci) {
        if (!level.isClientSide && com.portvalkyrie.m6s.siege.AshRounds.marked(gun)) {
            ((Entity) (Object) this).addTag(com.portvalkyrie.m6s.siege.AshRounds.TAG);
        }
    }

    @Inject(method = "onBulletTick", at = @At("HEAD"), cancellable = true)
    private void m6s$step(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 from = self.position();
        if (!m6s$seen) {
            m6s$seen = true;
            if (com.portvalkyrie.m6s.siege.GrenadeDebug.on() && com.portvalkyrie.m6s.siege.GrenadeDebug.watched(self, explosion)) {
                EntityKineticBullet b = (EntityKineticBullet) (Object) this;
                com.portvalkyrie.m6s.siege.GrenadeDebug.row(level, "spawn", "by=" + com.portvalkyrie.m6s.siege.GrenadeDebug.who(self) + " gun=" + gunId
                        + " ammo=" + b.getAmmoId() + " class=" + self.getClass().getName() + " explode=" + explosion + " delay=" + explosionDelayCount
                        + " at=" + com.portvalkyrie.m6s.siege.GrenadeDebug.at(from) + " speed=" + String.format(java.util.Locale.ROOT, "%.2f", self.getDeltaMovement().length()));
            }
        }
        if (explosion && m6s$net(level, self, from)) {
            ci.cancel();
            return;
        }
        if (!m6s$wall.ready()) {
            // the projectiles this shot was spread over: TACZ's own damageModifier (1 / N, set for every gun by shootOnce,
            // after any attachment changed bullet_amount); the gun data's count is only logged beside it
            EntityKineticBullet bullet = (EntityKineticBullet) (Object) this;
            int pellets = damageModifier > 0f && damageModifier < 0.999f ? Math.max(1, Math.round(1f / damageModifier)) : 1;
            java.util.Optional<com.tacz.guns.resource.index.CommonGunIndex> index = gunId == null ? java.util.Optional.empty() : TimelessAPI.getCommonGunIndex(gunId);
            int data = index.map(i -> i.getBulletData().getBulletAmount()).orElse(1);
            String gunType = index.map(i -> i.getType()).orElse("");
            m6s$wall.init(bullet.getDamage(from), bullet.getAmmoId(), gunId, pellets, data, gunType, explosion);
        }
        Breakables.bulletPass(level, from, self.getDeltaMovement(), m6s$wall);
        // a Black Mirror: its canister goes off under any round that meets it first; its pane cracks under a direct hit of
        // an allowed launcher's round (the id check is BlackMirror's); an Ash round's glass hit is AshRounds' (its block hit)
        com.portvalkyrie.m6s.siege.BlackMirror.bulletStep(level, gunId, from, self.getDeltaMovement(),
                com.portvalkyrie.m6s.siege.AshRounds.isAsh(self), ((EntityKineticBullet) (Object) this).getOwner());
    }

    /**
     * An explosive round's step, judged whole (see the class comment): true when it was burst on our wood here (the
     * caller cancels TACZ's tick), false to let TACZ's own trace go on.
     */
    @Unique
    private boolean m6s$net(ServerLevel level, Entity self, Vec3 from) {
        Vec3 to = from.add(self.getDeltaMovement());
        if (explosionDelayCount <= 0 || self.getDeltaMovement().lengthSqr() < 1e-8) {
            return false;                     // its delay is out: TACZ bursts it where it is this tick
        }
        com.portvalkyrie.m6s.siege.Breakables.GrenadeContact c = com.portvalkyrie.m6s.siege.Breakables.grenadeContact(level, self, from, to);
        boolean act = c != null && c.ours();
        String why = c == null ? "nothing on the step" : !c.ours() ? "first " + com.portvalkyrie.m6s.siege.GrenadeDebug.block(c.state()) + ": TACZ's trace" : null;
        if (act && com.tacz.guns.util.EntityUtil.findEntityOnPath((net.minecraft.world.entity.projectile.Projectile) self, from, c.hit().getLocation()) != null) {
            act = false;                      // someone stands before the wall: TACZ's trace hits them first
            why = "an entity before " + com.portvalkyrie.m6s.siege.GrenadeDebug.block(c.state()) + ": TACZ's trace";
        }
        if (com.portvalkyrie.m6s.siege.GrenadeDebug.on()) {
            com.portvalkyrie.m6s.siege.GrenadeDebug.row(level, "net", "by=" + com.portvalkyrie.m6s.siege.GrenadeDebug.who(self) + " step " + com.portvalkyrie.m6s.siege.GrenadeDebug.at(from)
                    + " -> " + com.portvalkyrie.m6s.siege.GrenadeDebug.at(to) + (act ? " first " + com.portvalkyrie.m6s.siege.GrenadeDebug.block(c.state()) + " at "
                    + com.portvalkyrie.m6s.siege.GrenadeDebug.at(c.hit().getLocation()) + ": burst there (TACZ onHitBlock)" : ": " + why));
        }
        if (!act) {
            return false;
        }
        // a mirror's canister on the way before the wall still goes off under it, as on any step
        com.portvalkyrie.m6s.siege.BlackMirror.bulletStep(level, gunId, from, c.hit().getLocation().subtract(from),
                com.portvalkyrie.m6s.siege.AshRounds.isAsh(self), ((EntityKineticBullet) (Object) this).getOwner());
        onHitBlock(c.hit(), from, to);
        return true;
    }

    @Inject(method = "onHitBlock", at = @At("HEAD"))
    private void m6s$hitRow(net.minecraft.world.phys.BlockHitResult hit, Vec3 start, Vec3 end, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (com.portvalkyrie.m6s.siege.GrenadeDebug.on() && !self.level().isClientSide && com.portvalkyrie.m6s.siege.GrenadeDebug.watched(self, explosion)) {
            com.portvalkyrie.m6s.siege.GrenadeDebug.row(self.level(), "hit", "by=" + com.portvalkyrie.m6s.siege.GrenadeDebug.who(self) + " type=" + hit.getType()
                    + " block=" + com.portvalkyrie.m6s.siege.GrenadeDebug.block(self.level().getBlockState(hit.getBlockPos())) + " pos=" + hit.getBlockPos().toShortString()
                    + " at=" + com.portvalkyrie.m6s.siege.GrenadeDebug.at(hit.getLocation()) + " explode=" + explosion);
        }
    }
}
