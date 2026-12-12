package com.elchanan.smarthome;

import java.util.List;

/** Pure-logic tests of the personal calendar events and the family events (birthdays by Gregorian and Hebrew date). */
public class FamilyEventsTest {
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

    static boolean on(FamilyEvents f, int y, int m, int d, boolean hebrew, int years) {
        for (FamilyEvents.Occurrence o : f.on(rd(y, m, d))) if (o.hebrew == hebrew && o.years == years) return true;
        return false;
    }

    public static void main(String[] a) {
        // --- own events ---
        CalendarEvents c = new CalendarEvents();
        CalendarEvents.Event e1 = c.add("רופא שיניים", rd(2026, 12, 7), 16 * 60 + 30), e2 = c.add("יום חופש", rd(2026, 12, 7), CalendarEvents.ALL_DAY);
        c.add("אחר", rd(2026, 12, 8), CalendarEvents.ALL_DAY);
        List<CalendarEvents.Event> day = c.on(rd(2026, 12, 7));
        check(day.size() == 2 && day.get(0) == e2 && day.get(1) == e1 && e1.timeText().equals("16:30") && e2.timeText().isEmpty(), "own events: all-day first, then by time");
        CalendarEvents c2 = CalendarEvents.fromJson(c.toJson());
        check(c2.events.size() == 3 && c2.on(rd(2026, 12, 7)).get(1).title.equals("רופא שיניים") && c2.add("חדש", rd(2027, 1, 1), -1).id.equals("e4"), "own events: json round trip and ids go on");
        c2.remove(e1.id);
        check(c2.on(rd(2026, 12, 7)).size() == 1, "own events: remove");

        // --- a birthday entered by its Gregorian date: both dates repeat, in the past and in the future ---
        FamilyEvents f = new FamilyEvents();
        f.add("יום הולדת סבתא", FamilyEvents.BIRTHDAY, false, 1990, 3, 15, FamilyEvents.BOTH);
        check(on(f, 2027, 3, 15, false, 37) && on(f, 1991, 3, 15, false, 1) && on(f, 2090, 3, 15, false, 100), "birthday: Gregorian date every year, past and future");
        check(!on(f, 1989, 3, 15, false, -1) && f.on(rd(1989, 3, 15)).isEmpty(), "birthday: nothing before the birth");
        check(on(f, 2026, 3, 7, true, 36), "birthday: 18 Adar 5786 (a plain year) = 7.3.2026");
        check(on(f, 2027, 3, 27, true, 37), "birthday: 5787 is a leap year, so 18 Adar II = 27.3.2027");
        check(f.on(rd(2027, 2, 18)).isEmpty(), "birthday: 18 Adar I is not it");
        List<FamilyEvents.Occurrence> o = f.on(rd(2026, 3, 15));
        check(o.size() == 1 && o.get(0).text().equals("יום הולדת סבתא · גיל 36") && o.get(0).basis().equals("לועזי"), "birthday text: " + (o.isEmpty() ? "none" : o.get(0).text()));
        // only the Gregorian or only the Hebrew date
        FamilyEvents g = new FamilyEvents();
        g.add("א", FamilyEvents.BIRTHDAY, false, 1990, 3, 15, FamilyEvents.GREGORIAN);
        g.add("ב", FamilyEvents.BIRTHDAY, false, 1990, 3, 15, FamilyEvents.HEBREW);
        check(g.on(rd(2026, 3, 15)).size() == 1 && g.on(rd(2026, 3, 15)).get(0).event.name.equals("א") && g.on(rd(2026, 3, 7)).size() == 1 && g.on(rd(2026, 3, 7)).get(0).event.name.equals("ב"), "repeat by Gregorian only / Hebrew only");
        // entered by a Hebrew date (8 Tishrei 5749 = 19 Sep 1988): the Gregorian date is derived
        FamilyEvents h = new FamilyEvents();
        h.add("ג", FamilyEvents.BIRTHDAY, true, 5749, 1, 8, FamilyEvents.BOTH);
        check(on(h, 2026, 9, 19, false, 38) && h.events.get(0).gregorianOrigin()[0] == 1988 && h.events.get(0).gregorianOrigin()[2] == 19, "Hebrew origin gives the Gregorian date");
        check(on(h, 2026, 9, 19, true, 38) && on(h, 2027, 10, 9, true, 39), "Hebrew origin: 8 Tishrei repeats (19.9.2026, 9.10.2027)");
        // 29 February
        FamilyEvents l = new FamilyEvents();
        l.add("ד", FamilyEvents.BIRTHDAY, false, 2000, 2, 29, FamilyEvents.GREGORIAN);
        check(on(l, 2027, 2, 28, false, 27) && on(l, 2028, 2, 29, false, 28) && !on(l, 2028, 2, 28, false, 28), "29 February: 28 February in a plain year");
        // --- the screen saver: the Hebrew date starts at sunset ---
        FamilyEvents s = new FamilyEvents();
        s.add("ה", FamilyEvents.BIRTHDAY, true, 5750, 6, 18, FamilyEvents.HEBREW);   // 18 Adar: 7.3.2026 (Saturday)
        java.util.Calendar cal = java.util.Calendar.getInstance(Shabbat.TZ);
        cal.clear();
        cal.set(2026, 2, 6, 12, 0, 0);   // Friday noon: the evening before 7.3 starts the 18th only at sunset
        check(s.forTime(cal.getTimeInMillis()).isEmpty(), "saver: Friday noon is still the 17th of Adar");
        cal.set(2026, 2, 6, 23, 0, 0);
        check(s.forTime(cal.getTimeInMillis()).size() == 1, "saver: Friday night, after sunset, is the 18th");
        cal.set(2026, 2, 7, 12, 0, 0);
        check(s.forTime(cal.getTimeInMillis()).size() == 1, "saver: Saturday noon");
        cal.set(2026, 2, 7, 23, 0, 0);
        check(s.forTime(cal.getTimeInMillis()).isEmpty(), "saver: Saturday night is the 19th");
        s.add("ו", FamilyEvents.BIRTHDAY, false, 1990, 3, 7, FamilyEvents.GREGORIAN);
        check(s.forTime(cal.getTimeInMillis()).size() == 1, "saver: a Gregorian date is the civil day, also after sunset");

        // --- Hebrew rules ---
        int plain = 0, longYear = 0, leapYear = 0, shortCheshvan = 0;
        for (int y = 5750; y < 5800 && (plain == 0 || leapYear == 0 || shortCheshvan == 0); y++) {
            if (!HebrewDate.isLeap(y) && plain == 0) plain = y;
            if (HebrewDate.isLeap(y) && leapYear == 0) leapYear = y;
            if (HebrewDate.monthLength(y, 2) == 29 && shortCheshvan == 0) shortCheshvan = y;
        }
        // 30 Cheshvan: a birthday moves forward to 1 Kislev; a memorial follows the first anniversary (Hebcal hdate).
        int longOrigin = 0, shortOrigin = 0, longTarget = 0;
        for (int y = 5700; y < 5800; y++) {
            boolean cLong = HebrewDate.monthLength(y, 2) == 30, nextLong = HebrewDate.monthLength(y + 1, 2) == 30;
            if (cLong && !nextLong && shortOrigin == 0) shortOrigin = y;   // first anniversary short
            if (cLong && nextLong && longOrigin == 0) longOrigin = y;      // first anniversary long
            if (cLong && longTarget == 0) longTarget = y;
        }
        check(shortOrigin != 0 && longOrigin != 0 && shortCheshvan != 0 && plain != 0 && leapYear != 0, "setup: long and short Cheshvan years exist");
        int[] t = FamilyEvents.hebrewTarget(new int[]{longOrigin, 2, 30}, shortCheshvan, false);
        check(t[0] == 3 && t[1] == 1, "birthday on 30 Cheshvan in a short Cheshvan: 1 Kislev");
        t = FamilyEvents.hebrewTarget(new int[]{longOrigin, 2, 30}, shortCheshvan, true);
        check(t[0] == 3 && t[1] == 1, "memorial 30 Cheshvan, first anniversary long, short target: 1 Kislev");
        t = FamilyEvents.hebrewTarget(new int[]{shortOrigin, 2, 30}, shortCheshvan, true);
        check(t[0] == 2 && t[1] == 29, "memorial 30 Cheshvan, first anniversary short, short target: the day before 1 Kislev = 29 Cheshvan");
        t = FamilyEvents.hebrewTarget(new int[]{shortOrigin, 2, 30}, longTarget, true);
        check(t[0] == 2 && t[1] == 30, "memorial 30 Cheshvan, first anniversary short, long target: the day before 1 Kislev = 30 Cheshvan");
        // memorial in Adar of a plain year: Adar I in a leap year (the same month number); Adar II: the last month
        t = FamilyEvents.hebrewTarget(new int[]{plain, 6, 14}, leapYear, true);
        check(t[0] == 6 && t[1] == 14, "memorial in Adar of a plain year, leap target: Adar I");
        t = FamilyEvents.hebrewTarget(new int[]{leapYear, 7, 14}, leapYear, true);
        check(t[0] == 7 && t[1] == 14, "memorial in Adar II, leap target: Adar II");
        t = FamilyEvents.hebrewTarget(new int[]{leapYear, 7, 14}, plain, true);
        check(t[0] == 6 && t[1] == 14, "memorial in Adar II, plain target: Adar");
        // no memorial in the year of the death; the original day of a birthday is shown once
        FamilyEvents mm = new FamilyEvents();
        mm.add("זיכרון", FamilyEvents.MEMORIAL, false, 2020, 5, 5, FamilyEvents.BOTH);
        check(mm.on(rd(2020, 5, 5)).isEmpty() && mm.on(rd(2021, 5, 5)).size() == 1, "memorial: nothing on the day of death itself");
        FamilyEvents bb = new FamilyEvents();
        bb.add("יום הולדת", FamilyEvents.BIRTHDAY, false, 2020, 5, 5, FamilyEvents.BOTH);
        check(bb.on(rd(2020, 5, 5)).size() == 1, "birthday: the original day appears once");
        int[] adar2 = {leapYear, 7, 14};   // 14 Adar II
        t = FamilyEvents.hebrewTarget(adar2, plain, false);
        check(t[0] == 6 && t[1] == 14, "Adar II origin in a plain year: Adar");
        int[] adar = {plain, 6, 14};
        t = FamilyEvents.hebrewTarget(adar, leapYear, false);
        check(t[0] == 7 && t[1] == 14, "Adar origin in a leap year: Adar II");
        int[] adar1 = {leapYear, 6, 14};
        t = FamilyEvents.hebrewTarget(adar1, leapYear, false);
        check(t[0] == 6 && t[1] == 14, "Adar I origin in a leap year: Adar I");
        int[] adar1_30 = {leapYear, 6, 30};
        t = FamilyEvents.hebrewTarget(adar1_30, plain, false);
        check(t[0] == 7 && t[1] == 1, "30 Adar I birthday in a plain year: 1 Nisan");
        t = FamilyEvents.hebrewTarget(adar1_30, plain, true);
        check(t[0] == 5 && t[1] == 30, "30 Adar I memorial in a plain year: 30 Shevat");
        // Nisan keeps its place in a leap year
        t = FamilyEvents.hebrewTarget(new int[]{plain, 7, 15}, leapYear, false);
        check(t[0] == 8 && t[1] == 15, "15 Nisan is position 8 in a leap year");
        // json
        FamilyEvents f2 = FamilyEvents.fromJson(f.toJson());
        check(f2.events.size() == 1 && f2.events.get(0).name.equals("יום הולדת סבתא") && f2.events.get(0).repeat == FamilyEvents.BOTH && on(f2, 2026, 3, 7, true, 36), "family events: json round trip");
        check(f2.add("עוד", 0, false, 2000, 1, 1, 1).id.equals("f2"), "family events: ids go on");

        // after sunset: the Hebrew date is the one of the next civil day; the Gregorian date stays
        FamilyEvents ss = new FamilyEvents();
        ss.add("ז", FamilyEvents.BIRTHDAY, false, 1990, 3, 15, FamilyEvents.BOTH).afterSunset = true;   // 18 Adar 5750 by day, 19 Adar after sunset
        check(on(ss, 2026, 3, 15, false, 36) && !on(ss, 2026, 3, 7, true, 36) && on(ss, 2026, 3, 8, true, 36) && on(ss, 2027, 3, 28, true, 37), "after sunset: Hebrew date is the next day's (19 Adar / 19 Adar II)");
        check(ss.events.get(0).hebrewDate()[2] == 19 && ss.events.get(0).gregorianOrigin()[2] == 15, "after sunset: hebrewDate +1, gregorian origin unchanged");
        FamilyEvents ss2 = FamilyEvents.fromJson(ss.toJson());
        check(ss2.events.get(0).afterSunset && on(ss2, 2026, 3, 8, true, 36), "after sunset: json round trip");
        check(!FamilyEvents.fromJson("[{\"id\":\"f1\",\"n\":\"x\",\"t\":0,\"h\":false,\"y\":1990,\"m\":3,\"d\":15,\"r\":3}]").events.get(0).afterSunset, "old json without the key: before sunset");
        // a Hebrew-origin event converted to a Gregorian origin keeps its Hebrew date (plain Adar, Adar I / II of a leap year, 30 Cheshvan)
        int cheshvan30 = 5750;
        while (HebrewDate.monthLength(cheshvan30, 2) < 30) cheshvan30++;
        int[][] hebs = {{5750, 6, 18}, {5755, 6, 14}, {5755, 7, 14}, {cheshvan30, 2, 30}, {5749, 1, 8}};
        for (int[] hb : hebs) {
            FamilyEvents cv = new FamilyEvents();
            FamilyEvents.Event ev = cv.add("ח", FamilyEvents.BIRTHDAY, true, hb[0], hb[1], hb[2], FamilyEvents.BOTH);
            int[] before = ev.hebrewDate();
            ev.toGregorianOrigin();
            check(!ev.hebrewOrigin && !ev.afterSunset && java.util.Arrays.equals(before, ev.hebrewDate()), "legacy conversion keeps the Hebrew date " + java.util.Arrays.toString(hb));
        }

        if (failed > 0) {
            System.out.println(failed + " family test(s) failed");
            System.exit(1);
        }
        System.out.println("family events tests ok");
    }
}
