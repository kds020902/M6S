package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.RoundMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The hostage mode's round HUD, top centre, from the server's twice-a-second word (match/RoundHud; nothing outside
 * the mode): the time and the phase in the middle over the round number, each side's rounds won and its players
 * standing as small figures (red on the left, blue on the right, A or D for who attacks), the hostage's state under
 * it. The datapack's hostage boss bar (codmap:hs, named by the server in RoundMessage.bar) says the same, so that one
 * bar is hidden while this shows; every other boss bar is left alone.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RoundClient {
    private static final int RED = 0xFFE05050, BLUE = 0xFF5090E8, DEAD = 0x70808080, PANEL = 0x90000000;
    private static final int[] HOSTAGE_COLOR = {0xFF60D060, 0xFFFFB040, 0xFFFFE040, 0xFFFF5040, 0xFFA02020};
    private static final String[] HOSTAGE = {"safe", "carried", "dropped", "downed", "dead"};
    private static RoundMessage now;
    private static long at;

    private RoundClient() {
    }

    public static void update(RoundMessage m) {
        com.portvalkyrie.m6s.siege.Deploys.clientStock = m.stock();
        now = m.phase() == 0 ? null : m;
        at = System.currentTimeMillis();
        com.portvalkyrie.m6s.match.SiegeMode.clientPlanning = m.phase() == RoundMessage.PLAN;   // the planning phase holds this client (PlanClient)
    }

    private static boolean showing() {
        return now != null && System.currentTimeMillis() - at < 3000;      // the server's word gone quiet: gone too
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            now = null;
            com.portvalkyrie.m6s.siege.Deploys.clientStock = -1;
            com.portvalkyrie.m6s.match.SiegeMode.clientPlanning = false;
        }
    }

    @SubscribeEvent
    public static void onBossBar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        // only the hostage mode's own bar, which says what this HUD says; any other mode's or mod's bar stays
        if (showing() && now.bar() != null && now.bar().equals(event.getBossEvent().getId())) {
            event.setCanceled(true);
            event.setIncrement(0);
        }
    }

    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (!showing() || mc.options.hideGui) {
            return;
        }
        RoundMessage m = now;
        Font font = mc.font;
        int cx = w / 2, top = 3, mid = 40, side = 62;
        int x0 = cx - mid - side, x1 = cx + mid + side;
        g.fill(x0, top, x1, top + 24, PANEL);
        // the middle: the time, the phase and the round
        String time = String.format("%d:%02d", Math.max(0, m.seconds()) / 60, Math.max(0, m.seconds()) % 60);
        boolean plan = m.phase() == RoundMessage.PLAN, overtime = m.phase() == RoundMessage.OVERTIME;
        boolean last = m.phase() == 2 && m.seconds() <= 30 || overtime;
        centered(g, font, Component.literal(time), cx, top + 3, last ? 0xFFFF6040 : 0xFFFFFFFF);
        // the planning phase and overtime have their own lines; the match over (4) reads as the round over (3), as before
        Component phase = Component.translatable(plan ? "hud.m6s.round.plan" : overtime ? "hud.m6s.round.overtime"
                : "hud.m6s.round.phase" + Math.min(3, m.phase()), m.round());
        centered(g, font, phase, cx, top + 14, plan ? 0xFF80D0FF : m.phase() == 1 ? 0xFFFFD040 : m.phase() == 2 ? 0xFFFF7050
                : overtime ? 0xFFFF4040 : 0xFFC0C0C0);
        // each side: rounds won by the middle, its figures out from it, A or D at the edge
        side(g, font, x0, x0 + side, cx - mid, top, m.redWins(), m.redAlive(), m.redAll(), RED, m.redAttacks(), true);
        side(g, font, x1 - side, x1, cx + mid, top, m.blueWins(), m.blueAlive(), m.blueAll(), BLUE, !m.redAttacks(), false);
        // the hostage under it
        int s = Math.max(0, Math.min(HOSTAGE.length - 1, m.hostage()));
        Component state = Component.translatable("hud.m6s.round.hostage." + HOSTAGE[s]);
        if (m.stock() >= 0) {
            state = state.copy().append("  ·  ").append(Component.translatable("hud.m6s.round.stock", m.stock()));
        }
        int tw = font.width(state) + 10;
        g.fill(cx - tw / 2, top + 24, cx + tw / 2, top + 36, PANEL);
        centered(g, font, state, cx, top + 26, HOSTAGE_COLOR[s]);
    }

    private static void side(GuiGraphics g, Font font, int left, int right, int inner, int top, int wins, int alive, int all, int color,
                             boolean attacks, boolean redSide) {
        String w = Integer.toString(wins);
        int wx = redSide ? inner - 8 - font.width(w) : inner + 8;
        g.drawString(font, w, wx, top + 8, color, true);
        Component tag = Component.translatable(attacks ? "hud.m6s.round.attack" : "hud.m6s.round.defend");
        g.drawString(font, tag, redSide ? left + 3 : right - 3 - font.width(tag), top + 3, 0xFFB0B0B0, true);
        int step = 7, n = Math.min(all, 6);
        for (int i = 0; i < n; i++) {
            int x = redSide ? inner - 18 - (i + 1) * step : inner + 18 + i * step;
            figure(g, x, top + 11, i < alive ? color : DEAD);
        }
    }

    /** a little person: head and shoulders */
    private static void figure(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y, x + 4, y + 3, color);
        g.fill(x, y + 4, x + 5, y + 9, color);
    }

    private static void centered(GuiGraphics g, Font font, Component c, int cx, int y, int color) {
        g.drawString(font, c, cx - font.width(c) / 2, y, color, true);
    }
}
