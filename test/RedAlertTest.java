package com.elchanan.smarthome;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Pure-logic tests of the red-alert banner (parsing and state). */
public class RedAlertTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static String json(String cat, String title, String... areas) {
        StringBuilder d = new StringBuilder();
        for (String a : areas) d.append(d.length() == 0 ? "" : ",").append('"').append(a).append('"');
        return "{\"id\":\"1\",\"cat\":\"" + cat + "\",\"title\":\"" + title + "\",\"data\":[" + d + "],\"desc\":\"x\"}";
    }

    public static void main(String[] a) throws Exception {
        check(RedAlert.parse("") == null, "empty body = no alert");
        check(RedAlert.parse("  \r\n ") == null, "blank body = no alert");
        check(RedAlert.parse("﻿") == null, "BOM only = no alert");
        check(RedAlert.parse("{not json") == null, "malformed = no alert");
        check(RedAlert.parse("[]") == null, "array = no alert");
        check(RedAlert.parse(null) == null, "null = no alert");

        RedAlert.Msg m = RedAlert.parse("﻿" + json("1", "ירי רקטות וטילים", "רמת גן", "גבעתיים"));
        check(m != null && m.kind == RedAlert.Kind.ALERT && m.areas.size() == 2 && m.areas.get(0).equals("רמת גן"), "alert with a BOM");
        check(RedAlert.parse(json("14", "בדקות הקרובות צפויות להתקבל התרעות", "חולון")).kind == RedAlert.Kind.PRE, "pre-alert by cat");
        check(RedAlert.parse(json("", "בדקות הקרובות צפויות להתקבל התרעות", "חולון")).kind == RedAlert.Kind.PRE, "pre-alert by title");
        check(RedAlert.parse(json("13", "האירוע הסתיים", "חולון")).kind == RedAlert.Kind.RELEASE, "release by cat");
        check(RedAlert.parse(json("", "ניתן לצאת מהמרחב המוגן", "חולון")).kind == RedAlert.Kind.RELEASE, "release by title");
        check(RedAlert.parse(json("101", "ירי רקטות וטילים - תרגיל", "חולון")) == null, "drill by cat");
        check(RedAlert.parse(json("1", "תרגיל", "חולון")) == null, "drill by title");
        check(RedAlert.parse(json("1", "ירי רקטות וטילים")) == null, "alert without settlements is ignored");

        byte[] utf16 = ("﻿" + json("1", "x", "חולון")).getBytes(StandardCharsets.UTF_16LE);
        byte[] withBom = new byte[utf16.length + 2];
        withBom[0] = (byte) 0xFF;
        withBom[1] = (byte) 0xFE;
        System.arraycopy(utf16, 0, withBom, 2, utf16.length);
        check(RedAlert.parse(RedAlert.decode(withBom)) != null, "UTF-16 LE with a BOM decodes");
        byte[] u8 = ("﻿" + json("1", "x", "חולון")).getBytes(StandardCharsets.UTF_8);
        check(RedAlert.parse(RedAlert.decode(u8)) != null, "UTF-8 with a BOM decodes");
        check(RedAlert.decode(new byte[0]).isEmpty(), "empty bytes");

        // state
        RedAlert.Tracker t = new RedAlert.Tracker();
        check(t.current(0) == null && !t.connected(0), "fresh tracker: nothing, not connected");
        t.onPoll(1000, null);
        check(t.current(1000) == null && t.connected(1000), "an empty poll = connected, no banner");
        check(!t.connected(1000 + RedAlert.STALE_MS + 1), "no poll for a while = not connected");

        t.onPoll(2000, RedAlert.parse(json("1", "ירי", "רמת גן")));
        t.onPoll(5000, RedAlert.parse(json("1", "ירי", "גבעתיים", "רמת גן")));
        RedAlert.Banner b = t.current(6000);
        check(b != null && b.kind == RedAlert.Kind.ALERT && b.areas.equals(Arrays.asList("רמת גן", "גבעתיים")), "settlements accumulate without duplicates");
        t.onPoll(7000, RedAlert.parse(json("14", "בדקות הקרובות", "חולון")));
        check(t.current(7000).kind == RedAlert.Kind.ALERT && t.current(7000).areas.size() == 2, "a pre-alert does not replace a live alert");
        t.onPoll(8000, null);
        check(t.current(5000 + RedAlert.ALERT_HOLD_MS - 1000) != null, "alert stays after the feed goes empty");
        check(t.current(5000 + RedAlert.ALERT_HOLD_MS + 1) == null, "alert expires");

        t.clear();
        t.onPoll(0, RedAlert.parse(json("14", "בדקות הקרובות", "חולון")));
        check(t.current(1).kind == RedAlert.Kind.PRE, "pre-alert shown");
        t.onPoll(2, RedAlert.parse(json("1", "ירי", "רמת גן")));
        check(t.current(3).kind == RedAlert.Kind.ALERT && t.current(3).areas.size() == 1, "alert replaces a pre-alert, with its own settlements");
        t.onPoll(4, RedAlert.parse(json("13", "האירוע הסתיים", "רמת גן")));
        check(t.current(5).kind == RedAlert.Kind.RELEASE, "release replaces the alert");
        check(t.current(4 + RedAlert.RELEASE_HOLD_MS + 1) == null, "release expires sooner");

        t.clear();
        t.setShowPre(false);
        t.onPoll(0, RedAlert.parse(json("14", "בדקות הקרובות", "חולון")));
        check(t.current(1) == null, "pre-alert switched off");
        t.onPoll(2, RedAlert.parse(json("1", "ירי", "חולון")));
        check(t.current(3) != null, "alert still shown with the pre-alert off");
        t.dismiss();
        t.onPoll(4, RedAlert.parse(json("1", "ירי", "חולון", "לוד")));
        check(t.current(5) != null && t.current(5).areas.contains("לוד"), "a new settlement reopens a dismissed bar");
        t.dismiss();
        t.onPoll(5, RedAlert.parse(json("1", "ירי", "חולון", "לוד")));
        check(t.current(5) == null, "the same settlements again keep a dismissed bar hidden");
        t.onPoll(6, RedAlert.parse(json("13", "האירוע הסתיים", "חולון", "לוד")));
        check(t.current(7) != null && t.current(7).kind == RedAlert.Kind.RELEASE, "a new kind shows again after a dismiss");

        // a partial release keeps the other regions red
        t.clear();
        t.onPoll(0, RedAlert.parse(json("1", "ירי", "קריית שמונה", "שדרות")));
        t.onPoll(1, RedAlert.parse(json("13", "האירוע הסתיים", "שדרות")));
        check(t.current(2).kind == RedAlert.Kind.ALERT && t.current(2).areas.equals(Arrays.asList("קריית שמונה")), "a partial release leaves the rest red");
        t.onPoll(3, RedAlert.parse(json("13", "האירוע הסתיים", "קריית שמונה")));
        check(t.current(4).kind == RedAlert.Kind.RELEASE, "the last settlement released = release");
        // settlements expire one by one
        t.clear();
        t.onPoll(0, RedAlert.parse(json("1", "ירי", "א")));
        t.onPoll(RedAlert.ALERT_HOLD_MS - 1, RedAlert.parse(json("1", "ירי", "ב")));
        check(t.current(RedAlert.ALERT_HOLD_MS + 1).areas.equals(Arrays.asList("ב")), "an old settlement drops off while a newer one stays");

        // readable bodies: only these count as a successful poll
        check(RedAlert.readable("") && RedAlert.readable(" \uFEFF\r\n") && RedAlert.readable(json("1", "x", "א")), "blank and JSON are readable");
        check(!RedAlert.readable("<html><body>Access Denied</body></html>") && !RedAlert.readable("{broken") && !RedAlert.readable(null), "HTML, broken JSON and null are failed polls");

        // the title wins over the category
        check(RedAlert.parse(json("13", "ירי רקטות וטילים", "חולון")).kind == RedAlert.Kind.ALERT, "a real alert title is not turned green by a category 13");
        check(RedAlert.headline(RedAlert.Kind.ALERT, "").equals("צבע אדום"), "default headline");
        check(RedAlert.headline(RedAlert.Kind.ALERT, "ירי רקטות").equals("ירי רקטות"), "feed headline wins");

        if (failed > 0) {
            System.out.println(failed + " red-alert tests failed");
            System.exit(1);
        }
        System.out.println("RedAlertTest ok");
    }
}
