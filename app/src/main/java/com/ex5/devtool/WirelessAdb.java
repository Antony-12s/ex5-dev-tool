package com.ex5.devtool;

/** Pure logic for wireless ADB: command text and status parsing. No Android APIs, so it runs on a JVM. */
public final class WirelessAdb {
    public static final int PORT = 5566;
    public static final String LOOPBACK = "127.0.0.1";

    private WirelessAdb() {}

    /** Shell that turns wireless ADB on. adbd must restart: it does not re-read the setting. */
    public static String enableCommand() {
        return "settings put global adb_enabled 1"
                + " && setprop service.adb.tcp.port " + PORT
                + " && setprop ctl.restart adbd";
    }

    /** Shell that turns wireless ADB off (port -1 disables the TCP listener). */
    public static String disableCommand() {
        return "setprop service.adb.tcp.port -1 && setprop ctl.restart adbd";
    }

    /** Makes the TCP listener come back after a reboot. Changes boot behaviour, so the UI asks first. */
    public static String persistEnableCommand() {
        return "setprop persist.adb.tcp.port " + PORT;
    }

    /** Stops the TCP listener coming back after a reboot (-1 = off). */
    public static String persistDisableCommand() {
        return "setprop persist.adb.tcp.port -1";
    }

    /** Parses the value of service.adb.tcp.port (the same rule reads persist.adb.tcp.port). Returns true when a TCP listener port is set. */
    public static boolean isEnabledFromPortProp(String value) {
        if (value == null) return false;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return false;
        try {
            return Integer.parseInt(trimmed) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Human-readable connect target for the adb CLI on a PC. */
    public static String connectTarget(String ip) {
        return ip + ":" + PORT;
    }

    /** Settings keys Android checks before installing an APK over adb (the car's verifier times out offline). */
    public static final String VERIFY_ADB_KEY = "verifier_verify_adb_installs";
    public static final String VERIFIER_KEY = "package_verifier_enable";

    public static String verifierCommand(boolean on) {
        String v = on ? "1" : "0";
        return "settings put global " + VERIFY_ADB_KEY + " " + v + " && settings put global " + VERIFIER_KEY + " " + v;
    }

    /** Android treats a missing value as on; only an explicit "0" turns the check off. */
    public static boolean isVerifierOn(String value) {
        return value == null || !value.trim().equals("0");
    }
}
