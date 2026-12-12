package com.elchanan.smarthome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Reopens the dashboard right after this app was updated. Android 10+ lets a background app start an
 * activity only with "display over other apps", which the settings screen asks for once; without it
 * the start is refused and the app simply stays closed, as before.
 */
public class RelaunchReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        MainActivity.startLog(ctx);
        String action = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if (!boot && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        // Alarms are lost on reboot and on update: set the quiet-hours wake-up again first.
        try {
            QuietWakeReceiver.schedule(ctx);
        } catch (RuntimeException ignored) {
            // Must never keep the dashboard from reopening.
        }
        // After a reboot only a locked (admin code set) tablet reopens by itself: a restart must not be a way out.
        if (boot && ctx.getSharedPreferences("smarthome", Context.MODE_PRIVATE).getString("admin_pin", "").isEmpty()) return;
        Intent open = new Intent(ctx, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            ctx.startActivity(open);
        } catch (Exception ignored) {
            // Blocked by the system: the user opens the app by hand.
        }
    }
}
