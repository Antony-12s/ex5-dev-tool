package com.ex5.devtool;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keep car awake, Android side: saved state, the root helper runs through GMW, the one top-up alarm. All car logic is
 * in {@link KeepAwake}. Every method that talks to the car blocks: call from a worker thread (receivers use their
 * goAsync thread, the app uses {@link #async}). One lock for the whole class, so app and alarm never write at once.
 *
 * State (prefs "devtool_keepawake"): enabled (the switch, remembered across ADB on/off), duration, active (the app
 * changed Parking Comfort and has not put it back), original (value before the first write), last (value the app
 * wrote last), at (when), next (top-up time, No limit only).
 */
final class KeepAwakeRunner {
    static final String ACTION = "com.ex5.devtool.KEEP_AWAKE";
    private static final String PREFS = "devtool_keepawake";
    private static final long BOOT_CHECK_MS = 60_000;          // after a boot: look once ADB had time to come up
    private static final long STOP_RETRY_GAP_MS = 5 * 60_000;  // a failed put-back is tried again at most this often
    private static final long WAIT_MS = 12_000;                // one bounded wait for the helper's RESULT line
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static volatile boolean working;
    static volatile String lastError;

    private KeepAwakeRunner() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean("enabled", on).putString("stopped", "").apply(); }
    static boolean introSeen(Context c) { return prefs(c).getBoolean("intro", false); }
    static void setIntroSeen(Context c) { prefs(c).edit().putBoolean("intro", true).apply(); }
    static KeepAwake.Duration duration(Context c) { return KeepAwake.duration(prefs(c).getString("duration", null)); }
    static boolean active(Context c) { return prefs(c).getBoolean("active", false); }
    static int lastWritten(Context c) { return prefs(c).getInt("last", -1); }
    static long writtenAt(Context c) { return prefs(c).getLong("at", 0); }
    static long nextTopUp(Context c) { return prefs(c).getLong("next", 0); }
    /** Words of the last stop while the switch stayed on ("car left gear P"), "" when none. */
    static String stopped(Context c) { return prefs(c).getString("stopped", ""); }
    static boolean working() { return working; }

    /** A put-back that failed may be tried again (app tick, app start) only after a gap: never a loop. */
    static boolean stopDue(Context c) {
        return active(c) && !working && System.currentTimeMillis() - prefs(c).getLong("stopTry", 0) > STOP_RETRY_GAP_MS;
    }

    /** Runs {@code work} on the one keep-awake worker; {@code done} (may be null) after it, on that thread. */
    static void async(Runnable work, Runnable done) {
        working = true;
        EXEC.execute(() -> {
            try { work.run(); } finally { working = false; if (done != null) done.run(); }
        });
    }

    // ---- root helper ------------------------------------------------------------------------------------------

    private static String rootDir(Context c) {
        int user = android.os.Process.myUid() / 100000;
        return "/data/media/" + user + "/Android/data/" + c.getPackageName() + "/files";
    }

    /**
     * Runs the helper once as root and returns its RESULT, or null (GMW down, refused, or no result in time). A write
     * is sent with GmwClient.send and never re-sent; a missing ACK still waits for the result, since it may have run.
     */
    private static KeepAwake.Result tool(Context c, String args) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) { lastError = "no app files dir"; return null; }
        String cmd = KeepAwake.command(c.getApplicationInfo().sourceDir, rootDir(c), args);
        if (cmd == null) { lastError = "unsafe command"; return null; }
        File report = new File(dir, KeepAwake.REPORT);
        report.delete();
        try {
            boolean accepted = "get".equals(args) ? GmwClient.sendRead(cmd) : GmwClient.send(cmd);
            if (!accepted) { lastError = "root helper refused"; return null; }
        } catch (java.net.SocketTimeoutException e) {
            // no ACK: the command may still have run, so the result file decides
        } catch (Exception e) {
            lastError = "root helper not reachable";
            return null;
        }
        long end = System.currentTimeMillis() + WAIT_MS;
        while (System.currentTimeMillis() < end) {
            try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
            if (!report.exists()) continue;
            try {
                KeepAwake.Result r = KeepAwake.parse(new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8));
                if (r != null) { lastError = r.ok() ? null : r.reason; return r; }
            } catch (Exception ignored) { }   // not readable until the chmod
        }
        lastError = "no answer from the root helper";
        return null;
    }

    /** Current Parking Comfort value (read only), null when the helper gave no answer. For the dialog text. */
    static synchronized Integer readValue(Context c) {
        KeepAwake.Result r = tool(c, "get");
        return r != null && r.ok() ? r.before : null;
    }

    /** After a write with no result: one read-only look tells whether it landed. Returns the current value or -1. */
    private static int currentValue(Context c) {
        KeepAwake.Result r = tool(c, "get");
        return r != null && r.ok() ? r.before : -1;
    }

    // ---- start / top-up / stop --------------------------------------------------------------------------------

    /**
     * Starts keeping the car awake (ADB just turned on, or the switch turned on with ADB on). The helper checks gear P
     * and reads the battery itself; {@code knownBattery} is the app's own reading (null = unknown).
     */
    static synchronized void start(Context c, Float knownBattery) {
        if (!enabled(c) || active(c)) return;
        KeepAwake.Duration d = duration(c);
        KeepAwake.Result g = tool(c, "get");
        if (g == null || !g.ok()) { History.add(c, "\u2717 Keep awake not started \u00b7 " + lastError); setStopped(c, "could not read Parking Comfort"); return; }
        if (!g.parked()) { History.add(c, "Keep awake not started \u00b7 needs gear P"); setStopped(c, "needs gear P"); return; }
        if (KeepAwake.batteryLow(g.battery) || KeepAwake.batteryLow(knownBattery)) {
            History.add(c, "Keep awake not started \u00b7 " + KeepAwake.Stop.LOW_BATTERY.words);
            setStopped(c, KeepAwake.Stop.LOW_BATTERY.words);
            return;
        }
        if (!KeepAwake.isRestorable(g.before)) {
            History.add(c, "Keep awake not started \u00b7 Parking Comfort has an unknown value (" + g.before + ")");
            setStopped(c, "unknown Parking Comfort value");
            return;
        }
        int original = g.before, target = d.value;
        long now = System.currentTimeMillis();
        // Saved before the write: if the app dies mid-write, the original is still known and can be put back.
        prefs(c).edit().putBoolean("active", true).putInt("original", original).putInt("last", target).putLong("at", now)
                .putLong("next", d.topsUp() ? KeepAwake.nextTopUpAt(now, target) : 0).putString("stopped", "")
                .putLong("stopTry", 0).apply();
        KeepAwake.Result s = tool(c, KeepAwake.setArgs(original, target, true));
        int seen = s != null ? -2 : currentValue(c);   // no result: one read-only look decides
        if (s != null ? s.ok() : seen == target) {
            History.add(c, KeepAwake.keptAwakeLine(target));
            if (d.topsUp()) arm(c, nextTopUp(c));
            return;
        }
        if (s == null && seen == -1) {
            // unknown outcome: stay "active" so the put-back still runs at the end; the alarm re-checks
            History.add(c, "? Keep awake: no result from the root helper");
            if (d.topsUp()) arm(c, now + KeepAwake.RETRY_MS);
            return;
        }
        clearActive(c);
        String why = s != null ? s.reason : lastError;
        History.add(c, "\u2717 Keep awake not started \u00b7 " + why);
        setStopped(c, why);
    }

    /** The top-up alarm (and the check after a boot): ends it when a stop rule holds, else tops up when due. */
    static synchronized void check(Context c) {
        if (!active(c)) { cancel(c); return; }
        if (!enabled(c)) { stopLocked(c, KeepAwake.Stop.SWITCH_OFF); return; }
        boolean adbOn = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 600);
        // a drop the watchdog is reviving is not "ADB off" (same rule as the auto-off deadline)
        if (!adbOn && !WatchdogReceiver.wanted(c)) { stopLocked(c, KeepAwake.Stop.ADB_OFF); return; }
        KeepAwake.Duration d = duration(c);
        if (!d.topsUp()) return;
        long now = System.currentTimeMillis();
        long next = nextTopUp(c);
        if (!KeepAwake.topUpDue(next, now)) { arm(c, next); return; }
        int last = lastWritten(c);
        long end = KeepAwake.endsAt(writtenAt(c), last);
        KeepAwake.Result g = tool(c, "get");
        if (g == null || !g.ok()) { retryOrLog(c, now, end, "could not read Parking Comfort"); return; }
        KeepAwake.Stop why = KeepAwake.stopReason(true, true, g.gearKnown() && !g.parked(), g.battery);
        if (why != KeepAwake.Stop.NONE) { stopLocked(c, why); return; }
        if (g.before != last) {
            clearActive(c);
            History.add(c, "Keep awake ended \u00b7 Parking Comfort was changed on the car (" + KeepAwake.valueLabel(g.before) + ")");
            return;
        }
        int value = KeepAwake.topUpValue(last);
        KeepAwake.Result s = tool(c, KeepAwake.setArgs(last, value, true));
        boolean landed = s != null ? s.ok() : currentValue(c) == value;
        if (landed) {
            long at = System.currentTimeMillis();
            prefs(c).edit().putInt("last", value).putLong("at", at).putLong("next", KeepAwake.nextTopUpAt(at, value)).apply();
            arm(c, nextTopUp(c));
            History.add(c, "\u2713 Keep awake topped up \u00b7 Parking Comfort " + KeepAwake.valueLabel(value));
            return;
        }
        retryOrLog(c, now, end, s != null ? s.reason : lastError);
    }

    private static void retryOrLog(Context c, long now, long end, String why) {
        if (now + KeepAwake.RETRY_MS < end) {
            arm(c, now + KeepAwake.RETRY_MS);
            History.add(c, "\u2717 Keep awake top-up failed \u00b7 " + why + " \u00b7 trying again in 2 min");
        } else {
            History.add(c, "\u2717 Keep awake top-up failed \u00b7 " + why);
        }
    }

    /** Ends keeping awake and puts Parking Comfort back to its original value. Never needs gear P. */
    static synchronized void stop(Context c, KeepAwake.Stop why) { stopLocked(c, why); }

    private static void stopLocked(Context c, KeepAwake.Stop why) {
        cancel(c);
        if (why == KeepAwake.Stop.LEFT_P || why == KeepAwake.Stop.LOW_BATTERY) setStopped(c, why.words);
        if (!active(c)) return;
        prefs(c).edit().putLong("stopTry", System.currentTimeMillis()).apply();
        Integer back = KeepAwake.restoreValue(prefs(c).getInt("original", -1));
        String args = back == null ? null : KeepAwake.restoreArgs(lastWritten(c), back);
        if (args == null) {
            clearActive(c);
            History.add(c, "Keep awake ended \u00b7 Parking Comfort left as is");
            return;
        }
        KeepAwake.Result r = tool(c, args);
        int seen = r != null ? -2 : currentValue(c);
        if ((r != null && r.ok()) || seen == back) {
            clearActive(c);
            History.add(c, KeepAwake.restoredLine(back, why));
        } else if (r != null && r.aborted() && r.before >= 0) {
            clearActive(c);   // someone changed it on the car: their choice stays
            History.add(c, "Keep awake ended \u00b7 Parking Comfort was changed on the car (" + KeepAwake.valueLabel(r.before) + ")");
        } else {
            History.add(c, "\u2717 Parking Comfort not put back yet \u00b7 " + (r != null ? r.reason : lastError) + " \u00b7 will try again");
        }
    }

    /** The user picked another duration. While running it is written now (the caller checked gear P). */
    static synchronized void changeDuration(Context c, KeepAwake.Duration d) {
        prefs(c).edit().putString("duration", d.name()).apply();
        if (!active(c)) return;
        int last = lastWritten(c);
        if (d.value != last) {
            KeepAwake.Result s = tool(c, KeepAwake.setArgs(last, d.value, true));
            boolean landed = s != null ? s.ok() : currentValue(c) == d.value;
            if (!landed) { History.add(c, "\u2717 Keep awake: duration not changed \u00b7 " + (s != null ? s.reason : lastError)); return; }
            prefs(c).edit().putInt("last", d.value).putLong("at", System.currentTimeMillis()).apply();
            History.add(c, KeepAwake.keptAwakeLine(d.value));
        }
        if (d.topsUp()) {
            prefs(c).edit().putLong("next", KeepAwake.nextTopUpAt(writtenAt(c), lastWritten(c))).apply();
            arm(c, nextTopUp(c));
        } else {
            prefs(c).edit().putLong("next", 0).apply();
            cancel(c);
        }
    }

    // ---- boot, app start ------------------------------------------------------------------------------------

    /** After a boot the alarm is gone: one check a minute later puts Parking Comfort back if ADB did not come up. */
    static void onBoot(Context c) {
        if (active(c)) arm(c, System.currentTimeMillis() + BOOT_CHECK_MS);
    }

    /** App opened: re-arm a lost top-up alarm (app update, force stop). */
    static void ensureArmed(Context c) {
        if (active(c) && duration(c).topsUp() && nextTopUp(c) > 0) arm(c, Math.max(nextTopUp(c), System.currentTimeMillis() + 5_000));
    }

    // ---- state + alarm ----------------------------------------------------------------------------------------

    private static void clearActive(Context c) {
        prefs(c).edit().putBoolean("active", false).remove("original").remove("last").remove("at").putLong("next", 0).apply();
        cancel(c);
    }

    private static void setStopped(Context c, String words) {
        if (enabled(c)) prefs(c).edit().putString("stopped", words == null ? "" : words).apply();
    }

    private static void arm(Context c, long at) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pending = pending(c);
        alarms.cancel(pending);
        if (at <= 0) return;
        // Same style as AdbSession: exact while idle when allowed, otherwise the inexact fallback.
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        }
    }

    private static void cancel(Context c) {
        ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(pending(c));
    }

    private static PendingIntent pending(Context c) {
        Intent intent = new Intent(ACTION).setClass(c, KeepAwakeReceiver.class);
        return PendingIntent.getBroadcast(c, 3, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
