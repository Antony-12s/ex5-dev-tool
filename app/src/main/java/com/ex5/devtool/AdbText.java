package com.ex5.devtool;

import java.util.ArrayList;
import java.util.List;

/** Plain text for the ADB page (design/ui/v4/adb.html): header sentence and Recent activity lines. No Android APIs. */
public final class AdbText {
    public static final int TONE_PLAIN = 0, TONE_OK = 1, TONE_BAD = 2, TONE_WARN = 3;

    private AdbText() {}

    /** One header sentence, e.g. "Wireless ADB is on · turns off in 14 min". {@code leftMs} counts only with a deadline. */
    public static String status(boolean adbOn, boolean gmwUp, boolean hasDeadline, long leftMs) {
        if (!adbOn) return gmwUp ? "Wireless ADB is off" : "Wireless ADB is off · root helper not found";
        if (!hasDeadline) return "Wireless ADB is on · no auto-off";
        if (leftMs <= 0) return "Wireless ADB is on · turning off…";
        if (leftMs < 60_000) return "Wireless ADB is on · turns off in under a minute";
        return "Wireless ADB is on · turns off in " + (leftMs / 60_000) + " min";
    }

    /** Same sentence with " · car kept awake" after "is on" while Keep car awake runs (adb-keepawake mock). */
    public static String status(boolean adbOn, boolean gmwUp, boolean hasDeadline, long leftMs, boolean keptAwake) {
        String s = status(adbOn, gmwUp, hasDeadline, leftMs);
        if (!adbOn || !keptAwake) return s;
        return s.replaceFirst("^Wireless ADB is on", "Wireless ADB is on \u00b7 car kept awake");
    }

    /**
     * The newest {@code max} history lines ("HH:mm:ss · text", newest first) as {time "HH:mm", text}.
     * A line without the stamp keeps its whole text and an empty time.
     */
    public static List<String[]> recent(String history, int max) {
        List<String[]> out = new ArrayList<>();
        if (history == null || history.isEmpty() || max <= 0) return out;
        for (String line : history.split("\n")) {
            if (out.size() >= max) break;
            if (line.trim().isEmpty()) continue;
            int sep = line.indexOf(" · ");
            String stamp = sep > 0 ? line.substring(0, sep) : "";
            if (stamp.matches("\\d\\d:\\d\\d:\\d\\d")) {
                out.add(new String[] {stamp.substring(0, 5), line.substring(sep + 3)});
            } else {
                out.add(new String[] {"", line});
            }
        }
        return out;
    }

    /** Colour class of a log line, same markers as the full log: ✓ ok, ✗ / failed bad, ? / unverified warn. */
    public static int tone(String text) {
        if (text == null) return TONE_PLAIN;
        if (text.contains("✓") || text.contains("success") || text.contains("is now")) return TONE_OK;
        if (text.contains("✗") || text.contains("failed")) return TONE_BAD;
        if (text.contains("?") || text.contains("unverified")) return TONE_WARN;
        return TONE_PLAIN;
    }
}
