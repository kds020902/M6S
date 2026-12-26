package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = M6S.MODID, value = Dist.CLIENT)
public final class GuardFlash {
    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post event) {
        var p = Minecraft.getInstance().player;
        if (p == null) return;
        var flash = p.getEffect(MobEffects.BLINDNESS);
        if (flash == null || flash.getAmplifier() != 19) return;
        int alpha = Math.min(255, flash.getDuration() * 12);
        var gui = event.getGuiGraphics();
        // 단축바 아이콘까지 덮음
        gui.pose().pushPose();
        gui.pose().translate(0, 0, 400);
        gui.fill(0, 0, gui.guiWidth(), gui.guiHeight(), (alpha << 24) | 0xfff9eb);
        gui.pose().popPose();
    }
}
