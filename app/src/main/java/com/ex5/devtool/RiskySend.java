package com.ex5.devtool;

/**
 * Pure state of the Risky actions sends (no Android): one risky command at a time, each button back only when its own
 * send finished, and a reboot that GMW accepted is never offered again in this process (the car restarts).
 */
public final class RiskySend {
    public static final int ADBD = 0, REBOOT = 1;

    /** Restart adbd after GMW accepted it: the app only waits for adbd's port to return. */
    public static final String WAITING_ADB = "Sent \u00b7 waiting for ADB to come back";

    private final boolean[] inFlight = new boolean[2];
    private final boolean[] accepted = new boolean[2];
    private boolean rebootSent;   // GMW took a reboot: stays true for the rest of the process

    /** Any risky send is out. */
    public boolean busy() { return inFlight[ADBD] || inFlight[REBOOT]; }

    public boolean inFlight(int row) { return inFlight[row]; }

    /** A reboot went out and GMW accepted it. */
    public boolean rebootSent() { return rebootSent; }

    /** Whether the button of {@code row} may start a send now (also its enabled state). */
    public boolean mayStart(int row) {
        if (busy()) return false;
        return !(row == REBOOT && rebootSent);
    }

    /** The send of {@code row} goes out; false (and nothing changes) when it may not. */
    public boolean start(int row) {
        if (!mayStart(row)) return false;
        inFlight[row] = true;
        accepted[row] = false;
        return true;
    }

    /** GMW answered yes for {@code row}; the send may still wait (adbd's port). */
    public void accepted(int row) {
        if (!inFlight[row]) return;
        accepted[row] = true;
        if (row == REBOOT) rebootSent = true;
    }

    /** The send of {@code row} has its result (accepted or not): its dots stop. */
    public void done(int row) {
        inFlight[row] = false;
        accepted[row] = false;
    }

    /**
     * The progress line of the send in flight, or null to leave the line as it is: after GMW accepted a restart of
     * adbd, {@link #WAITING_ADB}; otherwise, once the 8 s rule hit ({@code slow}), {@link LoadPlan#SLOW_SEND}.
     */
    public String line(int row, boolean slow) {
        if (!inFlight[row]) return null;
        if (accepted[row]) return row == ADBD ? WAITING_ADB : null;
        return slow ? LoadPlan.SLOW_SEND : null;
    }

    /** The row whose send is out, or -1. */
    public int activeRow() {
        return inFlight[ADBD] ? ADBD : inFlight[REBOOT] ? REBOOT : -1;
    }
}
