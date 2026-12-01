package com.ex5.devtool;

/** Plain-main tests (no JUnit): run with test/run.sh. Exit code 1 on any failure. */
public final class WatchdogTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("down count grows while the listener is down", Watchdog.nextDownChecks(0, false) == 1
                && Watchdog.nextDownChecks(1, false) == 2);
        check("down count resets when the listener answers", Watchdog.nextDownChecks(5, true) == 0);

        check("no revive when the session is not watched", !Watchdog.shouldRevive(false, false, 9, 1_000_000L, 0));
        check("no revive while the listener answers", !Watchdog.shouldRevive(true, true, 9, 1_000_000L, 0));
        check("one failed probe is not enough", !Watchdog.shouldRevive(true, false, 1, 1_000_000L, 0));
        check("two failed probes revive", Watchdog.shouldRevive(true, false, 2, 1_000_000L, 0));
        long last = 1_000_000L;
        check("cooldown blocks a second revive 30 s later",
                !Watchdog.shouldRevive(true, false, 2, last + 30_000L, last));
        check("revive allowed again after the cooldown",
                Watchdog.shouldRevive(true, false, 2, last + Watchdog.REVIVE_COOLDOWN_MS, last));

        check("boot: watchdog off does nothing", Watchdog.bootAction(false, true, 0, 5) == Watchdog.BootAction.NONE);
        check("boot: no watched session does nothing", Watchdog.bootAction(true, false, 0, 5) == Watchdog.BootAction.NONE);
        check("boot: watched session resumes", Watchdog.bootAction(true, true, 100, 5) == Watchdog.BootAction.RESUME);
        check("boot: session without timer resumes", Watchdog.bootAction(true, true, 0, 5) == Watchdog.BootAction.RESUME);
        check("boot: timer passed while off closes the session", Watchdog.bootAction(true, true, 100, 100) == Watchdog.BootAction.EXPIRED);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("WatchdogTest OK");
    }
}
