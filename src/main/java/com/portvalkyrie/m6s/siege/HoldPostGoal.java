package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * AI defenders of the hostage mode (pillagers tagged "hs_def") hold the room they were posted in: they drift
 * back to the post when idle, and give up a chase that takes them more than 8 blocks away from it.
 */
public class HoldPostGoal extends Goal {
    private final PathfinderMob mob;
    private final BlockPos post;

    public HoldPostGoal(PathfinderMob mob, BlockPos post) {
        this.mob = mob;
        this.post = post;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        double d = mob.blockPosition().distSqr(post);
        return d > (mob.getTarget() == null ? 6 : 64);
    }

    @Override
    public void start() {
        mob.getNavigation().moveTo(post.getX() + 0.5, post.getY(), post.getZ() + 0.5, 1.0);
    }

    @Override
    public boolean canContinueToUse() {
        return !mob.getNavigation().isDone() && mob.blockPosition().distSqr(post) > 2;
    }
}
