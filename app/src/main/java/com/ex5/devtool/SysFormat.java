package com.ex5.devtool;

import java.util.Locale;

/** Formatting and parsing helpers for the Live Status page. No Android APIs. */
public final class SysFormat {
    private SysFormat() {}

    public static String bytes(long value) {
        if (value < 1024) return value + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = value;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < units.length - 1);
        return String.format(Locale.US, "%.1f %s", v, units[i]);
    }

    public static String uptime(long ms) {
        long minutes = Math.max(0, ms) / 60_000;
        long days = minutes / (60 * 24);
        long hours = (minutes / 60) % 24;
        long mins = minutes % 60;
        if (days > 0) return days + " d " + hours + " h";
        if (hours > 0) return hours + " h " + mins + " min";
        return mins + " min";
    }

    /** Interface name of the first default route (destination 00000000) in /proc/net/route text, else null. */
    public static String defaultRouteIface(String procNetRoute) {
        if (procNetRoute == null) return null;
        for (String line : procNetRoute.split("\n")) {
            String[] cols = line.trim().split("\\s+");
            if (cols.length >= 4 && cols[1].equals("00000000") && !cols[0].equals("Iface")) {
                return cols[0];
            }
        }
        return null;
    }

    /** Short label for an interface name; says what it is, not what it is for. */
    public static String ifaceLabel(String iface) {
        if (iface == null) return "not found";
        if (iface.startsWith("wlan")) return "Wi-Fi (" + iface + ")";
        if (iface.startsWith("eth")) return "In-car Ethernet (" + iface + ")";
        if (iface.startsWith("rmnet") || iface.startsWith("ccmni")) return "Mobile/SIM (" + iface + ")";
        return iface;
    }

    /** What kind of link an interface is, without its name: "Wi-Fi", "In-car Ethernet", "Mobile/SIM". */
    public static String ifaceKind(String iface) {
        if (iface == null) return "not found";
        if (iface.startsWith("wlan")) return "Wi-Fi";
        if (iface.startsWith("eth")) return "In-car Ethernet";
        if (iface.startsWith("rmnet") || iface.startsWith("ccmni")) return "Mobile/SIM";
        return iface;
    }

    /**
     * System page header sentence (design/ui/v4/system.html): uptime plus live state; low storage takes the lead.
     * {@code error} is the root-stats error when the last read failed, null otherwise.
     */
    public static String systemStatus(long uptimeMs, boolean live, String error, boolean lowStorage, long freeBytes) {
        String up = uptime(uptimeMs);
        if (lowStorage) {
            return String.format(Locale.US, "Storage almost full · %.1f GB free · up %s", freeBytes / (double) (1L << 30), up);
        }
        if (live) return "Up " + up + " · all readings live, updated every second";
        if (error != null) return "Up " + up + " · could not read system stats, retrying";
        return "Up " + up + " · starting…";
    }

    /** System page 8 s note while the first root stats are still on their way. */
    public static final String SYS_SLOW = "Root stats are slow \u00b7 still trying";

    /**
     * The note over the CPU graph (it carries one Retry): after a failed root-stats read ({@code error} non-null) why,
     * and that the page sends the stats script again by itself; else {@link #SYS_SLOW} once the first read is past 8 s
     * ({@code slow}); null when no note shows.
     */
    public static String systemNote(boolean slow, String error) {
        if (error != null) return "Could not read system stats (" + error + ") \u00b7 trying again";
        return slow ? SYS_SLOW : null;
    }

    /** True when the device code (e.g. ro.product.device) carries the stand-alone token e245 (EX5, not the EM-i). */
    public static boolean isEx5(String deviceCode) {
        return deviceCode != null && deviceCode.toLowerCase(Locale.ROOT).matches(".*(?<![a-z0-9])e245(?![a-z0-9]).*");
    }

    /** "3 s", "2 min", "1 h" for how long ago something happened. */
    public static String ago(long ms) {
        long seconds = Math.max(0, ms) / 1000;
        if (seconds < 60) return seconds + " s";
        if (seconds < 3600) return (seconds / 60) + " min";
        return (seconds / 3600) + " h";
    }

    public static String kmh(float metersPerSecond) {
        return String.format(Locale.US, "%.0f km/h", metersPerSecond * 3.6f);
    }
}
