package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/** Plain-main tests for AutoOff, VhalCodec and SysFormat. */
public final class LiveLogicTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    // ---- tiny protobuf writer for building fake batches ----
    private static byte[] varint(long v) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        while ((v & ~0x7FL) != 0) { o.write((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
        o.write((int) v);
        return o.toByteArray();
    }
    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }
    private static byte[] tagVarint(int tag, long v) { return cat(varint((long) tag << 3), varint(v)); }
    private static byte[] tagBytes(int tag, byte[] b) { return cat(varint(((long) tag << 3) | 2), varint(b.length), b); }
    private static long zig(int n) { return ((long) n << 1) ^ (n >> 31); }
    private static byte[] floatLe(float f) { return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(f).array(); }
    private static byte[] intValue(int prop, int v) {
        return cat(tagVarint(1, prop), tagVarint(4, 0), tagBytes(5, varint(zig(v) & 0xFFFFFFFFL)), tagVarint(10, 0));
    }
    private static byte[] floatValue(int prop, float v) {
        return cat(tagVarint(1, prop), tagBytes(7, floatLe(v)), tagVarint(10, 0));
    }
    private static byte[] intVec(int prop, int... v) {
        byte[][] parts = new byte[v.length][];
        for (int i = 0; i < v.length; i++) parts[i] = varint(zig(v[i]) & 0xFFFFFFFFL);
        return cat(tagVarint(1, prop), tagBytes(5, cat(parts)), tagVarint(10, 0));
    }
    private static byte[] floatVec(int prop, float... v) {
        byte[][] parts = new byte[v.length][];
        for (int i = 0; i < v.length; i++) parts[i] = floatLe(v[i]);
        return cat(tagVarint(1, prop), tagBytes(7, cat(parts)), tagVarint(10, 0));
    }
    private static byte[] batch(byte[]... values) {
        byte[][] wrapped = new byte[values.length][];
        for (int i = 0; i < values.length; i++) wrapped[i] = tagBytes(1, tagBytes(1, values[i]));
        return cat(wrapped);
    }

    public static void main(String[] args) {
        // AutoOff
        check("cycle 15 -> 30", AutoOff.next(15) == 30);
        check("cycle 60 -> never", AutoOff.next(60) == 0);
        check("cycle never -> 15", AutoOff.next(0) == 15);
        check("cycle unknown -> default", AutoOff.next(7) == AutoOff.DEFAULT_MINUTES);
        check("label minutes", AutoOff.label(30).equals("30 min"));
        check("label never", AutoOff.label(0).equals("No auto-off"));
        check("deadline", AutoOff.deadline(1_000, 15) == 1_000 + 900_000);
        check("deadline none", AutoOff.deadline(1_000, 0) == 0);
        check("remaining", AutoOff.remainingMs(10_000, 4_000) == 6_000);
        check("remaining never negative", AutoOff.remainingMs(10_000, 99_000) == 0);
        check("remaining without deadline", AutoOff.remainingMs(0, 5) == 0);
        check("format 24:10", AutoOff.formatRemaining(24 * 60_000L + 10_000L).equals("24:10"));
        check("format rounds up", AutoOff.formatRemaining(1).equals("00:01"));
        check("format over an hour", AutoOff.formatRemaining(75 * 60_000L).equals("75:00"));
        check("due when reached", AutoOff.isDue(10_000, 10_000));
        check("due with slack", AutoOff.isDue(10_000, 8_500));
        check("not due early", !AutoOff.isDue(10_000, 5_000));
        check("not due without deadline", !AutoOff.isDue(0, 99_999));

        // VhalCodec
        List<VhalCodec.Value> values = VhalCodec.decodeBatch(batch(
                intValue(VhalCodec.GEAR_SELECTION, 4),
                floatValue(VhalCodec.SPEED, 0f),
                floatValue(VhalCodec.BATTERY_LEVEL, 15860f),
                intValue(VhalCodec.IGNITION, 4)));
        check("four values decoded", values.size() == 4);
        check("gear prop and Park", values.get(0).prop == VhalCodec.GEAR_SELECTION && values.get(0).intValue == 4 && !values.get(0).isFloat);
        check("speed is float 0", values.get(1).isFloat && values.get(1).floatValue == 0f);
        check("battery level float", values.get(2).floatValue == 15860f);
        check("ignition ON", values.get(3).intValue == 4);
        check("available when status 0", values.get(0).available());
        check("negative sint32", VhalCodec.decodeBatch(batch(intValue(1, -3))).get(0).intValue == -3);
        byte[] unavailable = cat(tagVarint(1, VhalCodec.SPEED), tagVarint(10, 1));
        VhalCodec.Value off = VhalCodec.decodeBatch(batch(unavailable)).get(0);
        check("status 1 is unavailable", !off.available());
        byte[] good = batch(intValue(VhalCodec.GEAR_SELECTION, 4), intValue(VhalCodec.CURRENT_GEAR, 8));
        byte[] cut = java.util.Arrays.copyOf(good, good.length - 3);
        check("truncated batch does not throw, keeps first value", VhalCodec.decodeBatch(cut).size() == 1);
        check("garbage gives empty", VhalCodec.decodeBatch(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF}).isEmpty());
        check("empty gives empty", VhalCodec.decodeBatch(new byte[0]).isEmpty());
        check("gear names", VhalCodec.gearName(4).equals("P") && VhalCodec.gearName(8).equals("D")
                && VhalCodec.gearName(2).equals("R") && VhalCodec.gearName(1).equals("N") && VhalCodec.gearName(0).equals("?"));
        check("ignition names", VhalCodec.ignitionName(4).equals("ON") && VhalCodec.ignitionName(9).equals("?"));
        check("battery percent from Wh", VhalCodec.batteryPercent(15860f, 49000f) == 32);
        check("battery percent clamps", VhalCodec.batteryPercent(99999f, 49000f) == 100);
        check("battery percent null without capacity", VhalCodec.batteryPercent(1f, null) == null);
        check("battery percent null for zero capacity", VhalCodec.batteryPercent(1f, 0f) == null);

        // arrays and display text
        List<VhalCodec.Value> vec = VhalCodec.decodeBatch(batch(intVec(0x21410001, 3, -1, 7), floatVec(0x21610002, 1.5f, 2.5f),
                intVec(0x11200407, 1), intVec(0x11200407, 0), intVec(0x21100100, 5), intVec(0x21400001, 42)));
        check("int vector keeps every value", vec.get(0).ints.length == 3 && vec.get(0).ints[1] == -1 && vec.get(0).ints[2] == 7);
        check("int vector display", vec.get(0).display().equals("3, -1, 7"));
        check("float vector display", vec.get(1).floats.length == 2 && vec.get(1).display().equals("1.5, 2.5"));
        check("boolean ON", vec.get(2).display().equals("ON"));
        check("boolean OFF", vec.get(3).display().equals("OFF"));
        check("string type is never decoded", vec.get(4).display().equals("[string]"));
        check("plain int32 display", vec.get(5).display().equals("42"));
        int[] many = new int[12];
        check("long vector is shortened", VhalCodec.decodeBatch(batch(intVec(0x21410001, many))).get(0).display().endsWith("… (12)"));
        check("empty vector shows a dash", VhalCodec.decodeBatch(batch(intVec(0x21410001))).get(0).display().equals("—"));
        check("unavailable text", VhalCodec.decodeBatch(batch(cat(tagVarint(1, 0x11600207), tagVarint(10, 1)))).get(0).display().equals("(unavailable)"));
        check("key separates areas", VhalCodec.Value.key(5, 1) != VhalCodec.Value.key(5, 2));

        // SysFormat
        check("bytes small", SysFormat.bytes(512).equals("512 B"));
        check("bytes GB", SysFormat.bytes(3L * 1024 * 1024 * 1024).equals("3.0 GB"));
        check("uptime minutes", SysFormat.uptime(5 * 60_000L).equals("5 min"));
        check("uptime hours", SysFormat.uptime(125 * 60_000L).equals("2 h 5 min"));
        check("uptime days", SysFormat.uptime((2 * 24 * 60 + 3 * 60) * 60_000L).equals("2 d 3 h"));
        String route = "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\n"
                + "wlan0\t0001A8C0\t00000000\t0001\t0\t0\t0\t00FFFFFF\t0\t0\t0\n"
                + "eth0.3\t00000000\t1100000A\t0003\t0\t0\t0\t00000000\t0\t0\t0\n";
        check("default route iface", "eth0.3".equals(SysFormat.defaultRouteIface(route)));
        check("no default route", SysFormat.defaultRouteIface("Iface\tDestination\nwlan0\t0001A8C0\n") == null);
        check("null route text", SysFormat.defaultRouteIface(null) == null);
        check("iface label wifi", SysFormat.ifaceLabel("wlan0").startsWith("Wi-Fi"));
        check("iface label eth", SysFormat.ifaceLabel("eth0.3").startsWith("In-car Ethernet"));
        check("iface label null", SysFormat.ifaceLabel(null).equals("not found"));
        check("EX5 token e245", SysFormat.isEx5("antora1000_e245_plus"));
        check("EM-i p145 is not EX5", !SysFormat.isEx5("starray_p145_j1"));
        check("e2450 is not the token", !SysFormat.isEx5("foo_e2450_bar"));
        check("emulator is not EX5", !SysFormat.isEx5("generic_x86_64"));
        check("ago seconds", SysFormat.ago(3_000).equals("3 s"));
        check("ago minutes", SysFormat.ago(125_000).equals("2 min"));
        check("ago hours", SysFormat.ago(7_300_000).equals("2 h"));
        check("ago never negative", SysFormat.ago(-5).equals("0 s"));
        check("kmh", SysFormat.kmh(10f).equals("36 km/h"));

        check("iface kind wifi", SysFormat.ifaceKind("wlan0").equals("Wi-Fi"));
        check("iface kind eth", SysFormat.ifaceKind("eth0.3").equals("In-car Ethernet"));
        check("iface kind other keeps name", SysFormat.ifaceKind("tun0").equals("tun0"));
        check("iface kind null", SysFormat.ifaceKind(null).equals("not found"));
        long up = 108 * 60_000L;
        check("system status live", SysFormat.systemStatus(up, true, null, false, 0).equals("Up 1 h 48 min · all readings live, updated every second"));
        check("system status starting", SysFormat.systemStatus(up, false, null, false, 0).equals("Up 1 h 48 min · starting…"));
        check("system status error", SysFormat.systemStatus(up, false, "GMW refused", false, 0).startsWith("Up 1 h 48 min · could not read"));
        check("system note: none while fine", SysFormat.systemNote(false, null) == null);
        check("system note: slow first read", SysFormat.SYS_SLOW.equals(SysFormat.systemNote(true, null)));
        check("system note: failed read says why and that it tries again", SysFormat.systemNote(false, "GMW refused").equals("Could not read system stats (GMW refused) \u00b7 trying again"));
        check("system note: failure wins over slow", SysFormat.systemNote(true, "GMW not reachable").startsWith("Could not read system stats"));
        check("system status low storage leads", SysFormat.systemStatus(up, true, null, true, (long) (1.2 * (1L << 30))).equals("Storage almost full · 1.2 GB free · up 1 h 48 min"));

        // AdbText (ADB page v4)
        check("adb status off", AdbText.status(false, true, false, 0).equals("Wireless ADB is off"));
        check("adb status off no gmw", AdbText.status(false, false, false, 0).endsWith("root helper not found"));
        check("adb status minutes floor", AdbText.status(true, true, true, 14 * 60_000L + 32_000L).equals("Wireless ADB is on · turns off in 14 min"));
        check("adb status under a minute", AdbText.status(true, true, true, 20_000L).endsWith("under a minute"));
        check("adb status at zero", AdbText.status(true, true, true, 0).endsWith("turning off…"));
        check("adb status never", AdbText.status(true, true, false, 0).endsWith("no auto-off"));
        List<String[]> rec = AdbText.recent("22:21:05 · a\n22:20:55 · ✓ b · c\nbroken line\n22:00:00 · d", 3);
        check("recent limited", rec.size() == 3);
        check("recent time HH:mm", rec.get(0)[0].equals("22:21") && rec.get(0)[1].equals("a"));
        check("recent keeps inner separators", rec.get(1)[1].equals("✓ b · c"));
        check("recent unstamped line", rec.get(2)[0].isEmpty() && rec.get(2)[1].equals("broken line"));
        check("recent empty", AdbText.recent("", 5).isEmpty() && AdbText.recent(null, 5).isEmpty());
        check("recent max 0", AdbText.recent("22:21:05 · a", 0).isEmpty());
        check("tone ok", AdbText.tone("✓ probed") == AdbText.TONE_OK);
        check("tone bad", AdbText.tone("on · failed (x)") == AdbText.TONE_BAD);
        check("tone warn", AdbText.tone("? probe saw no change") == AdbText.TONE_WARN);
        check("tone plain", AdbText.tone("Watchdog off") == AdbText.TONE_PLAIN);

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
