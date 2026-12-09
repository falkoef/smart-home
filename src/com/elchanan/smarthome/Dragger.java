package com.elchanan.smarthome;

import android.content.ClipData;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Edit-mode drag and drop between tiles (ids "t:...") or between widgets ("w:..."). On a page that does not scroll a
 * press that moves past the touch slop starts the drag; on a page that scrolls a swipe scrolls, and a long press starts
 * the drag. A plain tap still reaches the view's click listener.
 * Dropping on another item of the same kind calls onDrop(dragged, target).
 */
final class Dragger {
    private Dragger() {}

    /** The custom layout lets any item be dropped on any other (tiles, widgets, the air conditioner, quick actions). */
    static boolean anyKind;

    /** View tag key holding the item id (tests find drop targets with it). */
    static final int TAG_KEY = 0x7f5a0001;

    /**
     * A drag is running (between startDragAndDrop and ACTION_DRAG_ENDED). The page must not be rebuilt then: the
     * framework still holds the views that took part in the drag, so the reorder waits for the end (see {@link #busy}).
     */
    private static long activeSince;
    /** The drop to apply once the drag has ended. */
    private static Runnable pendingDrop;
    /** A rebuild asked for during the drag, run after it when there was no drop. */
    static Runnable deferred;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** True while a drag runs (a drag left over for more than a minute, e.g. the screen went off, does not count). */
    static boolean busy() {
        return activeSince != 0 && SystemClock.uptimeMillis() - activeSince < 60_000;
    }

    /** The drag is over: apply the drop (or a deferred rebuild) after the framework has finished dispatching. */
    private static void finish() {
        if (activeSince == 0 && pendingDrop == null) return;
        activeSince = 0;
        Runnable drop = pendingDrop, later = deferred;
        pendingDrop = null;
        deferred = null;
        AppLog.i("drag", "ended, " + (drop != null ? "applying the drop" : later != null ? "running a deferred rebuild" : "nothing to do"));
        MAIN.post(() -> {
            try {
                if (drop != null) drop.run();
                else if (later != null) later.run();
            } catch (RuntimeException ex) {
                AppLog.e("drag", "applying the drop failed", ex);
                throw ex;
            }
        });
    }

    interface Editing { boolean on(); }

    /** True when a ScrollView above the view can scroll (the phone, the custom layout): then a drag needs a long press. */
    static boolean inScrollingPage(View v) {
        for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) {
            if (p instanceof android.widget.ScrollView) {
                View sv = (View) p;
                if (sv.canScrollVertically(1) || sv.canScrollVertically(-1)) return true;
            }
        }
        return false;
    }

    private static void begin(View view, String id) {
        view.cancelLongPress();
        view.setPressed(false);
        pendingDrop = null;
        activeSince = SystemClock.uptimeMillis();
        boolean ok;
        try {
            ok = view.startDragAndDrop(ClipData.newPlainText("id", id), new View.DragShadowBuilder(view), id, 0);
        } catch (RuntimeException ex) {
            AppLog.e("drag", "startDragAndDrop failed for " + id, ex);
            ok = false;
        }
        AppLog.i("drag", "start " + id + (ok ? "" : " (refused)"));
        if (ok) view.setAlpha(0.35f);
        else activeSince = 0;
    }
    interface Drop { void drop(String dragged, String target); }

    static void attach(View v, String id, Editing editing, Drop onDrop) {
        v.setTag(TAG_KEY, id);
        final float[] down = new float[2];
        final boolean[] started = {false}, scrolls = {false};
        final int slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
        final Runnable[] hold = {null};
        v.setOnTouchListener((view, e) -> {
            if (!editing.on()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    started[0] = false;
                    scrolls[0] = inScrollingPage(view);
                    if (hold[0] != null) view.removeCallbacks(hold[0]);
                    hold[0] = null;
                    if (!scrolls[0]) {
                        if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
                    } else {
                        // the page scrolls: a swipe is for it; holding still starts the drag
                        hold[0] = () -> {
                            hold[0] = null;
                            if (started[0] || !view.isAttachedToWindow()) return;
                            if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
                            started[0] = true;
                            begin(view, id);
                        };
                        view.postDelayed(hold[0], ViewConfiguration.getLongPressTimeout());
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!started[0] && Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > slop) {
                        if (scrolls[0]) {   // moved before the long press: a scroll, not a drag
                            if (hold[0] != null) view.removeCallbacks(hold[0]);
                            hold[0] = null;
                            break;
                        }
                        started[0] = true;
                        begin(view, id);
                        return true;
                    }
                    if (started[0]) return true;
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (hold[0] != null) view.removeCallbacks(hold[0]);
                    hold[0] = null;
                    if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(false);
                    if (started[0]) return true;
                    break;
                default:
                    break;
            }
            return false;
        });
        v.setOnDragListener((view, e) -> {
            Object local = e.getLocalState();
            if (!(local instanceof String)) return false;
            String dragged = (String) local;
            boolean sameKind = anyKind || dragged.regionMatches(0, id, 0, 2);
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return sameKind;
                case DragEvent.ACTION_DRAG_ENTERED:
                    if (!dragged.equals(id)) view.animate().scaleX(1.05f).scaleY(1.05f).setDuration(120).start();
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    return true;
                case DragEvent.ACTION_DROP:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    // Applied after ACTION_DRAG_ENDED: rebuilding the page in the middle of the drag crashed the app.
                    if (!dragged.equals(id)) pendingDrop = () -> onDrop.drop(dragged, id);
                    AppLog.i("drag", "drop " + dragged + " on " + id);
                    return true;
                case DragEvent.ACTION_DRAG_ENDED:
                    view.setAlpha(view.isEnabled() ? 1f : view.getAlpha());
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                    finish();
                    return true;
                default:
                    return true;
            }
        });
    }
}
