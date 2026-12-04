package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Apps page data: the package list per user and the sizes, both read from root reports the app asks GMW for.
 * Pure Java, no Android APIs. Users are the same two the Tasks page reads (0 and 11).
 */
public final class AppList {
    public static final String LIST_PREFIX = "apps_list_";
    public static final String DU_PREFIX = "apps_du_";
    private static final Pattern TAG = Pattern.compile("[0-9]{1,19}");
    private static final int[] USERS = {0, 11};
    private static final Pattern LINE = Pattern.compile("^(\\d+) ([asd]) package:(\\S+)$");

    private AppList() {}

    public enum Filter { ALL, USER0, USER11, SYSTEM, DISABLED }
    public enum Sort { NAME, SIZE }

    /** One package for one user. bytes is the /data/user size, or -1 while unknown. */
    public static final class Entry {
        public final String pkg;
        public final int user;
        public boolean system;
        public boolean disabled;
        public long bytes = -1;

        public Entry(String pkg, int user) { this.pkg = pkg; this.user = user; }

        public String key() { return pkg + ":" + user; }
    }

    /**
     * Report file names carry a per-request tag. The app sees its files dir through FUSE, which can keep serving an
     * old copy of a name it has already opened after root replaces the file underneath; a name never seen before is
     * always read fresh. Each script deletes the older reports of its kind first.
     */
    public static boolean isTag(String tag) { return tag != null && TAG.matcher(tag).matches(); }

    public static String listReport(String tag) { return LIST_PREFIX + tag + ".txt"; }

    public static String duReport(String tag) { return DU_PREFIX + tag + ".txt"; }

    /** Root command writing listReport(tag) (lines "user a|s|d package:name"; a=all, s=system, d=disabled), or null for a bad tag. */
    public static String listCommand(String dir, String tag) {
        if (!isTag(tag)) return null;
        return "D=" + dir + ";(rm -f $D/" + LIST_PREFIX + "*.txt;for U in 0 11;do pm list packages --user $U|sed \"s/^/$U a /\";pm list packages -s --user $U|sed \"s/^/$U s /\";"
                + "pm list packages -d --user $U|sed \"s/^/$U d /\";done >$D/.al 2>/dev/null;chmod 666 $D/.al;mv $D/.al $D/" + listReport(tag) + ") </dev/null >/dev/null 2>&1 &";
    }

    /**
     * Root command writing duReport(tag), or null. du -sk lines: per-app data (CE and DE) of both users, the shared
     * storage top level of both users, and the installed app code (/data/app APKs, /data/dalvik-cache ART files).
     * The paths never overlap, so summing them never counts a byte twice.
     */
    public static String duCommand(String dir, String tag) {
        if (!isTag(tag)) return null;
        return "D=" + dir + ";(rm -f $D/" + DU_PREFIX + "*.txt;du -sk /data/user/0/* /data/user/11/* /data/user_de/0/* /data/user_de/11/* /data/media/0/* /data/media/11/* /data/app /data/dalvik-cache >$D/.du 2>/dev/null;chmod 666 $D/.du;mv $D/.du $D/"
                + duReport(tag) + ") </dev/null >/dev/null 2>&1 &";
    }

    /** Parses the list report into one row per (package, user). Unknown users and unsafe names are dropped. */
    public static List<Entry> parseList(String text) {
        Map<String, Entry> rows = new LinkedHashMap<>();
        for (String raw : text.split("\n")) {
            Matcher m = LINE.matcher(raw.trim());
            if (!m.matches()) continue;
            int user = Integer.parseInt(m.group(1));
            String pkg = m.group(3);
            if (!isUser(user) || !PermCommand.isSafeName(pkg)) continue;
            String kind = m.group(2);
            Entry e = rows.computeIfAbsent(pkg + ":" + user, k -> new Entry(pkg, user));
            if (kind.equals("s")) e.system = true;
            if (kind.equals("d")) e.disabled = true;
        }
        return new ArrayList<>(rows.values());
    }

    /** du -sk output ("KB" tab "path") as path to bytes. */
    public static Map<String, Long> parseDu(String text) {
        Map<String, Long> out = new HashMap<>();
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            try {
                out.put(line.substring(tab + 1).trim(), Long.parseLong(line.substring(0, tab).trim()) * 1024L);
            } catch (NumberFormatException ignored) {
                // a du error line: skip it
            }
        }
        return out;
    }

    /** Fills each entry's size from the du map: its user's CE dir plus DE dir (cache included), -1 when neither is listed. */
    public static void applySizes(List<Entry> rows, Map<String, Long> du) {
        for (Entry e : rows) {
            Long ce = du.get("/data/user/" + e.user + "/" + e.pkg);
            Long de = du.get("/data/user_de/" + e.user + "/" + e.pkg);
            e.bytes = ce == null && de == null ? -1 : (ce == null ? 0 : ce) + (de == null ? 0 : de);
        }
    }

    /** Bytes under /data/media: index 0 = Android folder (all app data on shared storage), index 1 = everything else. */
    public static long[] mediaBytes(Map<String, Long> du) {
        long android = 0, other = 0;
        for (Map.Entry<String, Long> en : du.entrySet()) {
            if (!en.getKey().startsWith("/data/media/")) continue;
            if (en.getKey().endsWith("/Android")) android += en.getValue();
            else other += en.getValue();
        }
        return new long[] {android, other};
    }

    /** Index of each storage bar part in storageBytes(). */
    public static final int ST_APPS = 0, ST_APP_DATA = 1, ST_MEDIA = 2;

    /**
     * Measured bytes for the storage bar from the du map, one value per ST_* index:
     * apps = /data/app + /data/dalvik-cache (installed APKs and their compiled code);
     * app data = every per-app dir of /data/user/U and /data/user_de/U plus /data/media/U/Android (app files on shared storage);
     * media = the rest of /data/media/U (photos, downloads, other user files).
     * Only direct children of the listed roots count (one path level), so a deeper line can never be added twice.
     */
    public static long[] storageBytes(Map<String, Long> du) {
        long[] out = new long[3];
        for (Map.Entry<String, Long> en : du.entrySet()) {
            String path = en.getKey();
            long bytes = en.getValue() == null ? 0 : Math.max(0, en.getValue());
            if (path.equals("/data/app") || path.equals("/data/dalvik-cache")) out[ST_APPS] += bytes;
            else if (childOfUserRoot(path, "/data/user/") || childOfUserRoot(path, "/data/user_de/")) out[ST_APP_DATA] += bytes;
            else if (childOfUserRoot(path, "/data/media/")) out[path.endsWith("/Android") ? ST_APP_DATA : ST_MEDIA] += bytes;
        }
        return out;
    }

    /** True for root + "U/name" with U a known user and name a single path segment. */
    static boolean childOfUserRoot(String path, String root) {
        if (!path.startsWith(root)) return false;
        String rest = path.substring(root.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1 || rest.indexOf('/', slash + 1) >= 0) return false;
        try {
            return isUser(Integer.parseInt(rest.substring(0, slash)));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** The rows the page shows: filter, then search text (package name, case-insensitive), then sort. */
    public static List<Entry> view(List<Entry> all, Filter filter, String search, Sort sort) {
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            if (!matches(e, filter)) continue;
            if (!query.isEmpty() && !e.pkg.toLowerCase(Locale.ROOT).contains(query)) continue;
            out.add(e);
        }
        if (sort == Sort.SIZE) {
            // biggest first; unknown size (-1) sorts last, ties by name
            out.sort(Comparator.<Entry>comparingLong(e -> -e.bytes).thenComparing(e -> e.pkg).thenComparingInt(e -> e.user));
        } else {
            out.sort(Comparator.comparing((Entry e) -> e.pkg).thenComparingInt(e -> e.user));
        }
        return out;
    }

    static boolean matches(Entry e, Filter filter) {
        switch (filter) {
            case USER0: return e.user == 0;
            case USER11: return e.user == 11;
            case SYSTEM: return e.system;
            case DISABLED: return e.disabled;
            default: return true;
        }
    }

    /** Human size: "512 B", "18 MB", "1.2 GB". Unknown (-1) is "…". */
    public static String size(long bytes) {
        if (bytes < 0) return "\u2026";
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return Math.round(kb) + " KB";
        double mb = kb / 1024.0;
        if (mb < 1024) return (mb < 10 ? String.format(Locale.US, "%.1f", mb) : String.valueOf(Math.round(mb))) + " MB";
        return String.format(Locale.US, "%.1f GB", mb / 1024.0);
    }

    static boolean isUser(int user) {
        for (int u : USERS) if (u == user) return true;
        return false;
    }
}
