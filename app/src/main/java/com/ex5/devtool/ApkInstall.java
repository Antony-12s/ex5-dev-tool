package com.ex5.devtool;

import java.util.regex.Pattern;

/**
 * Root command (sent through GMW) that installs one staged APK for one Android user. Install verification is switched
 * off only for the duration of the install and the previous values are put back in the same command chain, so a
 * failed install still restores them. The staged path is fixed by the app, never typed by a user.
 */
public final class ApkInstall {
    private static final Pattern PATH = Pattern.compile("/data/media/\\d+/Android/data/com\\.ex5\\.devtool/files/install/[A-Za-z0-9_.-]+\\.apk");

    public static final String TMP_APK = "/data/local/tmp/devtool_install.apk";

    private ApkInstall() {}

    /** Where the app stages the APK, as seen by root (FUSE-free path) for the given user. */
    public static String stagedPath(int user) {
        return "/data/media/" + user + "/Android/data/com.ex5.devtool/files/install/pending.apk";
    }

    public static String resultPath(int user) {
        return "/data/media/" + user + "/Android/data/com.ex5.devtool/files/install/result.txt";
    }

    /** Null when the path or user is not the app's own staging file. */
    public static String command(int user, String apkPath, boolean skipVerifier) {
        if (user < 0 || apkPath == null || !PATH.matcher(apkPath).matches() || !apkPath.startsWith("/data/media/" + user + "/")) return null;
        String result = resultPath(user);
        // system_server cannot open APKs under /data/media (it fails with "Failed to load asset path ... from fd"),
        // so root copies the file to /data/local/tmp (where adb install stages too) and installs from there.
        String tmp = TMP_APK;
        String install = "cp " + apkPath + " " + tmp + " && chmod 644 " + tmp + " && pm install -r --user " + user + " " + tmp
                + " > " + result + " 2>&1; echo exit=$? >> " + result + "; rm -f " + tmp + "; chmod 666 " + result;
        if (!skipVerifier) return install;
        return "A=$(settings get global verifier_verify_adb_installs); P=$(settings get global package_verifier_enable); "
                + "settings put global verifier_verify_adb_installs 0; settings put global package_verifier_enable 0; "
                + install + "; "
                + "settings put global verifier_verify_adb_installs ${A/null/1}; settings put global package_verifier_enable ${P/null/1}";
    }

    /** "update", "same" or "downgrade" for an archive versionCode against the installed one. */
    public static String compare(long archive, long installed) {
        return archive > installed ? "update" : archive == installed ? "same" : "downgrade";
    }

    /** SHA-256 of a DER certificate as AA:BB:..., cut to the first {@code bytes} bytes with a trailing ellipsis. */
    public static String fingerprint(byte[] der, int bytes) {
        byte[] h;
        try { h = java.security.MessageDigest.getInstance("SHA-256").digest(der); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        int n = Math.max(1, Math.min(bytes, h.length));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : ":").append(String.format("%02X", h[i] & 0xff));
        return n < h.length ? b + "\u2026" : b.toString();
    }

    /** Reads pm's own output: "Success" -> null, otherwise the failure reason (e.g. INSTALL_FAILED_VERSION_DOWNGRADE). */
    public static String failure(String output) {
        if (output == null) return "no result";
        if (output.contains("Success")) return null;
        java.util.regex.Matcher m = Pattern.compile("Failure \\[([^\\]]+)\\]").matcher(output);
        if (m.find()) return m.group(1);
        java.util.regex.Matcher err = Pattern.compile("Error: ([^\n]+)").matcher(output);
        if (err.find()) {
            String e = err.group(1).trim();
            int colon = e.indexOf(": /");
            return colon > 0 ? e.substring(0, colon) : (e.length() > 200 ? e.substring(0, 200) : e);
        }
        String t = output.trim();
        return t.isEmpty() ? "no result" : t.length() > 200 ? t.substring(0, 200) : t;
    }
}
