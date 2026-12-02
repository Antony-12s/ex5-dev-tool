package com.ex5.devtool;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Files page file card: APK-only filter, APK count, version comparison and signer fingerprint. */
public final class FileCardTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("devtool-card").toFile();
        new File(dir, "Music").mkdirs();
        new File(dir, "folder.apk").mkdirs();
        Files.write(new File(dir, "a.APK").toPath(), new byte[1]);
        Files.write(new File(dir, "b.apk").toPath(), new byte[1]);
        Files.write(new File(dir, "notes.txt").toPath(), new byte[1]);
        List<File> all = FileOps.list(dir);
        List<File> apk = FileOps.apkOnly(all);
        check("apk only keeps folders and apks", apk.size() == 4 && !apk.contains(new File(dir, "notes.txt")));
        check("apk only keeps order", apk.get(0).isDirectory() && apk.get(apk.size() - 1).getName().equals("b.apk"));
        check("count apks ignores folders named .apk", FileOps.countApks(all) == 2);
        check("compare update/same/downgrade", ApkInstall.compare(5, 4).equals("update") && ApkInstall.compare(4, 4).equals("same")
                && ApkInstall.compare(3, 4).equals("downgrade"));
        String full = ApkInstall.fingerprint("abc".getBytes("UTF-8"), 32);
        check("fingerprint full", full.equals("BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD"));
        check("fingerprint short", ApkInstall.fingerprint("abc".getBytes("UTF-8"), 3).equals("BA:78:16\u2026"));
        FileOps.deleteTree(dir);
        System.out.println(failures == 0 ? "FileCardTest OK" : "FileCardTest FAILED " + failures);
        if (failures > 0) System.exit(1);
    }
}
