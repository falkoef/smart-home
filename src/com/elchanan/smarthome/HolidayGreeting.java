package com.elchanan.smarthome;

import java.util.Calendar;

/**
 * The greeting for a Jewish holiday day (Israel), for the screen saver: "יום שלישי של חנוכה" / "חנוכה שמח".
 * The Hebrew date is computed offline (fixed arithmetic calendar), so nothing depends on the network.
 * Chol hamoed counts as a holiday day; holidays whose date moves (Yom Haatzmaut) and fasts are left out.
 * Pure Java, only java.util (the app supports API 24, before java.time).
 */
public final class HolidayGreeting {
    private HolidayGreeting() {}

    /** A greeting: the title line (null when the day has no ordinal) and the wish. {@code candles} = Hanukkah day, else 0. */
    public static final class Result {
        public final String title, wish;
        public final int candles;

        Result(String title, String wish, int candles) {
            this.title = title;
            this.wish = wish;
            this.candles = candles;
        }
    }

    private static final String[] ORD = {"", "ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שביעי", "שמיני"};

    /** Month numbers as in the Hebrew calendar's civil order from Tishrei (1) in a non-leap year. */
    static final int TISHREI = 1, CHESHVAN = 2, KISLEV = 3, TEVET = 4, SHEVAT = 5, ADAR = 6, NISAN = 7, IYAR = 8,
            SIVAN = 9;

    /** The greeting for a Gregorian date (month 1..12), or null on an ordinary day. */
    public static Result forDate(int year, int month, int day) {
        int[] h = hebrew(year, month, day); // {year, month by position from Tishrei, day}
        int hm = h[1], hd = h[2];
        boolean leap = isLeap(h[0]);
        // Name the months by their traditional identity: shift so that Adar (Adar II in a leap year) is ADAR and Nisan is NISAN.
        int m = hm;
        if (leap) {
            if (hm == 6) return null; // Adar I: no greeting
            if (hm >= 7) m = hm - 1;
        }
        if (m == TISHREI) {
            if (hd == 1 || hd == 2) return new Result("ראש השנה", "שנה טובה ומתוקה", 0);
            if (hd == 10) return new Result("יום כיפור", "גמר חתימה טובה", 0);
            if (hd >= 15 && hd <= 21) return new Result("יום " + ORD[hd - 14] + " של סוכות", "חג סוכות שמח", 0);
            if (hd == 22) return new Result("שמיני עצרת", "חג שמח", 0);
        }
        // Hanukkah: 25 Kislev + 7 days (Kislev has 29 or 30 days, so it can end on 2 or 3 Tevet).
        if (m == KISLEV && hd >= 25 || m == TEVET && hd <= 3) {
            int n = m == KISLEV ? hd - 24 : kislevLength(h[0]) - 24 + hd;
            if (n >= 1 && n <= 8) return new Result("יום " + ORD[n] + " של חנוכה", "חנוכה שמח", n);
        }
        if (m == SHEVAT && hd == 15) return new Result("ט״ו בשבט", "חג האילנות שמח", 0);
        if (m == ADAR && hd == 14) return new Result("פורים", "פורים שמח", 0);
        if (m == NISAN && hd >= 15 && hd <= 21) return new Result("יום " + ORD[hd - 14] + " של פסח", "חג פסח שמח", 0);
        if (m == IYAR && hd == 18) return new Result("ל״ג בעומר", "ל״ג בעומר שמח", 0);
        if (m == SIVAN && hd == 6) return new Result("שבועות", "חג שבועות שמח", 0);
        return null;
    }

    /** The greeting for an epoch-ms in the device's time zone (same day boundary as the date line), or null. */
    public static Result forTime(long nowMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        return forDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    // ---- Hebrew calendar arithmetic (Calendrical Calculations) ----

    static boolean isLeap(int hy) {
        return Math.floorMod(7 * hy + 1, 19) < 7;
    }

    private static long elapsedDays(int hy) {
        long months = Math.floorDiv(235L * hy - 234, 19);
        long parts = 12084 + 13753 * months;
        long day = months * 29 + parts / 25920;
        if (Math.floorMod(3 * (day + 1), 7) < 3) day++;
        return day;
    }

    /** Rata Die (1 = 0001-01-01 Gregorian) of 1 Tishrei of the Hebrew year. */
    private static long newYear(int hy) {
        long ny0 = elapsedDays(hy - 1), ny1 = elapsedDays(hy), ny2 = elapsedDays(hy + 1);
        long delay = ny2 - ny1 == 356 ? 2 : ny1 - ny0 == 382 ? 1 : 0;
        return -1373427 + ny1 + delay;
    }

    private static int yearLength(int hy) {
        return (int) (newYear(hy + 1) - newYear(hy));
    }

    static int kislevLength(int hy) {
        return yearLength(hy) % 10 == 3 ? 29 : 30;
    }

    private static int[] monthLengths(int hy) {
        int len = yearLength(hy);
        boolean leap = isLeap(hy);
        int cheshvan = len % 10 == 5 ? 30 : 29, kislev = kislevLength(hy);
        // Tishrei, Cheshvan, Kislev, Tevet, Shevat, [Adar I], Adar (II), Nisan, Iyar, Sivan, Tamuz, Av, Elul
        if (leap) return new int[]{30, cheshvan, kislev, 29, 30, 30, 29, 30, 29, 30, 29, 30, 29};
        return new int[]{30, cheshvan, kislev, 29, 30, 29, 30, 29, 30, 29, 30, 29};
    }

    /** {hebrew year, month by position from Tishrei (1-based, leap Adar I = 6), day} of a Gregorian date. */
    public static int[] hebrew(int year, int month, int day) {
        Calendar c = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(year, month - 1, day, 12, 0, 0);
        long rd = Math.floorDiv(c.getTimeInMillis(), 86400000L) + 719163;
        int hy = year + 3760;
        while (newYear(hy + 1) <= rd) hy++;
        while (newYear(hy) > rd) hy--;
        int doy = (int) (rd - newYear(hy)); // 0-based
        int[] lens = monthLengths(hy);
        int i = 0;
        while (doy >= lens[i]) doy -= lens[i++];
        return new int[]{hy, i + 1, doy + 1};
    }
}
