package com.ex5.devtool;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Keeps a wireless-ADB session THIS app started from dropping. Every CHECK_INTERVAL_MS it probes 127.0.0.1:5566
 * and, after two misses, re-sends the enable command through GMW. Off by default. Armed only by the app's own ON;
 * the owner's OFF and the auto-off timer disarm it. Not re-armed after a reboot: the next ON from the app arms it again.
 */
public class WatchdogReceiver extends BroadcastReceiver {
    static final String ACTION = "com.ex5.devtool.WATCHDOG";
    private static final String PREFS = "devtool_watchdog";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_WATCHED = "watched";
    private static final String KEY_DOWN = "down_checks";
    private static final String KEY_LAST_REVIVE = "last_revive";

    // No private constructor: Android instantiates receivers reflectively and crashes on a private one.

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean enabled(Context c) { return prefs(c).getBoolean(KEY_ENABLED, false); }

    /** True while a session the app started is being guarded. Auto-off and the timer's expiry use this too. */
    static boolean wanted(Context c) { return prefs(c).getBoolean(KEY_WATCHED, false); }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        if (!on) onSessionStop(c);
    }

    /** The app verified ADB ON: guard it if the watchdog is enabled. */
    static void onSessionStart(Context c) {
        if (!enabled(c)) return;
        prefs(c).edit().putBoolean(KEY_WATCHED, true).putInt(KEY_DOWN, 0).putLong(KEY_LAST_REVIVE, 0).apply();
        arm(c);
    }

    /** Re-arms the check chain if its alarm was lost (app update, force stop, crash). Called when the app opens. */
    static void ensureArmed(Context c) {
        if (enabled(c) && wanted(c)) arm(c);
    }

    /** ADB turned off by the owner, or by auto-off: stop guarding. */
    static void onSessionStop(Context c) {
        prefs(c).edit().putBoolean(KEY_WATCHED, false).apply();
        alarms(c).cancel(pending(c));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final PendingResult result = goAsync();
        new Thread(() -> {
            try {
                checkOnce(app);
            } finally {
                result.finish();
            }
        }).start();
    }

    private static void checkOnce(Context app) {
        if (!enabled(app) || !wanted(app)) return;
        SharedPreferences p = prefs(app);
        boolean listening = GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 400);
        MonitorRunner.sample(app);
        int down = Watchdog.nextDownChecks(p.getInt(KEY_DOWN, 0), listening);
        long now = System.currentTimeMillis();
        long last = p.getLong(KEY_LAST_REVIVE, 0);
        if (Watchdog.shouldRevive(true, listening, down, now, last)) {
            boolean accepted = false;
            String error = null;
            try {
                accepted = GmwClient.send(WirelessAdb.enableCommand());
            } catch (Exception e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            p.edit().putLong(KEY_LAST_REVIVE, now).putInt(KEY_DOWN, 0).apply();
            History.add(app, accepted
                    ? "ADB dropped · watchdog re-sent enable via GMW"
                    : "ADB dropped · watchdog could not send (" + error + ")");
        } else {
            p.edit().putInt(KEY_DOWN, down).apply();
        }
        arm(app);
    }

    private static void arm(Context c) {
        AlarmManager alarms = alarms(c);
        PendingIntent pending = pending(c);
        long at = System.currentTimeMillis() + Watchdog.CHECK_INTERVAL_MS;
        // Exact while idle; Android 12+ may refuse exact alarms, then the check simply runs a little late.
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
        }
    }

    private static AlarmManager alarms(Context c) { return (AlarmManager) c.getSystemService(Context.ALARM_SERVICE); }

    private static PendingIntent pending(Context c) {
        Intent intent = new Intent(ACTION).setClass(c, WatchdogReceiver.class);
        return PendingIntent.getBroadcast(c, 2, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
