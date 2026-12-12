package com.elchanan.smarthome;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Motzei Shabbat / yom tov, candle lighting and sunset in Tel Aviv, computed offline with the NOAA solar algorithm: the moment the
 * sun is 8.5 degrees below the horizon (the "tzeit" most Israeli calendars and Hebcal use). Pure Java, no Android.
 * Only java.util (the app supports API 24, before java.time).
 */
final class Shabbat {
    static final double DEFAULT_LAT = 32.0853, DEFAULT_LON = 34.7818, DEPRESSION = 8.5;
    /** Where the times are computed (default Tel Aviv); see {@link #configure}. Read from the UI and background threads. */
    static volatile double lat = DEFAULT_LAT, lon = DEFAULT_LON;
    static final TimeZone TZ = TimeZone.getTimeZone("Asia/Jerusalem");

    private Shabbat() {}

    static final long AFTER_MS = 30 * 60_000L;

    static final double SUNSET_ZENITH = 90.833;
    /** Minutes before sunset that candles are lit in Tel Aviv (as Hebcal and the local custom). */
    static final int CANDLE_MIN = 20;
    static volatile int candleMin = CANDLE_MIN;

    /** A city for the candle-lighting and nightfall times: coordinates and the local candle-lighting custom. */
    static final class City {
        final String id, name;
        final double lat, lon;
        final int candleMin;

        City(String id, String name, double lat, double lon, int candleMin) {
            this.id = id; this.name = name; this.lat = lat; this.lon = lon; this.candleMin = candleMin;
        }
    }

    static final String DEFAULT_CITY = "tlv";
    static final City[] CITIES = {
            new City("tlv", "תל אביב", 32.0853, 34.7818, 20),
            new City("jlm", "ירושלים", 31.7683, 35.2137, 40),
            new City("hfa", "חיפה", 32.7940, 34.9896, 30),
            new City("bsh", "באר שבע", 31.2530, 34.7915, 20),
            new City("ptk", "פתח תקווה", 32.0840, 34.8878, 20),
            new City("rsh", "ראשון לציון", 31.9730, 34.7925, 20),
            new City("ntn", "נתניה", 32.3215, 34.8532, 20),
            new City("asd", "אשדוד", 31.8014, 34.6435, 20),
            new City("tvr", "טבריה", 32.7959, 35.5310, 30),
            new City("elt", "אילת", 29.5577, 34.9519, 20)};

    static City city(String id) {
        for (City c : CITIES) if (c.id.equals(id)) return c;
        return CITIES[0];
    }

    /**
     * Sets where the times are computed: the city's coordinates, and the minutes before sunset for the candles
     * ({@code candleOverride} 0 = the city's custom, otherwise 10-60). An unknown id means Tel Aviv.
     */
    static void configure(String cityId, int candleOverride) {
        City c = city(cityId);
        lat = c.lat;
        lon = c.lon;
        candleMin = candleOverride >= 10 && candleOverride <= 60 ? candleOverride : c.candleMin;
    }

    private static String ymd(Calendar c) {
        return String.format(Locale.US, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static boolean isChag(String ymd) {
        for (YomTov.Segment s : YomTov.segments(ymd, ymd)) if (s.days.contains(ymd)) return true;
        return false;
    }

    private static boolean isSaturday(String ymd) { return YomTov.weekday(ymd) == Calendar.SATURDAY; }

    private static boolean isRest(String ymd) { return isSaturday(ymd) || isChag(ymd); }

    /** "שבת", "חג" or "שבת והחג" for the rest day {@code ymd}. */
    private static String restName(String ymd, String shabbat, String both, String chag) {
        boolean sat = isSaturday(ymd), c = isChag(ymd);
        return sat && c ? both : sat ? shabbat : chag;
    }

    /**
     * What to show next to the clock. On the last rest day of a run (Saturday and/or yom tov): "צאת השבת HH:mm" /
     * "צאת החג HH:mm" / "צאת השבת והחג HH:mm" all day, then for half an hour "השבת יצאה" / "החג יצא". On the day
     * before a Shabbat or a yom tov: "כניסת שבת HH:mm · שקיעה HH:mm" until half an hour after sunset. Otherwise null.
     */
    static String text(long nowMs) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(nowMs);
        int y = c.get(Calendar.YEAR), mo = c.get(Calendar.MONTH), d = c.get(Calendar.DAY_OF_MONTH);
        String today = ymd(c), tomorrow = YomTov.addDays(today, 1);
        boolean restToday = isRest(today), restTomorrow = isRest(tomorrow);
        if (restToday && !restTomorrow) {
            long endMs = endMs(y, mo, d);
            if (nowMs < endMs) return restName(today, "צאת השבת", "צאת השבת והחג", "צאת החג") + " \u2066" + hhmm(endMs) + "\u2069";
            if (nowMs < endMs + AFTER_MS) return restName(today, "השבת יצאה", "השבת והחג יצאו", "החג יצא");
            return null;
        }
        // Candle lighting: the evening before a Shabbat or a yom tov. A rest day followed by a yom tov (not Shabbat)
        // is lit from an existing flame after nightfall, so nothing is shown.
        if (restTomorrow && (!restToday || isSaturday(tomorrow))) {
            long sunset = timeMs(y, mo, d, SUNSET_ZENITH), candles = sunset - candleMin * 60_000L;
            if (nowMs >= sunset + AFTER_MS) return null;   // stays up for half an hour after sunset
            String what = isSaturday(tomorrow) ? "כניסת שבת" : "כניסת החג";
            return what + " \u2066" + hhmm(candles - 30_000)  /* candle lighting is rounded down, like Hebcal */ + "\u2069 · שקיעה \u2066" + hhmm(sunset) + "\u2069";
        }
        return null;
    }

    /**
     * The whole run of rest days (Saturday and/or yom tov) that {@code nowMs} is in or about to start, as
     * {candle lighting on the evening before its first day, nightfall at the end of its last day}; null when
     * {@code nowMs} is outside it. A run with a yom tov next to Shabbat is one window.
     */
    static long[] restWindow(long nowMs) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(nowMs);
        String today = ymd(c), first = today;
        if (!isRest(today)) {
            if (!isRest(YomTov.addDays(today, 1))) return null;
            first = YomTov.addDays(today, 1);
        }
        for (int i = 0; i < 10 && isRest(YomTov.addDays(first, -1)); i++) first = YomTov.addDays(first, -1);
        String last = first;
        for (int i = 0; i < 10 && isRest(YomTov.addDays(last, 1)); i++) last = YomTov.addDays(last, 1);
        String eve = YomTov.addDays(first, -1);
        long start = timeMs(num(eve, 0, 4), num(eve, 4, 6) - 1, num(eve, 6, 8), SUNSET_ZENITH) - candleMin * 60_000L;
        long end = endMs(num(last, 0, 4), num(last, 4, 6) - 1, num(last, 6, 8));
        return nowMs >= start && nowMs < end ? new long[]{start, end} : null;
    }

    private static int num(String ymd, int from, int to) { return Integer.parseInt(ymd.substring(from, to)); }

    /** "HH:mm" of the end of Shabbat / yom tov if {@code nowMs} is on its last rest day (Tel Aviv), else null. */
    static String endLabel(long nowMs) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(nowMs);
        String today = ymd(c);
        if (!isRest(today) || isRest(YomTov.addDays(today, 1))) return null;
        return hhmm(endMs(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)));
    }

    static String hhmm(long ms) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.setTimeInMillis(ms + 30_000); // to the nearest minute
        return String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** Epoch ms when the sun is {@link #DEPRESSION} degrees below the horizon on that (Tel Aviv) evening. */
    static long endMs(int year, int month, int day) { return timeMs(year, month, day, 90 + DEPRESSION); }

    /** Epoch ms of the evening on which the sun reaches the given zenith angle (90.833 = sunset). */
    static long timeMs(int year, int month, int day, double zenith) { return timeMs(year, month, day, zenith, false); }

    /** Alot hashachar: the sun {@link #DAWN_DEPRESSION} degrees below the horizon on the morning of that (Tel Aviv) day. */
    static long dawnMs(int year, int month, int day) { return timeMs(year, month, day, 90 + DAWN_DEPRESSION, true); }

    static final double DAWN_DEPRESSION = 16.1;

    private static long timeMs(int year, int month, int day, double zenith, boolean morning) {
        Calendar c = Calendar.getInstance(TZ, Locale.US);
        c.clear();
        c.set(year, month, day, 12, 0, 0);
        long noon = c.getTimeInMillis();
        double minutes = morning ? 3 * 60 : 18 * 60; // first guess (UTC minutes of the day), refined twice
        double utcMidnight = noon - 12 * 3600_000L + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET);
        for (int i = 0; i < 3; i++) minutes = solarMinutes(utcMidnight + minutes * 60_000.0, zenith, morning);
        return Math.round(utcMidnight + minutes * 60_000.0);
    }

    /** UTC minutes after UTC-midnight of the evening time when the sun reaches the given zenith (NOAA). */
    private static double solarMinutes(double epochMs, double zenithDeg, boolean morning) {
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
        double latR = Math.toRadians(lat);
        double ha = Math.toDegrees(Math.acos(Math.cos(Math.toRadians(zenithDeg)) / (Math.cos(latR) * Math.cos(decl))
                - Math.tan(latR) * Math.tan(decl)));
        double minutes = 720 - 4 * (lon + (morning ? ha : -ha)) - eqTime; // longitude east is positive; noon -/+ the hour angle
        return minutes;
    }
}
