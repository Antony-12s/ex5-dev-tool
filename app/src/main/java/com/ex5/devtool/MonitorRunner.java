package com.ex5.devtool;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * Takes one "who talks to adbd" sample through GMW (root writes a report into this app's own files dir), then logs
 * restarts and new/heavy clients to History. Read-only on the car. Call from a worker thread.
 */
final class MonitorRunner {
    private static final String PREFS = "devtool_monitor";
    private static final long MIN_GAP_MS = 8_000;
    private static long lastRunMs;

    private MonitorRunner() {}

    static synchronized void sample(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastRunMs < MIN_GAP_MS) return;
        lastRunMs = now;
        File dir = c.getExternalFilesDir(null);
        if (dir == null) return;
        int user = android.os.Process.myUid() / 100000;
        File report = new File(dir, "monitor.txt");
        String path = "/data/media/" + user + "/Android/data/" + c.getPackageName() + "/files/monitor.txt";
        String command = AdbMonitor.command(path);
        if (command == null) return;
        report.delete();
        try {
            if (!GmwClient.send(command)) return;
        } catch (Exception e) {
            return; // GMW down: nothing to sample, and the header already says so
        }
        AdbMonitor.Sample sample = null;
        for (int i = 0; i < 12 && sample == null; i++) {
            try { Thread.sleep(250); } catch (InterruptedException e) { return; }
            try {
                if (report.exists()) sample = AdbMonitor.parse(new String(Files.readAllBytes(report.toPath()), "UTF-8"));
            } catch (Exception ignored) { }
        }
        if (sample == null) return;
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AdbMonitor.State state = new AdbMonitor.State();
        state.adbdPid = p.getInt("pid", 0);
        state.signature = p.getString("sig", "");
        state.lastSummaryMs = p.getLong("last", 0);
        List<String> lines = AdbMonitor.events(state, sample, now);
        p.edit().putInt("pid", state.adbdPid).putString("sig", state.signature).putLong("last", state.lastSummaryMs).apply();
        for (String line : lines) History.add(c, "⚑ " + line);
    }
}
