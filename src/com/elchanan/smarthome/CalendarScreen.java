package com.elchanan.smarthome;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The calendar screen (day / week / month views). Sorted by Gregorian date, every day shows both dates, the holidays
 * and the times (Shabbat, yom tov, fasts) of {@link CalendarHolidays} and {@link CalendarTimes}. It only builds views:
 * what to show comes from the arguments, and what a tap does goes back through {@link Host}.
 */
final class CalendarScreen {
    private CalendarScreen() {}

    static final int DAY = 0, WEEK = 1, MONTH = 2;

    interface Host {
        void back();

        void setView(int view);

        /** Step in units of the current view (-1 / +1). */
        void move(int step);

        void today();

        /** A day was tapped: open it in the day view. */
        void openDay(long rd);

        /** The user's own events of the day, all-day first. */
        List<CalendarEvents.Event> eventsOn(long rd);

        /** The family events (Gregorian and Hebrew dates) of the day. */
        List<FamilyEvents.Occurrence> familyOn(long rd);

        void addEvent(long rd);

        void editEvent(String id);

        /** A family event of the day was tapped: its edit sheet. */
        void editFamily(String id);

        /** The family events screen. */
        void openFamily();

        /** Opens or closes the upcoming-events list (it replaces the calendar body). */
        void toggleList();

        /** The upcoming events: holidays, fasts, family and one-time events. */
        List<CalendarAgenda.Row> agenda();
    }

    private static final String[] WEEKDAYS = {"ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת"};
    private static final String[] MONTHS = {"ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר"};
    private static final String[] VIEWS = {"יומי", "שבועי", "חודשי"};

    /** Week start (Sunday) of the day. */
    static long weekStart(long rd) {
        return rd - HebrewDate.weekday(rd);
    }

    static String gregorianMonth(int m) {
        return MONTHS[m - 1];
    }

    /** The title of the shown period: "7–13 דצמבר 2026 · כ״ז כסלו – ד׳ טבת תשפ״ז". */
    static String title(int view, long anchor) {
        int[] g = HebrewDate.gregorian(anchor);
        if (view == MONTH) {
            long first = HebrewDate.rata(g[0], g[1], 1), last = first + monthDays(g[0], g[1]) - 1;
            return MONTHS[g[1] - 1] + " " + g[0] + " · " + hebrewSpan(first, last);
        }
        if (view == DAY) {
            return "יום " + WEEKDAYS[HebrewDate.weekday(anchor)] + ", " + g[2] + " " + MONTHS[g[1] - 1] + " " + g[0] + " · " + HebrewDate.full(HebrewDate.hebrew(anchor));
        }
        long s = weekStart(anchor), e = s + 6;
        int[] a = HebrewDate.gregorian(s), b = HebrewDate.gregorian(e);
        String greg = a[1] == b[1] ? "\u2066" + a[2] + "–" + b[2] + "\u2069 " + MONTHS[b[1] - 1] + " " + b[0]
                : a[2] + " " + MONTHS[a[1] - 1] + (a[0] == b[0] ? "" : " " + a[0]) + " – " + b[2] + " " + MONTHS[b[1] - 1] + " " + b[0];
        return greg + " · " + hebrewSpan(s, e);
    }

    /** "כסלו – טבת תשפ״ז" for a span of days (one month name if it stays in one month). */
    private static String hebrewSpan(long s, long e) {
        int[] a = HebrewDate.hebrew(s), b = HebrewDate.hebrew(e);
        if (a[0] == b[0] && a[1] == b[1]) return HebrewDate.monthName(b[0], b[1]) + " " + HebrewDate.gimatria(b[0] % 1000);
        String left = HebrewDate.monthName(a[0], a[1]), right = HebrewDate.monthName(b[0], b[1]);
        return a[0] == b[0] ? left + " – " + right + " " + HebrewDate.gimatria(b[0] % 1000)
                : left + " " + HebrewDate.gimatria(a[0] % 1000) + " – " + right + " " + HebrewDate.gimatria(b[0] % 1000);
    }

    static int monthDays(int y, int m) {
        return (int) (HebrewDate.rata(m == 12 ? y + 1 : y, m == 12 ? 1 : m + 1, 1) - HebrewDate.rata(y, m, 1));
    }

    /** The new anchor after stepping: a day, a week or a month. */
    static long step(int view, long anchor, int n) {
        if (view == DAY) return anchor + n;
        if (view == WEEK) return anchor + 7L * n;
        int[] g = HebrewDate.gregorian(anchor);
        int m = g[1] - 1 + n, y = g[0] + Math.floorDiv(m, 12);
        m = Math.floorMod(m, 12) + 1;
        return HebrewDate.rata(y, m, Math.min(g[2], monthDays(y, m)));
    }

    // ---------------- building ----------------

    private static int dp(Activity a, float v) {
        return Views.dp(a, v);
    }

    private static TextView button(Activity a, Palette pal, String text, boolean accent, boolean wide, View.OnClickListener click) {
        return button(a, pal, text, accent, wide ? 16 : 14, wide, click);
    }

    private static TextView button(Activity a, Palette pal, String text, boolean accent, int sp, boolean wide, View.OnClickListener click) {
        TextView b = Views.text(a, text, sp, accent ? Color.WHITE : pal.text, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(a, wide ? 18 : 12), 0, dp(a, wide ? 18 : 12), 0);
        b.setBackground(accent ? Glass.accentPill(pal, dp(a, 26), a.getResources().getDisplayMetrics().density)
                : Glass.chip(pal, dp(a, 26), a.getResources().getDisplayMetrics().density));
        b.setOnClickListener(click);
        return b;
    }

    /** A header button with an icon; the text only on a wide screen (the label is the content description). */
    private static View pill(Activity a, Palette pal, String icon, String text, boolean accent, boolean wide, View.OnClickListener click) {
        float density = a.getResources().getDisplayMetrics().density;
        int fg = accent ? Color.WHITE : pal.text;
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(a, wide ? 16 : 12), 0, dp(a, wide ? 18 : 12), 0);
        b.setBackground(accent ? Glass.accentPill(pal, dp(a, 26), density) : Glass.chip(pal, dp(a, 26), density));
        b.setContentDescription(text);
        b.setOnClickListener(click);
        b.addView(Views.icon(a, icon, wide ? 24 : 22, fg));
        if (wide) {
            TextView t = Views.text(a, text, 16, fg, true);
            t.setSingleLine(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(dp(a, 8));
            b.addView(t, lp);
        }
        return b;
    }

    /** Adds the whole screen (header, view switch, body) to {@code content}. {@code listOpen}: the events list instead of the calendar. */
    static void build(Activity a, Palette pal, LinearLayout content, int view, long anchor, long today, boolean wide, boolean listOpen, Host host) {
        float density = a.getResources().getDisplayMetrics().density;
        int bh = dp(a, wide ? 52 : 46);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(a);
        back.setBackground(Glass.card(pal, dp(a, 26), density));
        ImageView bi = Views.icon(a, "back", 24, pal.text);
        bi.setScaleX(-1f);
        back.addView(bi, new FrameLayout.LayoutParams(dp(a, 24), dp(a, 24), Gravity.CENTER));
        back.setContentDescription("חזרה לדשבורד");
        back.setOnClickListener(v -> host.back());
        head.addView(back, new LinearLayout.LayoutParams(bh, bh));
        TextView t = Views.text(a, "לוח שנה", wide ? 26 : 21, pal.text, true);
        t.setPadding(dp(a, 14), 0, dp(a, 8), 0);
        if (pal.dark) t.setShadowLayer(dp(a, 2), 0, dp(a, 1), pal.shadow);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams famLp = new LinearLayout.LayoutParams(-2, bh);
        head.addView(pill(a, pal, "family", "אירועים משפחתיים", false, wide, x -> host.openFamily()), famLp);
        LinearLayout views = head;
        if (!wide) {
            views = new LinearLayout(a);
            views.setGravity(Gravity.CENTER_VERTICAL);
        }
        // "רשימה" is a view like the others, first child = rightmost (next to "יומי") in RTL; selecting it again keeps it open.
        LinearLayout.LayoutParams listLp = wide ? new LinearLayout.LayoutParams(-2, bh) : new LinearLayout.LayoutParams(0, nhOf(a, wide), 1);
        if (wide) listLp.setMarginStart(dp(a, 6));
        views.addView(button(a, pal, "רשימה", listOpen, wide, x -> { if (!listOpen) host.toggleList(); }), listLp);
        for (int v = 0; v < 3; v++) {
            final int vv = v;
            LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(-2, bh) : new LinearLayout.LayoutParams(0, nhOf(a, wide), 1);
            if (wide) lp.setMarginStart(dp(a, 6));
            else lp.setMarginStart(dp(a, 6));
            views.addView(button(a, pal, VIEWS[v], v == view && !listOpen, wide, x -> host.setView(vv)), lp);
        }
        content.addView(head, new LinearLayout.LayoutParams(-1, -2));
        if (views != head) {
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
            vlp.topMargin = dp(a, 8);
            content.addView(views, vlp);
        }

        if (listOpen) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
            lp.topMargin = dp(a, 8);
            content.addView(agendaList(a, pal, today, wide, host), lp);
            return;
        }
        LinearLayout nav = new LinearLayout(a);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        int nh = dp(a, wide ? 46 : 42);
        // In RTL "previous" is on the right.
        nav.addView(button(a, pal, "›", false, 30, wide, x -> host.move(-1)), new LinearLayout.LayoutParams(dp(a, wide ? 56 : 48), nh));
        TextView ttl = Views.text(a, title(view, anchor), wide ? 19 : 14, pal.text, true);
        ttl.setGravity(Gravity.CENTER);
        ttl.setMaxLines(2);
        if (pal.dark) ttl.setShadowLayer(dp(a, 2), 0, dp(a, 1), pal.shadow);
        nav.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(button(a, pal, "‹", false, 30, wide, x -> host.move(1)), new LinearLayout.LayoutParams(dp(a, wide ? 56 : 48), nh));
        LinearLayout.LayoutParams todayLp = new LinearLayout.LayoutParams(-2, nh);
        todayLp.setMarginStart(dp(a, 8));
        nav.addView(button(a, pal, "היום", false, wide, x -> host.today()), todayLp);
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(-1, -2);
        navLp.topMargin = dp(a, 8);
        content.addView(nav, navLp);

        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1);
        bodyLp.topMargin = dp(a, 8);
        if (view == MONTH) content.addView(month(a, pal, anchor, today, wide, host), bodyLp);
        else if (view == DAY) {
            android.widget.ScrollView sv = new android.widget.ScrollView(a);
            sv.setVerticalScrollBarEnabled(false);
            sv.setFillViewport(true);
            sv.addView(dayCard(a, pal, anchor, today, wide, true, host), new FrameLayout.LayoutParams(-1, -1));
            content.addView(sv, bodyLp);
        }
        else content.addView(wide ? week(a, pal, anchor, today, wide, host) : weekList(a, pal, anchor, today, host), bodyLp);
    }

    /** The upcoming events as a full-screen scrolling list, one card per event. */
    private static View agendaList(Activity a, Palette pal, long today, boolean wide, Host host) {
        float density = a.getResources().getDisplayMetrics().density;
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        List<CalendarAgenda.Row> rows = host.agenda();
        if (rows.isEmpty()) {
            TextView t = Views.text(a, "אין אירועים קרובים", wide ? 20 : 16, pal.sub, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(a, 40), 0, 0);
            box.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        int s1 = wide ? 20 : 17, s2 = wide ? 15 : 13;
        for (int i = 0; i < rows.size(); i++) {
            final CalendarAgenda.Row r = rows.get(i);
            int[] g = HebrewDate.gregorian(r.rd), h = HebrewDate.hebrew(r.rd);
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 12), dp(a, wide ? 10 : 8), dp(a, 12), dp(a, wide ? 10 : 8));
            android.graphics.drawable.GradientDrawable bg = Glass.card(pal, dp(a, 16), density);
            if (r.rd == today) bg.setStroke(dp(a, 2), pal.accent);
            row.setBackground(bg);
            row.setOnClickListener(v -> host.openDay(r.rd));
            LinearLayout date = new LinearLayout(a);
            date.setOrientation(LinearLayout.VERTICAL);
            date.setGravity(Gravity.CENTER);
            TextView wd = Views.text(a, WEEKDAYS[HebrewDate.weekday(r.rd)], s2 + 1, pal.text, true);
            wd.setGravity(Gravity.CENTER);
            date.addView(wd, new LinearLayout.LayoutParams(-1, -2));
            TextView gd = Views.text(a, g[2] + " " + MONTHS[g[1] - 1], s1, r.rd == today ? pal.accent : pal.text, true);
            gd.setGravity(Gravity.CENTER);
            date.addView(gd, new LinearLayout.LayoutParams(-1, -2));
            TextView hd = Views.text(a, HebrewDate.gimatria(h[2]) + " " + HebrewDate.monthName(h[0], h[1]), s2, pal.sub, false);
            hd.setGravity(Gravity.CENTER);
            date.addView(hd, new LinearLayout.LayoutParams(-1, -2));
            row.addView(date, new LinearLayout.LayoutParams(dp(a, wide ? 140 : 104), -2));
            LinearLayout info = new LinearLayout(a);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(a, 14), 0, 0, 0);
            int color = r.kind == CalendarAgenda.FAMILY ? pal.accent : r.kind == CalendarAgenda.EVENT ? pal.text : kindColor(pal, r.holidayKind);
            String title = (r.icon.isEmpty() ? "" : r.icon + " ") + (r.minute < 0 ? "" : ltr(timeText(r.minute)) + " ") + r.text;
            TextView tt = Views.text(a, title, s1, color, true);
            info.addView(tt, new LinearLayout.LayoutParams(-1, -2));
            String sub = CalendarAgenda.relative(today, r.rd);
            if (r.endRd > r.rd) {
                int[] e = HebrewDate.gregorian(r.endRd);
                sub += " · עד " + WEEKDAYS[HebrewDate.weekday(r.endRd)] + " " + e[2] + " " + MONTHS[e[1] - 1];
            }
            info.addView(Views.text(a, sub, s2, pal.sub, false), new LinearLayout.LayoutParams(-1, -2));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = dp(a, 6);
            box.addView(row, lp);
        }
        sv.addView(box, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    private static String timeText(int minute) {
        return String.format(java.util.Locale.US, "%02d:%02d", minute / 60, minute % 60);
    }

    private static int nhOf(Activity a, boolean wide) {
        return dp(a, wide ? 46 : 42);
    }

    private static int kindColor(Palette pal, int kind) {
        switch (kind) {
            case CalendarHolidays.CHAG: return pal.accent;
            case CalendarHolidays.FAST: return pal.error;
            case CalendarHolidays.MOED: return pal.good;
            default: return pal.sub;
        }
    }

    private static String ltr(String s) {
        return "⁦" + s + "⁩";
    }

    private static View week(Activity a, Palette pal, long anchor, long today, boolean wide, Host host) {
        LinearLayout row = new LinearLayout(a);
        row.setBaselineAligned(false);
        long start = weekStart(anchor);
        for (int i = 0; i < 7; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) lp.setMarginStart(dp(a, wide ? 8 : 4));
            row.addView(dayCard(a, pal, start + i, today, wide, false, host), lp);
        }
        return row;
    }

    /** The week on a narrow (portrait) screen: one row per day, Sunday on top. */
    private static View weekList(Activity a, Palette pal, long anchor, long today, Host host) {
        float density = a.getResources().getDisplayMetrics().density;
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        long start = weekStart(anchor);
        for (int i = 0; i < 7; i++) {
            long rd = start + i;
            int[] g = HebrewDate.gregorian(rd), h = HebrewDate.hebrew(rd);
            boolean rest = CalendarHolidays.isRest(rd), isToday = rd == today;
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
            android.graphics.drawable.GradientDrawable bg = Glass.card(pal, dp(a, 16), density);
            if (isToday) bg.setStroke(dp(a, 2), pal.accent);
            row.setBackground(bg);
            row.setOnClickListener(v -> host.openDay(rd));
            LinearLayout date = new LinearLayout(a);
            date.setOrientation(LinearLayout.VERTICAL);
            date.setGravity(Gravity.CENTER);
            TextView wd = Views.text(a, WEEKDAYS[HebrewDate.weekday(rd)], 14, rest ? pal.accent : pal.text, true);
            wd.setGravity(Gravity.CENTER);
            date.addView(wd, new LinearLayout.LayoutParams(-1, -2));
            TextView gd = Views.text(a, g[2] + " " + MONTHS[g[1] - 1], 17, isToday ? pal.accent : pal.text, true);
            gd.setGravity(Gravity.CENTER);
            date.addView(gd, new LinearLayout.LayoutParams(-1, -2));
            TextView hd = Views.text(a, HebrewDate.gimatria(h[2]) + " " + HebrewDate.monthName(h[0], h[1]), 13, pal.sub, false);
            hd.setGravity(Gravity.CENTER);
            date.addView(hd, new LinearLayout.LayoutParams(-1, -2));
            row.addView(date, new LinearLayout.LayoutParams(dp(a, 104), -2));
            LinearLayout info = new LinearLayout(a);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(a, 10), 0, 0, 0);
            for (CalendarHolidays.Item it : CalendarHolidays.forRata(rd)) {
                info.addView(Views.text(a, it.name, 15, kindColor(pal, it.kind), it.kind != CalendarHolidays.ROSH_CHODESH), new LinearLayout.LayoutParams(-1, -2));
            }
            int omer = CalendarHolidays.omerDay(rd);
            if (omer > 0) info.addView(Views.text(a, "עומר " + omer, 13, pal.sub, false), new LinearLayout.LayoutParams(-1, -2));
            for (CalendarTimes.Time tm : CalendarTimes.forRata(rd)) {
                info.addView(Views.text(a, tm.label + " " + ltr(tm.hhmm()), 13, pal.text, false), new LinearLayout.LayoutParams(-1, -2));
            }
            for (FamilyEvents.Occurrence o : host.familyOn(rd)) {
                info.addView(Views.text(a, o.icon() + " " + o.text(), 14, pal.accent, true), new LinearLayout.LayoutParams(-1, -2));
            }
            for (CalendarEvents.Event ev : host.eventsOn(rd)) {
                info.addView(Views.text(a, (ev.minute < 0 ? "" : ltr(ev.timeText()) + " ") + ev.title, 14, pal.text, true), new LinearLayout.LayoutParams(-1, -2));
            }
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = dp(a, 6);
            box.addView(row, lp);
        }
        sv.addView(box, new FrameLayout.LayoutParams(-1, -2));
        return sv;
    }

    /** One day as a card: weekday, Gregorian and Hebrew dates, holidays, omer, times. {@code big}: the day view. */
    private static View dayCard(Activity a, Palette pal, long rd, long today, boolean wide, boolean big, Host host) {
        float density = a.getResources().getDisplayMetrics().density;
        int[] g = HebrewDate.gregorian(rd), h = HebrewDate.hebrew(rd);
        boolean rest = CalendarHolidays.isRest(rd), isToday = rd == today;
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(a, big ? 18 : wide ? 8 : 4);
        c.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable bg = Glass.card(pal, dp(a, big ? 20 : 14), density);
        if (isToday) bg.setStroke(dp(a, 2), pal.accent);
        c.setBackground(bg);
        if (!big) c.setOnClickListener(v -> host.openDay(rd));

        int s1 = big ? 22 : wide ? 15 : 11, s2 = big ? 18 : wide ? 13 : 10, s3 = big ? 17 : wide ? 12 : 9;
        TextView wd = Views.text(a, WEEKDAYS[HebrewDate.weekday(rd)], s1, rest ? pal.accent : pal.text, true);
        wd.setGravity(Gravity.CENTER);
        wd.setSingleLine(true);
        c.addView(wd, new LinearLayout.LayoutParams(-1, -2));
        String gdate = g[2] + (big || g[2] == 1 ? " " + MONTHS[g[1] - 1] : "");
        TextView gd = Views.text(a, gdate, big ? 34 : wide ? 24 : 16, isToday ? pal.accent : pal.text, true);
        gd.setGravity(Gravity.CENTER);
        gd.setSingleLine(true);
        c.addView(gd, new LinearLayout.LayoutParams(-1, -2));
        String hdate = HebrewDate.gimatria(h[2]) + (h[2] == 1 || big ? " " + HebrewDate.monthName(h[0], h[1]) : "");
        TextView hd = Views.text(a, hdate, s2, pal.sub, false);
        hd.setGravity(Gravity.CENTER);
        hd.setSingleLine(true);
        c.addView(hd, new LinearLayout.LayoutParams(-1, -2));

        int gap = dp(a, big ? 8 : 5);
        for (CalendarHolidays.Item it : CalendarHolidays.forRata(rd)) {
            TextView t = Views.text(a, it.name, s3 + (big ? 2 : 0), kindColor(pal, it.kind), it.kind != CalendarHolidays.ROSH_CHODESH);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            c.addView(t, lp);
        }
        int omer = CalendarHolidays.omerDay(rd);
        if (omer > 0) {
            TextView t = Views.text(a, big ? omerText(omer) : "עומר " + omer, s3, pal.sub, false);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            c.addView(t, lp);
        }
        List<CalendarTimes.Time> times = CalendarTimes.forRata(rd);
        for (CalendarTimes.Time tm : times) {
            TextView t = Views.text(a, tm.label + " " + ltr(tm.hhmm()), s3, pal.text, false);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            c.addView(t, lp);
        }
        for (FamilyEvents.Occurrence o : host.familyOn(rd)) {
            TextView t = Views.text(a, o.icon() + " " + o.text() + (big ? " (" + o.basis() + ")" : ""), s3 + (big ? 1 : 0), pal.accent, true);
            t.setGravity(Gravity.CENTER);
            if (big) {
                t.setPadding(dp(a, 14), dp(a, wide ? 2 : 8), dp(a, 14), dp(a, wide ? 2 : 8));
                t.setBackground(Glass.chip(pal, dp(a, 16), density));
                t.setOnClickListener(v -> host.editFamily(o.event.id));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            c.addView(t, lp);
        }
        for (CalendarEvents.Event ev : host.eventsOn(rd)) {
            TextView t = Views.text(a, (ev.minute < 0 ? "" : ltr(ev.timeText()) + " ") + ev.title, s3 + (big ? 1 : 0), pal.text, true);
            t.setGravity(Gravity.CENTER);
            if (big) {
                t.setPadding(dp(a, 14), dp(a, 8), dp(a, 14), dp(a, 8));
                t.setBackground(Glass.chip(pal, dp(a, 16), density));
                t.setOnClickListener(v -> host.editEvent(ev.id));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            c.addView(t, lp);
        }
        if (big) {
            TextView add = button(a, pal, "הוסף אירוע", true, wide, x -> host.addEvent(rd));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(a, wide ? 50 : 46));
            lp.topMargin = dp(a, 16);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            c.addView(add, lp);
        }
        return c;
    }

    /** "יום 12 לעומר · שבוע אחד ו-5 ימים". */
    static String omerText(int n) {
        String s = "היום " + n + " לעומר";
        int w = n / 7, d = n % 7;
        if (w == 0) return s;
        String weeks = w == 1 ? "שבוע אחד" : w + " שבועות";
        return s + " · " + weeks + (d == 0 ? "" : " ו-" + (d == 1 ? "יום אחד" : d + " ימים"));
    }

    private static View month(Activity a, Palette pal, long anchor, long today, boolean wide, Host host) {
        int[] g = HebrewDate.gregorian(anchor);
        long first = HebrewDate.rata(g[0], g[1], 1);
        long gridStart = weekStart(first);
        int days = monthDays(g[0], g[1]);
        int rows = (int) Math.ceil((HebrewDate.weekday(first) + days) / 7.0);
        float density = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout names = new LinearLayout(a);
        for (int i = 0; i < 7; i++) {
            TextView t = Views.text(a, WEEKDAYS[i], wide ? 15 : 11, i == 6 ? pal.accent : pal.sub, true);
            t.setGravity(Gravity.CENTER);
            names.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(names, new LinearLayout.LayoutParams(-1, -2));
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(a);
            row.setBaselineAligned(false);
            for (int i = 0; i < 7; i++) {
                long rd = gridStart + r * 7L + i;
                boolean inMonth = rd >= first && rd < first + days;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(dp(a, 2), dp(a, 2), dp(a, 2), dp(a, 2));
                row.addView(monthCell(a, pal, rd, today, inMonth, wide, density, host), lp);
            }
            box.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        return box;
    }

    private static View monthCell(Activity a, Palette pal, long rd, long today, boolean inMonth, boolean wide, float density, Host host) {
        int[] g = HebrewDate.gregorian(rd), h = HebrewDate.hebrew(rd);
        boolean rest = CalendarHolidays.isRest(rd);
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(a, wide ? 8 : 3), dp(a, wide ? 4 : 2), dp(a, wide ? 8 : 3), dp(a, 2));
        android.graphics.drawable.GradientDrawable bg = Glass.card(pal, dp(a, 10), density);
        if (rd == today) bg.setStroke(dp(a, 2), pal.accent);
        c.setBackground(bg);
        c.setAlpha(inMonth ? 1f : 0.45f);
        c.setOnClickListener(v -> host.openDay(rd));
        // The Gregorian date at the right edge of the cell, the Hebrew date at the left edge.
        FrameLayout top = new FrameLayout(a);
        TextView gd = Views.text(a, String.valueOf(g[2]), wide ? 18 : 13, rd == today ? pal.accent : rest ? pal.accent : pal.text, true);
        top.addView(gd, new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        TextView hd = Views.text(a, HebrewDate.gimatria(h[2]) + (h[2] == 1 && wide ? " " + HebrewDate.monthName(h[0], h[1]) : ""), wide ? 12 : 9, pal.sub, false);
        hd.setSingleLine(true);
        top.addView(hd, new FrameLayout.LayoutParams(-2, -2, Gravity.LEFT | Gravity.CENTER_VERTICAL));
        c.addView(top, new LinearLayout.LayoutParams(-1, -2));
        int shown = 0;
        for (CalendarHolidays.Item it : CalendarHolidays.forRata(rd)) {
            if (shown++ >= 2) break;
            TextView t = Views.text(a, wide ? it.name : "●", wide ? 12 : 9, kindColor(pal, it.kind), false);   // narrow cells: a coloured dot, the names are in the week and day views
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            c.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        List<FamilyEvents.Occurrence> fam = host.familyOn(rd);
        List<CalendarEvents.Event> evs = host.eventsOn(rd);
        if (wide) {
            int room = Math.max(0, 2 - Math.min(shown, 2));
            for (FamilyEvents.Occurrence o : fam) {
                if (room-- <= 0) break;
                TextView t = Views.text(a, o.icon() + " " + o.event.name, 12, pal.accent, true);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                c.addView(t, new LinearLayout.LayoutParams(-1, -2));
            }
            for (CalendarEvents.Event ev : evs) {
                if (room-- <= 0) break;
                TextView t = Views.text(a, "• " + ev.title, 12, pal.text, false);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                c.addView(t, new LinearLayout.LayoutParams(-1, -2));
            }
        } else if (!fam.isEmpty() || !evs.isEmpty()) {
            TextView t = Views.text(a, (fam.isEmpty() ? "" : fam.get(0).icon()) + (evs.isEmpty() ? "" : "•"), 10, pal.accent, true);
            t.setSingleLine(true);
            c.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        if (HebrewDate.weekday(rd) == 5 || (CalendarHolidays.isRest(rd + 1) && !rest)) {
            CalendarTimes.Time candles = null;
            for (CalendarTimes.Time tm : CalendarTimes.forRata(rd)) if (candles == null && tm.label.startsWith("הדלקת נרות")) candles = tm;
            if (candles != null) {
                TextView t = Views.text(a, ltr(candles.hhmm()) + " 🕯", wide ? 12 : 9, pal.text, false);
                t.setSingleLine(true);
                c.addView(t, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        return c;
    }
}
