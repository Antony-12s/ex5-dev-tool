package com.ex5.devtool;

/** Plain-main tests (no JUnit): run with test/run.sh. Exit code 1 on any failure. */
public final class WirelessAdbTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("enable sets port 5566", WirelessAdb.enableCommand().contains("setprop service.adb.tcp.port 5566"));
        check("enable restarts adbd", WirelessAdb.enableCommand().endsWith("setprop ctl.restart adbd"));
        check("disable uses port -1", WirelessAdb.disableCommand().startsWith("setprop service.adb.tcp.port -1"));
        check("port 5566 counts as on", WirelessAdb.isEnabledFromPortProp("5566"));
        check("port -1 counts as off", !WirelessAdb.isEnabledFromPortProp("-1"));
        check("empty prop counts as off", !WirelessAdb.isEnabledFromPortProp(""));
        check("null prop counts as off", !WirelessAdb.isEnabledFromPortProp(null));
        check("garbage prop counts as off", !WirelessAdb.isEnabledFromPortProp("abc"));
        check("connect target", WirelessAdb.connectTarget("192.0.2.112").equals("192.0.2.112:5566"));
        check("persist enable sets 5566", WirelessAdb.persistEnableCommand().equals("setprop persist.adb.tcp.port 5566"));
        check("persist disable sets -1", WirelessAdb.persistDisableCommand().equals("setprop persist.adb.tcp.port -1"));
        check("persist 5555 counts as on", WirelessAdb.isEnabledFromPortProp("5555"));
        check("persist with newline counts as on", WirelessAdb.isEnabledFromPortProp("5555\n"));
        if (failures > 0) {
            System.out.println(failures + " failed");
            System.exit(1);
        }
        System.out.println("all passed");
    }
}
