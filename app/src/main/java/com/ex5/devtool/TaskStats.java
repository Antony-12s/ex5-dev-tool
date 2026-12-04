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
 * Pure logic for the Tasks page (Windows 11 Task Manager style). One self-exiting root script (started
 * through GMW while the page is visible) reads per-uid CPU from /acct every 2 s and writes tasks.txt;
 * every ~10 s the same script also runs dumpsys activity processes + dumpsys meminfo and writes
 * tasks_ds.txt for package names and PSS memory. /proc is not used: the car mounts it hidepid=invisible
 * and GMW (uid 0, no readproc group) cannot see other users' processes there. No Android APIs.
 */
public final class TaskStats {
    public static final String REPORT    = "tasks.txt";
    public static final String HEARTBEAT = "tasks.hb";
    public static final String DU_PREFIX = "tasks_du_";
    public static final String DS_REPORT = "tasks_ds.txt";

    /** Heat shading: alpha 0.55 at these values (from the approved mock). */
    public static final float CPU_FULL   = 6.3f;
    public static final float BYTES_FULL = 340f * 1024 * 1024;
    public static final float MAX_ALPHA  = 0.55f;

    private static final Pattern SAFE_DIR = Pattern.compile("/[A-Za-z0-9_./-]+");
    private static final Pattern PKG      = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    public enum Filter { ALL, USER0, USER11, SYSTEM }

    private TaskStats() {}

    // ---- Script builder ----------------------------------------------------------------

    /**
     * Script text for an already-checked directory (package-private so the mock check can use a
     * placeholder). Main loop every 2 s: reads /proc/stat for the cpu total and /acct/uid_* for
     * per-uid tick counts and pid lists, writes tasks.txt. Every 5th iteration (~10 s): dumps
     * dumpsys activity processes | grep *APP* and dumpsys meminfo | grep K: into tasks_ds.txt.
     * du is a separate request per page visit ({@link #duCommand}): a loop still running from the last visit
     * is reused, so a du at loop start would never run again for the new visit.
     */
    static String script(String dir) {
        return "D=" + dir + ";"
            + "(I=0;echo $$>$D/.tpid;while [ $(($(date +%s)-$(cat $D/" + HEARTBEAT + " 2>/dev/null||echo 0))) -le 5 ]&&[ \"$(cat $D/.tpid)\" = $$ ];do "
            + "head -1 /proc/stat>$D/.t$$;grep -H . /acct/uid_*/cpuacct.stat>>$D/.t$$;ls -d /acct/uid_*/pid_*>>$D/.t$$ 2>/dev/null;"
            + "chmod 666 $D/.t$$;mv $D/.t$$ $D/" + REPORT + ";"
            + "if [ $((I%5)) -eq 0 ];then (dumpsys activity processes|grep -F -e 'ProcessRecord{' -e lastPss=>$D/.d$I;chmod 666 $D/.d$I;mv $D/.d$I $D/" + DS_REPORT + ")& fi;I=$((I+1));"
            + "sleep 1;done) </dev/null >/dev/null 2>&1 &";
    }

    /** Per-visit du report name; a new name each visit (see AppList.isTag for why names are never reused). */
    public static String duReport(String tag) { return DU_PREFIX + tag + ".txt"; }

    /** Root command: du of every user's app data dirs into duReport(tag), older du reports removed; null when dir or tag is unsafe. */
    public static String duCommand(String dir, String tag) {
        if (dir == null || !SAFE_DIR.matcher(dir).matches() || dir.contains("..") || !AppList.isTag(tag)) return null;
        return "D=" + dir + ";(rm -f $D/" + DU_PREFIX + "*.txt;du -sk /data/user/*/* >$D/.du.tmp 2>/dev/null;chmod 666 $D/.du.tmp;mv $D/.du.tmp $D/"
            + duReport(tag) + ") </dev/null >/dev/null 2>&1 &";
    }

    /** Root command for GMW, or null when the directory is not a plain absolute path or over the byte limit. */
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

    // ---- Data structures ----------------------------------------------------------------

    /**
     * One uid entry from /acct/uid_N (one per running uid per sample). pkg is null until
     * {@link #enrich} fills it in from a Names lookup.
     */
    public static final class Proc {
        public int uid, user;
        public String pkg;                                     // set by enrich(); null until then
        public long ticks;                                     // user+sys clock ticks from cpuacct.stat
        public final List<Integer> pids = new ArrayList<>();   // from /acct/uid_N/pid_* dirs
    }

    /** Main tick sample (from tasks.txt, written every ~2 s). */
    public static final class Sample {
        public long totalTicks;         // aggregate cpu ticks from /proc/stat
        public final List<Proc> procs = new ArrayList<>();  // one entry per uid
    }

    /**
     * Package names and PSS memory from dumpsys (from tasks_ds.txt, written every ~10 s).
     * Update taskNames on the UI thread when a newer file arrives, then call enrich().
     */
    public static final class Names {
        /** pid to base package name (ProcessRecord lines; colon-suffix stripped). */
        public final Map<Integer, String> pidPkg = new HashMap<>();
        /** pid to PSS in bytes (dumpsys meminfo comma-KB format, multiplied by 1024). */
        public final Map<Integer, Long>   pidPss = new HashMap<>();
    }

    // ---- Parsing ------------------------------------------------------------------------

    /**
     * Parse tasks.txt: a {@code cpu} line from /proc/stat followed by
     * {@code U|uid|user_ticks|sys_ticks|pid1,pid2,...} lines from /acct.
     * Returns null when there is no cpu header (stale or partial write).
     */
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
            if (line.startsWith("/acct/uid_")) { acctLine(s, line); continue; }
            if (!line.startsWith("U|")) continue;
            String[] f = line.split("\\|", 5);   // U|uid|user_ticks|sys_ticks|pids
            if (f.length < 4) continue;
            Proc p = new Proc();
            try {
                p.uid = Integer.parseInt(f[1].trim());
                long u = Long.parseLong(f[2].trim());
                long y = Long.parseLong(f[3].trim());
                p.ticks = u + y;
            } catch (NumberFormatException e) { continue; }
            p.user = p.uid / 100000;
            if (f.length >= 5) {
                for (String ps : f[4].split(",")) {
                    ps = ps.trim();
                    if (ps.isEmpty()) continue;
                    try { p.pids.add(Integer.parseInt(ps)); } catch (NumberFormatException ignored) {}
                }
            }
            s.procs.add(p);
        }
        return header ? s : null;
    }

    /** One /acct line: {@code /acct/uid_N/cpuacct.stat:user T}, {@code ...:system T} or {@code /acct/uid_N/pid_P}. */
    private static void acctLine(Sample s, String line) {
        int slash = line.indexOf('/', 10);
        if (slash < 0) return;
        int uid;
        try { uid = Integer.parseInt(line.substring(10, slash)); } catch (NumberFormatException e) { return; }
        Proc p = null;
        for (Proc q : s.procs) if (q.uid == uid) { p = q; break; }
        if (p == null) { p = new Proc(); p.uid = uid; p.user = uid / 100000; s.procs.add(p); }
        String rest = line.substring(slash + 1);
        try {
            if (rest.startsWith("pid_")) p.pids.add(Integer.parseInt(rest.substring(4).trim()));
            else if (rest.startsWith("cpuacct.stat:user ") || rest.startsWith("cpuacct.stat:system "))
                p.ticks += Long.parseLong(rest.substring(rest.indexOf(' ') + 1).trim());
        } catch (NumberFormatException ignored) { }
    }

    /** AMS {@code lastPss=17MB} / {@code 5.5MB} / {@code 980KB} / {@code 1.2GB} to bytes, or -1. */
    static long pssBytes(String line) {
        int i = line.indexOf("lastPss=");
        if (i < 0) return -1;
        int j = i + 8, k = j;
        while (k < line.length() && (Character.isDigit(line.charAt(k)) || line.charAt(k) == '.')) k++;
        if (k == j) return -1;
        double v;
        try { v = Double.parseDouble(line.substring(j, k)); } catch (NumberFormatException e) { return -1; }
        String unit = line.startsWith("GB", k) ? "GB" : line.startsWith("MB", k) ? "MB" : line.startsWith("KB", k) ? "KB" : "";
        double mul = unit.equals("GB") ? 1L << 30 : unit.equals("MB") ? 1L << 20 : unit.equals("KB") ? 1024 : 1;
        return (long) (v * mul);
    }

    /**
     * Parse tasks_ds.txt: ProcessRecord lines for pid-to-pkg and meminfo lines for pid-to-PSS.
     * ProcessRecord format: {@code *APP* UID N ProcessRecord{hex pid:pkg/user}}
     * Meminfo format: {@code    NN,NNNK: pkg.name (pid N)}
     */
    public static Names parseDs(String text) {
        Names names = new Names();
        if (text == null) return names;
        int lastPid = -1;
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.contains("lastPss=")) {   // detail line under the ProcessRecord it belongs to
                long pss = pssBytes(line);
                if (lastPid > 0 && pss >= 0) names.pidPss.put(lastPid, pss);
                continue;
            }
            // ProcessRecord line
            if (line.contains("ProcessRecord{")) {
                int brace = line.indexOf("ProcessRecord{");
                if (brace < 0) continue;
                String inner = line.substring(brace + 14);
                int end = inner.indexOf('}');
                if (end >= 0) inner = inner.substring(0, end);
                String[] parts = inner.trim().split("\\s+");
                if (parts.length < 2) continue;
                String pidProc = parts[1];   // "21610:com.catfish.unstable/u11a155"
                int c1 = pidProc.indexOf(':');
                int sl = pidProc.indexOf('/');
                if (c1 < 0 || sl <= c1) continue;
                try {
                    int pid = Integer.parseInt(pidProc.substring(0, c1));
                    lastPid = pid;
                    String proc = pidProc.substring(c1 + 1, sl);  // "com.pkg" or "com.pkg:push"
                    int c2 = proc.indexOf(':');
                    String pkg = c2 > 0 ? proc.substring(0, c2) : proc;
                    if (PKG.matcher(pkg).matches()) names.pidPkg.put(pid, pkg);
                } catch (NumberFormatException ignored) {}
                continue;
            }
            // meminfo PSS line: "   509,488K: com.foo (pid 5934)"
            if (line.contains("K:") && line.contains("(pid ")) {
                try {
                    int kIdx = line.indexOf("K:");
                    String kStr = line.substring(0, kIdx).trim().replace(",", "");
                    long pss = Long.parseLong(kStr) * 1024L;
                    int pidStart = line.indexOf("(pid ") + 5;
                    int pidEnd   = line.indexOf(")", pidStart);
                    if (pidEnd <= pidStart) continue;
                    int pid = Integer.parseInt(line.substring(pidStart, pidEnd).trim());
                    names.pidPss.put(pid, pss);
                } catch (RuntimeException ignored) {}
            }
        }
        return names;
    }

    /**
     * Fill in {@link Proc#pkg} for each Proc in s by looking up its pids in names.
     * Call on the UI thread before build() or running(). Safe to call multiple times.
     */
    public static void enrich(Sample s, Names names) {
        if (s == null || names == null) return;
        for (Proc p : s.procs) {
            for (int pid : p.pids) {
                String pkg = names.pidPkg.get(pid);
                if (pkg != null) { p.pkg = pkg; break; }
            }
        }
    }

    // ---- CPU delta ----------------------------------------------------------------------

    /**
     * uid to CPU % (same scale as the former per-pid cpuPcts: uid tick delta / total tick delta x 100,
     * so values add up to the CPU total shown in the header). Key is uid. Empty when there is no
     * previous sample; uids new since the previous sample read 0.
     */
    public static Map<Integer, Float> cpuPcts(Sample prev, Sample cur) {
        Map<Integer, Float> out = new HashMap<>();
        if (prev == null || cur == null) return out;
        long dt = cur.totalTicks - prev.totalTicks;
        if (dt <= 0) return out;
        Map<Integer, Long> before = new HashMap<>();
        for (Proc p : prev.procs) before.put(p.uid, p.ticks);
        for (Proc p : cur.procs) {
            Long b = before.get(p.uid);
            long d = b == null || p.ticks < b ? 0 : p.ticks - b;
            out.put(p.uid, 100f * d / dt);
        }
        return out;
    }

    // ---- App metadata -------------------------------------------------------------------

    /** What PackageManager says about a package; null from the lookup = unknown (treated as system). */
    public static final class AppInfo {
        public final String label;
        public final boolean system;
        public final long apkBytes;
        public AppInfo(String label, boolean system, long apkBytes) {
            this.label = label; this.system = system; this.apkBytes = apkBytes;
        }
    }

    public interface Apps { AppInfo info(String pkg); }

    // ---- Table rows ---------------------------------------------------------------------

    public static final class Row {
        public String pkg, label, detail;
        public int user = -1;             // -1 on a group row
        public boolean system, self, group, child;
        public int count = 1;             // users in a group
        public float cpu;
        public long mem;
        public long storage = -1;         // -1 = not shown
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
            case USER0:  return user == 0;
            case USER11: return user == 11;
            case SYSTEM: return system;
            default:     return true;
        }
    }

    /**
     * Build the display table from cur + per-uid cpu percents + names (pkg and PSS from dumpsys) +
     * app metadata + du sizes. Procs with null pkg (not yet enriched, or uid unknown to dumpsys) are
     * skipped. Keep the existing Filter/visible/heat behaviour.
     */
    public static Table build(Sample cur, Map<Integer, Float> pcts, Names names, Apps apps,
                              Map<String, Long> du, Filter filter, String selfPkg) {
        return build(cur, pcts, names, apps, du, filter, selfPkg, DEFAULT_ORDER);
    }

    /** Busiest first: CPU, then memory, then name. */
    static final java.util.Comparator<Row> DEFAULT_ORDER = (a, b) -> a.cpu != b.cpu ? Float.compare(b.cpu, a.cpu)
            : a.mem != b.mem ? Long.compare(b.mem, a.mem) : a.label.compareToIgnoreCase(b.label);

    /** Column a header can sort by. */
    public enum SortBy { NAME, CPU, MEMORY, STORAGE }

    /** One header's order: names A to Z, the numbers biggest first (rows without a value last). Ties by name. */
    public static java.util.Comparator<Row> byColumn(SortBy by) {
        java.util.Comparator<Row> name = (a, b) -> a.label.compareToIgnoreCase(b.label);
        switch (by) {
            case CPU:     return (a, b) -> a.cpu != b.cpu ? Float.compare(b.cpu, a.cpu) : name.compare(a, b);
            case MEMORY:  return (a, b) -> a.mem != b.mem ? Long.compare(b.mem, a.mem) : name.compare(a, b);
            case STORAGE: return (a, b) -> a.storage != b.storage ? Long.compare(b.storage, a.storage) : name.compare(a, b);
            default:      return name;
        }
    }

    /** Keeps rows where they are: by the frozen rank of the package; a package without a rank goes last, by name. */
    public static java.util.Comparator<Row> byRank(Map<String, Integer> rank) {
        return (a, b) -> {
            int ra = rank.getOrDefault(a.pkg, Integer.MAX_VALUE), rb = rank.getOrDefault(b.pkg, Integer.MAX_VALUE);
            return ra != rb ? Integer.compare(ra, rb) : a.label.compareToIgnoreCase(b.label);
        };
    }

    /** New ranks from a table already sorted the way the owner asked; packages not in it keep their old order after it. */
    public static Map<String, Integer> rerank(Map<String, Integer> old, Table t) {
        Map<String, Integer> m = new HashMap<>();
        int i = 0;
        for (Row r : t.apps) m.put(r.pkg, i++);
        for (Row r : t.system) m.put(r.pkg, i++);
        List<Map.Entry<String, Integer>> rest = new ArrayList<>();
        for (Map.Entry<String, Integer> e : old.entrySet()) if (!m.containsKey(e.getKey())) rest.add(e);
        Collections.sort(rest, (x, y) -> Integer.compare(x.getValue(), y.getValue()));
        for (Map.Entry<String, Integer> e : rest) m.put(e.getKey(), i++);
        return m;
    }

    /** Gives a rank to every package of the table that has none yet, at the end, so a new app never moves the others. */
    public static void extendRank(Map<String, Integer> rank, Table t) {
        int next = rank.size();
        for (Row r : t.apps) if (!rank.containsKey(r.pkg)) rank.put(r.pkg, next++);
        for (Row r : t.system) if (!rank.containsKey(r.pkg)) rank.put(r.pkg, next++);
    }

    public static Table build(Sample cur, Map<Integer, Float> pcts, Names names, Apps apps,
                              Map<String, Long> du, Filter filter, String selfPkg, java.util.Comparator<Row> order) {
        Table table = new Table();
        if (cur == null) return table;
        table.cpuKnown = pcts != null && !pcts.isEmpty();
        Map<String, TreeMap<Integer, List<Proc>>> byPkg = new TreeMap<>();
        Map<String, AppInfo> infos = new HashMap<>();
        for (Proc p : cur.procs) {
            if (p.pkg == null) continue;
            AppInfo info = infos.computeIfAbsent(p.pkg, k -> apps == null ? null : apps.info(k));
            boolean system = info == null || info.system;
            if (!visible(filter, p.user, system)) continue;
            byPkg.computeIfAbsent(p.pkg, k -> new TreeMap<>())
                 .computeIfAbsent(p.user, k -> new ArrayList<>()).add(p);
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
                for (Proc p : u.getValue()) {
                    Float pct = pcts == null ? null : pcts.get(p.uid);
                    r.cpu += pct == null ? 0 : pct;
                    if (names != null) {
                        for (int pid : p.pids) {
                            Long ps = names.pidPss.get(pid);
                            if (ps != null) r.mem += ps;
                        }
                    }
                }
                r.detail = pkg;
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
                    c.storage = -1;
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

    /** True when any proc of {@code pkg} still runs under {@code user} (requires enrich to have set pkg). */
    public static boolean running(Sample s, String pkg, int user) {
        if (s == null) return false;
        for (Proc p : s.procs) if (p.user == user && pkg.equals(p.pkg)) return true;
        return false;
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
            try { out.put(parts[0] + "/" + parts[1], Long.parseLong(f[0]) * 1024); }
            catch (NumberFormatException ignored) {}
        }
        return out;
    }

    /** Accent alpha for a heat-shaded cell: 0 for nothing, MAX_ALPHA at {@code full} and above. */
    public static float heatAlpha(float value, float full) {
        if (!(value > 0) || full <= 0) return 0f;
        return Math.min(MAX_ALPHA, MAX_ALPHA * value / full);
    }

    /**
     * Muted line under a Tasks name (v4, no Status column): "User 11", "Users 0 + 11", "System · user 0",
     * "System · users 0 + 11", and " · this app" for Dev Tool's own row.
     */
    public static String userLine(Row r) {
        List<Integer> users = new ArrayList<>();
        if (r.group) { for (Row c : r.children) if (!users.contains(c.user)) users.add(c.user); }
        else users.add(r.user);
        Collections.sort(users);
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < users.size(); i++) ids.append(i == 0 ? "" : " + ").append(users.get(i));
        boolean many = users.size() > 1;
        String text = r.system ? "System \u00b7 " + (many ? "users " : "user ") + ids : (many ? "Users " : "User ") + ids;
        return r.self ? text + " \u00b7 this app" : text;
    }

    /** Soft heat step for a value cell, 0 (no pill) to 3: the v4 table shades with light pills, not solid columns. */
    public static int heatStep(float value, float full) {
        if (!(value > 0) || full <= 0) return 0;
        float f = value / full;
        return f < 0.05f ? 0 : f < 0.2f ? 1 : f < 0.5f ? 2 : 3;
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
