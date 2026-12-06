package com.elchanan.smarthome;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Motzei Shabbat (end of Shabbat) in Tel Aviv, computed offline with the NOAA solar algorithm: the moment the
 * sun is 8.5 degrees below the horizon (the "tzeit" most Israeli calendars and Hebcal use). Pure Java, no Android.
 * Only java.util (the app supports API 24, before java.time).
 */
final class Shabbat {
    static final double LAT = 32.0853, LON = 34.7818, DEPRESSION = 8.5;
    static final TimeZone TZ = TimeZone.getTimeZone("Asia/Jerusalem");

    private Shabbat() {}

    static final long AFTER_MS = 30 * 60_000L;

    /**
     * What to show next to the clock: from Saturday 00:00 "צאת השבת HH:mm"; from the end of Shabbat for half an hour
     * "השבת יצאה"; otherwise null.
     */
    static String text(long nowMs) {
        String end = endLabel(nowMs);
        if (end == null) return null;
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(nowMs);
        long endMs = endMs(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        if (nowMs < endMs) return "צאת השבת \u2066" + end + "\u2069";
        if (nowMs < endMs + AFTER_MS) return "השבת יצאה";
        return null;
    }

    /** "HH:mm" of the end of Shabbat if {@code nowMs} falls on a Saturday in Tel Aviv, else null. */
    static String endLabel(long nowMs) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(nowMs);
        if (c.get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY) return null;
        long end = endMs(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        c.setTimeInMillis(end + 30_000); // to the nearest minute
        return String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** Epoch ms when the sun is {@link #DEPRESSION} degrees below the horizon on that (Tel Aviv) evening. */
    static long endMs(int year, int month, int day) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.clear();
        c.set(year, month, day, 12, 0, 0);
        long noon = c.getTimeInMillis();
        double minutes = 18 * 60; // first guess (UTC minutes of the day), refined twice
        double utcMidnight = noon - 12 * 3600_000L + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET);
        for (int i = 0; i < 3; i++) minutes = solarMinutes(utcMidnight + minutes * 60_000.0, 90 + DEPRESSION);
        return Math.round(utcMidnight + minutes * 60_000.0);
    }

    /** UTC minutes after UTC-midnight of the evening time when the sun reaches the given zenith (NOAA). */
    private static double solarMinutes(double epochMs, double zenithDeg) {
        double jd = epochMs / 86400000.0 + 2440587.5;
        double t = (jd - 2451545.0) / 36525.0;
        double l0 = Math.toRadians((280.46646 + t * (36000.76983 + t * 0.0003032)) % 360);
        double m = Math.toRadians(357.52911 + t * (35999.05029 - 0.0001537 * t));
        double e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t);
        double eps0 = 23 + (26 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60) / 60;
        double eps = Math.toRadians(eps0 + 0.00256 * Math.cos(Math.toRadians(125.04 - 1934.136 * t)));
        double y = Math.tan(eps / 2); y *= y;
        double eqTime = 4 * Math.toDegrees(y * Math.sin(2 * l0) - 2 * e * Math.sin(m)
                + 4 * e * y * Math.sin(m) * Math.cos(2 * l0) - 0.5 * y * y * Math.sin(4 * l0)
                - 1.25 * e * e * Math.sin(2 * m));
        double c = (1.914602 - t * (0.004817 + 0.000014 * t)) * Math.sin(m)
                + (0.019993 - 0.000101 * t) * Math.sin(2 * m) + 0.000289 * Math.sin(3 * m);
        double trueLong = Math.toDegrees(l0) + c;
        double omega = 125.04 - 1934.136 * t;
        double app = Math.toRadians(trueLong - 0.00569 - 0.00478 * Math.sin(Math.toRadians(omega)));
        double decl = Math.asin(Math.sin(eps) * Math.sin(app));
        double lat = Math.toRadians(LAT);
        double ha = Math.toDegrees(Math.acos(Math.cos(Math.toRadians(zenithDeg)) / (Math.cos(lat) * Math.cos(decl))
                - Math.tan(lat) * Math.tan(decl)));
        double minutes = 720 - 4 * (LON - ha) - eqTime; // sunset-side: longitude east is positive
        return minutes;
    }
}
