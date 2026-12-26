package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.softwall.SoftWall;
import com.tacz.guns.client.particle.BulletHoleParticle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * wallres2 (2026-11-26, the user's "marks that remain after blowing it up"): TACZ 1.2.0's bullet hole (a small dark
 * square on the face a bullet hit, client/particle/BulletHoleParticle) is taken away by its own shouldRemove, each tick,
 * only when its block is air or the block's whole shape no longer reaches within 0.1 of it. A pilot soft wall block never
 * goes to air and its shape's bounds span whatever is left of it (a sill, a stud, the top of the wall), so the holes shot
 * into drywall that a breach, a blast or the sledge took stayed hanging in the air. On a pilot wall the hole now goes as
 * soon as no box of what is left of the wall is within 0.1 block of it (SoftWall.decalGone). Every other block: TACZ's
 * own test, untouched. TACZ's own names (not obfuscated); not required: without it the holes stay as before.
 */
@Mixin(value = BulletHoleParticle.class, remap = false)
public abstract class BulletHoleMixin {
    @Shadow
    @Final
    private BlockPos pos;

    @Inject(method = "shouldRemove", at = @At("HEAD"), cancellable = true, require = 0)
    private void m6s$pilotWall(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && (SoftWall.decalGone(mc.level, pos, ((Particle) (Object) this).getBoundingBox().getCenter())
                || com.portvalkyrie.m6s.siege.softwall.SoftFloor.decalGone(mc.level, pos, ((Particle) (Object) this).getBoundingBox().getCenter()))) {
            cir.setReturnValue(true);
        }
    }
}
