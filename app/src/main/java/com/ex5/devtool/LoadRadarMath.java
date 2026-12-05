package com.ex5.devtool;

/**
 * Android-free math behind {@link LoadRadar} (design/ui/v4/loading/loading-gallery.html, mock 7).
 * Times are in milliseconds inside one 9.6 s cycle: four icons, one per 2.4 s sweep.
 */
public final class LoadRadarMath {
    private LoadRadarMath() { }

    /** What the radar waits for. Order is the mock's cycle order. */
    public enum Kind {
        USB("Looking for a USB drive", "Plug it into the car's USB port"),
        PC("Waiting for a PC to pair", "Open the pairing tool on the PC"),
        WIFI("Looking for the Wi-Fi network", "Check that the car's Wi-Fi is on"),
        PHONE("Waiting for a phone", "Open the sharing link on the phone");

        /** Sentence and hint the mock shows under the scope for this icon. */
        public final String title, hint;

        Kind(String title, String hint) { this.title = title; this.hint = hint; }

        /** USB is green, everything else is blue. */
        public boolean green() { return this == USB; }
    }

    public static final long SWEEP_MS = 2400;
    public static final long CYCLE_MS = SWEEP_MS * 4;
    /** Reduced motion: the sweep rests at 300 degrees (mock .rm rule). */
    public static final float STATIC_SWEEP_DEG = 300f;
    /** Conic trail: transparent until 240 degrees, strongest just before the line. */
    public static final float TRAIL_START = 240f / 360f, TRAIL_END = 359f / 360f;
    public static final float TRAIL_ALPHA = 0.38f, GLOW_ALPHA = 0.08f;
    public static final float PULSE_FROM_SCALE = 0.15f, PULSE_FROM_ALPHA = 0.85f;
    public static final float ICON_MIN_SCALE = 0.55f, ICON_TILT_DEG = 14f;

    /** Mock scope diameter in its own units (132 px in the gallery). All sizes below are in these units. */
    public static final float SCOPE_UNITS = 132f;
    /** Rim, inner rings, crosshair and icon frame border: 1 unit. Sweep line and pulse ring: 2 units. */
    public static final float HAIRLINE_UNITS = 1f, SWEEP_LINE_UNITS = 2f, PULSE_UNITS = 2f;
    /** Icons: a 24-unit viewBox drawn 26 units wide, stroke 1.8 viewBox units. */
    public static final float ICON_UNITS = 26f, ICON_VIEWBOX = 24f, ICON_STROKE = 1.8f;

    /** Pixels per mock unit for a scope drawn {@code diameterPx} across (0 for an empty view). */
    public static float unit(float diameterPx) {
        return diameterPx > 0f ? diameterPx / SCOPE_UNITS : 0f;
    }

    /** Rim, rings, crosshair and icon frame border width in px: 1 unit, never thinner than one pixel. */
    public static float hairline(float diameterPx) {
        return Math.max(1f, HAIRLINE_UNITS * unit(diameterPx));
    }

    /** Sweep line width in px. */
    public static float sweepLineWidth(float diameterPx) {
        return SWEEP_LINE_UNITS * unit(diameterPx);
    }

    /** Pulse ring border in px at pulse scale {@code scale} (the whole ring scales, border included, like CSS). */
    public static float pulseStroke(float diameterPx, float scale) {
        return PULSE_UNITS * unit(diameterPx) * scale;
    }

    /** Pixels per icon viewBox unit. */
    public static float iconUnit(float diameterPx) {
        return ICON_UNITS * unit(diameterPx) / ICON_VIEWBOX;
    }

    /** Icon stroke width in px as drawn (1.8 viewBox units). */
    public static float iconStrokePx(float diameterPx) {
        return ICON_STROKE * iconUnit(diameterPx);
    }

    static long wrap(long t, long period) {
        long m = t % period;
        return m < 0 ? m + period : m;
    }

    /** Sweep line angle, clockwise from 12 o'clock, linear 2.4 s per turn. */
    public static float sweepDegrees(long t) {
        return wrap(t, SWEEP_MS) * 360f / SWEEP_MS;
    }

    /** Pulse ring scale (0.15 to 1, CSS ease-out over one sweep). */
    public static float pulseScale(long t) {
        float e = easeOut(wrap(t, SWEEP_MS) / (float) SWEEP_MS);
        return PULSE_FROM_SCALE + (1f - PULSE_FROM_SCALE) * e;
    }

    /** Pulse ring opacity (0.85 to 0, same easing as the scale). */
    public static float pulseAlpha(long t) {
        return PULSE_FROM_ALPHA * (1f - easeOut(wrap(t, SWEEP_MS) / (float) SWEEP_MS));
    }

    /** Icon that owns the current sweep in cycle mode. */
    public static Kind kindAt(long t) {
        return Kind.values()[(int) (wrap(t, CYCLE_MS) / SWEEP_MS)];
    }

    /** Position (0..1) of icon {@code k} inside its own swap keyframes; each icon is delayed by one sweep. */
    public static float iconPhase(long t, Kind k) {
        return wrap(t - k.ordinal() * SWEEP_MS, CYCLE_MS) / (float) CYCLE_MS;
    }

    /** Keyframes "swap": 0% hidden, 4..21% shown, 25..100% hidden; ease-in-out per segment. */
    public static float iconAlpha(float p) {
        if (p < 0.04f) return easeInOut(p / 0.04f);
        if (p <= 0.21f) return 1f;
        if (p < 0.25f) return 1f - easeInOut((p - 0.21f) / 0.04f);
        return 0f;
    }

    public static float iconScale(float p) {
        if (p < 0.04f) return ICON_MIN_SCALE + (1f - ICON_MIN_SCALE) * easeInOut(p / 0.04f);
        if (p <= 0.21f) return 1f;
        if (p < 0.25f) return 1f - (1f - ICON_MIN_SCALE) * easeInOut((p - 0.21f) / 0.04f);
        return ICON_MIN_SCALE;
    }

    /** Comes in from -14 degrees, leaves towards +14 degrees. */
    public static float iconRotation(float p) {
        if (p < 0.04f) return -ICON_TILT_DEG * (1f - easeInOut(p / 0.04f));
        if (p <= 0.21f) return 0f;
        if (p < 0.25f) return ICON_TILT_DEG * easeInOut((p - 0.21f) / 0.04f);
        return ICON_TILT_DEG;
    }

    /** Keyframes "tint" (linear): 0 = green (0..19%), 1 = blue (27..94%), back to green at 100%. */
    public static float tintToBlue(long t) {
        float p = wrap(t, CYCLE_MS) / (float) CYCLE_MS;
        if (p <= 0.19f) return 0f;
        if (p < 0.27f) return (p - 0.19f) / 0.08f;
        if (p <= 0.94f) return 1f;
        return 1f - (p - 0.94f) / 0.06f;
    }

    /** Straight ARGB mix per channel: f = 0 gives a, f = 1 gives b. */
    public static int mix(int a, int b, float f) {
        f = clamp01(f);
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xff, cb = (b >>> shift) & 0xff;
            out |= (Math.round(ca + (cb - ca) * f) & 0xff) << shift;
        }
        return out;
    }

    /** Same RGB, alpha multiplied by {@code a} (0..1). */
    public static int withAlpha(int color, float a) {
        int base = (color >>> 24) & 0xff;
        return (Math.round(base * clamp01(a)) << 24) | (color & 0x00ffffff);
    }

    /** CSS ease-out = cubic-bezier(0, 0, .58, 1). */
    public static float easeOut(float x) { return cubicBezier(x, 0f, 0f, 0.58f, 1f); }

    /** CSS ease-in-out = cubic-bezier(.42, 0, .58, 1). */
    public static float easeInOut(float x) { return cubicBezier(x, 0.42f, 0f, 0.58f, 1f); }

    /** CSS cubic-bezier timing function: solves x(s) = x by bisection, returns y(s). */
    public static float cubicBezier(float x, float x1, float y1, float x2, float y2) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        float lo = 0f, hi = 1f, s = x;
        for (int i = 0; i < 30; i++) {
            s = (lo + hi) / 2f;
            if (bez(s, x1, x2) < x) lo = s; else hi = s;
        }
        return bez(s, y1, y2);
    }

    private static float bez(float s, float p1, float p2) {
        float u = 1f - s;
        return 3f * u * u * s * p1 + 3f * u * s * s * p2 + s * s * s;
    }

    /**
     * Centre of an SVG small arc with sweep flag 1 ("a r r 0 0 1 dx dy") from (x1,y1) to (x2,y2), in a y-down
     * space. Returns {cx, cy, startDeg, sweepDeg} with Android's angle convention (0 = +x, clockwise).
     */
    public static float[] svgArc(float x1, float y1, float x2, float y2, float r) {
        float mx = (x1 + x2) / 2f, my = (y1 + y2) / 2f;
        float dx = x2 - x1, dy = y2 - y1;
        float half = (float) Math.hypot(dx, dy) / 2f;
        float h = half >= r ? 0f : (float) Math.sqrt(r * r - half * half);
        // unit normal to the chord, on the side that makes a clockwise (sweep = 1) small arc
        float len = half * 2f;
        float nx = -dy / len, ny = dx / len;
        float cx = mx + nx * h, cy = my + ny * h;
        float a1 = (float) Math.toDegrees(Math.atan2(y1 - cy, x1 - cx));
        float a2 = (float) Math.toDegrees(Math.atan2(y2 - cy, x2 - cx));
        float sweep = a2 - a1;
        while (sweep <= 0f) sweep += 360f;
        return new float[] {cx, cy, a1, sweep};
    }

    static float clamp01(float f) { return f < 0f ? 0f : f > 1f ? 1f : f; }
}
