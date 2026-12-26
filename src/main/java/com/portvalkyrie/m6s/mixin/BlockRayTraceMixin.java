package com.portvalkyrie.m6s.mixin;

import com.portvalkyrie.m6s.siege.AshRounds;
import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.BulletFlags;
import com.portvalkyrie.m6s.siege.GrenadeDebug;
import com.tacz.guns.util.block.BlockRayTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.ArrayDeque;

/**
 * What a TACZ bullet's block trace meets of ours (immersive_ballistic's gun pack empties tacz:bullet_ignore, so the
 * passing is ours). Barriers are never met (the maps use them as see-through walls bullets fly over). A floor joist is
 * met only where the bullet meets its beams.
 * <p>
 * Our wood and barricades (Breakables.bulletPasses) let bullets through, and their damage is Breakables.bulletPass's,
 * one path. What they give the trace (2026-11-16; before, every bullet got null and never touched them):
 * <ul>
 *   <li>with tacz-tweaks: the real hit. tacz-tweaks asks us whether it pierces (TaczTweaksInteractionMixin: yes), so
 *   the bullet goes on as before, and plays its pack's pierce particles and sound at the very point it went in: the
 *   contact. It breaks nothing and adds no damage of its own (that handler is replaced whole).</li>
 *   <li>without tacz-tweaks: null (TACZ alone stops a bullet on any hit, so the wood's allowed pass would be lost);
 *   bulletPass gives the contact itself.</li>
 *   <li>an explosive round (a launcher's grenade, TACZ's "explosion"): the real hit either way, and nothing of ours
 *   lets it through, so it bursts on the wood it meets, by TACZ's own rules (its delay, its blast), instead of flying on
 *   and bursting on whatever is behind. Its blast opens the wall as every blast does (SiegeEvents.onDetonate ->
 *   Breakables.blast); explosive rounds do no bullet damage to walls (BulletWall.skip), so nothing counts twice.</li>
 *   <li>Ash's rounds (siege/AshRounds, tagged AshRounds.TAG): stop on the first block they meet, as before.</li>
 *   <li>a Black Mirror's cell: its glass and the wall left round the window apart (BlackMirror.bulletHit).</li>
 * </ul>
 * Which bullet a trace is for is read from its ClipContext (the bullet is its collision context's entity; the field by
 * its runtime name, the project has no refmap) at the start of rayTraceBlocks and put back at its end, so a trace made
 * inside it (an explosion's) has its own answer.
 * <p>
 * 2026-11-17 (check 10): the explosive round's case above never happened in the game. TACZ asks tacz:bullet_ignore
 * BEFORE it asks for the block's hit (BlockRayTrace.lambda$rayTraceBlocks$1: AmmoBlockConfigRead.canPassThrough, then
 * IGNORES, then getBlockHitResult, read from the 1.2.0 jar), and M6S's own data puts our wood, floors, hatches and
 * barricades in that tag (replace false); the world's pack list loads mod:immersive_ballistic (its replace-true empty
 * tag) BEFORE mod:m6s, so the tag the game has still holds them. A launcher's round was never shown our wood at all: it
 * flew on through walls, floors and hatches and burst on whatever came next (concrete, a joist's beam, the floor below,
 * or its 30 s delay). Now the tag is lifted for an explosive round on our own blocks ({@link #m6s$liftIgnore}) as it is
 * for Ash's, and the rest goes as written above. Normal rounds are not touched (they still skip our wood in the trace
 * and do their damage by Breakables.bulletPass). siege/GrenadeDebug has a row for each step when it is switched on.
 */
@Mixin(value = BlockRayTrace.class, remap = false)
public abstract class BlockRayTraceMixin {
    @Unique
    private static final int ASH = 1, EXPLOSIVE = 2;
    @Unique
    private static final ThreadLocal<ArrayDeque<Integer>> m6s$trace = new ThreadLocal<>();
    /** the trace now being made: its entity (the bullet) in a one-element array (null: none), with m6s$trace */
    @Unique
    private static final ThreadLocal<ArrayDeque<Entity[]>> m6s$who = new ThreadLocal<>();
    @Unique
    private static Field m6s$context;

    @Unique
    private static ArrayDeque<Integer> m6s$stack() {
        ArrayDeque<Integer> d = m6s$trace.get();
        if (d == null) {
            d = new ArrayDeque<>();
            m6s$trace.set(d);
        }
        return d;
    }

    @Unique
    private static ArrayDeque<Entity[]> m6s$whoStack() {
        ArrayDeque<Entity[]> d = m6s$who.get();
        if (d == null) {
            d = new ArrayDeque<>();
            m6s$who.set(d);
        }
        return d;
    }

    /** the entity the trace's collision context carries (the bullet), null for a trace that has none */
    @Unique
    private static Entity m6s$entity(ClipContext ctx) {
        try {
            if (m6s$context == null) {
                m6s$context = ObfuscationReflectionHelper.findField(ClipContext.class, "f_45686_");   // collisionContext
            }
            return m6s$context.get(ctx) instanceof EntityCollisionContext ec ? ec.getEntity() : null;
        } catch (RuntimeException | IllegalAccessException e) {
            return null;
        }
    }

    /** the bullet's flags (ASH, EXPLOSIVE), 0 for anything else's trace */
    @Unique
    private static int m6s$flags(Entity e) {
        return e == null ? 0 : (AshRounds.isAsh(e) ? ASH : 0) | (BulletFlags.explosive(e) ? EXPLOSIVE : 0);
    }

    @Unique
    private static int m6s$current() {
        Integer b = m6s$stack().peek();
        return b == null ? 0 : b;
    }

    /** the entity of the trace now being made (the bullet), null if none */
    @Unique
    private static Entity m6s$currentEntity() {
        Entity[] e = m6s$whoStack().peek();
        return e == null ? null : e[0];
    }

    @Inject(method = "rayTraceBlocks", at = @At("HEAD"))
    private static void m6s$traceStart(Level level, ClipContext ctx, CallbackInfoReturnable<BlockHitResult> cir) {
        ArrayDeque<Integer> d = m6s$stack();
        ArrayDeque<Entity[]> w = m6s$whoStack();
        if (d.size() > 16 || w.size() > 16) {
            d.clear();                // traces left open by an exception: never more than a few are nested
            w.clear();
        }
        Entity e = m6s$entity(ctx);
        d.push(m6s$flags(e));
        w.push(new Entity[]{e});
    }

    @Inject(method = "rayTraceBlocks", at = @At("RETURN"))
    private static void m6s$traceEnd(Level level, ClipContext ctx, CallbackInfoReturnable<BlockHitResult> cir) {
        m6s$stack().poll();
        m6s$whoStack().poll();
    }

    /**
     * tacz:bullet_ignore (TACZ's IGNORES predicate, asked before the block's hit): nothing is ignored for an Ash round;
     * our own blocks (Breakables.bulletPasses: wood, floors, hatches, barricades) are not ignored for an explosive round,
     * so it meets them and bursts there by TACZ's rules. Other mods' members of the tag (and the map's barrier, which
     * m6s$passWood leaves out anyway) stay ignored. Not required: a TACZ that builds it otherwise only loses this
     * (BulletPierceMixin.m6s$net still bursts the round on our wood).
     */
    @Inject(method = "lambda$static$0(Lnet/minecraft/world/level/block/state/BlockState;)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private static void m6s$liftIgnore(BlockState state, CallbackInfoReturnable<Boolean> cir) {
        int flags = m6s$current();
        if ((flags & ASH) != 0) {
            cir.setReturnValue(false);
            return;
        }
        if ((flags & EXPLOSIVE) != 0 && state != null && Breakables.bulletPasses(state)) {
            cir.setReturnValue(false);
            if (GrenadeDebug.on()) {
                Entity e = m6s$currentEntity();
                GrenadeDebug.row(e == null ? null : e.level(), "ignore", "by=" + GrenadeDebug.who(e) + " block=" + GrenadeDebug.block(state)
                        + " is in tacz:bullet_ignore -> lifted (explosive round)");
            }
        }
    }

    @Inject(method = "getBlockHitResult", at = @At("HEAD"), cancellable = true)
    private static void m6s$passWood(Level level, ClipContext ctx, BlockPos pos, BlockState state, CallbackInfoReturnable<BlockHitResult> cir) {
        // a free shield standing on a slab: its foot reaches down into this cell from the shield cell above (2026-11-16)
        BlockHitResult foot = com.portvalkyrie.m6s.siege.ShieldGeom.footHit(level, ctx.getFrom(), ctx.getTo(), pos);
        if (foot != null) {
            BlockHitResult own = ctx.getBlockShape(state, level, pos).clip(ctx.getFrom(), ctx.getTo(), pos);
            cir.setReturnValue(own != null && own.getLocation().distanceToSqr(ctx.getFrom()) < foot.getLocation().distanceToSqr(ctx.getFrom()) ? own : foot);
            return;
        }
        int flags = m6s$current();
        boolean ash = (flags & ASH) != 0, explosive = (flags & EXPLOSIVE) != 0;
        // the pilot soft wall (2026-11-17, siege/softwall): a normal round gets the point it stopped at in this cell this tick
        // (Breakables.bulletPass worked it out a moment before on the same step) or nothing, so it flies on through the holes
        // and what it paid for; an explosive round, Ash's or any other trace gets the first material it meets
        if (com.portvalkyrie.m6s.siege.softwall.SoftWall.is(state)) {
            cir.setReturnValue(com.portvalkyrie.m6s.siege.softwall.SoftWall.traceHit(level, ctx.getFrom(), ctx.getTo(), pos, state, m6s$currentEntity(), ash, explosive));
            m6s$debug(level, pos, state, explosive, cir.getReturnValue() == null ? "pilot soft wall: through"
                    : "pilot soft wall: met at " + GrenadeDebug.at(cir.getReturnValue().getLocation()));
            return;
        }
        if (state.getBlock() instanceof com.portvalkyrie.m6s.siege.FloorJoistsBlock) {   // the beams stop it, the gaps let it on
            cir.setReturnValue(ash || explosive ? com.portvalkyrie.m6s.siege.softwall.SoftFloor.firstContact(level, pos, state, ctx.getFrom(), ctx.getTo())
                    : com.portvalkyrie.m6s.siege.FloorJoistsBlock.bulletShape(state).clip(ctx.getFrom(), ctx.getTo(), pos));
            m6s$debug(level, pos, state, explosive, cir.getReturnValue() == null ? "joists: through a gap"
                    : "joists: a beam at " + GrenadeDebug.at(cir.getReturnValue().getLocation()));
            return;
        }
        if (state.is(net.minecraft.world.level.block.Blocks.BARRIER)) {
            cir.setReturnValue(null);
            return;
        }
        if (state.getBlock() instanceof com.portvalkyrie.m6s.siege.BlackMirrorBlock) {
            cir.setReturnValue(com.portvalkyrie.m6s.siege.BlackMirror.bulletHit(level, ctx.getFrom(), ctx.getTo(), pos, state, ash, explosive, Breakables.tweaks()));
            m6s$debug(level, pos, state, explosive, cir.getReturnValue() == null ? "mirror: through"
                    : "mirror: met at " + GrenadeDebug.at(cir.getReturnValue().getLocation()));
            return;
        }
        // our wood: met by an Ash round, an explosive round, and (as a pierce) with tacz-tweaks; else flown through
        if (Breakables.bulletPasses(state)) {
            if (!ash && !explosive && !Breakables.tweaks()) {
                cir.setReturnValue(null);
            }
            m6s$debug(level, pos, state, explosive, cir.isCancelled() ? "through (no hit)" : "the block's own hit (TACZ goes on with it)");
        }
    }

    /** GrenadeDebug's trace row for a watched round (GrenadeDebug.watched) on one of our blocks */
    @Unique
    private static void m6s$debug(Level level, BlockPos pos, BlockState state, boolean explosive, String answer) {
        if (!GrenadeDebug.on()) {
            return;
        }
        Entity e = m6s$currentEntity();
        if (GrenadeDebug.watched(e, explosive)) {
            GrenadeDebug.row(level, "trace", "by=" + GrenadeDebug.who(e) + " explosive=" + explosive + " block=" + GrenadeDebug.block(state)
                    + " pos=" + pos.toShortString() + " -> " + answer);
        }
    }
}
