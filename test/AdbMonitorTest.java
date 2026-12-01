package com.ex5.devtool;

import java.util.List;

public final class AdbMonitorTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        String report = "A=31625\nC=3 /system/bin/app_process /system/bin com.eucalyptussoftware.svc.RootMain 1110132 /data/user/11/com.eucalyptussoftware.svc/files\n"
                + "C=40 /system/bin/app_process /system/bin com.eucalyptussoftware.svc.RootJobMain 1110132\n";
        AdbMonitor.Sample s = AdbMonitor.parse(report);
        check("parses adbd pid", s != null && s.adbdPid == 31625);
        check("merges per package", s.conns.size() == 2 && s.conns.get(0).count == 40);
        check("total counts all connections", s.total() == 43);
        check("empty report with pid", AdbMonitor.parse("A=123\n").total() == 0);
        check("adbd missing gives pid 0", AdbMonitor.parse("A=\n").adbdPid == 0);
        check("garbage is not a report", AdbMonitor.parse("hello") == null && AdbMonitor.parse(null) == null);
        check("bad count ignored", AdbMonitor.parse("A=1\nC=x foo\n").total() == 0);
        check("name falls back to binary", AdbMonitor.nameOf("/system/bin/sh -c x").equals("sh"));

        AdbMonitor.State st = new AdbMonitor.State();
        List<String> first = AdbMonitor.events(st, s, 1_000_000L);
        check("first sample logs clients, no restart", first.size() == 1 && first.get(0).contains("(heavy)") && !first.get(0).contains("RESTART"));
        check("same sample again is silent", AdbMonitor.events(st, s, 1_000_000L + 120_000L).isEmpty());
        AdbMonitor.Sample restarted = AdbMonitor.parse(report.replace("A=31625", "A=40000"));
        List<String> after = AdbMonitor.events(st, restarted, 1_000_000L + 130_000L);
        check("pid change logs a restart", after.size() == 1 && after.get(0).equals("RESTART adbd pid 31625 -> 40000"));
        List<String> gone = AdbMonitor.events(st, AdbMonitor.parse("A=\n"), 1_000_000L + 140_000L);
        check("adbd gone is logged", gone.size() == 1 && gone.get(0).startsWith("GONE"));
        AdbMonitor.State st2 = new AdbMonitor.State();
        AdbMonitor.Sample light = AdbMonitor.parse("A=5\nC=1 com.foo.bar\n");
        AdbMonitor.events(st2, light, 0);
        check("new client inside the gap is held back", AdbMonitor.events(st2, AdbMonitor.parse("A=5\nC=1 com.foo.bar\nC=1 com.baz.qux\n"), 10_000).isEmpty());
        check("new client after the gap is logged", AdbMonitor.events(st2, AdbMonitor.parse("A=5\nC=1 com.foo.bar\nC=1 com.baz.qux\n"), 70_000).size() == 1);

        String cmd = AdbMonitor.command("/data/media/11/Android/data/com.ex5.devtool/files/monitor.txt");
        check("command fits GMW limit", cmd != null && cmd.getBytes().length < 1000);
        check("command is read-only (no restart/kill/setprop)", !cmd.contains("setprop") && !cmd.contains("kill") && !cmd.contains("ctl."));
        check("bad path refused", AdbMonitor.command("/x; rm -rf /") == null);

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("AdbMonitorTest OK");
    }
}
