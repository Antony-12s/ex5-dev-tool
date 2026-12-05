package com.ex5.devtool;

public final class LoadCountdownMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("zero is 0:00", LoadCountdownMath.format(0).equals("0:00"));
        check("seconds round down", LoadCountdownMath.format(999).equals("0:00") && LoadCountdownMath.format(1000).equals("0:01"));
        check("23 s is 0:23", LoadCountdownMath.format(23_400).equals("0:23"));
        check("90 s is 1:30", LoadCountdownMath.format(90_000).equals("1:30"));
        check("seconds are two digits", LoadCountdownMath.format(65_000).equals("1:05"));
        check("minutes keep counting past an hour", LoadCountdownMath.format(3_725_000).equals("62:05"));
        check("negative time shows 0:00", LoadCountdownMath.format(-5_000).equals("0:00"));

        check("fraction half way", LoadCountdownMath.fraction(45_000, 90_000) == 0.5f);
        check("fraction clamps at 1 past the limit", LoadCountdownMath.fraction(200_000, 90_000) == 1f);
        check("fraction is 0 without a limit", LoadCountdownMath.fraction(10_000, 0) == 0f);
        check("fraction is 0 for a clock step back", LoadCountdownMath.fraction(-1_000, 90_000) == 0f);
        check("sweep is 360 at the limit", LoadCountdownMath.sweepDegrees(90_000, 90_000) == 360f);
        check("sweep a quarter", LoadCountdownMath.sweepDegrees(22_500, 90_000) == 90f);

        check("over limit at the limit", LoadCountdownMath.overLimit(90_000, 90_000));
        check("not over limit before it", !LoadCountdownMath.overLimit(89_999, 90_000));
        check("never over an unknown limit", !LoadCountdownMath.overLimit(1_000_000, 0));

        check("frame key same within a quarter degree and a second",
                LoadCountdownMath.frameKey(10_020, 90_000) == LoadCountdownMath.frameKey(10_030, 90_000));
        check("frame key changes when the ring moves a quarter degree",
                LoadCountdownMath.frameKey(10_000, 90_000) != LoadCountdownMath.frameKey(10_070, 90_000));
        check("frame key changes when the second changes without a limit",
                LoadCountdownMath.frameKey(999, 0) != LoadCountdownMath.frameKey(1_000, 0));
        check("frame key at the limit differs from a second later (time keeps counting)",
                LoadCountdownMath.frameKey(90_000, 90_000) != LoadCountdownMath.frameKey(91_000, 90_000));

        check("description with a limit", LoadCountdownMath.describe(23_000, 90_000).equals("Elapsed 0:23 of up to 1:30"));
        check("description without a limit", LoadCountdownMath.describe(5_000, 0).equals("Elapsed 0:05"));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadCountdownMathTest OK");
    }
}
