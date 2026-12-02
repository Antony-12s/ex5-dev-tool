package com.ex5.devtool;

public final class MotionTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("glide starts at 0 on a new sample", Motion.glideFraction(10_000, 10_000, 1000) == 0f);
        check("glide is half way after 500 ms", Motion.glideFraction(10_500, 10_000, 1000) == 0.5f);
        check("glide clamps at 1 when the next sample is late", Motion.glideFraction(13_000, 10_000, 1000) == 1f);
        check("glide clamps at 0 for a clock step back", Motion.glideFraction(9_000, 10_000, 1000) == 0f);
        check("glide with no sample yet is the resting state", Motion.glideFraction(10_000, 0, 1000) == 1f);
        check("glide with a zero period is the resting state", Motion.glideFraction(10_000, 9_000, 0) == 1f);

        check("cpu step of 0.5 flashes", Motion.shouldFlash(3.2, 3.7, 0.5));
        check("cpu step of 0.4 does not flash", !Motion.shouldFlash(3.2, 3.6, 0.5));
        check("downward step flashes too", Motion.shouldFlash(10.0, 8.0, 0.5));
        check("unknown previous value never flashes", !Motion.shouldFlash(Double.NaN, 5.0, 0.5));
        check("unknown new value never flashes", !Motion.shouldFlash(5.0, Double.NaN, 0.5));
        check("memory 1 MB step flashes", Motion.shouldFlash(300.0, 301.0, 1.0));
        check("memory 0.5 MB step does not flash", !Motion.shouldFlash(300.0, 300.5, 1.0));

        check("changed text flashes", Motion.shouldFlash("4 (Park)", "8 (Drive)"));
        check("same text does not flash", !Motion.shouldFlash("0.00", "0.00"));
        check("first appearance does not flash", !Motion.shouldFlash(null, "0.00"));

        check("blend 0 is the first colour", Motion.blend(0xff2c2c28, 0xffff7a1a, 0f) == 0xff2c2c28);
        check("blend 1 is the second colour", Motion.blend(0xff2c2c28, 0xffff7a1a, 1f) == 0xffff7a1a);
        check("blend half way per channel", Motion.blend(0x00000000, 0xc8646464, 0.5f) == 0x64323232);
        check("blend clamps above 1", Motion.blend(0x10101010, 0x20202020, 2f) == 0x20202020);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("MotionTest OK");
    }
}
