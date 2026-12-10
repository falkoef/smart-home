package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

/**
 * A full-screen frame for a game that opens like a phone app: from its icon in the tray it grows to the
 * whole screen (a rounded window that widens, the icon fading into the game), and closes back into it.
 * The game view keeps its full size the whole time; the frame only clips and scales how it is drawn.
 */
final class GameZoom extends FrameLayout {
    static final int OPEN_MS = 420, CLOSE_MS = 340;
    private static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    private final Drawable icon;
    private final RectF from = new RectF(), cur = new RectF();
    private final Path clip = new Path();
    private final Paint dim = new Paint();
    private float p = 1f;           // 0 = the icon, 1 = the whole screen
    private boolean hasFrom;
    private ValueAnimator anim;
    private Runnable done;
    private boolean frozen;

    GameZoom(Context c, Drawable icon) {
        super(c);
        this.icon = icon;
        setWillNotDraw(false);
        setClipChildren(false);
    }

    /** Opens from the icon's rect on the screen (null: just appears). */
    void open(RectF iconOnScreen) {
        run(iconOnScreen, 0f, 1f, OPEN_MS, null);
    }

    /** Closes into the icon (null: fades out), then runs done. */
    void close(RectF iconOnScreen, Runnable after) {
        run(iconOnScreen, p, 0f, CLOSE_MS, after);
    }

    boolean busy() {
        return anim != null;
    }

    private void run(RectF r, float a, float b, int ms, Runnable after) {
        if (anim != null) anim.cancel();
        anim = null;
        hasFrom = r != null && r.width() > 0;
        if (hasFrom) {
            int[] me = new int[2];
            getLocationOnScreen(me);
            from.set(r);
            from.offset(-me[0], -me[1]);
        }
        done = after;
        setProgress(a);
        if (frozen) return;
        anim = ValueAnimator.ofFloat(a, b);
        anim.setDuration(ms);
        anim.setInterpolator(EASE);
        anim.addUpdateListener(v -> setProgress((float) v.getAnimatedValue()));
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator x) {
                anim = null;
                if (!cancelled) end();
            }
        });
        anim.start();
    }

    private void end() {
        Runnable d = done;
        done = null;
        if (d != null) d.run();
    }

    /** Tests: the animation waits for setProgress/finish. */
    void freeze() {
        frozen = true;
        if (anim != null) anim.cancel();
        anim = null;
    }

    void setProgress(float v) {
        p = Math.max(0f, Math.min(1f, v));
        invalidate();
    }

    /** Tests (and a cancel): jump to the end and run what comes after. */
    void finish() {
        if (anim != null) anim.cancel();
        anim = null;
        if (done != null) {
            p = 0f;
            end();
        } else p = 1f;
        invalidate();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        return p < 1f || anim != null;   // no taps on the game while it grows or shrinks
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return p < 1f || anim != null || super.onTouchEvent(e);
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (p >= 1f || w <= 0) {
            super.dispatchDraw(c);
            return;
        }
        RectF a = hasFrom ? from : new RectF(w * 0.4f, h * 0.4f, w * 0.6f, h * 0.6f);
        // the screen dims a little behind the growing window
        dim.setColor(0xFF000000);
        dim.setAlpha((int) (110 * p));
        c.drawRect(0, 0, w, h, dim);
        cur.set(lerp(a.left, 0, p), lerp(a.top, 0, p), lerp(a.right, w, p), lerp(a.bottom, h, p));
        float rad = lerp(a.width() * 0.24f, 0f, p);
        c.save();
        clip.rewind();
        clip.addRoundRect(cur, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
        // the game, scaled to cover the window (center crop), so it is the whole screen in small
        float k = Math.max(cur.width() / w, cur.height() / h);
        c.save();
        c.translate(cur.centerX() - w * k / 2f, cur.centerY() - h * k / 2f);
        c.scale(k, k);
        super.dispatchDraw(c);
        c.restore();
        // the icon on top, fading out in the first third of the way
        float ia = 1f - p / 0.35f;
        if (icon != null && ia > 0f) {
            float half = Math.max(cur.width(), cur.height()) / 2f;   // square, covering the window
            icon.setBounds((int) (cur.centerX() - half), (int) (cur.centerY() - half), (int) (cur.centerX() + half), (int) (cur.centerY() + half));
            icon.setAlpha((int) (255 * ia));
            icon.draw(c);
            icon.setAlpha(255);
        }
        c.restore();
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
