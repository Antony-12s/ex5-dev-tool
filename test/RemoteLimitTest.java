package com.ex5.devtool;

public final class RemoteLimitTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("default is 1 h", RemoteLimit.MINUTES[RemoteLimit.stepOf(RemoteLimit.DEFAULT_MINUTES)] == 60);
        check("unknown minutes fall back to default step", RemoteLimit.MINUTES[RemoteLimit.stepOf(7)] == 60);
        check("every step round-trips", java.util.Arrays.stream(RemoteLimit.MINUTES).allMatch(m -> RemoteLimit.MINUTES[RemoteLimit.stepOf(m)] == m));
        check("label 15 min", RemoteLimit.label(15).equals("15 min"));
        check("label 1 h", RemoteLimit.label(60).equals("1 h"));
        check("label 1 h 30 min", RemoteLimit.label(90).equals("1 h 30 min"));
        check("label 2 h", RemoteLimit.label(120).equals("2 h"));
        check("label off", RemoteLimit.label(0).equals("No limit"));
        check("end time 45 min", RemoteLimit.endMs(1_000L, 45) == 1_000L + 45 * 60_000L);
        check("no limit never ends", RemoteLimit.endMs(1_000L, 0) == Long.MAX_VALUE);
        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteLimitTest OK");
    }
}
