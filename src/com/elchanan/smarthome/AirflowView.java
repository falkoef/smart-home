package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/**
 * Air coming out of the AC: wavy streams drifting down and fanning out from the outlet. The colour says what
 * kind of air (cold, hot, fan, dry, auto) and the number and speed of the streams say how strong (fan speed).
 * Draws nothing while the AC is off. The phase comes from the system clock, so re-rendering the card does not
 * restart the animation. Runs only while visible and when the system has animations on.
 */
final class AirflowView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean on;
    private int color;
    private int streams = 6;
    private float speed = 0.9f;
    private boolean running;

    AirflowView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setWillNotDraw(false);
    }

    /** Tuya mode (0 cool, 1 heat, 2 auto, 3 fan, 4 dry) and wind (0 auto, 1 low, 2 mid, 3 high). */
    void set(boolean on, int mode, int wind) {
        this.on = on;
        color = colorFor(mode);
        int level = wind == 1 ? 1 : wind == 3 ? 3 : 2;   // auto looks like medium
        streams = 2 + level * 2;
        speed = 0.45f + level * 0.3f;
        invalidate();
    }

    static int colorFor(int mode) {
        switch (mode) {
            case 0: return 0xFF6EC3FF;   // cold
            case 1: return 0xFFFF9A3C;   // hot
            case 3: return 0xFFB8C4D4;   // fan: light grey-blue, still visible on a light card
            case 4: return 0xFF5ED0B8;   // dry
            default: return 0xFFA898F0;  // auto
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
        if (!on || w == 0 || h == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float t = SystemClock.uptimeMillis() / 1000f;
        paint.setStrokeWidth(2.2f * d);
        float left = w * 0.12f, span = w * 0.76f, mid = w / 2f;
        float seg = h * 0.8f;                      // length of one puff of air
        for (int i = 0; i < streams; i++) {
            float x0 = streams == 1 ? mid : left + span * i / (streams - 1);
            for (int k = 0; k < 2; k++) {          // two puffs per stream, half a cycle apart
                float p = ((t * speed + i * 0.37f + k * 0.5f) % 1f + 1f) % 1f;
                float y0 = -seg + p * (h + seg);
                int alpha = Math.round(255 * 0.85f * (float) Math.sin(Math.PI * p));
                if (alpha <= 0) continue;
                paint.setColor((color & 0x00FFFFFF) | (alpha << 24));
                path.reset();
                boolean first = true;
                for (int j = 0; j <= 10; j++) {
                    float y = y0 + seg * j / 10f;
                    if (y < 0 || y > h) continue;
                    float fan = (x0 - mid) * 0.22f * (y / h);       // streams spread out as they fall
                    float x = x0 + fan + (float) Math.sin(y / h * Math.PI * 1.6 + i) * 2.8f * d;
                    if (first) path.moveTo(x, y); else path.lineTo(x, y);
                    first = false;
                }
                if (!first) canvas.drawPath(path, paint);
            }
        }
        if (running) postInvalidateOnAnimation();
    }
}
