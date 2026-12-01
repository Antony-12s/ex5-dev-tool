package com.ex5.devtool;

public final class RemoteIdentityTest {
    private static int failures = 0;
    private static int passes = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++; else passes++;
    }

    public static void main(String[] args) {
        check("deviceId matches python", RemoteIdentity.deviceId("tcEXAMPLEADDRESS").equals("T7GA-PF4R"));
        check("normalize ok", "ABCD2345".equals(RemoteIdentity.normalize("abcd-2345")));
        check("normalize bad", RemoteIdentity.normalize("ABCD-01") == null);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteIdentityTest OK");
    }
}
