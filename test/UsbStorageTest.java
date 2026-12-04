package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** UsbStorage parsing uses text captured from the car (2026-12-04); scripts must match tools/mock_gmw.py. */
public final class UsbStorageTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    private static final String UUID = "00000000-1111-4222-8333-444444444444";
    private static final String DIR = "/data/media/11/Android/data/com.ex5.devtool/files";

    public static void main(String[] args) throws Exception {
        UsbStorage.Report none = UsbStorage.parse("adoptable false\nprivate mounted null\nemulated;0 mounted null\nemulated;11 mounted null\n");
        check("no disk = NO_DRIVE", none.state() == UsbStorage.State.NO_DRIVE);

        UsbStorage.Report off = UsbStorage.parse("adoptable false\ndisk:8,128\nprivate mounted null\npublic:8,129 mounted 1234-ABCD\nemulated;0 mounted null\n");
        check("disk with adoptable off", off.state() == UsbStorage.State.ADOPTABLE_OFF);
        check("portable volume uuid read", "1234-ABCD".equals(off.publicUuid) && off.privateUuid == null);

        UsbStorage.Report plain = UsbStorage.parse("adoptable true\ndisk:8,128\nprivate mounted null\npublic:8,129 mounted 1234-ABCD\n");
        check("disk with adoptable on = PLAIN_DRIVE", plain.state() == UsbStorage.State.PLAIN_DRIVE && plain.disks.get(0).equals("disk:8,128"));

        String ready = "adoptable true\ndisk:8,128\nprivate mounted null\nprivate:8,130 mounted " + UUID + "\nemulated;0 mounted null\n"
                + "/dev/block/dm-11  28972800  512940  28459860   2% /mnt/expand/" + UUID + "\n"
                + "package:/mnt/expand/" + UUID + "/app/~~ewYKnAvEvg-m8D13WfGVow==/com.vivaldi.browser-3I_RWmeNtYldNVzx_aaNNg==/base.apk=com.vivaldi.browser\n";
        UsbStorage.Report r = UsbStorage.parse(ready);
        check("adopted volume = READY", r.state() == UsbStorage.State.READY && UUID.equals(r.privateUuid));
        check("drive sizes in KiB", r.totalKb == 28972800L && r.usedKb == 512940L && r.freeKb == 28459860L);
        check("app on drive found", UUID.equals(r.appsOnDrive.get("com.vivaldi.browser")) && r.appsOnDrive.size() == 1);
        check("unmounted adopted volume", UsbStorage.parse(ready.replace("mounted " + UUID, "unmounted " + UUID)).state() == UsbStorage.State.NOT_MOUNTED);
        String car = ready.replace("/dev/block/dm-11  28972800  512940  28459860   2% /mnt/expand/" + UUID,
                "/dev/block/dm-11  28972800 514612  28458188   2% /data_mirror/data_de/" + UUID);
        check("car df names the drive by its data_mirror bind", UsbStorage.parse(car).totalKb == 28972800L && UsbStorage.parse(car).freeKb == 28458188L);
        check("df line of another uuid is ignored", UsbStorage.parse(ready.replace("2% /mnt/expand/" + UUID, "2% /mnt/expand/0000aaaa-1111-2222-3333-444455556666")).totalKb == -1);
        check("internal df line is not the drive", UsbStorage.parse("/dev/block/sda24  17156096  8416640   8739456  50% /data\n").totalKb == -1);
        check("garbage gives an empty report", UsbStorage.parse("sm: not found\n").state() == UsbStorage.State.NO_DRIVE && UsbStorage.parse(null).disks.isEmpty());

        check("disk id validation", UsbStorage.isDiskId("disk:8,128") && !UsbStorage.isDiskId("disk:8,128;reboot") && !UsbStorage.isDiskId(null));
        check("uuid validation", UsbStorage.isUuid(UUID) && UsbStorage.isUuid("1234-ABCD") && !UsbStorage.isUuid("x; reboot") && !UsbStorage.isUuid("internal"));
        check("partition command", "(sm partition disk:8,128 private) </dev/null >/dev/null 2>&1 &".equals(UsbStorage.partitionCommand("disk:8,128")));
        check("partition refuses a bad id", UsbStorage.partitionCommand("disk:8,128 private; reboot") == null);
        check("move command", UsbStorage.moveCommand(DIR, "com.vivaldi.browser", UUID, "123") != null && UsbStorage.moveCommand(DIR, "com.vivaldi.browser", "internal", "123") != null);
        check("move refuses bad target and name", UsbStorage.moveCommand(DIR, "com.vivaldi.browser", "x;reboot", "1") == null && UsbStorage.moveCommand(DIR, "a b", UUID, "1") == null);
        check("forget refuses a bad uuid", UsbStorage.forgetCommand("a;b") == null && ("sm forget " + UUID).equals(UsbStorage.forgetCommand(UUID)));
        check("move result", UsbStorage.moveSucceeded("Success\n") && !UsbStorage.moveSucceeded("Failure [INSTALL_FAILED_INVALID_INSTALL_LOCATION]"));

        UsbStorage.State R = UsbStorage.State.READY;
        check("park is required", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.vivaldi.browser", false, false, false, R) == UsbStorage.Verdict.DENY_NOT_PARKED);
        check("normal app moves when parked", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.vivaldi.browser", false, false, true, R) == UsbStorage.Verdict.OK);
        check("Dev Tool never moves", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.ex5.devtool", false, true, true, R) == UsbStorage.Verdict.DENY_SELF);
        check("system apps never move", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.android.settings", true, false, true, R) == UsbStorage.Verdict.DENY_SYSTEM);
        check("root services never move", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.eucalyptussoftware.svc", false, false, true, R) == UsbStorage.Verdict.DENY_ROOT_SERVICE);
        check("no move without a ready drive", UsbStorage.check(UsbStorage.Action.MOVE_TO_USB, "com.vivaldi.browser", false, false, true, UsbStorage.State.PLAIN_DRIVE) == UsbStorage.Verdict.DENY_NOT_READY);
        check("move back is allowed for a normal app", UsbStorage.check(UsbStorage.Action.MOVE_BACK, "com.vivaldi.browser", false, false, true, R) == UsbStorage.Verdict.OK);
        check("set up only on a plain drive", UsbStorage.check(UsbStorage.Action.SET_UP, null, false, false, true, UsbStorage.State.PLAIN_DRIVE) == UsbStorage.Verdict.OK
                && UsbStorage.check(UsbStorage.Action.SET_UP, null, false, false, true, R) == UsbStorage.Verdict.DENY_NOT_READY);
        check("move finished only with a result line", !UsbStorage.moveFinished("") && !UsbStorage.moveFinished(null) && !UsbStorage.moveFinished("  \n")
                && UsbStorage.moveFinished("Success\n") && UsbStorage.moveFinished("Failure [MOVE_FAILED_DOESNT_EXIST]"));
        check("hold for erase and undo only", UsbStorage.needsHold(UsbStorage.Action.SET_UP) && UsbStorage.needsHold(UsbStorage.Action.UNDO) && !UsbStorage.needsHold(UsbStorage.Action.MOVE_TO_USB));

        String status = UsbStorage.statusCommand(DIR, "179630993012345");
        String move = UsbStorage.moveCommand(DIR, "com.vivaldi.browser", UUID, "179630993012345");
        check("scripts fit GMW (1000 bytes)", status.length() < 1000 && move.length() < 1000);
        String mock = new String(Files.readAllBytes(Paths.get("tools/mock_gmw.py")), StandardCharsets.UTF_8);
        check("status script matches the mock template", mock.contains(status.replace(DIR, "{D}").replace("179630993012345", "{T}")));
        check("move script matches the mock template", mock.contains(move.replace(DIR, "{D}").replace("179630993012345", "{T}").replace("com.vivaldi.browser", "{P}").replace(UUID, "{V}")));
        check("partition script matches the mock template", mock.contains(UsbStorage.partitionCommand("disk:8,128").replace("disk:8,128", "{K}")));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
