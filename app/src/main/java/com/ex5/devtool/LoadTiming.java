package com.ex5.devtool;

/**
 * The 8 second rule for every loader (pure, no Android).
 *
 * After {@link #SLOW_AFTER_MS} the page swaps its sentence for a "still working" one and may show one action.
 * Retry is only offered for read-only loads: a state-changing send (move app, start Remote, copy, format)
 * is never sent twice, the page only says it is checking the result.
 */
public final class LoadTiming {
    /** A load counts as slow once this much time has passed since it started. */
    public static final long SLOW_AFTER_MS = 8000L;

    private LoadTiming() {}

    /** True once the load has run for at least 8 s. A negative elapsed time (clock stepped back) is never slow. */
    public static boolean isSlow(long elapsedMs) {
        return isSlow(elapsedMs, SLOW_AFTER_MS);
    }

    /**
     * When a load counts as slow. A job that shows a visible countdown with its own limit (a USB move) already shows
     * that it is alive, so its "still working" text waits for that limit; every other load uses 8 s.
     * @param visibleLimitMs the limit the visible countdown runs to; 0 or less when no countdown is shown
     */
    public static long slowAfterMs(long visibleLimitMs) {
        return visibleLimitMs > 0 ? visibleLimitMs : SLOW_AFTER_MS;
    }

    /** True once the load has run for at least {@code slowAfterMs} (see {@link #slowAfterMs}). */
    public static boolean isSlow(long elapsedMs, long slowAfterMs) {
        return elapsedMs >= slowAfterMs;
    }

    /** Elapsed time between two clock readings (use SystemClock.uptimeMillis()), never negative. */
    public static long elapsed(long startedAtMs, long nowMs) {
        return nowMs > startedAtMs ? nowMs - startedAtMs : 0L;
    }

    /** Delay to post a single "turn slow" callback for; 0 when already slow. */
    public static long msUntilSlow(long elapsedMs) {
        return msUntilSlow(elapsedMs, SLOW_AFTER_MS);
    }

    /** Delay to post the single "turn slow" callback for, against a threshold from {@link #slowAfterMs}. */
    public static long msUntilSlow(long elapsedMs, long slowAfterMs) {
        if (elapsedMs < 0) return slowAfterMs;
        return elapsedMs >= slowAfterMs ? 0L : slowAfterMs - elapsedMs;
    }

    /** Whether the send may ever be retried: read-only loads yes, state-changing sends never. */
    public static boolean mayRetry(boolean changesState) {
        return !changesState;
    }

    /** Whether the Retry action should be visible now: only for a slow read-only load. */
    public static boolean showRetry(long elapsedMs, boolean changesState) {
        return mayRetry(changesState) && isSlow(elapsedMs);
    }
}
