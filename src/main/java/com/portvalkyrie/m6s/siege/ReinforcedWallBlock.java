package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.util.Locale;

/**
 * R6's reinforced wall, after Siege's. On the defenders' side (FACING) a stack of rolled steel slats with red hinge
 * plates and brass anchor heads, oxblood rails down the panel's outer edges, a header cap on top, the base the
 * folded unit stood on at the bottom, and across the bottom cells the ram whose lever fired the anchors. The
 * attackers see flat grey steel with the anchor tips that came through. FACING up is a reinforced floor or hatch,
 * a bolted plate on top.
 * PART (bottom / middle / top of the column) and SIDE (where the cell sits in its panel, left and right as the
 * defender sees it) follow the neighbours by themselves, so a datapack fill only has to give FACING. A run of steel
 * splits into R6's panels of 3 and 2 (panels()), each with its own rails and one ram and lever in its middle, half way
 * up (RAM, also worked out by itself). A floor plate has its ram lying flat in the middle (of the whole 2 x 2, or
 * on the centre cell of a 3 x 3).
 * Only a hard breach takes it down.
 */
public class ReinforcedWallBlock extends Block {
    public static final DirectionProperty FACING = DirectionProperty.create("facing", d -> d != Direction.DOWN);
    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
    /** a steel floor made from a big hatch keeps its place in it (QUAD, SIZE 2 or 3): one big plate, one unit for the hard breach */
    public static final EnumProperty<HatchBlock.Quad> QUAD = HatchBlock.QUAD;
    public static final IntegerProperty SIZE = HatchBlock.SIZE;
    public static final EnumProperty<Side> SIDE = EnumProperty.create("side", Side.class);
    /** the cell that carries its panel's ram and lever, half way up the wall: in its middle, or at its top edge */
    public static final EnumProperty<Ram> RAM = EnumProperty.create("ram", Ram.class);

    public enum Part implements StringRepresentable {
        BOTTOM, MIDDLE, TOP;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The cell's place across its panel, left and right as the defender sees it: the rails go on the panel's outer
     * edges, and each panel has one ram with its lever, centred: in a SINGLE or INNER (the middle of 3) cell, or from
     * LEFT_PAIR (the left of 2) across the seam to its right.
     */
    public enum Side implements StringRepresentable {
        SINGLE, LEFT, RIGHT, INNER, LEFT_PAIR;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Ram implements StringRepresentable {
        NONE, CENTER, EDGE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** the row (from the bottom) of a column `height` tall that carries the ram: the middle, or the one under it */
    public static int ramRow(int height) {
        return height % 2 == 1 ? height / 2 : height / 2 - 1;
    }

    /** the cell carrying a panel's ram across: single, the middle of 3, the left of 2 (onto the seam) */
    public static boolean carriesRam(Side side) {
        return side == Side.SINGLE || side == Side.INNER || side == Side.LEFT_PAIR;
    }

    public ReinforcedWallBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, Part.BOTTOM)
                .setValue(QUAD, HatchBlock.Quad.SINGLE).setValue(SIZE, 2).setValue(SIDE, Side.SINGLE).setValue(RAM, Ram.NONE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART, QUAD, SIZE, SIDE, RAM);
    }

    /** The column part from the cells above and below: steel of the same facing continues the column. */
    public static Part partFor(Direction facing, boolean steelBelow, boolean steelAbove) {
        if (facing == Direction.UP || !steelBelow) {
            return Part.BOTTOM;
        }
        return steelAbove ? Part.MIDDLE : Part.TOP;
    }

    /** The defender, facing the panel, has its left at facing.getClockWise(). */
    public static Side sideFor(Direction facing, boolean steelLeft, boolean steelRight) {
        if (facing == Direction.UP) {
            return Side.SINGLE;
        }
        if (steelLeft && steelRight) {
            return Side.INNER;
        }
        return steelRight ? Side.LEFT : steelLeft ? Side.RIGHT : Side.SINGLE;
    }

    /** Placed by hand (creative): the defenders' side is the placer's side. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        return shaped(s, ctx.getLevel(), ctx.getClickedPos());
    }

    /**
     * R6's wall panels: a straight run of wall columns splits into panels of 3, then 2s for the rest, never 1 (2 -> 2,
     * 3 -> 3, 4 -> 2+2, 5 -> 3+2, 6 -> 3+3, 7 -> 3+2+2, 8 -> 3+3+2 ...), counted from the run's west or north end.
     * A run of 1 has none.
     */
    public static int[] panels(int length) {
        if (length < 2) {
            return new int[0];
        }
        int threes = length / 3, twos = 0;
        if (length % 3 == 1) {
            threes--;
            twos = 2;
        } else if (length % 3 == 2) {
            twos = 1;
        }
        int[] out = new int[threes + twos];
        for (int i = 0; i < out.length; i++) {
            out[i] = i < threes ? 3 : 2;
        }
        return out;
    }

    /** the first and last index (0 = the run's west/north end) of the panel holding index i of a run of `length` */
    public static int[] panelOf(int length, int i) {
        int at = 0;
        for (int w : panels(length)) {
            if (i < at + w) {
                return new int[]{at, at + w - 1};
            }
            at += w;
        }
        return new int[]{i, i};
    }

    /** where cell i (counted from the panel's west or north end) of a panel `width` wide sits, its left toward +axis or not */
    public static Side sideIn(int i, int width, boolean leftIsPlus) {
        if (width <= 1) {
            return Side.SINGLE;
        }
        int left = leftIsPlus ? width - 1 : 0;
        if (i == left) {
            return width == 2 ? Side.LEFT_PAIR : Side.LEFT;
        }
        return i == width - 1 - left ? Side.RIGHT : Side.INNER;
    }

    /** The state with its column part and its place in the panel, from the steel round it. */
    public BlockState shaped(BlockState s, BlockGetter level, BlockPos pos) {
        Direction f = s.getValue(FACING);
        s = s.setValue(PART, partFor(f, sameColumn(s, level.getBlockState(pos.below())), sameColumn(s, level.getBlockState(pos.above()))));
        if (f == Direction.UP) {
            return s.setValue(SIDE, Side.SINGLE).setValue(RAM, Ram.NONE);
        }
        // this steel's run along the wall, and the panel it falls in: the panel's ends get the rails
        Direction plus = Direction.fromAxisAndDirection(f.getClockWise().getAxis(), Direction.AxisDirection.POSITIVE);
        int lo = 0, hi = 0;
        while (lo < 32 && sameColumn(s, level.getBlockState(pos.relative(plus, -(lo + 1))))) {
            lo++;
        }
        while (hi < 32 && sameColumn(s, level.getBlockState(pos.relative(plus, hi + 1)))) {
            hi++;
        }
        int[] panel = panelOf(lo + hi + 1, lo);
        Side side = sideIn(lo - panel[0], panel[1] - panel[0] + 1, f.getClockWise() == plus);
        int below = 0, above = 0;
        while (below < 8 && sameColumn(s, level.getBlockState(pos.below(below + 1)))) {
            below++;
        }
        while (above < 8 && sameColumn(s, level.getBlockState(pos.above(above + 1)))) {
            above++;
        }
        int h = below + above + 1;
        Ram ram = carriesRam(side) && below == ramRow(h) ? (h % 2 == 1 ? Ram.CENTER : Ram.EDGE) : Ram.NONE;
        return s.setValue(SIDE, side).setValue(RAM, ram);
    }

    /** (a Black Mirror set into steel is still that panel's cell: the steel round it keeps its rails and ram where they were) */
    private boolean sameColumn(BlockState mine, BlockState other) {
        return other.is(this) && other.getValue(FACING) == mine.getValue(FACING)
                || other.getBlock() instanceof BlackMirrorBlock && other.getValue(BlackMirrorBlock.WALL) == BlackMirrorBlock.Wall.STEEL;
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        Direction f = state.getValue(FACING);
        if (dir.getAxis() == Direction.Axis.Y || f != Direction.UP && dir.getAxis() != f.getAxis()) {
            return shaped(state, level, pos);
        }
        return state;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean isMoving) {
        super.onPlace(state, level, pos, oldState, isMoving);
        if (level.isClientSide || oldState.is(this) && oldState.getValue(FACING) == state.getValue(FACING)) {
            return;
        }
        recalculateRun(level, pos, state.getValue(FACING));
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        super.onRemove(state, level, pos, newState, isMoving);
        if (level.isClientSide || newState.is(this) && newState.getValue(FACING) == state.getValue(FACING)) {
            return;
        }
        recalculateRun(level, pos, state.getValue(FACING));
    }

    // 연속된 보강벽 열 전체의 레일과 램 상태 재계산
    private void recalculateRun(Level level, BlockPos origin, Direction facing) {
        if (facing == Direction.UP) {
            return;
        }
        BlockState ref = defaultBlockState().setValue(FACING, facing);
        Direction plus = Direction.fromAxisAndDirection(facing.getClockWise().getAxis(), Direction.AxisDirection.POSITIVE);
        int lo = 0, hi = 0;
        while (lo < 32 && sameColumn(ref, level.getBlockState(origin.relative(plus, -(lo + 1))))) {
            lo++;
        }
        while (hi < 32 && sameColumn(ref, level.getBlockState(origin.relative(plus, hi + 1)))) {
            hi++;
        }
        for (int i = -lo; i <= hi; i++) {
            BlockPos col = origin.relative(plus, i);
            for (int dy = -8; dy <= 8; dy++) {
                BlockPos p = col.above(dy);
                BlockState st = level.getBlockState(p);
                if (st.is(this) && st.getValue(FACING) == facing) {
                    BlockState fixed = shaped(st, level, p);
                    if (fixed != st) {
                        level.setBlock(p, fixed, Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
