package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.match.SiegeLobby;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 전술 단말기: 우클릭하면 오퍼레이터 선택 화면을 엶 */
public class TerminalItem extends Item {
    public TerminalItem(Properties p) {
        super(p);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) {
            SiegeLobby.open(p);
        }
        return InteractionResultHolder.consume(player.getItemInHand(hand));
    }

    /** 버려지지 않음 */
    @Override
    public boolean onDroppedByPlayer(ItemStack item, Player player) {
        if (player instanceof ServerPlayer p) {
            p.inventoryMenu.sendAllDataToRemote();
        }
        return false;
    }
}
