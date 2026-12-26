package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.match.Operators;
import com.portvalkyrie.m6s.match.SiegeLobby;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.net.TerminalMessages;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 전술 단말기 화면. 고른 것은 서버(match/SiegeLobby)가 확인하고 상태를 다시 보내 줌 */
public final class TerminalClient {
    private static final int GOLD = 0xFFFFB13B, BLUE = 0xFF58C7F3, TEXT = 0xFFE8EDF0, DIM = 0xFF8D99A3, RED = 0xFFFF7A6B, GREEN = 0xFF7FE08A;

    private TerminalClient() {
    }

    public static void state(TerminalMessages.State s) {
        Minecraft mc = Minecraft.getInstance();
        boolean shut = s.ctx() == SiegeLobby.NONE || s.ctx() == SiegeLobby.LOCKED;
        if (mc.screen instanceof TerminalScreen t) {
            if (shut) {
                t.onClose();
            } else {
                t.state = s;
            }
        } else if (s.open() && !shut) {
            if (mc.screen == null) {
                mc.setScreen(new TerminalScreen(s));
            } else {
                M6SNet.CHANNEL.sendToServer(new TerminalMessages.Act(SiegeLobby.DO_CLOSE, 0));      // 다른 화면을 보는 중이면 열지 않음
            }
        }
    }

    public static final class TerminalScreen extends Screen {
        /** 이번 프레임에 그린 누를 수 있는 자리 */
        private record Hit(int x, int y, int w, int h, int what, int value) {
            boolean in(double mx, double my) {
                return mx >= x && mx < x + w && my >= y && my < y + h;
            }
        }

        private TerminalMessages.State state;
        private final List<Hit> hits = new ArrayList<>();
        private final Map<String, ItemStack> icons = new HashMap<>();
        private int scroll, scrollMax;
        private String shown = "";

        TerminalScreen(TerminalMessages.State s) {
            super(Component.translatable("item.m6s.op_terminal"));
            state = s;
        }

        private static String tr(String key, Object... args) {
            return I18n.get(key, args);
        }

        private void text(GuiGraphics g, String s, int x, int y, int max, int color) {
            if (font.width(s) > max) {
                s = font.plainSubstrByWidth(s, max - font.width("…")) + "…";
            }
            g.drawString(font, s, x, y, color, false);
        }

        /** 칸 하나. 마우스가 올라가 있으면 true */
        private boolean cell(GuiGraphics g, int x, int y, int w, int h, int mx, int my, boolean on, boolean can, int accent, int what, int value) {
            boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
            g.fill(x, y, x + w, y + h, on ? 0xFF24384A : over && can ? 0xFF22303B : 0xFF182129);
            g.renderOutline(x, y, w, h, on ? accent : over && can ? 0xFF6B7C89 : 0xFF2B3843);
            if (on) {
                g.fill(x, y, x + 2, y + h, accent);
            }
            if (can) {
                hits.add(new Hit(x, y, w, h, what, value));
            }
            return over;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float partial) {
            renderBackground(g);
            hits.clear();
            TerminalMessages.State s = state;
            int ctx = s.ctx(), accent = s.side() == Operators.DEF ? BLUE : GOLD;
            int w = Math.min(440, width - 8), h = Math.min(250, height - 8), x = (width - w) / 2, y = (height - h) / 2;
            g.fill(x, y, x + w, y + h, 0xF00D1318);
            g.renderOutline(x, y, w, h, 0xFF33424E);
            g.fill(x, y, x + w, y + 18, 0xFF16212A);
            g.fill(x, y + 17, x + w, y + 18, accent);
            String side = tr(s.side() == Operators.DEF ? "terminal.m6s.def" : "terminal.m6s.att");
            text(g, title.getString(), x + 7, y + 5, 90, TEXT);
            int tx = x + 13 + font.width(title);
            text(g, side, tx, y + 5, 60, accent);
            String right = s.map() >= 1 && s.map() <= 3 && ctx != SiegeLobby.VOTE ? tr("terminal.m6s.map." + s.map()) + "   " : "";
            right += tr("terminal.m6s.phase." + ctx) + (s.left() > 0 ? "  " + s.left() : "");
            g.drawString(font, right, x + w - 7 - font.width(right), y + 5, s.left() > 0 && s.left() <= 5 ? RED : TEXT, false);
            int top = y + 23, bottom = y + h - 22;
            if (ctx == SiegeLobby.VOTE || ctx == SiegeLobby.WATCH) {
                int cw = (w - 14 - 8) / 3;
                for (int m = 1; m <= 3; m++) {
                    int cx = x + 7 + (m - 1) * (cw + 4);
                    cell(g, cx, top, cw, 18, mx, my, s.myVote() == m, ctx == SiegeLobby.VOTE, GOLD, SiegeLobby.DO_VOTE, m);
                    String n = tr("terminal.m6s.votes", s.votes()[m - 1]);
                    text(g, tr("terminal.m6s.map." + m), cx + 7, top + 5, cw - 16 - font.width(n), TEXT);
                    g.drawString(font, n, cx + cw - 6 - font.width(n), top + 5, s.votes()[m - 1] > 0 ? GOLD : DIM, false);
                }
                top += 23;
            }
            if (ctx == SiegeLobby.WATCH) {
                g.drawWordWrap(font, Component.translatable("terminal.m6s.watch"), x + 14, top + 12, w - 28, TEXT);
                bottomBar(g, mx, my, x, bottom, w, s, accent);
                super.render(g, mx, my, partial);
                return;
            }
            // 왼쪽: 오퍼레이터와 보조 장비
            int lw = (w - 14) * 52 / 100, cw = (lw - 4) / 2, n = 0, hoverOp = 0, hoverSub = 0;
            int cols = 3, ow = (lw - 8) / cols;
            for (Operators.Op o : Operators.OPS) {
                if (o.side() != s.side()) {
                    continue;
                }
                int cx = x + 7 + n % cols * (ow + 4), cy = top + n / cols * 25;
                n++;
                String who = s.taken().get(o.id());
                boolean on = o.id() == s.op();
                if (cell(g, cx, cy, ow, 23, mx, my, on, who == null, accent, SiegeLobby.DO_OP, o.id())) {
                    hoverOp = o.id();
                }
                g.renderItem(icon("o" + o.id(), o.icon()), cx + 4, cy + 3);
                String mark = on && s.sure() > 0 ? tr("terminal.m6s.sure." + s.sure()) : "";
                g.drawString(font, mark, cx + ow - 4 - font.width(mark), cy + 3, s.sure() == 2 ? GREEN : DIM, false);
                text(g, tr("terminal.m6s.op." + o.id()), cx + 23, cy + 3, ow - 28 - font.width(mark), who != null ? DIM : on ? accent : TEXT);
                text(g, who != null ? tr("terminal.m6s.taken", who) : tr("terminal.m6s.op." + o.id() + ".ability"), cx + 23, cy + 13, ow - 26, who != null ? RED : DIM);
                if (who != null) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);          // 아이콘 위에 덮음
                    g.fill(cx + 1, cy + 1, cx + 21, cy + 22, 0x90101820);
                    g.pose().popPose();
                }
            }
            Operators.Op mine = Operators.op(s.op());
            boolean dual = Operators.dualSub(s.op());
            if (mine != null) {
                int sy = top + (n + cols - 1) / cols * 25 + 2, k = 0;
                text(g, tr(dual ? "terminal.m6s.sub.dual" : "terminal.m6s.sub"), x + 8, sy, lw, DIM);
                for (int id : mine.subs()) {
                    Operators.Sub b = Operators.sub(id);
                    int cx = x + 7 + k % 2 * (cw + 4), cy = sy + 11 + k++ / 2 * 22;
                    boolean on1 = id == s.sub(), on2 = dual && id == s.sub2();
                    int col = on1 ? GREEN : accent;
                    if (cell(g, cx, cy, cw, 20, mx, my, on1 || on2, true, col, SiegeLobby.DO_SUB, id)) {
                        hoverSub = id;
                    }
                    g.renderItem(icon("s" + id, b.icon()), cx + 4, cy + 2);
                    String num = (on1 && dual ? "[1] " : on2 ? "[2] " : "") + "×" + b.count();
                    text(g, tr("terminal.m6s.sub." + id), cx + 23, cy + 6, cw - 31 - font.width(num), on1 || on2 ? col : TEXT);
                    g.drawString(font, num, cx + cw - 5 - font.width(num), cy + 6, on1 || on2 ? col : TEXT, false);
                }
            }
            // 오른쪽: 마우스를 올린 것, 없으면 고른 것의 설명
            int dx = x + 7 + lw + 5, dw = x + w - 7 - dx;
            g.fill(dx, top, dx + dw, bottom - 3, 0xFF121A21);
            g.renderOutline(dx, top, dw, bottom - 3 - top, 0xFF2B3843);
            if (hoverSub != 0) {
                Operators.Sub b = Operators.sub(hoverSub);
                boolean is2 = dual && hoverSub == s.sub2();
                detail(g, "s" + hoverSub, b.icon(), tr("terminal.m6s.sub." + hoverSub), tr(is2 ? "terminal.m6s.sub2" : "terminal.m6s.sub"), b.count(),
                        "terminal.m6s.sub." + hoverSub, is2 ? SiegeBindings.GADGET : SiegeBindings.SECONDARY, dx, top, dw, bottom - 3, is2 ? accent : GREEN);
            } else {
                Operators.Op o = Operators.op(hoverOp != 0 ? hoverOp : s.op());
                if (o != null) {
                    detail(g, "o" + o.id(), o.icon(), tr("terminal.m6s.op." + o.id() + ".ability"), tr("terminal.m6s.op." + o.id()), o.count(), "terminal.m6s.op." + o.id(), SiegeBindings.GADGET, dx, top, dw, bottom - 3, accent);
                }
            }
            bottomBar(g, mx, my, x, bottom, w, s, accent);
            super.render(g, mx, my, partial);
        }

        private ItemStack icon(String key, ItemStack s) {
            return icons.computeIfAbsent(key, k -> s);
        }

        /** 큰 그림, 이름, 수량, 사용법. 길면 휠로 넘김 */
        private void detail(GuiGraphics g, String key, ItemStack fresh, String name, String owner, int count, String base, KeyMapping use, int x, int y, int w, int bottom, int accent) {
            if (!shown.equals(key)) {
                shown = key;
                scroll = 0;
            }
            ItemStack stack = icon(key, fresh);
            g.fill(x + 6, y + 6, x + 42, y + 42, 0xFF1D2933);
            g.pose().pushPose();
            g.pose().translate(x + 8, y + 8, 0);
            g.pose().scale(2, 2, 1);
            g.renderItem(stack, 0, 0);
            g.pose().popPose();
            text(g, owner, x + 48, y + 7, w - 52, DIM);
            text(g, name, x + 48, y + 18, w - 52, accent);
            text(g, tr("terminal.m6s.count", count), x + 48, y + 30, w - 52, TEXT);
            String tip = "tooltip.m6s." + ForgeRegistries.ITEMS.getKey(stack.getItem()).getPath();
            String from = I18n.exists(base + ".use") ? base : tip;
            List<FormattedCharSequence> lines = new ArrayList<>();
            List<Integer> colors = new ArrayList<>();
            for (FormattedCharSequence l : font.split(Component.translatable(use == SiegeBindings.GADGET ? "terminal.m6s.key.gadget" : "terminal.m6s.key.sub", use.getTranslatedKeyMessage()), w - 14)) {
                lines.add(l);
                colors.add(accent);
            }
            lines.add(null);
            colors.add(0);
            for (String part : new String[]{".use", ".detail1", ".detail2", ".detail3", ".warn"}) {
                if (I18n.exists(from + part)) {
                    for (FormattedCharSequence l : font.split(Component.translatable(from + part, HelpClient.KEY.getTranslatedKeyMessage()), w - 14)) {
                        lines.add(l);
                        colors.add(part.equals(".warn") ? RED : part.equals(".use") ? TEXT : 0xFFB4C0C9);
                    }
                    lines.add(null);
                    colors.add(0);
                }
            }
            int total = 0;
            for (FormattedCharSequence l : lines) {
                total += l == null ? 4 : 10;
            }
            int ly = y + 48, view = bottom - 4 - ly;
            scrollMax = Math.max(0, total - 4 - view);
            scroll = Math.min(scroll, scrollMax);
            g.enableScissor(x + 1, ly, x + w - 1, bottom - 3);
            int cy = ly - scroll;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i) != null) {
                    g.drawString(font, lines.get(i), x + 7, cy, colors.get(i), false);
                }
                cy += lines.get(i) == null ? 4 : 10;
            }
            g.disableScissor();
            if (scrollMax > 0) {
                int bar = Math.max(8, view * view / (total - 4)), by = ly + (view - bar) * scroll / scrollMax;
                g.fill(x + w - 4, by, x + w - 2, by + bar, 0xFF5B6B78);
            }
        }

        private void bottomBar(GuiGraphics g, int mx, int my, int x, int y, int w, TerminalMessages.State s, int accent) {
            int bw = 92;
            if (s.ctx() == SiegeLobby.PICK) {
                cell(g, x + w - 7 - bw, y, bw, 17, mx, my, s.isReady(), true, GREEN, SiegeLobby.DO_READY, 0);
                g.drawCenteredString(font, tr(s.isReady() ? "terminal.m6s.ready_on" : "terminal.m6s.ready"), x + w - 7 - bw / 2, y + 5, s.isReady() ? GREEN : TEXT);
                text(g, tr("terminal.m6s.ready_count", s.ready(), s.all()), x + 8, y + 5, w - bw - 20, DIM);
                return;
            }
            if (s.ctx() == SiegeLobby.FREE) {
                int to = s.side() == Operators.DEF ? Operators.ATT : Operators.DEF;
                cell(g, x + w - 7 - bw, y, bw, 17, mx, my, false, true, accent, SiegeLobby.DO_SIDE, to);
                g.drawCenteredString(font, tr("terminal.m6s.side." + to), x + w - 7 - bw / 2, y + 5, TEXT);
            }
            text(g, tr("terminal.m6s.hint." + s.ctx()), x + 8, y + 5, s.ctx() == SiegeLobby.FREE ? w - bw - 20 : w - 16, DIM);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button == 0 || button == 1) {
                for (Hit h : hits) {
                    if (h.in(mx, my)) {
                        if (button == 1 && (h.what != SiegeLobby.DO_SUB || !Operators.dualSub(state.op()))) {
                            continue;
                        }
                        int what = button == 1 ? SiegeLobby.DO_SUB2 : h.what;
                        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
                        M6SNet.CHANNEL.sendToServer(new TerminalMessages.Act(what, h.value));
                        return true;
                    }
                }
            }
            return super.mouseClicked(mx, my, button);
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double delta) {
            scroll = (int) Math.max(0, Math.min(scrollMax, scroll - delta * 10));
            return true;
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            if (minecraft.options.keyInventory.matches(key, scan)) {
                onClose();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }

        @Override
        public void removed() {
            M6SNet.CHANNEL.sendToServer(new TerminalMessages.Act(SiegeLobby.DO_CLOSE, 0));
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
