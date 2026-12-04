package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class AppDetailTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) throws Exception {
        // real dumpsys block (Android 13 emulator, com.android.settings), plus du lines in the report's format
        String sample = new String(Files.readAllBytes(Paths.get("test/fixtures/app-detail-sample.txt")), StandardCharsets.UTF_8);
        AppDetail.Info info = AppDetail.parse(sample);
        check("marker gives package and user", "com.android.settings".equals(info.pkg) && info.user == 0);
        check("block found and version read", info.found && "11".equals(info.versionName) && info.versionCode == 30);
        check("install and update times kept as text", "2023-05-04 23:16:28".equals(info.firstInstall) && "2023-05-04 23:16:28".equals(info.lastUpdate));
        check("code path read", "/system_ext/priv-app/Settings".equals(info.codePath));
        check("user 0 installed and enabled", info.installed && !info.disabled);
        check("install permissions counted (granted only here)", info.fixed.size() > 20 && info.granted() > 20 && info.denied() == 0);
        check("permission names parsed", info.permissions.containsKey("android.permission.INTERNET") && info.permissions.get("android.permission.INTERNET"));
        check("data = user dir + de dir minus cache", info.dataBytes == (18432 + 2048 - 512) * 1024L && info.cacheBytes == 512 * 1024L);

        // disabled for this user only: user 0 disabled (enabled=3), user 11 enabled
        String disabled = "pkg com.x.app user 11\n" + "Packages:\n  Package [com.x.app] (abc):\n    versionName=2.0\n    versionCode=7 minSdk=30\n"
                + "    User 0: ceDataInode=1 installed=true hidden=false enabled=3 instant=false\n"
                + "    User 11: ceDataInode=2 installed=true hidden=false enabled=2 instant=false\n"
                + "    install permissions:\n      android.permission.CAMERA: granted=false\n";
        AppDetail.Info d = AppDetail.parse(disabled);
        check("enabled=2 for the asked user is disabled", d.disabled && d.installed && d.versionCode == 7);
        check("denied install permission counted", d.denied() == 1 && d.granted() == 0 && d.fixed.size() == 1);
        String enabled11 = "pkg com.x.app user 11\n" + "Packages:\n  Package [com.x.app] (abc):\n    versionName=2.0\n"
                + "    User 0: ceDataInode=1 installed=true hidden=false enabled=3 instant=false\n"
                + "    User 11: ceDataInode=2 installed=true hidden=false enabled=0 instant=false\n";
        check("other user's disabled state ignored", !AppDetail.parse(enabled11).disabled
                && AppDetail.parse(enabled11.replace("user 11", "user 0")).disabled);

        // runtime permissions: only the asked user's section is changeable; another user's runtime lines are ignored
        String runtime = "pkg com.x.app user 11\n" + "Packages:\n  Package [com.x.app] (abc):\n    versionName=3.0\n"
                + "    install permissions:\n      android.permission.INTERNET: granted=true\n"
                + "    User 0: ceDataInode=1 installed=true hidden=false enabled=0 instant=false\n"
                + "      runtime permissions:\n        android.permission.CAMERA: granted=true, flags=[ USER_SET]\n"
                + "    User 11: ceDataInode=2 installed=true hidden=false enabled=0 instant=false\n"
                + "      runtime permissions:\n        android.permission.ACCESS_FINE_LOCATION: granted=false\n"
                + "        android.car.permission.CAR_ENERGY: granted=true, flags=[ USER_SET]\n"
                + "    overlay paths:\n      /product/overlay/x.apk\n";
        AppDetail.Info r = AppDetail.parse(runtime);
        check("runtime map holds only the asked user's entries", r.runtime.size() == 2 && r.isRuntime("android.permission.ACCESS_FINE_LOCATION")
                && !r.isRuntime("android.permission.CAMERA") && !r.isRuntime("android.permission.INTERNET"));
        check("runtime granted flags parsed", !r.runtime.get("android.permission.ACCESS_FINE_LOCATION") && r.runtime.get("android.car.permission.CAR_ENERGY"));
        check("install permissions stay fixed", r.fixed.size() == 1 && r.fixed.get("android.permission.INTERNET") && r.permissions.size() == 3);

        // another package's block must not leak in
        String other = "pkg com.wanted user 0\nPackages:\n  Package [com.other] (x):\n    versionName=9\n    versionCode=9\n"
                + "  Package [com.wanted] (y):\n    versionName=1\n    versionCode=1\n    User 0: ceDataInode=3 installed=true hidden=false enabled=0\n";
        AppDetail.Info o = AppDetail.parse(other);
        check("only the marked package block is read", "1".equals(o.versionName) && o.versionCode == 1 && o.found);

        // not installed for this user: block missing, no data
        AppDetail.Info none = AppDetail.parse("pkg com.gone user 0\nPackages:\n  Package [com.other] (x):\n    versionName=9\n");
        check("missing package reports not found", !none.found && none.dataBytes == -1 && !none.installed);

        // command text: only safe names and users 0/11
        String cmd = AppDetail.command("/data/media/0/Android/data/com.ex5.devtool/files", "com.android.settings", 0, "7");
        check("command for a safe package", cmd != null && cmd.contains("dumpsys package com.android.settings") && cmd.contains("/data/user/0/com.android.settings/cache") && cmd.length() < 1000);
        check("command refuses injection, other users and a bad tag", AppDetail.command("/x", "com.a;reboot", 0, "7") == null
                && AppDetail.command("/x", "com.a.b", 10, "7") == null && AppDetail.command("/x", "com.a.b", 0, "7 x") == null);
        check("report name carries the tag", cmd.contains("app_detail_7.txt") && "app_detail_7.txt".equals(AppDetail.report("7")));

        // export text
        String text = AppExport.text(r, "AA:BB");
        check("export has package, user, version, signer and APK path",
              text.contains("Package: com.x.app\n") && text.contains("User: 11\n") && text.contains("Version: 3.0\n")
              && text.contains("Signer SHA-256: AA:BB\n") && text.contains("APK path: unknown\n"));
        check("export lists each permission with granted/denied and its kind",
              text.contains("  android.permission.INTERNET granted (fixed)\n") && text.contains("  android.permission.ACCESS_FINE_LOCATION denied (runtime)\n"));
        check("export without signer says unknown", AppExport.text(r, "").contains("Signer SHA-256: unknown\n"));

        // readable permission names for the switch rows
        check("permission label: known ones by meaning", "Location (precise)".equals(AppDetail.label("android.permission.ACCESS_FINE_LOCATION"))
                && "Car energy".equals(AppDetail.label("android.car.permission.CAR_ENERGY")));
        check("permission label: others from the last part", "Read thing".equals(AppDetail.label("com.x.permission.READ_THING"))
                && "Internet".equals(AppDetail.label("android.permission.INTERNET")) && "".equals(AppDetail.label(null)));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
