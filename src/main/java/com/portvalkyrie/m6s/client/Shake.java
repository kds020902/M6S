package com.portvalkyrie.m6s.client;

import com.portvalkyrie.m6s.M6S;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** A short camera shake from a breach charge going off nearby (ShakeMessage): a jolt that dies away in 0.4 s. */
@Mod.EventBusSubscriber(modid = M6S.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class Shake {
    private static final int TICKS = 8;
    private static float strength;
    private static long start = Long.MIN_VALUE;

    private Shake() {
    }

    public static void start(float s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        strength = Math.max(0.15f, Math.min(1, s));
        start = mc.level.getGameTime();
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float age = (float) (mc.level.getGameTime() - start + event.getPartialTick());
        if (age < 0 || age > TICKS) {
            return;
        }
        float fade = strength * (1 - age / TICKS);
        event.setPitch(event.getPitch() + 3.5f * fade * (float) Math.sin(age * 2.9));
        event.setYaw(event.getYaw() + 2.0f * fade * (float) Math.sin(age * 3.7 + 1));
        event.setRoll(event.getRoll() + 2.5f * fade * (float) Math.sin(age * 4.3 + 2));
    }
}
