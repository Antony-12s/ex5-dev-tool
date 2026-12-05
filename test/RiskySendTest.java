package com.ex5.devtool;

public final class RiskySendTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        RiskySend s = new RiskySend();
        check("idle: both may start", s.mayStart(RiskySend.ADBD) && s.mayStart(RiskySend.REBOOT) && !s.busy());

        // one risky command at a time
        check("adbd starts", s.start(RiskySend.ADBD));
        check("adbd in flight: adbd off", !s.mayStart(RiskySend.ADBD));
        check("adbd in flight: reboot off", !s.mayStart(RiskySend.REBOOT));
        check("reboot cannot start while adbd is out", !s.start(RiskySend.REBOOT) && !s.inFlight(RiskySend.REBOOT));
        check("active row is adbd", s.activeRow() == RiskySend.ADBD);

        // adbd line: SLOW_SEND only before GMW answered, then waiting for ADB (also before 8 s)
        check("adbd before 8 s: line unchanged", s.line(RiskySend.ADBD, false) == null);
        check("adbd slow, no answer: SLOW_SEND", LoadPlan.SLOW_SEND.equals(s.line(RiskySend.ADBD, true)));
        s.accepted(RiskySend.ADBD);
        check("adbd accepted: waiting for ADB", RiskySend.WAITING_ADB.equals(s.line(RiskySend.ADBD, false)));
        check("adbd accepted and slow: still waiting for ADB", RiskySend.WAITING_ADB.equals(s.line(RiskySend.ADBD, true)));
        check("adbd accepted: still busy", s.busy() && !s.mayStart(RiskySend.REBOOT));
        s.done(RiskySend.ADBD);
        check("adbd done: both back", s.mayStart(RiskySend.ADBD) && s.mayStart(RiskySend.REBOOT));
        check("adbd done: no line", s.line(RiskySend.ADBD, true) == null && s.activeRow() == -1);

        // a refused reboot comes back
        check("reboot starts", s.start(RiskySend.REBOOT));
        check("reboot in flight: adbd off", !s.mayStart(RiskySend.ADBD) && !s.start(RiskySend.ADBD));
        check("reboot slow, no answer: SLOW_SEND", LoadPlan.SLOW_SEND.equals(s.line(RiskySend.REBOOT, true)));
        s.done(RiskySend.REBOOT);
        check("refused reboot: reboot back", s.mayStart(RiskySend.REBOOT) && !s.rebootSent());

        // an accepted reboot is never re-armed
        check("reboot starts again", s.start(RiskySend.REBOOT));
        s.accepted(RiskySend.REBOOT);
        check("accepted reboot: no adbd-style line", s.line(RiskySend.REBOOT, true) == null);
        s.done(RiskySend.REBOOT);
        check("accepted reboot: reboot stays off", !s.mayStart(RiskySend.REBOOT) && !s.start(RiskySend.REBOOT));
        check("accepted reboot: flag set, nothing in flight", s.rebootSent() && !s.busy());
        check("accepted reboot: adbd still works", s.mayStart(RiskySend.ADBD));

        // an accept for a row that is not out changes nothing
        RiskySend t = new RiskySend();
        t.accepted(RiskySend.REBOOT);
        check("stray accept ignored", !t.rebootSent() && t.mayStart(RiskySend.REBOOT));

        if (failures > 0) {
            System.out.println(failures + " failures");
            System.exit(1);
        }
    }
}
