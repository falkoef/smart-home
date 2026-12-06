package com.elchanan.smarthome;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/**
 * The "warm glass" look. Real backdrop blur is not available on a plain View, so the background is
 * drawn already soft (radial glows, like an out-of-focus lamp-lit room) and the cards are
 * translucent with a light border. Works from API 24.
 */
final class Glass {
    private Glass() {}

    /** Translucent card with a light 1.5dp border. */
    static GradientDrawable card(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{p.glassTop, p.glassBottom});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), p.stroke);
        return g;
    }

    /** Amber-tinted glass for a tile that is on. */
    static GradientDrawable onCard(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{p.onTop, p.onBottom});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), p.onStroke);
        return g;
    }

    /** Solid accent pill (active tab, "done"). */
    static GradientDrawable accentPill(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{p.accent, (p.accent & 0x00FFFFFF) | 0xC7000000});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), 0xFFFFD76E);
        return g;
    }

    /** Red tinted pill for "turn everything off". */
    static GradientDrawable dangerPill(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{p.danger, (p.danger & 0x00FFFFFF) | 0x8C000000});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), p.dangerStroke);
        return g;
    }

    /** Turquoise pill for night mode (deep enough that white text stays readable). */
    static GradientDrawable nightPill(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                p.dark ? new int[]{0xE620B8C8, 0xCC0E8C9A} : new int[]{0xFF17A5B5, 0xFF0C7F8D});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), p.dark ? 0xFF7FF0E4 : 0xFF0A6A76);
        return g;
    }

    /** Small inner box (weather facts, forecast cells). */
    static GradientDrawable chip(Palette p, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(p.chip);
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), p.chipStroke);
        return g;
    }

    /** Grey and dimmed: how a full-colour icon looks when its switch is off. */
    static ColorFilter offFilter(boolean dark) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0.1f);
        float k = dark ? 0.72f : 0.85f;
        ColorMatrix dim = new ColorMatrix(new float[]{
                k, 0, 0, 0, 0,
                0, k, 0, 0, 0,
                0, 0, k, 0, 0,
                0, 0, 0, 1, 0});
        m.postConcat(dim);
        return new ColorMatrixColorFilter(m);
    }

    /** Soft, out-of-focus room behind the glass. */
    static final class Background extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int top, bottom;
        private final Palette p;

        Background(Palette p) {
            this.p = p;
            top = p.top;
            bottom = p.bottom;
        }

        void setColors(int top, int bottom) {
            this.top = top;
            this.bottom = bottom;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            paint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
            c.drawRect(b, paint);
            // window light (left), lamp glow (centre-right), small lamp, teal reflection, warm floor
            glow(c, w * 0.17f, h * 0.30f, w * 0.20f, p.glowCool);
            glow(c, w * 0.62f, h * 0.33f, w * 0.24f, p.glowWarm);
            glow(c, w * 0.85f, h * 0.27f, w * 0.10f, p.glowWarm);
            glow(c, w * 0.43f, h * 0.83f, w * 0.13f, p.glowTeal);
            glow(c, w * 0.70f, h * 0.78f, w * 0.26f, (p.glowWarm & 0x00FFFFFF) | 0x40000000);
            // bokeh dots
            glow(c, w * 0.48f, h * 0.12f, w * 0.015f, 0xCCFFD27A);
            glow(c, w * 0.77f, h * 0.09f, w * 0.012f, 0xB3FFCC70);
            // vignette
            paint.setShader(new RadialGradient(w / 2f, h * 0.42f, Math.max(w, h) * 0.75f,
                    new int[]{0x00000000, 0x00000000, p.dark ? 0x99000000 : 0x33000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(b, paint);
            paint.setShader(null);
        }

        private void glow(Canvas c, float x, float y, float r, int color) {
            if (r <= 0) return;
            paint.setShader(new RadialGradient(x, y, r, new int[]{color, color & 0x00FFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
