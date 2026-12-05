package com.ex5.devtool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * USB drive as app storage (Android adoptable storage). No Android APIs.
 * Commands go through GMW (max 1000 bytes); the status report is a tagged file the app reads by name, like the
 * Apps list. Ids and names are validated here so nothing else can reach a root shell.
 */
public final class UsbStorage {
    public enum State { NO_DRIVE, ADOPTABLE_OFF, PLAIN_DRIVE, READY, NOT_MOUNTED }
    public enum Action { SET_UP, MOVE_TO_USB, MOVE_BACK, UNDO }
    public enum Verdict { OK, DENY_SELF, DENY_SYSTEM, DENY_ROOT_SERVICE, DENY_NOT_PARKED, DENY_BAD_NAME, DENY_NOT_READY }

    private static final Pattern DISK_ID = Pattern.compile("disk:\\d{1,3},\\d{1,3}");
    private static final Pattern UUID = Pattern.compile("[0-9A-Fa-f][0-9A-Fa-f-]{7,35}");
    private static final Pattern VOLUME = Pattern.compile("^(public|private):(\\d+,\\d+)\\s+(\\S+)\\s+(\\S+)\\s*$");
    // df names the drive by whichever bind of it was mounted last: /mnt/expand/<uuid> on the emulator,
    // /data_mirror/data_de/<uuid> on the car. Match any path that ends in the volume uuid.
    private static final Pattern DF = Pattern.compile("^\\S+\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+\\d+%\\s+/\\S*/([0-9A-Fa-f][0-9A-Fa-f-]{7,35})\\s*$");
    private static final Pattern APK = Pattern.compile("^package:/mnt/expand/([^/]+)/\\S*=([A-Za-z0-9._]+)\\s*$");

    /** Apps that must stay on internal storage: the recovery tools if the drive is missing at boot. */
    private static final String[] ROOT_SERVICES = {"com.eucalyptussoftware.svc", "com.yahooeu2k.ex5.profilesu", "com.eucalyptussoftware.appstore"};

    private UsbStorage() {}

    public static boolean isDiskId(String s) { return s != null && DISK_ID.matcher(s).matches(); }
    public static boolean isUuid(String s) { return s != null && UUID.matcher(s).matches(); }

    // ---- commands -------------------------------------------------------------------------------------------

    /** Writes usb_<tag>.txt: adoptable flag, disks, volumes, df of /mnt/expand, apps living there. Background, replies at once. */
    public static String statusCommand(String dir, String tag) {
        if (!tag.matches("\\d{1,19}") || !dir.matches("/[A-Za-z0-9._/-]+")) return null;
        String f = "$D/usb_" + tag + ".txt";
        return "D=" + dir + ";rm -f $D/usb_*.txt;(echo adoptable $(sm has-adoptable);sm list-disks;sm list-volumes;"
                + "df -k /mnt/expand/* 2>/dev/null;pm list packages -f --user 11 | grep /mnt/expand/) >" + f + " 2>&1 </dev/null &";
    }

    public static String reportName(String tag) { return "usb_" + tag + ".txt"; }

    public static String forceAdoptableCommand(boolean on) { return "sm set-force-adoptable " + (on ? "true" : "false"); }

    /** Formats the drive as app storage. WIPES it. Takes about a minute, so it runs in the background. */
    public static String partitionCommand(String diskId) {
        if (!isDiskId(diskId)) return null;
        return "(sm partition " + diskId + " private) </dev/null >/dev/null 2>&1 &";
    }

    /** Moves one app; pm prints Success or the failure reason into usb_move_<tag>.txt. */
    public static String moveCommand(String dir, String pkg, String target, String tag) {
        if (!PermCommand.isSafeName(pkg) || !tag.matches("\\d{1,19}") || !dir.matches("/[A-Za-z0-9._/-]+")) return null;
        if (!"internal".equals(target) && !isUuid(target)) return null;
        return "D=" + dir + ";rm -f $D/usb_move_*.txt;(pm move-package " + pkg + " " + target + " >$D/usb_move_" + tag + ".txt 2>&1) </dev/null >/dev/null 2>&1 &";
    }

    public static String moveReportName(String tag) { return "usb_move_" + tag + ".txt"; }

    /** Drops the drive's key. Apps still on it must have been moved back first. */
    public static String forgetCommand(String uuid) { return isUuid(uuid) ? "sm forget " + uuid : null; }

    public static boolean moveSucceeded(String report) { return report != null && report.trim().equals("Success"); }

    /** The move report exists (empty) from the start; pm writes one result line at the end. */
    public static boolean moveFinished(String report) {
        if (report == null || report.trim().isEmpty()) return false;
        return report.contains("Success") || report.contains("Failure") || report.contains("Error") || report.contains("Exception");
    }

    // ---- report ---------------------------------------------------------------------------------------------

    public static final class Report {
        public boolean adoptable;
        public final List<String> disks = new ArrayList<>();
        public String publicUuid;            // portable (FAT) volume, if any
        public String privateUuid;           // adopted volume, if any
        public String privateState;          // mounted / unmounted / ...
        public long totalKb = -1, usedKb = -1, freeKb = -1;
        public final Map<String, String> appsOnDrive = new LinkedHashMap<>();   // package -> volume uuid

        public State state() {
            if (disks.isEmpty() && privateUuid == null) return State.NO_DRIVE;
            if (privateUuid != null) return "mounted".equals(privateState) ? State.READY : State.NOT_MOUNTED;
            return adoptable ? State.PLAIN_DRIVE : State.ADOPTABLE_OFF;
        }
        public boolean ready() { return state() == State.READY; }
    }

    public static Report parse(String text) {
        Report r = new Report();
        if (text == null) return r;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.startsWith("adoptable ")) { r.adoptable = line.endsWith("true"); continue; }
            if (isDiskId(line)) { r.disks.add(line); continue; }
            Matcher m = VOLUME.matcher(line);
            if (m.matches()) {
                String uuid = "null".equals(m.group(4)) ? null : m.group(4);
                if (uuid != null && !isUuid(uuid)) continue;
                if (m.group(1).equals("private")) { r.privateUuid = uuid; r.privateState = m.group(3); }
                else r.publicUuid = uuid;
                continue;
            }
            m = DF.matcher(line);
            if (m.matches() && (r.privateUuid == null || m.group(4).equals(r.privateUuid))) {
                r.totalKb = Long.parseLong(m.group(1)); r.usedKb = Long.parseLong(m.group(2)); r.freeKb = Long.parseLong(m.group(3));
                continue;
            }
            m = APK.matcher(line);
            if (m.matches() && isUuid(m.group(1))) r.appsOnDrive.put(m.group(2), m.group(1));
        }
        return r;
    }

    // ---- rules ----------------------------------------------------------------------------------------------

    public static boolean isRootService(String pkg) {
        for (String p : ROOT_SERVICES) if (p.equals(pkg)) return true;
        return false;
    }

    /** Needs gear P and the PIN for every action here; the caller adds the 3 s hold for SET_UP and UNDO (they erase or unlock). */
    public static boolean needsHold(Action a) { return a == Action.SET_UP || a == Action.UNDO; }

    public static Verdict check(Action a, String pkg, boolean system, boolean self, boolean parked, State state) {
        if (!parked) return Verdict.DENY_NOT_PARKED;
        if (a == Action.SET_UP) return (state == State.PLAIN_DRIVE) ? Verdict.OK : Verdict.DENY_NOT_READY;
        if (a == Action.UNDO) return Verdict.OK;
        if (!PermCommand.isSafeName(pkg)) return Verdict.DENY_BAD_NAME;
        if (self) return Verdict.DENY_SELF;
        if (system) return Verdict.DENY_SYSTEM;
        if (isRootService(pkg)) return Verdict.DENY_ROOT_SERVICE;
        if (state != State.READY) return Verdict.DENY_NOT_READY;
        return Verdict.OK;
    }
}
