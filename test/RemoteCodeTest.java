package com.ex5.devtool;

public final class RemoteCodeTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        long t = 5_000_000L;
        RemoteCode rc = new RemoteCode();
        String c = rc.current(t);
        check("code is 6 digits", c.matches("[0-9]{6}"));
        check("code stable within ttl", rc.current(t + 44_999).equals(c));
        check("expiresInMs counts down", rc.expiresInMs(t + 15_000) == 30_000);
        check("consume right code", rc.consume(c, t + 1000));
        check("replay rejected", !rc.consume(c, t + 1001) || !rc.current(t + 1001).equals(c));
        String c2 = rc.current(t + 1002);
        check("new code after consume", c2.matches("[0-9]{6}"));
        String wrong = c2.equals("000000") ? "111111" : "000000";
        check("wrong code rejected", !rc.consume(wrong, t + 2000));
        check("right code still works after a wrong one", rc.consume(c2, t + 2001));
        String c3 = rc.current(t + 2002);
        check("expired code rejected", !rc.consume(c3, t + 2002 + 45_000));
        boolean regenerated = false;
        for (int i = 0; i < 20 && !regenerated; i++) {
            RemoteCode r = new RemoteCode();
            String a = r.current(t);
            r.current(t + 45_000);
            regenerated = r.expiresInMs(t + 45_000) == 45_000 && !r.current(t + 45_000).equals(a);
        }
        check("new code generated after expiry", regenerated);
        String c4 = rc.current(t + 100_000);
        check("code valid just before 45 s", rc.consume(c4, t + 100_000 + 44_999));
        String c5 = rc.current(t + 200_000);
        check("non-digit input rejected", !rc.consume("12345a", t + 200_001));
        check("5 digit input rejected", !rc.consume(c5.substring(1), t + 200_001));
        check("7 digit input rejected", !rc.consume(c5 + "0", t + 200_001));
        check("null rejected", !rc.consume(null, t + 200_001));
        check("code still valid after bad input", rc.consume(c5, t + 200_002));

        check("sweep full", RemoteCode.sweepDegrees(45_000) == 360f);
        check("sweep half", RemoteCode.sweepDegrees(22_500) == 180f);
        check("sweep clamps", RemoteCode.sweepDegrees(-5) == 0f && RemoteCode.sweepDegrees(99_000) == 360f);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteCodeTest OK");
    }
}
