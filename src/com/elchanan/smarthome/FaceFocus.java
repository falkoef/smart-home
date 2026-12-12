package com.elchanan.smarthome;

/**
 * Where the screen saver's slow zoom goes when the photo has faces in it (pure logic, no Android).
 * The faces come from android.media.FaceDetector: the point between the eyes, the distance between the eyes and a
 * confidence. All of them together make one box; the zoom moves that box toward the middle of the screen and grows
 * until the box would no longer fit, without ever showing an edge of a photo that fills the screen.
 */
final class FaceFocus {
    private FaceFocus() {}

    /** Same as FaceDetector.Face.CONFIDENCE_THRESHOLD: below it a "face" is usually not one. */
    static final float MIN_CONFIDENCE = 0.4f;
    /** The zoom without faces (as before), and the most it grows toward faces. */
    static final float ZOOM = 1.07f, MAX_ZOOM = 1.2f;
    /** The faces may take at most this part of the screen at the end of the zoom. */
    static final float ROOM = 0.8f;

    /**
     * One box around all the faces, as parts (0..1) of an image of {@code iw} x {@code ih}: {centerX, centerY, width,
     * height}, or null when there is no face to trust. Each face is a row {midX, midY, eyesDistance, confidence} in
     * pixels of that image; a face reaches about 1.3 eye distances to each side, 1.3 above the eyes and 2 below them.
     */
    static float[] box(float[][] faces, int iw, int ih) {
        if (faces == null || iw <= 0 || ih <= 0) return null;
        float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
        for (float[] f : faces) {
            if (f == null || f.length < 4 || f[3] < MIN_CONFIDENCE || f[2] <= 0) continue;
            l = Math.min(l, f[0] - 1.3f * f[2]);
            r = Math.max(r, f[0] + 1.3f * f[2]);
            t = Math.min(t, f[1] - 1.3f * f[2]);
            b = Math.max(b, f[1] + 2f * f[2]);
        }
        if (r < l) return null;
        l = clamp(l, 0, iw); r = clamp(r, 0, iw); t = clamp(t, 0, ih); b = clamp(b, 0, ih);
        return new float[]{(l + r) / 2 / iw, (t + b) / 2 / ih, (r - l) / iw, (b - t) / ih};
    }

    /**
     * The move along one axis (the view is scaled around its middle) that brings the point {@code f} (0..1 of the
     * shown image) to the middle of the view, as far as it goes without showing an edge. {@code shown} = the image's
     * length on screen before the zoom; an image shorter than the view (bars at the sides) stays in the middle.
     * The view draws only what is inside its own bounds and then scales and moves that, so the part of the image a
     * crop left out never comes back: only the zoom makes room to move.
     */
    static float shift(float view, float shown, float f, float scale) {
        float d = Math.min(shown, view) * scale;
        if (d <= view) return 0;
        float lim = (d - view) / 2;
        return clamp(-(f - 0.5f) * shown * scale, -lim, lim);
    }

    /**
     * The zoom from the photo's first frame ({@code base}) to its last one, for {@code box}: {scale0, x0, y0,
     * scale1, x1, y1} (scale and translation of the photo's view, which is {@code vw} x {@code vh} and scaled
     * around its middle). {@code fit}: the image is shown whole (FIT_CENTER), else it fills the view (CENTER_CROP).
     */
    static float[] plan(int vw, int vh, int iw, int ih, boolean fit, float base, float[] box) {
        float s = fit ? Math.min(vw / (float) iw, vh / (float) ih) : Math.max(vw / (float) iw, vh / (float) ih);
        float sw = iw * s, sh = ih * s;
        // As close as the faces allow: they keep some room around them, but the zoom never goes below the usual one.
        float most = Math.min(box[2] > 0 ? ROOM * vw / (box[2] * sw) : Float.MAX_VALUE,
                box[3] > 0 ? ROOM * vh / (box[3] * sh) : Float.MAX_VALUE);
        float end = base * clamp(most / base, ZOOM, MAX_ZOOM);
        return new float[]{
                base, shift(vw, sw, box[0], base), shift(vh, sh, box[1], base),
                end, shift(vw, sw, box[0], end), shift(vh, sh, box[1], end)};
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
