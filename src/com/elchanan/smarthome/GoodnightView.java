package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;

/**
 * Full-screen "good night" scene, {@link #DURATION_MS} long: the lights of a little house go out, its window-eyes
 * close, it puts on a night cap and falls asleep under the moon while "לילה טוב" fades in. The drawing is a pure
 * function of the progress (0..1), so the screenshot tool can render any frame; the clock only feeds it.
 * With the system's animations turned off the scene shows one still frame for the same time.
 */
final class GoodnightView extends View {
    static final long DURATION_MS = 5000;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private float progress;
    private boolean running;
    private long start;
    private Runnable onDone;

    GoodnightView(Context c) {
        super(c);
        setWillNotDraw(false);
        setClickable(true);                // swallows touches: the dashboard under it stays untouched
        setKeepScreenOn(true);             // the screen cannot time out while the scene plays
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Called once, on the main thread, when the five seconds are over (the caller removes the view). */
    void setOnDone(Runnable r) {
        onDone = r;
    }

    void setProgress(float t) {
        progress = Math.max(0f, Math.min(1f, t));
        invalidate();
    }

    private static boolean animationsOn() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        start = System.nanoTime();
        if (!animationsOn()) progress = 0.8f;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return true;
    }

    private static float seg(float t, float a, float b) {
        return Math.max(0f, Math.min(1f, (t - a) / (b - a)));
    }

    private static float ease(float x) {
        return x * x * (3 - 2 * x);
    }

    private static int mix(int a, int b, float f) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * f) << 16 | (int) (ag + (bg - ag) * f) << 8 | (int) (ab + (bb - ab) * f);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float t = progress;
        if (running && animationsOn()) {
            long el = (System.nanoTime() - start) / 1_000_000L;
            t = Math.min(1f, el / (float) DURATION_MS);
            progress = t;
            if (el >= DURATION_MS) {
                running = false;
                Runnable d = onDone;
                onDone = null;
                if (d != null) post(d);
            }
        } else if (running && System.nanoTime() - start >= DURATION_MS * 1_000_000L) {
            running = false;                // animations off: the still frame was shown for the whole time
            Runnable d = onDone;
            onDone = null;
            if (d != null) post(d);
        }
        drawScene(canvas, w, h, t);
        if (running) postInvalidateOnAnimation();
    }

    /** One frame of the scene at progress t (0..1). */
    void drawScene(Canvas c, float w, float h, float t) {
        float fade = Math.min(seg(t, 0f, 0.08f), 1f - seg(t, 0.94f, 1f));
        c.saveLayerAlpha(0, 0, w, h, (int) (255 * fade));

        // Sky: dusk blue turning to deep night.
        float dark = ease(seg(t, 0.05f, 0.55f));
        p.setShader(new LinearGradient(0, 0, 0, h, mix(0xFF2A3F6B, 0xFF0B1226, dark), mix(0xFF16233F, 0xFF04070F, dark), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        float u = Math.min(w, h * 1.35f) / 100f;       // scene unit; the scene is about 100 x 74 units
        float cx = w / 2f, ground = h * 0.70f;

        // Stars.
        float starA = ease(seg(t, 0.12f, 0.5f));
        for (int i = 0; i < 38; i++) {
            float sx = ((i * 37 + 11) % 100) / 100f * w;
            float sy = ((i * 53 + 7) % 60) / 100f * h;
            float tw = 0.55f + 0.45f * (float) Math.sin(t * 22f + i * 1.7f);
            p.setColor(0xFFFFFFFF);
            p.setAlpha((int) (200 * starA * tw));
            c.drawCircle(sx, sy, (0.28f + (i % 3) * 0.16f) * u, p);
        }

        // Moon (top right) rising, a crescent made by a sky-coloured disc.
        float mr = ease(seg(t, 0.05f, 0.5f));
        float mx = cx + 30 * u, my = ground - 38 * u - mr * 8 * u + (1 - mr) * 20 * u, mrad = 7 * u;
        p.setShader(new RadialGradient(mx, my, mrad * 2.6f, new int[]{(int) (70 * mr) << 24 | 0xFFE6A0, 0x00FFE6A0}, new float[]{0.35f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(mx, my, mrad * 2.6f, p);
        p.setShader(null);
        p.setColor(0xFFFFE6A0);
        p.setAlpha((int) (255 * mr));
        c.drawCircle(mx, my, mrad, p);
        p.setColor(mix(0xFF2A3F6B, 0xFF0B1226, dark));
        p.setAlpha((int) (255 * mr));
        c.drawCircle(mx + 3.2f * u, my - 1.6f * u, mrad * 0.92f, p);

        // Ground.
        p.setColor(0xFF0A1020);
        c.drawRect(0, ground, w, h, p);

        // House: breathes once it sleeps.
        float sleep = seg(t, 0.55f, 0.7f);
        float breathe = 1f + 0.012f * sleep * (float) Math.sin((t - 0.55f) * 6.2832f * 4f);
        c.save();
        c.scale(breathe, breathe, cx, ground);
        float bw = 34 * u, bh = 22 * u, bl = cx - bw / 2, bt = ground - bh;
        // Warm glow around the lit house, going out with the lights.
        float lit = 1f - ease(seg(t, 0.22f, 0.5f));
        p.setShader(new RadialGradient(cx, bt + bh * 0.4f, 34 * u, new int[]{(int) (70 * lit) << 24 | 0xFFC66B, 0x00FFC66B}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, bt + bh * 0.4f, 34 * u, p);
        p.setShader(null);
        // Chimney.
        p.setColor(0xFF3A2C3F);
        r.set(cx + 8 * u, bt - 14 * u, cx + 13 * u, bt - 4 * u);
        c.drawRect(r, p);
        // Body.
        p.setColor(0xFF4B3B57);
        r.set(bl, bt, bl + bw, ground);
        c.drawRoundRect(r, 1.2f * u, 1.2f * u, p);
        // Roof.
        p.setColor(0xFF7A3E4D);
        path.reset();
        path.moveTo(bl - 3.5f * u, bt + 0.5f * u);
        path.lineTo(cx, bt - 15 * u);
        path.lineTo(bl + bw + 3.5f * u, bt + 0.5f * u);
        path.close();
        c.drawPath(path, p);
        // Door.
        p.setColor(0xFF2B2033);
        r.set(cx - 3.2f * u, ground - 10 * u, cx + 3.2f * u, ground);
        c.drawRoundRect(r, 3.2f * u, 3.2f * u, p);
        p.setColor(0xFFFFC66B);
        p.setAlpha(200);
        c.drawCircle(cx + 1.8f * u, ground - 4.5f * u, 0.5f * u, p);

        // Window-eyes: lit, then the "eyelid" closes and only a sleeping arc is left.
        float close = ease(seg(t, 0.28f, 0.5f));
        float[] ex = {cx - 8.5f * u, cx + 8.5f * u};
        float ey = bt + 6.5f * u, ew = 8 * u, eh = 8 * u;
        for (float x : ex) {
            float vis = 1f - close;
            // frame
            p.setColor(0xFF2B2033);
            r.set(x - ew / 2 - 0.9f * u, ey - 0.9f * u, x + ew / 2 + 0.9f * u, ey + eh + 0.9f * u);
            c.drawRoundRect(r, 1.4f * u, 1.4f * u, p);
            // glass: warm while lit, cooling to the night colour as the light goes out
            p.setColor(mix(0xFFFFD27A, 0xFF1B2440, ease(seg(t, 0.22f, 0.5f))));
            r.set(x - ew / 2, ey, x + ew / 2, ey + eh);
            c.drawRoundRect(r, 1f * u, 1f * u, p);
            // eyelid coming down
            p.setColor(0xFF4B3B57);
            r.set(x - ew / 2 - 0.2f * u, ey - 0.2f * u, x + ew / 2 + 0.2f * u, ey + eh * close);
            c.drawRect(r, p);
            // sleeping arc
            if (close > 0.7f) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(0.9f * u);
                p.setColor(0xFFE9DFF2);
                p.setAlpha((int) (255 * seg(close, 0.7f, 1f)));
                r.set(x - ew / 2 + 1f * u, ey + eh * 0.2f, x + ew / 2 - 1f * u, ey + eh * 0.9f);
                c.drawArc(r, 20, 140, false, p);
                p.setStyle(Paint.Style.FILL);
            }
            if (vis > 0.01f) { // window cross bars while still lit
                p.setColor(0xFF2B2033);
                p.setAlpha((int) (200 * vis));
                c.drawRect(x - 0.3f * u, ey, x + 0.3f * u, ey + eh * (1f - close * 0.5f), p);
            }
        }
        // Night cap dropping onto the roof, with a pom-pom that swings.
        float cap = ease(seg(t, 0.45f, 0.62f));
        if (cap > 0f) {
            float dy = (1f - cap) * -20 * u;
            p.setColor(0xFF5B8DEF);
            p.setAlpha((int) (255 * cap));
            path.reset();
            path.moveTo(cx - 8 * u, bt - 9.5f * u + dy);
            path.quadTo(cx - 2 * u, bt - 22 * u + dy, cx + 9 * u, bt - 17 * u + dy);
            path.lineTo(cx + 9 * u, bt - 11.5f * u + dy);
            path.lineTo(cx - 9.5f * u, bt - 7.5f * u + dy);
            path.close();
            c.drawPath(path, p);
            p.setColor(0xFFF2F4FF);
            p.setAlpha((int) (255 * cap));
            float sw = (float) Math.sin(t * 25f) * 0.6f * u * sleep;
            c.drawCircle(cx + 10.2f * u + sw, bt - 15.5f * u, 1.7f * u, p);
        }
        c.restore();

        // Smoke from the chimney, drifting up slowly.
        for (int i = 0; i < 3; i++) {
            float k = ((t * 1.6f + i / 3f) % 1f);
            p.setColor(0xFFCBD3E6);
            p.setAlpha((int) (70 * (1f - k) * ease(seg(t, 0.4f, 0.6f))));
            c.drawCircle(cx + 11 * u + (float) Math.sin(k * 5f + i) * 1.4f * u, bt - 16 * u - k * 14 * u, (1.2f + k * 1.8f) * u, p);
        }

        // Z z Z floating up and away.
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 3; i++) {
            float z = seg(t, 0.6f + i * 0.08f, 0.95f);
            if (z <= 0f) continue;
            float k = (z * 1.4f) % 1f;
            p.setColor(0xFFE9EEFF);
            p.setAlpha((int) (230 * Math.sin(k * Math.PI)));
            p.setTextSize((3.2f + i * 1.6f) * u);
            c.drawText("Z", cx + (16 + i * 5 + k * 6) * u, bt - 4 * u - (k + i * 0.18f) * 14 * u, p);
        }

        // The words.
        float ta = ease(seg(t, 0.15f, 0.4f));
        p.setTextSize(9 * u);
        p.setColor(0xFFFFE6A0);
        p.setAlpha((int) (255 * ta));
        p.setShadowLayer(1.2f * u, 0, 0.3f * u, 0x99000000);
        c.drawText("לילה טוב", cx, ground + (h - ground) * 0.55f + 3 * u * (1f - ta), p);
        p.clearShadowLayer();
        p.setAlpha(255);
        c.restore();
    }
}
