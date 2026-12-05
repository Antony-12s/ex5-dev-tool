package com.ex5.devtool;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Function;

/**
 * Drives one self-exiting root stats script (System or Tasks page) through GMW. While the page is visible the app
 * calls {@link #beat()} about once a second: it rewrites the heartbeat file, starts the script only when no fresh
 * report exists (never one process per second), and returns a new report text. When the page hides, beats stop and
 * the script exits by itself within ~5 s. Call from a worker thread.
 */
final class StatsRunner {
    private static final long STALE_MS = 4_000;
    private static final long RESTART_GAP_MS = 8_000;

    private final Context context;
    private final String reportName, heartbeatName;
    private final Function<String, String> commandForDir;
    private long lastStartMs;
    private String lastText;
    volatile String error;   // why no report is coming, null when fine

    StatsRunner(Context context, String reportName, String heartbeatName, Function<String, String> commandForDir) {
        this.context = context.getApplicationContext();
        this.reportName = reportName;
        this.heartbeatName = heartbeatName;
        this.commandForDir = commandForDir;
    }

    /** Root-side path of this app's external files dir (the same dir the app sees through getExternalFilesDir). */
    String rootDir() {
        int user = android.os.Process.myUid() / 100000;
        return "/data/media/" + user + "/Android/data/" + context.getPackageName() + "/files";
    }

    /** Touch the heartbeat, start the script if needed, and return the report when it changed (else null). */
    synchronized String beat() {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) { error = "no app files dir"; return null; }
        long now = System.currentTimeMillis();
        try (FileOutputStream out = new FileOutputStream(new File(dir, heartbeatName))) {
            out.write(String.valueOf(now / 1000).getBytes(StandardCharsets.US_ASCII));
        } catch (Exception e) {
            error = "cannot write heartbeat";
            return null;
        }
        File report = new File(dir, reportName);
        boolean fresh = report.exists() && now - report.lastModified() <= STALE_MS;
        if (!fresh && now - lastStartMs > RESTART_GAP_MS) {
            lastStartMs = now;
            String command = commandForDir.apply(rootDir());
            try {
                if (command == null) error = "unsafe path";
                else if (!GmwClient.sendRead(command)) error = "GMW refused";
                else error = null;
            } catch (Exception e) {
                error = "GMW not reachable";
            }
        }
        if (!fresh) return null;
        try {
            String text = new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8);
            if (text.equals(lastText)) return null;
            lastText = text;
            error = null;
            return text;
        } catch (Exception e) {
            return null;
        }
    }

    /** Page hidden: forget the last text so the next visit starts clean (the script stops on its own). */
    synchronized void reset() { lastText = null; }

    /** Text of a one-shot side report (e.g. du sizes), only if written at or after sinceMs; else null. */
    String readSide(String name, long sinceMs) {
        File dir = context.getExternalFilesDir(null);
        if (dir == null) return null;
        File f = new File(dir, name);
        try {
            if (!f.exists() || f.lastModified() < sinceMs) return null;
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }
}
