package com.ex5.devtool;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure logic for the "who is talking to adbd" log. Root (through GMW) writes a small report file; this class
 * builds that command, parses the report and decides which History lines are worth writing.
 * It sees which process connects to adbd and how many connections, never the content of the commands.
 */
public final class AdbMonitor {
    /** Total connections to adbd at or above which the line is tagged heavy. */
    public static final int HEAVY_CONNECTIONS = 10;
    /** Minimum gap between two connection-summary lines. */
    public static final long SUMMARY_GAP_MS = 60_000;

    private static final Pattern PKG = Pattern.compile("(?:com|org|net|io)\\.[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+");

    public static final class Conn {
        public final String name;
        public final int count;
        Conn(String name, int count) { this.name = name; this.count = count; }
    }

    public static final class Sample {
        public final int adbdPid;
        public final List<Conn> conns;
        Sample(int adbdPid, List<Conn> conns) { this.adbdPid = adbdPid; this.conns = conns; }
        public int total() { int t = 0; for (Conn c : conns) t += c.count; return t; }
    }

    /** What the previous sample looked like, so the next one only logs changes. */
    public static final class State {
        public int adbdPid;
        public String signature = "";
        public long lastSummaryMs;
    }

    private AdbMonitor() {}

    /** Root command (under 1000 bytes) that writes the report to {@code resultPath}. */
    public static String command(String resultPath) {
        if (resultPath == null || !resultPath.matches("[A-Za-z0-9_./-]+")) return null;
        return "R=" + resultPath + "; { echo A=$(pidof adbd); "
                + "for p in $(netstat -tnp 2>/dev/null | awk '$5 ~ /:5566$/ && $6==\"ESTABLISHED\" && $7!=\"-\" {split($7,a,\"/\"); print a[1]}' | sort | uniq -c | awk '{print $2\":\"$1}'); do "
                + "echo C=${p#*:} $(tr '\\0' ' ' < /proc/${p%%:*}/cmdline | cut -c1-120); done; } > $R 2>&1; chmod 666 $R";
    }

    /** Null when the text is not a report. */
    public static Sample parse(String text) {
        if (text == null) return null;
        int pid = -1;
        TreeMap<String, Integer> byName = new TreeMap<>();
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.startsWith("A=")) {
                String v = line.substring(2).trim();
                pid = v.isEmpty() ? 0 : parseInt(v.split("\\s+")[0]);
            } else if (line.startsWith("C=")) {
                String[] parts = line.substring(2).trim().split("\\s+", 2);
                int count = parseInt(parts[0]);
                if (count <= 0) continue;
                byName.merge(nameOf(parts.length > 1 ? parts[1] : ""), count, Integer::sum);
            }
        }
        if (pid < 0) return null;
        List<Conn> conns = new ArrayList<>();
        for (java.util.Map.Entry<String, Integer> e : byName.entrySet()) conns.add(new Conn(e.getKey(), e.getValue()));
        return new Sample(pid, conns);
    }

    static String nameOf(String cmdline) {
        Matcher m = PKG.matcher(cmdline);
        if (m.find()) return m.group();
        String first = cmdline.trim().split("\\s+")[0];
        if (first.isEmpty()) return "?";
        return first.substring(first.lastIndexOf('/') + 1);
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    /** History lines for this sample (English; the caller may translate), and updates {@code state}. */
    public static List<String> events(State state, Sample sample, long nowMs) {
        List<String> out = new ArrayList<>();
        if (sample == null) return out;
        if (state.adbdPid > 0 && sample.adbdPid != state.adbdPid) {
            out.add(sample.adbdPid > 0 ? "RESTART adbd pid " + state.adbdPid + " -> " + sample.adbdPid : "GONE adbd stopped (was pid " + state.adbdPid + ")");
        }
        if (sample.adbdPid > 0 || state.adbdPid > 0) state.adbdPid = sample.adbdPid;
        int total = sample.total();
        boolean heavy = total >= HEAVY_CONNECTIONS;
        StringBuilder names = new StringBuilder();
        for (Conn c : sample.conns) names.append(names.length() == 0 ? "" : ",").append(c.name);
        String signature = names + (heavy ? "!" : "");
        if (total > 0 && !signature.equals(state.signature) && nowMs - state.lastSummaryMs >= SUMMARY_GAP_MS) {
            StringBuilder line = new StringBuilder("adbd clients: ");
            for (int i = 0; i < sample.conns.size(); i++) {
                Conn c = sample.conns.get(i);
                line.append(i == 0 ? "" : ", ").append(c.name).append(" x").append(c.count);
            }
            if (heavy) line.append(" (heavy)");
            out.add(line.toString());
            state.lastSummaryMs = nowMs;
            state.signature = signature;
        } else if (total == 0) {
            state.signature = "";
        }
        return out;
    }
}
