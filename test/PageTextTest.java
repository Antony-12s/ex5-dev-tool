package com.ex5.devtool;

import java.util.Arrays;

/** Words and stepper values of the v4 Files and Remote pages (FilesText, RemoteText, RemoteLimit.step). */
public final class PageTextTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static void eq(String name, Object got, Object want) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (!ok) System.out.println("  got: " + got + "\n  want: " + want);
        check(name, ok);
    }

    public static void main(String[] args) {
        // Files
        eq("crumb root", FilesText.crumb("Car storage", ""), "Car storage");
        eq("crumb nested", FilesText.crumb("Car storage", "Download/Old"), "Car storage \u203a Download \u203a Old");
        eq("folder at root", FilesText.folderName("Received", ""), "Received");
        eq("folder nested", FilesText.folderName("Car storage", "Download/"), "Download");
        eq("status items", FilesText.status(7, "Download", false, true, false), "7 items in Download \u00b7 Wi-Fi sharing is off");
        eq("status one item", FilesText.status(1, "Download", false, true, true), "1 item in Download \u00b7 Wi-Fi sharing is on");
        eq("status empty", FilesText.status(0, "Logs", false, true, false), "Logs is empty \u00b7 Wi-Fi sharing is off");
        eq("status no apk", FilesText.status(0, "Download", true, true, false), "No APK files in Download \u00b7 Wi-Fi sharing is off");
        eq("status apk only", FilesText.status(2, "Download", true, true, false), "2 APK files in Download \u00b7 Wi-Fi sharing is off");
        eq("status unreadable", FilesText.status(0, "Android", false, false, false), "Cannot read Android \u00b7 Wi-Fi sharing is off");
        eq("app name label", FilesText.appName("Catfish Battery", "com.catfish.battery"), "Catfish Battery");
        eq("app name falls back", FilesText.appName("  ", "com.catfish.battery"), "com.catfish.battery");
        eq("apk update", FilesText.apkLine("Catfish Battery", "1.6.4", "1.6.3", "update", "18.2 MB"),
                "Update for Catfish Battery \u00b7 1.6.3 on the car \u2192 1.6.4 \u00b7 18.2 MB");
        eq("apk new", FilesText.apkLine("HUD", "0.9.2", null, null, "6.4 MB"), "New app \u00b7 HUD 0.9.2 \u00b7 6.4 MB");
        eq("apk same", FilesText.apkLine("HUD", "0.9.2", "0.9.2", "same", "6.4 MB"), "HUD 0.9.2 \u00b7 same version as on the car \u00b7 6.4 MB");
        check("apk downgrade says older", FilesText.apkLine("HUD", "0.9.1", "0.9.2", "downgrade", "6 MB").startsWith("Older than the car's HUD"));
        eq("apk unreadable", FilesText.apkLine(null, null, null, null, "2 KB"), "Unreadable APK \u00b7 2 KB");
        eq("outcome update", FilesText.outcome("update"), "Update");
        eq("outcome new", FilesText.outcome(null), "New app");
        eq("outcome downgrade", FilesText.outcome("downgrade"), "Downgrade");
        eq("version step", FilesText.versionStep("Catfish Battery", "1.6.4", "1.6.3"), "Catfish Battery 1.6.3 \u2192 1.6.4");
        StringBuilder fp = new StringBuilder();
        for (int i = 0; i < 32; i++) fp.append(i == 0 ? "" : ":").append(String.format("%02X", i));
        String split = FilesText.splitFingerprint(fp.toString(), 16);
        String[] lines = split.split("\n");
        check("fingerprint in 2 lines of 16 bytes", lines.length == 2 && lines[0].split(":").length == 16 && lines[1].startsWith("10:"));
        check("fingerprint keeps every byte", split.replace("\n", ":").equals(fp.toString()));
        int[] c = FilesText.shareCounts(Arrays.asList("\u2193 a.apk (1 KB) \u2192 x", "\u2191 b (2 KB) \u2190 y",
                "\u2717 \u2191 c incomplete from y", "\u2193 d (1 KB) \u2192 x"));
        check("share counts skip failed uploads", c[0] == 2 && c[1] == 1);
        eq("share summary", FilesText.shareSummary(2, 1), "2 downloads, 1 upload so far");
        eq("share summary none", FilesText.shareSummary(0, 0), "No downloads yet");

        // Remote
        eq("remote off", RemoteText.status(RemoteText.State.OFF, null, false, "", 0), "Remote is off \u00b7 no PC can reach the car");
        eq("remote waiting", RemoteText.status(RemoteText.State.WAITING, null, false, "15:02", 0),
                "Remote is on \u00b7 waiting for a PC \u00b7 stops at 15:02");
        eq("remote waiting no limit", RemoteText.status(RemoteText.State.WAITING, null, true, "15:02", 0),
                "Remote is on \u00b7 waiting for a PC \u00b7 no time limit");
        eq("remote connected", RemoteText.status(RemoteText.State.CONNECTED, "Office-PC", false, "", 38),
                "Office-PC is connected \u00b7 38 min left");
        eq("remote connected nameless", RemoteText.status(RemoteText.State.CONNECTED, null, true, "", 0),
                "The PC is connected \u00b7 no time limit");
        eq("state line connected", RemoteText.stateLine(RemoteText.State.CONNECTED, "Office-PC"), "Connected to Office-PC");
        eq("state line waiting", RemoteText.stateLine(RemoteText.State.WAITING, null), "Waiting for a PC");
        eq("sub line connected", RemoteText.subLine(RemoteText.State.CONNECTED, "Read only", "14:02", 0), "Read only \u00b7 since 14:02");
        eq("steps waiting", RemoteText.steps(true, true, true, false),
                "\u2713 Car ADB   \u2713 Code gate   \u2713 Tunnel   \u25cb PC not connected");
        eq("requests", RemoteText.requests(16, 2), "16 allowed \u00b7 2 denied");
        check("every level has a hint", Arrays.stream(RemoteFilter.Level.values()).allMatch(l -> !RemoteText.levelHint(l).isEmpty()));

        // session limit stepper over the slider's seven steps
        eq("step up from 1 h", RemoteLimit.step(60, 1), 90);
        eq("step down from 1 h", RemoteLimit.step(60, -1), 45);
        eq("step up from 2 h is no limit", RemoteLimit.step(120, 1), 0);
        eq("step stays at no limit", RemoteLimit.step(0, 1), 0);
        eq("step stays at 15 min", RemoteLimit.step(15, -1), 15);
        eq("step down from no limit", RemoteLimit.step(0, -1), 120);
        eq("unknown value steps from the default", RemoteLimit.step(7, 1), 90);
        check("cannot step below 15 min", !RemoteLimit.canStep(15, -1) && RemoteLimit.canStep(15, 1));
        check("cannot step past no limit", !RemoteLimit.canStep(0, 1) && RemoteLimit.canStep(0, -1));
        int m = 15, n = 0;
        while (RemoteLimit.canStep(m, 1)) { m = RemoteLimit.step(m, 1); n++; }
        check("up walks all seven steps", n == RemoteLimit.MINUTES.length - 1 && m == 0);

        // Risky actions
        eq("risky parked", RiskyText.status(true, "Gear P \u00b7 0 km/h", false),
                "Parked in P, both actions are unlocked \u00b7 no Remote PC connected");
        eq("risky not parked, remote", RiskyText.status(false, "Gear D \u00b7 12 km/h", true),
                "Not in P (Gear D \u00b7 12 km/h) \u00b7 actions are locked until you park \u00b7 Remote on \u00b7 restarting adbd drops the PC");
        String hist = "21:58:10 \u00b7 \u2691 risky: restart adbd \u00b7 back after 4 s\r\n"
                + "21:58:05 \u00b7 \u2691 risky: restart adbd sent\n"
                + "21:50:00 \u00b7 on \u00b7 via GMW \u00b7 5566\n"
                + "18:40:00 \u00b7 \u2691 risky: reboot sent\n"
                + "18:31:20 \u00b7 \u2691 risky: restart adbd \u00b7 not back in 12 s\n"
                + "18:31:07 \u00b7 \u2691 risky: restart adbd sent\n"
                + "09:12:01 \u00b7 \u2691 risky: reboot not sent (GMW refused)\n"
                + "09:12:00 \u00b7 \u2691 risky: reboot sent\n"
                + "08:00:00 \u00b7 \u2691 risky: restart adbd \u00b7 sent, adb was off\n";
        eq("risky recent merges sent + result", RiskyText.recent(hist, 4).toString(),
                "[21:58|Restart adbd|Back after 4 s|0, 18:40|Reboot head unit|Sent|1, "
                + "18:31|Restart adbd|Not back within 12 s|2, 09:12|Reboot head unit|Not sent \u00b7 GMW refused|2]");
        eq("risky recent 5th row", RiskyText.recent(hist, 5).get(4).toString(), "08:00|Restart adbd|Sent \u00b7 wireless ADB was off|1");
        eq("risky recent empty", RiskyText.recent("", 4).size(), 0);
        eq("risky recent ignores monitor lines", RiskyText.recent("10:00:00 \u00b7 \u2691 adbd restarted by itself", 4).size(), 0);
        eq("risky adbd not sent", RiskyText.recent("10:00:00 \u00b7 \u2691 risky: restart adbd \u00b7 not sent (GMW IOException)", 4).get(0).outcome,
                "Not sent \u00b7 GMW IOException");
        eq("reboot line stay-on", RiskyText.rebootLine(true), "Screen, maps and music stop for about 60-90 s. Wireless ADB returns after boot.");
        eq("reboot line off", RiskyText.rebootLine(false), "Screen, maps and music stop for about 60-90 s. Wireless ADB stays off after boot.");
        eq("reboot line unknown", RiskyText.rebootLine(null), "Screen, maps and music stop for about 60-90 s.");
        eq("reboot bullet", RiskyText.rebootAdbBullet(true), "Wireless ADB comes back after boot, because stay-on is set");
        eq("uptime", RiskyText.uptime(192), "3 h 12 min");

        // About
        eq("slot _a", AboutInfo.slotWords("_a"), "A");
        eq("slot null", AboutInfo.slotWords(null), "Not available");
        eq("selinux word", AboutInfo.word("permissive"), "Permissive");
        eq("word empty", AboutInfo.word(" "), "Not available");
        eq("adb on stays", AboutInfo.adbWords(true, 5566, true), "On \u00b7 port 5566 \u00b7 stays on after reboot");
        eq("adb on not persist", AboutInfo.adbWords(true, 5566, false), "On \u00b7 port 5566 \u00b7 off after reboot");
        eq("adb off persist", AboutInfo.adbWords(false, 5566, true), "Off \u00b7 turns on after reboot");
        eq("adb off", AboutInfo.adbWords(false, 5566, false), "Off");

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("PageTextTest OK");
    }
}
