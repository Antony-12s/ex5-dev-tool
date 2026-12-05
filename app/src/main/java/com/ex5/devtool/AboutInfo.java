package com.ex5.devtool;

import java.util.Locale;

/** About page text: the debug report and the build_info.txt parser. Pure Java, no Android types. */
final class AboutInfo {
    /** Number of History lines (newest first) that go into the debug report. */
    static final int HISTORY_LINES = 20;
    static final String HIDDEN_LINE = "VIN [hidden]  IP [hidden]  Wi-Fi [hidden]  GPS [hidden]";

    private AboutInfo() {}

    /**
     * Debug report for Copy / Save. Every value is plain text read by the caller; the whole text is passed
     * through {@link Logcat#maskText} so a VIN, GPS position, Wi-Fi name or IP/MAC address never leaves as written.
     * {@code storage} may be null when the Apps page has not measured /data yet.
     */
    static String debugText(String appName, String versionName, long versionCode, String commit, String built,
                            String product, String android, String slot, String user, String gmw,
                            String selinux, String adbPort, String storage, String history) {
        StringBuilder b = new StringBuilder();
        b.append(appName).append(' ').append(versionName).append(" (").append(versionCode).append(") ")
                .append(commit).append(" built ").append(built).append('\n');
        b.append(product).append(" · Android ").append(android).append(" · slot ").append(slot).append('\n');
        b.append(user).append(" · GMW ").append(gmw).append(" · SELinux ").append(selinux)
                .append(" · adb tcp ").append(adbPort).append('\n');
        if (storage != null && !storage.isEmpty()) b.append("storage /data ").append(storage).append('\n');
        b.append(HIDDEN_LINE).append('\n');
        String lines = lastLines(history, HISTORY_LINES);
        b.append('\n').append("last ").append(HISTORY_LINES).append(" history lines (newest first):\n");
        b.append(lines.isEmpty() ? "(none)" : lines).append('\n');
        return Logcat.maskText(b.toString());
    }

    /** First {@code n} lines of a newest-first History string ("" stays ""). */
    static String lastLines(String history, int n) {
        if (history == null || history.isEmpty() || n <= 0) return "";
        String[] all = history.split("\r?\n");
        StringBuilder b = new StringBuilder();
        int taken = 0;
        for (String s : all) {
            if (s.trim().isEmpty()) continue;
            if (taken == n) break;
            if (taken > 0) b.append('\n');
            b.append(s);
            taken++;
        }
        return b.toString();
    }

    /** "50%" used share of /data, or null when unknown. */
    static String storagePercent(long total, long free) {
        if (total <= 0 || free < 0 || free > total) return null;
        return String.format(Locale.US, "%d%%", Math.round((total - free) * 100.0 / total));
    }

    /** Active slot in words: "_a" → "A", "b" → "B"; null or empty → "Not available". */
    static String slotWords(String suffix) {
        if (suffix == null) return "Not available";
        String s = suffix.trim();
        if (s.startsWith("_")) s = s.substring(1);
        return s.isEmpty() ? "Not available" : s.toUpperCase(Locale.ROOT);
    }

    /** First letter upper case ("permissive" → "Permissive"); null or empty → "Not available". */
    static String word(String value) {
        if (value == null || value.trim().isEmpty()) return "Not available";
        String s = value.trim();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * Wireless ADB in words: "On · port 5566 · stays on after reboot", "On · port 5566 · off after reboot",
     * "Off · turns on after reboot", "Off". stayOn = persist.adb.tcp.port is a port above 0.
     */
    static String adbWords(boolean on, int port, boolean stayOn) {
        if (on) return "On \u00b7 port " + port + (stayOn ? " \u00b7 stays on after reboot" : " \u00b7 off after reboot");
        return stayOn ? "Off \u00b7 turns on after reboot" : "Off";
    }

    /** Value of {@code key=} in assets/build_info.txt; "unknown" when the file or key is missing or empty. */
    static String buildValue(String fileText, String key) {
        if (fileText != null) {
            for (String line : fileText.split("\r?\n")) {
                if (line.startsWith(key + "=")) {
                    String v = line.substring(key.length() + 1).trim();
                    if (!v.isEmpty()) return v;
                }
            }
        }
        return "unknown";
    }
}
