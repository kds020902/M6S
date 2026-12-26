package com.portvalkyrie.m6s.rappel;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The attackers' rappel rope (kept, never used up). Right click (Item#use, so adventure mode is fine): at a roof or
 * ledge edge looking out, over the edge onto the wall below; facing an outer wall, hook up on the edge above it.
 * Once on the rope any item may be in hand (the gun, to shoot); right click with the rope again lets go.
 */
public class RappelItem extends Item {
    public RappelItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer sp) {
            return Rappel.use(sp) ? InteractionResultHolder.success(stack) : InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
