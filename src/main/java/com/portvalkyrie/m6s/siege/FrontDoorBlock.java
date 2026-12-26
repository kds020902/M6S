package com.portvalkyrie.m6s.siege;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The house's locked double front door (R6 House rework): dark wood, a dark-metal grille of rectangles over frosted
 * glass above, solid wood below, a pull bar by the meeting edge. Two blocks (HALF), 3 px thick where a shut vanilla
 * door stands; FACING and HINGE as a vanilla door's (the panel on the placer's side of the cell, the hinge on their
 * left or right), so two with opposite hinges make the pair. It never opens: a use only rattles it. Solid like the
 * walls (SolidWallBlock): never breaks, stops bullets, charges refuse it.
 */
public class FrontDoorBlock extends SolidWallBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final EnumProperty<DoorHingeSide> HINGE = BlockStateProperties.DOOR_HINGE;
    private static final VoxelShape NORTH = Block.box(0, 0, 13, 16, 16, 16);
    private static final VoxelShape SOUTH = Block.box(0, 0, 0, 16, 16, 3);
    private static final VoxelShape EAST = Block.box(0, 0, 0, 3, 16, 16);
    private static final VoxelShape WEST = Block.box(13, 0, 0, 16, 16, 16);

    public FrontDoorBlock(Properties props) {
        super(true, props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER)
                .setValue(HINGE, DoorHingeSide.LEFT));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, HINGE);
    }

    @Override
    public String refusal() {
        return "front_door";
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (s.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> NORTH;
        };
    }

    @Override
    public InteractionResult use(BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!level.isClientSide) {
            player.displayClientMessage(Component.translatable("message.m6s.door.locked").withStyle(ChatFormatting.GRAY), true);
            level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.8f, 0.9f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** as a vanilla door: facing the placer's way, hinged on the right when a door of the pair is on the left */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockPos pos = ctx.getClickedPos();
        Level level = ctx.getLevel();
        if (pos.getY() >= level.getMaxBuildHeight() - 1 || !level.getBlockState(pos.above()).canBeReplaced(ctx)) {
            return null;
        }
        Direction f = ctx.getHorizontalDirection();
        BlockState left = level.getBlockState(pos.relative(f.getCounterClockWise()));
        boolean pair = left.is(this) && left.getValue(FACING) == f && left.getValue(HALF) == DoubleBlockHalf.LOWER;
        return defaultBlockState().setValue(FACING, f).setValue(HINGE, pair ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState s, LivingEntity placer, ItemStack stack) {
        level.setBlock(pos.above(), s.setValue(HALF, DoubleBlockHalf.UPPER), 3);
    }

    /** the two halves go together: one gone, the other goes; each follows the other's facing and hinge */
    @Override
    public BlockState updateShape(BlockState s, Direction dir, BlockState n, LevelAccessor level, BlockPos pos, BlockPos npos) {
        DoubleBlockHalf half = s.getValue(HALF);
        if (dir.getAxis() == Direction.Axis.Y && (half == DoubleBlockHalf.LOWER) == (dir == Direction.UP)) {
            return n.is(this) && n.getValue(HALF) != half ? s.setValue(FACING, n.getValue(FACING)).setValue(HINGE, n.getValue(HINGE))
                    : Blocks.AIR.defaultBlockState();
        }
        return s;
    }

    @Override
    public boolean isPathfindable(BlockState s, BlockGetter level, BlockPos pos, PathComputationType type) {
        return false;   // locked
    }

    @Override
    public BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }
}
