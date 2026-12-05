package com.ex5.devtool;

/**
 * Pure logic for {@link LoadTrace} (mock 6, "Trace"): a deterministic placeholder polyline, its arc length,
 * and the 3.6 s draw / fade timeline. Geometry is in the mock's 260 x 110 viewBox units.
 *
 * Timeline (linear): line draws 0..80%, holds, fades out 80..92%, hidden to 100%.
 * Head dot rides the line 0..80%, fades out at the end 80..86%, hidden to 100%.
 */
public final class LoadTraceMath {
    public static final long CYCLE_MS = 3600;
    public static final float VIEW_W = 260f, VIEW_H = 110f;
    public static final int DEFAULT_POINTS = 44;
    public static final long DEFAULT_SEED = 0x5aa2ffL;
    /** Horizontal grid lines (y) and vertical grid lines (x, from GRID_Y0 to GRID_Y1), viewBox units. */
    public static final float[] GRID_H = {20f, 55f, 90f};
    public static final float[] GRID_V = {65f, 130f, 195f};
    public static final float GRID_Y0 = 8f, GRID_Y1 = 102f;
    /** Margin around the 260 x 110 frame (viewBox units) so the head dot and its glow are not cut. */
    public static final float MARGIN = 12f;
    /** Mock strokes and head dot in viewBox units: trace line 2.5, grid 1, head radius 5, ring 4, glow 14. */
    public static final float LINE_W = 2.5f, GRID_W = 1f, HEAD_R = 5f, RING_W = 4f, GLOW = 14f;

    /**
     * Pixels per viewBox unit for a content box of {@code w} x {@code h} px: the frame plus margin fits uniformly.
     * The view draws everything (strokes included) at this scale, so widths follow the drawn size. 0 when empty.
     */
    public static float fitScale(float w, float h) {
        if (w <= 0f || h <= 0f) return 0f;
        return Math.min(w / (VIEW_W + 2 * MARGIN), h / (VIEW_H + 2 * MARGIN));
    }

    /** A length in viewBox units as px at {@code scale} (from {@link #fitScale}). */
    public static float px(float units, float scale) {
        return units * scale;
    }

    private static final float DRAW_END = 0.80f, LINE_FADE_END = 0.92f, HEAD_FADE_END = 0.86f;

    private LoadTraceMath() {}

    /**
     * Deterministic CPU-like trace: a mean-reverting random walk around the middle of the frame, kept inside
     * the band the mock uses (about 32%..60% of the height). Returns y as fractions of the height (0 = top).
     * Same (count, seed) always gives the same numbers (own LCG, no platform randomness).
     */
    public static float[] generate(int count, long seed) {
        if (count < 2) count = 2;
        float[] y = new float[count];
        long s = seed ^ 0x2545F4914F6CDD1DL;
        double v = 0.5, drift = 0;
        for (int i = 0; i < count; i++) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            double r1 = ((s >>> 11) & 0xFFFFFFL) / (double) 0x1000000 - 0.5; // [-0.5, 0.5)
            s = s * 6364136223846793005L + 1442695040888963407L;
            double r2 = ((s >>> 11) & 0xFFFFFFL) / (double) 0x1000000 - 0.5;
            drift = drift * 0.7 + r2 * 0.03;           // slow swell
            v += (0.47 - v) * 0.12 + drift + r1 * 0.07; // jitter, pulled back to the middle
            if (v < 0.32) v = 0.32 + (0.32 - v) * 0.5;
            if (v > 0.60) v = 0.60 - (v - 0.60) * 0.5;
            y[i] = (float) v;
        }
        return y;
    }

    /** x positions in viewBox units, evenly spread from 0 to VIEW_W. */
    public static float[] xs(int count) {
        float[] x = new float[count];
        for (int i = 0; i < count; i++) x[i] = count == 1 ? 0f : VIEW_W * i / (count - 1);
        return x;
    }

    /** y positions in viewBox units from height fractions. */
    public static float[] ys(float[] fractions) {
        float[] y = new float[fractions.length];
        for (int i = 0; i < y.length; i++) y[i] = fractions[i] * VIEW_H;
        return y;
    }

    /** Cumulative arc length; cum[0] = 0, cum[n-1] = total length. */
    public static float[] cumulative(float[] x, float[] y) {
        float[] c = new float[x.length];
        for (int i = 1; i < x.length; i++) {
            float dx = x[i] - x[i - 1], dy = y[i] - y[i - 1];
            c[i] = c[i - 1] + (float) Math.sqrt(dx * dx + dy * dy);
        }
        return c;
    }

    /**
     * Point at arc-length fraction f in [0,1]; writes out[0]=x, out[1]=y and returns the index of the last full
     * vertex before that point (the partial line is vertices 0..index then the out point).
     */
    public static int pointAt(float[] x, float[] y, float[] cum, float f, float[] out) {
        int n = x.length;
        float total = cum[n - 1];
        if (f <= 0f || total <= 0f) { out[0] = x[0]; out[1] = y[0]; return 0; }
        if (f >= 1f) { out[0] = x[n - 1]; out[1] = y[n - 1]; return n - 1; }
        float d = f * total;
        int i = 0;
        while (i < n - 2 && cum[i + 1] < d) i++;
        float seg = cum[i + 1] - cum[i];
        float t = seg <= 0f ? 0f : (d - cum[i]) / seg;
        out[0] = x[i] + (x[i + 1] - x[i]) * t;
        out[1] = y[i] + (y[i + 1] - y[i]) * t;
        return i;
    }

    /** How much of the line is drawn (arc-length fraction) at cycle phase p in [0,1). */
    public static float drawnFraction(float p) {
        if (p <= 0f) return 0f;
        return p >= DRAW_END ? 1f : p / DRAW_END;
    }

    /** Line opacity at phase p. */
    public static float lineAlpha(float p) {
        if (p < DRAW_END) return 1f;
        if (p < LINE_FADE_END) return 1f - (p - DRAW_END) / (LINE_FADE_END - DRAW_END);
        return 0f;
    }

    /** Head dot opacity at phase p. */
    public static float headAlpha(float p) {
        if (p < DRAW_END) return 1f;
        if (p < HEAD_FADE_END) return 1f - (p - DRAW_END) / (HEAD_FADE_END - DRAW_END);
        return 0f;
    }
}
