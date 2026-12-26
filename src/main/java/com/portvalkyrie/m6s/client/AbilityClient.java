package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.AdrenalSurge;
import com.portvalkyrie.m6s.siege.AdrenalSurgeItem;
import com.portvalkyrie.m6s.siege.AshRounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Finka's Adrenal Surge and Ash's rounds on this client (the server decides everything: siege/AdrenalSurge,
 * siege/AshRounds; AbilityMessages tells this):
 * <ul>
 *   <li>the surge's sound on each player who has it, seen from here: the set's Loop_Intro once from where the server
 *   says it began, then Loop_Main looped on them until it ends (the set's Stop is that stop), one of each per player,
 *   never started twice; stopped too when they are gone, at a change of world and at logging out;</li>
 *   <li>the HUD: this player's own time left under a surge; their uses left and wait while they hold the item or wait;
 *   a short flash when their press is accepted (the only feedback: the supplied data has no device to press, so there
 *   is no hand motion); with a marked Ash launcher in hand, its shots left or that it is the attackers'.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class AbilityClient {
    /** the Intro clip's length (5.25 s): Loop_Main follows it then at the latest */
    private static final int INTRO_TICKS = 105;
    private static final int FLASH = 30;

    /** a sound on `entity`, moving with it */
    private static final class Follow extends AbstractTickableSoundInstance {
        private final Entity entity;

        Follow(Entity entity, SoundEvent sound, boolean loop) {
            super(sound, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.entity = entity;
            this.looping = loop;
            this.delay = 0;
            x = entity.getX();
            y = entity.getY();
            z = entity.getZ();
        }

        @Override
        public void tick() {
            if (entity.isRemoved()) {
                stop();
                return;
            }
            x = entity.getX();
            y = entity.getY();
            z = entity.getZ();
        }

        void end() {
            stop();
        }
    }

    /** one player under a surge, seen from here */
    private static final class On {
        final Entity entity;
        int left;
        int age;
        Follow intro, main;

        On(Entity entity, int left) {
            this.entity = entity;
            this.left = left;
        }
    }

    private static final Map<Integer, On> ON = new HashMap<>();
    /** this player's own wait (ticks) and their press's flash */
    private static int wait;
    private static int flashLeft;
    private static int flashCount;

    private AbilityClient() {
    }

    /** AbilityMessages.Surge */
    public static void surge(int entity, int ticks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        On on = ON.get(entity);
        if (ticks <= 0) {
            if (on != null) {
                stop(on);
                ON.remove(entity);
            }
            return;
        }
        if (on != null) {
            on.left = ticks;                      // a second surge on them: the time again, the sound goes on as it is
            return;
        }
        Entity e = mc.level.getEntity(entity);
        if (e == null) {
            return;
        }
        on = new On(e, ticks);
        on.intro = new Follow(e, M6S.S17_ADRENAL_LOOP_INTRO.get(), false);
        mc.getSoundManager().play(on.intro);
        ON.put(entity, on);
    }

    /** AbilityMessages.Status (the numbers themselves are in AdrenalSurge / AshRounds) */
    public static void status(int surgeWait, int flash) {
        wait = surgeWait;
        if (flash >= 0) {
            flashLeft = FLASH;
            flashCount = flash;
        }
    }

    private static void stop(On on) {
        Minecraft mc = Minecraft.getInstance();
        for (Follow f : new Follow[]{on.intro, on.main}) {
            if (f != null) {
                f.end();
                mc.getSoundManager().stop(f);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            ON.clear();                           // the sound engine stopped everything with the world
            wait = flashLeft = 0;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        wait = Math.max(0, wait - 1);
        flashLeft = Math.max(0, flashLeft - 1);
        for (Iterator<On> it = ON.values().iterator(); it.hasNext(); ) {
            On on = it.next();
            on.left--;
            on.age++;
            // the end message is the server's; this is only for one lost on the way (or a player gone out of sight)
            if (on.entity.isRemoved() || on.left < -40) {
                stop(on);
                it.remove();
                continue;
            }
            if (on.main == null && on.left > 0 && (on.age >= INTRO_TICKS || !mc.getSoundManager().isActive(on.intro))) {
                on.main = new Follow(on.entity, M6S.S17_ADRENAL_LOOP_MAIN.get(), true);
                mc.getSoundManager().play(on.main);
            }
        }
    }

    private static void clear() {
        ON.values().forEach(AbilityClient::stop);
        ON.clear();
        wait = flashLeft = 0;
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        AdrenalSurge.clientUses = AdrenalSurge.USES;
        AshRounds.clientAllowed = true;
        AshRounds.clientLeft = -1;
    }

    // ---------------------------------------------------------------- HUD (above the hotbar, under the shared gauge)

    public static void hud(ForgeGui gui, GuiGraphics g, float partial, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        int y = h - 32;
        On self = ON.get(mc.player.getId());
        if (self != null && self.left > 0) {
            HoldGauge.box(g, mc.font, Component.translatable("hud.m6s.surge.on", (self.left + 19) / 20), w, y,
                    1f, Math.min(1f, self.left / (float) AdrenalSurge.DURATION), 0x50C878);
            y -= 16;
        }
        if (flashLeft > 0) {
            HoldGauge.box(g, mc.font, Component.translatable("hud.m6s.surge.given", flashCount), w, y, flashLeft / (float) FLASH, 1f, 0x50C878);
            y -= 16;
        }
        boolean holding = mc.player.getMainHandItem().getItem() instanceof AdrenalSurgeItem || mc.player.getOffhandItem().getItem() instanceof AdrenalSurgeItem;
        if (holding || wait > 0) {
            int uses = AdrenalSurge.clientUses;
            Component u = uses < 0 ? Component.translatable("hud.m6s.surge.free") : Component.translatable("hud.m6s.surge.uses", uses, AdrenalSurge.USES);
            Component t = wait > 0 ? Component.translatable("hud.m6s.surge.wait", u, (wait + 19) / 20) : u;
            HoldGauge.box(g, mc.font, t, w, y, 0.9f, 0, 0xE0B040);
            y -= 16;
        }
        if (AshRounds.marked(mc.player.getMainHandItem())) {
            Component a = !AshRounds.clientAllowed ? Component.translatable("hud.m6s.ash.attackers_only")
                    : AshRounds.clientLeft < 0 ? Component.translatable("hud.m6s.ash.free")
                    : Component.translatable("hud.m6s.ash.left", AshRounds.clientLeft, AshRounds.SHOTS);
            HoldGauge.box(g, mc.font, a, w, y, 0.9f, 0, AshRounds.clientAllowed && AshRounds.clientLeft != 0 ? 0xE0B040 : 0xD04030);
        }
    }
}
