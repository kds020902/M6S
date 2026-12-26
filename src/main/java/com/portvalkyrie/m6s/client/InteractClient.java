package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.InteractMessage;
import com.portvalkyrie.m6s.net.M6SNet;
import com.portvalkyrie.m6s.rappel.Rappel;
import com.portvalkyrie.m6s.siege.Deploys;
import com.portvalkyrie.m6s.siege.Interact;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/**
 * R6's interact key on the client (siege/Interact decides and times everything): only while the Siege controls are on
 * (the hostage mode and its tour). The server is told when the key goes down and when it comes up. Whenever the key
 * would do something right now, a prompt says what, with the key as it is bound: worked out here every few ticks by
 * the server's own search (Interact.find) from what this side knows, in the rappel prompt's box, a line above it when
 * that one shows as well, and out of the way while a hold's gauge is up.
 * F by default (2026-11-18: its own key, the player's to rebind; live only in the mode, SiegeKeyContext.SIEGE).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class InteractClient {
    public static final KeyMapping KEY = new KeyMapping("key.m6s.interact", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_F, "key.categories.m6s");
    /** the server has been told the key is down */
    private static boolean sent;
    /** what the key would do now, as the prompt says it; kept while it fades out */
    private static Component prompt;
    private static boolean showing;
    private static float alpha;
    private static final HoldGauge.Fade FADE = new HoldGauge.Fade();

    private InteractClient() {
    }

    /** nothing in the hands' way, as far as this side can tell (the server has the last word) */
    private static boolean free(LocalPlayer p) {
        return p.isAlive() && !p.isSpectator() && !p.isPassenger() && !p.isUsingItem() && Rappel.of(p) == null && !DroneClient.away()
                && DeployClient.kind(p) == null && SledgeClient.ticks(p, 0) < 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            sent = showing = false;
            return;
        }
        boolean on = LeanClient.controls();
        boolean down = on && mc.screen == null && KEY.isDown();
        if (down != sent) {
            sent = down;
            M6SNet.sendToServer(new InteractMessage(down));
        }
        if (p.tickCount % 4 != 0) {
            return;
        }
        Interact.Target t = on && !KEY.isUnbound() && mc.screen == null && free(p)
                ? Interact.find(mc.level, p, LeanClient.defends(), LeanClient.carries()) : null;
        showing = t != null;
        if (t != null) {
            String key = "hud.m6s.interact." + t.what().name().toLowerCase(Locale.ROOT);
            boolean counted = t.what() == Interact.What.WALL || t.what() == Interact.What.HATCH;
            if (t.what() == Interact.What.PLATE && t.entity() instanceof com.portvalkyrie.m6s.siege.ArmorPackEntity pack) {
                // an armour pack: how many plates it has left; or that it is empty, or that this round's plate is had already
                prompt = pack.plates() <= 0 ? Component.translatable(key + "_empty")
                        : com.portvalkyrie.m6s.siege.ArmorPlates.has(p) ? Component.translatable(key + "_done")
                        : Component.translatable(key, KEY.getTranslatedKeyMessage(), Integer.toString(pack.plates()));
                return;
            }
            prompt = counted ? Component.translatable(key, KEY.getTranslatedKeyMessage(),
                    p.getAbilities().instabuild ? "∞" : Integer.toString(Deploys.reinforcements(p)))
                    : Component.translatable(key, KEY.getTranslatedKeyMessage());
        }
    }

    /** the prompt, fading in and out; over the rappel's when that shows too (they are different keys) */
    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || HoldGauge.visible()) {   // a hold's gauge has the spot
            return;
        }
        alpha = FADE.step(alpha, showing);
        if (alpha > 0.02f && prompt != null) {
            HoldGauge.box(g, mc.font, prompt, w, h - (RappelClient.prompting() ? 16 : 0), alpha, 0, 0xE0B040);
        }
    }
}
