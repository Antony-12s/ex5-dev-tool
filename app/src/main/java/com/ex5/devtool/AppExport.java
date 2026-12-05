package com.ex5.devtool;

import java.util.Map;

/** Plain-text copy of one app's facts (package, user, version, signer, APK path, permissions). No Android APIs. */
public final class AppExport {
    private AppExport() {}

    public static String fileName(String pkg, int user) { return "app-" + pkg + "-u" + user + ".txt"; }

    /** Text for the clipboard and for the export file; signer is the full SHA-256, may be empty when unknown. */
    public static String text(AppDetail.Info info, String signer) {
        StringBuilder b = new StringBuilder();
        b.append("Package: ").append(info.pkg).append('\n');
        b.append("User: ").append(info.user).append('\n');
        b.append("Version: ").append(info.versionName.isEmpty() ? "unknown" : info.versionName);
        if (info.versionCode >= 0) b.append(" (code ").append(info.versionCode).append(')');
        b.append('\n');
        b.append("Signer SHA-256: ").append(signer == null || signer.isEmpty() ? "unknown" : signer).append('\n');
        b.append("APK path: ").append(info.codePath.isEmpty() ? "unknown" : info.codePath).append('\n');
        b.append("Permissions:\n");
        for (Map.Entry<String, Boolean> en : info.permissions.entrySet()) {
            b.append("  ").append(en.getKey()).append(' ').append(en.getValue() ? "granted" : "denied")
             .append(info.isRuntime(en.getKey()) ? " (runtime)" : " (fixed)").append('\n');
        }
        return b.toString();
    }
}
