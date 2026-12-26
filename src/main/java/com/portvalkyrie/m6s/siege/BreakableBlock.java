package com.portvalkyrie.m6s.siege;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A wall or floor block of the hostage map that can be shot or blown apart. Wood (and barricades) let bullets
 * through (tacz:bullet_ignore) and take damage from each one; concrete stops bullets and only gives way to big
 * calibres and explosions. CRACK shows the damage in four stages; the next stage after 3 breaks the block.
 */
public class BreakableBlock extends Block {
    public static final IntegerProperty CRACK = IntegerProperty.create("crack", 0, 3);

    public enum Kind {
        /** in wall units: a pistol round is 1, a big calibre 2 (concrete: 1 per big-calibre round, nothing else); a barricade cell's four boards */
        WOOD(20f), CONCRETE(40f), BARRICADE(10f);

        public final float hp;

        Kind(float hp) {
            this.hp = hp;
        }
    }

    public final Kind kind;

    public BreakableBlock(Kind kind, Properties props) {
        super(props);
        this.kind = kind;
        if (stateDefinition.getProperties().contains(CRACK)) {     // a barricade has its boards instead
            registerDefaultState(stateDefinition.any().setValue(CRACK, 0));
        }
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CRACK);
    }

    /**
     * a wall cell gone to air, however it went (bullets, a charge, the hammer, a blast): WallHoles keeps it. A wooden
     * wall's frame is still there to reinforce; and no hole, wood or concrete, ever takes a barricade.
     */
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!level.isClientSide && now.isAir() && kind != Kind.BARRICADE && !Siege.isFloor(state)) {
            WallHoles.broken(level, pos, kind == Kind.WOOD);
        }
        if (!level.isClientSide && !now.is(state.getBlock())) {     // gone: its damage goes with it
            Breakables.forgetDamage(level, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /**
     * built (back) up: no hole here any more, and none of the damage the last block here took (a cell put back
     * with fewer cracks, as a rebuild could, also starts clean)
     */
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (!level.isClientSide && !old.is(state.getBlock())) {
            WallHoles.filled(level, pos);
            Breakables.forgetDamage(level, pos);
        } else if (!level.isClientSide && state.hasProperty(CRACK) && old.hasProperty(CRACK) && state.getValue(CRACK) < old.getValue(CRACK)) {
            Breakables.forgetDamage(level, pos);
        }
        super.onPlace(state, level, pos, old, moving);
    }
}
