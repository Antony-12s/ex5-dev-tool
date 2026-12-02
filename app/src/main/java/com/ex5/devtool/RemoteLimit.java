package com.ex5.devtool;

/** Remote session length: the steps the car-screen slider can pick. 0 means no limit. Pure, no Android types. */
public final class RemoteLimit {
    public static final int[] MINUTES = {15, 30, 45, 60, 90, 120, 0};
    public static final int DEFAULT_MINUTES = 60;

    private RemoteLimit() {}

    /** Slider position for a stored minute value; an unknown value falls back to the default step. */
    public static int stepOf(int minutes) {
        for (int i = 0; i < MINUTES.length; i++) if (MINUTES[i] == minutes) return i;
        return stepOf(DEFAULT_MINUTES);
    }

    /** Text for the slider value: "15 min", "1 h", "1 h 30 min", "2 h", "No limit". */
    public static String label(int minutes) {
        if (minutes <= 0) return "No limit";
        if (minutes < 60) return minutes + " min";
        int h = minutes / 60, m = minutes % 60;
        if (m == 0) return h + " h";
        return h + " h " + m + " min";
    }

    /** When the session ends, in epoch ms. No limit never ends by timer. */
    public static long endMs(long nowMs, int minutes) {
        return minutes <= 0 ? Long.MAX_VALUE : nowMs + minutes * 60_000L;
    }
}
