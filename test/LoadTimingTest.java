package com.ex5.devtool;

public final class LoadTimingTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("slow threshold is 8 s", LoadTiming.SLOW_AFTER_MS == 8000L);
        check("0 ms is not slow", !LoadTiming.isSlow(0));
        check("7999 ms is not slow", !LoadTiming.isSlow(7999));
        check("8000 ms is slow", LoadTiming.isSlow(8000));
        check("a minute is slow", LoadTiming.isSlow(60_000));
        check("negative elapsed is never slow", !LoadTiming.isSlow(-1));

        check("elapsed between two readings", LoadTiming.elapsed(1_000, 4_500) == 3_500);
        check("elapsed after a clock step back is 0", LoadTiming.elapsed(5_000, 4_000) == 0);

        check("full wait at the start", LoadTiming.msUntilSlow(0) == 8000);
        check("remaining wait part way", LoadTiming.msUntilSlow(2_500) == 5_500);
        check("no wait once slow", LoadTiming.msUntilSlow(9_000) == 0);
        check("full wait for a negative elapsed", LoadTiming.msUntilSlow(-5) == 8000);

        check("no countdown: slow after 8 s", LoadTiming.slowAfterMs(0) == 8000L);
        check("negative limit: slow after 8 s", LoadTiming.slowAfterMs(-1) == 8000L);
        check("countdown limit replaces 8 s", LoadTiming.slowAfterMs(90_000) == 90_000L);
        check("short countdown limit is kept", LoadTiming.slowAfterMs(3_000) == 3_000L);
        check("not slow at 8 s with a 90 s limit", !LoadTiming.isSlow(8_000, 90_000));
        check("slow at the 90 s limit", LoadTiming.isSlow(90_000, 90_000));
        check("negative elapsed never slow with a limit", !LoadTiming.isSlow(-1, 90_000));
        check("wait to the countdown limit", LoadTiming.msUntilSlow(10_000, 90_000) == 80_000);
        check("no wait past the countdown limit", LoadTiming.msUntilSlow(95_000, 90_000) == 0);
        check("full limit wait for a negative elapsed", LoadTiming.msUntilSlow(-5, 90_000) == 90_000);

        check("read-only load may be retried", LoadTiming.mayRetry(false));
        check("state-changing send is never retried", !LoadTiming.mayRetry(true));
        check("no Retry before 8 s on a read", !LoadTiming.showRetry(7_999, false));
        check("Retry after 8 s on a read", LoadTiming.showRetry(8_000, false));
        check("no Retry after 8 s on a send", !LoadTiming.showRetry(8_000, true));
        check("no Retry ever on a send", !LoadTiming.showRetry(Long.MAX_VALUE, true));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadTimingTest OK");
    }
}
