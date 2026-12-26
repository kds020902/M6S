package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.siege.softwall.SoftFloor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * What breakable floorboards leave when bullets, melee or a charge break them (R6's floor joists): parallel dark
 * steel I-beams across the boards' direction (`axis`, the boards': handed on by the floorboard, or from the placer's
 * facing), splintered board stubs where the boards' ends meet the floor that is left (`north` .. `west`, worked out
 * from the neighbours; the model shows the two sides across `axis`). Walked on (a thin layer at the top, so nobody
 * falls through), seen and lit through; bullets stop on the beams like on steel and go on through the gaps
 * ({@link #bulletShape}), never reinforced or broken further. A hatch still breaks into a real hole. The round's
 * rebuild (hs/b02 fills the floors) puts the boards back.
 * <p>
 * 2026-11-17 (check 10):
 * <ul>
 *   <li>Thrown things fall through the gaps: a player (and every living thing: the hostage, mobs) walks on the thin
 *   layer as before, but anything else small that moves through the world (the cluster's grenades, lrtactical's
 *   throwables such as the gas grenade, Superb Warfare's grenades, dropped items, arrows) meets the steel itself
 *   ({@link #collisionShape}): {@link #throughGaps} says which, from the entity of the collision context (Entity.move's
 *   and every ClipContext made with an entity carry one). A drone and a vehicle stay on the layer.</li>
 *   <li>The beams' heads ({@link #HEAD_NEG}, {@link #HEAD_POS}: the beams' two ends, toward -z/-x and +z/+x along the
 *   beams) are worked out from the neighbour there ({@link #head}): into more joists the same way or into floor or a
 *   solid wall, nothing (the beam runs on or is built in); into joists the other way, a short CROSS piece that frames the
 *   beam into the nearest cross beam; at a hatch (whole, reinforced, or gone: a hole), a RIM beam across the edge inside
 *   this cell that the beam ends sit in (it never reaches into the hatch's cell: the way down stays as it was); at
 *   anything else that holds nothing up (a slab, a pane, a door), an end plate and a BRACKET under each end
 *   (tools/make_joist_models.py draws them). The rim is steel like the beams ({@link #bulletShape}); the cross pieces
 *   and brackets are only drawn.</li>
 * </ul>
 * 2026-12-26: 총이나 폭발에 일부만 뜯긴 칸은 남은 상판·하판 조각을 블록 엔티티에 들고 있음 (siege/softwall/SoftFloor).
 * 자료가 없으면 예전처럼 장선만 남은 칸.
 */
public class FloorJoistsBlock extends Block implements net.minecraft.world.level.block.EntityBlock {
    public enum Wood implements StringRepresentable {
        OAK, WALNUT;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** what one end of the beams runs into (see the class comment) */
    public enum Head implements StringRepresentable {
        NONE, CROSS, RIM, BRACKET;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final EnumProperty<Wood> WOOD = EnumProperty.create("wood", Wood.class);
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    /** the boards' direction (FloorBlock.AXIS); the beams run across it */
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    /** the beams' end toward -z (boards along x) or -x (boards along z), and the other end */
    public static final EnumProperty<Head> HEAD_NEG = EnumProperty.create("head_neg", Head.class);
    public static final EnumProperty<Head> HEAD_POS = EnumProperty.create("head_pos", Head.class);
    /** walked on: the boards' top surface, a pixel thick */
    private static final VoxelShape WALK = Block.box(0, 15, 0, 16, 16, 16);
    /** 하판 가운데가 남은 칸이 받쳐 주는 모양: 밑에 매달린 등이 그대로 붙어 있음 */
    private static final VoxelShape HANG = Shapes.or(WALK, Block.box(6, 0, 6, 10, 1, 10));
    /** aimed at: the beams' depth */
    private static final VoxelShape OUTLINE = Block.box(0, 8, 0, 16, 16, 16);
    /** the I-beams as the model draws them (make_siege_assets' ibeam), for boards along x (beams along z) and along z */
    private static final VoxelShape BEAMS_X = beams(false), BEAMS_Z = beams(true);
    /** the steel by axis (0 x, 1 z), HEAD_NEG and HEAD_POS: the beams and their rims (tools/make_joist_models.py's rim) */
    private static final VoxelShape[][][] STEEL = new VoxelShape[2][Head.values().length][Head.values().length];

    static {
        for (int a = 0; a < 2; a++) {
            Direction.Axis axis = a == 0 ? Direction.Axis.X : Direction.Axis.Z;
            for (Head n : Head.values()) {
                for (Head p : Head.values()) {
                    VoxelShape v = axis == Direction.Axis.X ? BEAMS_X : BEAMS_Z;
                    if (n == Head.RIM) {
                        v = Shapes.or(v, rim(end(axis, false)));
                    }
                    if (p == Head.RIM) {
                        v = Shapes.or(v, rim(end(axis, true)));
                    }
                    STEEL[a][n.ordinal()][p.ordinal()] = v.optimize();
                }
            }
        }
    }

    /** 장선 중심은 4, 12픽셀. 칸 경계에서도 틈은 5픽셀. 모델은 make_joist_models의 BEAMS */
    private static VoxelShape beams(boolean alongX) {
        VoxelShape v = Shapes.empty();
        // 윗날개, 몸통, 아랫날개
        for (int c : new int[]{4, 12}) {
            for (double[] b : new double[][]{{c - 1.5, c + 1.5, 15, 16}, {c - 0.5, c + 0.5, 9, 15}, {c - 1.5, c + 1.5, 8, 9}}) {
                v = Shapes.or(v, alongX ? Block.box(0, b[2], b[0], 16, b[3], b[1]) : Block.box(b[0], b[2], 0, b[1], b[3], 16));
            }
        }
        return v.optimize();
    }

    /** the rim beam along the edge toward `d`, inside the cell (3 px wide, the joists' depth; make_joist_models' rim) */
    private static VoxelShape rim(Direction d) {
        VoxelShape v = Shapes.empty();
        // in the frame of the north edge: {z0, z1, y0, y1}: top flange, web, bottom flange
        for (double[] b : new double[][]{{0, 3, 15, 16}, {1, 2, 9, 15}, {0, 3, 8, 9}}) {
            double z0 = b[0], z1 = b[1];
            v = Shapes.or(v, switch (d) {
                case SOUTH -> Block.box(0, b[2], 16 - z1, 16, b[3], 16 - z0);
                case WEST -> Block.box(z0, b[2], 0, z1, b[3], 16);
                case EAST -> Block.box(16 - z1, b[2], 0, 16 - z0, b[3], 16);
                default -> Block.box(0, b[2], z0, 16, b[3], z1);
            });
        }
        return v;
    }

    /** the side the beams' negative (pos false) or positive end faces, for boards along `axis` (the beams run across) */
    public static Direction end(Direction.Axis axis, boolean pos) {
        return axis == Direction.Axis.X ? (pos ? Direction.SOUTH : Direction.NORTH) : (pos ? Direction.EAST : Direction.WEST);
    }

    /** where a bullet stops: the steel beams themselves (and their rims); the gaps between them let it through */
    public static VoxelShape bulletShape(BlockState state) {
        return STEEL[state.getValue(AXIS) == Direction.Axis.X ? 0 : 1][state.getValue(HEAD_NEG).ordinal()][state.getValue(HEAD_POS).ordinal()];
    }

    /**
     * Whether `e` meets the steel (and so falls through the gaps) rather than the walking layer: anything that is not alive
     * and not wider than a block (thrown and launched things, the cluster's grenades, items). Drones, players, the
     * hostage and mobs walk on the layer; a vehicle stays on it too. No entity (a placement check, a path search): the layer.
     */
    public static boolean throughGaps(@Nullable Entity e) {
        if (e == null) {
            return false;
        }
        return !(e instanceof LivingEntity) && e.getBbWidth() <= 1.0f;
    }

    /** what `ctx` meets of these joists: the steel for a thrown thing (throughGaps), else the walking layer */
    public static VoxelShape collisionShape(BlockState state, CollisionContext ctx) {
        return ctx instanceof EntityCollisionContext ec && throughGaps(ec.getEntity()) ? bulletShape(state) : WALK;
    }

    /** 마루 `s`가 뜯겼을 때 드러날 장선 (이미 장선이면 그대로) */
    public static BlockState bare(BlockGetter level, BlockPos pos, BlockState s) {
        Wood wood = woodOf(s);
        return wood == null ? s : shaped(level, pos, wood, s.getValue(FloorBlock.AXIS));
    }

    /** 이 장선 위에 깔렸던 온전한 마루 (조각의 그림과 파편) */
    public static BlockState boardsOf(BlockState s) {
        return s.getBlock() instanceof FloorJoistsBlock ? Siege.BREAKABLE.get(s.getValue(WOOD) == Wood.OAK ? "floor_oak" : "floor_walnut").get()
                .defaultBlockState().setValue(FloorBlock.AXIS, s.getValue(AXIS)) : s;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new com.portvalkyrie.m6s.siege.softwall.SoftFloorBlockEntity(pos, state);
    }

    public FloorJoistsBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(WOOD, Wood.OAK).setValue(AXIS, Direction.Axis.X).setValue(NORTH, false)
                .setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false).setValue(HEAD_NEG, Head.NONE).setValue(HEAD_POS, Head.NONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WOOD, AXIS, NORTH, EAST, SOUTH, WEST, HEAD_NEG, HEAD_POS);
    }

    /** the floorboards that leave joists (not hatches), as the wood their stubs show; null for anything else */
    public static Wood woodOf(BlockState s) {
        if (s.is(Siege.BREAKABLE.get("floor_oak").get())) {
            return Wood.OAK;
        }
        return s.is(Siege.BREAKABLE.get("floor_walnut").get()) ? Wood.WALNUT : null;
    }

    /** the joists for `pos` under boards along `axis`, stubs toward each neighbour that is still floor, heads by the beams' ends */
    public static BlockState shaped(BlockGetter level, BlockPos pos, Wood wood, Direction.Axis axis) {
        BlockState s = Siege.FLOOR_JOISTS.get().defaultBlockState().setValue(WOOD, wood).setValue(AXIS, axis);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            s = s.setValue(side(d), Siege.isFloor(level.getBlockState(pos.relative(d))));
        }
        Direction neg = end(axis, false), plus = end(axis, true);
        BlockPos np = pos.relative(neg), pp = pos.relative(plus);
        return s.setValue(HEAD_NEG, head(level, np, level.getBlockState(np), neg, axis))
                .setValue(HEAD_POS, head(level, pp, level.getBlockState(pp), plus, axis));
    }

    /**
     * What the beams of joists under boards along `axis` run into at their end toward `d`, where `n` (at `np`) is: more
     * joists the same way, nothing; joists the other way, CROSS; a hatch (whole or reinforced) or a hole (a hatch gone,
     * any opening), RIM; a floor or a wall whose face is solid, nothing (built in); anything else, BRACKET.
     */
    public static Head head(BlockGetter level, BlockPos np, BlockState n, Direction d, Direction.Axis axis) {
        if (n.getBlock() instanceof FloorJoistsBlock) {
            return n.getValue(AXIS) == axis ? Head.NONE : Head.CROSS;
        }
        if (n.getBlock() instanceof HatchBlock
                || n.getBlock() instanceof ReinforcedWallBlock && n.getValue(ReinforcedWallBlock.FACING) == Direction.UP) {
            return Head.RIM;
        }
        if (n.isAir() || n.getCollisionShape(level, np).isEmpty()) {
            return Head.RIM;
        }
        return n.isFaceSturdy(level, np, d.getOpposite()) ? Head.NONE : Head.BRACKET;
    }

    private static BooleanProperty side(Direction d) {
        return switch (d) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case SOUTH -> SOUTH;
            default -> WEST;
        };
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return shaped(ctx.getLevel(), ctx.getClickedPos(), Wood.OAK, ctx.getHorizontalDirection().getAxis());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        BlockState r = FloorBlock.turn(state, rotation, AXIS);
        // the beams' ends turn with them: a half turn swaps them; a quarter turn swaps them when -z goes to +x (clockwise,
        // boards along x) or -x goes to +z (anticlockwise, boards along z)
        boolean x = state.getValue(AXIS) == Direction.Axis.X;
        boolean swap = rotation == Rotation.CLOCKWISE_180 || rotation == Rotation.CLOCKWISE_90 && x || rotation == Rotation.COUNTERCLOCKWISE_90 && !x;
        return swap ? r.setValue(HEAD_NEG, state.getValue(HEAD_POS)).setValue(HEAD_POS, state.getValue(HEAD_NEG)) : r;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos from) {
        if (!dir.getAxis().isHorizontal()) {
            return state;
        }
        BlockState s = state.setValue(side(dir), Siege.isFloor(neighbour));
        Direction.Axis axis = state.getValue(AXIS);
        if (dir == end(axis, false)) {
            s = s.setValue(HEAD_NEG, head(level, from, neighbour, dir, axis));
        } else if (dir == end(axis, true)) {
            s = s.setValue(HEAD_POS, head(level, from, neighbour, dir, axis));
        }
        return s;
    }

    /** the walking layer for players and living things, the steel for thrown things (collisionShape) */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (ctx instanceof EntityCollisionContext ec && throughGaps(ec.getEntity())) {      // 물건이 빠질 만한 구멍만 열림
            VoxelShape left = SoftFloor.closed(state, level, pos, ec.getEntity().getBbWidth());
            if (left != null) {
                return left;
            }
        }
        return collisionShape(state, ctx);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        VoxelShape left = SoftFloor.shape(state, level, pos);
        return left == null ? OUTLINE : left;
    }

    @Override
    public VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SoftFloor.hangs(level, pos) ? HANG : WALK;
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0f;
    }

    /** a floor to walk on for mobs and the hostage, not a hole */
    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos, PathComputationType type) {
        return type == PathComputationType.AIR;
    }
}
