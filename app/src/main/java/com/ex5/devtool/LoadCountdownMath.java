package com.ex5.devtool;

/** Android-free math and text behind {@link LoadCountdown} (design/ui/v4/loading/loading-gallery.html, mock 9). */
public final class LoadCountdownMath {
    private LoadCountdownMath() { }

    /** Elapsed time as m:ss (whole seconds, rounded down; minutes keep counting past 59). Negative counts as 0. */
    public static String format(long ms) {
        long s = Math.max(0L, ms) / 1000L;
        long sec = s % 60L;
        return (s / 60L) + ":" + (sec < 10 ? "0" : "") + sec;
    }

    /** Share of the limit that has passed, 0..1. No limit (0 or less) gives 0: the ring stays empty. */
    public static float fraction(long elapsedMs, long limitMs) {
        if (limitMs <= 0) return 0f;
        float f = Math.max(0L, elapsedMs) / (float) limitMs;
        return f > 1f ? 1f : f;
    }

    /** Ring arc length in degrees, clockwise from 12 o'clock. */
    public static float sweepDegrees(long elapsedMs, long limitMs) {
        return fraction(elapsedMs, limitMs) * 360f;
    }

    public static boolean overLimit(long elapsedMs, long limitMs) {
        return limitMs > 0 && elapsedMs >= limitMs;
    }

    /**
     * Redraw key: changes when the shown second changes or the ring moves by a visible step (a quarter degree),
     * so the view does not redraw frames that would look the same.
     */
    public static long frameKey(long elapsedMs, long limitMs) {
        long sec = Math.max(0L, elapsedMs) / 1000L;
        long step = (long) (sweepDegrees(elapsedMs, limitMs) * 4f);
        return sec * 2000L + step;
    }

    /** Accessibility text, e.g. "Elapsed 0:23 of up to 1:30". */
    public static String describe(long elapsedMs, long limitMs) {
        String e = "Elapsed " + format(elapsedMs);
        return limitMs > 0 ? e + " of up to " + format(limitMs) : e;
    }
}
