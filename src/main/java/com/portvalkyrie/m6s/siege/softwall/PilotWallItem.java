package com.portvalkyrie.m6s.siege.softwall;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The pilot soft wall's items (creative tab only): m6s:pilot_drywall puts the plain wall down; m6s:pilot_drywall_reinforced
 * the same block with its steel layer already on the placer's side, as a map maker's reinforced wall (its steel stays
 * through a round's reset; a reinforcement put up in a round does not).
 */
public class PilotWallItem extends BlockItem {
    private final boolean steel;

    public PilotWallItem(Block block, boolean steel, Properties props) {
        super(block, props);
        this.steel = steel;
    }

    @Override
    public String getDescriptionId() {
        return steel ? "item.m6s.pilot_drywall_reinforced" : super.getDescriptionId();
    }

    /** the block's own item stays m6s:pilot_drywall (pick-block, drops): the reinforced one never takes its place in the map */
    @Override
    public void registerBlocks(java.util.Map<Block, net.minecraft.world.item.Item> map, net.minecraft.world.item.Item item) {
        if (!steel) {
            super.registerBlocks(map, item);
        }
    }

    @Override
    public void removeFromBlockToItemMap(java.util.Map<Block, net.minecraft.world.item.Item> map, net.minecraft.world.item.Item item) {
        if (!steel) {
            super.removeFromBlockToItemMap(map, item);
        }
    }

    /**
     * wallres3 (2026-11-26): into a vacant pilot cell (BlockPlaceContext.canPlace let it: PilotDrywallBlock.canBeReplaced)
     * vanilla would set the same block: no change at all (setBlock false: the placement fails) or a new axis on the old
     * block entity with its empty record (an invisible wall). Here the state is set and the record made whole
     * (SoftWall.freshen): a new intact wall, the item used, its sound played, the neighbours updated as for any placement.
     */
    @Override
    protected boolean placeBlock(net.minecraft.world.item.context.BlockPlaceContext ctx, BlockState state) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        if (!SoftWall.is(level.getBlockState(pos))) {
            return super.placeBlock(ctx, state);
        }
        level.setBlock(pos, state, Block.UPDATE_ALL_IMMEDIATE);     // the same block: maybe nothing changes (false), maybe its axis
        if (!SoftWall.is(level.getBlockState(pos))) {
            return false;
        }
        SoftWall.freshen(level, pos);
        return true;
    }

    @Override
    protected boolean updateCustomBlockEntityTag(BlockPos pos, Level level, @Nullable Player player, ItemStack stack, BlockState state) {
        boolean r = super.updateCustomBlockEntityTag(pos, level, player, stack, state);
        if (steel && !level.isClientSide && player != null) {
            SoftWall.placeSteel(level, pos, player.getEyePosition());
        }
        return r;
    }
}
