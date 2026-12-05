package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * Slanted rain streaks falling over the weather card. Runs only while the view is actually visible
 * (stops when the app is in the background or the screen is off) and not at all when the system
 * has animations turned off.
 */
final class RainView extends View {

    private static final int DROPS = 18;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x = new float[DROPS], len = new float[DROPS], speed = new float[DROPS], phase = new float[DROPS];
    private boolean running;
    private long start;

    RainView(Context c) {
        super(c);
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
        paint.setStrokeWidth(2 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float slant = 0.21f; // ~12 degrees
        for (int i = 0; i < DROPS; i++) {
            float travel = h + 60 * d;
            float y = ((t * speed[i] + phase[i]) % 1f) * travel - 40 * d;
            float l = len[i] * d;
            float x0 = x[i] * w + y * slant * 0.3f;
            paint.setShader(new LinearGradient(x0, y, x0 - l * slant, y + l, 0x00A0D7FF, 0x8CAADCFF, Shader.TileMode.CLAMP));
            canvas.drawLine(x0, y, x0 - l * slant, y + l, paint);
        }
        paint.setShader(null);
        if (running) postInvalidateOnAnimation();
    }
}
