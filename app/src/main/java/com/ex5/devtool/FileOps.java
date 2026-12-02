package com.ex5.devtool;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** File helpers shared by the Files page, the Wi-Fi share server and the APK installer. No Android APIs. */
public final class FileOps {
    private FileOps() {}

    /** True when {@code file} is {@code root} or below it, after resolving "..", symlinks and the like. */
    public static boolean isInside(File root, File file) {
        try {
            String r = root.getCanonicalPath();
            String f = file.getCanonicalPath();
            return f.equals(r) || f.startsWith(r.endsWith(File.separator) ? r : r + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    /** Resolves a client-supplied relative path under root, or null when it escapes root. */
    public static File resolve(File root, String relative) {
        String rel = relative == null ? "" : relative.replace('\\', '/');
        while (rel.startsWith("/")) rel = rel.substring(1);
        File f = rel.isEmpty() ? root : new File(root, rel);
        return isInside(root, f) ? f : null;
    }

    /** Path of file relative to root with '/' separators ("" for root itself). */
    public static String relative(File root, File file) throws IOException {
        String r = root.getCanonicalPath(), f = file.getCanonicalPath();
        if (f.equals(r)) return "";
        return f.substring(r.length() + 1).replace(File.separatorChar, '/');
    }

    /** Uploaded file names: base name only, no control or path characters, never empty or hidden-dot-only. */
    public static String safeName(String name) {
        String n = name == null ? "" : name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        StringBuilder b = new StringBuilder();
        for (char c : n.toCharArray()) b.append(c < 32 || "<>:\"|?*".indexOf(c) >= 0 ? '_' : c);
        n = b.toString().trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = "file";
        return n.length() > 150 ? n.substring(n.length() - 150) : n;
    }

    /** "name.apk" -> "name (2).apk" until free. */
    public static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
    }

    /** Folders first, then files, case-insensitive by name. Unreadable folder -> empty list. */
    public static List<File> list(File dir) {
        File[] items = dir.listFiles();
        if (items == null) return new ArrayList<>();
        List<File> out = new ArrayList<>(Arrays.asList(items));
        Collections.sort(out, (a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1)
                : a.getName().compareToIgnoreCase(b.getName()));
        return out;
    }

    public static boolean isApk(File f) { return f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".apk"); }

    /** The Files page "APK only" filter: folders (to keep browsing) plus *.apk files, order kept. */
    public static List<File> apkOnly(List<File> items) {
        List<File> out = new ArrayList<>();
        for (File f : items) if (f.isDirectory() || isApk(f)) out.add(f);
        return out;
    }

    public static int countApks(List<File> items) {
        int n = 0;
        for (File f : items) if (isApk(f)) n++;
        return n;
    }

    public static String size(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int u = -1;
        do { v /= 1024; u++; } while (v >= 1024 && u < units.length - 1);
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s", v, units[u]);
    }

    /** APK files up to {@code depth} folders below each root, newest first, at most {@code limit}. */
    public static List<File> findApks(List<File> roots, int depth, int limit) {
        List<File> found = new ArrayList<>();
        for (File r : roots) walk(r, depth, found, limit);
        // roots can nest (the share inbox lives inside car storage): keep each real file once
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<File> out = new ArrayList<>();
        for (File f : found) {
            String key;
            try { key = f.getCanonicalPath(); } catch (IOException e) { key = f.getAbsolutePath(); }
            if (seen.add(key)) out.add(f);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    private static void walk(File dir, int depth, List<File> out, int limit) {
        File[] items = dir.listFiles();
        if (items == null || out.size() >= limit * 4) return;
        for (File f : items) {
            if (isApk(f)) out.add(f);
            else if (depth > 0 && f.isDirectory() && !f.getName().startsWith(".") && !f.getName().equals("Android")) walk(f, depth - 1, out, limit);
        }
    }

    /** Copies a file or a whole folder into destDir (never onto itself or into its own subtree). Returns the new path. */
    public static File copyInto(File src, File destDir) throws IOException {
        if (src.isDirectory() && isInside(src, destDir)) throw new IOException("cannot copy a folder into itself");
        File dest = unique(destDir, src.getName());
        copy(src, dest);
        return dest;
    }

    private static void copy(File src, File dest) throws IOException {
        if (src.isDirectory()) {
            if (!dest.mkdirs() && !dest.isDirectory()) throw new IOException("cannot create " + dest);
            File[] items = src.listFiles();
            if (items != null) for (File f : items) copy(f, new File(dest, f.getName()));
            return;
        }
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
            pipe(in, out, Long.MAX_VALUE);
        }
        dest.setLastModified(src.lastModified());
    }

    /** Deletes a file or a folder tree. Returns false if anything could not be removed. */
    public static boolean deleteTree(File f) {
        boolean ok = true;
        if (f.isDirectory() && !isSymlink(f)) {
            File[] items = f.listFiles();
            if (items != null) for (File c : items) ok &= deleteTree(c);
        }
        return f.delete() && ok;
    }

    private static boolean isSymlink(File f) {
        try { return !f.getCanonicalFile().equals(f.getAbsoluteFile()); } catch (IOException e) { return true; }
    }

    /** Copies up to max bytes; returns the count copied. */
    public static long pipe(InputStream in, OutputStream out, long max) throws IOException {
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        while (total < max) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, max - total));
            if (n < 0) break;
            out.write(buf, 0, n);
            total += n;
        }
        return total;
    }
}
