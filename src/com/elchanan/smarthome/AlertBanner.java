package com.elchanan.smarthome;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A TV-news style bar for the red-alert feed: a coloured label block (the state and how many settlements) and a
 * scrolling line with the settlements. Attached by MainActivity to the window's decor view, above everything.
 */
final class AlertBanner extends LinearLayout {

    static final int RED = 0xFFC62828, ORANGE = 0xFFE65100, GREEN = 0xFF2E7D32;

    private final TextView head, count, ticker;
    private final LinearLayout label;
    private RedAlert.Kind shown = RedAlert.Kind.NONE;
    private String shownText = "";

    AlertBanner(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        setContentDescription("התרעות פיקוד העורף. נגיעה מסתירה");

        label = new LinearLayout(c);
        label.setOrientation(VERTICAL);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(14), dp(4), dp(14), dp(4));
        head = new TextView(c);
        head.setTextColor(Color.WHITE);
        head.setTextSize(20);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setSingleLine(true);
        head.setGravity(Gravity.CENTER);
        count = new TextView(c);
        count.setTextColor(0xFFFFE0E0);
        count.setTextSize(12);
        count.setSingleLine(true);
        count.setGravity(Gravity.CENTER);
        label.addView(head);
        label.addView(count);
        addView(label, new LayoutParams(-2, -1));

        ticker = new TextView(c);
        ticker.setTextColor(Color.WHITE);
        ticker.setTextSize(20);
        ticker.setTypeface(Typeface.DEFAULT_BOLD);
        ticker.setSingleLine(true);
        ticker.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        ticker.setMarqueeRepeatLimit(-1);
        ticker.setHorizontallyScrolling(true);
        ticker.setGravity(Gravity.CENTER_VERTICAL);
        ticker.setPadding(dp(16), 0, dp(16), 0);
        ticker.setFocusable(false);
        LayoutParams tl = new LayoutParams(0, -1, 1);
        addView(ticker, tl);
        setMinimumHeight(dp(60));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Shows the state. A repeated call with the same settlements keeps the scroll position. */
    void show(RedAlert.Banner b) {
        int base = b.kind == RedAlert.Kind.PRE ? ORANGE : b.kind == RedAlert.Kind.RELEASE ? GREEN : RED;
        String text = TextUtils.join("   •   ", b.areas);
        if (b.kind == shown && text.equals(shownText)) return;
        shown = b.kind;
        shownText = text;
        GradientDrawable bar = new GradientDrawable();
        bar.setColor(base);
        setBackground(bar);
        GradientDrawable lb = new GradientDrawable();
        lb.setColor(darker(base));
        label.setBackground(lb);
        head.setText(RedAlert.headline(b.kind, ""));
        count.setText(b.areas.isEmpty() ? "" : b.areas.size() == 1 ? "יישוב אחד" : b.areas.size() + " יישובים");
        count.setVisibility(b.areas.isEmpty() ? View.GONE : View.VISIBLE);
        ticker.setText(b.areas.isEmpty() ? "אפשר לצאת מהמרחב המוגן" : text);
        ticker.setSelected(false);
        ticker.setSelected(true);   // starts the marquee
    }

    private static int darker(int c) {
        return Color.rgb((int) (Color.red(c) * 0.72f), (int) (Color.green(c) * 0.72f), (int) (Color.blue(c) * 0.72f));
    }
}
