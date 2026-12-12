package com.elchanan.smarthome;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * A popup in the look of the app: a dimmed scrim and a centred glass card, added on top of the main screen
 * (not a system dialog, so it follows the theme and shows up in the screenshot renders). Title, scrolling body
 * (text, notes, tappable rows, check rows) and a row of buttons. Back closes it (see MainActivity.onBackPressed).
 */
final class GlassSheet {
    private final Context ctx;
    private final Palette pal;
    private final FrameLayout host;
    private final FrameLayout scrim;
    private final LinearLayout card;
    private final LinearLayout body;
    private final LinearLayout buttons;
    private final TextView title;
    private boolean shown;

    GlassSheet(Context c, Palette p, FrameLayout host, String titleText) {
        ctx = c;
        pal = p;
        this.host = host;
        scrim = new FrameLayout(c);
        scrim.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scrim.setBackgroundColor(p.dark ? 0xB3000000 : 0x80000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> dismiss());

        card = new LinearLayout(c) {
            @Override
            protected void onMeasure(int w, int h) {
                // never taller than 92% of the screen: the body scrolls instead
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(h) * 0.92f), MeasureSpec.AT_MOST));
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);   // taps on the card must not reach the scrim
        card.setBackground(Views.shape(p.dark ? 0xF5241E18 : 0xFAFFF9F0, p.stroke, dp(1.5f), dp(24)));
        card.setPadding(dp(20), dp(18), dp(20), dp(16));

        title = Views.text(c, titleText, 20, p.text, true);
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setVerticalFadingEdgeEnabled(true);   // a hint that there is more below
        sv.setFadingEdgeLength(dp(28));
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1);
        slp.topMargin = dp(12);
        card.addView(sv, slp);

        buttons = new LinearLayout(c);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(14);
        card.addView(buttons, blp);

        boolean wide = c.getResources().getConfiguration().screenWidthDp >= 700;
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(wide ? dp(560) : -1, -2, Gravity.CENTER);
        clp.setMargins(dp(14), dp(14), dp(14), dp(14));
        scrim.addView(card, clp);
    }

    private int dp(float v) {
        return Views.dp(ctx, v);
    }

    boolean isShowing() {
        return shown;
    }

    void show() {
        if (shown || host == null) return;
        shown = true;
        host.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(160).start();
    }

    void dismiss() {
        if (!shown) return;
        shown = false;
        scrim.animate().cancel();
        if (scrim.getParent() instanceof ViewGroup) ((ViewGroup) scrim.getParent()).removeView(scrim);
    }

    // ---- body ----

    GlassSheet add(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (body.getChildCount() > 0) lp.topMargin = dp(8);
        body.addView(v, lp);
        return this;
    }

    /** A paragraph. */
    GlassSheet text(String s) {
        TextView t = Views.text(ctx, s, 15, pal.text, false);
        t.setLineSpacing(0, 1.15f);
        return add(t);
    }

    /** Small grey text. */
    GlassSheet note(String s) {
        TextView t = Views.text(ctx, s, 13, pal.sub, false);
        t.setLineSpacing(0, 1.1f);
        return add(t);
    }

    /** A small heading above a group. */
    GlassSheet section(String s) {
        TextView t = Views.text(ctx, s, 13, pal.sub, true);
        add(t);
        ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(body.getChildCount() > 1 ? 14 : 0);
        return this;
    }

    /** A box with a tinted background and a coloured border, for a status or a warning. */
    LinearLayout box(int stroke) {
        LinearLayout b = new LinearLayout(ctx);
        b.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = Glass.chip(pal, dp(14), ctx.getResources().getDisplayMetrics().density);
        if (stroke != 0) g.setStroke(dp(1.5f), stroke);
        b.setBackground(g);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        return b;
    }

    TextView line(String s, int sp, int color, boolean bold) {
        TextView t = Views.text(ctx, s, sp, color, bold);
        t.setLineSpacing(0, 1.1f);
        return t;
    }

    /** A tappable row: title, optional grey second line, a chevron. Closes the popup, then runs {@code act}. */
    GlassSheet row(String titleText, String sub, boolean danger, Runnable act) {
        LinearLayout r = rowBase();
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Views.text(ctx, titleText, 16, danger ? pal.error : pal.text, true));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Views.text(ctx, sub, 13, pal.sub, false);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chev = Views.text(ctx, "‹", 24, pal.sub, false);
        r.addView(chev);
        r.setOnClickListener(v -> {
            dismiss();
            act.run();
        });
        return add(r);
    }

    /** A check row for a multi-select. {@code reason} non-null = not selectable, shown in red. */
    GlassSheet check(String titleText, String sub, String reason, boolean checked, java.util.function.Consumer<Boolean> on) {
        LinearLayout r = rowBase();
        final boolean enabled = reason == null;
        final TextView box = Views.text(ctx, "", 16, Color.WHITE, true);
        box.setGravity(Gravity.CENTER);
        final boolean[] state = {checked && enabled};
        paintBox(box, state[0], enabled);
        r.addView(box, new LinearLayout.LayoutParams(dp(26), dp(26)));
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Views.text(ctx, titleText, 16, pal.text, true));
        if (reason != null) col.addView(Views.text(ctx, "לא נתמך: " + reason, 13, pal.error, false));
        else if (sub != null && !sub.isEmpty()) col.addView(Views.text(ctx, sub, 13, pal.sub, false));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
        clp.setMarginStart(dp(12));
        r.addView(col, clp);
        if (enabled) {
            r.setOnClickListener(v -> {
                state[0] = !state[0];
                paintBox(box, state[0], true);
                on.accept(state[0]);
            });
        } else {
            r.setAlpha(0.55f);
        }
        return add(r);
    }

    private void paintBox(TextView box, boolean on, boolean enabled) {
        box.setText(on ? "✓" : "");
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(7));
        if (on) {
            g.setColor(pal.accent);
            g.setStroke(dp(2), pal.accent);
        } else {
            g.setColor(0);
            g.setStroke(dp(2), enabled ? pal.sub : pal.track);
        }
        box.setBackground(g);
    }

    private LinearLayout rowBase() {
        LinearLayout r = new LinearLayout(ctx);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable bg = Glass.chip(pal, dp(14), ctx.getResources().getDisplayMetrics().density);
        r.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.dark ? 0x40FFFFFF : 0x30000000), bg, null));
        r.setClickable(true);
        return r;
    }

    // ---- buttons ----

    /** Accent button. Closes the popup, then runs {@code act} (may be null). */
    GlassSheet primary(String label, Runnable act) {
        return button(label, Glass.accentPill(pal, dp(24), ctx.getResources().getDisplayMetrics().density), Color.WHITE, act);
    }

    GlassSheet danger(String label, Runnable act) {
        return button(label, Glass.dangerPill(pal, dp(24), ctx.getResources().getDisplayMetrics().density), Color.WHITE, act);
    }

    GlassSheet secondary(String label, Runnable act) {
        return button(label, Glass.chip(pal, dp(24), ctx.getResources().getDisplayMetrics().density), pal.text, act);
    }

    private GlassSheet button(String label, GradientDrawable bg, int color, Runnable act) {
        TextView b = Views.text(ctx, label, 16, color, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), bg, null));
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setClickable(true);
        b.setOnClickListener(v -> {
            dismiss();
            if (act != null) act.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (buttons.getChildCount() > 0) lp.setMarginStart(dp(10));
        buttons.addView(b, lp);
        return this;
    }
}
