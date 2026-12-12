package com.elchanan.smarthome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Page change: a picture of the old page slides out while the new one slides in, both sideways.
 * dir +1 = opening a page (it comes in from the right and the old one leaves to the left),
 * dir -1 = closing (it comes in from the left and the old one leaves to the right). translationX ignores RTL, so these are screen sides.
 * The old page is only a bitmap: its views are gone, so nothing in it keeps ticking or answers a touch.
 */
final class PageSlide {
    static final int DURATION_MS = 280;
    private static final DecelerateInterpolator EASE = new DecelerateInterpolator(1.6f);

    private final FrameLayout host;
    private final int dir, w;
    private final Bitmap shot;
    private final FrameLayout cover;   // the picture of the old view, clipped to the old view's own bounds
    private final ImageView old;
    private View neu;
    private ValueAnimator anim;
    private Runnable done;
    private boolean ended;

    private PageSlide(FrameLayout host, View oldView, int dir, boolean within) {
        this.host = host;
        this.dir = dir;
        w = oldView.getWidth();
        int h = oldView.getHeight();
        shot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        oldView.draw(new Canvas(shot));
        old = new ImageView(host.getContext());
        old.setImageBitmap(shot);
        cover = new FrameLayout(host.getContext());
        cover.setClipChildren(true);
        cover.addView(old, new FrameLayout.LayoutParams(w, h));
        // Where the old view sits inside the host.
        int left = 0, top = 0;
        for (View v = oldView; v != host && v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            left += v.getLeft();
            top += v.getTop();
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;   // the host is RTL: START would be the right edge
        lp.leftMargin = left - host.getPaddingLeft();   // the host adds its own padding (the cutout inset) to margins
        lp.topMargin = top - host.getPaddingTop();
        cover.setLayoutParams(lp);
        if (within) {
            // A move inside a page: a tap during it must still count (three quick taps on "next" are three steps).
            // The new view jumps to its place and the tap falls through to it.
            cover.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    freeze();
                    setProgress(1f);
                    host.post(this::finish);
                }
                return false;
            });
        } else {
            cover.setClickable(true);   // opening or closing a page: taps go nowhere, so it is never opened twice
        }
    }

    /**
     * Takes the picture of `oldView` (laid out, somewhere inside `host`); call before it is swapped.
     * within: a move inside a page, which lets taps through. Null when there is nothing to move.
     */
    static PageSlide begin(FrameLayout host, View oldView, int dir, boolean within) {
        if (host == null || oldView == null || dir == 0 || oldView.getWidth() <= 0 || oldView.getHeight() <= 0) return null;
        try {
            return new PageSlide(host, oldView, dir, within);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;   // no picture of the old view (e.g. a hardware bitmap in it): swapped without the move
        }
    }

    /** After the swap: `newView` is what slides in. `done` runs when the move ends (also when it is cut short). */
    void start(View newView, Runnable done) {
        this.done = done;
        neu = newView;
        host.addView(cover);
        neu.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        old.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setProgress(0f);
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(DURATION_MS);
        anim.addUpdateListener(a -> setProgress((Float) a.getAnimatedValue()));
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { finish(); }
        });
        anim.start();
    }

    /** One frame, p from 0 (old view in place) to 1 (new view in place). The easing is applied here. */
    void setProgress(float p) {
        float e = EASE.getInterpolation(Math.max(0f, Math.min(1f, p)));
        neu.setTranslationX(dir * w * (1f - e));
        old.setTranslationX(-dir * w * e);
    }

    /** For the video render: stops the timer and leaves the frames to setProgress. */
    void freeze() {
        if (anim != null) { anim.removeAllListeners(); anim.removeAllUpdateListeners(); anim.cancel(); }
    }

    /** Ends at once: the new view in place, the picture gone. */
    void finish() {
        if (ended) return;
        ended = true;
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); }
        host.removeView(cover);
        if (neu != null) { neu.setTranslationX(0f); neu.setLayerType(View.LAYER_TYPE_NONE, null); }
        old.setImageDrawable(null);
        if (done != null) done.run();
    }
}
