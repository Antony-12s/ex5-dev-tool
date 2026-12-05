package com.ex5.devtool;

/**
 * Pure logic for {@link LoadSkeleton} (mock 2 skeleton list, mock 5 value placeholder chip).
 * No android imports so it runs in the plain JVM tests.
 */
public final class LoadSkeletonMath {
    private LoadSkeletonMath() {}

    /** One shimmer sweep, mock: {@code animation:shimmer 1.4s ease-in-out infinite}. */
    public static final long PERIOD_MS = 1400;
    /** Shine colour: white at 8 % alpha, mock {@code rgba(255,255,255,.08)}. */
    public static final int SHINE_COLOR = 0x14ffffff;
    /** Upper bound for setRows so a bad caller cannot ask for thousands of rows. */
    public static final int MAX_ROWS = 40;

    /** Mock row widths: first line (title) as a fraction of the text column, repeating every 4 rows. */
    private static final float[] LINE_A = {0.55f, 0.42f, 0.62f, 0.48f};
    /** Second line (subtitle) fractions, same cycle. */
    private static final float[] LINE_B = {0.35f, 0.35f, 0.28f, 0.35f};

    public static float lineAFraction(int row) { return LINE_A[Math.floorMod(row, LINE_A.length)]; }
    public static float lineBFraction(int row) { return LINE_B[Math.floorMod(row, LINE_B.length)]; }

    public static int clampRows(int n) { return n < 0 ? 0 : Math.min(n, MAX_ROWS); }

    /**
     * CSS {@code ease-in-out} = cubic-bezier(.42, 0, .58, 1). Input is clamped to 0..1.
     */
    public static float easeInOut(float t) { return cubicBezier(0.42f, 0f, 0.58f, 1f, t); }

    /** CSS cubic-bezier timing function with control points (x1,y1) and (x2,y2); solves x(s) = t, returns y(s). */
    public static float cubicBezier(float x1, float y1, float x2, float y2, float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        // Newton steps, then bisection as a safety net.
        double s = t;
        for (int i = 0; i < 8; i++) {
            double x = bez(x1, x2, s) - t;
            if (Math.abs(x) < 1e-6) return (float) bez(y1, y2, s);
            double d = bezDeriv(x1, x2, s);
            if (Math.abs(d) < 1e-6) break;
            s -= x / d;
        }
        double lo = 0, hi = 1;
        s = t;
        for (int i = 0; i < 40; i++) {
            double x = bez(x1, x2, s);
            if (Math.abs(x - t) < 1e-6) break;
            if (x < t) lo = s; else hi = s;
            s = (lo + hi) / 2;
        }
        return (float) bez(y1, y2, s);
    }

    private static double bez(double p1, double p2, double s) {
        double u = 1 - s;
        return 3 * u * u * s * p1 + 3 * u * s * s * p2 + s * s * s;
    }

    private static double bezDeriv(double p1, double p2, double s) {
        double u = 1 - s;
        return 3 * u * u * p1 + 6 * u * s * (p2 - p1) + 3 * s * s * (1 - p2);
    }

    /**
     * Where the shine band starts, as a fraction of the block width, for a linear animator fraction 0..1.
     * Mock: the band is as wide as the block and moves from translateX(-100%) to translateX(100%) with ease-in-out,
     * so the result runs -1 .. +1.
     */
    public static float shimmerOffset(float linearFraction) {
        float f = linearFraction - (float) Math.floor(linearFraction); // wrap, keeps repeat seamless
        return -1f + 2f * easeInOut(f);
    }

    /** Height of one row: the tallest of the icon and the two text lines with their gap. */
    public static int rowHeight(int icon, int lineA, int lineGap, int lineB, int trailing) {
        return Math.max(Math.max(icon, lineA + lineGap + lineB), trailing);
    }

    /** Total list height for n rows separated by rowGap (no gap after the last row). */
    public static int listHeight(int rows, int rowHeight, int rowGap) {
        int n = clampRows(rows);
        return n == 0 ? 0 : n * rowHeight + (n - 1) * rowGap;
    }

    /** Width left for the two text lines between the icon and the trailing chip. Never negative. */
    public static int textColumnWidth(int contentWidth, int icon, int gap, int trailingWidth) {
        return Math.max(0, contentWidth - icon - trailingWidth - 2 * gap);
    }

    /** Corner radius that never exceeds half the block height (mock: radius 8 px, pill for short bars). */
    public static float cornerRadius(float wanted, float height) {
        return Math.max(0f, Math.min(wanted, height / 2f));
    }

    /**
     * Whether the single ValueAnimator should be running. Movement only while the caller wants it, the view is attached,
     * its window is visible, the view itself is shown, and the system has animations on (reduced motion = static frame).
     */
    public static boolean shouldAnimate(boolean wanted, boolean attached, boolean windowVisible, boolean shown,
                                        boolean animatorsEnabled) {
        return wanted && attached && windowVisible && shown && animatorsEnabled;
    }
}
