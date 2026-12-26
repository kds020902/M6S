package com.portvalkyrie.m6s.client;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The one place that changes the local player's camera type for an action (the drone's first person; a hatch
 * reinforcement held it for its third person until 2026-11-15, and no deploy takes it any more). Each used to save and restore the camera on its own, so two of them overlapping left the
 * player in whichever view the second one happened to save. Here the camera the player had is remembered once, when
 * the first holder takes it; while several hold, the latest one's view shows; when the last one lets go the player's
 * own camera comes back, unless they switched it themselves in the meantime.
 */
final class CameraHold {
    /** who holds the camera and the view each wants, in the order they took it */
    private static final Map<String, CameraType> HOLDS = new LinkedHashMap<>();
    /** the player's own camera, from before the first holder; the view we set last */
    private static CameraType original, forced;

    private CameraHold() {
    }

    static boolean holds(String who) {
        return HOLDS.containsKey(who);
    }

    static void take(String who, CameraType want) {
        Minecraft mc = Minecraft.getInstance();
        if (HOLDS.isEmpty()) {
            original = mc.options.getCameraType();
        }
        HOLDS.remove(who);
        HOLDS.put(who, want);
        set(mc, want);
    }

    static void release(String who) {
        if (HOLDS.remove(who) == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!HOLDS.isEmpty()) {            // someone else still has it: their view goes on
            CameraType last = null;
            for (CameraType t : HOLDS.values()) {
                last = t;
            }
            set(mc, last);
            return;
        }
        if (original != null && mc.options.getCameraType() == forced) {
            set(mc, original);
        }
        original = forced = null;
    }

    private static void set(Minecraft mc, CameraType type) {
        forced = type;
        CameraType before = mc.options.getCameraType();
        if (before == type) {
            return;
        }
        mc.options.setCameraType(type);
        if (before.isFirstPerson() != type.isFirstPerson()) {
            mc.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? mc.getCameraEntity() : null);
        }
        mc.levelRenderer.needsUpdate();
    }
}
