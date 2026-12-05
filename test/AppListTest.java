package com.ex5.devtool;

import java.util.List;
import java.util.Map;

public final class AppListTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) {
        // list report lines as the root command writes them (tags: a=all, s=system, d=disabled)
        String report = "0 a package:com.android.nfc\n0 s package:com.android.nfc\n0 d package:com.android.nfc\n"
                + "0 a package:com.android.settings\n0 s package:com.android.settings\n"
                + "11 a package:com.catfish.battery\n"
                + "11 a package:com.yahooeu2k.ex5.split\n"
                + "10 a package:com.guest.only\n"
                + "11 a package:bad;reboot\n"
                + "garbage line\n";
        List<AppList.Entry> rows = AppList.parseList(report);
        check("one row per (package, user); unknown user, bad name and junk dropped", rows.size() == 4);
        AppList.Entry nfc = rows.stream().filter(e -> e.pkg.equals("com.android.nfc")).findFirst().orElse(null);
        check("tags set flags", nfc != null && nfc.user == 0 && nfc.system && nfc.disabled);
        AppList.Entry split = rows.stream().filter(e -> e.pkg.equals("com.yahooeu2k.ex5.split")).findFirst().orElse(null);
        check("third-party app is not system", split != null && !split.system && !split.disabled);

        // sizes: /data/user/<user>/<pkg> only; du lines are "KB<TAB>path"
        String du = "2048\t/data/user/0/com.android.nfc\n18432\t/data/user/11/com.catfish.battery\n512\t/data/user_de/11/com.catfish.battery\n"
                + "64\t/data/user_de/0/com.android.settings\n"
                + "du: cannot access /x\n"
                + "1024\t/data/media/0/Android\n5120\t/data/media/0/DCIM\n300\t/data/media/11/Download\n";
        Map<String, Long> sizes = AppList.parseDu(du);
        AppList.applySizes(rows, sizes);
        check("size = the user's CE dir + DE dir", rows.stream().anyMatch(e -> e.pkg.equals("com.catfish.battery") && e.bytes == (18432L + 512) * 1024)
                && rows.stream().anyMatch(e -> e.pkg.equals("com.android.settings") && e.bytes == 64L * 1024)
                && rows.stream().anyMatch(e -> e.pkg.equals("com.android.nfc") && e.bytes == 2048L * 1024));
        check("no size is -1, not 0", rows.stream().anyMatch(e -> e.bytes == -1));
        // an app moved to the USB drive: its data lives under /mnt/expand/<uuid>/ and does not count as internal
        String vol = "00000000-1111-4222-8333-444444444444";
        Map<String, Long> moved = AppList.parseDu("700\t/mnt/expand/" + vol + "/user/11/com.yahooeu2k.ex5.split\n"
                + "20\t/mnt/expand/" + vol + "/user_de/11/com.yahooeu2k.ex5.split\n9\t/mnt/expand/" + vol + "/x/user/11/com.android.nfc\n");
        AppList.applySizes(rows, moved);
        check("size of an app on the USB drive", rows.stream().anyMatch(e -> e.pkg.equals("com.yahooeu2k.ex5.split") && e.bytes == 720L * 1024));
        check("a deeper /mnt/expand path is not an app dir", rows.stream().noneMatch(e -> e.pkg.equals("com.android.nfc") && e.bytes == 9L * 1024));
        check("drive data is not an internal storage part", AppList.storageParts(moved).values().stream().allMatch(v -> v == 0L));
        AppList.applySizes(rows, sizes);
        List<AppList.Entry> both = new java.util.ArrayList<>();
        AppList.Entry vInternal = new AppList.Entry("com.vivaldi.browser", 0); vInternal.bytes = 24L * 1024;
        AppList.Entry vDrive = new AppList.Entry("com.vivaldi.browser", 11); vDrive.bytes = 165L * 1024 * 1024;
        both.add(vInternal); both.add(vDrive);
        check("drive copy is the user 11 row, not user 0", AppList.onDriveEntry(both, "com.vivaldi.browser") == vDrive);
        check("no row when the app is not listed", AppList.onDriveEntry(both, "com.none") == null);
        long[] media = AppList.mediaBytes(sizes);
        check("media split: Android folder vs the rest", media[0] == 1024L * 1024 && media[1] == (5120L + 300) * 1024);

        // storage bar parts: apps code, app data (CE + DE + shared Android), media; deeper or unknown lines never count
        String bar = du + "4194304\t/data/app\n1048576\t/data/dalvik-cache\n"
                + "999\t/data/user/0/com.android.nfc/cache\n777\t/data/user/10/com.guest.app\n555\t/data/media/0/Android/data\n"
                + "333\t/data/misc\n111\t/data/user/0\n"
                + "1000\t/data/log\n2000\t/data/local\n3000\t/data/user/10\n4000\t/data/vendor\n";
        Map<String, Long> parts = AppList.storageParts(AppList.parseDu(bar));
        check("apps = /data/app + /data/dalvik-cache", parts.get(AppList.PART_APPS) == (4194304L + 1048576) * 1024);
        check("app data = per-app dirs of both users + /data/media/U/Android", parts.get(AppList.PART_APP_DATA) == (2048L + 18432 + 512 + 64 + 1024) * 1024);
        check("media = the rest of /data/media (not Android)", parts.get(AppList.PART_MEDIA) == (5120L + 300) * 1024);
        check("car logs, temp, other user, system", parts.get(AppList.PART_LOGS) == 1000L * 1024 && parts.get(AppList.PART_TEMP) == 2000L * 1024
                && parts.get(AppList.PART_OTHER_USERS) == 3000L * 1024 && parts.get(AppList.PART_SYSTEM) == (4000L + 333) * 1024);
        check("empty report gives zeros for every part", AppList.storageParts(AppList.parseDu("")).values().stream().allMatch(v -> v == 0)
                && AppList.storageParts(AppList.parseDu("")).size() == AppList.PARTS.size());
        check("deeper or unknown paths are not counted", AppList.partOf("/data/user/10/com.x") == null && AppList.partOf("/data/media/0/Android/data") == null
                && AppList.partOf("/data/local/tmp") == null && AppList.partOf("/data/cache") == null);
        String cmd = AppList.duCommand("/d", "42");
        check("du command lists each storage root once, after the per-app globs",
                cmd.contains(" /data/media/11/* /mnt/expand/*/user/0/* /mnt/expand/*/user/11/* /mnt/expand/*/user_de/0/* /mnt/expand/*/user_de/11/* /data/app /data/dalvik-cache /data/log /data/local ") && cmd.indexOf("/data/app") == cmd.lastIndexOf("/data/app")
                && cmd.indexOf("/data/user/0/*") < cmd.indexOf("/data/log") && cmd.length() < 1000);

        // views
        List<AppList.Entry> bySize = AppList.view(rows, AppList.Filter.ALL, "", AppList.Sort.SIZE);
        check("size sort: biggest first, unknown last", bySize.get(0).pkg.equals("com.catfish.battery") && bySize.get(bySize.size() - 1).bytes == -1);
        check("name sort is stable by package", AppList.view(rows, AppList.Filter.ALL, "", AppList.Sort.NAME).get(0).pkg.equals("com.android.nfc"));
        check("user filter", AppList.view(rows, AppList.Filter.USER11, "", AppList.Sort.NAME).stream().allMatch(e -> e.user == 11));
        check("system filter", AppList.view(rows, AppList.Filter.SYSTEM, "", AppList.Sort.NAME).size() == 2);
        check("disabled filter shows the disabled one", AppList.view(rows, AppList.Filter.DISABLED, "", AppList.Sort.NAME).size() == 1);
        check("search is case-insensitive on the package name", AppList.view(rows, AppList.Filter.ALL, "CATFISH", AppList.Sort.NAME).size() == 1);

        // main app rows: one group per package, users inside
        List<AppList.Entry> two = new java.util.ArrayList<>();
        AppList.Entry a0 = new AppList.Entry("com.a.app", 0); a0.bytes = 48 * 1024L;
        AppList.Entry a11 = new AppList.Entry("com.a.app", 11); a11.bytes = 24 * 1024L; a11.disabled = true;
        AppList.Entry b11 = new AppList.Entry("com.b.app", 11); b11.bytes = 60 * 1024L;
        AppList.Entry c0 = new AppList.Entry("com.c.app", 0);
        two.add(a0); two.add(b11); two.add(a11); two.add(c0);
        List<AppList.Group> groups = AppList.group(two, AppList.Sort.NAME);
        check("one group per package, first-seen order", groups.size() == 3 && groups.get(0).pkg.equals("com.a.app") && groups.get(0).entries.size() == 2);
        check("group total sums the known sizes, unknown stays -1", groups.get(0).totalBytes() == 72 * 1024L && groups.get(2).totalBytes() == -1);
        check("group is disabled when any user's entry is", groups.get(0).anyDisabled() && !groups.get(1).anyDisabled());
        check("primary is user 11 when present, else the first", groups.get(0).primary() == a11 && groups.get(2).primary() == c0);
        List<AppList.Group> bySizeGroups = AppList.group(two, AppList.Sort.SIZE);
        check("size sort orders groups by their total", bySizeGroups.get(0).pkg.equals("com.a.app") && bySizeGroups.get(1).pkg.equals("com.b.app")
                && bySizeGroups.get(2).pkg.equals("com.c.app"));
        check("empty input gives no groups", AppList.group(new java.util.ArrayList<>(), AppList.Sort.NAME).isEmpty());

        // v4: one row per app, users in the detail
        List<AppList.Entry> all4 = new java.util.ArrayList<>();
        AppList.Entry hud0 = new AppList.Entry("com.catfish.hud", 0);
        AppList.Entry hud11 = new AppList.Entry("com.catfish.hud", 11);
        AppList.Entry radio0 = new AppList.Entry("com.car.radio", 0); radio0.system = true; radio0.disabled = true;
        AppList.Entry maps11 = new AppList.Entry("com.google.maps", 11);
        all4.add(hud11); all4.add(radio0); all4.add(maps11); all4.add(hud0);
        check("package count per filter counts one row per app", AppList.countPackages(all4, AppList.Filter.ALL) == 3
                && AppList.countPackages(all4, AppList.Filter.USER0) == 2 && AppList.countPackages(all4, AppList.Filter.USER11) == 2
                && AppList.countPackages(all4, AppList.Filter.SYSTEM) == 1 && AppList.countPackages(all4, AppList.Filter.DISABLED) == 1);
        check("users of a package are ascending and complete", AppList.usersOf(all4, "com.catfish.hud").equals(java.util.Arrays.asList(0, 11))
                && AppList.usersOf(all4, "com.none").isEmpty());
        check("entry for one user", AppList.entryFor(all4, "com.catfish.hud", 0) == hud0 && AppList.entryFor(all4, "com.google.maps", 0) == null);
        check("user line: one user, two users, system, this app",
                "User 11".equals(AppList.userLine(java.util.Arrays.asList(11), false, false))
                && "Users 0 + 11".equals(AppList.userLine(java.util.Arrays.asList(0, 11), false, false))
                && "System app \u00b7 user 0".equals(AppList.userLine(java.util.Arrays.asList(0), true, false))
                && "System app \u00b7 users 0 + 11".equals(AppList.userLine(java.util.Arrays.asList(0, 11), true, false))
                && "User 11 \u00b7 this app".equals(AppList.userLine(java.util.Arrays.asList(11), false, true)));
        java.util.function.Function<String, String> labels = p -> p.equals("com.google.maps") ? "Google Maps" : null;
        check("search matches the label too", AppList.view(all4, AppList.Filter.ALL, "maps", AppList.Sort.NAME, labels).size() == 1
                && AppList.view(all4, AppList.Filter.ALL, "GOOGLE M", AppList.Sort.NAME, labels).size() == 1
                && AppList.view(all4, AppList.Filter.ALL, "Google M", AppList.Sort.NAME, null).isEmpty()
                && AppList.view(all4, AppList.Filter.ALL, "hud", AppList.Sort.NAME, labels).size() == 2);
        java.util.function.Function<String, String> names = p -> p.equals("com.google.maps") ? "google Maps" : p.equals("com.car.radio") ? "Car Radio" : null;
        List<AppList.Group> byLabel = AppList.group(AppList.view(all4, AppList.Filter.ALL, "", AppList.Sort.NAME), AppList.Sort.NAME, names);
        check("name order follows the label, case-insensitive; no label = package", byLabel.size() == 3
                && byLabel.get(0).pkg.equals("com.car.radio") && byLabel.get(1).pkg.equals("com.catfish.hud") && byLabel.get(2).pkg.equals("com.google.maps"));
        check("size order ignores labels", AppList.group(all4, AppList.Sort.SIZE, names).size() == 3);
        check("day text from a dumpsys date", "30 Nov 2026".equals(AppList.day("2026-11-30 12:34:56"))
                && "12 Oct".equals(AppList.dayShort("2026-10-12 08:00:00")) && "\u2014".equals(AppList.day(""))
                && "\u2014".equals(AppList.day(null)) && "soon".equals(AppList.day("soon")) && "2026-13-01".equals(AppList.day("2026-13-01")));

        check("size text", "512 B".equals(AppList.size(512)) && "2 KB".equals(AppList.size(2048)) && "18 MB".equals(AppList.size(18L * 1024 * 1024))
                && "1.2 GB".equals(AppList.size((long) (1.2 * 1024 * 1024 * 1024))) && "\u2026".equals(AppList.size(-1)));

        check("commands carry the tagged report name", AppList.listCommand("/d", "42").contains("apps_list_42.txt")
                && AppList.duCommand("/d", "42").contains("apps_du_42.txt"));
        check("tag must be digits only", AppList.listCommand("/d", "4;reboot") == null && AppList.duCommand("/d", "") == null
                && AppList.listCommand("/d", null) == null && AppList.isTag("1796309930120") && !AppList.isTag("12345678901234567890"));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
