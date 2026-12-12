package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;

/**
 * The Jewish calendar of a day (Israel, one day of yom tov): holidays, fasts, Rosh Chodesh, state memorial days and the
 * omer count, all computed from the Hebrew date, so it works for any year. Pure Java, no Android.
 */
final class CalendarHolidays {
    private CalendarHolidays() {}

    /** Kinds: yom tov (rest day), chol hamoed, fast, other festival, state day, Rosh Chodesh. */
    static final int CHAG = 1, CHOL_HAMOED = 2, FAST = 3, MOED = 4, STATE = 5, ROSH_CHODESH = 6;

    static final class Item {
        final String name;
        final int kind;
        /** Stable id for logic: "yk" (Yom Kippur), "tisha" (9 Av), "fast" (other fasts), "" otherwise. */
        final String id;

        Item(String name, int kind, String id) {
            this.name = name;
            this.kind = kind;
            this.id = id;
        }
    }

    private static final int TISHREI = 1, KISLEV = 3, TEVET = 4, SHEVAT = 5, ADAR = 6, NISAN = 7, IYAR = 8, SIVAN = 9,
            TAMUZ = 10, AV = 11;

    private static final String[] ORD = {"", "ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שביעי", "שמיני"};

    private static final int FRIDAY = 5, SATURDAY = 6, SUNDAY = 0, MONDAY = 1;

    /** The items of the day with this Rata Die, in the order they should be shown. */
    static List<Item> forRata(long rd) {
        List<Item> out = new ArrayList<>();
        int[] h = HebrewDate.hebrew(rd);
        int hy = h[0], pos = h[1], hd = h[2];
        boolean leap = HebrewDate.isLeap(hy), adar1 = leap && pos == 6;
        int m = leap && pos >= 7 ? pos - 1 : pos;   // Adar (II) = 6, Nisan = 7, ... Elul = 12 whatever the year

        switch (m) {
            case TISHREI:
                if (hd == 1 || hd == 2) out.add(new Item("ראש השנה", CHAG, ""));
                if (hd == (HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 3)) == SATURDAY ? 4 : 3)) out.add(new Item("צום גדליה", FAST, "fast"));
                if (hd == 10) out.add(new Item("יום כיפור", CHAG, "yk"));
                if (hd == 15) out.add(new Item("סוכות", CHAG, ""));
                if (hd >= 16 && hd <= 20) out.add(new Item("חול המועד סוכות", CHOL_HAMOED, ""));
                if (hd == 21) out.add(new Item("הושענא רבה", CHOL_HAMOED, ""));
                if (hd == 22) out.add(new Item("שמיני עצרת ושמחת תורה", CHAG, ""));
                break;
            case KISLEV:
            case TEVET: {
                long first = HebrewDate.ofHebrew(hy, 3, 25);   // 25 Kislev
                long n = rd - first + 1;
                if (n >= 1 && n <= 8) out.add(new Item("יום " + ORD[(int) n] + " של חנוכה", MOED, ""));
                if (m == TEVET && hd == 10) out.add(new Item("עשרה בטבת", FAST, "fast"));
                break;
            }
            case SHEVAT:
                if (hd == 15) out.add(new Item("ט״ו בשבט", MOED, ""));
                break;
            case ADAR:
                if (!adar1) {
                    boolean esther = HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 13)) == SATURDAY;
                    if (hd == (esther ? 11 : 13)) out.add(new Item("תענית אסתר", FAST, "fast"));
                    if (hd == 14) out.add(new Item("פורים", MOED, ""));
                    if (hd == 15) out.add(new Item("שושן פורים", MOED, ""));
                }
                break;
            case NISAN: {
                if (hd == 15) out.add(new Item("פסח", CHAG, ""));
                if (hd >= 16 && hd <= 20) out.add(new Item("חול המועד פסח", CHOL_HAMOED, ""));
                if (hd == 21) out.add(new Item("שביעי של פסח", CHAG, ""));
                int wd = HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 27));
                if (hd == (wd == FRIDAY ? 26 : wd == SUNDAY ? 28 : 27)) out.add(new Item("יום השואה", STATE, ""));
                break;
            }
            case IYAR: {
                int wd = HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 5));
                int independence = wd == FRIDAY ? 4 : wd == SATURDAY ? 3 : wd == MONDAY ? 6 : 5;
                if (hd == independence - 1) out.add(new Item("יום הזיכרון", STATE, ""));
                if (hd == independence) out.add(new Item("יום העצמאות", STATE, ""));
                if (hd == 18) out.add(new Item("ל״ג בעומר", MOED, ""));
                if (hd == 28) out.add(new Item("יום ירושלים", STATE, ""));
                break;
            }
            case SIVAN:
                if (hd == 6) out.add(new Item("שבועות", CHAG, ""));
                break;
            case TAMUZ:
                if (hd == (HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 17)) == SATURDAY ? 18 : 17)) out.add(new Item("י״ז בתמוז", FAST, "fast"));
                break;
            case AV:
                if (hd == (HebrewDate.weekday(HebrewDate.ofHebrew(hy, pos, 9)) == SATURDAY ? 10 : 9)) out.add(new Item("תשעה באב", FAST, "tisha"));
                break;
            default:
                break;
        }
        // Rosh Chodesh: the 1st of every month but Tishrei, and the 30th of a month that has 30 days (the first of the next).
        if (hd == 1 && pos != TISHREI) out.add(new Item("ראש חודש " + HebrewDate.monthName(hy, pos), ROSH_CHODESH, ""));
        if (hd == 30) out.add(new Item("ראש חודש " + HebrewDate.monthName(hy, pos + 1), ROSH_CHODESH, ""));
        return out;
    }

    static List<Item> forDate(int year, int month, int day) {
        return forRata(HebrewDate.rata(year, month, day));
    }

    /** The omer count said on the evening that starts this Hebrew day (1..49), or 0 outside 16 Nisan - 5 Sivan. */
    static int omerDay(long rd) {
        int[] h = HebrewDate.hebrew(rd);
        int hy = h[0], pos = h[1], hd = h[2];
        int m = HebrewDate.isLeap(hy) && pos >= 7 ? pos - 1 : pos;
        if (m == NISAN && hd >= 16) return hd - 15;
        if (m == IYAR) return 15 + hd;
        if (m == SIVAN && hd <= 5) return 44 + hd;
        return 0;
    }

    /** Whether the day is a yom tov or Saturday (a rest day). */
    static boolean isRest(long rd) {
        if (HebrewDate.weekday(rd) == SATURDAY) return true;
        for (Item i : forRata(rd)) if (i.kind == CHAG) return true;
        return false;
    }

    /** Whether the day has an item with this id. */
    static boolean has(long rd, String id) {
        for (Item i : forRata(rd)) if (i.id.equals(id)) return true;
        return false;
    }
}
