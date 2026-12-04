package com.ex5.devtool;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plain-main tests for VhalNames, SignalStore and SignalCsv. */
public final class SignalLogicTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static VhalCodec.Value ints(int prop, int area, int... v) {
        return new VhalCodec.Value(prop, area, 0, false, v.length > 0 ? v[0] : 0, 0f, v, new float[0]);
    }

    private static VhalCodec.Value floats(int prop, int area, float... v) {
        return new VhalCodec.Value(prop, area, 0, true, 0, v.length > 0 ? v[0] : 0f, new int[0], v);
    }

    private static VhalCodec.Value bad(int prop, int status) {
        return new VhalCodec.Value(prop, 0, status, false, 0, 0f, new int[0], new float[0]);
    }

    private static final int GEAR = 0x11400400, SPEED = 0x11600207, VENDOR = 0x21400123, DOOR = 0x16400b00;

    public static void main(String[] args) {
        VhalNames names = VhalNames.parse("11400400\tGEAR_SELECTION\t1\t1\n11600207\tPERF_VEHICLE_SPEED\t1\t2\nbad line\nzz\tx\t1\t1\n\n");
        check("names parsed, bad lines skipped", names.size() == 2);
        check("known name", names.name(GEAR).equals("GEAR_SELECTION"));
        check("unknown name is empty", names.name(VENDOR).isEmpty());
        check("access and change mode", names.info(SPEED).access == 1 && names.info(SPEED).changeMode == 2);
        check("null table is empty", VhalNames.parse(null).size() == 0);
        check("hex format", VhalNames.hex(GEAR).equals("0x11400400"));
        check("area type", VhalNames.areaTypeName(GEAR).equals("GLOBAL") && VhalNames.areaTypeName(DOOR).equals("DOOR"));
        check("data type", VhalNames.dataTypeName(GEAR).equals("INT32") && VhalNames.dataTypeName(SPEED).equals("FLOAT"));
        check("access and change names", VhalNames.accessName(3).equals("READ_WRITE") && VhalNames.changeModeName(1).equals("ON_CHANGE"));

        SignalStore store = new SignalStore();
        store.update(ints(GEAR, 0, 4), 1000);
        store.update(floats(SPEED, 0, 0f), 1000);
        store.update(ints(VENDOR, 0, 9), 1000);
        store.update(ints(DOOR, 1, 0), 1000);
        store.update(ints(DOOR, 2, 1), 1000);
        check("one row per property and area", store.size() == 5);
        List<SignalStore.Row> all = store.rows(names, "", false, null);
        check("sorted by property id", all.get(0).prop == GEAR && all.get(all.size() - 1).prop == VENDOR);
        check("no snapshot: nothing changed yet", store.rows(names, "", true, null).isEmpty());
        store.update(ints(GEAR, 0, 4), 2000);
        check("same value does not count as a change", store.rows(names, "", true, null).isEmpty());
        store.update(ints(GEAR, 0, 8), 3000);
        List<SignalStore.Row> changed = store.rows(names, "", true, null);
        check("changed without snapshot", changed.size() == 1 && changed.get(0).prop == GEAR && changed.get(0).changedAtMs == 3000);

        check("filter by name", store.rows(names, "gear", false, null).size() == 1);
        check("filter by hex with 0x", store.rows(names, "0x21400123", false, null).size() == 1);
        check("filter by hex without 0x", store.rows(names, "21400123", false, null).size() == 1);
        check("filter by value", store.rows(names, "ON", false, null).size() == 1);
        check("filter matches nothing", store.rows(names, "zzzz", false, null).isEmpty());
        check("filter by decimal id", store.rows(names, Integer.toUnsignedString(GEAR), false, null).size() == 1);
        SignalStore.Row gearRow = store.rows(names, "gear", false, null).get(0);
        SignalStore.Row speedRow = store.rows(names, "PERF_VEHICLE_SPEED", false, null).get(0);
        check("updated = last change the app saw", gearRow.updatedAtMs == 3000);
        check("updated = first sight when never changed", speedRow.updatedAtMs == 1000 && speedRow.changedAtMs == 0);
        store.update(ints(GEAR, 0, 8), 3500);
        check("same value keeps the updated time", store.rows(names, "gear", false, null).get(0).updatedAtMs == 3000);
        check("access and mode cells", VhalNames.accessShort(1).equals("R") && VhalNames.accessShort(3).equals("RW") && VhalNames.accessShort(0).isEmpty()
                && VhalNames.modeShort(0).equals("static") && VhalNames.modeShort(1).equals("on change") && VhalNames.modeShort(2).equals("continuous")
                && VhalNames.modeShort(7).isEmpty());
        check("short hex for APVP/ADAPT ids", VhalNames.shortHex(102144).equals("0x18F00"));

        Set<Long> pinned = new HashSet<>();
        pinned.add(VhalCodec.Value.key(VENDOR, 0));
        List<SignalStore.Row> withPin = store.rows(names, "", false, pinned);
        check("pinned row first", withPin.get(0).prop == VENDOR && withPin.get(0).pinned && !withPin.get(1).pinned);

        // snapshot and diff
        check("no snapshot yet", !store.hasSnapshot() && store.changedSinceSnapshot() == 0);
        store.takeSnapshot(5000);
        check("snapshot taken", store.hasSnapshot() && store.snapshotAtMs() == 5000 && store.changedSinceSnapshot() == 0);
        store.update(floats(SPEED, 0, 3.5f), 6000);
        store.update(ints(DOOR, 1, 1), 6000);
        store.update(ints(0x21400999, 0, 1), 6000); // new key after the snapshot
        check("three rows differ from the snapshot", store.changedSinceSnapshot() == 3);
        List<SignalStore.Row> diff = store.rows(names, "", true, null);
        check("diff keeps only changed rows", diff.size() == 3);
        SignalStore.Row speed = null;
        for (SignalStore.Row r : diff) if (r.prop == SPEED) speed = r;
        check("diff row carries the snapshot value", speed != null && speed.snapshot.equals("0.0") && speed.display.equals("3.5") && speed.changedSnapshot);
        SignalStore.Row fresh = null;
        for (SignalStore.Row r : diff) if (r.prop == 0x21400999) fresh = r;
        check("new key has no snapshot text but counts as changed", fresh != null && fresh.snapshot == null && fresh.changedSnapshot);
        store.clearSnapshot();
        check("snapshot cleared", !store.hasSnapshot() && store.changedSinceSnapshot() == 0);

        // CSV
        store.takeSnapshot(7000);
        store.update(ints(GEAR, 0, 4), 8000);
        store.update(bad(0x11600309, 1), 8000);
        String csv = SignalCsv.build(store.rows(names, "", false, null), names, true);
        String[] lines = csv.split("\r\n");
        check("header has 22 columns", SignalCsv.HEADER.split(",").length == 22);
        check("header first", lines[0].equals(SignalCsv.HEADER));
        check("one line per row plus header", lines.length == store.size() + 1);
        boolean allWide = true;
        for (String line : lines) allWide &= line.split(",", -1).length >= 22;
        check("every line has at least 22 columns", allWide);
        String gearLine = null, vendorLine = null, badLine = null;
        for (String line : lines) {
            if (line.contains("GEAR_SELECTION")) gearLine = line;
            if (line.contains("UNKNOWN_21400123")) vendorLine = line;
            if (line.contains("0x11600309")) badLine = line;
        }
        check("named row", gearLine != null && gearLine.startsWith(Integer.toUnsignedString(GEAR) + ",0x11400400,,GLOBAL,INT32,GEAR_SELECTION,0,,READ,ON_CHANGE,INT32,4,"));
        check("vendor row gets UNKNOWN_ name", vendorLine != null);
        check("unavailable row is annotated", badLine != null && badLine.endsWith("status=1 (UNAVAILABLE)"));
        check("changed flag and previous value after a change", gearLine != null && gearLine.contains(",4,,,,true,8,"));
        check("escape quotes and commas", SignalCsv.escape("a,b").equals("\"a,b\"") && SignalCsv.escape("he said \"x\"").equals("\"he said \"\"x\"\"\"")
                && SignalCsv.escape("plain").equals("plain"));
        VhalCodec.Value secret = new VhalCodec.Value(0x11100100, 0, 0, false, 0, 0f, new int[0], new float[0]);
        SignalStore vinStore = new SignalStore();
        vinStore.update(secret, 1);
        String vinCsv = SignalCsv.build(vinStore.rows(names, "", false, null), names, false);
        check("string property is exported only as a label", vinCsv.contains("[string]"));

        // ---- SignalText (v4 Signals page)
        check("label: group prefix dropped", SignalText.label("PERF_VEHICLE_SPEED", null).equals("Vehicle speed"));
        check("label: env prefix", SignalText.label("ENV_OUTSIDE_TEMPERATURE", null).equals("Outside temperature"));
        check("label: hvac prefix", SignalText.label("HVAC_FAN_SPEED", null).equals("Fan speed"));
        check("label: no prefix, sentence case", SignalText.label("GEAR_SELECTION", null).equals("Gear selection"));
        check("label: acronym kept", SignalText.label("ABS_ACTIVE", null).equals("ABS active"));
        check("label: acronym first", SignalText.label("EV_BATTERY_LEVEL", null).equals("EV battery level"));
        check("label: vendor and unknown names give none", SignalText.label("", null).isEmpty()
                && SignalText.label("UNKNOWN_21400123", null).isEmpty() && SignalText.label(null, null).isEmpty());
        check("label: ADAPT module prefix", SignalText.label("CARINFO_DOOR_STATE", SignalText.modulePrefix("ICarInfo")).equals("Door state")
                && SignalText.label("BCM_LIGHT_MODE", SignalText.modulePrefix("IBcm")).equals("Light mode"));
        check("label: one word keeps itself", SignalText.label("PERF", null).equals("Perf"));
        check("module prefix", SignalText.modulePrefix("ICarInfo").equals("CARINFO") && SignalText.modulePrefix("Hvac").equals("HVAC"));
        check("module labels", SignalText.moduleLabel("IBcm").equals("Body: doors, lights") && SignalText.moduleLabel("ITripData").equals("Trip data")
                && SignalText.moduleLabel("IPowerMode").equals("Power mode"));
        check("was: snapshot value", SignalText.was("1").equals("was 1") && SignalText.was("OFF").equals("was OFF"));
        check("was: absent from the snapshot", SignalText.was(null).equals("new since the snapshot"));
        String longWas = SignalText.was("[1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]");
        check("was: long values cut", longWas.length() == 4 + SignalText.WAS_MAX && longWas.endsWith("\u2026"));
        check("headline: snapshot", SignalText.headline("Live from VHAL", 622, 622, "22:18", false)
                .equals("Live from VHAL \u00b7 622 signals \u00b7 snapshot at 22:18"));
        check("headline: search count", SignalText.headline("Live from APVP", 1200, 41, null, true)
                .equals("Live from APVP \u00b7 1,200 signals \u00b7 41 matches"));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
