package com.elchanan.smarthome;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Hebrew / Gregorian date conversion and Hebrew formatting for the calendar. Pure Java (only java.util).
 * A Hebrew date is {@code {year, month by position from Tishrei (1-based; in a leap year Adar I = 6, Adar II = 7), day}}.
 * A day number is a Rata Die ("rd", 1 = 0001-01-01 Gregorian); weekday 0 = Sunday .. 6 = Saturday.
 */
final class HebrewDate {
    private HebrewDate() {}

    private static final long UNIX_EPOCH_RD = 719163;
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    /** Rata Die of a Gregorian date (month 1..12). */
    static long rata(int year, int month, int day) {
        Calendar c = Calendar.getInstance(UTC);
        c.clear();
        c.set(year, month - 1, day, 12, 0, 0);
        return Math.floorDiv(c.getTimeInMillis(), 86400000L) + UNIX_EPOCH_RD;
    }

    /** {year, month 1..12, day} of a Rata Die. */
    static int[] gregorian(long rd) {
        Calendar c = Calendar.getInstance(UTC);
        c.setTimeInMillis((rd - UNIX_EPOCH_RD) * 86400000L + 43200000L);
        return new int[]{c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)};
    }

    /** 0 = Sunday .. 6 = Saturday. */
    static int weekday(long rd) {
        return (int) Math.floorMod(rd, 7L);
    }

    /** The Hebrew date {year, month position, day} of a Rata Die. */
    static int[] hebrew(long rd) {
        int hy = gregorian(rd)[0] + 3760;
        while (HolidayGreeting.newYear(hy + 1) <= rd) hy++;
        while (HolidayGreeting.newYear(hy) > rd) hy--;
        int doy = (int) (rd - HolidayGreeting.newYear(hy));
        int[] lens = HolidayGreeting.monthLengths(hy);
        int i = 0;
        while (doy >= lens[i]) doy -= lens[i++];
        return new int[]{hy, i + 1, doy + 1};
    }

    /** Rata Die of a Hebrew date (the day must exist in that month). */
    static long ofHebrew(int hy, int pos, int hd) {
        int[] lens = HolidayGreeting.monthLengths(hy);
        long rd = HolidayGreeting.newYear(hy);
        for (int i = 0; i < pos - 1; i++) rd += lens[i];
        return rd + hd - 1;
    }

    static int monthLength(int hy, int pos) {
        return HolidayGreeting.monthLengths(hy)[pos - 1];
    }

    static boolean isLeap(int hy) {
        return HolidayGreeting.isLeap(hy);
    }

    private static final String[] MONTHS = {"תשרי", "חשוון", "כסלו", "טבת", "שבט", "אדר", "ניסן", "אייר", "סיוון", "תמוז", "אב", "אלול"};

    /** Month name by position: "אדר א׳" / "אדר ב׳" in a leap year, "אדר" otherwise. */
    static String monthName(int hy, int pos) {
        if (isLeap(hy)) {
            if (pos == 6) return "אדר א׳";
            if (pos == 7) return "אדר ב׳";
            return MONTHS[pos > 7 ? pos - 2 : pos - 1];
        }
        return MONTHS[pos - 1];
    }

    private static final String[] ONES = {"", "א", "ב", "ג", "ד", "ה", "ו", "ז", "ח", "ט"};
    private static final String[] TENS = {"", "י", "כ", "ל", "מ", "נ", "ס", "ע", "פ", "צ"};
    private static final String[] HUNDREDS = {"", "ק", "ר", "ש", "ת"};

    /** Hebrew numerals with geresh / gershayim: 5 -> ה׳, 15 -> ט״ו, 27 -> כ״ז, 787 -> תשפ״ז. */
    static String gimatria(int n) {
        StringBuilder sb = new StringBuilder();
        while (n >= 400) {
            sb.append('ת');
            n -= 400;
        }
        if (n >= 100) {
            sb.append(HUNDREDS[n / 100]);
            n %= 100;
        }
        if (n == 15) sb.append("טו");
        else if (n == 16) sb.append("טז");
        else {
            sb.append(TENS[n / 10]).append(ONES[n % 10]);
        }
        String g = sb.toString();
        if (g.length() == 1) return g + "׳";
        return g.substring(0, g.length() - 1) + "״" + g.charAt(g.length() - 1);
    }

    /** "כ״ז כסלו". */
    static String dayMonth(int[] h) {
        return gimatria(h[2]) + " " + monthName(h[0], h[1]);
    }

    /** "כ״ז כסלו תשפ״ז". */
    static String full(int[] h) {
        return dayMonth(h) + " " + gimatria(h[0] % 1000);
    }
}
