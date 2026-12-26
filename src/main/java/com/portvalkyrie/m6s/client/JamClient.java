package com.portvalkyrie.m6s.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import com.portvalkyrie.m6s.siege.JammerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The signal disruptor on the client. A drone camera in an enemy jammer's field (DroneEntity.jammed, the server's)
 * shows heavy static and the notice, whoever looks through it: its driver, or a dead teammate spectating it. A
 * security camera that has just broken or is switched off (CctvClient.still) shows the same static with its own notice.
 * Two loops, both cut from the user's clips (tools/make_siege_sounds.py), each its own instance:
 * <ul>
 *   <li>the jammer itself: every jammer near the listener hums from where it stands (this class, one instance per
 *   jammer, started once and moved with it; it ends when the jammer goes or the listener is out of earshot);</li>
 *   <li>the jammed screen ({@link JammedScreen}): heard only by the client whose camera is a jammed drone, from nowhere
 *   in the world; it ends the tick that camera is anything else, and a switch to another jammed drone starts anew.</li>
 * </ul>
 * Neither is restarted by a state packet: each is started where there is none for its jammer or drone, and only there.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class JamClient extends AbstractTickableSoundInstance {
    private static final ResourceLocation STATIC = new ResourceLocation(M6S.MODID, "textures/gui/static.png");
    private static final int STATIC_SIZE = 64;
    private static final double START = 10, END = 14;
    private static final Map<Integer, JamClient> HUMMING = new HashMap<>();

    private final JammerEntity jammer;

    private JamClient(JammerEntity jammer) {
        super(M6S.JAMMER_HUM.get(), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.jammer = jammer;
        looping = true;
        delay = 0;
        volume = 0.35f;
        pitch = 1f;      // the clip as recorded (the beacon placeholder was pitched up to 1.6)
        x = jammer.getX();
        y = jammer.getY();
        z = jammer.getZ();
    }

    @Override
    public void tick() {
        Entity listener = Minecraft.getInstance().getCameraEntity();
        if (jammer.isRemoved() || listener == null || listener.distanceToSqr(jammer) > END * END) {
            stop();
            return;
        }
        x = jammer.getX();
        y = jammer.getY();
        z = jammer.getZ();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            HUMMING.clear();
            screen = null;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        JammedScreen.update(mc);       // every tick: the screen's noise starts and ends with the picture
        if (mc.level.getGameTime() % 5 != 0) {
            return;
        }
        HUMMING.values().removeIf(AbstractTickableSoundInstance::isStopped);
        Entity listener = mc.getCameraEntity();
        if (listener == null) {
            return;
        }
        for (JammerEntity j : ClientEntities.JAMMERS) {
            if (!j.isRemoved() && !HUMMING.containsKey(j.getId()) && listener.distanceToSqr(j) < START * START) {
                JamClient s = new JamClient(j);
                HUMMING.put(j.getId(), s);
                mc.getSoundManager().play(s);
            }
        }
    }

    /** the jammed screen's loop now playing, and whose camera it is for */
    private static JammedScreen screen;

    /**
     * What a jammed drone's screen sounds like: not in the world (no position, no falloff), on this client only and
     * only while its camera is that jammed drone. At the user's volume for its category like every other sound.
     */
    private static final class JammedScreen extends AbstractTickableSoundInstance {
        /** in place of a drone's id: the static is a security camera's (one instance for as long as it lasts) */
        private static final int CCTV = Integer.MIN_VALUE;
        private final int drone;

        private JammedScreen(int drone) {
            super(M6S.DRONE_JAMMED.get(), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            this.drone = drone;
            looping = true;
            delay = 0;
            volume = 0.5f;
            pitch = 1f;
            relative = true;
            attenuation = Attenuation.NONE;
        }

        @Override
        public void tick() {
            if (drone == CCTV) {
                if (CctvClient.still() == 0) {
                    stop();
                }
                return;
            }
            Entity cam = Minecraft.getInstance().getCameraEntity();
            if (!(cam instanceof DroneEntity d) || d.getId() != drone || !d.jammed() || d.isRemoved()) {
                stop();
            }
        }

        /** one instance while the camera is a jammed drone; none otherwise; a new one for another drone */
        static void update(Minecraft mc) {
            Entity cam = mc.getCameraEntity();
            int now = cam instanceof DroneEntity d && d.jammed() && !d.isRemoved() ? d.getId() : CctvClient.still() != 0 ? CCTV : -1;
            if (screen != null && (screen.isStopped() || screen.drone != now)) {
                mc.getSoundManager().stop(screen);
                screen = null;
            }
            if (screen == null && now != -1) {
                screen = new JammedScreen(now);
                mc.getSoundManager().play(screen);
            }
        }
    }

    /** every loop of ours stopped and forgotten: the world unloaded (a dimension change too), logged out */
    private static void clear() {
        Minecraft mc = Minecraft.getInstance();
        for (JamClient s : HUMMING.values()) {
            mc.getSoundManager().stop(s);
        }
        HUMMING.clear();
        if (screen != null) {
            mc.getSoundManager().stop(screen);
            screen = null;
        }
    }

    @SubscribeEvent
    public static void onUnload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    /** the camera is a jammed drone's */
    public static boolean jammedView() {
        return Minecraft.getInstance().getCameraEntity() instanceof DroneEntity d && d.jammed();
    }

    /**
     * No signal: the picture all but gone under a dark wash and noise (one tiled texture, shifted every frame), a few
     * tearing lines, and the notice blinking in the middle. Drawn under the drone's frame and the spectator's strip.
     */
    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        int cctv = CctvClient.still();
        if (!jammedView() && cctv == 0) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        g.fill(0, 0, w, h, 0xC0101214);
        RenderSystem.enableBlend();
        g.setColor(1f, 1f, 1f, 0.8f);
        g.blit(STATIC, 0, 0, 0, r.nextInt(STATIC_SIZE), r.nextInt(STATIC_SIZE), w, h, STATIC_SIZE, STATIC_SIZE);   // the texture repeats
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
        for (int i = 0; i < 4; i++) {
            int y = r.nextInt(Math.max(1, h)), t = 1 + r.nextInt(3);
            g.fill(0, y, w, y + t, 0x60E0E8F0);
        }
        if (mc.level != null && (mc.level.getGameTime() / 8) % 2 == 0) {
            Component text = Component.translatable(cctv == com.portvalkyrie.m6s.cctv.Cctv.BROKEN ? "hud.m6s.cctv.lost"
                    : cctv != 0 ? "hud.m6s.cctv.disabled" : "hud.m6s.drone.jammed");
            int tw = mc.font.width(text);
            g.fill(w / 2 - tw / 2 - 6, h / 2 - 22, w / 2 + tw / 2 + 6, h / 2 - 8, 0xB0000000);
            g.drawString(mc.font, text, (w - tw) / 2, h / 2 - 19, 0xFFFF5040, true);
        }
    }
}
