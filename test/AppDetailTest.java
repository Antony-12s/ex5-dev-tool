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
        check("user 0 installed and enabled", info.installed && !info.disabled);
        check("permissions counted (granted only here)", info.granted() > 20 && info.denied() == 0);
        check("permission names parsed", info.permissions.containsKey("android.permission.INTERNET") && info.permissions.get("android.permission.INTERNET"));
        check("data = user dir + de dir minus cache", info.dataBytes == (18432 + 2048 - 512) * 1024L && info.cacheBytes == 512 * 1024L);

        // disabled for this user only: user 0 disabled (enabled=3), user 11 enabled
        String disabled = "pkg com.x.app user 11\n" + "Packages:\n  Package [com.x.app] (abc):\n    versionName=2.0\n    versionCode=7 minSdk=30\n"
                + "    User 0: ceDataInode=1 installed=true hidden=false enabled=3 instant=false\n"
                + "    User 11: ceDataInode=2 installed=true hidden=false enabled=2 instant=false\n"
                + "      android.permission.CAMERA: granted=false\n";
        AppDetail.Info d = AppDetail.parse(disabled);
        check("enabled=2 for the asked user is disabled", d.disabled && d.installed && d.versionCode == 7);
        check("denied permission counted", d.denied() == 1 && d.granted() == 0);
        // the marker picks the user: user 0 is disabled-user (3) in this text, user 11 is enabled (0)
        String enabled11 = "pkg com.x.app user 11\n" + "Packages:\n  Package [com.x.app] (abc):\n    versionName=2.0\n"
                + "    User 0: ceDataInode=1 installed=true hidden=false enabled=3 instant=false\n"
                + "    User 11: ceDataInode=2 installed=true hidden=false enabled=0 instant=false\n";
        check("other user's disabled state ignored", !AppDetail.parse(enabled11).disabled
                && AppDetail.parse(enabled11.replace("user 11", "user 0")).disabled);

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

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
