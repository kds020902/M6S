package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import com.portvalkyrie.m6s.drone.DroneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * The drone's motor on every drone near the listener, for everyone: the user's selected set (2026-11-16), in place of
 * the synthesised m6s:drone_whirr. Each drone has four loops, begun once when it comes near and stopped once when it is
 * gone or far (never a second set for the same drone):
 * <ul>
 *   <li>GDrone_Engine: in the original a nest of layers blended by a game parameter whose curves are not in the bank
 *   dump. Wired here is its one two-member blend (container 604845196), cross-faded by the drone's speed: SLOW fades
 *   out and FAST in as it goes faster. Which of the two is the slow one was taken from their levels (the louder is
 *   FAST), not heard; the event's other eight clips are stored, not played.</li>
 *   <li>GDrone_Rotate: a layer of two clips, both together while it turns.</li>
 * </ul>
 * Silent at rest, as it was. The clips play at their own pitch (the synthesised one was pitched with the speed).
 * Quiet at range (attenuation 12, sounds.json).
 */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class DroneSound extends AbstractTickableSoundInstance {
    private enum Part { SLOW, FAST, TURN_A, TURN_B }

    /** blocks per tick at which the motor is full; degrees per tick at which the turning is */
    private static final float FULL = 0.2f, TURN_FULL = 8f;
    private static final double START = 24, END = 32;
    private static final Map<Long, DroneSound> PLAYING = new HashMap<>();

    private final DroneEntity drone;
    private final Part part;
    private float speed, turn;

    private DroneSound(DroneEntity drone, Part part) {
        super(event(part), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.drone = drone;
        this.part = part;
        looping = true;
        delay = 0;
        volume = 0;
        pitch = 1f;
        x = drone.getX();
        y = drone.getY();
        z = drone.getZ();
    }

    private static SoundEvent event(Part part) {
        return switch (part) {
            case SLOW -> M6S.S17_DRONE_ENGINE_SLOW.get();
            case FAST -> M6S.S17_DRONE_ENGINE_FAST.get();
            case TURN_A -> M6S.S17_DRONE_TURN_A.get();
            case TURN_B -> M6S.S17_DRONE_TURN_B.get();
        };
    }

    private static long key(DroneEntity drone, Part part) {
        return ((long) drone.getId() << 2) | part.ordinal();
    }

    /** it idles at volume 0 and must still start */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public boolean canPlaySound() {
        return !drone.isSilent();
    }

    @Override
    public void tick() {
        Entity listener = Minecraft.getInstance().getCameraEntity();
        if (drone.isRemoved() || !drone.isAlive() || listener == null || listener.distanceToSqr(drone) > END * END) {
            stop();
            return;
        }
        x = drone.getX();
        y = drone.getY();
        z = drone.getZ();
        double v = Math.hypot(drone.getX() - drone.xo, drone.getZ() - drone.zo);
        speed += (float) (v - speed) * 0.35f;
        turn += (Math.abs(Mth.wrapDegrees(drone.getYRot() - drone.yRotO)) - turn) * 0.35f;
        float f = Math.min(1, speed / FULL), t = Math.min(1, turn / TURN_FULL);
        volume = switch (part) {
            case SLOW -> f < 0.03f ? 0 : Math.min(1, f * 4) * (1 - f);
            case FAST -> f < 0.03f ? 0 : f;
            case TURN_A, TURN_B -> t < 0.05f ? 0 : t;
        };
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (mc.level == null) {
            PLAYING.clear();
            return;
        }
        if (mc.isPaused() || mc.level.getGameTime() % 5 != 0) {
            return;
        }
        PLAYING.values().removeIf(AbstractTickableSoundInstance::isStopped);
        Entity listener = mc.getCameraEntity();
        if (listener == null) {
            return;
        }
        for (DroneEntity d : ClientEntities.DRONES) {
            if (!d.isAlive() || listener.distanceToSqr(d) >= START * START) {
                continue;
            }
            for (Part part : Part.values()) {
                if (!PLAYING.containsKey(key(d, part))) {
                    DroneSound s = new DroneSound(d, part);
                    PLAYING.put(key(d, part), s);
                    mc.getSoundManager().play(s);
                }
            }
        }
    }
}
