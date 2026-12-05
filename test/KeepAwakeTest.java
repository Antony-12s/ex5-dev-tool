package com.ex5.devtool;

/** Keep car awake: duration mapping, top-up alternation and timing, start/stop truth table, restore rules, refusals. */
public final class KeepAwakeTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static final long MIN = 60_000L;

    public static void main(String[] args) {
        // ---- duration choice <-> value
        KeepAwake.Duration[] all = KeepAwake.Duration.values();
        check("7 choices in mock order", all.length == 7 && all[0] == KeepAwake.Duration.M30 && all[6] == KeepAwake.Duration.NO_LIMIT);
        int[] values = {2, 4, 6, 8, 10, 12, 12};
        String[] labels = {"30 min", "1 h", "2 h", "3 h", "4 h", "5 h", "No limit"};
        int[] minutes = {30, 60, 120, 180, 240, 300, 300};
        for (int i = 0; i < all.length; i++) {
            check(all[i] + " writes " + values[i], all[i].value == values[i]);
            check(all[i] + " label " + labels[i], all[i].label.equals(labels[i]));
            check(all[i] + " lasts " + minutes[i] + " min", all[i].minutes() == minutes[i]);
            check(all[i] + " name round-trips", KeepAwake.duration(all[i].name()) == all[i]);
        }
        check("only No limit tops up", KeepAwake.Duration.NO_LIMIT.topsUp() && !KeepAwake.Duration.H5.topsUp() && !KeepAwake.Duration.M30.topsUp());
        check("No limit never writes 17", KeepAwake.Duration.NO_LIMIT.value != KeepAwake.ALWAYS_ON);
        check("default is No limit", KeepAwake.DEFAULT == KeepAwake.Duration.NO_LIMIT);
        check("unknown name -> default", KeepAwake.duration("bogus") == KeepAwake.DEFAULT && KeepAwake.duration(null) == KeepAwake.DEFAULT);
        check("value 12 -> 5 h (not No limit)", KeepAwake.forValue(12) == KeepAwake.Duration.H5);
        check("value 2 -> 30 min", KeepAwake.forValue(2) == KeepAwake.Duration.M30);
        check("value 0 / 17 / 5 -> no choice", KeepAwake.forValue(0) == null && KeepAwake.forValue(17) == null && KeepAwake.forValue(5) == null);
        check("minutes of 0 = 0", KeepAwake.minutesOf(0) == 0);
        check("minutes of 17 / 13 / -1 unknown", KeepAwake.minutesOf(17) == -1 && KeepAwake.minutesOf(13) == -1 && KeepAwake.minutesOf(-1) == -1);
        check("labels: off, 30 min, 2 h, 5 h, always on", KeepAwake.valueLabel(0).equals("off") && KeepAwake.valueLabel(2).equals("30 min")
                && KeepAwake.valueLabel(6).equals("2 h") && KeepAwake.valueLabel(12).equals("5 h") && KeepAwake.valueLabel(17).equals("always on"));
        check("label of odd value", KeepAwake.valueLabel(3).equals("value 3"));

        // ---- writable / restorable
        for (int v : new int[] {0, 2, 4, 6, 8, 10, 12}) check("writable " + v, KeepAwake.isWritable(v) && KeepAwake.isRestorable(v));
        for (int v : new int[] {-1, 1, 3, 5, 7, 9, 11, 13, 14, 16, 17, 18, 255}) check("not writable " + v, !KeepAwake.isWritable(v));
        check("17 restorable only", KeepAwake.isRestorable(17) && !KeepAwake.isWritable(17));
        check("13 not restorable", !KeepAwake.isRestorable(13));

        // ---- top-up: alternate 12 / 10, 10 min before the written time ends
        check("after 12 write 10", KeepAwake.topUpValue(12) == 10);
        check("after 10 write 12", KeepAwake.topUpValue(10) == 12);
        int v = KeepAwake.Duration.NO_LIMIT.value;
        boolean alternates = true;
        for (int i = 0; i < 6; i++) { int n = KeepAwake.topUpValue(v); alternates &= n != v && (n == 10 || n == 12); v = n; }
        check("six top-ups alternate, never the same value twice", alternates);
        check("top-up never 17", KeepAwake.topUpValue(17) == 12 && KeepAwake.topUpValue(0) == 12);
        long t0 = 1_000_000_000L;
        check("5 h written -> next top-up after 4 h 50", KeepAwake.nextTopUpAt(t0, 12) == t0 + 290 * MIN);
        check("4 h written -> next top-up after 3 h 50", KeepAwake.nextTopUpAt(t0, 10) == t0 + 230 * MIN);
        check("top-up before the end", KeepAwake.nextTopUpAt(t0, 12) < KeepAwake.endsAt(t0, 12)
                && KeepAwake.endsAt(t0, 12) - KeepAwake.nextTopUpAt(t0, 12) == KeepAwake.TOPUP_LEAD_MS);
        check("no top-up for 0 / 17", KeepAwake.nextTopUpAt(t0, 0) == 0 && KeepAwake.nextTopUpAt(t0, 17) == 0);
        check("ends: 2 h", KeepAwake.endsAt(t0, 6) == t0 + 120 * MIN);
        long next = KeepAwake.nextTopUpAt(t0, 12);
        check("not due a minute early", !KeepAwake.topUpDue(next, next - MIN));
        check("due with 2 s slack", KeepAwake.topUpDue(next, next - 1500) && KeepAwake.topUpDue(next, next + MIN));
        check("never due without a time", !KeepAwake.topUpDue(0, t0));

        // ---- start truth table: ADB on + switch on + P + battery not known < 25
        Float low = 24.9f, ok = 25f, unknown = null, nan = Float.NaN;
        check("start: all good", KeepAwake.canStart(true, true, true, ok));
        check("start: unknown battery does not block", KeepAwake.canStart(true, true, true, unknown));
        check("start: NaN battery does not block", KeepAwake.canStart(true, true, true, nan));
        check("start: 25.0 is enough", KeepAwake.canStart(true, true, true, 25.0f));
        check("start: low battery blocks", !KeepAwake.canStart(true, true, true, low));
        check("start: ADB off blocks", !KeepAwake.canStart(false, true, true, ok));
        check("start: switch off blocks", !KeepAwake.canStart(true, false, true, ok));
        check("start: not in P blocks", !KeepAwake.canStart(true, true, false, ok));
        int combos = 0;
        for (int i = 0; i < 16; i++) {
            boolean a = (i & 1) != 0, e = (i & 2) != 0, p = (i & 4) != 0, b = (i & 8) != 0;
            if (KeepAwake.canStart(a, e, p, b ? low : ok)) combos++;
        }
        check("start: exactly one of 16 combinations", combos == 1);

        // ---- stop truth table
        check("stop: none", KeepAwake.stopReason(true, true, false, ok) == KeepAwake.Stop.NONE);
        check("stop: unknown gear/battery keeps going", KeepAwake.stopReason(true, true, false, unknown) == KeepAwake.Stop.NONE);
        check("stop: ADB off", KeepAwake.stopReason(false, true, false, ok) == KeepAwake.Stop.ADB_OFF);
        check("stop: switch off", KeepAwake.stopReason(true, false, false, ok) == KeepAwake.Stop.SWITCH_OFF);
        check("stop: left P", KeepAwake.stopReason(true, true, true, ok) == KeepAwake.Stop.LEFT_P);
        check("stop: low battery", KeepAwake.stopReason(true, true, false, low) == KeepAwake.Stop.LOW_BATTERY);
        check("stop: ADB off wins", KeepAwake.stopReason(false, false, true, low) == KeepAwake.Stop.ADB_OFF);
        check("stop words", KeepAwake.Stop.LOW_BATTERY.words.equals("battery below 25 %") && KeepAwake.Stop.LEFT_P.words.equals("car left gear P"));

        // ---- restore rules
        check("restore 2 h", KeepAwake.restoreValue(6) == 6);
        check("restore off as 0", KeepAwake.restoreValue(0) == 0);
        check("restore the car's own 17", KeepAwake.restoreValue(17) == 17);
        check("no restore without an original", KeepAwake.restoreValue(null) == null);
        check("no restore of an odd value", KeepAwake.restoreValue(13) == null && KeepAwake.restoreValue(-1) == null);
        check("recovery: active + ADB off", KeepAwake.needsRecovery(true, false));
        check("no recovery: active + ADB on", !KeepAwake.needsRecovery(true, true));
        check("no recovery: not active", !KeepAwake.needsRecovery(false, false));

        // ---- refusals of the root tool
        check("set 6 -> 12 allowed", KeepAwake.checkSet(6, 12) == null);
        check("set any -> 12 allowed", KeepAwake.checkSet(-1, 12) == null);
        check("set 17 -> 12 allowed (car's own value as expected)", KeepAwake.checkSet(17, 12) == null);
        check("set -> 0 allowed", KeepAwake.checkSet(-1, 0) == null);
        check("set -> 17 refused", KeepAwake.checkSet(-1, 17) != null && KeepAwake.checkSet(12, 17) != null);
        for (int bad : new int[] {1, 3, 5, 7, 9, 11, 13, 14, 16, 18, -2, 99}) check("set -> " + bad + " refused", KeepAwake.checkSet(-1, bad) != null);
        check("set with odd expected refused", KeepAwake.checkSet(5, 12) != null && KeepAwake.checkSet(-2, 12) != null);
        check("restore 12 -> 6 allowed", KeepAwake.checkRestore(12, 6) == null);
        check("restore 12 -> 17 allowed (original)", KeepAwake.checkRestore(12, 17) == null);
        check("restore 10 -> 0 allowed", KeepAwake.checkRestore(10, 0) == null);
        check("restore from 17 refused (app never wrote it)", KeepAwake.checkRestore(17, 6) != null);
        check("restore to 13 refused", KeepAwake.checkRestore(12, 13) != null);
        check("restore any (-1) refused", KeepAwake.checkRestore(-1, 6) != null);

        // ---- result line round trip
        String line = KeepAwake.resultLine("ok", "", 6, 12, 4, 81.5f);
        check("result line text", line.equals("RESULT ok before=6 after=12 gear=4 battery=81.5"));
        KeepAwake.Result r = KeepAwake.parse("some log\n" + line + "\n");
        check("parse ok", r != null && r.ok() && r.before == 6 && r.after == 12 && r.parked() && r.battery == 81.5f);
        KeepAwake.Result a = KeepAwake.parse(KeepAwake.resultLine("aborted", "not in P", 6, 6, 8, null));
        check("parse aborted + reason + unknown battery", a != null && a.aborted() && a.reason.equals("not in P") && a.battery == null && !a.parked() && a.gearKnown());
        KeepAwake.Result f = KeepAwake.parse(KeepAwake.resultLine("failed", "SecurityException", -1, -1, -1, null));
        check("parse failed", f != null && !f.ok() && !f.aborted() && !f.gearKnown() && f.before == -1);
        check("no RESULT yet -> null", KeepAwake.parse("") == null && KeepAwake.parse(null) == null && KeepAwake.parse("RESULT ok before=6") == null);
        check("garbage status ignored", KeepAwake.parse("RESULT maybe before=1 after=1 gear=4 battery=?") == null);

        // ---- History and status texts (mock wording)
        check("history kept awake", KeepAwake.keptAwakeLine(12).equals("\u2713 Car kept awake \u00b7 Parking Comfort 5 h"));
        check("history restored", KeepAwake.restoredLine(6, KeepAwake.Stop.NONE).equals("Parking Comfort back to 2 h"));
        check("history restored with reason", KeepAwake.restoredLine(0, KeepAwake.Stop.ADB_OFF).equals("Parking Comfort back to off \u00b7 ADB turned off"));
        check("status off", KeepAwake.status(false, false, true, KeepAwake.Duration.NO_LIMIT, "03:12", null).equals("Off"));
        check("status no limit", KeepAwake.status(true, true, true, KeepAwake.Duration.NO_LIMIT, "03:12", null)
                .equals("On \u00b7 tops itself up \u00b7 next 03:12 \u00b7 ends with ADB"));
        check("status fixed", KeepAwake.status(true, true, true, KeepAwake.Duration.H2, "18:40", null)
                .equals("On \u00b7 2 h until 18:40 \u00b7 ends with ADB"));
        check("status waiting for ADB", KeepAwake.status(true, false, false, KeepAwake.Duration.H2, "", null).equals("On \u00b7 starts with ADB"));
        check("status stopped", KeepAwake.status(true, false, true, KeepAwake.Duration.H2, "", "car left gear P").equals("Stopped \u00b7 car left gear P"));
        check("header with keep awake", AdbText.status(true, true, true, 14 * MIN + 30_000, true)
                .equals("Wireless ADB is on \u00b7 car kept awake \u00b7 turns off in 14 min"));
        check("header without keep awake unchanged", AdbText.status(true, true, true, 14 * MIN + 30_000, false)
                .equals(AdbText.status(true, true, true, 14 * MIN + 30_000)));
        check("header ADB off ignores keep awake", AdbText.status(false, true, false, 0, true).equals("Wireless ADB is off"));

        // ---- DriveState: leaving P and the battery signal
        DriveState d = new DriveState();
        check("unknown gear is not left P", !d.leftPark() && d.batteryPercent() == null);
        d.onConnected(true);
        d.onValue(new VhalCodec.Value(VhalCodec.GEAR_SELECTION, 0, 0, false, 4, 0f, new int[] {4}, new float[0]));
        check("P: parked, not left", d.parked() && !d.leftPark());
        d.onValue(new VhalCodec.Value(KeepAwake.BATTERY_PCT, 0, 0, true, 0, 23.5f, new int[0], new float[] {23.5f}));
        check("battery read from the stream", d.batteryPercent() != null && d.batteryPercent() == 23.5f && KeepAwake.batteryLow(d.batteryPercent()));
        d.onValue(new VhalCodec.Value(VhalCodec.GEAR_SELECTION, 0, 0, false, 8, 0f, new int[] {8}, new float[0]));
        check("D: left P", d.leftPark() && !d.parked());
        d.onConnected(false);
        check("stream lost: gear and battery unknown again", !d.leftPark() && d.batteryPercent() == null);

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
