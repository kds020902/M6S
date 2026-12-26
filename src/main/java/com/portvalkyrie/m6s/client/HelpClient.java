package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.portvalkyrie.m6s.M6S;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * The controls help (review 2026-11-12: long control lists in chat and the action bar could not be read). The full
 * list of the Siege controls lives in one screen, opened with {@link #KEY} (F9 by default: H, the old default, is
 * TACZ's inspect; an H never rebound was moved to F9 once, SiegeKeys.migrate); chat and the action bar only say what
 * matters now and name this key. Every key shown is the player's current binding, read from its
 * KeyMapping. Also the gadgets' tooltips: a short use/warning by default, the details with Shift.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HelpClient {
    public static final KeyMapping KEY = new KeyMapping("key.m6s.help", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F9, "key.categories.m6s");

    private HelpClient() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        while (KEY.consumeClick()) {
            if (mc.screen == null && mc.player != null && com.portvalkyrie.m6s.match.SiegeMode.on(mc.player)) {   // Siege's controls: in the mode only
                mc.setScreen(new HelpScreen());
            }
        }
    }

    // ---- tooltips: tooltip.m6s.<item>.use (always), .warn (always, red), .detail1..3 (with Shift)
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null || !id.getNamespace().equals(M6S.MODID)) {
            return;
        }
        String base = "tooltip.m6s." + id.getPath();
        if (!I18n.exists(base + ".use")) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable(base + ".use").withStyle(ChatFormatting.GRAY));
        if (I18n.exists(base + ".warn")) {
            lines.add(Component.translatable(base + ".warn").withStyle(ChatFormatting.RED));
        }
        boolean detail = I18n.exists(base + ".detail1");
        if (detail && Screen.hasShiftDown()) {
            for (int i = 1; i <= 3 && I18n.exists(base + ".detail" + i); i++) {
                lines.add(Component.translatable(base + ".detail" + i, KEY.getTranslatedKeyMessage()).withStyle(ChatFormatting.DARK_AQUA));
            }
        } else if (detail) {
            lines.add(Component.translatable("tooltip.m6s.more").withStyle(ChatFormatting.DARK_GRAY));
        }
        List<Component> tip = event.getToolTip();
        tip.addAll(Math.min(1, tip.size()), lines);
    }

    /** The help screen: sections of [key] what it does, scrollable when the window is small. */
    public static final class HelpScreen extends Screen {
        private final List<Object[]> rows = new ArrayList<>();      // {key component or null, text component, header?}
        private int scroll;

        HelpScreen() {
            super(Component.translatable("screen.m6s.help.title"));
        }

        @Override
        protected void init() {
            rows.clear();
            Minecraft mc = Minecraft.getInstance();
            KeyMapping crawl = find(mc, "key.parcool.crawl"), melee = find(mc, "key.tacz.melee.desc"), zoom = find(mc, "key.tacz.zoom.desc"),
                    fire = find(mc, "key.tacz.fire_select.desc"), refit = find(mc, "key.tacz.refit.desc");
            boolean lean = com.portvalkyrie.m6s.M6SClientConfig.get(com.portvalkyrie.m6s.M6SClientConfig.LEAN_TOGGLE);
            header("screen.m6s.help.move");
            row(join(LeanClient.KEY_LEFT, LeanClient.KEY_RIGHT), lean ? "screen.m6s.help.lean" : "screen.m6s.help.lean_hold");
            row(mc.options.keySprint.getTranslatedKeyMessage(), "screen.m6s.help.sprint");
            row(mc.options.keyShift.getTranslatedKeyMessage(), SiegeKeys.crouchToggle() ? "screen.m6s.help.sneak_toggle" : "screen.m6s.help.sneak");
            row(SiegeBindings.SLOW_WALK.getTranslatedKeyMessage(), "screen.m6s.help.slow_walk");
            row(mc.options.keyJump.getTranslatedKeyMessage(), "screen.m6s.help.vault");      // siege/Vault: windows, barricades, the shield, up to 1.5; no plain jump
            if (crawl != null) {
                row(crawl.getTranslatedKeyMessage(), SiegeKeys.crawlToggle() ? "screen.m6s.help.crawl_toggle" : "screen.m6s.help.crawl");
            }
            header("screen.m6s.help.gear");
            row(join(SiegeBindings.PRIMARY, SiegeBindings.SIDEARM), "screen.m6s.help.weapons");
            row(SiegeBindings.GADGET.getTranslatedKeyMessage(), "screen.m6s.help.gadget");
            row(SiegeBindings.SECONDARY.getTranslatedKeyMessage(), "screen.m6s.help.secondary");
            row(SiegeBindings.DRONE_THROW.getTranslatedKeyMessage(), "screen.m6s.help.drone_throw");
            row(SiegeBindings.VIEW.getTranslatedKeyMessage(), "screen.m6s.help.drone");
            row(InteractClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.interact");
            row(PingClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.ping");
            if (melee != null) {
                row(melee.getTranslatedKeyMessage(), "screen.m6s.help.melee");
            }
            if (zoom != null) {
                row(zoom.getTranslatedKeyMessage(), "screen.m6s.help.zoom");
            }
            if (fire != null) {
                row(fire.getTranslatedKeyMessage(), "screen.m6s.help.fire_mode");
            }
            row(mc.options.keyInventory.getTranslatedKeyMessage(), "screen.m6s.help.inventory");
            if (refit != null) {
                row(refit.getTranslatedKeyMessage(), "screen.m6s.help.attachments");
            }
            row(mc.options.keyPlayerList.getTranslatedKeyMessage(), "screen.m6s.help.player_list");
            header("screen.m6s.help.rappel");
            row(mc.options.keyJump.getTranslatedKeyMessage(), "screen.m6s.help.rappel_space");
            row(join(mc.options.keyUp, mc.options.keyDown), "screen.m6s.help.rappel_climb");
            row(join(mc.options.keyLeft, mc.options.keyRight), "screen.m6s.help.rappel_side");
            row(RappelClient.KEY_FLIP.getTranslatedKeyMessage(), "screen.m6s.help.rappel_flip");
            row(Component.empty().append(mc.options.keySprint.getTranslatedKeyMessage()).append("+").append(mc.options.keyDown.getTranslatedKeyMessage())
                    .append(" / ").append(mc.options.keyShift.getTranslatedKeyMessage()), "screen.m6s.help.rappel_drop");
            header("screen.m6s.help.drone_ctl");
            row(join(mc.options.keyUp, mc.options.keyLeft, mc.options.keyDown, mc.options.keyRight), "screen.m6s.help.drone_move");
            row(mc.options.keyJump.getTranslatedKeyMessage(), "screen.m6s.help.drone_jump");
            row(ScanClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.drone_scan");
            row(Component.empty().append(SiegeBindings.VIEW.getTranslatedKeyMessage()).append(" / ").append(mc.options.keyShift.getTranslatedKeyMessage()),
                    "screen.m6s.help.drone_back");
            row(DroneClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.drone_next");
            header("screen.m6s.help.cctv_ctl");
            row(SiegeBindings.VIEW.getTranslatedKeyMessage(), "screen.m6s.help.cctv_enter");
            row(DroneClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.cctv_next");
            row(ScanClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.cctv_scan");
            row(PingClient.KEY.getTranslatedKeyMessage(), "screen.m6s.help.cctv_ping");
            row(Component.empty().append(SiegeBindings.VIEW.getTranslatedKeyMessage()).append(" / ").append(mc.options.keyShift.getTranslatedKeyMessage()),
                    "screen.m6s.help.cctv_back");
            header("screen.m6s.help.other");
            row(KEY.getTranslatedKeyMessage(), "screen.m6s.help.this");
        }

        private void header(String key) {
            rows.add(new Object[]{null, Component.translatable(key).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), true});
        }

        private void row(Component key, String text) {
            rows.add(new Object[]{key, Component.translatable(text), false});
        }

        private static Component join(KeyMapping... keys) {
            MutableComponent c = Component.empty();
            for (int i = 0; i < keys.length; i++) {
                c.append(i == 0 ? "" : "/").append(keys[i].getTranslatedKeyMessage());
            }
            return c;
        }

        private static KeyMapping find(Minecraft mc, String name) {
            for (KeyMapping k : mc.options.keyMappings) {
                if (k.getName().equals(name)) {
                    return k;
                }
            }
            return null;
        }

        private int panelW() {
            return Math.min(360, width - 20);
        }

        private int contentH() {
            int h = 0;
            int textW = panelW() - 24 - 90;
            for (Object[] r : rows) {
                h += (boolean) r[2] ? 16 : Math.max(1, font.split((Component) r[1], textW).size()) * 10 + 2;
            }
            return h;
        }

        @Override
        public boolean mouseScrolled(double x, double y, double delta) {
            int view = height - 70;
            scroll = (int) Math.max(0, Math.min(Math.max(0, contentH() - view), scroll - delta * 12));
            return true;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float partial) {
            renderBackground(g);
            int pw = panelW(), x0 = (width - pw) / 2, top = 30, bottom = height - 30;
            g.fill(x0, top - 22, x0 + pw, bottom + 8, 0xD0101418);
            g.fill(x0, top - 22, x0 + pw, top - 21, 0xFFC8A040);
            g.drawCenteredString(font, title, width / 2, top - 16, 0xFFFFFFFF);
            int keyW = 90, textW = pw - 24 - keyW;
            g.enableScissor(x0, top, x0 + pw, bottom);
            int y = top + 2 - scroll;
            for (Object[] r : rows) {
                if ((boolean) r[2]) {
                    y += 4;
                    g.drawString(font, (Component) r[1], x0 + 12, y, 0xFFFFFFFF, false);
                    y += 12;
                    continue;
                }
                Component key = (Component) r[0];
                Component k = Component.literal("[").append(key).append("]");
                g.drawString(font, k, x0 + 12 + keyW - 6 - font.width(k), y, 0xFFFFE070, false);
                List<FormattedCharSequence> lines = font.split((Component) r[1], textW);
                for (FormattedCharSequence line : lines) {
                    g.drawString(font, line, x0 + 12 + keyW, y, 0xFFE0E0E0, false);
                    y += 10;
                }
                y += 2;
            }
            g.disableScissor();
            if (contentH() > bottom - top) {
                g.drawCenteredString(font, Component.translatable("screen.m6s.help.scroll"), width / 2, bottom + 1, 0xFF909090);
            }
            super.render(g, mx, my, partial);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
