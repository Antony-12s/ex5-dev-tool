package com.ex5.devtool;

/**
 * "Keep car awake" while Wireless ADB is on, through the car's own Parking Comfort timer. No Android APIs.
 * Parking Comfort timer = VHAL 0x2140705c, area 0, int32: 0 off, 2 = 30 min, 4 = 1 h, 6 = 2 h, 8 = 3 h, 10 = 4 h,
 * 12 = 5 h, 17 = always on (measured 2026-12-05). The app never writes 17 as a keep-awake value: if the app dies the
 * car still goes to sleep when the last written time runs out. It may only put 17 back when that was the car's own
 * value before the app changed it.
 */
public final class KeepAwake {
    public static final int PCM_TIMER = 0x2140705c;
    public static final int GEAR_SELECTION = 0x11400400;
    public static final int GEAR_PARK = 4;
    /** Battery percent (float), the signal Custom Profiles uses for its low-battery stop. */
    public static final int BATTERY_PCT = 0x2160730e;
    public static final int ALWAYS_ON = 17;
    public static final float MIN_BATTERY = 25f;
    /** A top-up is written this long before the written time would run out. */
    public static final long TOPUP_LEAD_MS = 10 * 60_000L;
    /** A failed top-up is tried once more after this long (one alarm, not a polling timer). */
    public static final long RETRY_MS = 2 * 60_000L;

    public static final String TOOL_CLASS = "com.ex5.devtool.PcmTool";
    public static final String CAR_JAR = "/system/framework/android.car.jar";
    public static final String REPORT = "pcm.txt";

    private static final int[] WRITABLE = {0, 2, 4, 6, 8, 10, 12};

    private KeepAwake() {}

    /** The 7 choices of the segmented control, in order. NO_LIMIT writes 5 h and tops it up. */
    public enum Duration {
        M30(2, "30 min"), H1(4, "1 h"), H2(6, "2 h"), H3(8, "3 h"), H4(10, "4 h"), H5(12, "5 h"), NO_LIMIT(12, "No limit");

        public final int value;
        public final String label;

        Duration(int value, String label) { this.value = value; this.label = label; }

        public int minutes() { return minutesOf(value); }

        public boolean topsUp() { return this == NO_LIMIT; }
    }

    public static final Duration DEFAULT = Duration.NO_LIMIT;

    /** Saved name back to a choice; anything unknown is the default. */
    public static Duration duration(String name) {
        if (name != null) for (Duration d : Duration.values()) if (d.name().equals(name)) return d;
        return DEFAULT;
    }

    /** The fixed choice that writes this value (never NO_LIMIT); null for 0, 17 and unknown values. */
    public static Duration forValue(int value) {
        for (Duration d : Duration.values()) if (d != Duration.NO_LIMIT && d.value == value) return d;
        return null;
    }

    /** A value the app may write to keep the car awake (or to switch Parking Comfort off). Never 17. */
    public static boolean isWritable(int value) {
        for (int v : WRITABLE) if (v == value) return true;
        return false;
    }

    /** A value the app may put back on stop: one it may write, or the car's own "always on". */
    public static boolean isRestorable(int value) { return isWritable(value) || value == ALWAYS_ON; }

    /** Minutes for a timer value; 0 for off, -1 for always on and unknown values. */
    public static int minutesOf(int value) {
        if (value == 0) return 0;
        if (!isWritable(value)) return -1;
        return value == 2 ? 30 : (value / 2 - 1) * 60;   // 2 -> 30 min, 4 -> 1 h, 6 -> 2 h ... 12 -> 5 h
    }

    /** Words for a timer value as the History line uses it: "off", "30 min", "2 h", "always on". */
    public static String valueLabel(int value) {
        if (value == 0) return "off";
        if (value == ALWAYS_ON) return "always on";
        int m = minutesOf(value);
        if (m < 0) return "value " + value;
        return m < 60 ? m + " min" : (m / 60) + " h";
    }

    // ---- top-up (NO_LIMIT only) -------------------------------------------------------------------------------

    /**
     * Value of the next top-up. It is not known whether writing the same value again restarts the car's timer, so
     * every top-up writes the OTHER of 5 h / 4 h: a changed value always restarts it.
     */
    public static int topUpValue(int lastWritten) { return lastWritten == 12 ? 10 : 12; }

    /** When to top up after {@code value} was written at {@code writtenAtMs}: 10 min before it runs out. */
    public static long nextTopUpAt(long writtenAtMs, int value) {
        int m = minutesOf(value);
        if (m <= 0) return 0;
        return writtenAtMs + m * 60_000L - TOPUP_LEAD_MS;
    }

    /** End of the time written at {@code writtenAtMs} (the car sleeps then if nothing is written). */
    public static long endsAt(long writtenAtMs, int value) {
        int m = minutesOf(value);
        return m <= 0 ? 0 : writtenAtMs + m * 60_000L;
    }

    /** A fired alarm only tops up when it is due (2 s clock slack); otherwise it just re-arms. */
    public static boolean topUpDue(long nextTopUpMs, long nowMs) { return nextTopUpMs > 0 && nowMs >= nextTopUpMs - 2000; }

    // ---- start / stop -----------------------------------------------------------------------------------------

    public enum Stop {
        NONE(""), ADB_OFF("ADB turned off"), SWITCH_OFF("switch turned off"), LEFT_P("car left gear P"),
        LOW_BATTERY("battery below 25 %");

        public final String words;

        Stop(String words) { this.words = words; }
    }

    /** Only a known battery below 25 % blocks; an unknown battery (null or NaN) never does. */
    public static boolean batteryLow(Float percent) {
        return percent != null && !percent.isNaN() && percent < MIN_BATTERY;
    }

    /** Start only when ADB is on, the switch is on, the car is in P and the battery is not known to be low. */
    public static boolean canStart(boolean adbOn, boolean enabled, boolean parked, Float battery) {
        return adbOn && enabled && parked && !batteryLow(battery);
    }

    /**
     * Why a running keep-awake must end now, NONE to keep going. {@code leftPark} is true only when the gear is known
     * and is not P (an unknown gear never stops it). Order: ADB, switch, gear, battery.
     */
    public static Stop stopReason(boolean adbOn, boolean enabled, boolean leftPark, Float battery) {
        if (!adbOn) return Stop.ADB_OFF;
        if (!enabled) return Stop.SWITCH_OFF;
        if (leftPark) return Stop.LEFT_P;
        if (batteryLow(battery)) return Stop.LOW_BATTERY;
        return Stop.NONE;
    }

    /** Value to put back on stop: exactly the saved original when it is one the car can hold; null = leave as is. */
    public static Integer restoreValue(Integer original) {
        if (original == null || !isRestorable(original)) return null;
        return original;
    }

    /** Crash recovery: a saved "active" state with ADB off (app start, boot) means the original must be put back. */
    public static boolean needsRecovery(boolean active, boolean adbOn) { return active && !adbOn; }

    // ---- root tool arguments ----------------------------------------------------------------------------------

    /**
     * Null when "set expected target" is allowed, else why not. expected -1 = any current value. Refuses 17 and
     * everything outside {0,2,4,6,8,10,12}.
     */
    public static String checkSet(int expected, int target) {
        if (target == ALWAYS_ON) return "17 (always on) is never written";
        if (!isWritable(target)) return "invalid target " + target;
        if (expected != -1 && !isRestorable(expected)) return "invalid expected " + expected;
        return null;
    }

    /**
     * Null when "restore expected original" is allowed, else why not. The current value must be one the app wrote
     * (never 17); the original may be 17 because it is the car's own value.
     */
    public static String checkRestore(int expected, int original) {
        if (!isWritable(expected)) return "invalid expected " + expected;
        if (!isRestorable(original)) return "invalid original " + original;
        return null;
    }

    // ---- root command -----------------------------------------------------------------------------------------

    /** Tool arguments for a write: "set 6 12 P" (P = only in gear P). */
    public static String setArgs(int expected, int target, boolean needP) {
        if (checkSet(expected, target) != null) return null;
        return "set " + expected + " " + target + (needP ? " P" : "");
    }

    /** Tool arguments for putting the original back (never needs P). */
    public static String restoreArgs(int expected, int original) {
        if (checkRestore(expected, original) != null) return null;
        return "restore " + expected + " " + original;
    }

    /**
     * Root command sent through GMW: runs the tool from this app's own APK with the car framework jar, writes its
     * output to {@code dir}/pcm.txt and makes it readable for the app. Null when a path or the arguments are unsafe.
     */
    public static String command(String apkPath, String dir, String args) {
        if (apkPath == null || !apkPath.matches("/[A-Za-z0-9._/~=+-]+\\.apk")) return null;
        if (dir == null || !dir.matches("/[A-Za-z0-9._/-]+")) return null;
        if (args == null || !args.matches("get|set -?\\d{1,2} \\d{1,2}( P)?|restore \\d{1,2} \\d{1,2}")) return null;
        String out = dir + "/" + REPORT;
        return "CLASSPATH=" + apkPath + ":" + CAR_JAR + " app_process /system/bin " + TOOL_CLASS + " " + args
                + " > " + out + " 2>&1; chmod 666 " + out;
    }

    // ---- tool result ------------------------------------------------------------------------------------------

    /** The tool's one RESULT line, e.g. "RESULT ok before=6 after=12 gear=4 battery=81.0". */
    public static final class Result {
        public final String status;   // ok, aborted, failed
        public final String reason;   // why aborted/failed, "" when ok
        public final int before, after, gear;   // -1 when unknown
        public final Float battery;   // null when unknown

        Result(String status, String reason, int before, int after, int gear, Float battery) {
            this.status = status; this.reason = reason; this.before = before; this.after = after; this.gear = gear; this.battery = battery;
        }

        public boolean ok() { return "ok".equals(status); }
        public boolean aborted() { return "aborted".equals(status); }
        public boolean parked() { return gear == GEAR_PARK; }
        public boolean gearKnown() { return gear >= 0; }
    }

    /** One RESULT line for the tool to print. reason "" = none; battery null = unknown. */
    public static String resultLine(String status, String reason, int before, int after, int gear, Float battery) {
        return "RESULT " + status + " before=" + before + " after=" + after + " gear=" + gear
                + " battery=" + (battery == null || battery.isNaN() ? "?" : String.valueOf(battery))
                + (reason == null || reason.isEmpty() ? "" : " reason=" + reason.replace(' ', '_'));
    }

    /** Null when the text has no complete RESULT line yet. */
    public static Result parse(String text) {
        if (text == null) return null;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (!line.startsWith("RESULT ")) continue;
            String[] parts = line.split("\\s+");
            if (parts.length < 2 || !parts[1].matches("ok|aborted|failed")) continue;
            int before = -1, after = -1, gear = -1;
            Float battery = null;
            String reason = "";
            boolean complete = false;
            for (int i = 2; i < parts.length; i++) {
                String p = parts[i];
                int eq = p.indexOf('=');
                if (eq <= 0) continue;
                String k = p.substring(0, eq), v = p.substring(eq + 1);
                try {
                    switch (k) {
                        case "before": before = Integer.parseInt(v); break;
                        case "after": after = Integer.parseInt(v); break;
                        case "gear": gear = Integer.parseInt(v); break;
                        case "battery": battery = "?".equals(v) ? null : Float.valueOf(v); complete = true; break;
                        case "reason": reason = v.replace('_', ' '); break;
                        default:
                    }
                } catch (NumberFormatException ignored) { }
            }
            if (complete) return new Result(parts[1], reason, before, after, gear, battery);
        }
        return null;
    }

    // ---- History lines (Recent activity) ----------------------------------------------------------------------

    /** "✓ Car kept awake · Parking Comfort 5 h". */
    public static String keptAwakeLine(int value) { return "\u2713 Car kept awake \u00b7 Parking Comfort " + valueLabel(value); }

    /** "Parking Comfort back to 2 h · ADB turned off". */
    public static String restoredLine(int value, Stop why) {
        return "Parking Comfort back to " + valueLabel(value) + (why == null || why == Stop.NONE ? "" : " \u00b7 " + why.words);
    }

    // ---- status line ------------------------------------------------------------------------------------------

    /**
     * Card status line. hhmm = "HH:mm" of the next top-up (NO_LIMIT) or of the end of the written time (fixed);
     * stopped = words of the last stop while the switch is still on, or null.
     */
    public static String status(boolean enabled, boolean active, boolean adbOn, Duration d, String hhmm, String stopped) {
        if (!enabled) return "Off";
        if (active) {
            if (d.topsUp()) return "On \u00b7 tops itself up \u00b7 next " + hhmm + " \u00b7 ends with ADB";
            return "On \u00b7 " + d.label + " until " + hhmm + " \u00b7 ends with ADB";
        }
        if (!adbOn) return "On \u00b7 starts with ADB";
        if (stopped != null && !stopped.isEmpty()) return "Stopped \u00b7 " + stopped;
        return "On \u00b7 not running \u00b7 needs gear P";
    }
}
