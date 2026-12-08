package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Yearly family events (birthday, anniversary, memorial, other) that repeat by the Gregorian date, the Hebrew date or
 * both, in the past and in the future. Only the original date is stored; the days are computed. Pure logic.
 *
 * Hebrew rules, as in Hebcal's hdate (anniversary.go, GetBirthdayOrAnniversary and GetYahrzeit; Reingold and Dershowitz,
 * "Calendrical Calculations"):
 * - Birthday: Adar of a plain year and Adar II go to the last month of the year (Adar or Adar II); Adar I stays Adar I
 *   (Adar in a plain year); 30 Cheshvan, 30 Kislev and 30 Adar I that do not exist move forward to the 1st of the next
 *   month (30 Adar I in a plain year: 1 Nisan).
 * - Memorial (yahrzeit): Adar II goes to the last month of the year; Adar of a plain year stays "the same month number",
 *   that is Adar I in a leap year; 30 Adar I in a plain year: 30 Shevat. 30 Cheshvan / 30 Kislev follow the first
 *   anniversary: if the month of the first anniversary did not have a 30th day, the day before the 1st of the next
 *   month (30 in a long year, 29 in a short one); otherwise 30, moving to the 1st of the next month when it does not exist.
 * - A memorial has no occurrence in the year of the death.
 */
final class FamilyEvents {
    static final int BIRTHDAY = 0, ANNIVERSARY = 1, MEMORIAL = 2, OTHER = 3;
    static final String[] TYPES = {"יום הולדת", "יום נישואין", "יום זיכרון", "אחר"};
    static final String[] ICONS = {"🎂", "💍", "🕊", "🎉"};
    /** What repeats: the Gregorian date, the Hebrew date, or both. */
    static final int GREGORIAN = 1, HEBREW = 2, BOTH = 3;

    static final class Event {
        String id = "";
        String name = "";
        int type = BIRTHDAY;
        /** The original date as entered: Gregorian (year, month 1..12, day) or, when {@link #hebrewOrigin}, Hebrew (year, month position, day). */
        boolean hebrewOrigin;
        int y, m, d;
        int repeat = BOTH;
        /** A Gregorian origin after sunset: the Hebrew date is the one of the next civil day. Ignored for a Hebrew origin. */
        boolean afterSunset;

        /** The original date as {Gregorian y,m,d}. */
        int[] gregorianOrigin() {
            return hebrewOrigin ? HebrewDate.gregorian(HebrewDate.ofHebrew(y, m, d)) : new int[]{y, m, d};
        }

        /** The original date as {Hebrew year, month position, day}. */
        int[] hebrewDate() {
            return hebrewOrigin ? new int[]{y, m, d} : HebrewDate.hebrew(HebrewDate.rata(y, m, d) + (afterSunset ? 1 : 0));
        }

        /** Rewrites a Hebrew-origin event as a Gregorian origin (before sunset) that has the same Hebrew date. */
        void toGregorianOrigin() {
            if (!hebrewOrigin) return;
            int[] g = gregorianOrigin();
            hebrewOrigin = false;
            afterSunset = false;
            y = g[0];
            m = g[1];
            d = g[2];
        }
    }

    /** One event on one day. */
    static final class Occurrence {
        final Event event;
        final boolean hebrew;
        /** Years since the original date (0 on the original day). */
        final int years;

        Occurrence(Event event, boolean hebrew, int years) {
            this.event = event;
            this.hebrew = hebrew;
            this.years = years;
        }

        /** "יום הולדת סבתא · גיל 36". */
        String text() {
            if (years <= 0) return event.name;
            String age = event.type == BIRTHDAY ? "גיל " + years : years == 1 ? "שנה" : years + " שנים";
            return event.name + " · " + age;
        }

        String icon() {
            return ICONS[event.type];
        }

        /** "עברי" / "לועזי": which of the two dates this day is. */
        String basis() {
            return hebrew ? "עברי" : "לועזי";
        }
    }

    final List<Event> events = new ArrayList<>();
    private int nextId = 1;

    Event add(String name, int type, boolean hebrewOrigin, int y, int m, int d, int repeat) {
        Event e = new Event();
        e.id = "f" + nextId++;
        e.name = name;
        e.type = type;
        e.hebrewOrigin = hebrewOrigin;
        e.y = y;
        e.m = m;
        e.d = d;
        e.repeat = repeat;
        events.add(e);
        return e;
    }

    Event get(String id) {
        for (Event e : events) if (e.id.equals(id)) return e;
        return null;
    }

    void remove(String id) {
        for (int i = 0; i < events.size(); i++) if (events.get(i).id.equals(id)) {
            events.remove(i);
            return;
        }
    }

    /** The occurrences on the day with this Rata Die (Gregorian ones first). */
    List<Occurrence> on(long rd) {
        List<Occurrence> out = new ArrayList<>();
        int[] g = HebrewDate.gregorian(rd);
        int[] h = HebrewDate.hebrew(rd);
        for (Event e : events) {
            if ((e.repeat & GREGORIAN) != 0) {
                int[] o = e.gregorianOrigin();
                boolean day = g[1] == o[1] && g[2] == o[2] || o[1] == 2 && o[2] == 29 && g[1] == 2 && g[2] == 28 && !isLeapGregorian(g[0]);
                if (day && g[0] >= o[0] && !(e.type == MEMORIAL && g[0] == o[0])) out.add(new Occurrence(e, false, g[0] - o[0]));
            }
        }
        for (Event e : events) {
            if ((e.repeat & HEBREW) != 0) {
                int[] o = e.hebrewDate();
                if (h[0] < o[0]) continue;
                if (h[0] == o[0] && ((e.repeat & GREGORIAN) != 0 || e.type == MEMORIAL)) continue;   // the original day is shown once, by the Gregorian date; no memorial in the year of the death
                int[] t = hebrewTarget(o, h[0], e.type == MEMORIAL);
                if (t[0] == h[1] && t[1] == h[2]) out.add(new Occurrence(e, true, h[0] - o[0]));
            }
        }
        return out;
    }

    /**
     * The occurrences for the screen saver at an epoch-ms: Gregorian ones by the civil date (Tel Aviv), Hebrew ones by the
     * Jewish day, which starts at sunset (as {@link HolidayGreeting#forTime}).
     */
    List<Occurrence> forTime(long nowMs) {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ);
        c.setTimeInMillis(nowMs);
        int y = c.get(java.util.Calendar.YEAR), m = c.get(java.util.Calendar.MONTH), d = c.get(java.util.Calendar.DAY_OF_MONTH);
        long civil = HebrewDate.rata(y, m + 1, d);
        long jewish = nowMs >= Shabbat.timeMs(y, m, d, Shabbat.SUNSET_ZENITH) ? civil + 1 : civil;
        List<Occurrence> out = new ArrayList<>();
        for (Occurrence o : on(civil)) if (!o.hebrew) out.add(o);
        for (Occurrence o : on(jewish)) if (o.hebrew) out.add(o);
        return out;
    }

    private static boolean isLeapGregorian(int y) {
        return y % 4 == 0 && (y % 100 != 0 || y % 400 == 0);
    }

    /** {month position, day} in Hebrew year {@code ty} of the original Hebrew date {@code o} = {year, position, day}. */
    static int[] hebrewTarget(int[] o, int ty, boolean memorial) {
        int oy = o[0], opos = o[1], od = o[2];
        boolean oleap = HebrewDate.isLeap(oy), tleap = HebrewDate.isLeap(ty);
        boolean adar1 = oleap && opos == 6, adar2 = oleap && opos == 7;
        int id = oleap && opos >= 7 ? opos - 1 : opos;   // Adar (I or II) = 6, Nisan = 7 ... in any year
        int pos;
        if (id == 6) {
            if (memorial) pos = adar2 ? (tleap ? 7 : 6) : 6;            // Adar II: last month; Adar and Adar I: "the same month number" (Adar I in a leap year)
            else pos = adar1 ? 6 : (tleap ? 7 : 6);                       // Adar and Adar II: last month; Adar I stays
        } else pos = tleap && id >= 7 ? id + 1 : id;
        // 30 Adar I in a plain year: no Adar I.
        if (adar1 && od == 30 && !tleap) return memorial ? new int[]{5, 30} : new int[]{7, 1};
        int len = HebrewDate.monthLength(ty, pos);
        // A memorial on 30 Cheshvan / 30 Kislev follows its first anniversary: if that month had no 30th day, the day before the 1st of the next month.
        if (memorial && od == 30 && (id == 2 || id == 3) && HebrewDate.monthLength(oy + 1, id) < 30) return new int[]{pos, len};
        if (od <= len) return new int[]{pos, od};
        return new int[]{pos + 1, 1};   // the day does not exist: the 1st of the next month
    }

    String toJson() {
        try {
            JSONArray a = new JSONArray();
            for (Event e : events) {
                a.put(new JSONObject().put("id", e.id).put("n", e.name).put("t", e.type).put("h", e.hebrewOrigin)
                        .put("y", e.y).put("m", e.m).put("d", e.d).put("r", e.repeat).put("s", e.afterSunset));
            }
            return a.toString();
        } catch (Exception ex) {
            return "[]";
        }
    }

    static FamilyEvents fromJson(String s) {
        FamilyEvents f = new FamilyEvents();
        if (s == null || s.isEmpty()) return f;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Event e = new Event();
                e.id = o.optString("id", "");
                e.name = o.optString("n", "");
                e.type = Math.max(0, Math.min(3, o.optInt("t", 0)));
                e.hebrewOrigin = o.optBoolean("h", false);
                e.y = o.optInt("y", 0);
                e.m = o.optInt("m", 1);
                e.d = o.optInt("d", 1);
                e.repeat = Math.max(1, Math.min(3, o.optInt("r", BOTH)));
                e.afterSunset = o.optBoolean("s", false);
                if (e.id.isEmpty()) e.id = "f" + (f.nextId++);
                f.events.add(e);
                if (e.id.startsWith("f")) try {
                    f.nextId = Math.max(f.nextId, Integer.parseInt(e.id.substring(1)) + 1);
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return f;
    }
}
