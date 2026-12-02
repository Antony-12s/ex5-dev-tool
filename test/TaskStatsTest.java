package com.ex5.devtool;

import java.util.HashMap;
import java.util.Map;

/** Plain-main tests for TaskStats (process report, grouping, totals, CPU math, heat, force-stop command). */
public final class TaskStatsTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    /** stat line: pid (comm) state + fields 4..24; utime=f14, stime=f15, rss=f24 (pages). */
    static String stat(int pid, String comm, long utime, long stime, long rssPages) {
        StringBuilder sb = new StringBuilder(pid + " (" + comm + ") S");
        for (int f = 4; f <= 52; f++) {
            long v = f == 14 ? utime : f == 15 ? stime : f == 24 ? rssPages : 0;
            sb.append(' ').append(v);
        }
        return sb.toString();
    }

    static String report(long total, long yandex11, long dev) {
        return "cpu  " + total + " 0 0 0 0 0 0 0 0 0\n"
                + "P|1110045|ru.yandex.auth|" + stat(2001, "ru.yandex.auth", yandex11, 0, 40000) + "\n"
                + "P|1110045|ru.yandex.auth:push\u0000\u0000|" + stat(2002, "ndex.auth:push", 10, 0, 1000) + "\n"
                + "P|10045|ru.yandex.auth|" + stat(3001, "ru.yandex.auth", 50, 50, 40000) + "\n"
                + "P|1110200|com.ex5.devtool|" + stat(4001, "com.ex5.devtool", dev, 0, 24000) + "\n"
                + "P|1000|com.android.car|" + stat(5001, "com.android.car", 300, 100, 30000) + "\n"
                + "P|1110300|/system/bin/weird|" + stat(6001, "weird", 1, 1, 1) + "\n"
                + "P|10077|com.broken.app|garbage without paren\n";
    }

    static final TaskStats.Apps APPS = pkg -> {
        switch (pkg) {
            case "ru.yandex.auth": return new TaskStats.AppInfo("Yandex Auth", false, 100L << 20);
            case "com.ex5.devtool": return new TaskStats.AppInfo("EX5 Dev Tool", false, 10L << 20);
            case "com.android.car": return new TaskStats.AppInfo("Car service", true, 50L << 20);
            default: return null;
        }
    };

    public static void main(String[] args) throws Exception {
        TaskStats.Sample a = TaskStats.parse(report(10000, 1000, 500));
        check("parses total ticks", a != null && a.totalTicks == 10000);
        check("keeps package processes, drops non-package and broken lines", a.procs.size() == 5);
        TaskStats.Proc push = a.procs.get(1);
        check("strips :process suffix for grouping, keeps detail", push.pkg.equals("ru.yandex.auth") && push.process.equals("ru.yandex.auth:push"));
        check("user from uid", a.procs.get(0).user == 11 && a.procs.get(2).user == 0 && a.procs.get(4).user == 0);
        check("ticks = utime + stime", a.procs.get(2).ticks == 100);
        check("rss pages to bytes", a.procs.get(0).rssBytes == 40000L * 4096);
        check("comm with spaces and parens", TaskStats.parse("cpu  1 0 0 0\nP|10001|com.a.b|" + stat(7, "a (b) c", 5, 5, 1) + "\n").procs.get(0).ticks == 10);
        check("no header is no report", TaskStats.parse("P|1|x|y\n") == null && TaskStats.parse(null) == null);

        TaskStats.Sample b = TaskStats.parse(report(10600, 1060, 506));
        Map<Integer, Float> pcts = TaskStats.cpuPcts(a, b);
        check("cpu delta: 60 of 600 ticks = 10 %", Math.abs(pcts.get(2001) - 10f) < 0.001f);
        check("cpu delta: 6 of 600 ticks = 1 %", Math.abs(pcts.get(4001) - 1f) < 0.001f);
        check("idle process 0 %", pcts.get(3001) == 0f);
        check("no previous sample: no percentages", TaskStats.cpuPcts(null, b).isEmpty());
        TaskStats.Sample c = TaskStats.parse("cpu  10600 0 0 0\n");
        check("no total delta: no percentages", TaskStats.cpuPcts(b, c).isEmpty());

        Map<String, Long> du = TaskStats.parseDu("2048\t/data/user/0/ru.yandex.auth\n1024\t/data/user/11/ru.yandex.auth\n512\t/data/user/11/com.ex5.devtool\nbad\n9\t/x/y\n");
        check("du parsed per user/package in bytes", du.size() == 3 && du.get("0/ru.yandex.auth") == 2048L * 1024);

        TaskStats.Table all = TaskStats.build(b, pcts, APPS, du, TaskStats.Filter.ALL, "com.ex5.devtool");
        check("two sections", all.apps.size() == 2 && all.system.size() == 1);
        TaskStats.Row yandex = all.apps.get(0);
        check("multi-user package is a group with a child per user", yandex.group && yandex.count == 2 && yandex.children.size() == 2);
        check("children carry users 0 and 11", yandex.children.get(0).user == 0 && yandex.children.get(1).user == 11 && yandex.children.get(1).child);
        check("group sums cpu and memory", Math.abs(yandex.cpu - 10f) < 0.01f && yandex.mem == (40000L + 1000 + 40000) * 4096);
        check("storage counted once: apk once + both data folders", yandex.storage == (100L << 20) + 3072L * 1024);
        check("child rows have no storage cell", yandex.children.get(0).storage == -1);
        check("process suffix kept as detail", yandex.children.get(1).detail.contains(":push"));
        TaskStats.Row self = all.apps.get(1);
        check("own package flagged", self.self && !self.group && self.user == 11);
        TaskStats.Row car = all.system.get(0);
        check("system app: no storage", car.system && car.storage == -1);
        check("totals: cpu sum matches the rows", Math.abs(all.cpu - (yandex.cpu + self.cpu + car.cpu)) < 0.001f && all.cpuKnown);
        check("totals: storage excludes system apps, package once", all.storage == yandex.storage + self.storage);

        TaskStats.Table u11 = TaskStats.build(b, pcts, APPS, du, TaskStats.Filter.USER11, "com.ex5.devtool");
        check("user 11 filter: no group, no system row", u11.system.isEmpty() && u11.apps.size() == 2 && !u11.apps.get(0).group);
        check("user 11 totals follow the filter", u11.mem == (40000L + 1000 + 24000) * 4096
                && u11.storage == (100L << 20) + 1024L * 1024 + (10L << 20) + 512L * 1024);
        TaskStats.Table u0 = TaskStats.build(b, pcts, APPS, du, TaskStats.Filter.USER0, "com.ex5.devtool");
        check("user 0 filter keeps user-0 system apps", u0.system.size() == 1 && u0.apps.size() == 1);
        TaskStats.Table sys = TaskStats.build(b, pcts, APPS, du, TaskStats.Filter.SYSTEM, "x");
        check("system filter", sys.apps.isEmpty() && sys.system.size() == 1 && sys.storage == 0);
        check("unknown package treated as system", TaskStats.build(TaskStats.parse("cpu  1 0 0 0\nP|10001|com.a.b|" + stat(7, "x", 5, 5, 1) + "\n"),
                new HashMap<>(), APPS, null, TaskStats.Filter.ALL, "").system.size() == 1);
        check("first sample: cpu unknown", !TaskStats.build(b, TaskStats.cpuPcts(null, b), APPS, du, TaskStats.Filter.ALL, "").cpuKnown);

        check("still running check", TaskStats.running(b, "ru.yandex.auth", 11) && !TaskStats.running(b, "ru.yandex.auth", 10) && !TaskStats.running(b, "com.none.x", 0));
        check("heat alpha scale", TaskStats.heatAlpha(0f, TaskStats.CPU_FULL) == 0f && Math.abs(TaskStats.heatAlpha(6.3f, TaskStats.CPU_FULL) - 0.55f) < 0.001f
                && TaskStats.heatAlpha(50f, TaskStats.CPU_FULL) == 0.55f && Math.abs(TaskStats.heatAlpha(1.1f, TaskStats.CPU_FULL) - 0.096f) < 0.01f);
        check("heat alpha NaN-safe", TaskStats.heatAlpha(Float.NaN, 1f) == 0f);
        check("size format", TaskStats.size(317L << 20).equals("317 MB") && TaskStats.size(3L << 30).equals("3.0 GB") && TaskStats.size(-1).isEmpty());

        check("force-stop command", "am force-stop --user 11 ru.yandex.auth".equals(TaskStats.forceStopCommand(11, "ru.yandex.auth")));
        check("force-stop rejects shell metacharacters", TaskStats.forceStopCommand(0, "com.a;reboot") == null && TaskStats.forceStopCommand(0, "com.a b") == null
                && TaskStats.forceStopCommand(0, "com.a$(id)") == null && TaskStats.forceStopCommand(0, "com.a|x") == null && TaskStats.forceStopCommand(0, null) == null);
        check("force-stop rejects bad users and plain words", TaskStats.forceStopCommand(-1, "com.a.b") == null && TaskStats.forceStopCommand(0, "reboot") == null);

        String dir = "/data/media/11/Android/data/com.ex5.devtool/files";
        String cmd = TaskStats.command(dir);
        check("tasks command fits GMW limit", cmd != null && cmd.getBytes("UTF-8").length <= GmwClient.MAX_COMMAND_BYTES);
        check("tasks command: heartbeat exit, 2 s cadence, background", cmd.contains("-le 5") && cmd.contains(TaskStats.HEARTBEAT) && cmd.contains("sleep 2") && cmd.endsWith("&"));
        check("tasks command: tmp then mv, du once", cmd.contains("mv $D/.tasks.tmp $D/" + TaskStats.REPORT) && cmd.contains("du -sk /data/user/*/*") && cmd.indexOf("du -sk") < cmd.indexOf("while"));
        check("tasks command is read-only", !cmd.contains("setprop") && !cmd.contains("kill") && !cmd.contains("rm ") && !cmd.contains("force-stop"));
        check("tasks command refuses unsafe dir", TaskStats.command("/x;id") == null && TaskStats.command("/a/../b") == null);
        String mock = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("tools/mock_gmw.py")), "UTF-8");
        check("mock_gmw.py carries the exact tasks script", mock.contains(TaskStats.script("{D}")));

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("TaskStatsTest OK");
    }
}
