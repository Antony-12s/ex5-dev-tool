package com.ex5.devtool;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Log page logic, Android-free: parses `logcat -v threadtime` lines, filters them, masks private data before a save,
 * builds the root scripts GMW runs, and tails the files those scripts write.
 */
public final class Logcat {
    public static final String DIR = "logs";
    public static final String LIVE = "live.txt", REC = "rec.txt", REC_PID = ".rpid", LIVE_PID = ".lpid", LIVE_ALIVE = ".lalive";
    public static final String HEARTBEAT = "log.hb";
    /** Recording: 4 files of 50 MB (current + 3 rotated), so at most 200 MB on the car. */
    public static final int REC_FILE_KB = 51200, REC_ROTATED = 3;
    public static final long REC_CAP_BYTES = (long) REC_FILE_KB * 1024 * (REC_ROTATED + 1);
    public static final String LEVELS = "VDIWE";

    private static final Pattern SAFE_DIR = Pattern.compile("/[A-Za-z0-9_./-]+");
    // 12-03 10:42:07.118  1203  1250 I ActivityManager: Start proc ...
    private static final Pattern LINE = Pattern.compile(
            "^(\\d\\d-\\d\\d) (\\d\\d:\\d\\d:\\d\\d\\.\\d{3})\\s+(\\d+)\\s+(\\d+) ([VDIWEFS]) (.*?)\\s*: ?(.*)$");

    private Logcat() {}

    // ---- Lines ----------------------------------------------------------------------------

    /** One logcat line. Lines that are not in threadtime form (separators, wrapped text) keep level '?' and no tag. */
    public static final class Line {
        public final String raw, time, tag, msg;
        public final int pid;
        public final char level;
        /** Index in raw where the tag starts; 0 when the line has no header. */
        public final int headerEnd;

        Line(String raw, String time, int pid, char level, String tag, String msg, int headerEnd) {
            this.raw = raw; this.time = time; this.pid = pid; this.level = level; this.tag = tag; this.msg = msg;
            this.headerEnd = headerEnd;
        }

        /** The chip a line belongs to: F (fatal) counts as E. */
        public char chip() { return level == 'F' ? 'E' : level; }
    }

    public static Line parse(String raw) {
        String s = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
        Matcher m = LINE.matcher(s);
        if (!m.matches()) return new Line(s, "", 0, '?', "", s, 0);
        int pid;
        try { pid = Integer.parseInt(m.group(3)); } catch (NumberFormatException e) { pid = 0; }
        return new Line(s, m.group(2), pid, m.group(5).charAt(0), m.group(6), m.group(7), m.start(6));
    }

    // ---- Filter ---------------------------------------------------------------------------

    /** What the page shows: level chips, ticked tags (none ticked = every tag), and a search over tag, text and PID. */
    public static final class Filter {
        public final boolean[] levels = {false, true, true, true, true};   // V off by default, like the mock
        public final java.util.Set<String> tags = new java.util.HashSet<>();
        public String query = "";

        public boolean levelOn(char chip) {
            int i = LEVELS.indexOf(chip);
            return i < 0 || levels[i];
        }

        public boolean matches(Line l) {
            if (l.level == '?') {   // no header: only the search applies, and a tag pick hides it
                if (!tags.isEmpty()) return false;
                return query.isEmpty() || l.raw.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
            }
            if (!levelOn(l.chip())) return false;
            if (!tags.isEmpty() && !tags.contains(l.tag)) return false;
            if (query.isEmpty()) return true;
            String q = query.toLowerCase(Locale.ROOT).trim();
            if (q.isEmpty()) return true;
            return l.tag.toLowerCase(Locale.ROOT).contains(q) || l.msg.toLowerCase(Locale.ROOT).contains(q)
                    || String.valueOf(l.pid).equals(q);
        }
    }

    public static List<Line> filter(Collection<Line> lines, Filter f) {
        List<Line> out = new ArrayList<>();
        for (Line l : lines) if (f.matches(l)) out.add(l);
        return out;
    }

    /** Tag and line count, most lines first, then by name. Lines without a header are not counted. */
    public static List<Map.Entry<String, Integer>> tagCounts(Collection<Line> lines) {
        Map<String, Integer> m = new HashMap<>();
        for (Line l : lines) if (l.level != '?' && !l.tag.isEmpty()) m.merge(l.tag, 1, Integer::sum);
        List<Map.Entry<String, Integer>> out = new ArrayList<>(m.entrySet());
        out.sort((a, b) -> !a.getValue().equals(b.getValue()) ? b.getValue() - a.getValue()
                : a.getKey().compareToIgnoreCase(b.getKey()));
        return out;
    }

    // ---- Words for the v4 page (design/ui/v4/log.html) ---------------------------------------

    /** Full level names, same order as {@link #LEVELS}. */
    public static final String[] LEVEL_NAMES = {"Verbose", "Debug", "Info", "Warning", "Error"};

    /**
     * What the Filter button says: the levels ("All levels", "Debug to Error", "Error only", "Debug, Error",
     * "No levels"), then the tags ("all tags", the one tag, "3 tags").
     */
    public static String filterSummary(Filter f) {
        int first = -1, last = -1, on = 0;
        for (int i = 0; i < f.levels.length; i++) if (f.levels[i]) { if (first < 0) first = i; last = i; on++; }
        String levels;
        if (on == 0) levels = "No levels";
        else if (on == f.levels.length) levels = "All levels";
        else if (on == 1) levels = LEVEL_NAMES[first] + " only";
        else if (last - first + 1 == on) levels = LEVEL_NAMES[first] + " to " + LEVEL_NAMES[last];
        else {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < f.levels.length; i++) if (f.levels[i]) { if (b.length() > 0) b.append(", "); b.append(LEVEL_NAMES[i]); }
            levels = b.toString();
        }
        int n = f.tags.size();
        String tags;
        if (n == 0) tags = "all tags";
        else if (n == 1) {
            String t = f.tags.iterator().next();
            tags = t.length() <= 18 ? t : "1 tag";
        } else tags = n + " tags";
        return levels + " \u00b7 " + tags;
    }

    /**
     * Header sentence: "Live · 4,084 lines · recording off", "Live · 1,516 of 4,084 lines" when filtered, "Paused · ...",
     * "Live from the recording · ..." while the background recording feeds the view.
     */
    public static String headline(boolean paused, boolean recOn, int shown, int total) {
        String state = paused ? "Paused" : recOn ? "Live from the recording" : "Live";
        String lines = shown == total ? String.format(java.util.Locale.US, "%,d %s", total, total == 1 ? "line" : "lines")
                : String.format(java.util.Locale.US, "%,d of %,d lines", shown, total);
        return state + " \u00b7 " + lines + (recOn || shown != total ? "" : " \u00b7 recording off");
    }

    /** The gutter time of a line: seconds only ("22:23:31" from "22:23:31.946"); "" for lines without a header. */
    public static String gutterTime(Line l) {
        if (l == null || l.time.isEmpty()) return "";
        int dot = l.time.indexOf('.');
        return dot > 0 ? l.time.substring(0, dot) : l.time;
    }

    // ---- Masking --------------------------------------------------------------------------

    private static final Pattern GPS_PAIR = Pattern.compile("-?\\d{1,3}\\.\\d{4,}\\s*,\\s*-?\\d{1,3}\\.\\d{4,}");
    private static final Pattern GPS_KEY = Pattern.compile("(?i)\\b(lat(?:itude)?|lon(?:gitude)?|lng)(\\s*[=:]\\s*)-?\\d+\\.\\d+");
    private static final Pattern SSID = Pattern.compile("(?i)(\"ssid\"\\s*:\\s*|\\bSSID\\s*[=:]\\s*)(\"[^\"]*\"|[^\\s,;}\\]]+)");
    private static final Pattern MAC = Pattern.compile("(?i)(?<![0-9a-f:])(?:[0-9a-f]{2}[-:]){5}[0-9a-f]{2}(?![0-9a-f:])");
    private static final Pattern IPV6_FULL = Pattern.compile("(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?![0-9a-f:])");
    private static final Pattern IPV6_SHORT = Pattern.compile(
            "(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){1,6}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,5})?(?![0-9a-f:])");
    private static final Pattern IPV4 = Pattern.compile(
            "(?<![\\d.])(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}(?![\\d.])");
    private static final Pattern VIN = Pattern.compile("(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])");

    /** Replaces VIN, GPS positions, Wi-Fi names and IP/MAC addresses in free text. Known shapes only. */
    public static String maskText(String s) {
        s = GPS_PAIR.matcher(s).replaceAll("[GPS]");
        s = GPS_KEY.matcher(s).replaceAll("$1$2[GPS]");
        s = SSID.matcher(s).replaceAll("$1[WIFI]");
        s = MAC.matcher(s).replaceAll("[MAC]");
        s = IPV6_FULL.matcher(s).replaceAll("[IP]");
        s = IPV6_SHORT.matcher(s).replaceAll("[IP]");
        s = IPV4.matcher(s).replaceAll("[IP]");
        Matcher v = VIN.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (v.find()) {   // a VIN has letters and digits; a 17-digit number or word is left alone
            String w = v.group();
            boolean letter = false, digit = false;
            for (int i = 0; i < w.length(); i++) {
                if (Character.isDigit(w.charAt(i))) digit = true; else letter = true;
            }
            v.appendReplacement(sb, letter && digit ? "[VIN]" : w);
        }
        v.appendTail(sb);
        return sb.toString();
    }

    /** Masks one raw line but keeps its header (date, time, PID, level) as written. */
    public static String maskLine(String raw) {
        Line l = parse(raw);
        return l.headerEnd > 0 ? l.raw.substring(0, l.headerEnd) + maskText(l.raw.substring(l.headerEnd)) : maskText(l.raw);
    }

    // ---- Root scripts (sent through GMW, each under the 1000-byte limit) -------------------

    static boolean safeDir(String dir) {
        return dir != null && SAFE_DIR.matcher(dir).matches() && !dir.contains("..");
    }

    private static String fit(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES ? s : null;
    }

    /**
     * Live view while the page is open: logcat (last 500 lines, then new ones) into a 2 x 512 KB file pair. Exits
     * within ~5 s of the last heartbeat, or when a newer run took over. chmod keeps the root-written file readable;
     * the alive file is touched every second so the app can tell a running script from a quiet log.
     */
    public static String liveCommand(String dir) {
        if (!safeDir(dir)) return null;
        String L = dir + "/" + DIR;
        return fit("L=" + L + ";(logcat -v threadtime -T 500 -f $L/" + LIVE + " -r 512 -n 1 & P=$!;echo $P>$L/" + LIVE_PID + ";"
                + "while [ $(($(date +%s)-$(cat " + dir + "/" + HEARTBEAT + " 2>/dev/null||echo 0))) -le 5 ]&&[ \"$(cat $L/" + LIVE_PID + ")\" = $P ];do "
                + "chmod 666 $L/" + LIVE + "* 2>/dev/null;touch $L/" + LIVE_ALIVE + ";sleep 1;done;kill $P) </dev/null >/dev/null 2>&1 &");
    }

    /** Background recording: the whole buffer, then new lines, into 4 rotating 50 MB files; runs until the pid file goes. */
    public static String recordCommand(String dir) {
        if (!safeDir(dir)) return null;
        String L = dir + "/" + DIR;
        return fit("L=" + L + ";(logcat -v threadtime -f $L/" + REC + " -r " + REC_FILE_KB + " -n " + REC_ROTATED + " & P=$!;"
                + "echo $P>$L/" + REC_PID + ";chmod 666 $L/" + REC_PID + ";"
                + "while kill -0 $P 2>/dev/null&&[ -f $L/" + REC_PID + " ];do chmod 666 $L/" + REC + "* 2>/dev/null;sleep 2;done;"
                + "kill $P 2>/dev/null) </dev/null >/dev/null 2>&1 &");
    }

    /** Stops the recording: its loop sees the pid file gone and ends logcat within ~2 s. Recorded files stay. */
    public static String stopCommand(String dir) {
        if (!safeDir(dir)) return null;
        return fit("rm -f " + dir + "/" + DIR + "/" + REC_PID);
    }

    /** Recorded files oldest first: rec.txt.3, .2, .1, rec.txt (those that exist). */
    public static List<File> recFiles(File logsDir) {
        List<File> out = new ArrayList<>();
        for (int i = REC_ROTATED; i >= 1; i--) {
            File f = new File(logsDir, REC + "." + i);
            if (f.isFile()) out.add(f);
        }
        File cur = new File(logsDir, REC);
        if (cur.isFile()) out.add(cur);
        return out;
    }

    public static long recBytes(File logsDir) {
        long n = 0;
        for (File f : recFiles(logsDir)) n += f.length();
        return n;
    }

    /** Recording runs while its pid file exists and the file still grows (a reboot leaves a stale pid file behind). */
    public static boolean recording(File logsDir, long nowMs) {
        File cur = new File(logsDir, REC);
        return new File(logsDir, REC_PID).isFile() && cur.isFile() && nowMs - cur.lastModified() <= 60_000;
    }

    // ---- Tail -------------------------------------------------------------------------------

    /**
     * Reads the lines added to a file that logcat rotates (file -> file.1). Starts near the end (the last
     * {@code maxBytes}), never reads more than that per poll (jumps ahead when far behind), keeps a partial last line.
     */
    public static final class Tail {
        private final File file, rotated;
        private final int maxBytes;
        private long offset = -1;
        private final StringBuilder partial = new StringBuilder();

        public Tail(File file, int maxBytes) { this(file, maxBytes, false); }

        /** fromEnd: skip what the file already holds (lines left from an earlier visit) and read only new ones. */
        public Tail(File file, int maxBytes, boolean fromEnd) {
            this.file = file;
            this.rotated = new File(file.getPath() + ".1");
            this.maxBytes = maxBytes;
            if (fromEnd) offset = file.isFile() ? file.length() : 0;
        }

        public List<String> poll() throws IOException {
            List<String> out = new ArrayList<>();
            if (!file.isFile()) return out;
            long size = file.length();
            if (offset < 0) {
                offset = Math.max(0, size - maxBytes);
                read(file, offset, size, out, offset > 0);
                offset = size;
                return out;
            }
            if (size < offset) {   // rotated: finish the old file, then read the new one from its start
                if (rotated.isFile() && rotated.length() > offset) read(rotated, offset, rotated.length(), out, false);
                partial.setLength(0);
                offset = 0;
            }
            long from = offset, skip = size - from > maxBytes ? size - maxBytes : -1;
            if (skip >= 0) { partial.setLength(0); from = skip; }
            read(file, from, size, out, skip >= 0);
            offset = size;
            return out;
        }

        private void read(File f, long from, long to, List<String> out, boolean dropFirst) throws IOException {
            if (to <= from) return;
            byte[] b = new byte[(int) Math.min(to - from, maxBytes)];
            try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
                r.seek(from);
                r.readFully(b);
            }
            partial.append(new String(b, StandardCharsets.UTF_8));
            int start = 0;
            boolean first = dropFirst;
            for (int i = 0; i < partial.length(); i++) {
                if (partial.charAt(i) != '\n') continue;
                if (!first) out.add(partial.substring(start, i));
                first = false;
                start = i + 1;
            }
            partial.delete(0, start);
        }
    }
}
