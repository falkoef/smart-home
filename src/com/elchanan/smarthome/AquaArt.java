package com.elchanan.smarthome;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Falquarium creatures, drawn in code (original designs). Every creature is drawn in unit space:
 * the caller translates to its centre and scales by its size, the nose points to +x.
 * Shaders and paths are made once and reused, so a frame allocates nothing.
 */
final class AquaArt {
    private static final int SEG = 12;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path(), fin = new Path(), tail = new Path(), tmp = new Path();
    private static final float[] FORK = {0, -0.03f, 0.13f, -0.20f, 0.30f, -0.24f, 0.18f, -0.04f,
            0.13f, 0f, 0.18f, 0.04f, 0.30f, 0.24f, 0.13f, 0.20f, 0, 0.03f};
    private static final float[] ROUND = {0, -0.04f, 0.10f, -0.20f, 0.24f, -0.22f, 0.30f, -0.08f,
            0.31f, 0f, 0.30f, 0.08f, 0.24f, 0.22f, 0.10f, 0.20f, 0, 0.04f};
    private final float[] armX = new float[11], armY = new float[11];
    private final float[] sx = new float[SEG + 1], sy = new float[SEG + 1], wd = new float[SEG + 1];

    // zarzir: sunset coral back, cream belly, navy chevrons (original palette)
    private final Shader zBody = new LinearGradient(0, -0.22f, 0, 0.22f,
            new int[]{0xFFE8553A, 0xFFFF8F5A, 0xFFFFE2B8}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
    private final Shader zFin = new LinearGradient(-0.5f, 0, -0.85f, 0, 0xFFFF9A5C, 0x66FFD27A, Shader.TileMode.CLAMP);
    private final Shader sheen = new LinearGradient(0, -0.2f, 0, 0.02f, 0x88FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    // lantern fish: deep indigo, violet belly, cyan lights
    private final Shader lBody = new LinearGradient(0, -0.3f, 0, 0.3f,
            new int[]{0xFF1B1446, 0xFF3A2A86, 0xFF7B5FC9}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader lFin = new LinearGradient(-0.45f, 0, -0.8f, 0, 0xFF5B47B8, 0x553FE0E8, Shader.TileMode.CLAMP);
    private final Shader orbGlow = new RadialGradient(0, 0, 1f, new int[]{0xFFFFFFFF, 0xCC7DF9FF, 0x337DF9FF, 0x007DF9FF},
            new float[]{0f, 0.15f, 0.45f, 1f}, Shader.TileMode.CLAMP);
    // the ink shadow (invader)
    private final Shader inkBody = new RadialGradient(0.15f, -0.1f, 0.7f, new int[]{0xFF4A2A6E, 0xFF22113A, 0xF00B0614},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader inkAura = new RadialGradient(0, 0, 1f, new int[]{0x66150828, 0x33150828, 0x00150828},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    private final Shader eyeGlow = new RadialGradient(0, 0, 1f, new int[]{0xCCFFC247, 0x55FF8A1F, 0x00FF8A1F},
            new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP);
    // coins and food
    private final Shader pelletSh = new RadialGradient(-0.35f, -0.35f, 1.3f, new int[]{0xFFFFE7A8, 0xFFC98A3A, 0xFF7A4A1A},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    private final Shader[] coinFace = {
            coin(0xFFFFC9A0, 0xFFD07A45, 0xFF8A4520),   // copper
            coin(0xFFFFFFFF, 0xFFC6D2DC, 0xFF7C8A96),   // silver
            coin(0xFFFFF6C0, 0xFFFFC628, 0xFFB57A00),   // gold
            new RadialGradient(-0.35f, -0.4f, 1.3f, new int[]{0xFFFFFFFF, 0xFFF3E6FF, 0xFFC7B8E8, 0xFF9AD9E8},
                    new float[]{0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP),   // pearl
    };
    private static final int[] COIN_RIM = {0xFF7A3A18, 0xFF5E6B76, 0xFF9A6400, 0xFFB0A0D0};

    AquaArt() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    private static Shader coin(int hi, int mid, int lo) {
        return new RadialGradient(-0.35f, -0.4f, 1.4f, new int[]{hi, mid, lo}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    // ---------------- fish body ----------------

    /**
     * The spine bends as a travelling wave, stronger toward the tail; the outline follows it.
     * u = 0 nose .. 1 tail root. Returns nothing: fills sx/sy/wd and `body`.
     */
    private void spine(float phase, float amp, float len, float thick, float bluntness) {
        for (int i = 0; i <= SEG; i++) {
            float u = i / (float) SEG;
            sx[i] = 0.5f - u * len;
            sy[i] = amp * (float) Math.pow(u, 1.6) * (float) Math.sin(phase - u * 2.8f);
            float s = (float) Math.sin(Math.PI * Math.min(1f, u * 0.92f + 0.08f));
            wd[i] = thick * (float) Math.pow(Math.max(0f, s), bluntness) * (1f - 0.55f * u) + 0.012f;
        }
        body.rewind();
        body.moveTo(sx[0] + 0.015f, sy[0]);
        for (int i = 1; i <= SEG; i++) body.lineTo(sx[i], sy[i] - wd[i]);
        for (int i = SEG; i >= 1; i--) body.lineTo(sx[i], sy[i] + wd[i]);
        body.close();
    }

    /** Forked or rounded tail fan at the tail root, flexing behind the body wave. */
    private void tailFan(float phase, float size, boolean forked) {
        float rx = sx[SEG], ry = sy[SEG];
        float ang = (float) Math.atan2(sy[SEG] - sy[SEG - 2], sx[SEG] - sx[SEG - 2]);
        ang += 0.35f * (float) Math.sin(phase - 3.2f);
        float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);
        tail.rewind();
        // local tail coords: x along the fin (away from the body), y across
        float[] pts = forked ? FORK : ROUND;   // fin outline; points 1..n-2 scale with `size`
        int last = pts.length - 2;
        tail.moveTo(rx + pts[0] * cos - pts[1] * sin, ry + pts[0] * sin + pts[1] * cos);
        for (int i = 2; i + 3 < pts.length; i += 4) {
            float k1 = i < last ? size : 1f, k2 = i + 2 < last ? size : 1f;
            float ax = pts[i] * k1, ay = pts[i + 1] * k1, bx = pts[i + 2] * k2, by = pts[i + 3] * k2;
            tail.quadTo(rx + ax * cos - ay * sin, ry + ax * sin + ay * cos, rx + bx * cos - by * sin, ry + bx * sin + by * cos);
        }
        tail.close();
    }

    /**
     * The zarzir, original Falquarium starter fish.
     * hunger 0..1 greys it out; blink 0..1 closes the eye; look is where the pupil points (-1..1).
     */
    void zarzir(Canvas c, float phase, float speed, float hunger, float gulp, float blink, float lookX, float lookY, int alpha) {
        float amp = 0.05f + Math.min(0.06f, speed * 0.0003f);
        spine(phase, amp, 0.86f, 0.2f, 0.7f);
        tailFan(phase, 1f, true);
        fill.setAlpha(255);
        // tail and fins first, behind the body
        fill.setShader(zFin);
        fill.setAlpha(alpha);
        c.drawPath(tail, fill);
        dorsal(c, phase, 0.13f, alpha);
        // body
        fill.setShader(zBody);
        fill.setAlpha(alpha);
        float gs = 1f + gulp * 0.1f;
        c.save();
        c.scale(1f, gs);
        c.drawPath(body, fill);
        // navy chevrons across the back, clipped to the body
        c.save();
        c.clipPath(body);
        stroke.setShader(null);
        stroke.setColor(0xFF1E2A55);
        stroke.setAlpha(alpha * 200 / 255);
        stroke.setStrokeWidth(0.035f);
        for (int k = 0; k < 3; k++) {
            int i = 4 + k * 2;
            tmp.rewind();
            tmp.moveTo(sx[i] + 0.05f, sy[i] - wd[i] - 0.02f);
            tmp.quadTo(sx[i] - 0.04f, sy[i], sx[i] + 0.05f, sy[i] + wd[i] * 0.2f);
            c.drawPath(tmp, stroke);
        }
        // sheen on the upper body
        fill.setShader(sheen);
        fill.setAlpha(alpha);
        c.drawOval(-0.32f, -0.19f, 0.36f, -0.02f, fill);
        c.restore();
        hungerTint(c, hunger, alpha);
        // gill line and rim
        stroke.setShader(null);
        stroke.setColor(0xFF9B3020);
        stroke.setAlpha(alpha * 120 / 255);
        stroke.setStrokeWidth(0.012f);
        tmp.rewind();
        tmp.moveTo(sx[2] - 0.01f, sy[2] - wd[2] * 0.7f);
        tmp.quadTo(sx[2] - 0.05f, sy[2], sx[2] - 0.01f, sy[2] + wd[2] * 0.7f);
        c.drawPath(tmp, stroke);
        stroke.setColor(0xFFFFE0C0);
        stroke.setAlpha(alpha * 90 / 255);
        stroke.setStrokeWidth(0.01f);
        c.drawPath(body, stroke);
        c.restore();
        pectoral(c, phase, sx[3], sy[3] + wd[3] * 0.35f, 0xFFFFB07A, alpha);
        eye(c, sx[1] - 0.04f, sy[1] - wd[1] * 0.25f, 0.062f, blink, lookX, lookY, alpha, 0xFF14143A);
        // mouth
        stroke.setColor(0xFF7A2615);
        stroke.setAlpha(alpha * 160 / 255);
        stroke.setStrokeWidth(0.014f);
        float mo = gulp * 0.03f;
        c.drawLine(sx[0] - 0.01f, sy[0] + 0.035f + mo, sx[0] - 0.06f, sy[0] + 0.03f, stroke);
    }

    /** The lantern fish: rounder, a glowing lure on a stalk, and lights along the belly. glowK 0..1 (1 in the dark). */
    void lantern(Canvas c, float phase, float speed, float hunger, float gulp, float blink, float lookX, float lookY,
                 float glowK, float time, int alpha) {
        float amp = 0.04f + Math.min(0.05f, speed * 0.0003f);
        spine(phase * 0.8f, amp, 0.8f, 0.3f, 0.55f);
        tailFan(phase * 0.8f, 0.95f, false);
        fill.setShader(lFin);
        fill.setAlpha(alpha);
        c.drawPath(tail, fill);
        dorsalL(c, phase, alpha);
        fill.setShader(lBody);
        fill.setAlpha(alpha);
        c.save();
        c.scale(1f, 1f + gulp * 0.08f);
        c.drawPath(body, fill);
        c.save();
        c.clipPath(body);
        fill.setShader(sheen);
        fill.setAlpha(alpha / 2);
        c.drawOval(-0.25f, -0.27f, 0.32f, -0.05f, fill);
        c.restore();
        hungerTint(c, hunger, alpha);
        // photophores along the belly, twinkling one after the other
        fill.setShader(null);
        for (int i = 3; i <= 9; i++) {
            float tw = 0.55f + 0.45f * (float) Math.sin(time * 3f - i * 0.8f);
            float px = sx[i], py = sy[i] + wd[i] * 0.62f;
            float r = 0.022f + 0.01f * glowK;
            glow.setShader(orbGlow);
            glow.setAlpha((int) (alpha * (0.25f + 0.6f * glowK) * tw));
            c.save();
            c.translate(px, py);
            c.scale(r * 3.2f, r * 3.2f);
            c.drawCircle(0, 0, 1f, glow);
            c.restore();
            fill.setColor(0xFFB8FBFF);
            fill.setAlpha((int) (alpha * (0.6f + 0.4f * tw)));
            c.drawCircle(px, py, r * 0.5f, fill);
        }
        stroke.setShader(null);
        stroke.setColor(0xFFB9A6FF);
        stroke.setAlpha(alpha * 80 / 255);
        stroke.setStrokeWidth(0.01f);
        c.drawPath(body, stroke);
        c.restore();
        pectoral(c, phase, sx[4], sy[4] + wd[4] * 0.3f, 0xFF7E6BE0, alpha);
        eye(c, sx[2] - 0.02f, sy[2] - wd[2] * 0.2f, 0.085f, blink, lookX, lookY, alpha, 0xFF0A0A20);
        // the lure: a stalk from the forehead, bobbing, with a light at its tip
        float hx = sx[2] + 0.02f, hy = sy[2] - wd[2] * 0.85f;
        float bob = (float) Math.sin(time * 2.2f) * 0.03f;
        float tx = sx[0] + 0.16f, ty = sy[0] - 0.36f + bob;
        tmp.rewind();
        tmp.moveTo(hx, hy);
        tmp.quadTo(hx + 0.02f, ty - 0.12f, tx, ty);
        stroke.setColor(0xFF4A3A9A);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(0.02f);
        c.drawPath(tmp, stroke);
        float pulse = 0.85f + 0.15f * (float) Math.sin(time * 5f);
        float gr = (0.14f + 0.12f * glowK) * pulse;
        glow.setShader(orbGlow);
        glow.setAlpha((int) (alpha * (0.5f + 0.3f * glowK)));
        c.save();
        c.translate(tx, ty);
        c.scale(gr, gr);
        c.drawCircle(0, 0, 1f, glow);
        c.restore();
        fill.setShader(null);
        fill.setColor(0xFFF2FFFF);
        fill.setAlpha(alpha);
        c.drawCircle(tx, ty, 0.035f, fill);
    }

    private void hungerTint(Canvas c, float hunger, int alpha) {
        if (hunger <= 0f) return;
        fill.setShader(null);
        // grey while hungry, then a sickly pale green as it gets sick (hunger above 0.4)
        fill.setColor(hunger <= 0.4f ? 0xFF5E7268 : lerpColor(0xFF5E7268, 0xFF8FA86A, Math.min(1f, (hunger - 0.4f) / 0.6f)));
        fill.setAlpha((int) (alpha * 0.7f * Math.min(1f, hunger)));
        c.drawPath(body, fill);
    }

    private void dorsal(Canvas c, float phase, float h, int alpha) {
        fin.rewind();
        int a = 3, b = 8;
        fin.moveTo(sx[a], sy[a] - wd[a] + 0.01f);
        float wave = 0.02f * (float) Math.sin(phase * 1.3f);
        fin.cubicTo(sx[a] - 0.04f, sy[a] - wd[a] - h, sx[b] + 0.08f + wave, sy[b] - wd[b] - h * 0.9f,
                sx[b] - 0.02f, sy[b] - wd[b] + 0.01f);
        fin.close();
        fill.setShader(zFin);
        fill.setAlpha(alpha);
        c.drawPath(fin, fill);
    }

    private void dorsalL(Canvas c, float phase, int alpha) {
        fin.rewind();
        int a = 4, b = 10;
        fin.moveTo(sx[a], sy[a] - wd[a] + 0.01f);
        fin.quadTo(sx[(a + b) / 2], sy[(a + b) / 2] - wd[(a + b) / 2] - 0.12f - 0.02f * (float) Math.sin(phase), sx[b], sy[b] - wd[b] + 0.01f);
        fin.close();
        fill.setShader(lFin);
        fill.setAlpha(alpha);
        c.drawPath(fin, fill);
    }

    private void pectoral(Canvas c, float phase, float x, float y, int color, int alpha) {
        c.save();
        c.translate(x, y);
        c.rotate(25f + 25f * (float) Math.sin(phase * 1.6f));
        fill.setShader(null);
        fill.setColor(color);
        fill.setAlpha(alpha * 190 / 255);
        c.drawOval(-0.11f, -0.025f, 0.01f, 0.03f, fill);
        c.restore();
    }

    private void eye(Canvas c, float x, float y, float r, float blink, float lx, float ly, int alpha, int pupil) {
        fill.setShader(null);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha(alpha);
        float open = 1f - blink;
        c.save();
        c.translate(x, y);
        c.scale(1f, Math.max(0.08f, open));
        c.drawCircle(0, 0, r, fill);
        fill.setColor(pupil);
        fill.setAlpha(alpha);
        c.drawCircle(lx * r * 0.32f, ly * r * 0.3f, r * 0.58f, fill);
        fill.setColor(0xFFFFFFFF);
        c.drawCircle(lx * r * 0.32f + r * 0.22f, ly * r * 0.3f - r * 0.25f, r * 0.18f, fill);
        c.restore();
    }

    // ---------------- the ink shadow ----------------

    /**
     * The invader: a dark mantle with glowing amber eyes and six trailing arms, in unit space (about 1 across).
     * hit 0..1 flashes it white; hp 0..1 for the ring of pips; time drives the arms.
     */
    void inkShadow(Canvas c, float time, float hit, float hpFrac, int alpha, float squash) {
        glow.setShader(inkAura);
        glow.setAlpha(alpha);
        c.drawCircle(0, 0, 1.25f, glow);
        c.save();
        c.scale(1f + squash * 0.18f, 1f - squash * 0.15f);
        // arms trail behind (-x), each a tapered ribbon
        for (int k = 0; k < 6; k++) {
            float off = (k - 2.5f) * 0.075f;
            float len = 0.62f + 0.06f * (k % 3);
            tmp.rewind();
            int n = 10;
            float[] ax = armX, ay = armY;
            for (int i = 0; i <= n; i++) {
                float s = i / (float) n;
                ax[i] = -0.18f - s * len;
                ay[i] = off * (1f + s * 1.4f) + (float) Math.sin(time * 4.2f + k * 1.1f - s * 4f) * 0.09f * s;
            }
            tmp.moveTo(ax[0], ay[0] - 0.035f);
            for (int i = 1; i <= n; i++) tmp.lineTo(ax[i], ay[i] - 0.035f * (1f - i / (float) n));
            for (int i = n; i >= 0; i--) tmp.lineTo(ax[i], ay[i] + 0.035f * (1f - i / (float) n));
            tmp.close();
            fill.setShader(null);
            fill.setColor(k % 2 == 0 ? 0xFF2A1646 : 0xFF1C0E32);
            fill.setAlpha(alpha);
            c.drawPath(tmp, fill);
            // suckers glint
            fill.setColor(0xFF8D63C9);
            fill.setAlpha(alpha / 3);
            c.drawCircle(ax[n / 2], ay[n / 2], 0.012f, fill);
        }
        // mantle: a teardrop pointing forward
        body.rewind();
        body.moveTo(0.48f, 0f);
        body.cubicTo(0.45f, -0.26f, 0.0f, -0.34f, -0.24f, -0.2f);
        body.cubicTo(-0.34f, -0.12f, -0.34f, 0.12f, -0.24f, 0.2f);
        body.cubicTo(0.0f, 0.34f, 0.45f, 0.26f, 0.48f, 0f);
        body.close();
        fill.setShader(inkBody);
        fill.setAlpha(alpha);
        c.drawPath(body, fill);
        // fins rippling along the mantle
        float rp = (float) Math.sin(time * 6f) * 0.03f;
        fin.rewind();
        fin.moveTo(0.3f, -0.2f);
        fin.quadTo(0.42f, -0.36f + rp, 0.12f, -0.3f);
        fin.close();
        fin.moveTo(0.3f, 0.2f);
        fin.quadTo(0.42f, 0.36f - rp, 0.12f, 0.3f);
        fin.close();
        fill.setShader(null);
        fill.setColor(0xFF3B2160);
        fill.setAlpha(alpha);
        c.drawPath(fin, fill);
        // a violet rim, breathing
        stroke.setShader(null);
        stroke.setColor(0xFFB88CFF);
        stroke.setAlpha((int) (alpha * (0.35f + 0.25f * Math.sin(time * 3f))));
        stroke.setStrokeWidth(0.018f);
        c.drawPath(body, stroke);
        // eyes: amber, slit pupils, glowing
        for (int s = -1; s <= 1; s += 2) {
            float ex = 0.2f, ey = s * 0.1f;
            glow.setShader(eyeGlow);
            glow.setAlpha(alpha);
            c.save();
            c.translate(ex, ey);
            c.scale(0.16f, 0.16f);
            c.drawCircle(0, 0, 1f, glow);
            c.restore();
            fill.setShader(null);
            fill.setColor(0xFFFFC247);
            fill.setAlpha(alpha);
            c.drawOval(ex - 0.06f, ey - 0.045f, ex + 0.06f, ey + 0.045f, fill);
            fill.setColor(0xFF1A0A00);
            float blinkS = (time % 3.7f) < 0.12f ? 0.15f : 1f;
            c.drawOval(ex - 0.012f, ey - 0.04f * blinkS, ex + 0.012f, ey + 0.04f * blinkS, fill);
        }
        if (hit > 0f) {   // white flash
            fill.setShader(null);
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha((int) (alpha * 0.75f * hit));
            c.drawPath(body, fill);
        }
        c.restore();
        // health: pips in an arc above
        if (hpFrac < 1f && hpFrac > 0f) {
            int pips = 12, on = Math.round(hpFrac * pips);
            for (int i = 0; i < pips; i++) {
                double a = Math.PI * (1.15 + 0.7 * i / (pips - 1.0));
                float px = (float) Math.cos(a) * 0.62f, py = (float) Math.sin(a) * 0.62f;
                fill.setShader(null);
                fill.setColor(i < on ? 0xFFFF5A6E : 0x55FFFFFF);
                fill.setAlpha(i < on ? alpha : alpha / 3);
                c.drawCircle(px, py, 0.028f, fill);
            }
        }
    }

    // ---------------- coins and food ----------------

    /** A spinning coin in unit space (radius 1). spin turns it, squash 0 = round. */
    void coin(Canvas c, int kind, float spin, float squashX, float squashY, int alpha, float glint) {
        float cs = (float) Math.cos(spin);
        float w = kind == AquaSim.PEARL ? 1f : Math.max(0.14f, Math.abs(cs));
        c.save();
        c.scale(w * squashX, squashY);
        fill.setShader(coinFace[kind]);
        fill.setAlpha(alpha);
        c.drawCircle(0, 0, 1f, fill);
        if (kind != AquaSim.PEARL) {
            stroke.setShader(null);
            stroke.setColor(COIN_RIM[kind]);
            stroke.setAlpha(alpha);
            stroke.setStrokeWidth(0.12f);
            c.drawCircle(0, 0, 0.92f, stroke);
            if (cs > 0f) {   // the face: a small embossed fish
                stroke.setStrokeWidth(0.1f);
                stroke.setAlpha(alpha * 170 / 255);
                tmp.rewind();
                tmp.moveTo(0.42f, 0f);
                tmp.quadTo(0.05f, -0.38f, -0.3f, 0f);
                tmp.quadTo(0.05f, 0.38f, 0.42f, 0f);
                tmp.moveTo(-0.3f, 0f);
                tmp.lineTo(-0.5f, -0.2f);
                tmp.lineTo(-0.5f, 0.2f);
                tmp.close();
                c.drawPath(tmp, stroke);
            }
        }
        c.restore();
        if (glint > 0f) star(c, 0.45f, -0.5f, 0.75f * glint, 0xFFFFFFFF, (int) (alpha * glint));
    }

    void pellet(Canvas c, int alpha) {
        fill.setShader(pelletSh);
        fill.setAlpha(alpha);
        c.drawCircle(0, 0, 1f, fill);
    }

    /** A four-pointed glint. */
    void star(Canvas c, float x, float y, float r, int color, int alpha) {
        tmp.rewind();
        tmp.moveTo(x, y - r);
        tmp.quadTo(x, y, x + r, y);
        tmp.quadTo(x, y, x, y + r);
        tmp.quadTo(x, y, x - r, y);
        tmp.quadTo(x, y, x, y - r);
        tmp.close();
        fill.setShader(null);
        fill.setColor(color);
        fill.setAlpha(alpha);
        c.drawPath(tmp, fill);
    }

    /** A soft round light (radius 1), additive look on dark water. */
    void softGlow(Canvas c, int alpha) {
        glow.setShader(orbGlow);
        glow.setAlpha(alpha);
        c.drawCircle(0, 0, 1f, glow);
    }

    // ---------------- coral (a creature on the sand) ----------------

    /**
     * A living coral in unit space: base at (0,0), up is -y, about 1 tall when full grown. Branches sway,
     * polyps at the tips open and close. Deterministic from `seed`, no allocation.
     */
    void coral(Canvas c, float time, int stage, int seed, float grow, int alpha) {
        float h = 0.45f + 0.28f * stage;
        h *= 1f + 0.25f * (float) Math.sin(grow * Math.PI) * grow;
        int depth = 3 + stage;
        stroke.setShader(null);
        coralBranch(c, time, 0f, 0f, -90f, h * 0.42f, depth, seed, 1, alpha);
        // the base rock
        fill.setShader(null);
        fill.setColor(0xFF6E5A4E);
        fill.setAlpha(alpha);
        c.drawOval(-0.22f, -0.05f, 0.22f, 0.06f, fill);
    }

    private static final int[] CORAL_COLORS = {0xFFFF6F7D, 0xFFFFA25C, 0xFFB78CFF};

    private void coralBranch(Canvas c, float time, float x, float y, float ang, float len, int depth, int seed, int path, int alpha) {
        float sway = (float) Math.sin(time * 1.1f + path * 0.7f + seed) * (6f - depth) * 1.6f;
        double a = Math.toRadians(ang + sway);
        float ex = x + (float) Math.cos(a) * len, ey = y + (float) Math.sin(a) * len;
        int col = CORAL_COLORS[Math.abs(seed) % 3];
        stroke.setColor(lerpColor(0xFF8A3A4A, col, Math.min(1f, 1.2f - depth * 0.15f)));
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(0.018f * depth + 0.01f);
        c.drawLine(x, y, ex, ey, stroke);
        if (depth <= 1) {
            // a polyp: opens and closes
            float open = 0.5f + 0.5f * (float) Math.sin(time * 2.2f + path * 1.3f);
            fill.setShader(null);
            fill.setColor(lerpColor(col, 0xFFFFFFFF, 0.45f));
            fill.setAlpha(alpha);
            c.drawCircle(ex, ey, 0.025f + 0.02f * open, fill);
            fill.setColor(0xFFFFF4E0);
            fill.setAlpha((int) (alpha * open));
            for (int k = 0; k < 5; k++) {
                double pa = k * Math.PI * 2 / 5 + time;
                c.drawCircle(ex + (float) Math.cos(pa) * 0.04f * open, ey + (float) Math.sin(pa) * 0.04f * open, 0.008f, fill);
            }
            return;
        }
        float h1 = hash(seed * 31 + path * 7), h2 = hash(seed * 17 + path * 13);
        coralBranch(c, time, ex, ey, ang - 16f - h1 * 22f, len * (0.7f + h2 * 0.15f), depth - 1, seed, path * 2, alpha);
        coralBranch(c, time, ex, ey, ang + 16f + h2 * 22f, len * (0.7f + h1 * 0.15f), depth - 1, seed, path * 2 + 1, alpha);
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        return ((n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff) / (float) 0x7fffffff;
    }

    // ---------------- the whirlpool ----------------

    /** The whirlpool in unit space (radius about 1): spiral arms turning, a dark eye, health pips. */
    void whirl(Canvas c, float time, float spin, float hpFrac, float hit, int alpha) {
        glow.setShader(inkAura);
        glow.setAlpha(alpha * 3 / 4);
        c.drawCircle(0, 0, 1.15f, glow);
        int arms = 5;
        for (int k = 0; k < arms; k++) {
            tmp.rewind();
            for (int i = 0; i <= 24; i++) {
                float r = 0.08f + i / 24f * 0.95f;
                double a = spin + k * Math.PI * 2 / arms + r * 3.2;
                float px = (float) Math.cos(a) * r, py = (float) Math.sin(a) * r * 0.82f;
                if (i == 0) tmp.moveTo(px, py);
                else tmp.lineTo(px, py);
            }
            stroke.setShader(null);
            stroke.setColor(k % 2 == 0 ? 0xFFBFF6FF : 0xFF6FD3E0);
            stroke.setAlpha((int) (alpha * 0.7f));
            stroke.setStrokeWidth(0.07f - k * 0.006f);
            c.drawPath(tmp, stroke);
        }
        // the eye
        fill.setShader(eyeGlow);
        fill.setAlpha(alpha);
        c.save();
        c.scale(0.28f, 0.24f);
        c.drawCircle(0, 0, 1f, fill);
        c.restore();
        fill.setShader(null);
        fill.setColor(0xFF071A2A);
        fill.setAlpha(alpha);
        c.drawOval(-0.12f, -0.1f, 0.12f, 0.1f, fill);
        fill.setColor(0xFFFFC247);
        c.drawOval(-0.035f, -0.07f, 0.035f, 0.07f, fill);
        if (hit > 0f) {
            fill.setColor(0xFFFFFFFF);
            fill.setAlpha((int) (alpha * 0.8f * hit));
            c.drawCircle(0, 0, 0.3f, fill);
        }
        if (hpFrac < 1f && hpFrac > 0f) {
            int pips = 6, on = Math.round(hpFrac * pips);
            for (int i = 0; i < pips; i++) {
                double a = Math.PI * (1.2 + 0.6 * i / (pips - 1.0));
                fill.setColor(i < on ? 0xFF7DF9FF : 0x55FFFFFF);
                fill.setAlpha(i < on ? alpha : alpha / 3);
                c.drawCircle((float) Math.cos(a) * 0.55f, (float) Math.sin(a) * 0.55f, 0.035f, fill);
            }
        }
    }

    // ---------------- the treasure chest ----------------

    private final Shader wood = new LinearGradient(0, -0.5f, 0, 0.3f, 0xFF9A5A2C, 0xFF5A3014, Shader.TileMode.CLAMP);
    private final Shader goldBand = new LinearGradient(0, -0.6f, 0, 0.3f, 0xFFFFE68A, 0xFFB57A00, Shader.TileMode.CLAMP);

    /**
     * The chest in unit space: bottom centre at (0,0), about 1 wide. lid 0 closed .. 1 open (rotates back);
     * fill 0..1 piles gold inside; shine 0..1 sends light up out of it.
     */
    void chest(Canvas c, float lid, float fill01, float shine, float time, int alpha) {
        // shadow
        fill.setShader(null);
        fill.setColor(0xFF000000);
        fill.setAlpha(alpha / 4);
        c.drawOval(-0.6f, -0.05f, 0.6f, 0.08f, fill);
        // body
        fill.setShader(wood);
        fill.setAlpha(alpha);
        c.drawRect(-0.5f, -0.5f, 0.5f, 0f, fill);
        // gold heaped inside, seen when the lid opens
        if (lid > 0.05f && fill01 > 0f) {
            fill.setShader(goldBand);
            fill.setAlpha(alpha);
            float top = -0.5f - 0.18f * fill01;
            c.drawOval(-0.45f, top, 0.45f, -0.38f, fill);
        }
        // bands and lock
        fill.setShader(goldBand);
        c.drawRect(-0.5f, -0.5f, -0.4f, 0f, fill);
        c.drawRect(0.4f, -0.5f, 0.5f, 0f, fill);
        c.drawRect(-0.5f, -0.28f, 0.5f, -0.22f, fill);
        // planks
        stroke.setShader(null);
        stroke.setColor(0xFF3A1E0A);
        stroke.setAlpha(alpha / 2);
        stroke.setStrokeWidth(0.012f);
        c.drawLine(-0.4f, -0.12f, 0.4f, -0.12f, stroke);
        c.drawLine(-0.4f, -0.38f, 0.4f, -0.38f, stroke);
        // light rising out of an open chest
        if (shine > 0f) {
            glow.setShader(orbGlow);
            glow.setAlpha((int) (alpha * shine));
            c.save();
            c.translate(0, -0.55f);
            c.scale(1.4f, 1.1f);
            c.drawCircle(0, 0, 1f, glow);
            c.restore();
        }
        // lid: hinged at the back top edge, rotates up and back
        c.save();
        c.translate(0, -0.5f);
        c.scale(1f, (float) Math.cos(lid * Math.PI * 0.62));
        fill.setShader(wood);
        fill.setAlpha(alpha);
        tmp.rewind();
        tmp.moveTo(-0.52f, 0f);
        tmp.cubicTo(-0.52f, -0.32f, 0.52f, -0.32f, 0.52f, 0f);
        tmp.close();
        c.drawPath(tmp, fill);
        fill.setShader(goldBand);
        c.drawRect(-0.52f, -0.04f, 0.52f, 0.02f, fill);
        c.drawRect(-0.06f, -0.24f, 0.06f, 0.02f, fill);
        c.restore();
        // lock plate, glinting
        fill.setShader(goldBand);
        fill.setAlpha(alpha);
        c.drawRect(-0.07f, -0.5f, 0.07f, -0.36f, fill);
        float g = (float) Math.max(0.0, Math.sin(time * 1.7f) - 0.85f) / 0.15f;
        if (g > 0f) star(c, 0.04f, -0.46f, 0.14f * g, 0xFFFFFFFF, (int) (alpha * g));
    }

    // ---------------- more fish and the helpers (original Falquarium designs) ----------------

    private final Shader spBody = new LinearGradient(0, -0.16f, 0, 0.16f,
            new int[]{0xFF173F4F, 0xFF2F8C8C, 0xFFD8F0D0}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    private final Shader spFin = new LinearGradient(-0.5f, 0, -0.9f, 0, 0xFF2F8C8C, 0x66FFD24A, Shader.TileMode.CLAMP);
    private final Shader shBody = new LinearGradient(0, -0.45f, 0, 0.45f,
            new int[]{0xFFFFB0C8, 0xFFF07AA8, 0xFFB04A90}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    private final Shader puBody = new RadialGradient(-0.1f, -0.12f, 0.45f, new int[]{0xFFFFF4B0, 0xFFF4D04A, 0xFFC89A20},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader ocBody = new RadialGradient(0.05f, -0.2f, 0.5f, new int[]{0xFFFFC0D0, 0xFFF06A8C, 0xFFB03A6A},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader tuShell = new RadialGradient(-0.05f, -0.2f, 0.5f, new int[]{0xFFB8E07A, 0xFF6FA845, 0xFF3E6E2A},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader clShell = new LinearGradient(0, -0.3f, 0, 0.2f, new int[]{0xFFF4E8FF, 0xFFC9B0F0, 0xFF8E74C8},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);

    /** The spine fish (predator): long and slim, steel teal, a row of yellow spikes along the back, an underbite. */
    void spineFish(Canvas c, float phase, float speed, float hunger, float gulp, float blink, float lookX, float lookY, int alpha) {
        float amp = 0.04f + Math.min(0.06f, speed * 0.00025f);
        spine(phase, amp, 0.95f, 0.15f, 0.55f);
        tailFan(phase, 1.15f, true);
        fill.setShader(spFin);
        fill.setAlpha(alpha);
        c.drawPath(tail, fill);
        // spikes along the back
        fin.rewind();
        for (int k = 0; k < 5; k++) {
            int i = 2 + k * 2;
            float h = 0.09f + 0.03f * (float) Math.sin(phase * 1.2f + k);
            fin.moveTo(sx[i] + 0.03f, sy[i] - wd[i] + 0.01f);
            fin.lineTo(sx[i] - 0.03f, sy[i] - wd[i] - h);
            fin.lineTo(sx[i] - 0.06f, sy[i] - wd[i] + 0.01f);
            fin.close();
        }
        fill.setShader(null);
        fill.setColor(0xFFFFD24A);
        fill.setAlpha(alpha);
        c.drawPath(fin, fill);
        fill.setShader(spBody);
        fill.setAlpha(alpha);
        c.save();
        c.scale(1f, 1f + gulp * 0.12f);
        c.drawPath(body, fill);
        c.save();
        c.clipPath(body);
        // a pale stripe along the side
        stroke.setShader(null);
        stroke.setColor(0xFFBFF0E0);
        stroke.setAlpha(alpha * 150 / 255);
        stroke.setStrokeWidth(0.02f);
        tmp.rewind();
        tmp.moveTo(sx[1], sy[1]);
        for (int i = 2; i <= SEG; i++) tmp.lineTo(sx[i], sy[i] + wd[i] * 0.1f);
        c.drawPath(tmp, stroke);
        fill.setShader(sheen);
        fill.setAlpha(alpha);
        c.drawOval(-0.34f, -0.15f, 0.4f, -0.02f, fill);
        c.restore();
        hungerTint(c, hunger, alpha);
        c.restore();
        pectoral(c, phase, sx[3], sy[3] + wd[3] * 0.3f, 0xFF7FD0C0, alpha);
        eye(c, sx[1] - 0.03f, sy[1] - wd[1] * 0.35f, 0.05f, blink, lookX, lookY, alpha, 0xFF7A1010);
        // jaw with two small teeth
        float mo = gulp * 0.05f;
        stroke.setColor(0xFF0E2A30);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(0.016f);
        c.drawLine(sx[0] + 0.01f, sy[0] + 0.03f + mo, sx[0] - 0.12f, sy[0] + 0.035f, stroke);
        fill.setShader(null);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha(alpha);
        tmp.rewind();
        tmp.moveTo(sx[0] - 0.02f, sy[0] + 0.03f + mo);
        tmp.lineTo(sx[0] - 0.035f, sy[0] + 0.0f + mo);
        tmp.lineTo(sx[0] - 0.05f, sy[0] + 0.03f + mo);
        tmp.close();
        c.drawPath(tmp, fill);
    }

    /**
     * The seahorse (breeder): upright, its snout to +x, a curled tail. Drawn as a chain of discs along
     * its curve, so it bends softly; `phase` sways it and flutters the back fin.
     */
    void seahorse(Canvas c, float phase, float hunger, float gulp, float blink, float lookX, float lookY, int alpha) {
        float sway = 0.04f * (float) Math.sin(phase * 0.5f);
        // the back fin flutters behind
        fin.rewind();
        float fx0 = -0.12f + sway, fy0 = -0.02f;
        fin.moveTo(fx0, fy0 - 0.12f);
        fin.quadTo(fx0 - 0.17f - 0.04f * (float) Math.sin(phase * 3f), fy0, fx0, fy0 + 0.12f);
        fin.close();
        fill.setShader(null);
        fill.setColor(0xFFFFD0E0);
        fill.setAlpha(alpha * 200 / 255);
        c.drawPath(fin, fill);
        fill.setShader(shBody);
        fill.setAlpha(alpha);
        // body: neck to belly to the curled tail
        int n = 22;
        for (int i = 0; i <= n; i++) {
            float u = i / (float) n;
            float x, y, r;
            if (u < 0.6f) {
                float v = u / 0.6f;
                x = 0.02f - 0.12f * (float) Math.sin(v * Math.PI) + sway * (1f - v);
                y = -0.28f + v * 0.58f;
                r = 0.1f + 0.06f * (float) Math.sin(v * Math.PI * 0.9f);
            } else {
                float v = (u - 0.6f) / 0.4f;   // the curl, inward toward the belly
                float ang = (float) (Math.PI * 0.5f + v * Math.PI * 1.5f);
                float rad = 0.12f * (1f - 0.55f * v);
                x = 0.06f + rad * (float) Math.cos(ang) * -1f;
                y = 0.3f + rad * (float) Math.sin(ang) - 0.12f + 0.12f * (1f - v);
                r = 0.06f * (1f - 0.65f * v) + 0.012f;
            }
            c.drawCircle(x, y, r, fill);
        }
        // head and snout
        c.drawCircle(0.06f + sway, -0.36f, 0.11f, fill);
        tmp.rewind();
        tmp.moveTo(0.1f + sway, -0.4f);
        tmp.lineTo(0.3f + sway, -0.36f - gulp * 0.01f);
        tmp.lineTo(0.3f + sway, -0.3f + gulp * 0.02f);
        tmp.lineTo(0.1f + sway, -0.3f);
        tmp.close();
        c.drawPath(tmp, fill);
        // the crown
        fill.setShader(null);
        fill.setColor(0xFFFFD24A);
        fill.setAlpha(alpha);
        for (int k = 0; k < 3; k++) c.drawCircle(0.0f + sway + k * 0.05f, -0.47f + (k == 1 ? -0.02f : 0f), 0.025f, fill);
        // belly rings
        stroke.setShader(null);
        stroke.setColor(0xFFFFE4EE);
        stroke.setAlpha(alpha * 140 / 255);
        stroke.setStrokeWidth(0.014f);
        for (int k = 0; k < 4; k++) {
            float y = -0.12f + k * 0.1f;
            float x = 0.02f - 0.12f * (float) Math.sin((y + 0.28f) / 0.58f * Math.PI);
            c.drawLine(x + 0.04f, y, x + 0.13f, y + 0.02f, stroke);
        }
        if (hunger > 0f) {   // grey / sick tint over the body discs
            fill.setColor(hunger <= 0.4f ? 0xFF5E7268 : lerpColor(0xFF5E7268, 0xFF8FA86A, Math.min(1f, (hunger - 0.4f) / 0.6f)));
            fill.setAlpha((int) (alpha * 0.55f * Math.min(1f, hunger)));
            c.drawCircle(0.0f, -0.05f, 0.17f, fill);
            c.drawCircle(0.06f + sway, -0.36f, 0.11f, fill);
        }
        eye(c, 0.1f + sway, -0.38f, 0.045f, blink, lookX, lookY, alpha, 0xFF3A1030);
    }

    /** The puffer (helper): a round yellow body; puff 0..1 swells it and raises its spines. */
    void puffer(Canvas c, float phase, float puff, float blink, int alpha) {
        float r = 0.3f * (1f + 0.35f * puff);
        // tail and fins
        fill.setShader(null);
        fill.setColor(0xFFE8B830);
        fill.setAlpha(alpha);
        tmp.rewind();
        float tw = 0.06f * (float) Math.sin(phase * 2f);
        tmp.moveTo(-r * 0.85f, 0);
        tmp.lineTo(-r - 0.16f, -0.1f + tw);
        tmp.lineTo(-r - 0.13f, 0.1f + tw);
        tmp.close();
        c.drawPath(tmp, fill);
        if (puff > 0.05f) {   // spines out
            stroke.setShader(null);
            stroke.setColor(0xFFB08010);
            stroke.setAlpha((int) (alpha * Math.min(1f, puff * 2f)));
            stroke.setStrokeWidth(0.02f);
            for (int k = 0; k < 14; k++) {
                double ang = k * Math.PI * 2 / 14;
                float cx = (float) Math.cos(ang), cy = (float) Math.sin(ang);
                c.drawLine(cx * r * 0.95f, cy * r * 0.95f, cx * (r + 0.08f * puff), cy * (r + 0.08f * puff), stroke);
            }
        }
        fill.setShader(puBody);
        fill.setAlpha(alpha);
        c.save();
        c.scale(r / 0.3f, r / 0.3f);
        c.drawOval(-0.3f, -0.27f, 0.3f, 0.27f, fill);
        // a pale belly and brown spots
        fill.setShader(null);
        fill.setColor(0xFFFFF8D8);
        fill.setAlpha(alpha * 200 / 255);
        c.drawOval(-0.18f, 0.04f, 0.22f, 0.25f, fill);
        fill.setColor(0xFF9A6A20);
        fill.setAlpha(alpha * 170 / 255);
        c.drawCircle(-0.12f, -0.12f, 0.03f, fill);
        c.drawCircle(-0.02f, -0.18f, 0.025f, fill);
        c.drawCircle(-0.2f, -0.02f, 0.022f, fill);
        c.restore();
        pectoral(c, phase * 2f, -0.02f, 0.03f, 0xFFFFE070, alpha);
        eye(c, r * 0.45f, -r * 0.3f, 0.075f, blink, 0.6f, 0f, alpha, 0xFF20180A);
        // a little round mouth
        stroke.setShader(null);
        stroke.setColor(0xFF8A5010);
        stroke.setAlpha(alpha);
        stroke.setStrokeWidth(0.018f);
        stroke.setStyle(Paint.Style.STROKE);
        c.drawCircle(r * 0.97f, r * 0.12f, 0.025f + 0.015f * puff, stroke);
    }

    /** The octopus (helper): a pink dome with six curling arms; fight 0..1 reaches the arms out. */
    void octopus(Canvas c, float time, float fight, float blink, int alpha) {
        stroke.setShader(null);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int k = 0; k < 6; k++) {
            float base = -0.2f + k * 0.08f;
            tmp.rewind();
            tmp.moveTo(base, 0.05f);
            float px = base, py = 0.05f;
            for (int j = 1; j <= 6; j++) {
                float u = j / 6f;
                float wave = (float) Math.sin(time * 3f + k * 1.1f + u * 4f) * 0.06f * u;
                px = base + (base * 0.8f) * u * (1f + fight) + wave;
                py = 0.05f + u * (0.32f + 0.1f * fight) - u * u * 0.08f * (float) Math.sin(time * 2f + k);
                tmp.lineTo(px, py);
            }
            stroke.setColor(0xFFE0507A);
            stroke.setAlpha(alpha);
            stroke.setStrokeWidth(0.06f);
            c.drawPath(tmp, stroke);
            fill.setShader(null);
            fill.setColor(0xFFFFC8D8);
            fill.setAlpha(alpha);
            c.drawCircle(px, py, 0.022f, fill);
        }
        fill.setShader(ocBody);
        fill.setAlpha(alpha);
        float breathe = 1f + 0.04f * (float) Math.sin(time * 2.4f);
        c.drawOval(-0.26f * breathe, -0.36f * breathe, 0.26f * breathe, 0.12f, fill);
        fill.setShader(null);
        fill.setColor(0xFFFFE0EA);
        fill.setAlpha(alpha * 160 / 255);
        c.drawCircle(-0.1f, -0.22f, 0.035f, fill);
        c.drawCircle(0.12f, -0.26f, 0.025f, fill);
        c.drawCircle(0.02f, -0.3f, 0.02f, fill);
        eye(c, -0.08f, -0.05f, 0.06f, blink, 0f, 0.2f, alpha, 0xFF2A0A1A);
        eye(c, 0.08f, -0.05f, 0.06f, blink, 0f, 0.2f, alpha, 0xFF2A0A1A);
        if (fight > 0.3f) {   // brave brows
            stroke.setColor(0xFF7A1A3A);
            stroke.setAlpha(alpha);
            stroke.setStrokeWidth(0.02f);
            c.drawLine(-0.14f, -0.15f, -0.03f, -0.11f, stroke);
            c.drawLine(0.14f, -0.15f, 0.03f, -0.11f, stroke);
        }
    }

    /** The turtle (healer): side view, a domed green shell with plates, head to +x, flippers paddling. */
    void turtle(Canvas c, float phase, float blink, int alpha) {
        float pad = (float) Math.sin(phase * 2f);
        fill.setShader(null);
        fill.setColor(0xFFB8CC78);
        fill.setAlpha(alpha);
        // flippers
        c.save();
        c.translate(0.12f, 0.08f);
        c.rotate(20f + 30f * pad);
        c.drawOval(-0.04f, -0.03f, 0.2f, 0.05f, fill);
        c.restore();
        c.save();
        c.translate(-0.18f, 0.1f);
        c.rotate(30f - 25f * pad);
        c.drawOval(-0.12f, -0.025f, 0.04f, 0.04f, fill);
        c.restore();
        // head
        c.drawOval(0.24f, -0.1f, 0.42f, 0.05f, fill);
        // shell and belly
        fill.setColor(0xFFE8E0A8);
        fill.setAlpha(alpha);
        c.drawOval(-0.3f, -0.02f, 0.3f, 0.1f, fill);
        fill.setShader(tuShell);
        fill.setAlpha(alpha);
        tmp.rewind();
        tmp.moveTo(-0.32f, 0.04f);
        tmp.cubicTo(-0.3f, -0.34f, 0.3f, -0.34f, 0.32f, 0.04f);
        tmp.close();
        c.drawPath(tmp, fill);
        c.save();
        c.clipPath(tmp);
        stroke.setShader(null);
        stroke.setColor(0xFF2E5520);
        stroke.setAlpha(alpha * 170 / 255);
        stroke.setStrokeWidth(0.016f);
        stroke.setStyle(Paint.Style.STROKE);
        c.drawOval(-0.1f, -0.22f, 0.1f, -0.05f, stroke);
        c.drawLine(-0.1f, -0.13f, -0.3f, -0.1f, stroke);
        c.drawLine(0.1f, -0.13f, 0.3f, -0.1f, stroke);
        c.drawLine(-0.06f, -0.05f, -0.1f, 0.04f, stroke);
        c.drawLine(0.06f, -0.05f, 0.1f, 0.04f, stroke);
        c.restore();
        eye(c, 0.36f, -0.05f, 0.035f, blink, 0.5f, 0f, alpha, 0xFF102010);
        // a small red cross on the shell: the healer
        fill.setShader(null);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha(alpha);
        c.drawCircle(0f, -0.135f, 0.06f, fill);
        fill.setColor(0xFFE04848);
        fill.setAlpha(alpha);
        c.drawRect(-0.012f, -0.175f, 0.012f, -0.095f, fill);
        c.drawRect(-0.04f, -0.147f, 0.04f, -0.123f, fill);
    }

    /** The clam (banker): a ridged lilac shell on the sand; open 0..1 shows the pearl inside. */
    void clam(Canvas c, float open, float time, int alpha) {
        // bottom shell
        fill.setShader(clShell);
        fill.setAlpha(alpha);
        tmp.rewind();
        tmp.moveTo(-0.4f, 0f);
        tmp.cubicTo(-0.36f, 0.22f, 0.36f, 0.22f, 0.4f, 0f);
        tmp.close();
        c.drawPath(tmp, fill);
        // inside and the pearl
        float lift = 0.06f + open * 0.2f;
        fill.setShader(null);
        fill.setColor(0xFF5A2E6A);
        fill.setAlpha(alpha);
        c.drawOval(-0.34f, -lift * 0.9f, 0.34f, 0.05f, fill);
        fill.setShader(coinFace[3]);
        fill.setAlpha(alpha);
        c.save();
        c.translate(0f, -0.02f);
        c.scale(0.09f, 0.09f);
        c.drawCircle(0, 0, 1f, fill);
        c.restore();
        float g = 0.5f + 0.5f * (float) Math.sin(time * 3f);
        star(c, 0.03f, -0.05f, 0.04f * g, 0xFFFFFFFF, (int) (alpha * g));
        // top shell, hinged at the back (-x)
        c.save();
        c.rotate(-open * 25f - 4f, -0.4f, 0f);
        fill.setShader(clShell);
        fill.setAlpha(alpha);
        tmp.rewind();
        tmp.moveTo(-0.4f, 0f);
        tmp.cubicTo(-0.36f, -0.3f, 0.36f, -0.3f, 0.4f, 0f);
        tmp.close();
        c.drawPath(tmp, fill);
        stroke.setShader(null);
        stroke.setColor(0xFF8E74C8);
        stroke.setAlpha(alpha * 160 / 255);
        stroke.setStrokeWidth(0.014f);
        stroke.setStyle(Paint.Style.STROKE);
        for (int k = -3; k <= 3; k++) c.drawLine(0f, 0.0f, k * 0.11f, -0.2f + Math.abs(k) * 0.04f, stroke);
        c.restore();
    }

    static int lerpColor(int a, int b, float t) {
        return Color.argb(
                (int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t),
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
}
