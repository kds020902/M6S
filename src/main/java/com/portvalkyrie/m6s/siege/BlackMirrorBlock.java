package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Mira's Black Mirror where it sits IN a wall (R6, defenders; 2026-11-16, free placement): every wall cell its window
 * is cut through is one of these instead of the wall's (siege/BlackMirror puts them there and keeps what they were).
 * A mirror has 2 to 6 of them, wherever on the wall its centre is (siege/MirrorGeom).
 * <ul>
 *   <li>FACING: the mirror's BACK, the side its installer stood on and the side one sees through it from.</li>
 *   <li>WALL: the wall this cell was (the host). Bullets, blasts and charges on what is left of the wall round the
 *   window go by it, as they would on that wall (BlackMirror.surface).</li>
 *   <li>GLASS: the window's state, the same in every cell of one mirror (BlackMirror sets them together). Its property
 *   is named "broken" and its first two values are "false" and "true": the old BROKEN flag, so a cell saved before
 *   this is read back as it was (false: NORMAL, true: CRACKED).</li>
 * </ul>
 * The block entity in each cell (BlackMirrorBlockEntity) has the mirror's centre and the cell's host state; the cell
 * is drawn from it (client/MirrorRenderer: the wall round the window, and from the anchor cell the device). Its own
 * model is empty but for the wall's particle texture.
 * <p>
 * Bodies: the whole cell while there is glass in the window, the wall round the opening once it is thrown out (the
 * opening, 1.456 x 0.488, is too low for anyone to get through, but a bullet goes through it). In a thin soft wall
 * (siege/softwall) the cell is that wall at its own thickness with the window in it, never a whole cell. Sight: nothing occludes
 * (the one-way view is the renderer's). Bullets: BlackMirror.bulletHit (glass and wall apart). Nobody mines it; vanilla
 * explosions do not take it (as the ballistic glass): Breakables.blast takes it by its host wall.
 */
public class BlackMirrorBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<Wall> WALL = EnumProperty.create("wall", Wall.class);
    public static final EnumProperty<Glass> GLASS = EnumProperty.create("broken", Glass.class);

    /** the window's state (one per mirror) */
    public enum Glass implements StringRepresentable {
        /** whole: seen through from the back only */
        NORMAL("false"),
        /** cracked by a melee hit or the launcher's direct hit: opaque from both sides, still stops everything */
        CRACKED("true"),
        /** the canister went off on a whole pane: the glass is about to be thrown out (BlackMirror.POP ticks) */
        EJECTING("ejecting"),
        /** the same from a cracked pane */
        EJECTING_CRACKED("ejecting_cracked"),
        /** the glass is out: an open window both ways, the frame and the wall round it stay */
        OPEN("open");

        private final String name;

        Glass(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        /** there is glass in the window (it stops bodies and bullets) */
        public boolean present() {
            return this != OPEN;
        }

        public boolean cracked() {
            return this == CRACKED || this == EJECTING_CRACKED;
        }

        public boolean ejecting() {
            return this == EJECTING || this == EJECTING_CRACKED;
        }

        /** the canister can still throw the glass out */
        public boolean ejectable() {
            return this == NORMAL || this == CRACKED;
        }
    }

    /** the walls a mirror goes into: the breakable wooden and concrete walls (by their block's name) and the steel reinforcement */
    public enum Wall implements StringRepresentable {
        DRYWALL_WHITE, DRYWALL_CREAM, DRYWALL_SAGE, DRYWALL_BLUE, WALLPAPER_RED, WALLPAPER_GREEN, SIDING_WHITE, SIDING_BLUE,
        CONCRETE_WALL, BRICK_WALL, CINDER_WALL, STEEL;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public boolean wood() {
            return ordinal() < CONCRETE_WALL.ordinal();
        }

        public boolean steel() {
            return this == STEEL;
        }

        /** the wall this block is, or null: not one a mirror goes into (air, a door, glass, a floor, a hatch, a barricade, a solid wall, a mirror) */
        @Nullable
        public static Wall of(BlockState s) {
            Block b = s.getBlock();
            if (b instanceof ReinforcedWallBlock) {
                return s.getValue(ReinforcedWallBlock.FACING).getAxis().isHorizontal() ? STEEL : null;
            }
            if (!(b instanceof BreakableBlock) || b instanceof BarricadeBlock || Siege.isFloor(s)) {
                return null;
            }
            net.minecraft.resources.ResourceLocation id = ForgeRegistries.BLOCKS.getKey(b);
            if (id == null) {
                return null;
            }
            for (Wall w : values()) {
                if (w != STEEL && w.getSerializedName().equals(id.getPath())) {
                    return w;
                }
            }
            return null;
        }
    }

    public BlackMirrorBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(WALL, Wall.DRYWALL_WHITE).setValue(GLASS, Glass.NORMAL));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, WALL, GLASS);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlackMirrorBlockEntity(pos, state);
    }

    /** drawn by its block entity only (client/MirrorRenderer): the wall round the window and, from the anchor, the device */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /**
     * The whole cell while the glass is in; the wall round the window once it is out (the block entity's centre). In a
     * thin soft wall: what is left of that wall and the glass in the window, at the wall's own thickness.
     */
    private static VoxelShape shape(BlockState state, BlockGetter level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof BlackMirrorBlockEntity be)) {
            return Shapes.block();
        }
        return state.getValue(GLASS).present() ? be.solidShape() : be.wallShape();
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientBlockExtensions> consumer) {
        consumer.accept(com.portvalkyrie.m6s.client.HitDust.INSTANCE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shape(state, level, pos);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return shape(state, level, pos);
    }

    /** one of the cells gone by something other than BlackMirror itself (the round's rebuild, a creative hand): the others follow */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!level.isClientSide && !now.is(this)) {
            BlackMirror.cellGone(level, pos, state, now);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** the scheduled tick of a canister that went off: the glass is thrown out now (BlackMirror.POP after it) */
    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        BlackMirror.popDue(level, pos);
    }

    /** sight goes through it (the panes that stop it from the front are drawn by client/MirrorRenderer) */
    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty();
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
    public boolean canDropFromExplosion(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        return false;
    }

    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
        // never in a vanilla explosion's list (its resistance); the wall round it goes by its host wall's rules in
        // Breakables.blast, which every explosion reaches (SiegeEvents.onDetonate)
    }
}
