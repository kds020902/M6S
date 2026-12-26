package com.portvalkyrie.m6s.siege;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * The hostage map's breakable floorboards: breakable wood whose boards run along `axis` (x, the default, or z), set
 * from the placer's facing (the datapack writes it per room). The joists they leave run across them (FloorJoistsBlock).
 */
public class FloorBlock extends BreakableBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;

    public FloorBlock(Properties props) {
        super(Kind.WOOD, props);
        registerDefaultState(stateDefinition.any().setValue(CRACK, 0).setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(AXIS, ctx.getHorizontalDirection().getAxis());
    }

    /** a quarter turn swaps the boards' direction (structures, /clone with rotation) */
    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return turn(state, rotation, AXIS);
    }

    static BlockState turn(BlockState state, Rotation rotation, EnumProperty<Direction.Axis> axis) {
        return rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90
                ? state.setValue(axis, state.getValue(axis) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X) : state;
    }
}
