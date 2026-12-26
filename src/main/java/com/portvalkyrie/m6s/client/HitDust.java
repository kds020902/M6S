package com.portvalkyrie.m6s.client;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.extensions.common.IClientBlockExtensions;
import net.minecraft.client.particle.ParticleEngine;

/** 모양이 비어 있는 칸을 때리면 게임이 가루를 뿌리려다 꺼짐. 빈 칸이면 가루를 건너뜀 */
public final class HitDust implements IClientBlockExtensions {
    public static final HitDust INSTANCE = new HitDust();

    private HitDust() {
    }

    @Override
    public boolean addHitEffects(BlockState state, Level level, HitResult target, ParticleEngine manager) {
        return target instanceof BlockHitResult hit && state.getShape(level, hit.getBlockPos()).isEmpty();
    }
}
