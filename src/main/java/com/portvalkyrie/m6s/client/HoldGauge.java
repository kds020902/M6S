package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.Deploys;
import com.portvalkyrie.m6s.siege.GadgetItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * M6S's one progress gauge for every hold and deploy: the rappel prompt's box (bottom centre above the hotbar) with
 * the action's name, filling left to right over its real duration, gone when it is done, flashing red when it is
 * cancelled. Only one shows at a time, and the rappel prompt keeps out of the way while it does.
 * <ul>
 *   <li>The local player's own holds are read every tick: an item held down to put a gadget on (charges, the shield)
 *   and a deploy (barricade, wall or hatch reinforcement, DeployClient).</li>
 *   <li>The server's holds come as GaugeMessage ({@link #timed} / {@link #stop}): the hostage carry and revive, the
 *   shield pick-up, the proximity mine arming.</li>
 * </ul>
 * Anything new feeds it the same way: {@link #show} with a progress function, or {@link #timed}.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HoldGauge {
    /** 0..1 through the hold; once it is over DONE, CANCELLED, or OVER (told by how far it got) */
    @FunctionalInterface
    public interface Progress {
        float at(float partialTick);
    }

    private static final int FLASH = 8, FADE = 3;
    public static final float DONE = -1, CANCELLED = -2, OVER = -3;

    private static String id;
    private static Component label;
    private static Progress progress;
    private static int ticks;
    /** the gauge's own clock (client ticks) for timed holds and the fades */
    private static long clock;
    private static float last;
    /** client tick it ended at, and whether it was cancelled (the red flash) */
    private static long endedAt = -100;
    private static boolean cancelled;
    private static Component endedLabel;

    private HoldGauge() {
    }

    /**
     * A HUD prompt's fade by the wall clock, the same at any frame rate: the 0.12 a frame it used to be at 60 FPS
     * (0 to 1 in about 140 ms). One per prompt owner; {@link #step} once a drawn frame gives that frame's share.
     */
    public static final class Fade {
        private static final float PER_MS = 0.12f * 60 / 1000;
        private long last;

        /** how far an alpha moves this frame (0..1) */
        public float step() {
            long now = net.minecraft.Util.getMillis();
            long dt = now - last;
            last = now;
            return (dt <= 0 || dt > 250 ? 16 : dt) * PER_MS;     // not drawn for a while: one frame's worth, no jump
        }

        public float step(float alpha, boolean in) {
            float d = step();
            return Mth.clamp(alpha + (in ? d : -d), 0, 1);
        }
    }

    /** start (or keep) a gauge `key` named `name` over `duration` ticks, its progress read from `fn` */
    public static void show(String key, Component name, int duration, Progress fn) {
        if (key.equals(id)) {
            progress = fn;
            return;
        }
        id = key;
        label = name;
        ticks = Math.max(1, duration);
        progress = fn;
        last = 0;
        endedAt = -100;
    }

    /** a hold of `duration` ticks starting now (the server's) */
    public static void timed(String key, Component name, int duration) {
        long start = clock;
        int d = Math.max(1, duration);
        id = null;
        show("timed:" + key, name, d, pt -> Math.min(1, (clock - start + pt) / d));
    }

    /** the server's hold ended: done, or cancelled (the red flash) */
    public static void stop(boolean wasCancelled) {
        if (id != null) {
            end(wasCancelled);
        }
    }

    private static void end(boolean wasCancelled) {
        cancelled = wasCancelled;
        endedAt = clock;
        endedLabel = label;
        id = null;
        progress = null;
    }

    /** something is on the gauge (or just went): the rappel prompt waits */
    static float wirePickup(float pt) {
        return "timed:wire_pick".equals(id) && progress != null ? progress.at(pt) : -1;
    }

    public static boolean visible() {
        return id != null || clock - endedAt < (cancelled ? FLASH : FADE);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        clock++;
        if (mc.player == null) {
            id = null;
            progress = null;
            return;
        }
        // the local player's own holds
        if (mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof com.portvalkyrie.m6s.siege.BarbedWireItem wire) {
            int hold = wire.getUseDuration(mc.player.getUseItem());
            show("use:wire", Component.translatable("hud.m6s.gauge.wire_place"), hold,
                    pt -> mc.player.isUsingItem() && mc.player.getUseItem().getItem() == wire
                            ? Math.min(1, (mc.player.getTicksUsingItem() + pt) / hold) : OVER);
        } else if (mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof GadgetItem g && g.isHeld()) {
            int hold = g.holdTicks();
            show("use:" + g.type(), Component.translatable("hud.m6s.gauge." + switch (g.type()) {
                case BREACH -> "breach_charge";
                case HARD -> "hard_breach";
                case CLUSTER -> "cluster_charge";
                case TRAP -> "trap";
                case MINE -> "edd";
                case JAMMER -> "jammer";
                case ARMOR_PACK -> "armor_pack";
                case KONA -> "kona_station";
                case MIRROR -> "black_mirror";
                default -> "shield_kit";
            }), hold, pt -> mc.player.isUsingItem() && mc.player.getUseItem().getItem() == g
                    ? Math.min(1, (hold - mc.player.getUseItemRemainingTicks() + pt) / hold) : OVER);
        } else if (DeployClient.kind(mc.player) != null && DeployClient.progress(mc.player, 0) >= 0) {
            Deploys.Kind k = DeployClient.kind(mc.player);
            show("deploy:" + k, Component.translatable("hud.m6s.gauge." + switch (k) {
                case BARRICADE -> "barricade";
                case WALL -> "reinforce";
                case FLOOR -> "reinforce_hatch";
            }), k.duration, pt -> {
                if (DeployClient.kind(mc.player) == k && DeployClient.progress(mc.player, pt) >= 0) {
                    return DeployClient.progress(mc.player, pt);
                }
                Boolean c = DeployClient.stopped(mc.player);
                return c == null ? OVER : c ? CANCELLED : DONE;
            });
        }
        if (id != null && progress != null) {
            float p = progress.at(0);
            if (p < 0) {                 // over: as told, or done if it got to its last tick, else cancelled
                end(p == CANCELLED || p != DONE && last < 1 - 1.5f / ticks);
            } else {
                last = p;
                if (p >= 1 && id.startsWith("timed:")) {
                    end(false);
                }
            }
        }
    }

    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        if (id != null && progress != null) {
            float p = progress.at(partial);
            if (p >= 0) {
                last = Math.max(last, p);
                box(g, mc.font, label, w, h, 1, Mth.clamp(p, 0, 1), 0xE0B040);
            }
            return;
        }
        float since = clock - endedAt + partial;
        if (endedLabel == null) {
            return;
        }
        if (cancelled && since < FLASH) {         // a red flash, fading
            box(g, mc.font, endedLabel, w, h, 1 - since / FLASH, 1, 0xD04030);
        } else if (!cancelled && since < FADE) {  // full, fading out
            box(g, mc.font, endedLabel, w, h, 1 - since / FADE, 1, 0xE0B040);
        }
    }

    /**
     * The shared box: dark backing under `text` at the bottom centre (above the action bar), its fill `fill` 0..1 of
     * the width in `rgb` from the left, everything at `a` alpha. The rappel prompt draws itself with it too.
     */
    public static void box(GuiGraphics g, Font font, Component text, int w, int h, float a, float fill, int rgb) {
        int tw = font.width(text);
        int x = (w - tw) / 2, y = h - 84;
        int alpha = Math.max(4, (int) (a * 255));
        RenderSystem.enableBlend();
        g.fill(x - 5, y - 3, x + tw + 5, y + 11, ((int) (a * 110)) << 24);
        if (fill > 0) {
            g.fill(x - 5, y - 3, x - 5 + Math.round((tw + 10) * fill), y + 11, ((int) (a * 120)) << 24 | rgb);
        }
        g.drawString(font, text, x, y, (alpha << 24) | 0xF2E6C8, true);
        RenderSystem.disableBlend();
    }
}
