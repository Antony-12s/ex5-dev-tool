package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Pure logic for the Tasks page (Windows 11 Task Manager style). One self-exiting root script (started through GMW
 * while the page is visible) lists app processes every 2 s and measures app data folders once (du). This class builds
 * that script and the force-stop command, parses the reports, does the CPU delta math and groups processes per package
 * and user with filtered totals. No Android APIs.
 */
public final class TaskStats {
    public static final String REPORT = "tasks.txt";
    public static final String HEARTBEAT = "tasks.hb";
    public static final String DU_REPORT = "tasks_du.txt";
    public static final long PAGE_BYTES = 4096;
    /** Heat shading: alpha 0.55 at these values (from the approved mock). */
    public static final float CPU_FULL = 6.3f;
    public static final float BYTES_FULL = 340f * 1024 * 1024;
    public static final float MAX_ALPHA = 0.55f;

    private static final Pattern SAFE_DIR = Pattern.compile("/[A-Za-z0-9_./-]+");
    private static final Pattern PKG = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    public enum Filter { ALL, USER0, USER11, SYSTEM }

    private TaskStats() {}

    /** Script text for an already-checked directory (package-private so the mock check can use a placeholder). */
    static String script(String dir) {
        return "D=" + dir + ";"
                + "(du -sk /data/user/*/* >$D/.du.tmp 2>/dev/null;chmod 666 $D/.du.tmp;mv $D/.du.tmp $D/" + DU_REPORT + ") </dev/null >/dev/null 2>&1 &"
                + "(while [ $(($(date +%s)-$(cat $D/" + HEARTBEAT + " 2>/dev/null||echo 0))) -le 5 ];do "
                + "ls -ln /proc|awk 'BEGIN{getline t<\"/proc/stat\";print t}"
                + "$NF~/^[0-9]+$/{p=\"/proc/\"$NF;c=\"\";getline c<(p\"/cmdline\");close(p\"/cmdline\");"
                + "if($3<10000&&c!~/^[a-z][A-Za-z0-9_]*\\.[A-Za-z0-9_]/)next;"
                + "s=\"\";getline s<(p\"/stat\");close(p\"/stat\");print \"P|\"$3\"|\"c\"|\"s}' >$D/.tasks.tmp 2>/dev/null;"
                + "chmod 666 $D/.tasks.tmp;mv $D/.tasks.tmp $D/" + REPORT + ";sleep 2;done) </dev/null >/dev/null 2>&1 &";
    }

    /** Root command for GMW, or null when the directory is not a plain absolute path. Read-only apart from the reports. */
    public static String command(String dir) {
        if (dir == null || !SAFE_DIR.matcher(dir).matches() || dir.contains("..")) return null;
        String s = script(dir);
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES ? s : null;
    }

    /** {@code am force-stop --user U pkg}, or null when the user or package name could carry anything unsafe. */
    public static String forceStopCommand(int user, String pkg) {
        if (user < 0 || user > 9999 || !PermCommand.isSafeName(pkg)) return null;
        return "am force-stop --user " + user + " " + pkg;
    }

    public static final class Proc {
        public int pid, uid, user;
        public String pkg, process;   // pkg without the ":suffix", process = full name
        public long ticks, rssBytes;
    }

    public static final class Sample {
        public long totalTicks;
        public final List<Proc> procs = new ArrayList<>();
    }

    public static Sample parse(String text) {
        if (text == null) return null;
        Sample s = new Sample();
        boolean header = false;
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.startsWith("cpu ")) {
                long[] t = SysStats.cpuTimes(line.trim().split("\\s+"));
                if (t != null) { s.totalTicks = t[0]; header = true; }
                continue;
            }
            if (!line.startsWith("P|")) continue;
            String[] f = line.split("\\|", 4);
            if (f.length < 4) continue;
            Proc p = new Proc();
            try { p.uid = Integer.parseInt(f[1].trim()); } catch (NumberFormatException e) { continue; }
            p.user = p.uid / 100000;
            String cmd = f[2];
            int nul = cmd.indexOf('\u0000');
            if (nul >= 0) cmd = cmd.substring(0, nul);
            cmd = cmd.trim();
            int colon = cmd.indexOf(':');
            p.process = cmd;
            p.pkg = colon > 0 ? cmd.substring(0, colon) : cmd;
            if (!PKG.matcher(p.pkg).matches()) continue;
            String stat = f[3];
            int close = stat.lastIndexOf(')');
            if (close < 0) continue;
            try {
                p.pid = Integer.parseInt(stat.substring(0, stat.indexOf(' ')).trim());
                String[] t = stat.substring(close + 1).trim().split("\\s+");
                if (t.length < 22) continue;
                p.ticks = Long.parseLong(t[11]) + Long.parseLong(t[12]);  // utime + stime (fields 14, 15)
                p.rssBytes = Long.parseLong(t[21]) * PAGE_BYTES;          // rss pages (field 24)
            } catch (RuntimeException e) {
                continue;
            }
            s.procs.add(p);
        }
        return header ? s : null;
    }

    /** du -sk lines ("123\t/data/user/11/com.foo") -> "11/com.foo" -> bytes. */
    public static Map<String, Long> parseDu(String text) {
        Map<String, Long> out = new HashMap<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] f = line.trim().split("\\s+", 2);
            if (f.length < 2 || !f[1].startsWith("/data/user/")) continue;
            String[] parts = f[1].substring("/data/user/".length()).split("/");
            if (parts.length != 2) continue;
            try { out.put(parts[0] + "/" + parts[1], Long.parseLong(f[0]) * 1024); } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    /**
     * pid -> CPU % like Windows: process ticks over the ticks of ALL cores in the same interval (the aggregate "cpu"
     * line already counts every core, i.e. elapsed x cores), so the per-process values add up to the CPU total.
     * Empty when there is no previous sample; a process new since the previous sample reads 0.
     */
    public static Map<Integer, Float> cpuPcts(Sample prev, Sample cur) {
        Map<Integer, Float> out = new HashMap<>();
        if (prev == null || cur == null) return out;
        long dt = cur.totalTicks - prev.totalTicks;
        if (dt <= 0) return out;
        Map<Integer, Long> before = new HashMap<>();
        for (Proc p : prev.procs) before.put(p.pid, p.ticks);
        for (Proc p : cur.procs) {
            Long b = before.get(p.pid);
            long d = b == null || p.ticks < b ? 0 : p.ticks - b;
            out.put(p.pid, 100f * d / dt);
        }
        return out;
    }

    /** What PackageManager says about a package; null from the lookup = unknown (treated as system). */
    public static final class AppInfo {
        public final String label;
        public final boolean system;
        public final long apkBytes;
        public AppInfo(String label, boolean system, long apkBytes) { this.label = label; this.system = system; this.apkBytes = apkBytes; }
    }

    public interface Apps { AppInfo info(String pkg); }

    public static final class Row {
        public String pkg, label, detail;
        public int user = -1;            // -1 on a group row
        public boolean system, self, group, child;
        public int count = 1;            // users in a group
        public float cpu;
        public long mem;
        public long storage = -1;        // -1 = not shown ("—" for system apps, blank on child rows)
        public final List<Row> children = new ArrayList<>();
    }

    public static final class Table {
        public final List<Row> apps = new ArrayList<>(), system = new ArrayList<>();
        public float cpu;
        public long mem, storage;
        public boolean cpuKnown;
    }

    public static boolean visible(Filter f, int user, boolean system) {
        switch (f) {
            case USER0: return user == 0;
            case USER11: return user == 11;
            case SYSTEM: return system;
            default: return true;
        }
    }

    public static Table build(Sample cur, Map<Integer, Float> pcts, Apps apps, Map<String, Long> du, Filter filter, String selfPkg) {
        Table table = new Table();
        if (cur == null) return table;
        table.cpuKnown = pcts != null && !pcts.isEmpty();
        Map<String, TreeMap<Integer, List<Proc>>> byPkg = new TreeMap<>();
        Map<String, AppInfo> infos = new HashMap<>();
        for (Proc p : cur.procs) {
            AppInfo info = infos.computeIfAbsent(p.pkg, k -> apps == null ? null : apps.info(k));
            boolean system = info == null || info.system;
            if (!visible(filter, p.user, system)) continue;
            byPkg.computeIfAbsent(p.pkg, k -> new TreeMap<>()).computeIfAbsent(p.user, k -> new ArrayList<>()).add(p);
        }
        for (Map.Entry<String, TreeMap<Integer, List<Proc>>> e : byPkg.entrySet()) {
            String pkg = e.getKey();
            AppInfo info = infos.get(pkg);
            boolean system = info == null || info.system;
            List<Row> perUser = new ArrayList<>();
            long data = 0;
            boolean dataKnown = false;
            for (Map.Entry<Integer, List<Proc>> u : e.getValue().entrySet()) {
                Row r = row(pkg, info, system, selfPkg);
                r.user = u.getKey();
                java.util.TreeSet<String> extra = new java.util.TreeSet<>();
                for (Proc p : u.getValue()) {
                    Float pct = pcts == null ? null : pcts.get(p.pid);
                    r.cpu += pct == null ? 0 : pct;
                    r.mem += p.rssBytes;
                    if (!p.process.equals(pkg)) extra.add(p.process.substring(pkg.length()));
                }
                r.detail = pkg + (extra.isEmpty() ? "" : " · " + String.join(" ", extra));
                Long d = du == null ? null : du.get(r.user + "/" + pkg);
                if (d != null) { data += d; dataKnown = true; }
                if (!system) r.storage = storageOf(info, d);
                perUser.add(r);
            }
            Row top;
            if (perUser.size() == 1) {
                top = perUser.get(0);
            } else {
                top = row(pkg, info, system, selfPkg);
                top.group = true;
                top.count = perUser.size();
                top.detail = pkg;
                for (Row c : perUser) {
                    c.child = true;
                    c.storage = -1;   // the package's storage is shown once, on the group row
                    top.cpu += c.cpu;
                    top.mem += c.mem;
                    top.children.add(c);
                }
            }
            if (!system) top.storage = storageOf(info, dataKnown ? data : null);
            table.cpu += top.cpu;
            table.mem += top.mem;
            if (!system && top.storage > 0) table.storage += top.storage;
            (system ? table.system : table.apps).add(top);
        }
        java.util.Comparator<Row> order = (a, b) -> a.cpu != b.cpu ? Float.compare(b.cpu, a.cpu)
                : a.mem != b.mem ? Long.compare(b.mem, a.mem) : a.label.compareToIgnoreCase(b.label);
        Collections.sort(table.apps, order);
        Collections.sort(table.system, order);
        return table;
    }

    private static Row row(String pkg, AppInfo info, boolean system, String selfPkg) {
        Row r = new Row();
        r.pkg = pkg;
        r.label = info != null && info.label != null && !info.label.isEmpty() ? info.label : pkg;
        r.system = system;
        r.self = pkg.equals(selfPkg);
        return r;
    }

    /** APK once + the data folders that are known; -1 when nothing is known. */
    private static long storageOf(AppInfo info, Long data) {
        long apk = info == null ? 0 : info.apkBytes;
        if (apk <= 0 && data == null) return -1;
        return Math.max(0, apk) + (data == null ? 0 : data);
    }

    /** True when any process of {@code pkg} still runs under {@code user}. */
    public static boolean running(Sample s, String pkg, int user) {
        if (s == null) return false;
        for (Proc p : s.procs) if (p.user == user && p.pkg.equals(pkg)) return true;
        return false;
    }

    /** Accent alpha for a heat-shaded cell: 0 for nothing, MAX_ALPHA at {@code full} and above. */
    public static float heatAlpha(float value, float full) {
        if (!(value > 0) || full <= 0) return 0f;
        return Math.min(MAX_ALPHA, MAX_ALPHA * value / full);
    }

    public static String pct(float v) { return String.format(Locale.US, "%.1f %%", v); }

    /** "317 MB", "1.2 GB". */
    public static String size(long bytes) {
        if (bytes < 0) return "";
        double mb = bytes / (1024.0 * 1024);
        if (mb >= 1024) return String.format(Locale.US, "%.1f GB", mb / 1024);
        return String.format(Locale.US, "%.0f MB", mb);
    }
}
