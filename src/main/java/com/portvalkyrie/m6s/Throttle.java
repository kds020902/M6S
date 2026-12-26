package com.portvalkyrie.m6s;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A message that would repeat every tick goes out at most once per `every` ticks for each player (each use its own). */
public final class Throttle {
    private final Map<UUID, Long> last = new HashMap<>();
    private final int every;

    public Throttle(int every) {
        this.every = every;
    }

    /** true (and marked) when the player's last one was `every` ticks ago or more, or never, or the clock went back */
    public boolean ready(Player p) {
        long now = p.level().getGameTime();
        Long l = last.get(p.getUUID());
        if (l != null && now - l < every && now >= l) {
            return false;
        }
        last.put(p.getUUID(), now);
        return true;
    }

    public void forget(Player p) {
        last.remove(p.getUUID());
    }
}
