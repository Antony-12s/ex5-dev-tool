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
     * Root command writing duReport(tag), or null. du -sk lines for the storage bar (see storageParts) and the
     * per-app sizes: per-app dirs of both users, the top level of their shared storage, installed app code, logs,
     * temp, other user 10, and system dirs. Whole roots and single levels only, so no byte is counted twice.
     */
    public static String duCommand(String dir, String tag) {
        if (!isTag(tag)) return null;
        return "D=" + dir + ";(rm -f $D/" + DU_PREFIX + "*.txt;du -sk /data/user/0/* /data/user/11/* /data/user_de/0/* /data/user_de/11/* /data/media/0/* /data/media/11/* /mnt/expand/*/user/0/* /mnt/expand/*/user/11/* /mnt/expand/*/user_de/0/* /mnt/expand/*/user_de/11/* /data/app /data/dalvik-cache /data/log /data/local /data/user/10 /data/user_de/10 /data/media/10 /data/vendor /data/system /data/system_ce /data/system_de /data/misc /data/McuLog /data/kernellog /data/tombstones /data/data >$D/.du 2>/dev/null;chmod 666 $D/.du;mv $D/.du $D/"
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
            // an app moved to the USB drive keeps its data on /mnt/expand/<uuid>/ instead
            if (ce == null) ce = onDrive(du, "/user/" + e.user + "/" + e.pkg);
            if (de == null) de = onDrive(du, "/user_de/" + e.user + "/" + e.pkg);
            e.bytes = ce == null && de == null ? -1 : (ce == null ? 0 : ce) + (de == null ? 0 : de);
        }
    }

    /** The copy of pkg that lives on the USB drive: the user 11 row when there is one (apps on the drive run as user 11), else any row. */
    public static Entry onDriveEntry(List<Entry> all, String pkg) {
        Entry any = null;
        for (Entry e : all) {
            if (!e.pkg.equals(pkg)) continue;
            if (e.user == 11) return e;
            if (any == null) any = e;
        }
        return any;
    }

    /** du size of /mnt/expand/<volume><suffix>, or null when no adopted drive holds it. */
    static Long onDrive(Map<String, Long> du, String suffix) {
        for (Map.Entry<String, Long> en : du.entrySet()) {
            String k = en.getKey();
            if (!k.startsWith("/mnt/expand/") || !k.endsWith(suffix)) continue;
            String volume = k.substring("/mnt/expand/".length(), k.length() - suffix.length());
            if (!volume.isEmpty() && volume.indexOf('/') < 0) return en.getValue();
        }
        return null;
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

    public static final String PART_APPS = "Apps", PART_APP_DATA = "App data", PART_MEDIA = "Media & files",
            PART_LOGS = "Car logs", PART_TEMP = "Temp files", PART_OTHER_USERS = "Other users", PART_SYSTEM = "System";
    /** Storage bar parts in display order. */
    public static final List<String> PARTS = java.util.Arrays.asList(PART_APPS, PART_APP_DATA, PART_MEDIA,
            PART_LOGS, PART_TEMP, PART_OTHER_USERS, PART_SYSTEM);
    private static final String[] OTHER_USER_ROOTS = {"/data/user/10", "/data/user_de/10", "/data/media/10"};
    private static final String[] SYSTEM_ROOTS = {"/data/vendor", "/data/system", "/data/system_ce", "/data/system_de",
            "/data/misc", "/data/McuLog", "/data/kernellog", "/data/tombstones", "/data/data"};

    /**
     * Measured bytes per storage part, from the du map. Each du line counts for at most one part: whole roots
     * (logs, temp, other user, system, installed apps) or one path level under a user root (app data, media).
     * Lines that match no part (e.g. a deeper path) are ignored, so nothing is counted twice.
     */
    public static Map<String, Long> storageParts(Map<String, Long> du) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String part : PARTS) out.put(part, 0L);
        for (Map.Entry<String, Long> en : du.entrySet()) {
            String part = partOf(en.getKey());
            if (part != null) out.put(part, out.get(part) + Math.max(0, en.getValue() == null ? 0 : en.getValue()));
        }
        return out;
    }

    /** Storage part of one du path, or null when the path is not counted. */
    static String partOf(String path) {
        if (path.equals("/data/app") || path.equals("/data/dalvik-cache")) return PART_APPS;
        if (path.equals("/data/log")) return PART_LOGS;
        if (path.equals("/data/local")) return PART_TEMP;
        for (String root : OTHER_USER_ROOTS) if (path.equals(root)) return PART_OTHER_USERS;
        for (String root : SYSTEM_ROOTS) if (path.equals(root)) return PART_SYSTEM;
        if (childOfUserRoot(path, "/data/user/") || childOfUserRoot(path, "/data/user_de/")) return PART_APP_DATA;
        if (childOfUserRoot(path, "/data/media/")) return path.endsWith("/Android") ? PART_APP_DATA : PART_MEDIA;
        return null;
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
        return view(all, filter, search, sort, null);
    }

    /** Same, and the search also matches the app's label when {@code labelOf} gives one ("Search name or package"). */
    public static List<Entry> view(List<Entry> all, Filter filter, String search, Sort sort,
                                   java.util.function.Function<String, String> labelOf) {
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>();
        for (Entry e : all) {
            if (!matches(e, filter)) continue;
            if (!query.isEmpty() && !e.pkg.toLowerCase(Locale.ROOT).contains(query)) {
                String label = labelOf == null ? null : labelOf.apply(e.pkg);
                if (label == null || !label.toLowerCase(Locale.ROOT).contains(query)) continue;
            }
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

    /** One package with every user's entry: the main app row of the list. */
    public static final class Group {
        public final String pkg;
        public final List<Entry> entries = new ArrayList<>();   // user order as in the input

        Group(String pkg) { this.pkg = pkg; }

        /** Sum of the known sizes, -1 when no entry has a size yet. */
        public long totalBytes() {
            long sum = 0;
            boolean any = false;
            for (Entry e : entries) if (e.bytes >= 0) { sum += e.bytes; any = true; }
            return any ? sum : -1;
        }

        public boolean anyDisabled() { for (Entry e : entries) if (e.disabled) return true; return false; }

        /** The entry the detail opens on: the car's driving user (11) when present, else the first. */
        public Entry primary() {
            for (Entry e : entries) if (e.user == 11) return e;
            return entries.get(0);
        }
    }

    /**
     * Groups an already filtered and sorted list by package. Groups keep the order of their first entry; with
     * Sort.SIZE they are re-sorted by their total (unknown last), so two small entries of one app can outrank a bigger single one.
     */
    public static List<Group> group(List<Entry> rows, Sort sort) {
        Map<String, Group> byPkg = new LinkedHashMap<>();
        for (Entry e : rows) byPkg.computeIfAbsent(e.pkg, Group::new).entries.add(e);
        List<Group> out = new ArrayList<>(byPkg.values());
        if (sort == Sort.SIZE) {
            out.sort(Comparator.<Group>comparingLong(g -> -g.totalBytes()).thenComparing(g -> g.pkg));
        }
        return out;
    }

    /**
     * Same grouping; with Sort.NAME and a label source the groups go A to Z by the app's label (then package), so the
     * one-row-per-app list reads in the order its names show. Size order stays by total.
     */
    public static List<Group> group(List<Entry> rows, Sort sort, java.util.function.Function<String, String> labelOf) {
        List<Group> out = group(rows, sort);
        if (sort == Sort.NAME && labelOf != null) {
            Map<String, String> labels = new HashMap<>();
            for (Group g : out) {
                String l = labelOf.apply(g.pkg);
                labels.put(g.pkg, l == null ? g.pkg : l);
            }
            out.sort(Comparator.comparing((Group g) -> labels.get(g.pkg), String.CASE_INSENSITIVE_ORDER).thenComparing(g -> g.pkg));
        }
        return out;
    }

    /** Packages (one list row each) with at least one entry in the filter: the count beside each filter name. */
    public static int countPackages(List<Entry> all, Filter filter) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Entry e : all) if (matches(e, filter)) seen.add(e.pkg);
        return seen.size();
    }

    /** Every user the package is installed for, ascending: the User 0 / User 11 switch of the detail. */
    public static List<Integer> usersOf(List<Entry> all, String pkg) {
        List<Integer> out = new ArrayList<>();
        for (Entry e : all) if (e.pkg.equals(pkg) && !out.contains(e.user)) out.add(e.user);
        java.util.Collections.sort(out);
        return out;
    }

    /** The entry of one package for one user, or null when it is not installed for that user. */
    public static Entry entryFor(List<Entry> all, String pkg, int user) {
        for (Entry e : all) if (e.pkg.equals(pkg) && e.user == user) return e;
        return null;
    }

    /**
     * The muted line under an app's name in the one-row-per-app list: "User 11", "Users 0 + 11",
     * "System app · user 0", "System app · users 0 + 11", and " · this app" for Dev Tool.
     */
    public static String userLine(List<Integer> users, boolean system, boolean self) {
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < users.size(); i++) ids.append(i == 0 ? "" : " + ").append(users.get(i));
        boolean many = users.size() > 1;
        String text = system ? "System app \u00b7 " + (many ? "users " : "user ") + ids : (many ? "Users " : "User ") + ids;
        return self ? text + " \u00b7 this app" : text;
    }

    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    private static final Pattern DAY = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2}).*");

    /** dumpsys date "2026-11-30 12:34:56" as "30 Nov 2026"; anything else comes back as it is ("—" when empty). */
    public static String day(String text) { return day(text, true); }

    /** The same date without the year ("12 Oct"), for the second line under Updated. */
    public static String dayShort(String text) { return day(text, false); }

    private static String day(String text, boolean year) {
        if (text == null || text.trim().isEmpty()) return "\u2014";
        Matcher m = DAY.matcher(text.trim());
        if (!m.matches()) return text.trim();
        int month = Integer.parseInt(m.group(2));
        if (month < 1 || month > 12) return text.trim();
        return Integer.parseInt(m.group(3)) + " " + MONTHS[month - 1] + (year ? " " + m.group(1) : "");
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
