package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.client.SledgeClient;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.function.Consumer;

/**
 * Sledge's breaching hammer (R6): the attack key swings it ({@link Sledge}, which does everything it does). Vanilla's
 * own left click with it does nothing: no mining, no punch (SledgeClient takes the key before the game sees it; these
 * are for whatever still gets through). Its durability is its swings that landed on something of the map's.
 */
public class SledgeItem extends Item {
    public SledgeItem(Properties props) {
        super(props);
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        return true;   // the hit is the swing's, at its impact
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    /** the swing's arms in third person and the hammer's arc in first */
    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(SledgeClient.EXTENSIONS);
    }
}
