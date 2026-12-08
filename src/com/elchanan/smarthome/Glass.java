package com.elchanan.smarthome;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
 * a photo blurred offline and the cards are translucent with a light border. Works from API 24.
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

    /** Solid pill in a given colour (the vacuum's red stop and orange continue), white text on it. */
    static GradientDrawable colorPill(int color, float radiusPx, float density) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{color, (color & 0x00FFFFFF) | 0xDD000000});
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.round(1.5f * density), 0x66FFFFFF);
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

    /**
     * Blurred painting (res/drawable-nodpi/bg_sails.jpg, blurred offline) behind the glass, drawn
     * centre-crop, with a theme-coloured scrim on top so the cards and text stay readable.
     */
    static final class Background extends Drawable {
        private static Bitmap photo; // decoded once, shared by every rebuild of the root view
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect src = new Rect();
        private int top, bottom;
        private final Palette p;
        private final Bitmap bmp;

        Background(Resources res, Palette p) {
            this.p = p;
            top = p.top;
            bottom = p.bottom;
            if (photo == null) photo = BitmapFactory.decodeResource(res, R.drawable.bg_sails);
            bmp = photo;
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
            if (w <= 0 || h <= 0) return;
            if (bmp != null) {
                // centre-crop: the largest part of the bitmap with the screen's aspect ratio
                float bw = bmp.getWidth(), bh = bmp.getHeight();
                float k = Math.min(bw / w, bh / h);
                int sw = Math.round(w * k), sh = Math.round(h * k);
                int sx = Math.round((bw - sw) / 2f), sy = Math.round((bh - sh) / 2f);
                src.set(sx, sy, sx + sw, sy + sh);
                c.drawBitmap(bmp, src, b, paint);
            } else {
                paint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
                c.drawRect(b, paint);
            }
            // scrim in the theme colours (animated by setColors when the theme changes)
            int a = p.dark ? 0x80000000 : 0x59000000;
            paint.setShader(new LinearGradient(0, 0, 0, h, (top & 0x00FFFFFF) | a, (bottom & 0x00FFFFFF) | a,
                    Shader.TileMode.CLAMP));
            c.drawRect(b, paint);
            // vignette
            paint.setShader(new RadialGradient(w / 2f, h * 0.42f, Math.max(w, h) * 0.75f,
                    new int[]{0x00000000, 0x00000000, p.dark ? 0x99000000 : 0x26000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(b, paint);
            paint.setShader(null);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
