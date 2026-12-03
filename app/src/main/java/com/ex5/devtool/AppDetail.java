package com.ex5.devtool;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detail page data for one package and user, from a root report: dumpsys package (versions, times, permissions,
 * enabled state) and du (data and cache). Pure Java, no Android APIs.
 */
public final class AppDetail {
    public static final String PREFIX = "app_detail_";
    private static final Pattern VERSION_CODE = Pattern.compile("versionCode=(\\d+)");
    private static final Pattern PERMISSION = Pattern.compile("^\\s+([A-Za-z][\\w]*(?:\\.\\w+)+): granted=(true|false)");
    private static final Pattern USER_STATE = Pattern.compile("^\\s+User (\\d+): .*installed=(\\w+).*enabled=(\\d+)");

    private AppDetail() {}

    public static final class Info {
        public String pkg = "";
        public int user = -1;
        public boolean found;                   // the package block exists in dumpsys
        public String versionName = "";
        public long versionCode = -1;
        public String firstInstall = "";
        public String lastUpdate = "";
        public boolean installed;
        public boolean disabled;                // enabled=2 (disabled) or 3 (disabled-user) for this user
        public long dataBytes = -1;             // app data without its cache, -1 unknown
        public long cacheBytes = -1;
        public final Map<String, Boolean> permissions = new LinkedHashMap<>();   // name to granted

        public int granted() { int n = 0; for (boolean g : permissions.values()) if (g) n++; return n; }
        public int denied() { return permissions.size() - granted(); }
    }

    /** Per-request report name (see AppList.isTag for why each request gets a new name). */
    public static String report(String tag) { return PREFIX + tag + ".txt"; }

    /** Root command writing report(tag) for one package and user, or null when any part is not safe. */
    public static String command(String dir, String pkg, int user, String tag) {
        if (!PermCommand.isSafeName(pkg) || !(user == 0 || user == 11) || !AppList.isTag(tag)) return null;
        String base = "/data/user/" + user + "/" + pkg;
        return "D=" + dir + ";(rm -f $D/" + PREFIX + "*.txt;(echo \"pkg " + pkg + " user " + user + "\";dumpsys package " + pkg + ";du -sk " + base
                + " /data/user_de/" + user + "/" + pkg + ";du -sk " + base + "/cache)>$D/.ap 2>/dev/null;chmod 666 $D/.ap;mv $D/.ap $D/"
                + report(tag) + ") </dev/null >/dev/null 2>&1 &";
    }

    public static Info parse(String text) {
        Info info = new Info();
        boolean inBlock = false;
        long userKb = -1, deKb = -1, cacheKb = -1;
        String userPath = null, dePath = null;
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.startsWith("pkg ")) {
                String[] p = line.split(" ");
                if (p.length >= 4) {
                    info.pkg = p[1];
                    try { info.user = Integer.parseInt(p[3]); } catch (NumberFormatException ignored) { info.user = -1; }
                }
                continue;
            }
            if (line.startsWith("  Package [")) {
                inBlock = line.startsWith("  Package [" + info.pkg + "]");
                if (inBlock) info.found = true;
                continue;
            }
            // du lines: "KB<TAB>path" (checked first: they come after the dumpsys block, at column 0)
            int tab = line.indexOf('\t');
            if (tab > 0 && line.substring(0, tab).matches("\\d+")) {
                String path = line.substring(tab + 1).trim();
                long kb = Long.parseLong(line.substring(0, tab));
                inBlock = false;
                if (path.endsWith("/cache")) cacheKb = kb;
                else if (path.startsWith("/data/user_de/")) { dePath = path; deKb = kb; }
                else if (path.startsWith("/data/user/")) { userPath = path; userKb = kb; }
                continue;
            }
            // any line at column 0, or a 2-space section header, ends the package block
            if (line.startsWith("Packages:") || (!line.isEmpty() && !line.startsWith(" "))
                    || (line.startsWith("  ") && !line.startsWith("   "))) {
                inBlock = false;
            }
            if (inBlock) {
                String t = line.trim();
                if (t.startsWith("versionName=") && info.versionName.isEmpty()) info.versionName = t.substring(12);
                else if (info.versionCode < 0 && t.startsWith("versionCode=")) {
                    Matcher m = VERSION_CODE.matcher(t);
                    if (m.find()) info.versionCode = Long.parseLong(m.group(1));
                } else if (t.startsWith("firstInstallTime=") && info.firstInstall.isEmpty()) info.firstInstall = t.substring(17);
                else if (t.startsWith("lastUpdateTime=") && info.lastUpdate.isEmpty()) info.lastUpdate = t.substring(15);
                Matcher perm = PERMISSION.matcher(line);
                if (perm.find()) info.permissions.put(perm.group(1), perm.group(2).equals("true"));
                Matcher state = USER_STATE.matcher(line);
                if (state.find() && Integer.parseInt(state.group(1)) == info.user) {
                    info.installed = state.group(2).equals("true");
                    int enabled = Integer.parseInt(state.group(3));
                    info.disabled = enabled == 2 || enabled == 3;
                }
                continue;
            }
        }
        if (userKb >= 0) {
            long dataKb = userKb + Math.max(0, deKb);   // the user dir includes the cache, so subtract it below
            if (cacheKb >= 0) {
                info.cacheBytes = cacheKb * 1024L;
                dataKb = Math.max(0, dataKb - cacheKb);
            }
            info.dataBytes = dataKb * 1024L;
        }
        return info;
    }
}
