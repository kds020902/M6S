package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The defenders' deployable shield (2026-11-16: the original V2 mesh, geometry 160908906114, drawn as it is by
 * client/ShieldBlockRenderer). The mesh is 19.4 px wide, 20 px (1.25 blocks) high and a shallow V in plan: the centre
 * hinge 3.3 px in front of its origin, the two wings swept back 17.5 degrees to their ends, a floor rail running back
 * from each end. {@link #BOXES} is that footprint in 2 px columns, in the mesh's own frame.
 * <p>
 * Free placement (2026-11-16, siege/ShieldGeom): a shield stands wherever it was aimed (1/64 block) and however its
 * placer looked (1 degree), on whatever top it was set on (a slab's half). Every cell its turned boxes reach into is
 * one of these blocks; each cell's block entity (DeployShieldBlockEntity) has the shields in it and their place, and
 * the cell's shape is their share of it, read from there (dynamicShape: never cached by state). What stops a player
 * stops a bullet: TACZ (BlockRayTrace) and Superb Warfare (ProjectileEntity) both clip against the collision shape,
 * which is this one, so the shape, the picture, the pick-up and the vault all have the one pose. The 14 glazed strips
 * in the plates are 0.4 px wide and glass: they are part of the solid shape. The block's state properties (FACING,
 * HALF, DIAGONAL) only matter for a shield of before the free placement (the old LOWER/UPPER pair, eight ways): its
 * shape is {@link #SHAPES} until ShieldOwners migrates it.
 * <p>
 * Any cell gone (knocked down, blown, rebuilt over) takes its whole shield with it (ShieldOwners.cellGone).
 */
public class DeployShieldBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final BooleanProperty DIAGONAL = BooleanProperty.create("diagonal");
    /** the standing mesh's height (px): 16 in the lower cell, 4 in the upper */
    public static final double HEIGHT = 20;
    /** 이동식 방패 가로 폭 배율: 원본 크기(19.5px) 복원 */
    public static final float WIDTH_SCALE = 1.0f;
    /**
     * The mesh's footprint in its own frame, px from the cell's middle: x across (the right of someone behind it is
     * +x), z toward the back (the side its owner stands on). {x0, x1, z0, z1, y0, y1} for x >= 0; the other wing is the
     * mirror. 가로(x)에만 WIDTH_SCALE을 곱함.
     */
    public static final double[][] BOXES = {
            {0, 2 * WIDTH_SCALE, -3.5, -0.5, 0, HEIGHT},
            {2 * WIDTH_SCALE, 4 * WIDTH_SCALE, -3, 0, 0, HEIGHT},
            {4 * WIDTH_SCALE, 6 * WIDTH_SCALE, -2.5, 0.5, 0, HEIGHT},
            {6 * WIDTH_SCALE, 8 * WIDTH_SCALE, -2, 1, 0, HEIGHT},
            {8 * WIDTH_SCALE, 9.75 * WIDTH_SCALE, -1.5, 1, 0, HEIGHT},
            {8 * WIDTH_SCALE, 9.75 * WIDTH_SCALE, 1, 3.5, 0, 1},
    };
    /** the old shields' shape (before the free placement): by FACING's 2D index, DIAGONAL, HALF (0 lower, 1 upper) */
    private static final VoxelShape[][][] SHAPES = new VoxelShape[4][2][2];

    static {
        for (Direction f : Direction.Plane.HORIZONTAL) {
            for (int d = 0; d < 2; d++) {
                double turn = Math.toRadians(turnDegrees(f, d == 1));
                for (int half = 0; half < 2; half++) {
                    SHAPES[f.get2DDataValue()][d][half] = d == 0 ? square(turn, half * 16) : stair(turn, half * 16);
                }
            }
        }
    }

    private static float turnDegrees(Direction facing, boolean diagonal) {
        return 180 - facing.toYRot() - (diagonal ? 45 : 0);
    }

    /** square to the grid: every column as it is, turned by a quarter turn, the part of it in the cell at `floor` px */
    private static VoxelShape square(double turn, double floor) {
        double c = Math.round(Math.cos(turn)), s = Math.round(Math.sin(turn));
        VoxelShape shape = Shapes.empty();
        for (double[] b : BOXES) {
            for (int side = -1; side <= 1; side += 2) {
                double y0 = Math.max(b[4] - floor, 0), y1 = Math.min(b[5] - floor, 16);
                if (y1 <= y0) {
                    continue;
                }
                double lx0 = side * b[0], lx1 = side * b[1];
                double ax = lx0 * c + b[2] * s, az = -lx0 * s + b[2] * c, bx = lx1 * c + b[3] * s, bz = -lx1 * s + b[3] * c;
                shape = Shapes.or(shape, box(8 + Math.min(ax, bx), y0, 8 + Math.min(az, bz), 8 + Math.max(ax, bx), y1, 8 + Math.max(az, bz)));
            }
        }
        return shape.optimize();
    }

    /** on a diagonal: the 1 px squares of the cell whose middles are inside a column, row by row */
    private static VoxelShape stair(double turn, double floor) {
        double c = Math.cos(turn), s = Math.sin(turn);
        VoxelShape shape = Shapes.empty();
        for (double[] b : BOXES) {
            double y0 = Math.max(b[4] - floor, 0), y1 = Math.min(b[5] - floor, 16);
            if (y1 <= y0) {
                continue;
            }
            for (int iz = 0; iz < 16; iz++) {
                int run = -1;
                for (int ix = 0; ix <= 16; ix++) {
                    boolean in = false;
                    if (ix < 16) {
                        double wx = ix + 0.5 - 8, wz = iz + 0.5 - 8;
                        double lx = wx * c - wz * s, lz = wx * s + wz * c;       // the world's offset back in the mesh's frame
                        in = Math.abs(lx) >= b[0] && Math.abs(lx) < b[1] && lz >= b[2] && lz < b[3];
                    }
                    if (in && run < 0) {
                        run = ix;
                    } else if (!in && run >= 0) {
                        shape = Shapes.or(shape, box(run, y0, iz, ix, y1, iz + 1));
                        run = -1;
                    }
                }
            }
        }
        return shape.optimize();
    }

    public DeployShieldBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER).setValue(DIAGONAL, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, DIAGONAL);
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientBlockExtensions> consumer) {
        consumer.accept(com.portvalkyrie.m6s.client.HitDust.INSTANCE);
    }

    /**
     * The cell's shape: its shields' shares (the block entity's), or the old table for a shield of before the free
     * placement (a block entity with no entries). No block entity to be had (a read off the server thread): nothing.
     */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (level.getBlockEntity(pos) instanceof DeployShieldBlockEntity be) {
            if (!be.legacy()) {
                return be.shape();
            }
            // no entries: on the server an old shield until its migration (the next tick); on a client a cell whose
            // entries are on their way (the block's update comes a moment before its block entity's): nothing yet
            return be.getLevel() != null && be.getLevel().isClientSide ? Shapes.empty() : legacyShape(state);
        }
        return Shapes.empty();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return getShape(state, level, pos, ctx);
    }

    /** sight goes round it as the mesh is drawn (nothing of it occludes a neighbour's face) */
    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    static VoxelShape legacyShape(BlockState state) {
        return SHAPES[state.getValue(FACING).get2DDataValue()][state.getValue(DIAGONAL) ? 1 : 0][state.getValue(HALF) == DoubleBlockHalf.LOWER ? 0 : 1];
    }

    /** a cell overwritten by anything but ShieldOwners itself: its shields go whole (their other cells too) */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl && !now.is(this) && !ShieldOwners.busy()
                && level.getBlockEntity(pos) instanceof DeployShieldBlockEntity be && !be.legacy()) {
            java.util.List<DeployShieldBlockEntity.Entry> gone = java.util.List.copyOf(be.entries());
            super.onRemove(state, level, pos, now, moving);
            ShieldOwners.cellGone(sl, pos, gone);
            return;
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** An old shield (not migrated yet), like a door: a half whose partner is gone goes too. A free shield's cell: kept. */
    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (!(level.getBlockEntity(pos) instanceof DeployShieldBlockEntity be) || !be.legacy()) {
            return state;
        }
        DoubleBlockHalf half = state.getValue(HALF);
        if (dir.getAxis() == Direction.Axis.Y && (half == DoubleBlockHalf.LOWER) == (dir == Direction.UP)) {
            return neighbor.is(this) && neighbor.getValue(HALF) != half ? state : Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, dir, neighbor, level, pos, neighborPos);
    }

    /** every cell: its shields and their place (an old upper half gets an empty one, as its lower half had) */
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DeployShieldBlockEntity(pos, state);
    }

    /**
     * A shield that stood in a chunk saved before it had a block entity has none, and so is not drawn: the client makes
     * the missing one when one of its display ticks comes by (a second or two near the player) and redraws the cell.
     */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(HALF) == DoubleBlockHalf.LOWER) {
            LevelChunk chunk = level.getChunkAt(pos);
            if (chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) == null
                    && chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE) != null) {
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL_IMMEDIATE);
            }
        }
    }
}
