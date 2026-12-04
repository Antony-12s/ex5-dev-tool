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
        long[] media = AppList.mediaBytes(sizes);
        check("media split: Android folder vs the rest", media[0] == 1024L * 1024 && media[1] == (5120L + 300) * 1024);

        // storage bar parts: apps code, app data (CE + DE + shared Android), media; deeper or unknown lines never count
        String bar = du + "4194304\t/data/app\n1048576\t/data/dalvik-cache\n"
                + "999\t/data/user/0/com.android.nfc/cache\n777\t/data/user/10/com.guest.app\n555\t/data/media/0/Android/data\n"
                + "333\t/data/misc\n111\t/data/user/0\n";
        long[] parts = AppList.storageBytes(AppList.parseDu(bar));
        check("apps = /data/app + /data/dalvik-cache", parts[AppList.ST_APPS] == (4194304L + 1048576) * 1024);
        check("app data = per-app CE + DE dirs of users 0 and 11 + /data/media/U/Android",
                parts[AppList.ST_APP_DATA] == (2048L + 18432 + 512 + 64 + 1024) * 1024);
        check("media = the rest of /data/media", parts[AppList.ST_MEDIA] == (5120L + 300) * 1024);
        long sum = parts[0] + parts[1] + parts[2], all = 0;
        for (long v : AppList.parseDu(du).values()) all += v;
        check("every top-level line of the old report is counted exactly once", (sum - parts[AppList.ST_APPS]) == all);
        check("empty report gives zeros", AppList.storageBytes(AppList.parseDu("")).length == 3 && AppList.storageBytes(AppList.parseDu(""))[1] == 0);
        String cmd = AppList.duCommand("/d", "42");
        check("du command measures /data/app and /data/dalvik-cache once, after the per-app globs",
                cmd.contains(" /data/media/11/* /data/app /data/dalvik-cache >$D/.du") && cmd.indexOf("/data/app") == cmd.lastIndexOf("/data/app"));

        // views
        List<AppList.Entry> bySize = AppList.view(rows, AppList.Filter.ALL, "", AppList.Sort.SIZE);
        check("size sort: biggest first, unknown last", bySize.get(0).pkg.equals("com.catfish.battery") && bySize.get(bySize.size() - 1).bytes == -1);
        check("name sort is stable by package", AppList.view(rows, AppList.Filter.ALL, "", AppList.Sort.NAME).get(0).pkg.equals("com.android.nfc"));
        check("user filter", AppList.view(rows, AppList.Filter.USER11, "", AppList.Sort.NAME).stream().allMatch(e -> e.user == 11));
        check("system filter", AppList.view(rows, AppList.Filter.SYSTEM, "", AppList.Sort.NAME).size() == 2);
        check("disabled filter shows the disabled one", AppList.view(rows, AppList.Filter.DISABLED, "", AppList.Sort.NAME).size() == 1);
        check("search is case-insensitive on the package name", AppList.view(rows, AppList.Filter.ALL, "CATFISH", AppList.Sort.NAME).size() == 1);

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
