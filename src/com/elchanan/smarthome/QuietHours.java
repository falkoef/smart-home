package com.elchanan.smarthome;

import java.util.Calendar;

/**
 * Pure schedule logic for the "quiet hours" (screen off at night): a daily window given in minutes since
 * midnight, which may wrap past midnight (23:00 to 06:00). from == to is an empty window (never quiet).
 * Uses Calendar (not java.time: minSdk 24) and wall-clock fields, so a daylight-saving day still lands on the right clock time.
 */
final class QuietHours {
    private QuietHours() {
    }

    static boolean isQuiet(int from, int to, long now) {
        if (from == to) return false;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        return from < to ? (m >= from && m < to) : (m >= from || m < to);
    }

    /** The first moment strictly after {@code now} at which the clock shows minute-of-day {@code minute}. */
    static long next(int minute, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.set(Calendar.HOUR_OF_DAY, minute / 60);
        c.set(Calendar.MINUTE, minute % 60);
        if (c.getTimeInMillis() <= now) {
            c.add(Calendar.DAY_OF_MONTH, 1);
            c.set(Calendar.HOUR_OF_DAY, minute / 60);
            c.set(Calendar.MINUTE, minute % 60);
        }
        return c.getTimeInMillis();
    }

    /** The next time the state flips (start or end of the window), or -1 for an empty window. */
    static long nextChange(int from, int to, long now) {
        if (from == to) return -1;
        return Math.min(next(from, now), next(to, now));
    }

    static String fmt(int minute) {
        return String.format(java.util.Locale.US, "%02d:%02d", minute / 60, minute % 60);
    }
}
