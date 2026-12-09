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
    static final int TILE = 0, WEATHER = 1;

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
        bar.setAlpha(0x55);
        if (kind == TILE) {
            float icon = Math.min(38 * d, h * 0.34f);
            block(cv, w, rtl, pad, pad, icon, icon, icon * 0.3f);
            float nameW = Math.min(w - 2 * pad, w * 0.62f), nameH = 12 * d;
            block(cv, w, rtl, pad, h - pad - 2 * nameH - 8 * d, nameW, nameH, nameH / 2);
            block(cv, w, rtl, pad, h - pad - nameH, nameW * 0.55f, nameH, nameH / 2);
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
