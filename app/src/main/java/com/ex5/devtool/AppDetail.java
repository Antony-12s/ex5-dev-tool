package com.ex5.devtool;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detail page data for one package and user, from a root report: dumpsys package (versions, times, permissions,
 * enabled state, code path) and du (data and cache). Pure Java, no Android APIs.
 *
 * dumpsys nests permissions: "install permissions:" (fixed at install, same for every user) and, per user,
 * "runtime permissions:" (grantable). Only the runtime entries of the asked user can be changed from the app.
 */
public final class AppDetail {
    public static final String PREFIX = "app_detail_";
    private static final Pattern VERSION_CODE = Pattern.compile("versionCode=(\\d+)");
    private static final Pattern PERMISSION = Pattern.compile("^\\s*([A-Za-z]\\w*(?:\\.\\w+)+): granted=(true|false)");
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
        public String codePath = "";            // where the APK sits on the car
        public boolean installed;               // for the asked user
        public boolean disabled;                // enabled=2 (disabled) or 3 (disabled-user) for this user
        public long dataBytes = -1;             // app data without its cache, -1 unknown
        public long cacheBytes = -1;
        /** Install permissions (fixed): name to granted. */
        public final Map<String, Boolean> fixed = new LinkedHashMap<>();
        /** Runtime permissions of the asked user (changeable): name to granted. */
        public final Map<String, Boolean> runtime = new LinkedHashMap<>();
        /** fixed and runtime together, for counting and listing. */
        public final Map<String, Boolean> permissions = new LinkedHashMap<>();

        public boolean isRuntime(String name) { return runtime.containsKey(name); }
        public int granted() { int n = 0; for (boolean g : permissions.values()) if (g) n++; return n; }
        public int denied() { return permissions.size() - granted(); }
    }

    /** Root command writing report(tag) for one package and user, or null when any part is not safe. */
    public static String command(String dir, String pkg, int user, String tag) {
        if (!PermCommand.isSafeName(pkg) || !(user == 0 || user == 11) || !AppList.isTag(tag)) return null;
        String base = "/data/user/" + user + "/" + pkg;
        return "D=" + dir + ";(rm -f $D/" + PREFIX + "*.txt;(echo \"pkg " + pkg + " user " + user + "\";dumpsys package " + pkg + ";du -sk " + base
                + " /data/user_de/" + user + "/" + pkg + ";du -sk " + base + "/cache)>$D/.ap 2>/dev/null;chmod 666 $D/.ap;mv $D/.ap $D/"
                + report(tag) + ") </dev/null >/dev/null 2>&1 &";
    }

    private static final Map<String, String> LABELS = new LinkedHashMap<>();
    static {
        String a = "android.permission.", c = "android.car.permission.";
        LABELS.put(a + "ACCESS_FINE_LOCATION", "Location (precise)");
        LABELS.put(a + "ACCESS_COARSE_LOCATION", "Location (approximate)");
        LABELS.put(a + "ACCESS_BACKGROUND_LOCATION", "Location in the background");
        LABELS.put(a + "CAMERA", "Camera");
        LABELS.put(a + "RECORD_AUDIO", "Microphone");
        LABELS.put(a + "POST_NOTIFICATIONS", "Notifications");
        LABELS.put(a + "READ_EXTERNAL_STORAGE", "Read shared storage");
        LABELS.put(a + "WRITE_EXTERNAL_STORAGE", "Write shared storage");
        LABELS.put(a + "READ_MEDIA_IMAGES", "Photos");
        LABELS.put(a + "READ_MEDIA_VIDEO", "Videos");
        LABELS.put(a + "READ_MEDIA_AUDIO", "Music and audio");
        LABELS.put(a + "READ_PHONE_STATE", "Phone state");
        LABELS.put(a + "CALL_PHONE", "Make calls");
        LABELS.put(a + "READ_CONTACTS", "Contacts");
        LABELS.put(a + "BLUETOOTH_CONNECT", "Nearby devices (connect)");
        LABELS.put(a + "BLUETOOTH_SCAN", "Nearby devices (scan)");
        LABELS.put(c + "CAR_ENERGY", "Car energy");
        LABELS.put(c + "CAR_SPEED", "Car speed");
        LABELS.put(c + "CAR_POWERTRAIN", "Car gear and power");
        LABELS.put(c + "CAR_INFO", "Car info");
        LABELS.put(c + "CAR_EXTERIOR_ENVIRONMENT", "Outside temperature");
    }

    /**
     * Readable name for a permission row: known ones by meaning ("Location (precise)"), any other from its last
     * part ("com.x.permission.READ_THING" -> "Read thing"). The full id stays in the confirm and in Export.
     */
    public static String label(String perm) {
        if (perm == null || perm.isEmpty()) return "";
        String known = LABELS.get(perm);
        if (known != null) return known;
        String last = perm.substring(perm.lastIndexOf('.') + 1).replace('_', ' ').trim().toLowerCase(java.util.Locale.ROOT);
        if (last.isEmpty()) return perm;
        return Character.toUpperCase(last.charAt(0)) + last.substring(1);
    }

    /** Per-request report name (see AppList.isTag for why each request gets a new name). */
    public static String report(String tag) { return PREFIX + tag + ".txt"; }

    public static Info parse(String text) {
        Info info = new Info();
        boolean inBlock = false;
        int userCur = -1;
        String section = "";
        long userKb = -1, deKb = -1, cacheKb = -1;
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
                if (inBlock) { info.found = true; userCur = -1; section = ""; }
                continue;
            }
            // du lines: "KB<TAB>path", after the dumpsys block; they end it
            int tab = line.indexOf('\t');
            if (tab > 0 && line.substring(0, tab).matches("\\d+")) {
                inBlock = false;
                String path = line.substring(tab + 1).trim();
                long kb = Long.parseLong(line.substring(0, tab));
                if (path.endsWith("/cache")) cacheKb = kb;
                else if (path.startsWith("/data/user_de/")) deKb = kb;
                else if (path.startsWith("/data/user/")) userKb = kb;
                continue;
            }
            // a column-0 line or a 2-space header (not a 4-space field) ends the package block
            if (line.startsWith("Packages:") || (!line.isEmpty() && !line.startsWith(" "))
                    || (line.startsWith("  ") && !line.startsWith("   "))) {
                inBlock = false;
                continue;
            }
            if (!inBlock) continue;
            int indent = indentOf(line);
            String t = line.trim();
            if (indent == 4) {
                Matcher state = USER_STATE.matcher(line);
                if (state.find()) {
                    userCur = Integer.parseInt(state.group(1));
                    section = "user";
                    if (userCur == info.user) {
                        info.installed = state.group(2).equals("true");
                        int enabled = Integer.parseInt(state.group(3));
                        info.disabled = enabled == 2 || enabled == 3;
                    }
                    continue;
                }
                if (t.startsWith("versionName=") && info.versionName.isEmpty()) info.versionName = t.substring(12);
                else if (t.startsWith("versionCode=") && info.versionCode < 0) {
                    Matcher m = VERSION_CODE.matcher(t);
                    if (m.find()) info.versionCode = Long.parseLong(m.group(1));
                } else if (t.startsWith("firstInstallTime=") && info.firstInstall.isEmpty()) info.firstInstall = t.substring(17);
                else if (t.startsWith("lastUpdateTime=") && info.lastUpdate.isEmpty()) info.lastUpdate = t.substring(15);
                else if (t.startsWith("codePath=") && info.codePath.isEmpty()) info.codePath = t.substring(9);
                else if (t.equals("install permissions:")) section = "install";
                else if (t.endsWith(":")) section = "other";
                continue;
            }
            if (indent == 6) {
                if (t.equals("runtime permissions:")) {
                    section = userCur == info.user ? "runtime" : "other";
                    continue;
                }
                if (t.endsWith(":")) { section = "other"; continue; }
                Matcher perm = PERMISSION.matcher(line);
                if (section.equals("install") && perm.find()) info.fixed.put(perm.group(1), perm.group(2).equals("true"));
                continue;
            }
            if (indent == 8 && section.equals("runtime")) {
                Matcher perm = PERMISSION.matcher(line);
                if (perm.find()) info.runtime.put(perm.group(1), perm.group(2).equals("true"));
            }
        }
        info.permissions.putAll(info.fixed);
        info.permissions.putAll(info.runtime);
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

    private static int indentOf(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') n++;
        return n;
    }
}
