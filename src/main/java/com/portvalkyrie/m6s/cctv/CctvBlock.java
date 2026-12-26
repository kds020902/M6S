package com.portvalkyrie.m6s.cctv;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * R6's security camera, a block the operator puts on the map (creative tab, /setblock, /fill; nobody else places or
 * takes one). mount=wall: on the wall behind it, looking out along `facing`; mount=ceiling: under a ceiling or a
 * cctv_arm, `facing` only where it looks at first. led: off, red while someone watches, white kept for a later
 * attackers' hack (nothing sets it yet). broken=true: shot or blown up, it stays on the wall dead until the next round
 * or a creative right click. Everything it does is cctv/Cctv; its look and when it broke are its block entity's, which
 * every way of placing the block makes.
 */
public class CctvBlock extends Block implements EntityBlock {
    public enum Mount implements StringRepresentable {
        WALL, CEILING;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Led implements StringRepresentable {
        OFF, RED, WHITE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Mount> MOUNT = EnumProperty.create("mount", Mount.class);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<Led> LED = EnumProperty.create("led", Led.class);
    public static final BooleanProperty BROKEN = BooleanProperty.create("broken");

    private static final VoxelShape CEILING = Block.box(4, 5, 4, 12, 16, 12);
    private static final VoxelShape NORTH = Block.box(4, 5, 2, 12, 12, 16), SOUTH = Block.box(4, 5, 0, 12, 12, 14),
            WEST = Block.box(2, 5, 4, 16, 12, 12), EAST = Block.box(0, 5, 4, 14, 12, 12);

    public CctvBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(MOUNT, Mount.CEILING).setValue(FACING, Direction.NORTH)
                .setValue(LED, Led.OFF).setValue(BROKEN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MOUNT, FACING, LED, BROKEN);
    }

    public static boolean wall(BlockState s) {
        return s.getValue(MOUNT) == Mount.WALL;
    }

    /** where its lens is: just in front of the housing on a wall, just under the dome on a ceiling */
    public static Vec3 eye(BlockPos pos, BlockState s) {
        if (wall(s)) {
            Direction f = s.getValue(FACING);
            return new Vec3(pos.getX() + 0.5 + f.getStepX() * 0.42, pos.getY() + 0.53, pos.getZ() + 0.5 + f.getStepZ() * 0.42);
        }
        return new Vec3(pos.getX() + 0.5, pos.getY() + 0.12, pos.getZ() + 0.5);     // far enough under the dome to keep it out of the picture
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (!wall(s)) {
            return CEILING;
        }
        return switch (s.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }

    /** clicked on a wall: on that wall; anywhere else (under a ceiling or an arm, on the floor below one): hanging */
    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face = ctx.getClickedFace();
        if (face.getAxis().isHorizontal()) {
            return defaultBlockState().setValue(MOUNT, Mount.WALL).setValue(FACING, face);
        }
        return defaultBlockState().setValue(MOUNT, Mount.CEILING).setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState s, Rotation rot) {
        return s.setValue(FACING, rot.rotate(s.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState s, Mirror mirror) {
        return s.rotate(mirror.getRotation(s.getValue(FACING)));
    }

    /** a creative player's right click mends a broken one */
    @Override
    public InteractionResult use(BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.getAbilities().instabuild || !s.getValue(BROKEN)) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel sl) {
            Cctv.repair(sl, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CctvBlockEntity(pos, state);
    }
}
