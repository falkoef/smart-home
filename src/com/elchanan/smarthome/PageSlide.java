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

    private final ViewGroup host;
    private final int dir, w;
    private final Bitmap shot;
    private final ImageView old;
    private View neu;
    private ValueAnimator anim;
    private Runnable done;
    private boolean ended;

    private PageSlide(ViewGroup host, View oldPage, int dir, boolean within) {
        this.host = host;
        this.dir = dir;
        w = oldPage.getWidth();
        shot = Bitmap.createBitmap(w, oldPage.getHeight(), Bitmap.Config.ARGB_8888);
        oldPage.draw(new Canvas(shot));
        old = new ImageView(host.getContext());
        old.setImageBitmap(shot);
        if (within) {
            // A move inside a page: a tap during it must still count (three quick taps on "next" are three steps).
            // The new page jumps to its place and the tap falls through to it.
            old.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    freeze();
                    setProgress(1f);
                    host.post(this::finish);
                }
                return false;
            });
        } else {
            old.setClickable(true);   // opening or closing a page: taps go nowhere, so it is never opened twice
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, oldPage.getHeight());
        lp.leftMargin = oldPage.getLeft();
        lp.topMargin = oldPage.getTop();
        old.setLayoutParams(lp);
    }

    /** Takes the picture of `oldPage` (laid out, in `host`); call before the page is swapped. Null when there is nothing to move. */
    static PageSlide begin(ViewGroup host, View oldPage, int dir, boolean within) {
        if (host == null || oldPage == null || dir == 0 || oldPage.getWidth() <= 0 || oldPage.getHeight() <= 0) return null;
        try {
            return new PageSlide(host, oldPage, dir, within);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;   // no picture of the old page (e.g. a hardware bitmap in it): the page is swapped without the move
        }
    }

    /** After the swap: the host's top child is the new page. `done` runs when the move ends (also when it is cut short). */
    void start(Runnable done) {
        this.done = done;
        neu = host.getChildAt(host.getChildCount() - 1);
        host.addView(old);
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

    /** One frame, p from 0 (old page in place) to 1 (new page in place). The easing is applied here. */
    void setProgress(float p) {
        float e = EASE.getInterpolation(Math.max(0f, Math.min(1f, p)));
        neu.setTranslationX(dir * w * (1f - e));
        old.setTranslationX(-dir * w * e);
    }

    /** For the video render: stops the timer and leaves the frames to setProgress. */
    void freeze() {
        if (anim != null) { anim.removeAllListeners(); anim.removeAllUpdateListeners(); anim.cancel(); }
    }

    /** Ends at once: the new page in place, the picture gone. */
    void finish() {
        if (ended) return;
        ended = true;
        if (anim != null) { anim.removeAllListeners(); anim.cancel(); }
        host.removeView(old);
        if (neu != null) { neu.setTranslationX(0f); neu.setLayerType(View.LAYER_TYPE_NONE, null); }
        old.setImageDrawable(null);
        if (done != null) done.run();
    }
}
