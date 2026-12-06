package com.elchanan.smarthome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/**
 * Air coming out of the AC as soft vapour: puffs leave the outlet along the top edge, drift down, swell, spread
 * out and fade. The colour says what kind of air (blue = cold, yellow = hot, white = fan / dry / auto) and the
 * amount, opacity, speed and spread of the vapour say how strong (fan speed). Draws nothing while the AC is off.
 * Every puff is a pure function of (clock, index), so re-rendering the card does not restart the animation.
 * Runs only while visible and when the system has animations on.
 */
final class AirflowView extends View {

    private static final int SPRITE = 64;
    /** One soft round puff (white, alpha falls off to the edge), tinted and scaled for every particle. */
    private static Bitmap sprite;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private boolean on;
    private int color = 0xFFFFFFFF;
    private int count = 20;        // puffs alive at once
    private float speed = 0.55f;   // life cycles per second
    private float opacity = 0.5f;  // peak alpha of one puff
    private float size = 1f;       // how big the puffs swell
    private float spread = 0.3f;   // how far they fan out sideways
    private boolean running;
    /** Fades the vapour out towards the sides and the bottom, so it never ends at a hard edge of the view. */
    private final Paint sideMask = new Paint(), bottomMask = new Paint();

    AirflowView(Context c) {
        super(c);
        setWillNotDraw(false);
        if (sprite == null) sprite = makeSprite();
    }

    private static Bitmap makeSprite() {
        Bitmap b = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = SPRITE / 2f;
        p.setShader(new RadialGradient(r, r, r,
                new int[]{0xFFFFFFFF, 0xC8FFFFFF, 0x80FFFFFF, 0x3CFFFFFF, 0x10FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f}, Shader.TileMode.CLAMP));
        new Canvas(b).drawCircle(r, r, r, p);
        return b;
    }

    /** Tuya mode (0 cool, 1 heat, 2 auto, 3 fan, 4 dry), wind (0 auto, 1 low, 2 mid, 3 high), and the theme. */
    void set(boolean on, int mode, int wind, boolean dark) {
        this.on = on;
        color = colorFor(mode, dark);
        int level = wind == 1 ? 1 : wind == 3 ? 3 : 2;   // auto looks like medium
        count = level == 1 ? 10 : level == 2 ? 16 : 26;
        speed = level == 1 ? 0.32f : level == 2 ? 0.5f : 0.75f;
        opacity = level == 1 ? 0.58f : level == 2 ? 0.65f : 0.72f;
        size = level == 1 ? 0.8f : level == 2 ? 1f : 1.25f;
        spread = level == 1 ? 0.12f : level == 2 ? 0.24f : 0.32f;
        paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        invalidate();
    }

    /** On the light theme's card the colours are deeper and white is a pale cool grey, so the vapour still shows. */
    static int colorFor(int mode, boolean dark) {
        switch (mode) {
            case 0: return dark ? 0xFF5AB4FF : 0xFF2F8FE8;    // cold: blue (deeper on the light card)
            case 1: return dark ? 0xFFFFD23C : 0xFFF0B000;    // hot: yellow (deeper on the light card)
            default: return dark ? 0xFFFFFFFF : 0xFFB4C0CE;   // fan, dry, auto: white
        }
    }

    private static boolean animationsOn() {
        return Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
    }

    /** A fixed pseudo-random number in [0, 1) for puff i and channel k. */
    private static float rnd(int i, int k) {
        double v = Math.sin(i * 12.9898 + k * 78.233) * 43758.5453;
        return (float) (v - Math.floor(v));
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
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        PorterDuffXfermode dstIn = new PorterDuffXfermode(PorterDuff.Mode.DST_IN);
        sideMask.setXfermode(dstIn);
        sideMask.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, 0.18f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        bottomMask.setXfermode(dstIn);
        bottomMask.setShader(new LinearGradient(0, 0, 0, h,       // no fade at the top: that is the outlet
                new int[]{0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, 0.65f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (!on || w == 0 || h == 0) return;
        float t = SystemClock.uptimeMillis() / 1000f;
        int saved = canvas.saveLayer(0, 0, w, h, null);
        float mid = w / 2f, half = w * 0.30f;   // the outlet is the middle 60% of the top edge
        for (int i = 0; i < count; i++) {
            float sp = speed * (0.8f + 0.4f * rnd(i, 1));
            float p = t * sp + rnd(i, 2);
            p -= (float) Math.floor(p);                       // age of this puff, 0..1
            float x0 = mid + (rnd(i, 3) * 2f - 1f) * half;    // where on the outlet it leaves
            float ease = 1f - (1f - p) * (1f - p);            // fast out of the outlet, slows down
            float r = h * (0.2f + 0.45f * ease) * size * (0.75f + 0.5f * rnd(i, 4));
            // Mostly inside the view; the masks in onSizeChanged soften whatever reaches the sides or bottom.
            float top = r * 0.45f, bottom = h - r * 0.75f;
            float y = top + Math.max(0f, bottom - top) * ease;
            float x = x0 + (x0 - mid) * spread * ease
                    + (float) Math.sin(t * 1.3f + i * 2.1f + p * 3f) * h * 0.06f * (0.3f + p);
            // Quick appearance at the outlet, long soft fade, gone before the bottom edge.
            float env = Math.min(1f, p / 0.12f) * (1f - p) * (1f - p);
            int a = Math.round(255 * opacity * env);
            if (a <= 0) continue;
            paint.setAlpha(a);
            dst.set(x - r, y - r, x + r, y + r);
            canvas.drawBitmap(sprite, null, dst, paint);
        }
        canvas.drawRect(0, 0, w, h, sideMask);
        canvas.drawRect(0, 0, w, h, bottomMask);
        canvas.restoreToCount(saved);
        if (running) postInvalidateOnAnimation();
    }
}
