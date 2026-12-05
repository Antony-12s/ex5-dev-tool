package com.ex5.devtool;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires when the auto-off alarm goes off: closes wireless ADB through GMW and records it. */
public class AutoOffReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final PendingResult result = goAsync();
        new Thread(() -> {
            try {
                // A stale alarm (deadline cleared or moved by the user) must not close a session.
                if (!AutoOff.isDue(AdbSession.deadline(app), System.currentTimeMillis())) return;
                boolean accepted = false;
                String error = null;
                try {
                    accepted = GmwClient.send(WirelessAdb.disableCommand());
                } catch (Exception e) {
                    error = e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                boolean verified = false;
                for (int i = 0; accepted && i < 20 && !verified; i++) {
                    try { Thread.sleep(300); } catch (InterruptedException e) { break; }
                    verified = !GmwClient.isListening(GmwClient.HOST, WirelessAdb.PORT, 400);
                }
                if (verified) {
                    AdbSession.stop(app);
                    WatchdogReceiver.onSessionStop(app);
                    History.add(app, "off · timer expired (" + AutoOff.label(AdbSession.minutes(app)) + ")");
                    KeepAwakeRunner.stop(app, KeepAwake.Stop.ADB_OFF);   // ADB off ends keep awake: Parking Comfort goes back
                } else {
                    // Leave the deadline in place so the next screen visit still shows ADB is on and pending.
                    History.add(app, "Auto-off failed" + (accepted ? " (unverified)" : " (" + error + ")"));
                }
            } finally {
                result.finish();
            }
        }).start();
    }
}
