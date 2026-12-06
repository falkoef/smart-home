package com.elchanan.smarthome;

import android.graphics.Color;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.view.View;
import android.widget.TextView;

/** Makes the colon of a clock text blink every second. The colon keeps its width (it turns transparent), so nothing jumps. */
final class ColonBlink {
    private ColonBlink() {}

    /** Invisible but still takes its width; the text shadow is dropped too, or it would show as a faint smudge. */
    private static final class Hidden extends CharacterStyle {
        @Override public void updateDrawState(TextPaint p) {
            p.setColor(Color.TRANSPARENT);
            p.clearShadowLayer();
        }
    }

    /** Shows or hides the colons in the view's current text. */
    static void apply(TextView tv, boolean show) {
        String t = tv.getText().toString();
        if (t.indexOf(':') < 0) return;
        SpannableString s = new SpannableString(t);
        if (!show) {
            for (int i = 0; i < t.length(); i++) {
                if (t.charAt(i) == ':') s.setSpan(new Hidden(), i, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        tv.setText(s);
    }

    /** Blinks the colon of a self-updating clock (e.g. TextClock) for as long as the view is attached. */
    static void attach(final TextView tv) {
        final Runnable tick = new Runnable() {
            @Override public void run() {
                apply(tv, (System.currentTimeMillis() / 1000) % 2 == 0);
                tv.postDelayed(this, 1000 - System.currentTimeMillis() % 1000 + 5);
            }
        };
        tv.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                v.removeCallbacks(tick);
                v.post(tick);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                v.removeCallbacks(tick);
            }
        });
    }
}
