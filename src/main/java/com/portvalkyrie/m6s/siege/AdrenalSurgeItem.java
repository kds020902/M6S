package com.portvalkyrie.m6s.siege;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Finka's Adrenal Surge in the hotbar (m6s:adrenal_surge): a right click is one press, decided by the server
 * ({@link AdrenalSurge#press}). Nothing is used up from the stack and nothing is counted on it: its bar only shows the
 * uses left that the server last told this client (full and grey out of a match, where they are not counted). No swing.
 */
public class AdrenalSurgeItem extends Item {
    public AdrenalSurgeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            AdrenalSurge.press(sp);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int left = AdrenalSurge.clientUses;
        return left < 0 ? 13 : Math.round(13f * left / AdrenalSurge.USES);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        int left = AdrenalSurge.clientUses;
        return left < 0 ? 0xA0A0A0 : left == 0 ? 0xD04030 : 0x50D070;
    }
}
