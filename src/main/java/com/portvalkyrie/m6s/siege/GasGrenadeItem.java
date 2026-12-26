package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.match.SiegeMode;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * R6 스모크(Smoke) 전용 원격 독가스 수류탄 독립 아이템 (m6s:gas_grenade).
 * 우클릭으로 던져 바닥·벽에 부착하고, 시즈 고유 가젯 키 탭(또는 웅크려 우클릭)으로 원격 기폭함.
 */
public class GasGrenadeItem extends Item {
    public GasGrenadeItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResultHolder.pass(stack);
        }
        if (SiegeMode.planning(sp)) {
            sp.displayClientMessage(Component.translatable("message.m6s.planning").withStyle(ChatFormatting.GRAY), true);
            return InteractionResultHolder.fail(stack);
        }
        if (!GasCanisterEntity.waiting(sl, sp.getUUID()).isEmpty()) {
            GasCanisterEntity.detonate(sp);
            sp.getCooldowns().addCooldown(this, 8);
            return InteractionResultHolder.success(stack);
        }
        if (!GasCanisterEntity.throwFrom(sl, sp)) {
            return InteractionResultHolder.fail(stack);
        }
        if (!sp.getAbilities().instabuild) {
            stack.shrink(1);
        }
        sp.getCooldowns().addCooldown(this, 10);
        return InteractionResultHolder.success(stack);
    }
}
