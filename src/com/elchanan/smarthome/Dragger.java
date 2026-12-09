package com.elchanan.smarthome;

import android.content.ClipData;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Edit-mode drag and drop between tiles (ids "t:...") or between widgets ("w:..."). A press that
 * moves past the touch slop starts the drag; a plain tap still reaches the view's click listener.
 * Dropping on another item of the same kind calls onDrop(dragged, target).
 */
final class Dragger {
    private Dragger() {}

    /** The custom layout lets any item be dropped on any other (tiles, widgets, the air conditioner, quick actions). */
    static boolean anyKind;

    interface Editing { boolean on(); }
    interface Drop { void drop(String dragged, String target); }

    static void attach(View v, String id, Editing editing, Drop onDrop) {
        final float[] down = new float[2];
        final boolean[] started = {false};
        final int slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
        v.setOnTouchListener((view, e) -> {
            if (!editing.on()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    started[0] = false;
                    if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!started[0] && Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) > slop) {
                        started[0] = true;
                        view.cancelLongPress();
                        view.setPressed(false);
                        view.startDragAndDrop(ClipData.newPlainText("id", id), new View.DragShadowBuilder(view), id, 0);
                        view.setAlpha(0.35f);
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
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
                    if (!dragged.equals(id)) view.post(() -> onDrop.drop(dragged, id));
                    return true;
                case DragEvent.ACTION_DRAG_ENDED:
                    view.setAlpha(view.isEnabled() ? 1f : view.getAlpha());
                    view.setScaleX(1f);
                    view.setScaleY(1f);
                    return true;
                default:
                    return true;
            }
        });
    }
}
