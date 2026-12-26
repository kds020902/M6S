package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * The driveway's double gate (R6 House is "gated and walled": the gate stays shut). Framed panels of diagonal boards,
 * solid like the walls (SolidWallBlock: never breaks, stops bullets, charges refuse it), never opens. FACING: the
 * front's side. MIRROR: the boards run the other way (the second leaf). TOP/BOTTOM/LEFT/RIGHT (left and right as seen
 * from the front): that edge is the leaf's border and gets the dark frame. They follow the neighbours (a gate panel
 * with the same facing and mirror carries the leaf on), on placing and on every change next to it, so a fill or a
 * setblock that gives only facing and mirror frames the whole leaf.
 */
public class GatePanelBlock extends SolidWallBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty MIRROR = BooleanProperty.create("mirror");
    public static final BooleanProperty TOP = BooleanProperty.create("top");
    public static final BooleanProperty BOTTOM = BooleanProperty.create("bottom");
    public static final BooleanProperty LEFT = BooleanProperty.create("left");
    public static final BooleanProperty RIGHT = BooleanProperty.create("right");

    public GatePanelBlock(Properties props) {
        super(true, props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(MIRROR, false)
                .setValue(TOP, true).setValue(BOTTOM, true).setValue(LEFT, true).setValue(RIGHT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, MIRROR, TOP, BOTTOM, LEFT, RIGHT);
    }

    /** the frame flag of the edge toward `dir`, or null (the front and the back have none) */
    private static BooleanProperty edge(BlockState s, Direction dir) {
        Direction f = s.getValue(FACING);
        if (dir == Direction.UP) {
            return TOP;
        }
        if (dir == Direction.DOWN) {
            return BOTTOM;
        }
        // seen from the front (looking back at it), the left hand is the facing turned clockwise
        return dir == f.getClockWise() ? LEFT : dir == f.getCounterClockWise() ? RIGHT : null;
    }

    /** `n` carries the leaf of `s` on: no frame between them */
    private boolean continues(BlockState s, BlockState n) {
        return n.is(this) && n.getValue(FACING) == s.getValue(FACING) && n.getValue(MIRROR) == s.getValue(MIRROR);
    }

    private BlockState framed(BlockState s, LevelAccessor level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BooleanProperty e = edge(s, d);
            if (e != null) {
                s = s.setValue(e, !continues(s, level.getBlockState(pos.relative(d))));
            }
        }
        return s;
    }

    /** the front toward the placer; built onto a leaf, it carries that leaf on */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        BlockState against = ctx.getLevel().getBlockState(ctx.getClickedPos().relative(ctx.getClickedFace().getOpposite()));
        if (against.is(this)) {
            s = s.setValue(FACING, against.getValue(FACING)).setValue(MIRROR, against.getValue(MIRROR));
        }
        return framed(s, ctx.getLevel(), ctx.getClickedPos());
    }

    @Override
    public BlockState updateShape(BlockState s, Direction dir, BlockState n, LevelAccessor level, BlockPos pos, BlockPos npos) {
        BooleanProperty e = edge(s, dir);
        return e == null ? s : s.setValue(e, !continues(s, n));
    }

    @Override
    public BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }
}
