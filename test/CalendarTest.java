package com.elchanan.smarthome;

import java.util.List;

/** Pure-logic tests of the Hebrew calendar: dates, holidays, fasts, omer and times (package-private classes). */
public class CalendarTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static long rd(int y, int m, int d) {
        return HebrewDate.rata(y, m, d);
    }

    static boolean has(int y, int m, int d, String name) {
        for (CalendarHolidays.Item i : CalendarHolidays.forDate(y, m, d)) if (i.name.startsWith(name)) return true;
        return false;
    }

    static String hs(int y, int m, int d) {
        return HebrewDate.dayMonth(HebrewDate.hebrew(rd(y, m, d)));
    }

    public static void main(String[] a) {
        // --- conversion and formatting ---
        check(HebrewDate.gimatria(5).equals("ה׳") && HebrewDate.gimatria(15).equals("ט״ו") && HebrewDate.gimatria(16).equals("ט״ז")
                && HebrewDate.gimatria(27).equals("כ״ז") && HebrewDate.gimatria(30).equals("ל׳") && HebrewDate.gimatria(787).equals("תשפ״ז"), "gimatria");
        check(hs(2026, 12, 7).equals("כ״ז כסלו"), "7 Dec 2026 = " + hs(2026, 12, 7));
        check(hs(2026, 9, 12).equals("א׳ תשרי"), "12 Sep 2026 = 1 Tishrei");
        check(hs(1990, 3, 15).equals("י״ח אדר"), "15 Mar 1990 = 18 Adar: " + hs(1990, 3, 15));
        check(HebrewDate.full(HebrewDate.hebrew(rd(1990, 3, 15))).equals("י״ח אדר תש״נ"), "year letters");
        check(HebrewDate.weekday(rd(2026, 9, 12)) == 6 && HebrewDate.weekday(rd(2026, 12, 7)) == 1, "weekday");
        boolean roundTrip = true;
        for (long r = rd(1900, 1, 1); r <= rd(2100, 12, 31); r++) {
            int[] g = HebrewDate.gregorian(r), h = HebrewDate.hebrew(r);
            if (HebrewDate.rata(g[0], g[1], g[2]) != r || HebrewDate.ofHebrew(h[0], h[1], h[2]) != r || h[2] > HebrewDate.monthLength(h[0], h[1])) {
                roundTrip = false;
                System.out.println("round trip broke at rd " + r);
                break;
            }
        }
        check(roundTrip, "gregorian <-> hebrew round trip 1900-2100");
        check(HebrewDate.monthName(5787, 6).equals("אדר א׳") && HebrewDate.monthName(5787, 7).equals("אדר ב׳")
                && HebrewDate.monthName(5787, 8).equals("ניסן") && HebrewDate.monthName(5786, 6).equals("אדר"), "month names in a leap and a plain year");

        // --- the yom tov days equal the table of YomTov (2026-2045) ---
        int tableDays = 0, mine = 0;
        for (YomTov.Segment s : YomTov.segments("20260101", "20451231")) tableDays += s.days.size();
        boolean same = true;
        for (long r = rd(2026, 1, 1); r <= rd(2045, 12, 31); r++) {
            int[] g = HebrewDate.gregorian(r);
            boolean chag = false;
            for (CalendarHolidays.Item i : CalendarHolidays.forRata(r)) if (i.kind == CalendarHolidays.CHAG) chag = true;
            String ymd = String.format("%04d%02d%02d", g[0], g[1], g[2]);
            boolean table = false;
            for (YomTov.Segment s : YomTov.segments(ymd, ymd)) if (s.days.contains(ymd)) table = true;
            if (chag) mine++;
            if (chag != table) {
                same = false;
                System.out.println("yom tov differs from the table on " + ymd);
            }
        }
        check(same && mine == tableDays, "yom tov days match YomTov table (" + mine + " vs " + tableDays + ")");

        // --- holidays, with the known dates ---
        check(has(2026, 12, 5, "יום ראשון של חנוכה") && has(2026, 12, 12, "יום שמיני של חנוכה") && !has(2026, 12, 13, "יום"), "Hanukkah 2026");
        check(has(2026, 3, 3, "פורים") && has(2026, 3, 4, "שושן פורים"), "Purim 2026");
        check(has(2026, 4, 2, "פסח") && has(2026, 4, 8, "שביעי של פסח") && has(2026, 5, 22, "שבועות"), "Pesach and Shavuot 2026");
        check(has(2026, 4, 22, "יום העצמאות") && has(2026, 4, 21, "יום הזיכרון"), "Independence Day 2026");
        check(has(2024, 5, 14, "יום העצמאות") && has(2024, 5, 13, "יום הזיכרון"), "Independence Day moved from Monday 2024");
        check(has(2024, 5, 6, "יום השואה"), "Yom Hashoah moved from Sunday 2024");
        check(has(2026, 9, 14, "צום גדליה") && has(2024, 10, 6, "צום גדליה") && !has(2024, 10, 5, "צום גדליה"), "Tzom Gedaliah, also postponed");
        check(has(2026, 7, 23, "תשעה באב") && has(2022, 8, 7, "תשעה באב") && !has(2022, 8, 6, "תשעה באב"), "9 Av, also postponed");
        check(has(2026, 7, 2, "י״ז בתמוז") && has(2026, 12, 20, "עשרה בטבת"), "17 Tammuz and 10 Tevet 2026");
        check(has(2024, 3, 21, "תענית אסתר") && !has(2024, 3, 24, "תענית אסתר") && has(2024, 3, 24, "פורים"), "Fast of Esther moved to Thursday 2024");
        check(has(2026, 12, 11, "ראש חודש טבת") && has(2026, 12, 10, "ראש חודש טבת"), "Rosh Chodesh Tevet (30 Kislev and 1 Tevet) 2026");
        check(!has(2026, 9, 12, "ראש חודש"), "no Rosh Chodesh on Rosh Hashanah");
        check(has(2027, 3, 23, "פורים") && !has(2027, 2, 21, "פורים"), "Purim only in Adar II of a leap year");
        check(CalendarHolidays.omerDay(rd(2026, 4, 3)) == 1 && CalendarHolidays.omerDay(rd(2026, 5, 21)) == 49
                && CalendarHolidays.omerDay(rd(2026, 4, 2)) == 0 && CalendarHolidays.omerDay(rd(2026, 5, 22)) == 0, "omer");

        // --- times ---
        List<CalendarTimes.Time> fri = CalendarTimes.forRata(rd(2026, 12, 4));
        check(fri.size() == 2 && fri.get(0).label.contains("כניסת שבת") && fri.get(1).label.equals("שקיעה") && fri.get(0).ms < fri.get(1).ms,
                "Friday: entry and sunset");
        check(fri.get(1).ms - fri.get(0).ms >= 19 * 60_000L && fri.get(1).ms - fri.get(0).ms <= 21 * 60_000L, "candles about 20 minutes before sunset");
        List<CalendarTimes.Time> sat = CalendarTimes.forRata(rd(2026, 12, 5));
        check(sat.size() == 1 && sat.get(0).label.equals("צאת השבת") && sat.get(0).ms == Shabbat.endMs(2026, 11, 5), "Saturday: exit equals the dashboard's");
        check(CalendarTimes.forRata(rd(2026, 12, 7)).isEmpty(), "an ordinary Monday has no times");
        List<CalendarTimes.Time> erevPesach = CalendarTimes.forRata(rd(2026, 4, 1));
        check(erevPesach.size() == 2 && erevPesach.get(0).label.contains("כניסת חג"), "erev Pesach");
        List<CalendarTimes.Time> ros2 = CalendarTimes.forRata(rd(2026, 9, 12));   // Saturday and first day of Rosh Hashanah, next day chag
        check(ros2.size() == 1 && ros2.get(0).label.startsWith("הדלקת נרות"), "Saturday into yom tov: lit after nightfall");
        List<CalendarTimes.Time> tisha = CalendarTimes.forRata(rd(2026, 7, 23));
        check(tisha.size() == 1 && tisha.get(0).label.equals("סוף הצום"), "9 Av: end of the fast");
        List<CalendarTimes.Time> erevTisha = CalendarTimes.forRata(rd(2026, 7, 22));
        check(erevTisha.size() == 1 && erevTisha.get(0).label.startsWith("תחילת הצום"), "erev 9 Av: start at sunset");
        List<CalendarTimes.Time> gedalia = CalendarTimes.forRata(rd(2026, 9, 14));
        long dawn = gedalia.get(0).ms, endF = gedalia.get(1).ms;
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ);
        c.setTimeInMillis(dawn);
        int mins = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
        check(gedalia.size() == 2 && mins > 4 * 60 + 15 && mins < 5 * 60 + 15 && endF > dawn, "fast: dawn in Tel Aviv before sunrise (" + mins + " min)");
        // Yom Kippur 2026 is Monday 21 Sep: entry on the evening of the 20th, exit on the 21st.
        check(CalendarTimes.forRata(rd(2026, 9, 21)).get(0).label.equals("צאת הצום") && CalendarTimes.forRata(rd(2026, 9, 20)).get(0).label.contains("כניסת חג"), "Yom Kippur");
        // Shavuot 2026 is a Friday, followed by Shabbat: entry on Thursday, candles for Shabbat on Friday, one exit on Saturday.
        List<CalendarTimes.Time> thu = CalendarTimes.forRata(rd(2026, 5, 21)), frChag = CalendarTimes.forRata(rd(2026, 5, 22)), saturday = CalendarTimes.forRata(rd(2026, 5, 23));
        check(thu.size() == 2 && thu.get(0).label.contains("כניסת חג"), "erev Shavuot on Thursday");
        check(frChag.size() == 2 && frChag.get(0).label.contains("כניסת שבת") && frChag.get(1).label.equals("שקיעה"), "yom tov Friday: candles for Shabbat, no exit");
        check(saturday.size() == 1 && saturday.get(0).label.equals("צאת השבת והחג") || saturday.size() == 1 && saturday.get(0).label.equals("צאת השבת"), "Saturday after yom tov Friday: one exit");
        // 10 Tevet on a Friday (25 Dec 2020): dawn, entry of Shabbat, sunset, end of the fast.
        List<CalendarTimes.Time> tevet = CalendarTimes.forRata(rd(2020, 12, 25));
        check(tevet.size() == 4 && tevet.get(0).label.startsWith("תחילת הצום") && tevet.get(3).label.equals("שקיעה") || tevet.size() == 4 && tevet.get(2).label.equals("שקיעה"), "10 Tevet on Friday: " + tevet.size() + " times");
        for (long r = rd(2026, 1, 1); r <= rd(2045, 12, 31); r++) {
            List<CalendarTimes.Time> t = CalendarTimes.forRata(r);
            for (int i = 1; i < t.size(); i++) check(t.get(i - 1).ms <= t.get(i).ms, "times sorted at rd " + r);
        }

        // --- upcoming-events list ---
        {
            long today = rd(2026, 12, 7);   // Monday, 3rd day of Hanukkah
            CalendarEvents ce = new CalendarEvents();
            ce.add("עבר", today - 1, CalendarEvents.ALL_DAY);
            ce.add("רופא", today + 2, 16 * 60);
            List<CalendarAgenda.Row> rows = CalendarAgenda.build(today, ce, new FamilyEvents());
            int hanukkah = 0, tevet10 = 0, past = 0, doctor = 0;
            long prev = 0;
            boolean sorted = true;
            for (CalendarAgenda.Row r : rows) {
                if (r.text.equals("חנוכה")) { hanukkah++; check(r.rd == today && r.endRd == rd(2026, 12, 12), "Hanukkah range " + r.rd + ".." + r.endRd); }
                if (r.text.equals("עשרה בטבת")) tevet10++;
                if (r.text.equals("עבר")) past++;
                if (r.text.equals("רופא")) doctor++;
                if (r.text.startsWith("ראש חודש")) check(false, "Rosh Chodesh in list");
                if (r.rd < prev) sorted = false;
                prev = r.rd;
            }
            check(hanukkah == 1 && tevet10 == 1 && past == 0 && doctor == 1, "agenda rows: " + hanukkah + tevet10 + past + doctor);
            check(sorted, "agenda sorted by day");
            check(CalendarAgenda.relative(today, today).equals("היום") && CalendarAgenda.relative(today, today + 1).equals("מחר")
                    && CalendarAgenda.relative(today, today + 5).equals("בעוד 5 ימים"), "relative day text");
        }
        if (failed > 0) {
            System.out.println(failed + " calendar test(s) failed");
            System.exit(1);
        }
        System.out.println("calendar tests ok");
    }
}
