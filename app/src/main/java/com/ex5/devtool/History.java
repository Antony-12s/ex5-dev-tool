package com.ex5.devtool;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Last 200 enable/disable events, newest first, in app preferences. */
final class History {
    private static final String KEY = "history";
    private static final int MAX = 200;

    private History() {}

    static synchronized void add(Context c, String line) {
        SharedPreferences prefs = c.getSharedPreferences(AdbSession.PREFS, Context.MODE_PRIVATE);
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        List<String> lines = new ArrayList<>();
        lines.add(stamp + " · " + line);
        String old = prefs.getString(KEY, "");
        if (!old.isEmpty()) for (String s : old.split("\n")) lines.add(s);
        if (lines.size() > MAX) lines = lines.subList(0, MAX);
        prefs.edit().putString(KEY, String.join("\n", lines)).apply();
    }

    static synchronized void clear(Context c) {
        c.getSharedPreferences(AdbSession.PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }

    static String read(Context c) {
        return c.getSharedPreferences(AdbSession.PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }
}
