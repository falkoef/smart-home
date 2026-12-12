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
 * Full-screen "good night" scene in a flat motion-graphics style, {@link #DURATION_MS} long: the night opens in a
 * circle, a little house builds itself with overshoot, its lights go out one by one, its window-eyes close and it
 * breathes asleep under a crescent moon while "לילה טוב" rises in; at the end it all fades to black, and the
 * view stays black (see {@link #finish}) until the activity removes it. The drawing is a pure
 * function of the progress (0..1), so the screenshot tool can render any frame; the clock only feeds it.
 * With the system's animations turned off the scene shows one still frame for the same time.
 */
final class GoodnightView extends View {
    static final long DURATION_MS = 5000;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private float progress;
    private boolean running, finished;
    private Runnable onBlackTap;
    private long start;

    GoodnightView(Context c) {
        super(c);
        setWillNotDraw(false);
        setClickable(true);                // swallows touches: the dashboard under it stays untouched
        setKeepScreenOn(true);             // the screen cannot time out while the scene plays
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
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

    /** After the scene: plain black, the screen may time out, and a tap (see {@link #setOnBlackTap}) brings the dashboard back. */
    void finish() {
        finished = true;
        running = false;
        setKeepScreenOn(false);
        invalidate();
    }

    boolean isFinished() {
        return finished;
    }

    void setOnBlackTap(Runnable r) {
        onBlackTap = r;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // While the scene plays, touches are swallowed; on the black screen a tap ends it.
        if (finished && e.getAction() == MotionEvent.ACTION_UP && onBlackTap != null) onBlackTap.run();
        return true;
    }

    private static float seg(float t, float a, float b) {
        return Math.max(0f, Math.min(1f, (t - a) / (b - a)));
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
            if (el >= DURATION_MS) running = false;
        } else if (running && System.nanoTime() - start >= DURATION_MS * 1_000_000L) {
            running = false;                // animations off: the still frame was shown for the whole time
        }
        drawScene(canvas, w, h, t);
        if (running) postInvalidateOnAnimation();
    }

    private static float easeOutBack(float x) {
        float c1 = 1.70158f, c3 = c1 + 1f, y = x - 1f;
        return 1f + c3 * y * y * y + c1 * y * y;
    }

    private static float easeInOutCubic(float x) {
        return x < 0.5f ? 4 * x * x * x : 1 - (float) Math.pow(-2 * x + 2, 3) / 2;
    }

    private static float easeOutCubic(float x) {
        float y = 1f - x;
        return 1f - y * y * y;
    }

    private static final int SKY_TOP = 0xFF101A38, SKY_BOT = 0xFF04070F, WALL = 0xFF4B3B57, ROOF = 0xFF7A3E4D,
            DARK = 0xFF2B2033, LIGHT = 0xFFFFD27A, GLASS_OFF = 0xFF1B2440, MOON = 0xFFFFE6A0, INK = 0xFFE9DFF2;

    /** One frame of the scene at progress t (0..1). Timings below are fractions of the 5 seconds. */
    void drawScene(Canvas c, float w, float h, float t) {
        float u = Math.min(w, h * 1.1f) / 100f;        // scene unit
        float cx = w / 2f, ground = h * 0.66f;

        if (finished || t >= 1f) {
            c.drawColor(0xFF000000);
            return;
        }
        // Circle wipe: the night opens from the centre.
        float diag = (float) Math.hypot(w, h) / 2f;
        float open = easeInOutCubic(seg(t, 0f, 0.12f));
        if (open <= 0f) return;
        c.save();
        path.reset();
        path.addCircle(cx, h * 0.5f, diag * open + 1, Path.Direction.CW);
        c.clipPath(path);
        p.setShader(new LinearGradient(0, 0, 0, h, SKY_TOP, SKY_BOT, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // Stars: four-point sparkles popping in one after another, then twinkling.
        for (int i = 0; i < 26; i++) {
            float sx = ((i * 37 + 11) % 100) / 100f * w;
            float sy = (0.04f + ((i * 53 + 7) % 52) / 100f) * h;
            if (Math.abs(sx - cx) < 26 * u && sy > ground - 40 * u) continue; // keep the house area clear
            if (Math.hypot(sx - (cx - 32 * u), sy - (ground - 30 * u)) < 17 * u) continue; // and the moon's rings
            float pop = easeOutBack(seg(t, 0.14f + (i % 13) * 0.018f, 0.24f + (i % 13) * 0.018f));
            if (pop <= 0f) continue;
            float tw = 0.75f + 0.25f * (float) Math.sin(t * 26f + i * 1.9f);
            sparkle(c, sx, sy, (0.5f + (i % 3) * 0.3f) * u * pop * tw, 0xFFFFFFFF, (int) (230 * Math.min(1f, pop)));
        }

        // Moon: a disc swings in, then a sky-coloured disc slides over it to cut the crescent; rings pulse out.
        float mIn = seg(t, 0.12f, 0.3f), mCut = easeInOutCubic(seg(t, 0.3f, 0.44f));
        float mx = cx - 32 * u, my = ground - 30 * u, mrad = 6 * u;
        if (mIn > 0f) {
            float a = easeOutCubic(mIn);
            float px = mx - (1f - a) * 18 * u, py = my + (1f - a) * 16 * u;
            float s = easeOutBack(mIn);
            for (int k = 0; k < 2; k++) {
                float rp = seg(t, 0.44f + k * 0.16f, 0.8f + k * 0.16f);
                if (rp <= 0f || rp >= 1f) continue;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.5f * u);
                p.setColor(MOON);
                p.setAlpha((int) (120 * (1f - rp)));
                c.drawCircle(px, py, mrad * (1.2f + rp * 1.6f), p);
                p.setStyle(Paint.Style.FILL);
            }
            p.setColor(MOON);
            c.drawCircle(px, py, mrad * s, p);
            p.setColor(mix(SKY_TOP, SKY_BOT, py / h));
            c.drawCircle(px + (3.4f + (1f - mCut) * 8f) * u, py - 2f * u * mCut, mrad * 0.92f * s, p);
        }

        // Ground line drawing out from the centre.
        float gl = easeInOutCubic(seg(t, 0.06f, 0.2f));
        p.setColor(0xFF0A1020);
        c.drawRect(0, ground, w, h, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(0.6f * u);
        p.setColor(0xFF3A4670);
        if (gl > 0f) c.drawLine(cx - 40 * u * gl, ground, cx + 40 * u * gl, ground, p);
        p.setStyle(Paint.Style.FILL);

        // The house, breathing (squash and stretch) once it is asleep.
        float breath = (float) Math.sin(Math.max(0f, t - 0.56f) * 6.2832f * 3f) * seg(t, 0.56f, 0.64f);
        c.save();
        c.scale(1f - 0.015f * breath, 1f + 0.03f * breath, cx, ground);
        float bw = 34 * u, bh = 22 * u, bl = cx - bw / 2, bt = ground - bh;

        float off1 = seg(t, 0.34f, 0.37f), off2 = seg(t, 0.4f, 0.43f);   // lights out: right window, then left
        float lit = 1f - 0.5f * (off1 + off2);
        if (lit > 0f && seg(t, 0.14f, 0.3f) > 0f) {
            p.setShader(new RadialGradient(cx, bt + bh * 0.4f, 34 * u,
                    new int[]{(int) (70 * lit * seg(t, 0.2f, 0.3f)) << 24 | 0xFFC66B, 0x00FFC66B}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, bt + bh * 0.4f, 34 * u, p);
            p.setShader(null);
        }

        // Chimney pops up from behind the roof.
        float ch = easeOutBack(seg(t, 0.22f, 0.32f));
        if (ch > 0f) {
            p.setColor(0xFF3A2C3F);
            c.drawRect(cx + 8 * u, bt - 4 * u - 10 * u * ch, cx + 13 * u, bt - 4 * u, p);
        }
        // Walls grow up out of the ground.
        float body = easeOutBack(seg(t, 0.1f, 0.22f));
        if (body > 0f) {
            p.setColor(WALL);
            r.set(bl, ground - bh * body, bl + bw, ground);
            c.drawRoundRect(r, 1.2f * u, 1.2f * u, p);
        }
        // Roof drops in and lands with a bounce.
        float roof = seg(t, 0.15f, 0.28f);
        if (roof > 0f) {
            float dy = (1f - easeOutBack(roof)) * -24 * u;
            p.setColor(ROOF);
            p.setAlpha((int) (255 * Math.min(1f, roof * 3f)));
            path.reset();
            path.moveTo(bl - 3.5f * u, bt + 0.5f * u + dy);
            path.lineTo(cx, bt - 15 * u + dy);
            path.lineTo(bl + bw + 3.5f * u, bt + 0.5f * u + dy);
            path.close();
            c.drawPath(path, p);
            p.setAlpha(255);
        }
        // Door.
        float door = easeOutBack(seg(t, 0.22f, 0.32f));
        if (door > 0f) {
            p.setColor(DARK);
            float dw = 3.2f * u * door, dh = 10 * u * door;
            r.set(cx - dw, ground - dh, cx + dw, ground);
            c.drawRoundRect(r, dw, dw, p);
            p.setColor(0xFFFFC66B);
            c.drawCircle(cx + 1.8f * u, ground - 4.5f * u, 0.5f * u * door, p);
        }

        // Windows pop in lit, switch off one by one with a flash ring, then close like eyes.
        float close = easeInOutCubic(seg(t, 0.46f, 0.56f));
        float ey = bt + 6.5f * u, ew = 8 * u, eh = 8 * u;
        for (int k = 0; k < 2; k++) {
            float x = k == 0 ? cx + 8.5f * u : cx - 8.5f * u;   // right window first (RTL reading order)
            float pop = easeOutBack(seg(t, 0.2f + k * 0.04f, 0.3f + k * 0.04f));
            if (pop <= 0f) continue;
            float off = k == 0 ? off1 : off2;
            c.save();
            c.scale(pop, pop, x, ey + eh / 2);
            p.setColor(DARK);
            r.set(x - ew / 2 - 0.9f * u, ey - 0.9f * u, x + ew / 2 + 0.9f * u, ey + eh + 0.9f * u);
            c.drawRoundRect(r, 1.4f * u, 1.4f * u, p);
            p.setColor(mix(LIGHT, GLASS_OFF, off));
            r.set(x - ew / 2, ey, x + ew / 2, ey + eh);
            c.drawRoundRect(r, 1f * u, 1f * u, p);
            if (off < 1f) {
                p.setColor(DARK);
                p.setAlpha((int) (200 * (1f - off)));
                c.drawRect(x - 0.3f * u, ey, x + 0.3f * u, ey + eh, p);
                c.drawRect(x - ew / 2, ey + eh / 2 - 0.3f * u, x + ew / 2, ey + eh / 2 + 0.3f * u, p);
                p.setAlpha(255);
            }
            // eyelid sliding down, then the sleeping arc
            p.setColor(WALL);
            c.drawRect(x - ew / 2 - 0.2f * u, ey - 0.2f * u, x + ew / 2 + 0.2f * u, ey + eh * close, p);
            if (close > 0.6f) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(0.9f * u);
                p.setColor(INK);
                r.set(x - ew / 2 + 1f * u, ey + eh * 0.2f, x + ew / 2 - 1f * u, ey + eh * 0.9f);
                c.drawArc(r, 20, 140f * seg(close, 0.6f, 1f), false, p);
                p.setStyle(Paint.Style.FILL);
            }
            c.restore();
            // flash ring at the moment the light goes out
            float ring = seg(t, (k == 0 ? 0.34f : 0.4f), (k == 0 ? 0.34f : 0.4f) + 0.1f);
            if (ring > 0f && ring < 1f) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.6f * u);
                p.setColor(LIGHT);
                p.setAlpha((int) (200 * (1f - ring)));
                c.drawCircle(x, ey + eh / 2, (4 + 9 * easeOutCubic(ring)) * u, p);
                p.setStyle(Paint.Style.FILL);
                p.setAlpha(255);
            }
        }
        c.restore();

        // Z z Z: each pops in with an overshoot and floats up to the right.
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 3; i++) {
            float life = seg(t, 0.56f + i * 0.1f, 0.56f + i * 0.1f + 0.34f);
            if (life <= 0f || life >= 1f) continue;
            float s = easeOutBack(seg(life, 0f, 0.3f));
            float fly = easeOutCubic(life);
            c.save();
            float zx = cx + (15 + fly * 12) * u, zy = bt - 6 * u - fly * 18 * u;
            c.rotate(-12 + 24 * fly, zx, zy);
            c.scale(s, s, zx, zy);
            p.setColor(0xFFE9EEFF);
            p.setAlpha((int) (255 * (1f - seg(life, 0.65f, 1f))));
            p.setTextSize((3.4f + i * 1.4f) * u);
            c.drawText("Z", zx, zy, p);
            c.restore();
        }
        p.setAlpha(255);

        // "לילה טוב": each word rises out of a mask, right word first, then an underline draws right to left.
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(9 * u);
        String w1 = "לילה", w2 = "טוב";
        float a1 = p.measureText(w1), a2 = p.measureText(w2), gap = p.measureText(" ");
        float total = a1 + gap + a2, base = ground + (h - ground) * 0.5f + 3 * u;
        float right = cx + total / 2, left = cx - total / 2;
        c.save();
        c.clipRect(left - 4 * u, base - 12 * u, right + 4 * u, base + 3.2f * u);
        p.setColor(MOON);
        float s1 = easeOutBack(seg(t, 0.12f, 0.22f)), s2 = easeOutBack(seg(t, 0.16f, 0.26f));
        if (s1 > 0f) c.drawText(w1, right - a1, base + (1f - s1) * 12 * u, p);
        if (s2 > 0f) c.drawText(w2, left, base + (1f - s2) * 12 * u, p);
        c.restore();
        float ul = easeInOutCubic(seg(t, 0.22f, 0.32f));
        if (ul > 0f) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(0.7f * u);
            p.setColor(0xFF5B8DEF);
            c.drawLine(right, base + 3f * u, right - total * ul, base + 3f * u, p);
            p.setStyle(Paint.Style.FILL);
        }
        c.restore();
        // The end: everything fades into a black screen (opaque, so the dashboard never shows through).
        float black = easeInOutCubic(seg(t, 0.88f, 1f));
        if (black > 0f) c.drawColor((int) (255 * black) << 24);
    }

    /** A four-point star of radius rad. */
    private void sparkle(Canvas c, float x, float y, float rad, int color, int alpha) {
        float q = rad * 0.28f;
        path.reset();
        path.moveTo(x, y - rad);
        path.quadTo(x + q * 0.3f, y - q * 0.3f, x + rad, y);
        path.quadTo(x + q * 0.3f, y + q * 0.3f, x, y + rad);
        path.quadTo(x - q * 0.3f, y + q * 0.3f, x - rad, y);
        path.quadTo(x - q * 0.3f, y - q * 0.3f, x, y - rad);
        path.close();
        p.setColor(color);
        p.setAlpha(alpha);
        c.drawPath(path, p);
        p.setAlpha(255);
    }
}
