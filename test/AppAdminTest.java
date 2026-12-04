package com.ex5.devtool;

import java.util.ArrayList;
import java.util.List;

public final class AppAdminTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    private static VhalCodec.Value val(int prop, int status, int i, float f) {
        return new VhalCodec.Value(prop, 0, status, false, i, f, new int[] {i}, new float[] {f});
    }

    public static void main(String[] args) {
        check("clear data command", "pm clear --user 11 com.a.b".equals(AppAdmin.clearDataCommand(11, "com.a.b")));
        check("disable command", "pm disable-user --user 11 com.a.b".equals(AppAdmin.disableCommand(11, "com.a.b")));
        check("enable command", "pm enable --user 0 com.a.b".equals(AppAdmin.enableCommand(0, "com.a.b")));
        check("injection refused", AppAdmin.clearDataCommand(11, "com.a;reboot") == null && AppAdmin.disableCommand(-1, "com.a.b") == null);
        check("adbd and reboot text", "setprop ctl.restart adbd".equals(AppAdmin.restartAdbdCommand()) && "reboot".equals(AppAdmin.rebootCommand()));

        check("clear needs park + pin", AppAdmin.needsPark(AppAdmin.Action.CLEAR_DATA) && AppAdmin.needsPin(AppAdmin.Action.CLEAR_DATA));
        check("enable needs neither", !AppAdmin.needsPark(AppAdmin.Action.ENABLE) && !AppAdmin.needsPin(AppAdmin.Action.ENABLE));
        check("force stop keeps owner rule (no park)", !AppAdmin.needsPark(AppAdmin.Action.FORCE_STOP));

        AppAdmin.Verdict v;
        v = AppAdmin.check(AppAdmin.Action.CLEAR_DATA, "com.a.b", false, false, true);
        check("clear while parked ok", v == AppAdmin.Verdict.OK);
        v = AppAdmin.check(AppAdmin.Action.CLEAR_DATA, "com.a.b", false, false, false);
        check("clear while driving refused", v == AppAdmin.Verdict.DENY_NOT_PARKED);
        v = AppAdmin.check(AppAdmin.Action.CLEAR_DATA, "com.ex5.devtool", false, true, true);
        check("own app refused", v == AppAdmin.Verdict.DENY_SELF);
        v = AppAdmin.check(AppAdmin.Action.DISABLE, "com.android.systemui", true, false, true);
        check("system disable refused even parked", v == AppAdmin.Verdict.DENY_SYSTEM_DISABLE);
        v = AppAdmin.check(AppAdmin.Action.CLEAR_DATA, "com.android.systemui", true, false, true);
        check("system clear data allowed (warning + pin)", v == AppAdmin.Verdict.OK && AppAdmin.needsSystemWarning(AppAdmin.Action.CLEAR_DATA, true));
        v = AppAdmin.check(AppAdmin.Action.ENABLE, "com.a.b", false, false, false);
        check("enable while driving ok", v == AppAdmin.Verdict.OK);
        v = AppAdmin.check(AppAdmin.Action.REBOOT, null, false, false, false);
        check("reboot refused when not parked", v == AppAdmin.Verdict.DENY_NOT_PARKED);
        v = AppAdmin.check(AppAdmin.Action.RESTART_ADBD, null, false, false, true);
        check("restart adbd parked ok", v == AppAdmin.Verdict.OK);
        v = AppAdmin.check(AppAdmin.Action.DISABLE, "bad name", false, false, true);
        check("bad name refused", v == AppAdmin.Verdict.DENY_BAD_NAME);

        check("used percent", AppAdmin.usedPercent(1000, 50) == 95 && AppAdmin.usedPercent(0, 0) == 0 && AppAdmin.usedPercent(1000, 5000) == 0);
        List<AppAdmin.Seg> parts = new ArrayList<>();
        parts.add(new AppAdmin.Seg("Apps", 300));
        parts.add(new AppAdmin.Seg("Data", 400));
        parts.add(new AppAdmin.Seg("Zero", 0));
        List<AppAdmin.Seg> bar = AppAdmin.storageSegments(1000, 200, parts);
        long sum = 0; for (AppAdmin.Seg s : bar) sum += s.bytes;
        check("segments sum to total, zero dropped", sum == 1000 && bar.size() == 4);
        check("rest becomes Other then Free", "Other".equals(bar.get(2).name) && bar.get(2).bytes == 100 && "Free".equals(bar.get(3).name) && bar.get(3).bytes == 200);
        parts.clear(); parts.add(new AppAdmin.Seg("Apps", 900));
        bar = AppAdmin.storageSegments(1000, 500, parts);
        check("parts larger than used are clamped", bar.get(0).bytes == 500 && "Free".equals(bar.get(1).name) && bar.size() == 2);
        check("unknown total gives no segments", AppAdmin.storageSegments(0, 0, parts).isEmpty());
        parts.clear(); parts.add(new AppAdmin.Seg("Apps", 100)); parts.add(new AppAdmin.Seg("App data", 300));
        bar = AppAdmin.storageSegments(1000, 400, parts, "System & other");
        check("remainder takes the caller's label", bar.size() == 4 && "System & other".equals(bar.get(2).name) && bar.get(2).bytes == 200
                && "Free".equals(bar.get(3).name) && bar.get(3).bytes == 400);
        bar = AppAdmin.storageSegments(1000, 400, new ArrayList<>(), "Used");
        check("nothing measured yet: all used space is the remainder", bar.size() == 2 && "Used".equals(bar.get(0).name) && bar.get(0).bytes == 600);

        // removal, copy and permission actions
        check("keep-data uninstall command", "pm uninstall -k --user 11 com.a.b".equals(AppAdmin.uninstallKeepCommand(11, "com.a.b")));
        check("keep-data uninstall refuses injection", AppAdmin.uninstallKeepCommand(11, "com.a;reboot") == null);
        String clean = AppAdmin.cleanUninstallCommand("com.a.b");
        check("clean uninstall covers both users, the shared folders and runs in the background",
              clean.contains("pm uninstall --user 0 com.a.b;") && clean.contains("pm uninstall --user 11 com.a.b;")
              && clean.contains("/data/media/0/Android/data/com.a.b") && clean.contains("/data/media/11/Android/obb/com.a.b")
              && clean.endsWith("&") && clean.length() < 1000);
        check("clean uninstall refuses unsafe names", AppAdmin.cleanUninstallCommand("com.a/../x") == null && AppAdmin.cleanUninstallCommand("com.a;id") == null);
        check("clean uninstall needs gear P, hold, PIN", AppAdmin.needsPark(AppAdmin.Action.CLEAN_UNINSTALL) && AppAdmin.needsHold(AppAdmin.Action.CLEAN_UNINSTALL)
              && AppAdmin.needsPin(AppAdmin.Action.CLEAN_UNINSTALL) && !AppAdmin.needsHold(AppAdmin.Action.UNINSTALL_KEEP));
        check("keep-data uninstall needs gear P and PIN, no hold", AppAdmin.needsPark(AppAdmin.Action.UNINSTALL_KEEP) && AppAdmin.needsPin(AppAdmin.Action.UNINSTALL_KEEP)
              && !AppAdmin.needsHold(AppAdmin.Action.UNINSTALL_KEEP));
        check("grant and revoke need PIN, not gear P", !AppAdmin.needsPark(AppAdmin.Action.GRANT) && !AppAdmin.needsPark(AppAdmin.Action.REVOKE)
              && AppAdmin.needsPin(AppAdmin.Action.GRANT));
        v = AppAdmin.check(AppAdmin.Action.UNINSTALL_KEEP, "com.a.b", false, false, false);
        check("uninstall while driving refused", v == AppAdmin.Verdict.DENY_NOT_PARKED);
        v = AppAdmin.check(AppAdmin.Action.CLEAN_UNINSTALL, "com.android.systemui", true, false, true);
        check("system app cannot be uninstalled", v == AppAdmin.Verdict.DENY_SYSTEM_REMOVE);
        v = AppAdmin.check(AppAdmin.Action.CLEAN_UNINSTALL, "com.ex5.devtool", false, true, true);
        check("Dev Tool cannot uninstall itself", v == AppAdmin.Verdict.DENY_SELF);
        v = AppAdmin.check(AppAdmin.Action.GRANT, "com.a.b", false, false, false);
        check("grant allowed while driving (not gear-gated)", v == AppAdmin.Verdict.OK);
        v = AppAdmin.check(AppAdmin.Action.REVOKE, "com.android.systemui", true, false, false);
        check("revoke on a system app allowed", v == AppAdmin.Verdict.OK);

        DriveState drive = new DriveState();
        check("unknown before the stream", !drive.parked() && "Gear unknown".equals(drive.describe()));
        drive.onConnected(true);
        drive.onValue(val(VhalCodec.GEAR_SELECTION, 0, 4, 0f));
        check("gear P without speed counts as parked", drive.parked());
        drive.onValue(val(VhalCodec.SPEED, 0, 0, 5.0f));
        check("moving is not parked", !drive.parked() && "Gear P · 18 km/h".equals(drive.describe()));
        drive.onValue(val(VhalCodec.SPEED, 0, 0, 0f));
        check("stopped in P is parked", drive.parked());
        drive.onValue(val(VhalCodec.GEAR_SELECTION, 0, 8, 0f));
        check("gear D is not parked", !drive.parked());
        drive.onValue(val(VhalCodec.GEAR_SELECTION, 0, 4, 0f));
        drive.onValue(val(VhalCodec.GEAR_SELECTION, 2, 8, 0f));
        check("unavailable value is ignored", drive.parked());
        drive.onConnected(false);
        check("stream lost clears parked", !drive.parked() && "Gear unknown".equals(drive.describe()));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
