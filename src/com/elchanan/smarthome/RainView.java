package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.view.View;

/**
 * Slanted rain streaks falling over the weather card. Runs only while the view is actually visible
 * (stops when the app is in the background or the screen is off) and not at all when the system
 * has animations turned off.
 */
final class RainView extends View {

    private final int DROPS;
    private final float scale;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x, len, speed, phase;
    private boolean running;
    private long start;

    RainView(Context c) {
        this(c, 18, 1f);
    }

    /** @param drops number of streaks; @param scale streak length/travel scale (small chips use less than 1). */
    RainView(Context c, int drops, float scale) {
        super(c);
        DROPS = drops;
        this.scale = scale;
        x = new float[DROPS]; len = new float[DROPS]; speed = new float[DROPS]; phase = new float[DROPS];
        setWillNotDraw(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < DROPS; i++) {
            x[i] = ((i * 57) % 100) / 100f;
            len[i] = 16 + (i % 3) * 8;
            speed[i] = 1f / (0.7f + ((i * 13) % 50) / 100f);   // heights per second
            phase[i] = ((i * 37) % 120) / 120f;
        }
    }

    private static boolean animationsOn() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        boolean want = visible && animationsOn();
        if (want && !running) {
            running = true;
            start = System.nanoTime();
            postInvalidateOnAnimation();
        } else if (!want) {
            running = false;
        }
    }

    /**
     * Rain only covers what its parent already is: without this a View under an AT_MOST spec reports the whole
     * height on offer, which made rainy forecast chips (and the card) stretch while a dry day stayed short.
     */
    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : 0;
        int h = MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(hSpec) : 0;
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float t = running ? (System.nanoTime() - start) / 1e9f : 0f;
        paint.setStrokeWidth(1.5f * d * Math.max(scale, 0.6f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Faint on purpose: the streaks sit behind the text of the card, and must not fight it for attention.
        paint.setColor(scale < 1f ? 0x33AADCFF : 0x40AADCFF);
        float slant = 0.21f; // ~12 degrees
        for (int i = 0; i < DROPS; i++) {
            float travel = h + 60 * d * scale;
            float y = ((t * speed[i] + phase[i]) % 1f) * travel - 40 * d * scale;
            float l = len[i] * d * scale;
            float x0 = x[i] * w + y * slant * 0.3f;
            canvas.drawLine(x0, y, x0 - l * slant, y + l, paint);
        }
        if (running) postInvalidateOnAnimation();
    }
}
