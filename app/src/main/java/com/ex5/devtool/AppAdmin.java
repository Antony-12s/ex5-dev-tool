package com.ex5.devtool;

/**
 * Root commands and rules for the Apps page and the Risky actions page. No Android APIs.
 * Every command goes through GMW (max 1000 bytes); package names are checked by {@link PermCommand#isSafeName}.
 */
public final class AppAdmin {
    public enum Action { FORCE_STOP, CLEAR_DATA, DISABLE, ENABLE, RESTART_ADBD, REBOOT }
    public enum Verdict { OK, DENY_SELF, DENY_SYSTEM_DISABLE, DENY_NOT_PARKED, DENY_BAD_NAME }

    private AppAdmin() {}

    public static String clearDataCommand(int user, String pkg) { return pkgCommand("pm clear", user, pkg); }
    public static String disableCommand(int user, String pkg) { return pkgCommand("pm disable-user", user, pkg); }
    public static String enableCommand(int user, String pkg) { return pkgCommand("pm enable", user, pkg); }
    public static String restartAdbdCommand() { return "setprop ctl.restart adbd"; }
    public static String rebootCommand() { return "reboot"; }

    private static String pkgCommand(String verb, int user, String pkg) {
        if (user < 0 || user > 9999 || !PermCommand.isSafeName(pkg)) return null;
        return verb + " --user " + user + " " + pkg;
    }

    /** Needs gear P: everything except stop (owner's choice, unchanged) and enable (it only gives something back). */
    public static boolean needsPark(Action a) { return a != Action.FORCE_STOP && a != Action.ENABLE; }

    /** PIN first for anything that changes data or availability. */
    public static boolean needsPin(Action a) { return a != Action.ENABLE; }

    public static Verdict check(Action a, String pkg, boolean system, boolean self, boolean parked) {
        if (a == Action.RESTART_ADBD || a == Action.REBOOT) return parked ? Verdict.OK : Verdict.DENY_NOT_PARKED;
        if (!PermCommand.isSafeName(pkg)) return Verdict.DENY_BAD_NAME;
        if (self) return Verdict.DENY_SELF;   // Dev Tool never stops, clears or disables itself
        if (system && a == Action.DISABLE) return Verdict.DENY_SYSTEM_DISABLE;
        if (needsPark(a) && !parked) return Verdict.DENY_NOT_PARKED;
        return Verdict.OK;
    }

    /** System apps need the warning dialog before the PIN for these. */
    public static boolean needsSystemWarning(Action a, boolean system) { return system && (a == Action.CLEAR_DATA || a == Action.FORCE_STOP); }

    /** One bar segment: label, bytes. */
    public static final class Seg {
        public final String name;
        public final long bytes;
        public Seg(String name, long bytes) { this.name = name; this.bytes = Math.max(0, bytes); }
    }

    /** Whole percent used, rounded to the nearest, 0 when the total is unknown. */
    public static int usedPercent(long total, long free) {
        if (total <= 0) return 0;
        return (int) Math.round(100.0 * (total - Math.max(0, Math.min(free, total))) / total);
    }

    /**
     * Segment weights for a storage bar: each part is clamped so the sum never exceeds total,
     * the rest is "Free" (never negative). Parts that are 0 are dropped.
     */
    public static java.util.List<Seg> storageSegments(long total, long free, java.util.List<Seg> parts) {
        return storageSegments(total, free, parts, "Other");
    }

    /** As above, with the label of the used space no part explains (the remainder) given by the caller. */
    public static java.util.List<Seg> storageSegments(long total, long free, java.util.List<Seg> parts, String restName) {
        java.util.List<Seg> out = new java.util.ArrayList<>();
        if (total <= 0) return out;
        long used = total - Math.max(0, Math.min(free, total));
        long left = used;
        for (Seg p : parts) {
            long take = Math.min(p.bytes, left);
            if (take > 0) out.add(new Seg(p.name, take));
            left -= take;
        }
        if (left > 0) out.add(new Seg(restName, left));
        long freeBytes = total - used;
        if (freeBytes > 0) out.add(new Seg("Free", freeBytes));
        return out;
    }
}
