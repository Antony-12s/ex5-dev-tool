package com.ex5.devtool;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class LogcatTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static void append(File f, String s) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f, true)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
    }

    public static void main(String[] args) throws Exception {
        // ---- parse
        Logcat.Line a = Logcat.parse("12-03 10:42:07.118  1203  1250 I ActivityManager: Start proc 21610:com.x/u11a155 for service");
        check("parse: time, pid, level, tag, message", a.time.equals("10:42:07.118") && a.pid == 1203 && a.level == 'I'
                && a.tag.equals("ActivityManager") && a.msg.equals("Start proc 21610:com.x/u11a155 for service"));
        check("parse: header ends where the tag starts", a.raw.substring(a.headerEnd).startsWith("ActivityManager:"));
        Logcat.Line pad = Logcat.parse("12-03 10:42:07.118  918  930 W CarPropertyService  : slow: 412 ms\r");
        check("parse: padded tag and CR", pad.tag.equals("CarPropertyService") && pad.msg.equals("slow: 412 ms"));
        Logcat.Line sep = Logcat.parse("--------- beginning of main");
        check("parse: separator keeps level ? and no tag", sep.level == '?' && sep.tag.isEmpty() && sep.headerEnd == 0);
        check("parse: F counts as E", Logcat.parse("12-03 10:42:07.118  1  2 F libc: abort").chip() == 'E');

        // Android's ICU regex reads "[:" as the start of a Unicode property and throws at class load
        String src = new String(Files.readAllBytes(new File("app/src/main/java/com/ex5/devtool/Logcat.java").toPath()), StandardCharsets.UTF_8);
        check("no character class starts with [: (ICU)", !src.contains("[:"));

        // ---- filter
        Logcat.Line d = Logcat.parse("12-03 10:42:08.000  2541  2541 D DevTool: Remote: code renewed");
        Logcat.Line v = Logcat.parse("12-03 10:42:08.100  1203  1203 V ActivityTaskManager: Displayed x");
        Logcat.Line e = Logcat.parse("12-03 10:42:08.200  733  733 E AudioFlinger: write blocked");
        List<Logcat.Line> all = Arrays.asList(a, d, v, e, sep);
        Logcat.Filter f = new Logcat.Filter();
        check("default filter hides V only", Logcat.filter(all, f).size() == 4 && !f.matches(v));
        f.levels[4] = false;
        check("E chip off hides errors", !f.matches(e) && f.matches(a));
        f.levels[4] = true;
        f.tags.add("DevTool");
        check("ticked tag shows only that tag and hides headerless lines", Logcat.filter(all, f).size() == 1 && !f.matches(sep));
        f.tags.clear();
        f.query = "remote";
        check("search matches tag or text, any case", f.matches(d) && !f.matches(a));
        f.query = "733";
        check("search by exact PID", f.matches(e) && !f.matches(d));
        f.query = "beginning";
        check("search reaches headerless lines", f.matches(sep));

        // ---- tag counts
        List<Map.Entry<String, Integer>> tc = Logcat.tagCounts(Arrays.asList(a, a, d, e, e, e, sep));
        check("tag counts: most lines first, separators not counted", tc.size() == 3 && tc.get(0).getKey().equals("AudioFlinger")
                && tc.get(0).getValue() == 3 && tc.get(1).getKey().equals("ActivityManager"));

        // ---- masking
        check("mask GPS pair", Logcat.maskText("Location[gps 13.756331,100.501762 hAcc=5]").equals("Location[gps [GPS] hAcc=5]"));
        check("mask GPS by key", Logcat.maskText("fix lat=13.7563 lon: 100.5017").equals("fix lat=[GPS] lon: [GPS]"));
        check("mask SSID quoted and bare", Logcat.maskText("SSID: \"My Home 5G\", rssi -60").equals("SSID: [WIFI], rssi -60")
                && Logcat.maskText("ssid=CarNet,band 5").equals("ssid=[WIFI],band 5"));
        check("mask JSON ssid", Logcat.maskText("{\"ssid\":\"Cafe\"}").equals("{\"ssid\":[WIFI]}"));
        check("BSSID value goes as MAC", Logcat.maskText("BSSID: 02:00:00:aa:bb:cc").equals("BSSID: [MAC]"));
        check("mask IPv4", Logcat.maskText("connect 192.0.2.15:5566 ok").equals("connect [IP]:5566 ok"));
        check("mask IPv6 full and short", Logcat.maskText("fd7a:115c:a1e0:9fcd:2eb8:85cd:b08f:8757").equals("[IP]")
                && Logcat.maskText("addr fe80::1c2b:3a ok").equals("addr [IP] ok"));
        String fakeVin = "LB3" + "TESTV" + "XN0123456";   // built at run time so no 17-character VIN sits in the source
        check("mask VIN", Logcat.maskText("vin=" + fakeVin + " done").equals("vin=[VIN] done"));
        check("17 digits or 17 letters are not a VIN", Logcat.maskText("id 12345678901234567").equals("id 12345678901234567")
                && Logcat.maskText("ABCDEFGHJKLMNPRST").equals("ABCDEFGHJKLMNPRST"));
        check("times, PIDs and versions with 3 parts stay", Logcat.maskText("at 10:42:07.118 pid 1203 v1.6.4").equals("at 10:42:07.118 pid 1203 v1.6.4"));
        check("maskLine keeps the header", Logcat.maskLine("12-03 10:42:07.118  1203  1250 I Net: ip 192.0.2.9")
                .equals("12-03 10:42:07.118  1203  1250 I Net: ip [IP]"));

        // ---- scripts
        String dir = "/data/media/11/Android/data/com.ex5.devtool/files";
        String live = Logcat.liveCommand(dir), rec = Logcat.recordCommand(dir), stop = Logcat.stopCommand(dir);
        check("scripts fit the GMW limit", live != null && rec != null && stop != null
                && live.getBytes(StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES
                && rec.getBytes(StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES);
        check("live script reads logcat only and stops on the heartbeat", live.contains("logcat -v threadtime -T 500 -f")
                && live.contains(dir + "/log.hb") && live.contains("touch $L/.lalive") && !live.contains("logcat -c"));
        check("record script caps at 4 x 50 MB", rec.contains("-r 51200 -n 3") && Logcat.REC_CAP_BYTES == 200L * 1024 * 1024);
        check("stop only removes the pid file", stop.equals("rm -f " + dir + "/logs/.rpid"));
        check("unsafe dir refused", Logcat.liveCommand("/x;rm -rf /") == null && Logcat.recordCommand("/a/../b") == null
                && Logcat.stopCommand(null) == null);

        // the emulator mock passes these scripts through only when they match byte for byte
        String mock = new String(Files.readAllBytes(new File("tools/mock_gmw.py").toPath()), StandardCharsets.UTF_8);
        java.util.function.Function<String, String> tpl = key -> {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^" + key + " = '(.*)'$").matcher(mock);
            return m.find() ? m.group(1).replace("{D}", dir) : null;
        };
        check("mock_gmw templates match the app's scripts", live.equals(tpl.apply("LOG_LIVE")) && rec.equals(tpl.apply("LOG_REC"))
                && stop.equals(tpl.apply("LOG_STOP")));

        // ---- tail
        File tmp = Files.createTempDirectory("logtail").toFile();
        File cur = new File(tmp, "live.txt");
        append(cur, "old1\nold2\nold3\n");
        Logcat.Tail t = new Logcat.Tail(cur, 1 << 16);
        check("tail first poll reads what is there", t.poll().equals(Arrays.asList("old1", "old2", "old3")));
        append(cur, "new1\npart");
        check("tail returns only complete new lines", t.poll().equals(Arrays.asList("new1")));
        append(cur, "ial\n");
        check("tail joins a split line", t.poll().equals(Arrays.asList("partial")));
        append(cur, "last-before-rotate\n");
        // rotate: logcat renames live.txt to live.txt.1 and starts a new live.txt
        File rot = new File(tmp, "live.txt.1");
        if (rot.exists()) rot.delete();
        check("rename for rotation", cur.renameTo(rot));
        append(cur, "after1\n");
        check("tail finishes the rotated file, then reads the new one", t.poll().equals(Arrays.asList("last-before-rotate", "after1")));
        File big = new File(tmp, "big.txt");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) sb.append("line").append(i).append('\n');
        append(big, sb.toString());
        Logcat.Tail tb = new Logcat.Tail(big, 60);
        List<String> first = tb.poll();
        check("tail starts near the end and drops the cut first line", !first.isEmpty() && first.get(first.size() - 1).equals("line99")
                && first.get(0).startsWith("line9") && first.size() < 12);
        append(big, sb.toString());
        List<String> jump = tb.poll();
        check("tail jumps ahead when far behind", jump.get(jump.size() - 1).equals("line99") && jump.size() < 12);
        check("missing file gives no lines", new Logcat.Tail(new File(tmp, "none.txt"), 100).poll().isEmpty());
        Logcat.Tail te = new Logcat.Tail(big, 1 << 16, true);
        check("fromEnd skips what is already there", te.poll().isEmpty());
        append(big, "fresh1\n");
        check("fromEnd then reads new lines", te.poll().equals(Arrays.asList("fresh1")));

        // ---- recording files
        File logs = new File(tmp, "logs");
        logs.mkdirs();
        append(new File(logs, "rec.txt.2"), "aa");
        append(new File(logs, "rec.txt"), "bbbb");
        append(new File(logs, "rec.txt.1"), "c");
        List<String> names = new ArrayList<>();
        for (File x : Logcat.recFiles(logs)) names.add(x.getName());
        check("recorded files oldest first", names.equals(Arrays.asList("rec.txt.2", "rec.txt.1", "rec.txt")));
        check("recorded bytes add up", Logcat.recBytes(logs) == 7);
        long now = System.currentTimeMillis();
        check("no pid file = not recording", !Logcat.recording(logs, now));
        append(new File(logs, ".rpid"), "123");
        check("pid file and a fresh file = recording", Logcat.recording(logs, now));
        check("stale file (after a reboot) = not recording", !Logcat.recording(logs, now + 120_000));

        // ---- v4 words: filter summary, header sentence, gutter time
        Logcat.Filter fs = new Logcat.Filter();
        check("summary: default = Debug to Error, all tags", Logcat.filterSummary(fs).equals("Debug to Error \u00b7 all tags"));
        fs.levels[0] = true;
        check("summary: every level", Logcat.filterSummary(fs).equals("All levels \u00b7 all tags"));
        for (int i = 0; i < 4; i++) fs.levels[i] = false;
        check("summary: one level", Logcat.filterSummary(fs).startsWith("Error only"));
        fs.levels[1] = true;
        check("summary: gaps list the names", Logcat.filterSummary(fs).startsWith("Debug, Error \u00b7"));
        fs.levels[1] = false; fs.levels[4] = false;
        check("summary: no level", Logcat.filterSummary(fs).startsWith("No levels"));
        fs.tags.add("adbd");
        check("summary: one tag by name", Logcat.filterSummary(fs).endsWith("\u00b7 adbd"));
        fs.tags.clear(); fs.tags.add("averyveryverylongtagname");
        check("summary: a long tag counts", Logcat.filterSummary(fs).endsWith("\u00b7 1 tag"));
        fs.tags.add("CarService");
        check("summary: several tags count", Logcat.filterSummary(fs).endsWith("\u00b7 2 tags"));
        check("headline: live, all lines", Logcat.headline(false, false, 4084, 4084).equals("Live \u00b7 4,084 lines \u00b7 recording off"));
        check("headline: filtered", Logcat.headline(false, false, 1516, 4084).equals("Live \u00b7 1,516 of 4,084 lines"));
        check("headline: paused", Logcat.headline(true, false, 1, 1).equals("Paused \u00b7 1 line \u00b7 recording off"));
        check("headline: from the recording", Logcat.headline(false, true, 10, 10).equals("Live from the recording \u00b7 10 lines"));
        check("gutter: seconds only", Logcat.gutterTime(a).equals("10:42:07") && Logcat.gutterTime(sep).isEmpty());

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LogcatTest OK");
    }
}
