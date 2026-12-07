package com.elchanan.smarthome;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Red-alert banner logic, pure Java (no Android): parses the Home Front Command alerts feed and keeps the banner state.
 *
 * Every detail of the feed is in this file and NOT verified on a device. It comes from community documentation read on
 * 2026-12-07 (no official docs exist; the feed is blocked outside Israel, so it could not be tried from the cloud):
 *  - URL {@link #URL}, GET with headers Referer + X-Requested-With, about every 2-3 seconds.
 *  - Empty body (maybe only whitespace or a BOM, and the body may be UTF-16 with a BOM) = no alert right now.
 *  - Otherwise JSON {"id":"..","cat":"1","title":"..","data":["settlement",..],"desc":".."}.
 *  - cat "14" = pre-alert, cat "13" = event ended, cat "101".."107" = drills. Everything else is a real alert.
 * Titles are checked as a fallback in case the category is missing. Check against the live feed on the tablet.
 */
final class RedAlert {

    static final String URL = "https://www.oref.org.il/WarningMessages/alert/alerts.json";
    static final String REFERER = "https://www.oref.org.il/";

    enum Kind { NONE, PRE, ALERT, RELEASE }

    /** One message of the feed. */
    static final class Msg {
        final Kind kind;
        final String title;
        final List<String> areas;

        Msg(Kind kind, String title, List<String> areas) {
            this.kind = kind;
            this.title = title;
            this.areas = areas;
        }
    }

    /** How long a state stays after the feed last mentioned it (the feed lists an alert only for a short while). */
    static final long ALERT_HOLD_MS = 10 * 60_000L;
    static final long PRE_HOLD_MS = 10 * 60_000L;
    static final long RELEASE_HOLD_MS = 2 * 60_000L;
    /** No successful poll for this long = "no connection to the alerts". */
    static final long STALE_MS = 20_000L;

    // ---------------- parsing ----------------

    /** Raw bytes of the response to text: honours a UTF-8 / UTF-16 BOM, otherwise UTF-8. */
    static String decode(byte[] b) {
        if (b == null || b.length == 0) return "";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF)
            return new String(b, 3, b.length - 3, Charset.forName("UTF-8"));
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE)
            return new String(b, 2, b.length - 2, Charset.forName("UTF-16LE"));
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF)
            return new String(b, 2, b.length - 2, Charset.forName("UTF-16BE"));
        return new String(b, Charset.forName("UTF-8"));
    }

    /** @return the message, or null when there is no alert (empty/blank body, a drill, or anything we cannot read). */
    static Msg parse(String body) {
        if (body == null) return null;
        String s = body.trim();
        while (!s.isEmpty() && (s.charAt(0) == '﻿' || s.charAt(0) == '\u0000')) s = s.substring(1).trim();
        if (s.isEmpty() || s.charAt(0) != '{') return null;
        try {
            JSONObject o = new JSONObject(s);
            String cat = o.optString("cat", "").trim();
            String title = o.optString("title", "").trim();
            List<String> areas = new ArrayList<>();
            JSONArray d = o.optJSONArray("data");
            if (d != null) for (int i = 0; i < d.length(); i++) {
                String a = d.optString(i, "").trim();
                if (!a.isEmpty()) areas.add(a);
            }
            if (isDrill(cat, title)) return null;
            Kind k = classify(cat, title);
            if (areas.isEmpty() && k != Kind.RELEASE) return null;
            return new Msg(k, title, areas);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isDrill(String cat, String title) {
        try {
            int c = Integer.parseInt(cat);
            if (c >= 101 && c <= 107) return true;
        } catch (NumberFormatException ignored) {
        }
        return title.contains("תרגיל");
    }

    static Kind classify(String cat, String title) {
        if ("14".equals(cat)) return Kind.PRE;
        if ("13".equals(cat)) return Kind.RELEASE;
        if (title.contains("בדקות הקרובות")) return Kind.PRE;
        if (title.contains("האירוע הסתיים") || title.contains("ניתן לצאת")) return Kind.RELEASE;
        return Kind.ALERT;
    }

    // ---------------- state ----------------

    /** What the banner shows. */
    static final class Banner {
        final Kind kind;
        final String title;
        final List<String> areas;

        Banner(Kind kind, String title, List<String> areas) {
            this.kind = kind;
            this.title = title;
            this.areas = areas;
        }
    }

    /** Keeps the banner state across polls: accumulates settlements, lets an alert win over a pre-alert, expires. */
    static final class Tracker {
        private Kind kind = Kind.NONE;
        private String title = "";
        private final LinkedHashSet<String> areas = new LinkedHashSet<>();
        private long lastSeen;
        private long lastOk = -1;
        private boolean dismissed;
        private boolean showPre = true;

        void setShowPre(boolean on) {
            showPre = on;
        }

        /** A poll finished: msg is null when the feed had nothing. */
        void onPoll(long now, Msg msg) {
            lastOk = now;
            if (msg == null) return;
            feed(now, msg);
        }

        /** A message the feed (or a simulation) delivered. */
        void feed(long now, Msg msg) {
            if (msg.kind == Kind.NONE || (msg.kind == Kind.PRE && !showPre)) return;
            expire(now);
            if (msg.kind == Kind.PRE && kind == Kind.ALERT) return;   // an alert already up wins over a pre-alert
            if (kind != msg.kind) {
                kind = msg.kind;
                areas.clear();
                dismissed = false;
            }
            title = msg.title;
            areas.addAll(msg.areas);
            lastSeen = now;
        }

        private void expire(long now) {
            if (kind == Kind.NONE) return;
            long hold = kind == Kind.ALERT ? ALERT_HOLD_MS : kind == Kind.PRE ? PRE_HOLD_MS : RELEASE_HOLD_MS;
            if (now - lastSeen > hold) {
                kind = Kind.NONE;
                areas.clear();
                title = "";
                dismissed = false;
            }
        }

        /** The user tapped the banner away: it stays away until the kind changes (pre-alert, alert, release) or the state expires. */
        void dismiss() {
            dismissed = true;
        }

        /** @return the banner to show now, or null for none. */
        Banner current(long now) {
            expire(now);
            if (kind == Kind.NONE) return null;
            if (dismissed) return null;
            if (kind == Kind.PRE && !showPre) return null;
            return new Banner(kind, title, new ArrayList<>(areas));
        }

        /** True once polls have succeeded recently: otherwise the settings page says there is no connection. */
        boolean connected(long now) {
            return lastOk >= 0 && now - lastOk <= STALE_MS;
        }

        long lastOk() {
            return lastOk;
        }

        void clear() {
            kind = Kind.NONE;
            areas.clear();
            title = "";
            dismissed = false;
        }
    }

    /** Heading line for a state. The feed's own title is used when there is one. */
    static String headline(Kind k, String feedTitle) {
        if (feedTitle != null && !feedTitle.isEmpty()) return feedTitle;
        switch (k) {
            case PRE: return "התרעה מקדימה";
            case RELEASE: return "האירוע הסתיים";
            default: return "צבע אדום";
        }
    }

    /** Sample settlements for the test buttons and screenshots (not real alert data). */
    static List<String> sampleAreas() {
        List<String> l = new ArrayList<>();
        for (String s : new String[]{"תל אביב - מרכז העיר", "רמת גן", "גבעתיים", "בני ברק", "פתח תקווה", "חולון", "בת ים",
                "ראשון לציון", "רחובות", "לוד", "רמלה", "שוהם", "אור יהודה", "יהוד מונוסון", "קריית אונו", "גבעת שמואל"}) l.add(s);
        return l;
    }
}
