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
