package com.elchanan.smarthome;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

/** Small view-building helpers. */
final class Views {
    private Views() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static GradientDrawable shape(int fill, int stroke, int strokeWidthPx, int radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokeWidthPx > 0) g.setStroke(strokeWidthPx, stroke);
        return g;
    }

    static int iconRes(Context c, String name) {
        int id = c.getResources().getIdentifier("ic_" + name, "drawable", c.getPackageName());
        return id != 0 ? id : c.getResources().getIdentifier("ic_generic", "drawable", c.getPackageName());
    }

    /** Full-colour "3D" icon (res/drawable/ic3_*), never tinted. Falls back to ic3_generic. */
    static ImageView icon3d(Context c, String name, int sizeDp) {
        String n = name.startsWith("ic3_") ? name : "ic3_" + name;
        int id = c.getResources().getIdentifier(n, "drawable", c.getPackageName());
        if (id == 0) id = c.getResources().getIdentifier("ic3_generic", "drawable", c.getPackageName());
        ImageView v = new ImageView(c);
        v.setImageResource(id);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    static ImageView icon(Context c, String name, int sizeDp, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(iconRes(c, name));
        v.setColorFilter(tint);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }
}
