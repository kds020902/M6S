package com.portvalkyrie.m6s.siege;

import com.portvalkyrie.m6s.net.GaugeMessage;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * One hold-and-cancel action of a player, on the server (the authority; each client still predicts its own as before):
 * a barricade or reinforcement going up, a shield picked up, the hostage carried or revived, a gadget held on.
 * Its owner keeps it and ticks it from where that action always ticked, so every timing stays as it was:
 * <ul>
 *   <li>{@link #tick}, counted here: the check (what fails ends it: cancelled, or dropped quietly), then a tick more,
 *   its timed bits, and done once it has run its ticks;</li>
 *   <li>{@link #step}, timed by someone else (vanilla item use): the check and the timed bits at that tick.</li>
 * </ul>
 * A hold only the server can time opens the shared gauge with it (GaugeMessage); the owner closes it where it always
 * did ({@link #closeGauge}). The use key's repeat is a poke ({@link #poke}): a gap in it is a let-go.
 */
public final class HoldJob<T> {
    public enum End { CANCELLED, DROPPED }

    /** how it ends now, or null to go on */
    @FunctionalInterface
    public interface Check<T> {
        @Nullable End test(HoldJob<T> job);
    }

    public final ServerPlayer player;
    /** what it works on (the plan, the shield, carry or revive, the face held on) */
    public final T target;
    public final int ticks;
    /** game time it began */
    public final long start;
    @Nullable
    private final String gauge;
    private long poked;
    private int done;
    private boolean over;
    private Check<T> check = j -> null;
    private IntConsumer at = d -> {
    };
    private Runnable onDone = () -> {
    };
    private Consumer<End> onEnd = e -> {
    };

    private HoldJob(ServerPlayer player, T target, int ticks, @Nullable String gauge) {
        this.player = player;
        this.target = target;
        this.ticks = ticks;
        this.gauge = gauge;
        this.start = player.level().getGameTime();
        this.poked = start;
        if (gauge != null) {
            GaugeMessage.start(player, gauge, ticks);
        }
    }

    /** a hold the client times itself (the gauge reads its own state) */
    public static <T> HoldJob<T> of(ServerPlayer player, T target, int ticks) {
        return new HoldJob<>(player, target, ticks, null);
    }

    /** a hold only the server times: the shared gauge opens with it (hud.m6s.gauge.&lt;key&gt;) */
    public static <T> HoldJob<T> gauged(ServerPlayer player, T target, int ticks, String key) {
        return new HoldJob<>(player, target, ticks, key);
    }

    public HoldJob<T> check(Check<T> c) {
        check = c;
        return this;
    }

    /** what happens at a given tick of it (sounds) */
    public HoldJob<T> at(IntConsumer a) {
        at = a;
        return this;
    }

    /** what it does when it has run its ticks */
    public HoldJob<T> done(Runnable r) {
        onDone = r;
        return this;
    }

    /** what letting go does (the check failed, or the owner stopped it) */
    public HoldJob<T> ended(Consumer<End> e) {
        onEnd = e;
        return this;
    }

    public void poke() {
        poked = player.level().getGameTime();
    }

    public long sincePoke() {
        return player.level().getGameTime() - poked;
    }

    /** ticks held so far */
    public int done() {
        return done;
    }

    public boolean over() {
        return over;
    }

    /** one tick held, counted here */
    public void tick() {
        if (over) {
            return;
        }
        End e = check.test(this);
        if (e != null) {
            stop(e);
            return;
        }
        done++;
        at.accept(done);
        if (done >= ticks) {
            over = true;
            onDone.run();
        }
    }

    /** one tick held, `done` of it timed by someone else */
    public void step(int done) {
        if (over) {
            return;
        }
        this.done = done;
        End e = check.test(this);
        if (e != null) {
            stop(e);
            return;
        }
        at.accept(done);
    }

    public void stop(End e) {
        if (!over) {
            over = true;
            onEnd.accept(e);
        }
    }

    /** the shared gauge closes: full, or the red flash when cancelled (to the player as they are now, if still on) */
    public void closeGauge(boolean cancelled) {
        ServerPlayer now = player.server.getPlayerList().getPlayer(player.getUUID());
        if (gauge != null && now != null) {
            GaugeMessage.stop(now, cancelled);
        }
    }
}
