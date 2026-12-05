package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Mini wall-switch rocker: a dash in the top half = on, in the bottom half = off. No text. */
final class Rocker extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float pos;             // 1 = on (top), 0 = off (bottom)
    private int trackColor, onColor, offColor;
    private ValueAnimator anim;

    Rocker(Context c) {
        super(c);
        setClickable(false);
    }

    void style(int track, int on, int off) {
        trackColor = track;
        onColor = on;
        offColor = off;
        invalidate();
    }

    void set(boolean on) {
        if (anim != null) anim.cancel();
        pos = on ? 1f : 0f;
        invalidate();
    }

    void animateTo(boolean on) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(pos, on ? 1f : 0f);
        anim.setDuration(180);
        anim.addUpdateListener(a -> {
            pos = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float rad = w / 2.2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackColor);
        r.set(0, 0, w, h);
        canvas.drawRoundRect(r, rad, rad, paint);

        float pad = w * 0.1f, thumbH = (h - pad * 2) / 2f;
        float top = pad + (1f - pos) * thumbH;
        int color = blend(offColor, onColor, pos);
        paint.setColor(color);
        r.set(pad, top, w - pad, top + thumbH);
        canvas.drawRoundRect(r, rad * 0.8f, rad * 0.8f, paint);

        // The dash: dark on the lit thumb so it reads on both themes.
        paint.setColor(0xB3000000);
        float dw = (w - pad * 2) * 0.42f, dh = Math.max(2f, w * 0.07f), cy = top + thumbH / 2f;
        r.set(w / 2f - dw / 2f, cy - dh / 2f, w / 2f + dw / 2f, cy + dh / 2f);
        canvas.drawRoundRect(r, dh, dh, paint);
    }

    private static int blend(int a, int b, float t) {
        int ar = a >>> 24, rr = (a >> 16) & 255, gg = (a >> 8) & 255, bb = a & 255;
        int br = b >>> 24, rr2 = (b >> 16) & 255, gg2 = (b >> 8) & 255, bb2 = b & 255;
        return ((int) (ar + (br - ar) * t) << 24) | ((int) (rr + (rr2 - rr) * t) << 16)
                | ((int) (gg + (gg2 - gg) * t) << 8) | (int) (bb + (bb2 - bb) * t);
    }
}
