package com.ex5.devtool;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After the car boots: lets a watched ADB session carry on (alarms do not survive a reboot), or closes it if its timer ran out. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        KeepAwakeRunner.onBoot(app);   // keep awake was running: one check in a minute (ADB off -> Parking Comfort back)
        long deadline = AdbSession.deadline(app);
        switch (Watchdog.bootAction(WatchdogReceiver.enabled(app), WatchdogReceiver.wanted(app), deadline, System.currentTimeMillis())) {
            case RESUME:
                AdbSession.rearm(app);
                WatchdogReceiver.ensureArmed(app);
                History.add(app, "Car booted · watchdog resumed");
                break;
            case EXPIRED:
                History.add(app, "Car booted · auto-off time already passed, closing ADB");
                app.sendBroadcast(new Intent(AdbSession.ACTION).setClass(app, AutoOffReceiver.class));
                break;
            default:
        }
    }
}
