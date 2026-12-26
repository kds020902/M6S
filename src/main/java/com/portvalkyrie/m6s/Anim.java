package com.portvalkyrie.m6s;

/** The small timing curves every M6S motion shares (inputs outside 0..1 are clamped). */
public final class Anim {
    private Anim() {
    }

    public static float clamp01(float x) {
        return Math.max(0, Math.min(1, x));
    }

    /** a fast start and a soft stop */
    public static float easeOut(float x) {
        x = clamp01(x);
        return 1 - (1 - x) * (1 - x);
    }

    /** soft at both ends (smoothstep) */
    public static float easeInOut(float x) {
        x = clamp01(x);
        return x * x * (3 - 2 * x);
    }

    /** 0..1 of t between a and b */
    public static float phase(float t, float a, float b) {
        return clamp01((t - a) / (b - a));
    }

    /** a push at tick `at`, gone 3 ticks later (half a sine) */
    public static float kick(float t, float at) {
        float u = (t - at) / 3;
        return u < 0 || u > 1 ? 0 : (float) Math.sin(u * Math.PI);
    }
}
