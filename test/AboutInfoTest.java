package com.ex5.devtool;

public final class AboutInfoTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        StringBuilder h = new StringBuilder();
        h.append("10:00:00 · connected to 192.0.2.17:5566\n");
        h.append("10:00:01 · car LB12345678ABC9012 seen\n");
        h.append("10:00:02 · fix 13.756331, 100.501765\n");
        for (int i = 3; i < 30; i++) h.append(String.format("10:00:%02d · event %d\n", i, i));
        String t = AboutInfo.debugText("EX5 Dev Tool", "0.1.0", 1, "a2cdeb8", "2026-12-04 16:58",
                "antora1000_e245_plus", "11 (SDK 30) userdebug", "_a", "user 11", "ready",
                "Permissive", "5566 (on)", "50%", h.toString());

        check("IP masked", !t.contains("192.0.2.17") && t.contains("[IP]"));
        check("17-char VIN masked", !t.contains("LB12345678ABC9012") && t.contains("[VIN]"));
        check("lat,lon pair masked", !t.contains("13.756331") && !t.contains("100.501765") && t.contains("[GPS]"));
        check("explicit hidden line", t.contains("VIN [hidden]  IP [hidden]  Wi-Fi [hidden]  GPS [hidden]"));
        check("header values kept", t.contains("EX5 Dev Tool 0.1.0 (1) a2cdeb8 built 2026-12-04 16:58")
                && t.contains("antora1000_e245_plus · Android 11 (SDK 30) userdebug · slot _a")
                && t.contains("user 11 · GMW ready · SELinux Permissive · adb tcp 5566 (on)")
                && t.contains("storage /data 50%"));
        check("only 20 history lines", t.contains("event 19") && !t.contains("event 20"));
        check("no storage line when unknown", !AboutInfo.debugText("a", "1", 1, "c", "b", "p", "11", "_a", "user 0",
                "not found", "x", "off", null, "").contains("storage"));
        check("empty history says none", AboutInfo.debugText("a", "1", 1, "c", "b", "p", "11", "_a", "user 0",
                "not found", "x", "off", null, "").contains("(none)"));
        check("storage percent", "50%".equals(AboutInfo.storagePercent(100, 50)) && AboutInfo.storagePercent(0, 0) == null);
        String bi = "commit=a2cdeb8-dirty\r\nbuilt=2026-12-04 16:58\r\n";
        check("build info parsed", "a2cdeb8-dirty".equals(AboutInfo.buildValue(bi, "commit"))
                && "2026-12-04 16:58".equals(AboutInfo.buildValue(bi, "built")));
        check("build info missing -> unknown", "unknown".equals(AboutInfo.buildValue(null, "commit"))
                && "unknown".equals(AboutInfo.buildValue("built=x", "commit")));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
