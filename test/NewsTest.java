package com.elchanan.smarthome;

import java.nio.charset.Charset;
import java.util.Calendar;
import java.util.List;

/** Pure-logic tests of the Shabbat window and the news feed (package com.elchanan.smarthome: the classes are package-private). */
public class NewsTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static long at(int y, int mo0, int d, int hh, int mm) {
        Calendar c = Calendar.getInstance(Shabbat.TZ);
        c.clear();
        c.set(y, mo0, d, hh, mm, 0);
        return c.getTimeInMillis();
    }

    static boolean in(long t) { return Shabbat.restWindow(t) != null; }

    public static void main(String[] a) throws Exception {
        // ---- window: an ordinary Shabbat (Saturday 12 Dec 2026), Tel Aviv ----
        Shabbat.configure("tlv", 0);
        long[] w = Shabbat.restWindow(at(2026, 11, 12, 12, 0));
        check(w != null, "window: Saturday noon is inside");
        long end = Shabbat.endMs(2026, 11, 12);
        check(w != null && w[1] == end, "window: ends at nightfall");
        long sunset = Shabbat.timeMs(2026, 11, 11, Shabbat.SUNSET_ZENITH);
        check(w != null && w[0] == sunset - 20 * 60_000L, "window: starts 20 minutes before sunset on Friday");
        check(!in(at(2026, 11, 11, 12, 0)), "window: Friday noon is outside");
        check(!in(w[0] - 1000), "window: a second before candle lighting is outside");
        check(in(w[0] + 1000), "window: a second after candle lighting is inside");
        check(in(end - 1000) && !in(end + 1000), "window: closes at nightfall");
        check(!in(at(2026, 11, 13, 12, 0)) && !in(at(2026, 11, 10, 12, 0)), "window: Sunday and Thursday are outside");

        // ---- Rosh Hashana 2026 is Saturday and Sunday: one window from Friday evening to Sunday night ----
        check(!in(at(2026, 8, 11, 10, 0)) && in(at(2026, 8, 11, 20, 0)), "window: Friday evening starts the run");
        check(in(at(2026, 8, 12, 23, 0)), "window: Saturday night is still inside (a yom tov follows)");
        long[] rh = Shabbat.restWindow(at(2026, 8, 13, 12, 0));
        check(rh != null && rh[1] == Shabbat.endMs(2026, 8, 13), "window: the run ends after the last day");
        check(!in(at(2026, 8, 14, 12, 0)), "window: Monday is outside");

        // ---- a yom tov in mid-week (Pesach 7th day, Wednesday 8 Apr 2026) ----
        check(in(at(2026, 3, 8, 12, 0)) && !in(at(2026, 3, 9, 12, 0)), "window: a Wednesday yom tov, not Thursday");
        check(!in(at(2026, 3, 7, 10, 0)) && in(at(2026, 3, 7, 21, 0)), "window: opens on Tuesday evening");
        // ---- Chol hamoed is not in: Sunday 5 Apr 2026 is chol hamoed (Saturday 4 Apr is Shabbat chol hamoed: inside) ----
        check(in(at(2026, 3, 4, 12, 0)), "window: Shabbat chol hamoed is inside");
        check(!in(at(2026, 3, 5, 12, 0)) && !in(at(2026, 3, 6, 12, 0)), "window: chol hamoed weekdays are outside");

        // ---- cities and the candle custom ----
        long jlmStart;
        Shabbat.configure("jlm", 0);
        long[] j = Shabbat.restWindow(at(2026, 11, 12, 12, 0));
        jlmStart = j[0];
        check(Shabbat.candleMin == 40, "city: Jerusalem lights 40 minutes before sunset");
        check(Math.abs(j[1] - end) > 60_000L, "city: Jerusalem nightfall differs from Tel Aviv");
        Shabbat.configure("jlm", 25);
        check(Shabbat.candleMin == 25 && Shabbat.restWindow(at(2026, 11, 12, 12, 0))[0] > jlmStart, "city: a candle override of 25 minutes");
        Shabbat.configure("nowhere", 5);
        check(Shabbat.candleMin == 20 && Shabbat.lat == Shabbat.DEFAULT_LAT, "city: unknown id and a bad override mean Tel Aviv, 20");
        Shabbat.configure("tlv", 0);
        check(Shabbat.restWindow(at(2026, 11, 12, 12, 0))[0] == w[0], "city: back to Tel Aviv gives the same window");

        // ---- feed: parse ----
        String xml = "<?xml version=\"1.0\" encoding=\"windows-1255\"?><rss version=\"2.0\"><channel><title>x</title>"
                + "<item><title><![CDATA[ מבזק <b>ראשון</b>  &amp; עוד ]]></title><pubDate>Fri, 11 Dec 2026 14:30:00 +0200</pubDate></item>"
                + "<item><title>מבזק שני</title><pubDate>Fri, 11 Dec 2026 14:00:00 GMT</pubDate></item>"
                + "<item><title>מבזק שני</title><pubDate>Fri, 11 Dec 2026 13:00:00 GMT</pubDate></item>"
                + "<item><title>בלי תאריך</title></item><item><title>  </title></item>"
                + "</channel></rss>";
        long now = at(2026, 11, 11, 18, 0);
        List<NewsFeed.Item> items = NewsFeed.parse(xml.getBytes(Charset.forName("windows-1255")), now);
        check(items.size() == 4, "feed: 4 items with a title (got " + items.size() + ")");
        check(items.get(0).title.equals("מבזק ראשון & עוד"), "feed: tags and entities removed, spaces collapsed: " + items.get(0).title);
        check(items.get(0).timeMs == at(2026, 11, 11, 14, 30), "feed: RFC 822 date with an offset");
        check(items.get(1).timeMs == at(2026, 11, 11, 16, 0), "feed: GMT date (14:00 GMT = 16:00 in Israel)");
        check(items.get(3).timeMs == now, "feed: no date means now");

        // ---- feed: what is shown ----
        List<NewsFeed.Item> shown = NewsFeed.fresh(items, now, 6 * 3600_000L);
        check(shown.size() == 3, "fresh: duplicate removed, all within 6 hours (got " + shown.size() + ")");
        check(shown.get(0).title.equals("בלי תאריך"), "fresh: newest first");
        check(NewsFeed.fresh(items, now + 12 * 3600_000L, 6 * 3600_000L).isEmpty(), "fresh: everything ages out");
        check(!items.get(3).dated && items.get(0).dated && !NewsFeed.fresh(items, now, 6 * 3600_000L).get(0).dated, "feed: only an item with a pubDate is dated");
        check(NewsFeed.fresh(items, now, 10 * 60_000L).size() == 1, "fresh: 10 minutes keeps only the new ones");
        List<NewsFeed.Item> future = java.util.Collections.singletonList(new NewsFeed.Item("עתידי", now + 5 * 3600_000L));
        check(NewsFeed.fresh(future, now, 60_000L).size() == 1, "fresh: a date in the future counts as now");
        List<NewsFeed.Item> lots = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) lots.add(new NewsFeed.Item("כותרת " + i, now - i * 1000L));
        check(NewsFeed.fresh(lots, now, 3600_000L).size() == NewsFeed.MAX_ITEMS, "fresh: capped at 20");
        check(NewsFeed.pick(shown, 3).equals(shown.get(0).title) && NewsFeed.pick(shown, -1) != null && NewsFeed.pick(null, 0) == null, "pick: wraps round");

        // ---- feed: safety ----
        boolean refused = false;
        try {
            NewsFeed.parse("<?xml version=\"1.0\"?><!DOCTYPE rss [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><rss><channel><item><title>&x;</title></item></channel></rss>".getBytes("UTF-8"), now);
        } catch (Exception e) {
            refused = true;
        }
        check(refused, "feed: a DOCTYPE is refused");
        refused = false;
        try { NewsFeed.parse("not xml".getBytes("UTF-8"), now); } catch (Exception e) { refused = true; }
        check(refused, "feed: not XML is an error");
        check(NewsFeed.clean("a‮b\u0000c").equals("a b c"), "clean: direction overrides and control characters become spaces");
        check(NewsFeed.clean("x".repeat(300)).length() == NewsFeed.MAX_TITLE, "clean: cut to the maximum with an ellipsis");
        check(NewsFeed.url("ynet", "").equals(NewsFeed.YNET_URL) && NewsFeed.url("custom", "http://a.b/c") == null
                && "https://a.b/c.xml".equals(NewsFeed.url("custom", " https://a.b/c.xml ")) && NewsFeed.url("custom", "https://a b") == null, "url: https only");

        // ---- fetch timing ----
        long t0 = 1_000_000L;
        check(NewsFeed.shouldFetch(t0, 0, 0, 5), "fetch: the first time");
        check(!NewsFeed.shouldFetch(t0 + 4 * 60_000L, t0, 0, 5) && NewsFeed.shouldFetch(t0 + 5 * 60_000L, t0, 0, 5), "fetch: every 5 minutes");
        check(NewsFeed.shouldFetch(t0 + 60_000L, t0, 1, 5) && !NewsFeed.shouldFetch(t0 + 60_000L, t0, 2, 5), "fetch: back-off after failures");
        check(!NewsFeed.shouldFetch(t0 + 9 * 60_000L, t0, 9, 15) && NewsFeed.shouldFetch(t0 + 10 * 60_000L, t0, 9, 15), "fetch: back-off never beyond 10 minutes");
        check(NewsFeed.shouldFetch(t0 - 1000, t0, 0, 5), "fetch: a clock that went back tries again");

        System.out.println(failed == 0 ? "NEWS ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
