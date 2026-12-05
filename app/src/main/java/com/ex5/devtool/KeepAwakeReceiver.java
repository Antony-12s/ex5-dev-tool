package com.ex5.devtool;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The one keep-awake alarm: tops up Parking Comfort when due, or ends it (and puts it back) when a stop rule holds. */
public class KeepAwakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!KeepAwakeRunner.ACTION.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final PendingResult result = goAsync();
        new Thread(() -> {
            try {
                KeepAwakeRunner.check(app);
            } finally {
                result.finish();
            }
        }).start();
    }
}
