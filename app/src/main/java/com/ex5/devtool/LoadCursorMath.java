package com.ex5.devtool;

/**
 * Android-free logic for {@link LoadCursor} (mock 10): caret blink, live-dot pulse, line fade-in and the
 * shared clock period. Mock: design/ui/v4/loading/loading-gallery.html card 10.
 */
public final class LoadCursorMath {
    /** Mock: .caret blink 1 s steps(1): visible for the first half. */
    public static final long BLINK_PERIOD_MS = 1000;
    /** Mock: .live i pulse 1.4 s ease-in-out, opacity .35 -> 1 -> .35. */
    public static final long PULSE_PERIOD_MS = 1400;
    /** Mock: .term .l opacity transition .2s (CSS default timing "ease"). */
    public static final long FADE_MS = 200;
    /** One animator drives both loops: 7 s is the least common multiple of 1 s and 1.4 s, so the loop is seamless. */
    public static final long CLOCK_PERIOD_MS = 7000;
    public static final float PULSE_MIN = 0.35f;

    private LoadCursorMath() {}

    public static boolean caretVisible(long tMs) {
        return Math.floorMod(tMs, BLINK_PERIOD_MS) < BLINK_PERIOD_MS / 2;
    }

    /** Live dot opacity: .35 at 0 % and 100 %, 1 at 50 %, each half eased with CSS ease-in-out. */
    public static float pulseAlpha(long tMs) {
        float p = Math.floorMod(tMs, PULSE_PERIOD_MS) / (float) PULSE_PERIOD_MS;
        float seg = p < 0.5f ? p * 2f : (p - 0.5f) * 2f;
        float e = cubicBezier(0.42f, 0f, 0.58f, 1f, seg);
        float k = p < 0.5f ? e : 1f - e;
        return PULSE_MIN + (1f - PULSE_MIN) * k;
    }

    /** Opacity of a line {@code ageMs} after it was added (CSS "ease" over 200 ms). Negative age is 0. */
    public static float lineAlpha(long ageMs) {
        if (ageMs <= 0) return 0f;
        if (ageMs >= FADE_MS) return 1f;
        return cubicBezier(0.25f, 0.1f, 0.25f, 1f, ageMs / (float) FADE_MS);
    }

    /** Clock time in ms for an animator fraction of the shared 7 s loop. */
    public static long clockMs(float fraction) {
        float f = fraction - (float) Math.floor(fraction);
        return (long) (f * CLOCK_PERIOD_MS);
    }

    /** Index of the first line to keep so that at most {@code max} lines show (max <= 0 keeps all). */
    public static int firstKept(int lineCount, int max) {
        if (max <= 0 || lineCount <= max) return 0;
        return lineCount - max;
    }

    /** CSS cubic-bezier(x1,y1,x2,y2) evaluated at progress x in 0..1 (clamped). */
    public static float cubicBezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        // Solve bx(t) = x by bisection (monotonic for 0 <= x1,x2 <= 1), then return by(t).
        float lo = 0f, hi = 1f, t = x;
        for (int i = 0; i < 40; i++) {
            t = (lo + hi) / 2f;
            float bx = bez(x1, x2, t);
            if (Math.abs(bx - x) < 1e-6f) break;
            if (bx < x) lo = t; else hi = t;
        }
        return bez(y1, y2, t);
    }

    private static float bez(float p1, float p2, float t) {
        float u = 1f - t;
        return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t;
    }

    /** Accessibility sentence: the last line plus the live label, e.g. "waiting for the first signal. Live, nothing yet". */
    public static String describe(String lastLine, String liveText, boolean showLive) {
        String a = lastLine == null ? "" : lastLine.replaceFirst("^>\\s*", "").trim();
        String b = showLive && liveText != null ? liveText.replaceAll("\\s*\u00b7\\s*", ", ").trim() : "";
        if (a.isEmpty() && b.isEmpty()) return "Loading";
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + ". " + b;
    }
}
