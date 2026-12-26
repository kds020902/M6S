package com.portvalkyrie.m6s.match;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The gun raised at a wall, at half the reach (the user, 2026-11-17). Tacz-Animation-Additions (1.2.13) decides it in
 * one place, TaczWallObstructionCommon.isMuzzleObstructed(LivingEntity, double length): a COLLIDER ray from the eyes
 * along the look for clamp(length, 0.05, 2.5), length from the gun's kind (LocknarConfig.lengthForKind: sniper 1.0,
 * rifle 0.8, shotgun 0.8, SMG 0.6, pistol 0.4). That one method feeds the first-person raise
 * (TaczWallObstructionClient.computeObstructedNow, every client tick), the third-person pose
 * (TaczWallObstructionThirdPersonClient, 5-tick cache) and the shot blocked on the server (onAnyForgeEvent cancels
 * TaCZ's fire event), so mixin/WallObstructionMixin hands that method to {@link #obstructed} and all three go by this
 * one rule:
 * <ul>
 * <li>raised when the wall is within {@link #TRIGGER} x the old reach;</li>
 * <li>once raised, it stays up until the wall is farther than {@link #RELEASE} x (the edge does not flicker);</li>
 * <li>the "once raised" memory is per entity object (the client's and the server's entities are separate, so the
 * integrated server and the client never share it) and lasts {@link #MEMORY_TICKS} ticks after the last check that
 * found the wall: the server only checks when a shot is tried, so a stale memory falls back to the trigger rule, the
 * same one the client used to let that shot through.</li>
 * </ul>
 * The rest of the method is kept as it was: the same eyes, look, COLLIDER/no fluid, a hit counts on a non-air block
 * with a collision shape; a missing or spectating entity is never obstructed.
 */
public final class WallRaise {
    /** of the old reach (clamp(length, 0.05, 2.5)): raised inside this */
    public static final double TRIGGER = 0.5;
    /** of the old reach: lowered again only beyond this */
    public static final double RELEASE = 0.6;
    /** how long "it was raised" is remembered without another check, ticks (the third-person cache is 5) */
    public static final int MEMORY_TICKS = 8;
    /** TAA's own clamp of the length */
    public static final double MIN_REACH = 0.05, MAX_REACH = 2.5;

    /** the game tick each entity was last found obstructed */
    private static final Map<Entity, Long> RAISED = Collections.synchronizedMap(new WeakHashMap<>());

    private WallRaise() {
    }

    /** the reach the wall must come within, from TAA's length */
    public static double triggerReach(double length) {
        return clamp(length) * TRIGGER;
    }

    /** the reach the wall must leave before the gun comes down */
    public static double releaseReach(double length) {
        return clamp(length) * RELEASE;
    }

    private static double clamp(double length) {
        return Math.max(MIN_REACH, Math.min(MAX_REACH, length));
    }

    public static boolean obstructed(LivingEntity entity, double length) {
        if (entity == null || entity.level() == null || entity.isSpectator()) {
            return false;
        }
        Level level = entity.level();
        long now = level.getGameTime();
        Long last = RAISED.get(entity);
        boolean was = last != null && now - last >= 0 && now - last <= MEMORY_TICKS;
        double reach = was ? releaseReach(length) : triggerReach(length);
        Vec3 eye = entity.getEyePosition(1.0F);
        Vec3 end = eye.add(entity.getLookAngle().scale(reach));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
        boolean blocked = false;
        if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            blocked = !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
        }
        if (blocked) {
            RAISED.put(entity, now);
        } else if (last != null) {
            RAISED.remove(entity);
        }
        return blocked;
    }
}
