package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Bullet-resistant glazing for the firing range (the user: "총알과 폭발에 안깨지는 유리"). Real ballistic glass is a
 * laminate of glass and polycarbonate, 19-90 mm thick, with a faint green edge tint; here it is a full block.
 * It is deliberately NOT a GlassBlock / AbstractGlassBlock and carries no glass tag: TACZ and the ballistics mods
 * shatter blocks they recognise as glass, and M6S's own bullet ray only passes its breakable walls and barriers,
 * so rounds stop here. Explosions cannot remove it either (resistance like bedrock, and the hook below).
 */
public class BallisticGlassBlock extends Block {

    public BallisticGlassBlock(Properties props) {
        super(props);
    }

    @Override
    public boolean skipRendering(BlockState state, BlockState next, Direction side) {
        return next.is(this) || super.skipRendering(state, next, side);
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    public boolean canDropFromExplosion(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        return false;
    }

    @Override
    public void onBlockExploded(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, Explosion explosion) {
        // stays: an explosion that lists this block (a mod bypassing resistance) still does not remove it
    }
}
