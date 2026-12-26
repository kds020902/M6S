package com.portvalkyrie.m6s.drone;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * The R6 drone, folded up. Right click (anywhere: Item#use still runs for adventure-mode players) throws it in an
 * arc along the look (Drones.deploy); where it settles it switches on and puts you in its camera; at most two out
 * per player. Sneak + right click on your own drone
 * picks it back up; V (or the item again while one is out and none is in hand) drives it again.
 */
public class DroneItem extends Item {
    public DroneItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer sp) {
            if (Drones.isDroning(sp)) {
                return InteractionResultHolder.fail(stack);
            }
            if (!Drones.deploy(sp)) {
                return InteractionResultHolder.fail(stack);
            }
            if (!sp.getAbilities().instabuild) {
                stack.shrink(1);
            }
            sp.swing(hand);       // the throw, for everyone watching (the thrower's own arm is DroneClient's)
        } else if (level.isClientSide) {
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT,
                    () -> () -> com.portvalkyrie.m6s.client.DroneClient.thrown(player, hand));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
