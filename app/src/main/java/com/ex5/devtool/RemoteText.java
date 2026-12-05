package com.ex5.devtool;

/** Plain words for the Remote page (design/ui/v4/remote.html). Pure, no Android types. */
public final class RemoteText {
    private RemoteText() {}

    /** Page state, in the order the page checks it. */
    public enum State { OFF, WAITING, CONNECTED, LOCKED, ADB_OFF }

    private static String pc(String name) { return name == null || name.isEmpty() ? "The PC" : name; }

    /**
     * Header sentence: "Remote is off · no PC can reach the car", "Remote is on · waiting for a PC · stops at 15:02",
     * "Office-PC is connected · 38 min left". stopsAt / minLeft are ignored when there is no limit.
     */
    public static String status(State s, String pcName, boolean noLimit, String stopsAt, long minLeft) {
        switch (s) {
            case OFF: return "Remote is off \u00b7 no PC can reach the car";
            case CONNECTED: return pc(pcName) + " is connected \u00b7 " + (noLimit ? "no time limit" : minLeft + " min left");
            case LOCKED: return "Remote is on \u00b7 locked after 5 wrong codes";
            case ADB_OFF: return "Remote is on \u00b7 car ADB is off";
            default: return "Remote is on \u00b7 waiting for a PC \u00b7 " + (noLimit ? "no time limit" : "stops at " + stopsAt);
        }
    }

    /** Big line in the main card. */
    public static String stateLine(State s, String pcName) {
        switch (s) {
            case OFF: return "Remote is off";
            case CONNECTED: return "Connected to " + (pcName == null || pcName.isEmpty() ? "a PC" : pcName);
            case LOCKED: return "Locked";
            case ADB_OFF: return "Car ADB is off";
            default: return "Waiting for a PC";
        }
    }

    /** Line under the state line. level / since only matter while connected, lockSecs only while locked. */
    public static String subLine(State s, String level, String since, long lockSecs) {
        switch (s) {
            case OFF: return "Start it to let a paired PC reach car ADB. A one-time code shows here.";
            case CONNECTED: return level + " \u00b7 since " + since;
            case LOCKED: return "5 wrong codes \u00b7 a new code in " + lockSecs + " s";
            case ADB_OFF: return "The PC reaches the car through ADB. Turn it on in the ADB page.";
            default: return "On the PC, pick this car and type the code.";
        }
    }

    /** Details: "✓ Car ADB  ✓ Code gate  ✓ Tunnel  ○ PC not connected". */
    public static String steps(boolean adb, boolean gate, boolean tunnel, boolean pc) {
        return (adb ? "\u2713" : "\u25cb") + " Car ADB   " + (gate ? "\u2713" : "\u25cb") + " Code gate   "
                + (tunnel ? "\u2713" : "\u25cb") + " Tunnel   " + (pc ? "\u2713 PC connected" : "\u25cb PC not connected");
    }

    /** "16 allowed · 2 denied". */
    public static String requests(int ok, int denied) {
        return ok + " allowed \u00b7 " + denied + " denied";
    }

    /** What a level lets the PC do, one short paragraph for the selector. */
    public static String levelHint(RemoteFilter.Level l) {
        switch (l) {
            case READ: return "Pull files, list folders, screenshot, logcat, system info. No push, delete, install or free shell.";
            case ALL: return "Terminal, screen mirror, file push and pull, APK install: the same reach as a shell on the car.";
            default: return "Only checks that the link to the car works. Anything else gets Permission denied; the PC stays connected.";
        }
    }
}
