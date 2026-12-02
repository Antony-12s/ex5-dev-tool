package com.ex5.devtool;

/** Android-free math behind the UI motion (design/ui/motion/motion-v1.html). */
public final class Motion {
    private Motion() { }

    /** Share of the sample period that has passed since the last sample, clamped to 0..1 (1 when the period is unusable). */
    public static float glideFraction(long nowMs, long lastSampleMs, long periodMs) {
        if (periodMs <= 0 || lastSampleMs <= 0) return 1f;
        float f = (nowMs - lastSampleMs) / (float) periodMs;
        return f < 0f ? 0f : f > 1f ? 1f : f;
    }

    /** A number cell flashes only when both values are known and moved by at least one visible step. */
    public static boolean shouldFlash(double prev, double next, double minDelta) {
        if (Double.isNaN(prev) || Double.isNaN(next)) return false;
        return Math.abs(next - prev) >= minDelta;
    }

    /** A text cell flashes when it had a value before and now shows a different one. */
    public static boolean shouldFlash(String prev, String next) {
        return prev != null && next != null && !prev.equals(next);
    }

    /** Linear ARGB blend: f = 0 gives a, f = 1 gives b. */
    public static int blend(int a, int b, float f) {
        f = f < 0f ? 0f : f > 1f ? 1f : f;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xff, cb = (b >>> shift) & 0xff;
            out |= Math.round(ca + (cb - ca) * f) << shift;
        }
        return out;
    }
}
