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
        return elapsedMs >= SLOW_AFTER_MS;
    }

    /** Elapsed time between two clock readings (use SystemClock.uptimeMillis()), never negative. */
    public static long elapsed(long startedAtMs, long nowMs) {
        return nowMs > startedAtMs ? nowMs - startedAtMs : 0L;
    }

    /** Delay to post a single "turn slow" callback for; 0 when already slow. */
    public static long msUntilSlow(long elapsedMs) {
        if (elapsedMs < 0) return SLOW_AFTER_MS;
        return elapsedMs >= SLOW_AFTER_MS ? 0L : SLOW_AFTER_MS - elapsedMs;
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
