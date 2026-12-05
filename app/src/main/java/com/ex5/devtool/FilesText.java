package com.ex5.devtool;

import java.util.List;

/** Plain words for the Files page (design/ui/v4/files.html). Pure, no Android types. */
public final class FilesText {
    private FilesText() {}

    /** "Car storage › Download › Old" from the root's label and the path below it ("" = the root itself). */
    public static String crumb(String rootLabel, String relative) {
        StringBuilder b = new StringBuilder(rootLabel);
        if (relative != null) for (String part : relative.split("/")) if (!part.isEmpty()) b.append(" \u203a ").append(part);
        return b.toString();
    }

    /** Last part of the breadcrumb: the folder the list shows ("Download", or the root's label at the top). */
    public static String folderName(String rootLabel, String relative) {
        if (relative == null) return rootLabel;
        String[] parts = relative.split("/");
        for (int i = parts.length - 1; i >= 0; i--) if (!parts[i].isEmpty()) return parts[i];
        return rootLabel;
    }

    /** Header sentence: "7 items in Download · Wi-Fi sharing is off". */
    public static String status(int shown, String folder, boolean apkOnly, boolean readable, boolean sharing) {
        String share = "Wi-Fi sharing is " + (sharing ? "on" : "off");
        String what;
        if (!readable) what = "Cannot read " + folder;
        else if (shown == 0) what = apkOnly ? "No APK files in " + folder : folder + " is empty";
        else if (apkOnly) what = shown + (shown == 1 ? " APK file in " : " APK files in ") + folder;
        else what = shown + (shown == 1 ? " item in " : " items in ") + folder;
        return what + " \u00b7 " + share;
    }

    /** The name to show for an app: its label, or the package name when the label is missing or blank. */
    public static String appName(String label, String pkg) {
        return label == null || label.trim().isEmpty() ? pkg : label.trim();
    }

    /**
     * One human line for a selected APK: "Update for Catfish Battery · 1.6.3 on the car → 1.6.4 · 18.2 MB".
     * cmp is {@link ApkInstall#compare} ("update", "same", "downgrade") or null when the app is not on the car;
     * name null = the archive could not be read.
     */
    public static String apkLine(String name, String version, String carVersion, String cmp, String size) {
        if (name == null) return "Unreadable APK \u00b7 " + size;
        String v = version == null ? "?" : version;
        if (cmp == null) return "New app \u00b7 " + name + " " + v + " \u00b7 " + size;
        String cur = carVersion == null ? "?" : carVersion;
        switch (cmp) {
            case "update": return "Update for " + name + " \u00b7 " + cur + " on the car \u2192 " + v + " \u00b7 " + size;
            case "same": return name + " " + v + " \u00b7 same version as on the car \u00b7 " + size;
            default: return "Older than the car's " + name + " \u00b7 " + cur + " on the car \u2192 " + v + " \u00b7 " + size;
        }
    }

    /** Chip on the install confirm: Update, Reinstall, Downgrade or New app. */
    public static String outcome(String cmp) {
        if (cmp == null) return "New app";
        switch (cmp) {
            case "update": return "Update";
            case "same": return "Reinstall";
            default: return "Downgrade";
        }
    }

    /** "Catfish Battery 1.6.3 → 1.6.4" (on the car already) or "Catfish Battery 1.6.4" (new). */
    public static String versionStep(String name, String version, String carVersion) {
        String v = version == null ? "?" : version;
        return carVersion == null ? name + " " + v : name + " " + carVersion + " \u2192 " + v;
    }

    /** A full "AA:BB:..." fingerprint broken into lines of {@code perLine} bytes, so all of it stays readable. */
    public static String splitFingerprint(String fp, int perLine) {
        if (fp == null) return null;
        String[] bytes = fp.split(":");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) b.append(i % perLine == 0 ? "\n" : ":");
            b.append(bytes[i]);
        }
        return b.toString();
    }

    /** Downloads and uploads among the share's event lines ("↓ name …", "↑ name …"); failed uploads do not count. */
    public static int[] shareCounts(List<String> events) {
        int down = 0, up = 0;
        for (String e : events) {
            if (e.startsWith("\u2193 ")) down++;
            else if (e.startsWith("\u2191 ")) up++;
        }
        return new int[] {down, up};
    }

    /** "2 downloads, 1 upload so far" / "No downloads yet". */
    public static String shareSummary(int down, int up) {
        if (down == 0 && up == 0) return "No downloads yet";
        return down + (down == 1 ? " download, " : " downloads, ") + up + (up == 1 ? " upload so far" : " uploads so far");
    }
}
