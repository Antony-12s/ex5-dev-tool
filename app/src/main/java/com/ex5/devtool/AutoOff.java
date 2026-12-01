package com.ex5.devtool;

/** Auto-off timer choices and countdown maths for the wireless-ADB session we start. No Android APIs. */
public final class AutoOff {
    /** Minutes; 0 means "never auto-off". The order is the order the button cycles through. */
    public static final int[] CHOICES = {15, 30, 60, 0};
    public static final int DEFAULT_MINUTES = 30;

    private AutoOff() {}

    public static int next(int current) {
        for (int i = 0; i < CHOICES.length; i++) {
            if (CHOICES[i] == current) return CHOICES[(i + 1) % CHOICES.length];
        }
        return DEFAULT_MINUTES;
    }

    public static String label(int minutes) {
        return minutes <= 0 ? "No auto-off" : minutes + " min";
    }

    /** Epoch ms when the session must end; 0 when auto-off is disabled. */
    public static long deadline(long nowMs, int minutes) {
        return minutes <= 0 ? 0 : nowMs + minutes * 60_000L;
    }

    /** Milliseconds left, never negative; 0 also when there is no deadline. */
    public static long remainingMs(long deadlineMs, long nowMs) {
        return deadlineMs <= 0 ? 0 : Math.max(0, deadlineMs - nowMs);
    }

    /** "mm:ss" (minutes may exceed 59). Rounds up so a live countdown never shows 00:00 before it fires. */
    public static String formatRemaining(long ms) {
        long seconds = (Math.max(0, ms) + 999) / 1000;
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    /** A fired alarm only counts when it is not stale: the deadline is set and reached (2 s of clock slack). */
    public static boolean isDue(long deadlineMs, long nowMs) {
        return deadlineMs > 0 && nowMs >= deadlineMs - 2000;
    }
}
