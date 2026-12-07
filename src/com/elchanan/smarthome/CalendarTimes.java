package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Times to show on a calendar day (Tel Aviv, same numbers as the dashboard): candle lighting / entry of Shabbat and
 * yom tov with sunset, exit of Shabbat, yom tov and fasts, the start of fasts. Pure Java on top of {@link Shabbat}.
 */
final class CalendarTimes {
    private CalendarTimes() {}

    static final class Time {
        final String label;
        final long ms;

        Time(String label, long ms) {
            this.label = label;
            this.ms = ms;
        }

        /** "HH:mm". */
        String hhmm() {
            return Shabbat.hhmm(ms);
        }
    }

    /** The times of the day with this Rata Die, earliest first. */
    static List<Time> forRata(long rd) {
        List<Time> out = new ArrayList<>();
        int[] g = HebrewDate.gregorian(rd);
        int y = g[0], mo = g[1] - 1, d = g[2];
        boolean rest = CalendarHolidays.isRest(rd), nextRest = CalendarHolidays.isRest(rd + 1);
        long sunset = Shabbat.timeMs(y, mo, d, Shabbat.SUNSET_ZENITH);
        long candles = sunset - Shabbat.CANDLE_MIN * 60_000L - 30_000;   // rounded down, like the dashboard
        long end = Shabbat.endMs(y, mo, d);
        boolean tomorrowSaturday = HebrewDate.weekday(rd + 1) == 6;

        if (nextRest && (!rest || tomorrowSaturday)) {
            out.add(new Time("הדלקת נרות · " + (tomorrowSaturday ? "כניסת שבת" : "כניסת חג"), candles));
            out.add(new Time("שקיעה", sunset));
        } else if (nextRest) {
            out.add(new Time("הדלקת נרות לחג (מאש קיימת)", end));   // yom tov after Shabbat or after another yom tov
        }
        if (rest && !nextRest) {
            boolean sat = HebrewDate.weekday(rd) == 6, chag = false, yk = CalendarHolidays.has(rd, "yk");
            for (CalendarHolidays.Item i : CalendarHolidays.forRata(rd)) if (i.kind == CalendarHolidays.CHAG) chag = true;
            out.add(new Time(yk ? "צאת הצום" : sat && chag ? "צאת השבת והחג" : sat ? "צאת השבת" : "צאת החג", end));
        }
        // Fasts. Yom Kippur starts with its entry (candles); Tisha B'Av at sunset the evening before; the others at dawn.
        if (CalendarHolidays.has(rd + 1, "tisha")) out.add(new Time("תחילת הצום (שקיעה)", sunset));
        boolean minor = CalendarHolidays.has(rd, "fast");
        if (minor) out.add(new Time("תחילת הצום (עלות השחר)", Shabbat.dawnMs(y, mo, d)));
        if (minor || CalendarHolidays.has(rd, "tisha")) out.add(new Time("סוף הצום", end));

        Collections.sort(out, new Comparator<Time>() {
            @Override
            public int compare(Time a, Time b) {
                return Long.compare(a.ms, b.ms);
            }
        });
        return out;
    }
}
