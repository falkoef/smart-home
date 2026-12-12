package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;

/**
 * The upcoming-events list of the calendar: holidays and fasts, family events and the user's one-time events, from
 * today on, in date order. A holiday that spans consecutive days (Hanukkah, Sukkot) is one row with a date range.
 * Rosh Chodesh is left out. Pure logic.
 */
final class CalendarAgenda {
    private CalendarAgenda() {}

    static final int HOLIDAY = 0, FAST = 1, FAMILY = 2, EVENT = 3;

    /** How many days ahead the list looks. */
    static final int HORIZON = 365;

    static final class Row {
        /** First and last day (Rata Die); equal for a single day. */
        long rd, endRd;
        int kind;
        /** The {@link CalendarHolidays} kind of a holiday / fast row, for the colour. */
        int holidayKind;
        String text = "";
        /** An emoji for family rows, empty otherwise. */
        String icon = "";
        /** Minutes since midnight of a timed event, or {@link CalendarEvents#ALL_DAY}. */
        int minute = CalendarEvents.ALL_DAY;
        /** The id of a one-time event (to open it), empty otherwise. */
        String eventId = "";
    }

    /** "יום שלישי של חנוכה" and "יום רביעי של חנוכה" are one holiday: "חנוכה". */
    static String holidayKey(String name) {
        int i = name.indexOf(" של ");
        return name.startsWith("יום ") && i > 0 ? name.substring(i + 4) : name;
    }

    /** The rows of the {@link #HORIZON} days from {@code today}, family events as seen by {@code fam}. */
    static List<Row> build(long today, CalendarEvents ev, FamilyEvents fam) {
        List<Row> out = new ArrayList<>();
        List<Row> open = new ArrayList<>();   // holiday rows that may continue on the next day
        for (long rd = today; rd < today + HORIZON; rd++) {
            List<Row> openNow = new ArrayList<>();
            for (CalendarHolidays.Item it : CalendarHolidays.forRata(rd)) {
                if (it.kind == CalendarHolidays.ROSH_CHODESH) continue;
                String key = holidayKey(it.name);
                Row r = null;
                for (Row o : open) if (o.endRd == rd - 1 && o.text.equals(key) && o.holidayKind == it.kind) r = o;
                if (r == null) {
                    r = new Row();
                    r.rd = rd;
                    r.kind = it.kind == CalendarHolidays.FAST ? FAST : HOLIDAY;
                    r.holidayKind = it.kind;
                    r.text = key.equals(it.name) ? it.name : key;
                    out.add(r);
                }
                r.endRd = rd;
                openNow.add(r);
            }
            open = openNow;
            if (fam != null) for (FamilyEvents.Occurrence o : fam.on(rd)) {
                Row r = new Row();
                r.rd = r.endRd = rd;
                r.kind = FAMILY;
                r.text = o.text();
                r.icon = o.icon();
                out.add(r);
            }
            if (ev != null) for (CalendarEvents.Event e : ev.on(rd)) {
                Row r = new Row();
                r.rd = r.endRd = rd;
                r.kind = EVENT;
                r.text = e.title;
                r.minute = e.minute;
                r.eventId = e.id;
                out.add(r);
            }
        }
        return out;
    }

    /** "היום", "מחר", "בעוד 5 ימים". */
    static String relative(long today, long rd) {
        long n = rd - today;
        if (n <= 0) return "היום";
        if (n == 1) return "מחר";
        if (n == 2) return "מחרתיים";
        return "בעוד " + n + " ימים";
    }
}
