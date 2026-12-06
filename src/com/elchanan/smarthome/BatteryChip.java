package com.elchanan.smarthome;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.view.View;

/** Small battery indicator for the top corner: battery outline, percentage, and a bolt while charging. */
final class BatteryChip extends View {
    private final Palette pal;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path bolt = new Path();
    private final float d;
    private int level = -1;
    private boolean charging;
    private boolean registered;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            read(i);
        }
    };

    BatteryChip(Context c, Palette pal) {
        super(c);
        this.pal = pal;
        d = c.getResources().getDisplayMetrics().density;
        setContentDescription("סוללה");
    }

    /** Start listening (the sticky broadcast also gives the current value at once). */
    void start() {
        if (registered) return;
        Intent sticky = getContext().registerReceiver(receiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registered = true;
        read(sticky);
    }

    void stop() {
        if (!registered) return;
        try {
            getContext().unregisterReceiver(receiver);
        } catch (RuntimeException ignored) {
            // already gone
        }
        registered = false;
    }

    private void read(Intent i) {
        if (i == null) return;
        int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        level = lvl < 0 || scale <= 0 ? -1 : Math.round(lvl * 100f / scale);
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                || i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        setContentDescription("סוללה " + (level < 0 ? "" : level + "%") + (charging ? ", בטעינה" : ""));
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(86 * d), Math.round(30 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        if (level < 0) return;
        float w = getWidth(), h = getHeight();
        // pill background
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pal.chip);
        c.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(d);
        paint.setColor(pal.chipStroke);
        c.drawRoundRect(d / 2, d / 2, w - d / 2, h - d / 2, h / 2, h / 2, paint);

        int fillCol = charging ? pal.good : level <= 15 ? pal.error : pal.text;
        // battery body (left part of the pill), the percentage sits to its right
        float bx = 9 * d, bw = 28 * d, bh = 14 * d, by = (h - bh) / 2;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * d);
        paint.setColor(pal.text);
        r.set(bx, by, bx + bw, by + bh);
        c.drawRoundRect(r, 3.5f * d, 3.5f * d, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawRoundRect(bx + bw + 1.2f * d, h / 2 - 3 * d, bx + bw + 3.4f * d, h / 2 + 3 * d, d, d, paint); // terminal
        float pad = 2.6f * d, fw = (bw - 2 * pad) * Math.max(level, 4) / 100f;
        paint.setColor(fillCol);
        r.set(bx + pad, by + pad, bx + pad + fw, by + bh - pad);
        c.drawRoundRect(r, 1.8f * d, 1.8f * d, paint);

        if (charging) { // lightning bolt over the battery, outlined so it reads on any fill
            float cx = bx + bw / 2, cy = h / 2, s = d;
            bolt.reset();
            bolt.moveTo(cx + 1.5f * s, cy - 6.5f * s);
            bolt.lineTo(cx - 4 * s, cy + 1 * s);
            bolt.lineTo(cx - 0.5f * s, cy + 1 * s);
            bolt.lineTo(cx - 1.5f * s, cy + 6.5f * s);
            bolt.lineTo(cx + 4 * s, cy - 1.5f * s);
            bolt.lineTo(cx + 0.5f * s, cy - 1.5f * s);
            bolt.close();
            paint.setStyle(Paint.Style.FILL_AND_STROKE);
            paint.setStrokeWidth(1.2f * d);
            paint.setColor(pal.dark ? 0xFF2A1A0C : 0xFFFFFFFF);
            c.drawPath(bolt, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(pal.dark ? 0xFFFFFFFF : 0xFF2A1A0C);
            c.drawPath(bolt, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(level <= 15 && !charging ? pal.error : pal.text);
        paint.setTextSize(13 * d);
        paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(level + "%", bx + bw + 7 * d, h / 2 - (paint.ascent() + paint.descent()) / 2, paint);
        paint.setFakeBoldText(false);
    }
}
