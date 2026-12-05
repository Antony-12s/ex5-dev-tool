package com.ex5.devtool;

/**
 * Pure geometry for {@link LoadLine} (mock 3, "Top line, keep old data").
 * CSS: two segments, 38% of the track wide, each sweeps translateX(-100%) to translateX(260%) of its own width
 * over 1.5 s with cubic-bezier(.4,0,.2,1); the second runs 0.7 s behind the first.
 * Reduced motion: one 38% segment parked at left 31%.
 */
public final class LoadLineMath {
    public static final long CYCLE_MS = 1500;
    public static final float SEGMENT_WIDTH = 0.38f;
    /** Second segment delay as a fraction of the cycle (0.7 s / 1.5 s). */
    public static final float SECOND_DELAY = 700f / 1500f;
    public static final float STATIC_LEFT = 0.31f;

    private LoadLineMath() {}

    /** CSS cubic-bezier(x1,y1,x2,y2) evaluated at progress x in [0,1]; returns the eased value. */
    public static float cubicBezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        // Solve bx(t) = x with Newton, fall back to bisection.
        double t = x;
        for (int i = 0; i < 8; i++) {
            double err = bez(x1, x2, t) - x;
            if (Math.abs(err) < 1e-6) return (float) bez(y1, y2, t);
            double d = bezDeriv(x1, x2, t);
            if (Math.abs(d) < 1e-6) break;
            t -= err / d;
        }
        double lo = 0, hi = 1;
        t = x;
        for (int i = 0; i < 40; i++) {
            double v = bez(x1, x2, t);
            if (Math.abs(v - x) < 1e-7) break;
            if (v < x) lo = t; else hi = t;
            t = (lo + hi) / 2;
        }
        return (float) bez(y1, y2, t);
    }

    private static double bez(double p1, double p2, double t) {
        double u = 1 - t;
        return 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t;
    }

    private static double bezDeriv(double p1, double p2, double t) {
        double u = 1 - t;
        return 3 * u * u * p1 + 6 * u * t * (p2 - p1) + 3 * t * t * (1 - p2);
    }

    /** The mock's easing, cubic-bezier(.4,0,.2,1). */
    public static float ease(float p) {
        return cubicBezier(0.4f, 0f, 0.2f, 1f, p);
    }

    /** Wraps any phase into [0,1). */
    public static float wrap(float p) {
        float w = p - (float) Math.floor(p);
        return w >= 1f ? 0f : w;
    }

    /** Left edge of a segment, as a fraction of the track width (may be below 0 or above 1). */
    public static float segmentLeft(float segmentPhase) {
        float e = ease(wrap(segmentPhase));
        return SEGMENT_WIDTH * (-1f + 3.6f * e);
    }

    /** Phase of segment 0 or 1 for the view's single animator phase in [0,1). */
    public static float segmentPhase(int index, float phase) {
        return index == 0 ? wrap(phase) : wrap(phase - SECOND_DELAY);
    }

    /**
     * Span of segment {@code index} written into out[0]=left, out[1]=right (fractions of track width, not clipped:
     * the view clips to the track like the mock's overflow:hidden). Returns false when it is fully outside the track.
     */
    public static boolean visibleSpan(int index, float phase, float[] out) {
        float l = segmentLeft(segmentPhase(index, phase));
        float r = l + SEGMENT_WIDTH;
        out[0] = l;
        out[1] = r;
        return r > 0f && l < 1f;
    }
}
