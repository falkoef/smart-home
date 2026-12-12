package com.elchanan.smarthome;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/**
 * Wakes the tablet at the end of the quiet hours. The alarm is an "alarm clock" (setAlarmClock): the system
 * fires it on time even in Doze. On firing, a short wake lock turns the screen on and the dashboard is brought
 * back to the front with {@link #EXTRA_WAKE}, so its window also turns the screen on and shows over the lock screen. The next day's alarm is set right away; reboots and
 * updates are covered by {@link RelaunchReceiver}, a settings change and every start by {@link #schedule}.
 */
public class QuietWakeReceiver extends BroadcastReceiver {
    private static final int REQ_DAILY = 71, REQ_TEST = 72;
    private static final String EXTRA_TEST = "test";
    /** Delay of the "wake-up test" in settings. */
    static final long TEST_MS = 2 * 60_000;
    /** On the activity intent: this start is the wake-up, so the window turns the screen on and shows over the lock screen. */
    static final String EXTRA_WAKE = "quiet_wake";
    /** Plain "smarthome" prefs (not the UiStore schema): when the alarm last fired, for the settings card. */
    static final String PREF_LAST = "quiet_last_fire", PREF_LAST_TEST = "quiet_last_test";
    /** When the dashboard last got the wake-up start, and why the start failed (empty when it worked). */
    static final String PREF_WAKE_UI = "quiet_last_wake_ui", PREF_START_ERR = "quiet_start_err";

    /** (Re)sets the daily wake-up from the saved settings, or cancels it when quiet hours are off. */
    static void schedule(Context ctx) {
        Context app = ctx.getApplicationContext();
        UiStore st = new UiStore(app);
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = alarmIntent(app, REQ_DAILY, false);
        if (!st.quietOn || st.quietFrom == st.quietTo) {
            am.cancel(pi);
            return;
        }
        set(app, am, QuietHours.next(st.quietTo, System.currentTimeMillis()), pi);
    }

    /** One wake-up in {@link #TEST_MS}, to try it with the screen off. Returns the planned time. */
    static long scheduleTest(Context ctx) {
        Context app = ctx.getApplicationContext();
        AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        long at = System.currentTimeMillis() + TEST_MS;
        if (am != null) set(app, am, at, alarmIntent(app, REQ_TEST, true));
        return at;
    }

    /** True when the system lets this app set exact alarms (always before Android 12). */
    static boolean exactAllowed(Context ctx) {
        if (android.os.Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** Never throws: without the exact-alarm permission it falls back to an inexact alarm (may come a few minutes late). */
    private static void set(Context app, AlarmManager am, long at, PendingIntent pi) {
        try {
            if (exactAllowed(app)) {
                // The "show" intent is what the system opens from its alarm UI; it just opens the dashboard.
                PendingIntent show = PendingIntent.getActivity(app, 0, new Intent(app, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), pi);
                return;
            }
        } catch (RuntimeException ignored) {
            // SecurityException on some builds: fall through to the inexact alarm.
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (RuntimeException ignored) {
        }
    }

    private static PendingIntent alarmIntent(Context app, int req, boolean test) {
        Intent i = new Intent(app, QuietWakeReceiver.class).putExtra(EXTRA_TEST, test);
        return PendingIntent.getBroadcast(app, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onReceive(Context ctx, Intent intent) {
        MainActivity.startLog(ctx);
        boolean test = intent.getBooleanExtra(EXTRA_TEST, false);
        if (!test) schedule(ctx); // tomorrow's alarm first, so a failure below never loses it
        try { // the test under its own key: a test the evening before must not look like this morning's wake-up
            ctx.getSharedPreferences("smarthome", Context.MODE_PRIVATE).edit()
                    .putLong(test ? PREF_LAST_TEST : PREF_LAST, System.currentTimeMillis()).apply();
        } catch (RuntimeException ignored) {
        }
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            // Turns the screen on from the background (newer Android may ignore it: the activity also asks, see EXTRA_WAKE).
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP
                    | PowerManager.ON_AFTER_RELEASE, "smarthome:quietWake").acquire(15_000);
        } catch (RuntimeException ignored) {
        }
        try {
            ctx.startActivity(new Intent(ctx, MainActivity.class)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .putExtra(EXTRA_WAKE, true)
                    // SINGLE_TOP: the dashboard is usually already on top; without it the task is only brought to
                    // front and the intent (with EXTRA_WAKE) never reaches onNewIntent.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            startError(ctx, "");
        } catch (RuntimeException e) {
            startError(ctx, e.getClass().getSimpleName());
            // Blocked from the background: the screen is on anyway and the app is usually still in front.
        }
    }

    private static void startError(Context ctx, String err) {
        try {
            ctx.getSharedPreferences("smarthome", Context.MODE_PRIVATE).edit().putString(PREF_START_ERR, err).apply();
        } catch (RuntimeException ignored) {
        }
    }
}
