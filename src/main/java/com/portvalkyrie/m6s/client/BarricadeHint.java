package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.BarricadeBlock;
import com.portvalkyrie.m6s.siege.Breakables;
import com.portvalkyrie.m6s.siege.Vault;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Up close at a window or a broken-through barricade: say Space vaults through (siege/Vault). Looking at a barricade
 * with enough of its boards gone (Breakables.vaultable) from further off: say that it can be gone through now.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class BarricadeHint {
    private static long lastPos = Long.MIN_VALUE;
    private static int lastTick, lastVault = -100;

    private BarricadeHint() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null || mc.isPaused() || mc.player.tickCount % 5 != 0) {
            return;
        }
        if (!DroneClient.away() && Vault.find(mc.level, mc.player) != null) {
            if (mc.player.tickCount - lastVault >= 20 || mc.player.tickCount < lastVault) {
                lastVault = mc.player.tickCount;
                mc.gui.setOverlayMessage(Component.translatable("message.m6s.vault.hint", mc.options.keyJump.getTranslatedKeyMessage())
                        .withStyle(ChatFormatting.GOLD), false);
            }
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || hit.getLocation().distanceTo(mc.player.getEyePosition()) > 4) {
            return;
        }
        BlockState s = mc.level.getBlockState(hit.getBlockPos());
        if (!BarricadeBlock.standing(s) || !Breakables.vaultable(mc.level, hit.getBlockPos())) {
            return;
        }
        long key = hit.getBlockPos().asLong();
        if (key == lastPos && mc.player.tickCount - lastTick < 60) {
            return;
        }
        lastPos = key;
        lastTick = mc.player.tickCount;
        String msg = Rappel.of(mc.player) != null ? "message.m6s.barricade.weak_rappel" : "message.m6s.barricade.weak";
        mc.gui.setOverlayMessage(Component.translatable(msg, mc.options.keyJump.getTranslatedKeyMessage()).withStyle(ChatFormatting.GOLD), false);
    }
}
