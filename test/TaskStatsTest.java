package com.ex5.devtool;

import java.util.HashMap;
import java.util.Map;

/**
 * Plain-main tests for TaskStats (acct report, dumpsys names/PSS, grouping, totals, CPU math,
 * heat, force-stop command). Synthetic fixtures shaped like the real car formats; no real car
 * output, serial, IP, VIN, Wi-Fi name or GPS.
 */
public final class TaskStatsTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    // ---- Fixtures -----------------------------------------------------------------------

    /**
     * tasks.txt format: cpu line + U|uid|user_ticks|sys_ticks|pid1,pid2,...
     * Four valid uids: 1110045 (user 11, ru.yandex.auth, pids 2001+2002),
     *                  10045   (user 0,  ru.yandex.auth, pid 3001),
     *                  1110200 (user 11, com.ex5.devtool, pid 4001),
     *                  1000    (user 0,  com.android.car, pid 5001).
     * Two bad lines to verify they are silently skipped.
     */
    static String reportA() {
        return "cpu  10000 0 0 0 0 0 0 0 0 0\n"
            + "U|1110045|1000|0|2001,2002,\n"   // ticks=1000; trailing comma in pids is fine
            + "U|10045|50|50|3001\n"             // ticks=100
            + "U|1110200|400|100|4001\n"         // ticks=500
            + "U|1000|300|100|5001\n"            // ticks=400
            + "U|bad|1|0|7001\n"                // non-numeric uid -> skip
            + "U|9999|notnum|0|8001\n";         // non-numeric ticks -> skip
    }

    static String reportB() {
        return "cpu  10600 0 0 0 0 0 0 0 0 0\n"
            + "U|1110045|1060|0|2001,2002,\n"   // delta=60, 60/600=10%
            + "U|10045|50|50|3001\n"             // delta=0, 0%
            + "U|1110200|406|100|4001\n"         // delta=6, 1%
            + "U|1000|360|100|5001\n"            // delta=60, 10%
            + "bad line\n"
            + "U|\n";                            // too few fields -> skip
    }

    /**
     * tasks_ds.txt format: *APP* ProcessRecord lines + meminfo KB lines.
     * PSS values: pid2001=163840KB(160MB), pid2002=4096KB(4MB), pid3001=163840KB,
     *             pid4001=98304KB(96MB), pid5001=122880KB(120MB).
     */
    static String ds() {
        return "  *APP* UID 1110045 ProcessRecord{abc123 2001:ru.yandex.auth/u11a45}\n"
            + "  *APP* UID 1110045 ProcessRecord{def456 2002:ru.yandex.auth:push/u11a45}\n"
            + "  *APP* UID 10045 ProcessRecord{ghi789 3001:ru.yandex.auth/u0a45}\n"
            + "  *APP* UID 1110200 ProcessRecord{jkl012 4001:com.ex5.devtool/u11a200}\n"
            + "  *APP* UID 1000 ProcessRecord{mno345 5001:com.android.car/u0a0}\n"
            + "    163,840K: ru.yandex.auth (pid 2001)\n"
            + "    4,096K: ru.yandex.auth:push (pid 2002)\n"
            + "    163,840K: ru.yandex.auth (pid 3001)\n"
            + "    98,304K: com.ex5.devtool (pid 4001)\n"
            + "    122,880K: com.android.car (pid 5001)\n"
            + "this line has no K: marker\n"           // ignored
            + "    bad_numK: some.pkg (pid 9999)\n";   // non-numeric PSS -> ignored
    }

    static final TaskStats.Apps APPS = pkg -> {
        switch (pkg) {
            case "ru.yandex.auth":  return new TaskStats.AppInfo("Yandex Auth",   false, 100L << 20);
            case "com.ex5.devtool": return new TaskStats.AppInfo("EX5 Dev Tool",  false, 10L  << 20);
            case "com.android.car": return new TaskStats.AppInfo("Car service",   true,  50L  << 20);
            default: return null;
        }
    };

    // ---- Tests --------------------------------------------------------------------------

    public static void main(String[] args) throws Exception {

        // --- parse() ---
        TaskStats.Sample a = TaskStats.parse(reportA());
        check("parses total ticks", a != null && a.totalTicks == 10000);
        check("correct uid count: 4 valid, 2 bad lines skipped", a != null && a.procs.size() == 4);
        TaskStats.Proc p0 = a.procs.get(0);
        check("uid and ticks for first proc", p0.uid == 1110045 && p0.ticks == 1000);
        check("user = uid/100000", p0.user == 11 && a.procs.get(1).user == 0);
        check("pids list parsed (trailing comma ok)", p0.pids.size() == 2
              && p0.pids.get(0) == 2001 && p0.pids.get(1) == 2002);
        check("ticks = user + sys", a.procs.get(1).ticks == 100);  // 50+50
        check("no header is no report", TaskStats.parse("U|1000|1|0|5001\n") == null
              && TaskStats.parse(null) == null);

        // --- parseDs() ---
        TaskStats.Names ds = TaskStats.parseDs(ds());
        check("parseDs: pidPkg has 5 entries", ds.pidPkg.size() == 5);
        check("parseDs: :push suffix stripped for pid 2002",
              "ru.yandex.auth".equals(ds.pidPkg.get(2002)));
        check("parseDs: pid 5001 -> com.android.car",
              "com.android.car".equals(ds.pidPkg.get(5001)));
        check("parseDs: pidPss has 5 entries", ds.pidPss.size() == 5);
        check("parseDs: PSS in bytes (163840 KB -> bytes)", ds.pidPss.get(2001) == 163840L * 1024);
        check("parseDs: 4096 KB -> bytes", ds.pidPss.get(2002) == 4096L * 1024);
        check("parseDs: bad PSS line ignored", !ds.pidPss.containsKey(9999));
        check("parseDs: null text returns empty Names",
              TaskStats.parseDs(null).pidPkg.isEmpty() && TaskStats.parseDs(null).pidPss.isEmpty());

        // --- enrich() ---
        TaskStats.enrich(a, ds);
        check("enrich sets pkg from pid lookup",
              "ru.yandex.auth".equals(a.procs.get(0).pkg)
              && "com.android.car".equals(a.procs.get(3).pkg));
        // A uid with empty pids stays null
        TaskStats.Sample noName = TaskStats.parse("cpu  1 0 0 0\nU|10001|5|5|\n");
        TaskStats.enrich(noName, ds);
        check("enrich keeps null for uid with no matching pids",
              noName != null && noName.procs.get(0).pkg == null);

        // --- cpuPcts() ---
        TaskStats.Sample b = TaskStats.parse(reportB());
        TaskStats.enrich(b, ds);
        Map<Integer, Float> pcts = TaskStats.cpuPcts(a, b);
        check("cpu delta: uid1110045 60/600 = 10%",
              Math.abs(pcts.get(1110045) - 10f) < 0.001f);
        check("cpu delta: uid1110200 6/600 = 1%",
              Math.abs(pcts.get(1110200) - 1f) < 0.001f);
        check("cpu delta: uid10045 = 0%", pcts.get(10045) == 0f);
        check("no previous sample: no percentages", TaskStats.cpuPcts(null, b).isEmpty());
        TaskStats.Sample c = TaskStats.parse("cpu  10600 0 0 0\n");
        check("no total delta: no percentages", TaskStats.cpuPcts(b, c).isEmpty());

        // --- parseDu() ---
        Map<String, Long> du = TaskStats.parseDu(
            "2048\t/data/user/0/ru.yandex.auth\n"
            + "1024\t/data/user/11/ru.yandex.auth\n"
            + "512\t/data/user/11/com.ex5.devtool\n"
            + "bad\n9\t/x/y\n");
        check("du parsed per user/package in bytes",
              du.size() == 3 && du.get("0/ru.yandex.auth") == 2048L * 1024);

        // --- build() ---
        TaskStats.Table all = TaskStats.build(b, pcts, ds, APPS, du, TaskStats.Filter.ALL, "com.ex5.devtool");
        check("two sections: apps and system",
              all.apps.size() == 2 && all.system.size() == 1);

        TaskStats.Row yandex = all.apps.get(0);  // sorted by cpu desc: 10% first
        check("multi-user package is a group",
              yandex.group && yandex.count == 2 && yandex.children.size() == 2);
        check("group children carry users 0 and 11",
              yandex.children.get(0).user == 0 && yandex.children.get(1).user == 11
              && yandex.children.get(1).child);
        // PSS memory: uid1110045(2001+2002) + uid10045(3001) = (163840+4096+163840)*1024
        check("group sums cpu and pss memory",
              Math.abs(yandex.cpu - 10f) < 0.01f
              && yandex.mem == (163840L + 4096 + 163840) * 1024);
        // storage: APK(100MB) + du(2048+1024)*1024; shared once per package
        check("storage: apk once + both du folders",
              yandex.storage == (100L << 20) + 3072L * 1024);
        check("child rows have no storage cell",
              yandex.children.get(0).storage == -1 && yandex.children.get(1).storage == -1);
        check("detail contains pkg name",
              "ru.yandex.auth".equals(yandex.children.get(0).detail));

        TaskStats.Row self = all.apps.get(1);   // com.ex5.devtool at 1%
        check("own package flagged as self",
              self.self && !self.group && self.user == 11);

        TaskStats.Row car = all.system.get(0);
        check("system app: no storage shown", car.system && car.storage == -1);

        check("totals: cpu sum matches rows",
              Math.abs(all.cpu - (yandex.cpu + self.cpu + car.cpu)) < 0.001f && all.cpuKnown);
        check("totals: storage excludes system apps",
              all.storage == yandex.storage + self.storage);

        // --- Filters ---
        TaskStats.Table u11 = TaskStats.build(b, pcts, ds, APPS, du, TaskStats.Filter.USER11, "com.ex5.devtool");
        check("user 11 filter: 2 rows, no group, no system",
              u11.system.isEmpty() && u11.apps.size() == 2 && !u11.apps.get(0).group);
        // mem: uid1110045 PSS + uid1110200 PSS = (163840+4096+98304)*1024
        check("user 11 totals: pss memory and storage",
              u11.mem == (163840L + 4096 + 98304) * 1024
              && u11.storage == (100L << 20) + 1024L * 1024 + (10L << 20) + 512L * 1024);

        TaskStats.Table u0 = TaskStats.build(b, pcts, ds, APPS, du, TaskStats.Filter.USER0, "com.ex5.devtool");
        check("user 0 filter: 1 app + 1 system",
              u0.system.size() == 1 && u0.apps.size() == 1);

        TaskStats.Table sys = TaskStats.build(b, pcts, ds, APPS, du, TaskStats.Filter.SYSTEM, "x");
        check("system filter: only system rows",
              sys.apps.isEmpty() && sys.system.size() == 1 && sys.storage == 0);

        // proc with null pkg (empty pids, enrich cannot find it) -> not shown in table
        check("proc with null pkg not shown in table",
              TaskStats.build(noName, new HashMap<>(), ds, APPS, null, TaskStats.Filter.ALL, "").apps.isEmpty()
              && TaskStats.build(noName, new HashMap<>(), ds, APPS, null, TaskStats.Filter.ALL, "").system.isEmpty());

        // unknown package (valid name, not in APPS) -> treated as system
        TaskStats.Names extraNames = new TaskStats.Names();
        extraNames.pidPkg.put(7001, "com.unknown.vendor");
        extraNames.pidPss.put(7001, 1024L * 1024);
        TaskStats.Sample unkSamp = TaskStats.parse("cpu  1 0 0 0\nU|10001|5|5|7001\n");
        TaskStats.enrich(unkSamp, extraNames);
        check("unknown package treated as system",
              TaskStats.build(unkSamp, new HashMap<>(), extraNames, APPS, null, TaskStats.Filter.ALL, "").system.size() == 1);

        check("first sample: cpu unknown",
              !TaskStats.build(b, TaskStats.cpuPcts(null, b), ds, APPS, du, TaskStats.Filter.ALL, "").cpuKnown);

        // --- running() ---
        check("still running: pkg found under correct user",
              TaskStats.running(b, "ru.yandex.auth", 11) && TaskStats.running(b, "ru.yandex.auth", 0));
        check("not running: wrong user or missing pkg",
              !TaskStats.running(b, "ru.yandex.auth", 10)
              && !TaskStats.running(b, "com.none.x", 0)
              && !TaskStats.running(null, "x", 0));

        // --- heatAlpha() ---
        check("heat alpha scale",
              TaskStats.heatAlpha(0f, TaskStats.CPU_FULL) == 0f
              && Math.abs(TaskStats.heatAlpha(6.3f, TaskStats.CPU_FULL) - 0.55f) < 0.001f
              && TaskStats.heatAlpha(50f, TaskStats.CPU_FULL) == 0.55f
              && Math.abs(TaskStats.heatAlpha(1.1f, TaskStats.CPU_FULL) - 0.096f) < 0.01f);
        check("heat alpha NaN-safe", TaskStats.heatAlpha(Float.NaN, 1f) == 0f);

        // --- size() ---
        check("size format",
              TaskStats.size(317L << 20).equals("317 MB")
              && TaskStats.size(3L << 30).equals("3.0 GB")
              && TaskStats.size(-1).isEmpty());

        // --- forceStopCommand() ---
        check("force-stop command",
              "am force-stop --user 11 ru.yandex.auth".equals(
                  TaskStats.forceStopCommand(11, "ru.yandex.auth")));
        check("force-stop rejects shell metacharacters",
              TaskStats.forceStopCommand(0, "com.a;reboot") == null
              && TaskStats.forceStopCommand(0, "com.a b") == null
              && TaskStats.forceStopCommand(0, "com.a$(id)") == null
              && TaskStats.forceStopCommand(0, "com.a|x") == null
              && TaskStats.forceStopCommand(0, null) == null);
        check("force-stop rejects bad users and plain words",
              TaskStats.forceStopCommand(-1, "com.a.b") == null
              && TaskStats.forceStopCommand(0, "reboot") == null);

        // --- command() ---
        String dir = "/data/media/11/Android/data/com.ex5.devtool/files";
        String cmd = TaskStats.command(dir);
        check("tasks command fits GMW limit",
              cmd != null && cmd.getBytes("UTF-8").length <= GmwClient.MAX_COMMAND_BYTES);
        check("tasks command: heartbeat exit, ~2 s cadence, single loop, background",
              cmd.contains("-le 5") && cmd.contains(TaskStats.HEARTBEAT)
              && cmd.contains("sleep 1") && cmd.endsWith("&")
              && cmd.contains(".tpid"));   // newest run wins, older loops exit
        check("tasks command: acct cpu source, AMS lastPss (no meminfo: it times out on the car)",
              cmd.contains("/acct/uid_*") && cmd.contains("cpuacct.stat")
              && cmd.contains("dumpsys activity processes")
              && cmd.contains("lastPss") && !cmd.contains("dumpsys meminfo") && cmd.contains("I%5"));
        check("tasks command: per-run tmp-then-mv, ls -d, no du in the loop script",
              cmd.contains("mv $D/.t$$ $D/" + TaskStats.REPORT)       // per-script temp names: two overlapping
              && cmd.contains("mv $D/.d$I $D/" + TaskStats.DS_REPORT)  // runs must not clobber each other
              && cmd.contains("ls -d /acct/uid_*/pid_*")                // one ls for every pid dir, not a fork per uid
              && !cmd.contains("du -sk"));                              // du is per visit: a reused loop never re-ran it
        String duCmd = TaskStats.duCommand(dir, "42");
        check("du command: every user's data dirs into the tagged report, older ones removed, background",
              duCmd != null && duCmd.contains("du -sk /data/user/*/*") && duCmd.contains("$D/" + TaskStats.duReport("42"))
              && duCmd.contains("rm -f $D/tasks_du_*.txt;") && duCmd.endsWith("&") && duCmd.length() < GmwClient.MAX_COMMAND_BYTES
              && "tasks_du_42.txt".equals(TaskStats.duReport("42")));
        check("du command refuses unsafe dir or tag",
              TaskStats.duCommand("/x;id", "42") == null && TaskStats.duCommand(dir, "4 2") == null && TaskStats.duCommand(dir, null) == null);
        // grep -H / ls -d report lines (car format)
        TaskStats.Sample g = TaskStats.parse("cpu  100 0 100 800 0 0 0 0 0 0\n"
                + "/acct/uid_1110155/cpuacct.stat:user 700\n/acct/uid_1110155/cpuacct.stat:system 190\n"
                + "/acct/uid_1110155/pid_21610\n/acct/uid_1110155/pid_8060\n/acct/uid_0/cpuacct.stat:user 5\n");
        check("acct lines: two uids, ticks summed, user from uid, pids listed",
              g != null && g.procs.size() == 2 && g.procs.get(0).uid == 1110155 && g.procs.get(0).ticks == 890
              && g.procs.get(0).user == 11 && g.procs.get(0).pids.size() == 2 && g.procs.get(1).ticks == 5);
        TaskStats.Names ln = TaskStats.parseDs(
                "  *APP* UID 1110155 ProcessRecord{db04126 21610:com.example.app/u11a155}\n"
                + "    lastPss=17MB lastSwapPss=0.00 lastCachedPss=0.00 lastRss=115MB\n"
                + "  *PERS* UID 1000 ProcessRecord{a45d996 3914:com.example.svc/1000}\n"
                + "    lastPss=5.5MB lastSwapPss=0.00\n"
                + "  PID #4818: ProcessRecord{ac21ce5 4818:com.example.other/1000}\n");
        check("lastPss: names for every ProcessRecord, PSS for the record above it",
              "com.example.app".equals(ln.pidPkg.get(21610)) && "com.example.other".equals(ln.pidPkg.get(4818))
              && ln.pidPss.get(21610) == 17L * 1024 * 1024 && ln.pidPss.get(3914) == (long) (5.5 * 1024 * 1024)
              && !ln.pidPss.containsKey(4818));
        check("tasks command is read-only",
              !cmd.contains("setprop") && !cmd.contains("kill")
              && !cmd.contains("rm ") && !cmd.contains("force-stop"));
        check("tasks command refuses unsafe dir",
              TaskStats.command("/x;id") == null && TaskStats.command("/a/../b") == null);
        String mock = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("tools/mock_gmw.py")), "UTF-8");
        check("mock_gmw.py carries the exact tasks script",
              mock.contains(TaskStats.script("{D}")));

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("TaskStatsTest OK");
    }
}
