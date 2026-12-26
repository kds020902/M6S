package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.net.DroneMessages;
import com.portvalkyrie.m6s.net.M6SNet;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * The scan key (X by default, the player's to rebind): held on a drone or on a security camera it scans (match/Scan:
 * 1 s on the shared gauge, then the enemies and the objective in the picture are marked). Read as held; the server is
 * told when it goes down and when it comes up, and only while the view is a drone's or a camera's.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ScanClient {
    public static final KeyMapping KEY = new KeyMapping("key.m6s.scan", SiegeKeyContext.SIEGE, InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_X, "key.categories.m6s");
    private static boolean was;

    private ScanClient() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null) {
            return;
        }
        boolean down = (DroneClient.active() || CctvClient.active()) && KEY.isDown() && mc.screen == null;
        if (down != was) {
            M6SNet.sendToServer(new DroneMessages.Action(down ? DroneMessages.Action.SCAN : DroneMessages.Action.SCAN_OFF));
        }
        was = down;
    }
}
