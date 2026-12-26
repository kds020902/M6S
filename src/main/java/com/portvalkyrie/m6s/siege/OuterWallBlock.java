package com.portvalkyrie.m6s.siege;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import java.util.Map;

/**
 * An outer wall in one block, brick or siding outside and drywall inside, so the house needs no skin layer in
 * front of its walls. NORTH/EAST/SOUTH/WEST true: that face is the outside (up and down always are). A solid wall
 * in every other way (SolidWallBlock): never breaks, stops bullets, charges refuse it. Placed by hand, the face
 * toward the placer is inside and the one away from them outside; the datapack gives every face explicitly.
 */
public class OuterWallBlock extends SolidWallBlock {
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    private static final Map<Direction, BooleanProperty> FACE = Map.of(Direction.NORTH, NORTH, Direction.EAST, EAST,
            Direction.SOUTH, SOUTH, Direction.WEST, WEST);

    public OuterWallBlock(Properties props) {
        super(false, props);
        registerDefaultState(stateDefinition.any().setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACE.get(ctx.getHorizontalDirection()), true);
    }

    @Override
    public BlockState rotate(BlockState s, Rotation r) {
        BlockState out = s;
        for (Direction d : FACE.keySet()) {
            out = out.setValue(FACE.get(r.rotate(d)), s.getValue(FACE.get(d)));
        }
        return out;
    }

    @Override
    public BlockState mirror(BlockState s, Mirror m) {
        BlockState out = s;
        for (Direction d : FACE.keySet()) {
            out = out.setValue(FACE.get(m.mirror(d)), s.getValue(FACE.get(d)));
        }
        return out;
    }
}
