package com.portvalkyrie.m6s.match;

import com.portvalkyrie.m6s.siege.HostageEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The objective structures a scan picks out besides enemies (match/Scan): what the round is about. Only the hostage
 * for now; a bomb site goes in with one {@link #register} (an entity, or a spot with no entity). An attackers' drone
 * that scans one keeps its mark on the attackers' screens until the round ends (Pings.keep).
 */
public final class Objectives {
    /** one objective: its entity if it is one (the mark follows it), where the mark goes, and a name for it */
    public record Target(@Nullable Entity entity, Vec3 at, String kind) {
    }

    /** adds the objectives of its kind within `range` of `from` */
    @FunctionalInterface
    public interface Source {
        void collect(ServerLevel level, Vec3 from, double range, List<Target> out);
    }

    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();

    static {
        register((level, from, range, out) -> {
            for (HostageEntity h : level.getEntitiesOfClass(HostageEntity.class, new AABB(from, from).inflate(range), Entity::isAlive)) {
                out.add(new Target(h, h.position().add(0, h.getBbHeight(), 0), "hostage"));
            }
        });
    }

    private Objectives() {
    }

    public static void register(Source source) {
        SOURCES.add(source);
    }

    public static List<Target> near(ServerLevel level, Vec3 from, double range) {
        List<Target> out = new ArrayList<>();
        for (Source s : SOURCES) {
            s.collect(level, from, range, out);
        }
        return out;
    }
}
