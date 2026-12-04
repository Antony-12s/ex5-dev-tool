package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** The Apps page root scripts must match the exact templates in tools/mock_gmw.py (the emulator mock runs only those). */
public final class AppScriptsTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) throws Exception {
        String mock = new String(Files.readAllBytes(Paths.get("tools/mock_gmw.py")), StandardCharsets.UTF_8);
        String dir = "/data/media/11/Android/data/com.ex5.devtool/files";
        String pkg = "com.android.settings";
        String tag = "179630993012345";

        String list = AppList.listCommand(dir, tag);
        check("list report matches the mock template", mock.contains(list.replace(dir, "{D}").replace(tag, "{T}")));
        String du = AppList.duCommand(dir, tag);
        check("du report matches the mock template", mock.contains(du.replace(dir, "{D}").replace(tag, "{T}")));
        String tasksDu = TaskStats.duCommand(dir, tag);
        check("tasks du report matches the mock template", mock.contains(tasksDu.replace(dir, "{D}").replace(tag, "{T}")));
        String detail = AppDetail.command(dir, pkg, 11, tag);
        String detailTemplate = detail.replace(dir, "{D}").replace(tag, "{T}").replace(pkg, "{P}").replace("/11/", "/{U}/").replace("user 11", "user {U}");
        check("detail report matches the mock template", mock.contains(detailTemplate));
        System.out.println("INFO du command " + du.getBytes(StandardCharsets.UTF_8).length + " bytes (car files dir)");
        String clean = AppAdmin.cleanUninstallCommand(pkg);
        check("clean uninstall matches the mock template", mock.contains(clean.replace(pkg, "{P}")));
        check("every script fits GMW (1000 bytes)", list.length() < 1000 && du.length() < 1000 && detail.length() < 1000);
        check("each report name carries the tag", list.endsWith(AppList.listReport(tag) + ") </dev/null >/dev/null 2>&1 &")
                && du.contains("$D/" + AppList.duReport(tag)) && detail.contains("$D/" + AppDetail.report(tag)));
        check("each script clears older reports of its own kind only", list.contains("rm -f $D/apps_list_*.txt;") && du.contains("rm -f $D/apps_du_*.txt;")
                && detail.contains("rm -f $D/app_detail_*.txt;"));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
