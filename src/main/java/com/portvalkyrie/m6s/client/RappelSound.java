package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.rappel.RappelSeat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The rappel's sounds that follow its motion, played by every client for every rappeller near it (so nothing is sent
 * for them), cut from the user's R6 clip (tools/make_rappel_sounds.py): a boot on the wall at each foot contact
 * (m6s:rappel_step, 5 takes), the sliding loop while a fast drop runs (m6s:rappel_move, faded in and out with it,
 * gone at once off the rope, upside down, on a seat or dead), and the window entry (m6s:rappel_entry, started with the
 * swing so its crash lands as the feet go through; at a barricade that holds only its first 0.5 s, the swing).
 * The hook-on (m6s:rappel_hook) is the server's.
 */
public final class RappelSound {
    private static final Map<Integer, Slide> SLIDES = new HashMap<>();
    private static final Set<Integer> ENTRIES = new HashSet<>();

    private RappelSound() {
    }

    /** a foot on the wall: louder for a bounce's landing than for a slow step */
    static void step(Player p, float loud) {
        p.level().playLocalSound(p.getX(), p.getY() + 0.4, p.getZ(), M6S.RAPPEL_STEP.get(), SoundSource.PLAYERS, 0.9f * loud,
                0.9f + 0.2f * p.getRandom().nextFloat(), false);
    }

    /** each tick, for a rappeller: the fast drop's loop (weight 0..1 of the fast drop now) */
    static void slide(Player p, float fast) {
        Slide s = SLIDES.get(p.getId());
        if ((s == null || s.isStopped()) && fast > 0.25f) {
            s = new Slide(p);
            SLIDES.put(p.getId(), s);
            Minecraft.getInstance().getSoundManager().play(s);
        }
        if (s != null) {
            s.target = fast;
        }
    }

    /** each client tick: the window entries begun since the last (a seat of the crash or the bounce kind) */
    static void tick(Minecraft mc) {
        SLIDES.values().removeIf(AbstractTickableSoundInstance::isStopped);
        Set<Integer> live = new HashSet<>();
        for (Player p : mc.level.players()) {
            if (p.getVehicle() instanceof RappelSeat seat && seat.swing()) {
                live.add(seat.getId());
                if (ENTRIES.add(seat.getId())) {
                    mc.getSoundManager().play(seat.kind() == RappelSeat.CRASH
                            ? new EntityBoundSoundInstance(M6S.RAPPEL_ENTRY.get(), SoundSource.PLAYERS, 1f, 1f, p, p.getRandom().nextLong())
                            : new Cut(M6S.RAPPEL_ENTRY.get(), p, 10));
                }
            }
        }
        ENTRIES.retainAll(live);
    }

    /** the fast drop's loop on one rappeller */
    private static final class Slide extends AbstractTickableSoundInstance {
        private final Player p;
        float target;

        Slide(Player p) {
            super(M6S.RAPPEL_MOVE.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.p = p;
            looping = true;
            delay = 0;
            volume = 0;
            x = p.getX();
            y = p.getY() + 0.8;
            z = p.getZ();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (p.isRemoved() || !p.isAlive() || RappelPose.upright(p) == null || p.getVehicle() instanceof RappelSeat) {
                stop();
                return;
            }
            x = p.getX();
            y = p.getY() + 0.8;
            z = p.getZ();
            volume += (0.85f * Math.min(1, target) - volume) * 0.3f;
            if (target < 0.05f && volume < 0.03f) {
                stop();
            }
        }
    }

    /** a sound on an entity cut off after `ticks`, faded over its last 2 */
    private static final class Cut extends AbstractTickableSoundInstance {
        private final Player p;
        private final int ticks;
        private int age;

        Cut(SoundEvent sound, Player p, int ticks) {
            super(sound, SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
            this.p = p;
            this.ticks = ticks;
            volume = 1;
            x = p.getX();
            y = p.getY();
            z = p.getZ();
        }

        @Override
        public void tick() {
            if (p.isRemoved() || ++age > ticks) {
                stop();
                return;
            }
            x = p.getX();
            y = p.getY();
            z = p.getZ();
            volume = age > ticks - 2 ? 0.5f : 1;
        }
    }
}
