package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.SpectateMessages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The dead player's side of match/KillCam: the strip low on the screen saying whose kill cam or view it is, the clicks
 * that change it (taken before the game sees them), and sneak held off, which would drop the spectator camera.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SpectateClient {
    private static SpectateMessages.Show now;
    private static long endAt;

    private SpectateClient() {
    }

    public static void show(SpectateMessages.Show m) {
        Minecraft mc = Minecraft.getInstance();
        now = m.kind() == SpectateMessages.Show.OFF_KIND ? null : m;
        endAt = mc.level == null ? 0 : mc.level.getGameTime() + m.ticks();
    }

    private static boolean clicks() {
        return now != null && now.kind() != SpectateMessages.Show.KILLCAM;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.START || now == null || mc.player == null || mc.screen != null) {
            return;
        }
        while (mc.options.keyAttack.consumeClick()) {
            if (clicks()) {
                M6SNet.sendToServer(new SpectateMessages.Step(1));
            }
        }
        while (mc.options.keyUse.consumeClick()) {
            if (clicks()) {
                M6SNet.sendToServer(new SpectateMessages.Step(-1));
            }
        }
    }

    @SubscribeEvent
    public static void onInput(MovementInputUpdateEvent event) {
        if (now != null && now.kind() != SpectateMessages.Show.NOTHING && event.getEntity() == Minecraft.getInstance().player) {
            event.getInput().shiftKeyDown = false;
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            now = null;
        }
    }

    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        SpectateMessages.Show m = now;
        if (m == null || mc.options.hideGui || mc.level == null) {
            return;
        }
        Font font = mc.font;
        Component line1, line2;
        if (m.kind() == SpectateMessages.Show.KILLCAM) {
            Component weapon = !m.item().isEmpty() ? m.item().getHoverName() : m.label();
            line1 = Component.translatable("hud.m6s.spectate.killed", m.who());
            line2 = weapon.getString().isEmpty() ? Component.empty() : weapon;
        } else if (m.kind() == SpectateMessages.Show.NOTHING) {
            line1 = Component.translatable("hud.m6s.spectate.nobody");
            line2 = Component.empty();
        } else if (m.kind() == SpectateMessages.Show.CCTV) {
            line1 = Component.translatable("hud.m6s.spectate.cctv", m.index(), m.total());
            line2 = Component.translatable("hud.m6s.spectate.switch");
        } else {
            line1 = Component.translatable(m.kind() == SpectateMessages.Show.DRONE ? "hud.m6s.spectate.drone" : "hud.m6s.spectate.watching", m.who(), m.index(), m.total());
            line2 = Component.translatable("hud.m6s.spectate.switch");
        }
        int y = h - 58;
        int width = Math.max(font.width(line1), font.width(line2)) + 16;
        g.fill(w / 2 - width / 2, y - 4, w / 2 + width / 2, y + 22, 0x90000000);
        g.drawString(font, line1, (w - font.width(line1)) / 2, y, 0xFFFFFFFF, true);
        g.drawString(font, line2, (w - font.width(line2)) / 2, y + 11, 0xFFC0C0C0, true);
        if (m.kind() == SpectateMessages.Show.KILLCAM && m.ticks() > 0) {     // how much of it is left
            float left = Math.max(0, (endAt - mc.level.getGameTime() - partial) / m.ticks());
            int bar = (int) (width * left);
            g.fill(w / 2 - bar / 2, y + 21, w / 2 + bar / 2, y + 22, 0xFFE05050);
        }
    }
}
