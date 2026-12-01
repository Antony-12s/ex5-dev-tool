package com.ex5.devtool;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Auto-off bookkeeping for a wireless-ADB session THIS app started. Sessions started elsewhere are never auto-closed. */
final class AdbSession {
    static final String PREFS = "devtool";
    private static final String KEY_MINUTES = "auto_off_minutes";
    private static final String KEY_DEADLINE = "auto_off_deadline";
    static final String ACTION = "com.ex5.devtool.AUTO_OFF";

    private AdbSession() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static int minutes(Context c) { return prefs(c).getInt(KEY_MINUTES, AutoOff.DEFAULT_MINUTES); }

    static void setMinutes(Context c, int minutes) { prefs(c).edit().putInt(KEY_MINUTES, minutes).apply(); }

    /** Epoch ms of the pending auto-off, 0 when none. */
    static long deadline(Context c) { return prefs(c).getLong(KEY_DEADLINE, 0); }

    /** Call after ADB was verified ON by this app: arms the alarm, or clears it when auto-off is "never". */
    static void start(Context c) { arm(c, AutoOff.deadline(System.currentTimeMillis(), minutes(c))); }

    /** Call when ADB is off (turned off here, or found off): forgets the deadline and cancels the alarm. */
    static void stop(Context c) { arm(c, 0); }

    /** After a reboot the alarm is gone but the deadline is still stored: arm it again without restarting the countdown. */
    static void rearm(Context c) { long d = deadline(c); if (d > 0) arm(c, d); }

    /** The user changed the timer while a session is running: restart the countdown from now. */
    static void restartIfRunning(Context c) { if (deadline(c) > 0) start(c); }

    private static void arm(Context c, long deadlineMs) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pending = pending(c);
        alarms.cancel(pending);
        prefs(c).edit().putLong(KEY_DEADLINE, deadlineMs).apply();
        if (deadlineMs <= 0) return;
        // Exact: an inexact alarm was measured drifting by up to ~22 minutes on a 30-minute timer. Android 12+ needs a
        // user-granted permission for exact alarms, so fall back to inexact there (the visible app also self-checks).
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMs, pending);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadlineMs, pending);
        }
    }

    private static PendingIntent pending(Context c) {
        Intent intent = new Intent(ACTION).setClass(c, AutoOffReceiver.class);
        return PendingIntent.getBroadcast(c, 1, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
