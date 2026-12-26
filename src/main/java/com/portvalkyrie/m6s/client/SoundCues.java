package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.siege.Cues;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The pieces of a deploy's or an install's sound (siege/Cues), played on this client as one bundle per player and
 * attempt: each piece at its tick, from where the thing goes up, and every piece's handle kept with the bundle.
 * <ul>
 *   <li>cancelled: that bundle's playing pieces stop and its later ones never start; no other bundle is touched, not
 *   another player's and not the same player's next attempt (the cancel names the attempt);</li>
 *   <li>done: nothing is cut (the last piece, the lock or the knock, rings out), the bundle just closes;</li>
 *   <li>the player out of sight, the world unloaded, logged out: stopped and dropped.</li>
 * </ul>
 * Nothing here stops a sound by its id, and nothing plays a piece twice.
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class SoundCues {
    private static final class Bundle {
        final int entity, attempt;
        final Cues set;
        final long start;
        final double x, y, z;
        final List<SoundInstance> playing = new ArrayList<>();
        int next;          // the first piece not played yet
        boolean closed;    // done: no more pieces are due, the handles go once they have rung out

        Bundle(int entity, int attempt, Cues set, long start, double x, double y, double z) {
            this.entity = entity;
            this.attempt = attempt;
            this.set = set;
            this.start = start;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    /**
     * A piece of a set that moves with its player (Cues.follows: a marked Ash launcher's reload): it sounds from their
     * chest as they go, and ends with them. Stopped like any other piece (its bundle's cancel); never a loop.
     */
    private static final class Carried extends AbstractTickableSoundInstance {
        private final Entity entity;

        Carried(Entity entity, SoundEvent sound, float volume) {
            super(sound, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.entity = entity;
            this.looping = false;
            this.delay = 0;
            this.volume = volume;
            place();
        }

        private void place() {
            x = entity.getX();
            y = entity.getY() + entity.getEyeHeight() * 0.8;
            z = entity.getZ();
        }

        @Override
        public void tick() {
            if (entity.isRemoved()) {
                stop();
                return;
            }
            place();
        }
    }

    /** a piece due more than this many ticks ago is skipped (the client hung): never a burst of late pieces */
    private static final int LATE = 3;
    /** ticks a closed bundle's handles are kept (longer than any piece) */
    private static final int RING = 60;
    private static final Map<Long, Bundle> BUNDLES = new LinkedHashMap<>();

    private SoundCues() {
    }

    private static long key(int entity, int attempt) {
        return ((long) entity << 32) | (attempt & 0xFFFFFFFFL);
    }

    /** `entity` began attempt `attempt` of `set`, at x y z. An older bundle of theirs still open gets no more pieces. */
    public static void start(int entity, int attempt, Cues set, double x, double y, double z) {
        Minecraft mc = Minecraft.getInstance();
        if (set.cues.length == 0) {      // a control cue with no sound (Cues.MIRROR_EJECT): nothing to ring, nothing to close
            return;
        }
        if (mc.level == null || BUNDLES.containsKey(key(entity, attempt))) {   // the same start twice: once
            return;
        }
        for (Bundle b : BUNDLES.values()) {
            if (b.entity == entity) {
                b.closed = true;
                b.next = b.set.cues.length;
            }
        }
        BUNDLES.put(key(entity, attempt), new Bundle(entity, attempt, set, mc.level.getGameTime(), x, y, z));
    }

    /** That attempt was cancelled: its pieces stop now, the rest never play. */
    public static void cancel(int entity, int attempt) {
        Bundle b = BUNDLES.remove(key(entity, attempt));
        if (b != null) {
            silence(b);
        }
    }

    /** That attempt went through: nothing is cut. */
    public static void done(int entity, int attempt) {
        Bundle b = BUNDLES.get(key(entity, attempt));
        if (b != null) {
            b.closed = true;
        }
    }

    private static void silence(Bundle b) {
        Minecraft mc = Minecraft.getInstance();
        for (SoundInstance s : b.playing) {
            mc.getSoundManager().stop(s);
        }
        b.playing.clear();
    }

    private static void clear() {
        BUNDLES.values().forEach(SoundCues::silence);
        BUNDLES.clear();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            BUNDLES.clear();     // the sound engine has stopped everything with the world
            return;
        }
        if (mc.isPaused() || BUNDLES.isEmpty()) {
            return;
        }
        long now = mc.level.getGameTime();
        for (Iterator<Bundle> it = BUNDLES.values().iterator(); it.hasNext(); ) {
            Bundle b = it.next();
            long age = now - b.start;
            Cues.Cue[] cues = b.set.cues;
            if (!b.closed && mc.level.getEntity(b.entity) == null) {   // out of sight mid-way: its stop will never come
                silence(b);
                it.remove();
                continue;
            }
            while (b.next < cues.length && cues[b.next].tick() <= age) {
                Cues.Cue c = cues[b.next++];
                if (age - c.tick() > LATE) {
                    continue;
                }
                Entity who = b.set.follows() ? mc.level.getEntity(b.entity) : null;
                SoundInstance s = who != null ? new Carried(who, c.sound().get(), c.volume())
                        : new SimpleSoundInstance(c.sound().get(), SoundSource.PLAYERS, c.volume(), 1f,
                        SoundInstance.createUnseededRandom(), b.x, b.y, b.z);
                b.playing.add(s);
                mc.getSoundManager().play(s);
            }
            // a closed bundle keeps its handles until the last piece has rung out; one whose stop never came, a while longer
            if (cues.length == 0) {          // never kept (start skips them), but never read past an empty list either
                it.remove();
                continue;
            }
            int last = cues[cues.length - 1].tick();
            if (b.next >= cues.length && age > last + (b.closed ? RING : 4 * RING)) {
                it.remove();
            }
        }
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
    }
}
