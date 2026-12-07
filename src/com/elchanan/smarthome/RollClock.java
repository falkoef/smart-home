package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * A "HH:mm" clock whose digits roll: when a digit changes, the old one moves up and out while the new one comes
 * up from below. The colon blinks (it keeps its width). Digits sit in equal-width cells, so nothing shifts.
 * Used by the dashboard clock ({@link #autoRun}) and the screen saver ({@link #setTime}).
 */
final class RollClock extends View {
    static final long ROLL_MS = 450;

    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private String text = "", prev = "";
    private boolean colon = true;
    private float progress = 1f;
    private ValueAnimator anim;
    private float shadowR, shadowDy;
    private int shadowColor;
    private float digitW, colonW;

    RollClock(Context c) {
        super(c);
        paint.setTextAlign(Paint.Align.LEFT);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
    }

    void setTextSp(float sp) {
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
        measureCells();
        requestLayout();
        invalidate();
    }

    void setTypeface(Typeface t) {
        paint.setTypeface(t);
        measureCells();
        requestLayout();
        invalidate();
    }

    void setColor(int c) {
        paint.setColor(c);
        invalidate();
    }

    /** Like TextView.setShadowLayer; a color with alpha 0 means no shadow. */
    void setShadow(float radius, float dy, int color) {
        shadowR = radius;
        shadowDy = dy;
        shadowColor = color;
        invalidate();
    }

    private void measureCells() {
        float w = 0;
        for (char ch = '0'; ch <= '9'; ch++) w = Math.max(w, paint.measureText(String.valueOf(ch)));
        digitW = w;
        colonW = paint.measureText(":");
    }

    private float textWidth() {
        float w = 0;
        for (int i = 0; i < text.length(); i++) w += text.charAt(i) == ':' ? colonW : digitW;
        return w;
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        if (digitW == 0) measureCells();
        Paint.FontMetrics fm = paint.getFontMetrics();
        int w = resolveSize((int) Math.ceil(Math.max(textWidth(), 5 * digitW)) + getPaddingLeft() + getPaddingRight(), wSpec);
        int h = resolveSize((int) Math.ceil(fm.descent - fm.ascent) + getPaddingTop() + getPaddingBottom(), hSpec);
        setMeasuredDimension(w, h);
    }

    /**
     * Shows {@code hhmm} ("14:07"). Digits that differ from the last text roll; the first text appears at once.
     * {@code colonOn} false hides the colon (the blink).
     */
    void setTime(String hhmm, boolean colonOn) {
        colon = colonOn;
        if (!hhmm.equals(text)) {
            boolean first = text.isEmpty();
            prev = text;
            text = hhmm;
            setContentDescription(hhmm);
            if (!first && prev.length() == text.length() && isShown()) {
                startRoll();
            } else {
                progress = 1f;
            }
            if (prev.length() != text.length()) requestLayout();
        }
        invalidate();
    }

    private void startRoll() {
        if (anim != null) anim.cancel();
        progress = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(ROLL_MS);
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    /** For tests and screenshots: freezes the roll at {@code p} (0 = old digits, 1 = settled). */
    void setRollProgress(float p) {
        if (anim != null) anim.cancel();
        progress = p;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        if (text.isEmpty()) return;
        Paint.FontMetrics fm = paint.getFontMetrics();
        float lineH = fm.descent - fm.ascent;
        float base = getPaddingTop() - fm.ascent;
        float x = (getWidth() - textWidth()) / 2f;
        int baseColor = paint.getColor();
        cv.save();
        cv.clipRect(0, 0, getWidth(), getHeight());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ':') {
                if (colon) drawChar(cv, ":", x + (colonW - paint.measureText(":")) / 2f, base, baseColor, 1f);
                x += colonW;
                continue;
            }
            boolean rolling = progress < 1f && i < prev.length() && prev.charAt(i) != ch;
            float cx = x + (digitW - paint.measureText(String.valueOf(ch))) / 2f;
            if (!rolling) {
                drawChar(cv, String.valueOf(ch), cx, base, baseColor, 1f);
            } else {
                float shift = lineH * 0.9f;
                String o = String.valueOf(prev.charAt(i));
                drawChar(cv, o, x + (digitW - paint.measureText(o)) / 2f, base - progress * shift, baseColor, 1f - progress);
                drawChar(cv, String.valueOf(ch), cx, base + (1f - progress) * shift, baseColor, progress);
            }
            x += digitW;
        }
        cv.restore();
        paint.setColor(baseColor);
        paint.clearShadowLayer();
    }

    private void drawChar(Canvas cv, String s, float x, float y, int color, float alpha) {
        paint.setColor(color);
        paint.setAlpha(Math.round(Color.alpha(color) * alpha));
        if (Color.alpha(shadowColor) > 0) {
            paint.setShadowLayer(shadowR, 0, shadowDy, Color.argb(Math.round(Color.alpha(shadowColor) * alpha), Color.red(shadowColor), Color.green(shadowColor), Color.blue(shadowColor)));
        } else {
            paint.clearShadowLayer();
        }
        cv.drawText(s, x, y, paint);
    }

    // ---- a clock that runs by itself (the dashboard) ----

    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
    private boolean running;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            fmt.setTimeZone(java.util.TimeZone.getDefault());
            setTime(fmt.format(new Date(now)), (now / 1000) % 2 == 0);
            if (running) postDelayed(this, 1000 - System.currentTimeMillis() % 1000 + 5);
        }
    };

    /** Shows the device time now and keeps it right (every second) for as long as the view is attached. */
    void autoRun() {
        long now = System.currentTimeMillis();
        fmt.setTimeZone(java.util.TimeZone.getDefault());
        setTime(fmt.format(new Date(now)), true);
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                running = true;
                removeCallbacks(tick);
                post(tick);
            }

            @Override public void onViewDetachedFromWindow(View v) {
                running = false;
                removeCallbacks(tick);
            }
        });
    }
}
