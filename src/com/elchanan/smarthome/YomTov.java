package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Yom tov days in Israel (one day of Rosh Hashana x2, Yom Kippur, Sukkot, Shmini Atzeret, Pesach first and seventh
 * day, Shavuot), 2026-2045, as a fixed table so nothing depends on a network call. Generated from Hebcal's
 * Israel calendar (yomtov days only). Chol hamoed and Shabbat are not included. Pure Java.
 */
public final class YomTov {
    private YomTov() {}

    /** Last year the table covers. */
    public static final int LAST_YEAR = 2045;

    private static final String[] TABLE = {
            "20260402:פסח", "20260408:שביעי של פסח", "20260522:שבועות", "20260912:ראש השנה",
            "20260913:ראש השנה", "20260921:יום כיפור", "20260926:סוכות", "20261003:שמיני עצרת",
            "20270422:פסח", "20270428:שביעי של פסח", "20270611:שבועות", "20271002:ראש השנה",
            "20271003:ראש השנה", "20271011:יום כיפור", "20271016:סוכות", "20271023:שמיני עצרת",
            "20280411:פסח", "20280417:שביעי של פסח", "20280531:שבועות", "20280921:ראש השנה",
            "20280922:ראש השנה", "20280930:יום כיפור", "20281005:סוכות", "20281012:שמיני עצרת",
            "20290331:פסח", "20290406:שביעי של פסח", "20290520:שבועות", "20290910:ראש השנה",
            "20290911:ראש השנה", "20290919:יום כיפור", "20290924:סוכות", "20291001:שמיני עצרת",
            "20300418:פסח", "20300424:שביעי של פסח", "20300607:שבועות", "20300928:ראש השנה",
            "20300929:ראש השנה", "20301007:יום כיפור", "20301012:סוכות", "20301019:שמיני עצרת",
            "20310408:פסח", "20310414:שביעי של פסח", "20310528:שבועות", "20310918:ראש השנה",
            "20310919:ראש השנה", "20310927:יום כיפור", "20311002:סוכות", "20311009:שמיני עצרת",
            "20320327:פסח", "20320402:שביעי של פסח", "20320516:שבועות", "20320906:ראש השנה",
            "20320907:ראש השנה", "20320915:יום כיפור", "20320920:סוכות", "20320927:שמיני עצרת",
            "20330414:פסח", "20330420:שביעי של פסח", "20330603:שבועות", "20330924:ראש השנה",
            "20330925:ראש השנה", "20331003:יום כיפור", "20331008:סוכות", "20331015:שמיני עצרת",
            "20340404:פסח", "20340410:שביעי של פסח", "20340524:שבועות", "20340914:ראש השנה",
            "20340915:ראש השנה", "20340923:יום כיפור", "20340928:סוכות", "20341005:שמיני עצרת",
            "20350424:פסח", "20350430:שביעי של פסח", "20350613:שבועות", "20351004:ראש השנה",
            "20351005:ראש השנה", "20351013:יום כיפור", "20351018:סוכות", "20351025:שמיני עצרת",
            "20360412:פסח", "20360418:שביעי של פסח", "20360601:שבועות", "20360922:ראש השנה",
            "20360923:ראש השנה", "20361001:יום כיפור", "20361006:סוכות", "20361013:שמיני עצרת",
            "20370331:פסח", "20370406:שביעי של פסח", "20370520:שבועות", "20370910:ראש השנה",
            "20370911:ראש השנה", "20370919:יום כיפור", "20370924:סוכות", "20371001:שמיני עצרת",
            "20380420:פסח", "20380426:שביעי של פסח", "20380609:שבועות", "20380930:ראש השנה",
            "20381001:ראש השנה", "20381009:יום כיפור", "20381014:סוכות", "20381021:שמיני עצרת",
            "20390409:פסח", "20390415:שביעי של פסח", "20390529:שבועות", "20390919:ראש השנה",
            "20390920:ראש השנה", "20390928:יום כיפור", "20391003:סוכות", "20391010:שמיני עצרת",
            "20400329:פסח", "20400404:שביעי של פסח", "20400518:שבועות", "20400908:ראש השנה",
            "20400909:ראש השנה", "20400917:יום כיפור", "20400922:סוכות", "20400929:שמיני עצרת",
            "20410416:פסח", "20410422:שביעי של פסח", "20410605:שבועות", "20410926:ראש השנה",
            "20410927:ראש השנה", "20411005:יום כיפור", "20411010:סוכות", "20411017:שמיני עצרת",
            "20420405:פסח", "20420411:שביעי של פסח", "20420525:שבועות", "20420915:ראש השנה",
            "20420916:ראש השנה", "20420924:יום כיפור", "20420929:סוכות", "20421006:שמיני עצרת",
            "20430425:פסח", "20430501:שביעי של פסח", "20430614:שבועות", "20431005:ראש השנה",
            "20431006:ראש השנה", "20431014:יום כיפור", "20431019:סוכות", "20431026:שמיני עצרת",
            "20440412:פסח", "20440418:שביעי של פסח", "20440601:שבועות", "20440922:ראש השנה",
            "20440923:ראש השנה", "20441001:יום כיפור", "20441006:סוכות", "20441013:שמיני עצרת",
            "20450402:פסח", "20450408:שביעי של פסח", "20450522:שבועות", "20450912:ראש השנה",
            "20450913:ראש השנה", "20450921:יום כיפור", "20450926:סוכות", "20451003:שמיני עצרת",
    };

    /** One holiday: the evening before it starts, and its days (consecutive), all as "yyyyMMdd". */
    public static final class Segment {
        public String name, erev;
        public final List<String> days = new ArrayList<>();
    }

    /** Holidays with any day between from and to (inclusive, "yyyyMMdd"), in date order. */
    public static List<Segment> segments(String from, String to) {
        List<Segment> out = new ArrayList<>();
        Segment cur = null;
        for (String row : TABLE) {
            String date = row.substring(0, 8);
            if (cur != null && date.equals(addDays(cur.days.get(cur.days.size() - 1), 1))) {
                cur.days.add(date);
                continue;
            }
            cur = new Segment();
            cur.name = row.substring(9);
            cur.erev = addDays(date, -1);
            cur.days.add(date);
            out.add(cur);
        }
        List<Segment> res = new ArrayList<>();
        for (Segment s : out) {
            String last = s.days.get(s.days.size() - 1);
            if (last.compareTo(from) >= 0 && s.days.get(0).compareTo(to) <= 0) res.add(s);
        }
        return res;
    }

    /** Whole days from a to b ("yyyyMMdd"); negative if b is earlier. */
    public static int daysBetween(String a, String b) {
        return (int) Math.round((cal(b).getTimeInMillis() - cal(a).getTimeInMillis()) / 86400000.0);
    }

    /** Calendar.SUNDAY..SATURDAY (1..7) of a "yyyyMMdd" date. */
    public static int weekday(String ymd) {
        return cal(ymd).get(Calendar.DAY_OF_WEEK);
    }

    public static String addDays(String ymd, int n) {
        Calendar c = cal(ymd);
        c.add(Calendar.DAY_OF_MONTH, n);
        return String.format(Locale.US, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    private static final String[] DAY_LETTERS = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳"};

    /** "יום ב׳ 14.12" for "20261214". */
    public static String dateLabel(String ymd) {
        return "יום " + DAY_LETTERS[weekday(ymd) - 1] + " " + Integer.parseInt(ymd.substring(6, 8)) + "." + Integer.parseInt(ymd.substring(4, 6));
    }

    /** "יום ב׳ 14.12, 18:30" for "20261214 18:30" (a firing as HolidayMode.planCopy lists it). */
    public static String firingLabel(String firing) {
        if (firing.length() < 8) return firing;
        String rest = firing.length() > 9 ? ", " + firing.substring(9) : "";
        return dateLabel(firing.substring(0, 8)) + rest;
    }

    private static Calendar cal(String ymd) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(Integer.parseInt(ymd.substring(0, 4)), Integer.parseInt(ymd.substring(4, 6)) - 1, Integer.parseInt(ymd.substring(6, 8)), 12, 0, 0);
        return c;
    }
}
