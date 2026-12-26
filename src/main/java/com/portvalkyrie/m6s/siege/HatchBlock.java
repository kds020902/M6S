package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * A wooden floor hatch. Hatches in an exact 3 x 3 square (the house's) or 2 x 2 square are one big hatch: SIZE says
 * which, QUAD where in it a cell is (the corners, the edges' middles and the centre of a 3 x 3), both worked out from
 * the neighbours, so a datapack fill gets them right. The cells show one trapdoor across them and share one pool of
 * damage (Breakables), opening together. A cell in no such square is a small hatch (SINGLE).
 */
public class HatchBlock extends BreakableBlock {
    public enum Quad implements StringRepresentable {
        SINGLE, NW, NE, SW, SE, N, E, S, W, C;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** this cell's column and row, from the north-west, in a square `size` across */
        public int[] at(int size) {
            int m = size - 1;
            return switch (this) {
                case NE -> new int[]{m, 0};
                case SW -> new int[]{0, m};
                case SE -> new int[]{m, m};
                case N -> new int[]{1, 0};
                case S -> new int[]{1, m};
                case W -> new int[]{0, 1};
                case E -> new int[]{m, 1};
                case C -> new int[]{1, 1};
                default -> new int[]{0, 0};
            };
        }

        /** the cell at column `col` and row `row` of a square `size` across */
        public static Quad of(int col, int row, int size) {
            int m = size - 1;
            boolean w = col == 0, e = col == m;
            if (row == 0) {
                return w ? NW : e ? NE : N;
            }
            if (row == m) {
                return w ? SW : e ? SE : S;
            }
            return w ? W : e ? E : C;
        }
    }

    public static final EnumProperty<Quad> QUAD = EnumProperty.create("quad", Quad.class);
    /** the big hatch's size across: 2 or 3 (a SINGLE cell keeps 2) */
    public static final IntegerProperty SIZE = IntegerProperty.create("size", 2, 3);

    /** where in a big hatch a cell is */
    public record Place(Quad quad, int size) {
    }

    public HatchBlock(Properties props) {
        super(Kind.WOOD, props);
        registerDefaultState(stateDefinition.any().setValue(CRACK, 0).setValue(QUAD, Quad.SINGLE).setValue(SIZE, 2));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(QUAD, SIZE);
    }

    /**
     * Where pos sits in a 3 x 3, else a 2 x 2 square of `member` cells (pos itself counts as one); the first square
     * found, pos as its north-west cell first, wins, so the cells of an exact square always agree.
     */
    public static Place placeAt(BlockGetter level, BlockPos pos, Predicate<BlockState> member) {
        for (int size = 3; size >= 2; size--) {
            for (int row = 0; row < size; row++) {
                for (int col = 0; col < size; col++) {
                    if (whole(level, pos, pos.offset(-col, 0, -row), size, member)) {
                        return new Place(Quad.of(col, row, size), size);
                    }
                }
            }
        }
        return new Place(Quad.SINGLE, 2);
    }

    private static boolean whole(BlockGetter level, BlockPos pos, BlockPos nw, int size, Predicate<BlockState> member) {
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                BlockPos p = nw.offset(dx, 0, dz);
                if (!p.equals(pos) && !member.test(level.getBlockState(p))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** the north-west cell of the square this cell belongs to */
    public static BlockPos corner(BlockPos pos, Quad q, int size) {
        int[] at = q.at(size);
        return pos.offset(-at[0], 0, -at[1]);
    }

    /** the cells of the square pos belongs to, as far as they still match */
    public static List<BlockPos> square(BlockGetter level, BlockPos pos, Quad q, int size, Predicate<BlockState> member) {
        List<BlockPos> out = new ArrayList<>();
        if (q == Quad.SINGLE) {
            out.add(pos);
            return out;
        }
        BlockPos c = corner(pos, q, size);
        for (int dz = 0; dz < size; dz++) {
            for (int dx = 0; dx < size; dx++) {
                BlockPos p = c.offset(dx, 0, dz);
                if (member.test(level.getBlockState(p))) {
                    out.add(p.immutable());
                }
            }
        }
        return out;
    }

    private boolean isHatch(BlockState s) {
        return s.is(this);
    }

    private BlockState placed(BlockState s, BlockGetter level, BlockPos pos) {
        Place at = placeAt(level, pos, this::isHatch);
        return s.setValue(QUAD, at.quad()).setValue(SIZE, at.size());
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return placed(defaultBlockState(), ctx.getLevel(), ctx.getClickedPos());
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (dir.getAxis() == Direction.Axis.Y) {
            return state;
        }
        return placed(state, level, pos);
    }
}
