package com.ex5.devtool;

/** Gear and speed from the VHAL stream. Parked only while the stream is live and says P and not moving. */
public final class DriveState {
    private static final int GEAR_PARK = 4;
    private boolean live;
    private boolean gearKnown;
    private int gear;
    private boolean speedKnown;
    private float speedMs;
    private Float batteryPct;   // KeepAwake.BATTERY_PCT, null while unknown

    public synchronized void onValue(VhalCodec.Value v) {
        if (v.status != 0) return;   // not AVAILABLE: ignore, never keep it as live
        if (v.prop == VhalCodec.GEAR_SELECTION || v.prop == VhalCodec.CURRENT_GEAR) { gear = v.intValue; gearKnown = true; }
        else if (v.prop == VhalCodec.SPEED) { speedMs = v.floatValue; speedKnown = true; }
        else if (v.prop == KeepAwake.BATTERY_PCT && v.isFloat) batteryPct = v.floatValue;
    }

    public synchronized void onConnected(boolean connected) {
        live = connected;
        if (!connected) { gearKnown = false; speedKnown = false; batteryPct = null; }
    }

    public synchronized boolean parked() {
        return live && gearKnown && gear == GEAR_PARK && (!speedKnown || Math.abs(speedMs) < 0.5f);
    }

    /** True only when the stream is live and the gear is known and is not P: an unknown gear is never "left P". */
    public synchronized boolean leftPark() {
        return live && gearKnown && gear != GEAR_PARK;
    }

    /** Battery percent from the stream, null while unknown. */
    public synchronized Float batteryPercent() {
        return live ? batteryPct : null;
    }

    /** Short text for the status pill, e.g. "Gear P · 0 km/h" or "Gear unknown". */
    public synchronized String describe() {
        if (!live || !gearKnown) return "Gear unknown";
        String g = gear == GEAR_PARK ? "P" : gear == 8 ? "D" : gear == 1 ? "N" : gear == 2 ? "R" : String.valueOf(gear);
        return "Gear " + g + (speedKnown ? " · " + Math.round(Math.abs(speedMs) * 3.6f) + " km/h" : "");
    }
}
