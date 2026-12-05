package com.ex5.devtool;

/**
 * Pure phase math and geometry for {@link LoadSpinner} (no Android).
 * Numbers come from design/ui/v4/loading/loading-gallery.html, cards 1 (ring) and 4 (dots).
 */
public final class LoadSpinnerMath {
    /** .ring: spin .9s linear infinite. */
    public static final long RING_PERIOD_MS = 900L;
    /** .dots i: bounce 1.1s ease-in-out infinite. */
    public static final long DOTS_PERIOD_MS = 1100L;
    /** .dots i:nth-child(n): animation-delay .16s per dot. */
    public static final long DOT_DELAY_MS = 160L;
    public static final int DOT_COUNT = 3;
    /** bounce keyframe 0%,80%,100% opacity .35, 40% opacity 1. */
    public static final float DOT_REST_ALPHA = 0.35f;

    /** Arc start in Android degrees (0 = 3 o'clock, clockwise): the CSS top border runs from the 10:30 to the 1:30 diagonal. */
    public static final float RING_ARC_START = -135f;

    private LoadSpinnerMath() {}

    /** Ring rotation in degrees for an animator fraction 0..1 (linear). */
    public static float ringRotation(float fraction) {
        float f = fraction - (float) Math.floor(fraction);
        return 360f * f;
    }

    /** Coloured arc length: top border only (90 deg) while moving; top + right border (180 deg) in reduced motion. */
    public static float ringSweep(boolean reducedMotion) {
        return reducedMotion ? 180f : 90f;
    }

    /** Radius of the stroke centre line for a square of side {@code sizePx} and a stroke of {@code strokePx}. */
    public static float ringRadius(int sizePx, int strokePx) {
        return Math.max(0f, (sizePx - strokePx) / 2f);
    }

    /** Same as {@link #ringRadius(int, int)} for a fractional stroke. */
    public static float ringRadius(float sizePx, float strokePx) {
        return Math.max(0f, (sizePx - strokePx) / 2f);
    }

    /**
     * Stroke for a ring drawn {@code drawnPx} across when it was set up as {@code ringPx} with {@code strokePx}:
     * a smaller drawn ring keeps the same stroke-to-size ratio (never under 1 px); at or above the set size the
     * ring is not enlarged, so the stroke stays as set.
     */
    public static float ringStroke(int drawnPx, int ringPx, int strokePx) {
        if (ringPx <= 0 || drawnPx >= ringPx) return strokePx;
        return Math.max(1f, strokePx * (float) Math.max(0, drawnPx) / ringPx);
    }

    /** CSS ease-in-out, cubic-bezier(.42, 0, .58, 1), for t in 0..1 (clamped). */
    public static float easeInOut(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return (float) cubicBezier(0.42, 0.0, 0.58, 1.0, t);
    }

    /** Solve a CSS cubic-bezier(x1,y1,x2,y2) for input x, return y. */
    static double cubicBezier(double x1, double y1, double x2, double y2, double x) {
        double t = x;
        for (int i = 0; i < 8; i++) { // Newton
            double cx = bez(x1, x2, t) - x;
            double d = bezDeriv(x1, x2, t);
            if (Math.abs(cx) < 1e-7) break;
            if (Math.abs(d) < 1e-6) break;
            t -= cx / d;
        }
        if (t < 0 || t > 1 || Math.abs(bez(x1, x2, t) - x) > 1e-5) { // bisection fallback
            double lo = 0, hi = 1;
            t = x;
            for (int i = 0; i < 40; i++) {
                double v = bez(x1, x2, t);
                if (v < x) lo = t; else hi = t;
                t = (lo + hi) / 2;
            }
        }
        return bez(y1, y2, t);
    }

    private static double bez(double p1, double p2, double t) {
        double u = 1 - t;
        return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
    }

    private static double bezDeriv(double p1, double p2, double t) {
        double u = 1 - t;
        return 3 * u * u * p1 + 6 * u * t * (p2 - p1) + 3 * t * t * (1 - p2);
    }

    /**
     * Bounce amount 0..1 of dot {@code index} at {@code phaseMs} into the shared loop
     * (0 = resting on the line, 1 = top of the hop). Keyframes 0% rest, 40% top, 80% and 100% rest,
     * ease-in-out on each segment, each dot 160 ms behind the one before.
     */
    public static float dotBounce(long phaseMs, int index) {
        long p = phaseMs - index * DOT_DELAY_MS;
        p %= DOTS_PERIOD_MS;
        if (p < 0) p += DOTS_PERIOD_MS;
        float t = p / (float) DOTS_PERIOD_MS;
        if (t < 0.4f) return easeInOut(t / 0.4f);
        if (t < 0.8f) return 1f - easeInOut((t - 0.4f) / 0.4f);
        return 0f;
    }

    /** Dot opacity for a bounce amount: .35 at rest, 1 at the top. */
    public static float dotAlpha(float bounce) {
        float b = Math.max(0f, Math.min(1f, bounce));
        return DOT_REST_ALPHA + (1f - DOT_REST_ALPHA) * b;
    }

    /** Width of the dot row: three dots and two gaps. */
    public static int dotsWidth(int dotPx, int gapPx) {
        return DOT_COUNT * dotPx + (DOT_COUNT - 1) * gapPx;
    }

    /** Height of the dot row: one dot plus the hop height, so the hop never clips. */
    public static int dotsHeight(int dotPx, int liftPx) {
        return dotPx + Math.max(0, liftPx);
    }

    /** Centre x of dot {@code index} measured from the left of the dot row. */
    public static float dotCenterX(int index, int dotPx, int gapPx) {
        return index * (dotPx + gapPx) + dotPx / 2f;
    }
}
