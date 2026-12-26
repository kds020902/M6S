package com.portvalkyrie.m6s.siege.softwall;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * m6s:pilot_drywall (2026-11-17, PILOT ONLY): a thin soft wall, 4/16 thick and centred in its cell, two drywall surfaces
 * on a wooden frame, holed where it is hit (siege/softwall/SoftWallCore has its geometry and the rules). Put down by an
 * operator from the creative tab only; no map uses it and no other block changes for it.
 * <p>
 * AXIS: the way the wall runs (it faces the player who put it down). LO / HI: the same kind of wall goes on beyond its
 * -u / +u end; ARM_LO / ARM_HI: a wall running the other way meets it on its -n / +n side (a corner or a T: an arm of
 * this block reaches it); DOWN / UP: the same run below / above (no plate there). All of them follow the neighbours
 * (updateShape), by SoftWallCore.Layout.of, one rule for every block, so the blocks of a corner always agree.
 * <p>
 * Drawn in the chunk mesh from its block entity's look (client/SoftWallModel, SoftWallLook); its outline and collision are what is left of it
 * (SoftWall.shape / collision: dynamicShape, never cached by state). A creative player's empty hand on it: its record
 * (right click), or, sneaking, the whole connected wall whole again.
 */
public class PilotDrywallBlock extends Block implements EntityBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public static final BooleanProperty LO = BooleanProperty.create("lo"), HI = BooleanProperty.create("hi"),
            ARM_LO = BooleanProperty.create("arm_lo"), ARM_HI = BooleanProperty.create("arm_hi"),
            DOWN = BlockStateProperties.DOWN, UP = BlockStateProperties.UP;

    public PilotDrywallBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(LO, false).setValue(HI, false)
                .setValue(ARM_LO, false).setValue(ARM_HI, false).setValue(DOWN, false).setValue(UP, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, LO, HI, ARM_LO, ARM_HI, DOWN, UP);
    }

    /** 0: runs along x, 1: along z */
    public static int axis(BlockState s) {
        return s.getValue(AXIS) == Direction.Axis.X ? 0 : 1;
    }

    public static SoftWallCore.Layout layout(BlockState s) {
        return new SoftWallCore.Layout(axis(s), s.getValue(LO), s.getValue(HI), s.getValue(ARM_LO), s.getValue(ARM_HI), s.getValue(DOWN), s.getValue(UP));
    }

    /** the directions of -u, +u, -n, +n for a wall of this axis */
    public static Direction[] dirs(int axis) {
        return axis == 0 ? new Direction[]{Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH}
                : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    }

    /** the state with its connections from the neighbours (SoftWallCore.Layout.of) */
    public BlockState connected(BlockState s, BlockGetter level, BlockPos pos) {
        int a = axis(s);
        Direction[] d = dirs(a);
        int[] n = new int[6];
        for (int i = 0; i < 4; i++) {
            n[i] = axisAt(level, pos.relative(d[i]));
        }
        n[4] = axisAt(level, pos.below());
        n[5] = axisAt(level, pos.above());
        SoftWallCore.Layout L = SoftWallCore.Layout.of(a, n);
        return s.setValue(LO, L.lo).setValue(HI, L.hi).setValue(ARM_LO, L.armLo).setValue(ARM_HI, L.armHi).setValue(DOWN, L.down).setValue(UP, L.up);
    }

    private static int axisAt(BlockGetter level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (!(s.getBlock() instanceof PilotDrywallBlock)) {
            s = SoftWall.housed(level, p, s);      // 블랙 미러가 서 있는 칸: 원래 시범 벽으로 이어 붙임
            if (s == null) {
                return -1;
            }
        }
        return axis(s);
    }

    /** facing the player who puts it down: it runs across their look */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction.Axis along = ctx.getHorizontalDirection().getClockWise().getAxis();
        return connected(defaultBlockState().setValue(AXIS, along), ctx.getLevel(), ctx.getClickedPos());
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return connected(state, level, pos);
    }

    /**
     * wallres2 (2026-11-26): its layout changed because a wall block round it went (mined, replaced): the parts the new
     * layout shows that the old one did not come in gone (SoftWallCore.exposeAbsent), and the wall round it settles at the
     * end of the tick. Server only.
     */
    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this)) com.portvalkyrie.m6s.siege.WallHoles.filled(level, pos);
        if (!level.isClientSide && old.getBlock() == this && old != state) {
            SoftWall.layoutChanged(level, pos, layout(old), layout(state));
        }
    }

    /** taken away (mined in creative, replaced by a block put in its empty cell): its record goes with it, the walls round it settle */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!level.isClientSide && !now.is(this)) {
            SoftWall.removed(level, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /**
     * Nothing of the wall left in it (no drywall, frame or steel: SoftWallCore.vacant): any block may be put down in its
     * place, as in air (wallres2). A block with anything of the wall left stays a wall.
     */
    @Override
    @SuppressWarnings("deprecation")
    public boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        return SoftWall.vacant(ctx.getLevel(), ctx.getClickedPos());
    }

    /** by hand: a creative player only (survival had 1.5 s by hand before, adventure never); the map's own tools are its damage */
    @Override
    @SuppressWarnings("deprecation")
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return player.getAbilities().instabuild ? super.getDestroyProgress(state, player, level, pos) : 0f;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PilotDrywallBlockEntity(pos, state);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientBlockExtensions> consumer) {
        consumer.accept(com.portvalkyrie.m6s.client.HitDust.INSTANCE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SoftWall.shape(state, level, pos);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SoftWall.collision(state, level, pos, ctx);
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SoftWall.shape(state, level, pos);
    }

    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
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

    /** a creative player's empty hand: what the record holds (right click), the connected wall whole again (sneaking) */
    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getAbilities().instabuild || !player.getItemInHand(hand).isEmpty() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel sl) {
            if (player.isShiftKeyDown()) {
                int n = SoftWall.resetConnected(sl, pos);
                player.displayClientMessage(Component.translatable("message.m6s.softwall.reset", n).withStyle(ChatFormatting.GREEN), true);
            } else {
                player.displayClientMessage(SoftWall.describe(sl, pos).copy().withStyle(ChatFormatting.GRAY), false);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
