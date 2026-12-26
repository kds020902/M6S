package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.siege.softwall.PilotDrywallBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 드론 구멍: 벽 맨 아래 칸에 놓는 부서지지 않는 벽. 아래쪽 12x6픽셀이 뚫려 있어 드론·총알·투척물은 지나가고 사람은 못 지나감.
 * AXIS는 벽이 뻗은 방향(구멍은 그 직각), THIN은 얇은 석고벽(pilot_drywall)과 같은 두께. 겉모습은 옆 벽을 따라감(DroneHoleBlockEntity).
 */
public class DroneHoleBlock extends SolidWallBlock implements EntityBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public static final BooleanProperty THIN = BooleanProperty.create("thin");
    /** 구멍의 좌우 끝과 높이, 얇은 벽의 앞뒤 (픽셀) */
    public static final int LEFT = 2, RIGHT = 14, TOP = 6, THIN_FROM = 6, THIN_TO = 10;
    private static final VoxelShape[] SHAPES = {shape(true, false), shape(true, true), shape(false, false), shape(false, true)};

    public DroneHoleBlock(Properties props) {
        super(false, props);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(THIN, false));
    }

    private static VoxelShape shape(boolean x, boolean thin) {
        int a = thin ? THIN_FROM : 0, b = thin ? THIN_TO : 16;
        return Shapes.or(box(x, 0, TOP, 16, 16, a, b), box(x, 0, 0, LEFT, TOP, a, b), box(x, RIGHT, 0, 16, TOP, a, b));
    }

    /** 벽 방향 u0..u1, 높이 y0..y1, 두께 방향 n0..n1 */
    private static VoxelShape box(boolean x, int u0, int y0, int u1, int y1, int n0, int n1) {
        return x ? Block.box(u0, y0, n0, u1, y1, n1) : Block.box(n0, y0, u0, n1, y1, u1);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, THIN);
    }

    /** 놓는 사람을 마주 보게 놓음 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState().setValue(AXIS, ctx.getHorizontalDirection().getClockWise().getAxis());
        return s.setValue(THIN, thin(wallNear(ctx.getLevel(), ctx.getClickedPos(), s.getValue(AXIS))));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack stack) {
        super.setPlacedBy(level, pos, state, by, stack);
        BlockState wall = wallNear(level, pos, state.getValue(AXIS));
        if (wall != null && level.getBlockEntity(pos) instanceof DroneHoleBlockEntity be) {
            be.setCamo(wall);
        }
    }

    /** 옆·위 벽 가운데 겉모습을 따라갈 것. 양옆이 먼저고, 둘 이상 같으면 그것을 고름 */
    @Nullable
    private static BlockState wallNear(BlockGetter level, BlockPos pos, Direction.Axis axis) {
        Direction side = axis == Direction.Axis.X ? Direction.WEST : Direction.NORTH;
        BlockState a = look(level, pos.relative(side)), b = look(level, pos.relative(side.getOpposite())), up = look(level, pos.above());
        if (up != null && b != null && up.is(b.getBlock())) {
            return b;
        }
        return a != null ? a : b != null ? b : up;
    }

    @Nullable
    private static BlockState look(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (level.getBlockEntity(pos) instanceof DroneHoleBlockEntity be) {
            return be.camo();
        }
        return usable(s) ? s : null;
    }

    /** 겉모습으로 쓸 수 있는 블록: 꽉 찬 불투명 블록과 얇은 석고벽 */
    public static boolean usable(BlockState s) {
        return s.getBlock() instanceof PilotDrywallBlock || !(s.getBlock() instanceof EntityBlock) && s.getRenderShape() == RenderShape.MODEL
                && s.canOcclude() && s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static boolean thin(@Nullable BlockState wall) {
        return wall != null && wall.getBlock() instanceof PilotDrywallBlock;
    }

    /** 크리에이티브에서 벽 블록을 들고 우클릭하면 그 겉모습으로 바꿈 (웅크리면 평소처럼 블록을 놓음) */
    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getAbilities().instabuild || !(player.getItemInHand(hand).getItem() instanceof BlockItem item) || item.getBlock() == this) {
            return InteractionResult.PASS;
        }
        BlockState wall = item.getBlock().getStateForPlacement(new BlockPlaceContext(player, hand, player.getItemInHand(hand), hit));
        if (wall == null || !usable(wall)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(THIN, thin(wall)), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof DroneHoleBlockEntity be) {
                be.setCamo(wall);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockState rotate(BlockState s, Rotation r) {
        return r == Rotation.NONE || r == Rotation.CLOCKWISE_180 ? s
                : s.setValue(AXIS, s.getValue(AXIS) == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DroneHoleBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[(s.getValue(AXIS) == Direction.Axis.X ? 0 : 2) + (s.getValue(THIN) ? 1 : 0)];
    }

    /** AI가 구멍을 사람이 다니는 길로 보지 않게 함 */
    @Override
    @SuppressWarnings("deprecation")
    public boolean isPathfindable(BlockState s, BlockGetter level, BlockPos pos, PathComputationType type) {
        return false;
    }
}
