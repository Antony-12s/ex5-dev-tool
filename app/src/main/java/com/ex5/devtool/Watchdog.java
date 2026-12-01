package com.ex5.devtool;

/** Decision rules for the wireless-ADB watchdog. Pure Java; the alarm, GMW and prefs live in WatchdogReceiver. */
public final class Watchdog {
    /** How often the listener is probed while a watched session is running. */
    public static final long CHECK_INTERVAL_MS = 15_000;
    /** Consecutive failed probes before a revive (about 30 s down), so one blip does not trigger it. */
    public static final int DOWN_CHECKS_BEFORE_REVIVE = 2;
    /** Minimum gap between two revive commands; adbd restarts take a few seconds and must not be spammed. */
    public static final long REVIVE_COOLDOWN_MS = 60_000;

    private Watchdog() {}

    public enum BootAction { NONE, RESUME, EXPIRED }

    /**
     * What to do when the car finishes booting. Only a watched session of an enabled watchdog continues;
     * if its auto-off time passed while the car was off, the session is closed instead of resumed.
     */
    public static BootAction bootAction(boolean enabled, boolean watched, long deadlineMs, long nowMs) {
        if (!enabled || !watched) return BootAction.NONE;
        if (deadlineMs > 0 && nowMs >= deadlineMs) return BootAction.EXPIRED;
        return BootAction.RESUME;
    }

    /** Failed probes in a row: back to 0 as soon as the listener answers. */
    public static int nextDownChecks(int previous, boolean listening) {
        return listening ? 0 : previous + 1;
    }

    /**
     * Revive only a session the owner started, only after the listener stayed down,
     * and not more often than the cooldown.
     */
    public static boolean shouldRevive(boolean sessionWatched, boolean listening, int downChecks, long nowMs, long lastReviveMs) {
        if (!sessionWatched || listening) return false;
        if (downChecks < DOWN_CHECKS_BEFORE_REVIVE) return false;
        return nowMs - lastReviveMs >= REVIVE_COOLDOWN_MS;
    }
}
