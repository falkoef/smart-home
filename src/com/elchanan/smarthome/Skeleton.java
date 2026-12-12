package com.elchanan.smarthome;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/**
 * A blinking placeholder card for data that has not arrived yet (device tiles and the weather card on a cold start).
 * It pulses its alpha while attached to a window and stops when removed, so the real content replacing it
 * costs nothing. Draws the glass card with grey bars where the icon and the texts will be.
 */
final class Skeleton extends View {
    static final int TILE = 0, WEATHER = 1, SENSOR = 2;

    private final Palette pal;
    private final int kind;
    private final float d;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final android.graphics.drawable.GradientDrawable card;
    private ObjectAnimator pulse;

    Skeleton(Context c, Palette pal, int kind) {
        super(c);
        this.pal = pal;
        this.kind = kind;
        d = c.getResources().getDisplayMetrics().density;
        card = Glass.card(pal, 20 * d, d);
        bar.setColor(pal.sub);
        setContentDescription("טוען");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Wrap-content has no meaning for a drawing: ask for a sensible height unless the parent fixes one. */
    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(hSpec) : Math.round((kind == SENSOR ? 120 : 150) * d);
        setMeasuredDimension(w, h);
    }

    /** Pulses a view's alpha while it is on screen. The caller replaces the view when the data arrives. */
    static void pulse(View v) {
        final ObjectAnimator[] a = new ObjectAnimator[1];
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) {
                a[0] = ObjectAnimator.ofFloat(x, ALPHA, 1f, 0.45f);
                a[0].setDuration(900);
                a[0].setRepeatCount(ObjectAnimator.INFINITE);
                a[0].setRepeatMode(ObjectAnimator.REVERSE);
                a[0].setInterpolator(new AccelerateDecelerateInterpolator());
                a[0].start();
            }
            @Override public void onViewDetachedFromWindow(View x) {
                if (a[0] != null) a[0].cancel();
                x.setAlpha(1f);
            }
        });
    }

    /** A gentle sway of a view (the vacuum while it cleans). Stops when the view leaves the window; off when animations are off. */
    static void wobble(View v) {
        final ObjectAnimator[] a = new ObjectAnimator[1];
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) {
                if (android.os.Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
                a[0] = ObjectAnimator.ofFloat(x, ROTATION, -7f, 7f);
                a[0].setDuration(1100);
                a[0].setRepeatCount(ObjectAnimator.INFINITE);
                a[0].setRepeatMode(ObjectAnimator.REVERSE);
                a[0].setInterpolator(new AccelerateDecelerateInterpolator());
                a[0].start();
            }
            @Override public void onViewDetachedFromWindow(View x) {
                if (a[0] != null) a[0].cancel();
                x.setRotation(0f);
            }
        });
    }

    /** A text whose value is not known yet: a pulsing bar of the size the text would have ({@code sample}). */
    static void blink(android.widget.TextView t, Palette pal, String sample) {
        float d = t.getResources().getDisplayMetrics().density;
        t.setText(sample);
        t.setTextColor(0);
        t.setShadowLayer(0, 0, 0, 0);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(pal.sub);
        g.setAlpha(barAlpha(pal));
        g.setCornerRadius(6 * d);
        t.setBackground(g);
        pulse(t);
    }

    static int barAlpha(Palette pal) {
        return pal.dark ? 0x55 : 0x40;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pulse = ObjectAnimator.ofFloat(this, ALPHA, 1f, 0.45f);
        pulse.setDuration(900);
        pulse.setRepeatCount(ObjectAnimator.INFINITE);
        pulse.setRepeatMode(ObjectAnimator.REVERSE);
        pulse.setInterpolator(new AccelerateDecelerateInterpolator());
        pulse.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pulse != null) pulse.cancel();
        pulse = null;
        setAlpha(1f);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        card.setBounds(0, 0, w, h);
        card.draw(cv);
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        float pad = 16 * d;
        bar.setAlpha(barAlpha(pal));
        if (kind == TILE) {
            float icon = Math.min(38 * d, h * 0.34f);
            block(cv, w, rtl, pad, pad, icon, icon, icon * 0.3f);
            float nameW = Math.min(w - 2 * pad, w * 0.62f), nameH = 12 * d;
            block(cv, w, rtl, pad, h - pad - 2 * nameH - 8 * d, nameW, nameH, nameH / 2);
            block(cv, w, rtl, pad, h - pad - nameH, nameW * 0.55f, nameH, nameH / 2);
        } else if (kind == SENSOR) {
            float big = 36 * d;
            block(cv, w, rtl, pad, pad, w * 0.4f, 14 * d, 7 * d);
            block(cv, w, rtl, pad, pad + 14 * d + 12 * d, big * 2.2f, big, big * 0.3f);
            block(cv, w, rtl, pad, h - pad - 14 * d, w * 0.3f, 12 * d, 6 * d);
        } else {
            float big = Math.min(46 * d, h * 0.3f);
            block(cv, w, rtl, pad, pad, big * 1.8f, big, big * 0.3f);
            block(cv, w, rtl, pad, pad + big + 10 * d, w * 0.45f, 12 * d, 6 * d);
            float chip = Math.min(h * 0.28f, 64 * d), gap = 8 * d, cw = (w - 2 * pad - 4 * gap) / 5f;
            if (h > pad * 2 + big + 40 * d + chip) {
                for (int i = 0; i < 5; i++) block(cv, w, rtl, pad + i * (cw + gap), h - pad - chip, cw, chip, 12 * d);
            }
        }
    }

    /** A rounded bar placed `start` px from the start edge (right in RTL). */
    private void block(Canvas cv, int w, boolean rtl, float start, float top, float bw, float bh, float rad) {
        float left = rtl ? w - start - bw : start;
        r.set(left, top, left + bw, top + bh);
        cv.drawRoundRect(r, rad, rad, bar);
    }
}
