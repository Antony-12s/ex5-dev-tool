package com.ex5.devtool;

import java.util.ArrayList;
import java.util.List;

/** Plain words for the Risky actions page (design/ui/v4/risky.html). Pure, no Android types. */
public final class RiskyText {
    private RiskyText() {}

    public static final int TONE_OK = 0, TONE_SENT = 1, TONE_BAD = 2;
    static final String MARK_RISKY = "\u2691 risky";

    /**
     * Header sentence: "Parked in P, both actions are unlocked · no Remote PC connected", or
     * "Not in P (Gear D · 12 km/h) · actions are locked until you park · Remote on · restarting adbd drops the PC".
     */
    public static String status(boolean parked, String gear, boolean remoteOn) {
        String g = parked ? "Parked in P, both actions are unlocked"
                : "Not in P (" + (gear == null || gear.isEmpty() ? "Gear unknown" : gear) + ") \u00b7 actions are locked until you park";
        return g + " \u00b7 " + (remoteOn ? "Remote on \u00b7 restarting adbd drops the PC" : "no Remote PC connected");
    }

    /** One Recent row: time (HH:mm), action name, outcome in words and its tone. */
    public static final class Row {
        public final String time, action, outcome;
        public final int tone;
        Row(String time, String action, String outcome, int tone) {
            this.time = time; this.action = action; this.outcome = outcome; this.tone = tone;
        }
        @Override public String toString() { return time + "|" + action + "|" + outcome + "|" + tone; }
    }

    private static final int A_ADBD = 0, A_REBOOT = 1;

    /**
     * The newest {@code max} risky actions from a newest-first History string ("HH:mm:ss · ⚑ risky: restart adbd sent").
     * A result line ("restart adbd · back after 4 s", "reboot not sent (GMW refused)") absorbs the older "sent" line of
     * the same action, so each action is one row with its outcome. A "sent" line with no result stays "Sent".
     */
    public static List<Row> recent(String history, int max) {
        List<Row> out = new ArrayList<>();
        if (history == null || max <= 0) return out;
        boolean[] pending = new boolean[2];   // a result was seen, its older "sent" line is still to skip
        for (String line : history.split("\r?\n")) {
            if (out.size() >= max) break;
            int at = line.indexOf(MARK_RISKY);
            if (at < 0) continue;
            String time = line.length() >= 5 && line.charAt(2) == ':' ? line.substring(0, 5) : "";
            String text = line.substring(at + MARK_RISKY.length()).trim();
            if (text.startsWith(":")) text = text.substring(1).trim();
            int a;
            String rest;
            if (text.startsWith("restart adbd")) { a = A_ADBD; rest = text.substring(12).trim(); }
            else if (text.startsWith("reboot")) { a = A_REBOOT; rest = text.substring(6).trim(); }
            else continue;
            if (rest.startsWith("\u00b7")) rest = rest.substring(1).trim();
            if (rest.equals("sent")) {
                if (pending[a]) { pending[a] = false; continue; }
                out.add(new Row(time, name(a), "Sent", TONE_SENT));
                continue;
            }
            pending[a] = true;
            out.add(new Row(time, name(a), outcome(rest), tone(rest)));
        }
        return out;
    }

    private static String name(int a) { return a == A_ADBD ? "Restart adbd" : "Reboot head unit"; }

    /** "back after 4 s" → "Back after 4 s", "not sent (GMW refused)" → "Not sent · GMW refused". */
    static String outcome(String rest) {
        if (rest.startsWith("not sent")) {
            int o = rest.indexOf('('), c = rest.lastIndexOf(')');
            return o > 0 && c > o ? "Not sent \u00b7 " + rest.substring(o + 1, c) : "Not sent";
        }
        if (rest.startsWith("not back in ")) return "Not back within " + rest.substring(12);
        if (rest.equals("sent, adb was off")) return "Sent \u00b7 wireless ADB was off";
        return rest.isEmpty() ? "Sent" : Character.toUpperCase(rest.charAt(0)) + rest.substring(1);
    }

    static int tone(String rest) {
        if (rest.startsWith("back after")) return TONE_OK;
        if (rest.startsWith("not ")) return TONE_BAD;
        return TONE_SENT;
    }

    /** Reboot row sentence: the one outcome that matters, does wireless ADB come back after boot. */
    public static String rebootLine(Boolean stayOn) {
        String s = "Screen, maps and music stop for about 60-90 s.";
        if (stayOn == null) return s;
        return s + (stayOn ? " Wireless ADB returns after boot." : " Wireless ADB stays off after boot.");
    }

    /** Last bullet of the reboot confirm, with the live stay-on state. */
    public static String rebootAdbBullet(Boolean stayOn) {
        if (stayOn == null) return "Wireless ADB comes back after boot only when stay-on is set";
        return stayOn ? "Wireless ADB comes back after boot, because stay-on is set"
                : "Wireless ADB stays off after boot, because stay-on is not set";
    }

    /** "3 h 12 min" from minutes since boot. */
    public static String uptime(long minutes) {
        if (minutes < 0) minutes = 0;
        return minutes / 60 + " h " + minutes % 60 + " min";
    }
}
