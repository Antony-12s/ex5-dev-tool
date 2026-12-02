package com.ex5.devtool;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure logic for the System page. A normal app cannot read /proc/stat, cpufreq, the Mali GPU nodes or thermal zones,
 * so ONE long-running root script (started through GMW while the page is visible) writes a report every second and
 * exits by itself once the app stops touching the heartbeat file. This class builds that script, parses the report
 * and does the per-core delta math. No Android APIs.
 */
public final class SysStats {
    public static final String REPORT = "sys.txt";
    public static final String HEARTBEAT = "sys.hb";
    /** Samples kept per graph series (1 s apart = 60 s). */
    public static final int HISTORY = 60;
    public static final long LOW_FREE_BYTES = 2L << 30;

    private static final Pattern SAFE_DIR = Pattern.compile("/[A-Za-z0-9_./-]+");
    private static final Pattern GPU_INFO = Pattern.compile("^(\\S+)\\s+(\\d+)\\s+cores?\\b.*");

    private SysStats() {}

    /** Script text for an already-checked directory (package-private so the mock check can use a placeholder). */
    static String script(String dir) {
        return "D=" + dir + ";G=/sys/devices/platform/e5000000.gpu;"
                + "(while [ $(($(date +%s)-$(cat $D/" + HEARTBEAT + " 2>/dev/null||echo 0))) -le 5 ];do "
                + "{ grep '^cpu' /proc/stat;"
                + "for c in /sys/devices/system/cpu/cpu[0-9]*;do echo \"F ${c##*cpu} $(cat $c/cpufreq/scaling_cur_freq) $(cat $c/cpufreq/cpuinfo_max_freq)\";done;"
                + "cat $G/utilisation $G/gpuinfo;echo \"GM $(cat /sys/class/devfreq/e5000000.gpu/max_freq)\";"
                + "for z in /sys/class/thermal/thermal_zone*;do echo \"T $(cat $z/type) $(cat $z/temp)\";done;"
                + "} >$D/.sys.tmp 2>/dev/null;chmod 666 $D/.sys.tmp;mv $D/.sys.tmp $D/" + REPORT + ";sleep 1;done"
                + ") </dev/null >/dev/null 2>&1 &";
    }

    /** Root command for GMW, or null when the directory is not a plain absolute path. Read-only apart from the report. */
    public static String command(String dir) {
        if (dir == null || !SAFE_DIR.matcher(dir).matches() || dir.contains("..")) return null;
        String s = script(dir);
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES ? s : null;
    }

    /** One parsed report. Missing values stay null / empty; never invented. */
    public static final class Report {
        public long[] cpuTotal;                              // {total, idle} jiffies, aggregate line
        public final Map<Integer, long[]> cores = new TreeMap<>();   // core -> {total, idle}
        public final Map<Integer, long[]> freqKhz = new TreeMap<>(); // core -> {cur, max}, 0 = unreadable
        public Integer gpuUtil, gpuCompute;
        public Long gpuFreqHz, gpuMaxHz;
        public String gpuName;
        public Integer gpuCores;
        public final Map<String, Integer> tempsMilliC = new LinkedHashMap<>();

        /** Core ids seen in /proc/stat or sysfs, ascending. */
        public int[] coreIds() {
            java.util.TreeSet<Integer> ids = new java.util.TreeSet<>(cores.keySet());
            ids.addAll(freqKhz.keySet());
            int[] out = new int[ids.size()];
            int i = 0;
            for (int id : ids) out[i++] = id;
            return out;
        }

        /** Temperature in C for the first zone name present, else null. */
        public Float tempC(String... names) {
            for (String n : names) {
                Integer t = tempsMilliC.get(n);
                if (t != null) return t / 1000f;
            }
            return null;
        }
    }

    public static Report parse(String text) {
        if (text == null) return null;
        Report r = new Report();
        boolean any = false;
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("cpu")) {
                String[] f = t.split("\\s+");
                if (f.length < 5) continue;
                long[] ti = cpuTimes(f);
                if (ti == null) continue;
                if (f[0].equals("cpu")) r.cpuTotal = ti;
                else {
                    Integer id = intOrNull(f[0].substring(3));
                    if (id != null) r.cores.put(id, ti);
                }
                any = true;
            } else if (line.startsWith("F ")) {
                String[] f = line.split(" ", -1);
                Integer id = f.length > 1 ? intOrNull(f[1]) : null;
                if (id == null) continue;
                long cur = f.length > 2 ? longOr0(f[2]) : 0, max = f.length > 3 ? longOr0(f[3]) : 0;
                r.freqKhz.put(id, new long[] {cur, max});
                any = true;
            } else if (line.startsWith("GM ")) {
                long v = longOr0(line.substring(3).trim());
                if (v > 0) r.gpuMaxHz = v;
            } else if (line.startsWith("T ")) {
                String[] f = line.split(" ", -1);
                if (f.length >= 3 && !f[1].isEmpty()) {
                    Integer v = intOrNull(f[f.length - 1]);
                    if (v != null) r.tempsMilliC.put(f[1], v);
                }
            } else if (t.contains(":")) {
                String key = t.substring(0, t.indexOf(':')).trim().toLowerCase(Locale.ROOT);
                String val = t.substring(t.indexOf(':') + 1).trim();
                if (key.equals("gpu utilisation") || key.equals("gpu utilization")) r.gpuUtil = intOrNull(val);
                else if (key.equals("compute utilisation") || key.equals("compute utilization")) r.gpuCompute = intOrNull(val);
                else if (key.startsWith("current freq")) { long v = longOr0(val); if (v > 0) r.gpuFreqHz = v; }
                any |= key.contains("utili");
            } else {
                Matcher m = GPU_INFO.matcher(t);
                if (m.matches()) {
                    r.gpuName = m.group(1);
                    r.gpuCores = intOrNull(m.group(2));
                }
            }
        }
        return any ? r : null;
    }

    /** {total, idle}: total = user..steal (guest is already inside user), idle = idle + iowait. */
    static long[] cpuTimes(String[] f) {
        long total = 0;
        long[] v = new long[8];
        for (int i = 0; i < 8; i++) {
            if (i + 1 < f.length) {
                try { v[i] = Long.parseLong(f[i + 1]); } catch (NumberFormatException e) { return null; }
            }
            total += v[i];
        }
        return new long[] {total, v[3] + v[4]};
    }

    /** Busy % between two {total, idle} samples, or NaN when it cannot be computed (no previous, reset, offline). */
    public static float busyPct(long[] prev, long[] cur) {
        if (prev == null || cur == null) return Float.NaN;
        long dt = cur[0] - prev[0], di = cur[1] - prev[1];
        if (dt <= 0 || di < 0 || di > dt) return Float.NaN;
        return 100f * (dt - di) / dt;
    }

    /** Per-core busy % for every core id in {@code cur} (NaN where no delta exists). */
    public static Map<Integer, Float> corePcts(Report prev, Report cur) {
        Map<Integer, Float> out = new TreeMap<>();
        if (cur == null) return out;
        for (int id : cur.coreIds()) out.put(id, busyPct(prev == null ? null : prev.cores.get(id), cur.cores.get(id)));
        return out;
    }

    /** "Cores 0-3 up to 2.1 GHz · cores 4-5 up to 1.6 GHz" from the max freqs read; "" when none were readable. */
    public static String coreCaption(Report r) {
        if (r == null) return "";
        StringBuilder sb = new StringBuilder();
        int start = -1, prevId = -1;
        long groupMax = 0;
        for (Map.Entry<Integer, long[]> e : r.freqKhz.entrySet()) {
            long max = e.getValue()[1];
            int id = e.getKey();
            if (start >= 0 && (max != groupMax || id != prevId + 1)) {
                appendGroup(sb, start, prevId, groupMax);
                start = -1;
            }
            if (start < 0) { start = id; groupMax = max; }
            prevId = id;
        }
        if (start >= 0) appendGroup(sb, start, prevId, groupMax);
        return sb.length() == 0 ? "" : Character.toUpperCase(sb.charAt(0)) + sb.substring(1);
    }

    private static void appendGroup(StringBuilder sb, int a, int b, long maxKhz) {
        if (maxKhz <= 0) return;
        if (sb.length() > 0) sb.append(" · ");
        sb.append(a == b ? "core " + a : "cores " + a + "-" + b).append(" up to ").append(ghz(maxKhz));
    }

    public static String ghz(long khz) { return khz <= 0 ? "n/a" : String.format(Locale.US, "%.1f GHz", khz / 1_000_000.0); }

    public static String mhz(long hz) { return hz <= 0 ? "n/a" : String.format(Locale.US, "%d MHz", Math.round(hz / 1_000_000.0)); }

    public static String pct(float v) { return Float.isNaN(v) ? "n/a" : String.format(Locale.US, "%.0f %%", v); }

    /** Bytes per second as "1.2 MB/s", "180 KB/s", "0 B/s". */
    public static String rate(double bytesPerSec) {
        if (Double.isNaN(bytesPerSec) || bytesPerSec < 0) return "n/a";
        if (bytesPerSec < 1024) return String.format(Locale.US, "%.0f B/s", bytesPerSec);
        if (bytesPerSec < 1024 * 1024) return String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024);
        return String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024 * 1024));
    }

    /** Graph top for a rate series: the next of 64 KB, 256 KB, 1 MB, 4 MB, 16 MB, 64 MB/s above its peak. */
    public static double rateScale(float[] a, float[] b) {
        double peak = 0;
        for (float[] s : new float[][] {a, b}) if (s != null) for (float v : s) if (!Float.isNaN(v)) peak = Math.max(peak, v);
        double scale = 64 * 1024;
        while (scale < peak && scale < (1L << 36)) scale *= 4;
        return scale;
    }

    /** Red warning when less than 2 GB free or more than 90 % used. */
    public static boolean lowStorage(long freeBytes, long totalBytes) {
        if (totalBytes <= 0) return false;
        return freeBytes < LOW_FREE_BYTES || (totalBytes - freeBytes) * 10 > totalBytes * 9;
    }

    /** Fixed-size history of one series, NaN = no value (drawn as a gap, never a fake line). */
    public static final class Ring {
        private final float[] values = new float[HISTORY];
        private int next;

        public Ring() { Arrays.fill(values, Float.NaN); }

        public synchronized void add(float v) {
            values[next] = v;
            next = (next + 1) % HISTORY;
        }

        /** Oldest first. */
        public synchronized float[] snapshot() {
            float[] out = new float[HISTORY];
            for (int i = 0; i < HISTORY; i++) out[i] = values[(next + i) % HISTORY];
            return out;
        }

        public synchronized float last() { return values[(next + HISTORY - 1) % HISTORY]; }
    }

    private static Integer intOrNull(String s) {
        try { return Integer.parseInt(s.trim()); } catch (RuntimeException e) { return null; }
    }

    private static long longOr0(String s) {
        try { return Long.parseLong(s.trim()); } catch (RuntimeException e) { return 0; }
    }
}
