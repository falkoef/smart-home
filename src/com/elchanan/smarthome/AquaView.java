package com.elchanan.smarthome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;

import java.util.Random;

/**
 * Falquarium on screen: procedural motion graphics on a Canvas, driven by Choreographer while visible.
 * Layers back to front: water and far rocks (bitmap, parallax), light rays, sand, caustics, kelp, food, coins,
 * creatures, particles, surface, vignette; then the HUD (counter, shop, banners) and the title card.
 * The game itself is AquaSim; this view only draws it, turns its events into particles and sound, and forwards taps.
 * Tests drive it with freeze() + advance(dt) so a video runs the real code.
 */
final class AquaView extends View implements Choreographer.FrameCallback {
    interface Host {
        void sfx(int kind);
        boolean dark();
    }

    private final Host host;
    private final AquaArt art = new AquaArt();
    private final float dp;
    private AquaSim sim;
    private boolean title = true;         // the title card with the two modes; an attract tank swims behind it
    private float titleT, titleOutT = -1f;
    private float t;                      // view time, seconds
    private boolean running, frozen;
    private long lastNs;

    // layout
    private int w, h, tankH, barH;
    private float s;                      // px per world unit
    private float look = 1f;              // creatures drawn bigger than the world scale on a wide, short tank
    private float pad;
    private Bitmap far, mid, sand;
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ray = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caustic = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Matrix mx = new Matrix();
    private final RectF r = new RectF();
    private Shader vignette, rayShader, barShader, alarmShader, surfaceShader, logoShader;
    private BitmapShader causticShader;
    private static Bitmap causticTile;

    // feel
    private float shake, flash, alarmT = -1f, buyT = -1f, darkK;
    private float shown;                  // the counter as shown, rolling toward the real money
    private float bump;                   // counter pulse when a coin lands in it
    private final float[] press = new float[3];
    private final RectF[] shop = {new RectF(), new RectF(), new RectF()};
    private final RectF counter = new RectF(), btnCalm = new RectF(), btnHard = new RectF();
    private float[] kelpX;
    private float[] kelpH;
    private final Random fx = new Random(7);

    // particles (struct of arrays, fixed pool)
    private static final int NP = 420;
    private static final int BUBBLE = 0, SPARK = 1, CRUMB = 2, INK = 3, RING = 4, GLOW = 5, DROPLET = 6;
    private final int[] pk = new int[NP], pc = new int[NP];
    private final float[] px = new float[NP], py = new float[NP], pvx = new float[NP], pvy = new float[NP],
            pl = new float[NP], pm = new float[NP], ps = new float[NP], pr = new float[NP];
    private int pn;
    // floating "+35"
    private static final int NT = 16;
    private final float[] tx = new float[NT], ty = new float[NT], tl = new float[NT];
    private final int[] tv = new int[NT];
    // coins flying to the counter
    private static final int NF = 24;
    private final float[] fx0 = new float[NF], fy0 = new float[NF], fl = new float[NF];
    private final int[] fk = new int[NF];
    private final boolean[] fon = new boolean[NF];
    private float bubbleT;

    AquaView(Context c, Host host) {
        super(c);
        this.host = host;
        dp = c.getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        ray.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
        caustic.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
        setContentDescription("Falquarium: נגיעה במים מפילה מזון, נגיעה במטבע אוספת אותו");
    }

    AquaSim sim() { return title ? null : sim; }

    /** Resumes a game kept by the activity (it outlives this view: the page is rebuilt every minute). */
    void setSim(AquaSim game) {
        if (game == null) return;
        sim = game;
        title = false;
        shown = game.money;
    }

    /** Tests: stop the frame loop; time moves only through advance(). */
    void freeze() {
        frozen = true;
        stopLoop();
    }

    /** Pause (screen off, alert, leaving the page): the loop stops, nothing is lost. */
    void pause() {
        stopLoop();
    }

    void resume() {
        if (!frozen && isAttachedToWindow() && getVisibility() == VISIBLE && !running) {
            running = true;
            lastNs = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    private void stopLoop() {
        if (running) Choreographer.getInstance().removeFrameCallback(this);
        running = false;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        resume();
    }

    @Override protected void onDetachedFromWindow() {
        stopLoop();
        super.onDetachedFromWindow();
    }

    @Override public void doFrame(long ns) {
        if (!running) return;
        float dt = lastNs == 0 ? 1f / 60f : Math.min(0.05f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        advance(dt);
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    // ---------------- layout and static layers ----------------

    @Override protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        w = nw;
        h = nh;
        if (w <= 0 || h <= 0) return;
        barH = (int) Math.max(64 * dp, Math.min(96 * dp, h * 0.15f));
        tankH = h - barH;
        s = tankH / AquaSim.H;
        look = Math.max(1f, Math.min(2.6f, (w / 1100f) / s));
        pad = 24 * dp;
        float worldW = w / s;
        if (sim == null || title) sim = attract(worldW);
        buildLayers();
        kelpX = new float[]{0.06f, 0.11f, 0.3f, 0.52f, 0.71f, 0.88f, 0.94f};
        kelpH = new float[]{0.42f, 0.3f, 0.22f, 0.34f, 0.26f, 0.48f, 0.33f};
        vignette = new RadialGradient(w / 2f, tankH * 0.45f, Math.max(w, tankH) * 0.75f,
                new int[]{0x00000000, 0x00000000, 0x88061420}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        rayShader = new LinearGradient(0, 0, 0, tankH * 0.9f, 0x55FFF1C8, 0x00FFF1C8, Shader.TileMode.CLAMP);
        barShader = new LinearGradient(0, tankH, 0, h, 0xF0123548, 0xF00A2230, Shader.TileMode.CLAMP);
        alarmShader = new RadialGradient(w / 2f, tankH / 2f, Math.max(w, tankH) * 0.7f,
                new int[]{0x00FF2040, 0x00FF2040, 0xAAFF2040}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        surfaceShader = new LinearGradient(0, 0, 0, tankH * 0.07f, 0x66E8FFFF, 0x00E8FFFF, Shader.TileMode.CLAMP);
        logoShader = new LinearGradient(0, tankH * 0.25f, 0, tankH * 0.42f, new int[]{0xFFFFF3B0, 0xFFFFC23D, 0xFFFF7A4A},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        layoutHud();
        if (causticTile == null) causticTile = makeCaustics(160);
        causticShader = new BitmapShader(causticTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        caustic.setShader(causticShader);
    }

    /** Where the mode buttons and the shop buttons are (taps can come before the first draw). */
    private void layoutHud() {
        float size = Math.min(w / 7.5f, tankH * 0.17f);
        float cy = tankH * 0.36f;
        float bw = Math.min(250 * dp, w * 0.4f), bh = Math.min(78 * dp, tankH * 0.16f), gap = 18 * dp;
        float by = Math.min(h - bh - 16 * dp, cy + size * 0.8f);
        float rightL = w / 2f + gap / 2f;
        btnCalm.set(rightL, by, rightL + bw, by + bh);           // RTL: calm on the right
        btnHard.set(w / 2f - gap / 2f - bw, by, w / 2f - gap / 2f, by + bh);
        float sg = 10 * dp, sw = Math.min(260 * dp, (w - sg * 4) / 3f);
        float x0 = (w + sw * 3 + sg * 2) / 2f;   // RTL: the first item on the right
        for (int i = 0; i < 3; i++) {
            float right = x0 - i * (sw + sg);
            shop[i].set(right - sw, tankH + 8 * dp, right, h - 8 * dp);
        }
    }

    private AquaSim attract(float worldW) {
        AquaSim a = new AquaSim(worldW, 11);
        a.look = look;
        a.addFish(AquaSim.ZARZIR, worldW * 0.35f, 450f);
        a.addFish(AquaSim.ZARZIR, worldW * 0.62f, 550f);
        a.money = 0;
        AquaSim.Fish b = a.addFish(AquaSim.ZARZIR, worldW * 0.2f, 300f);
        b.stage = 2;
        a.addFish(AquaSim.LANTERN, worldW * 0.75f, 600f);
        a.fish.get(0).stage = 1;
        return a;
    }

    /** Starts a game in the chosen mode (also used by the video test). */
    void startGame(boolean challenge) {
        AquaSim g = new AquaSim(w / s, 42);
        g.challenge = challenge;
        g.look = look;
        g.addFish(AquaSim.ZARZIR, g.width * 0.35f, AquaSim.H * 0.45f);
        g.addFish(AquaSim.ZARZIR, g.width * 0.62f, AquaSim.H * 0.55f);
        sim = g;
        shown = g.money;
        titleOutT = 0f;
        host.sfx(AquaSfx.START);
        for (int i = 0; i < 40; i++) spawn(BUBBLE, fx.nextFloat() * w, tankH * (0.6f + fx.nextFloat() * 0.4f), 0, -60 * dp - fx.nextFloat() * 80 * dp, 2.5f, (3 + fx.nextFloat() * 6) * dp, 0);
    }

    boolean onTitle() { return title; }

    private void buildLayers() {
        int bw = w + (int) (2 * pad);
        Random rnd = new Random(3);
        far = Bitmap.createBitmap(bw, tankH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(far);
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new LinearGradient(0, 0, 0, tankH, new int[]{0xFF6FD3CF, 0xFF2A93A8, 0xFF125C78, 0xFF0A3550},
                new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, tankH, g);
        // warm light from the upper left (the app's warm-glass mood)
        g.setShader(new RadialGradient(bw * 0.22f, -tankH * 0.1f, tankH * 0.9f, 0x66FFD7A0, 0x00FFD7A0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, tankH, g);
        // far ridge and arches
        g.setShader(null);
        g.setColor(0x5530647A);
        Path rp = new Path();
        rp.moveTo(0, tankH);
        for (int x = 0; x <= bw; x += 8) {
            float y = tankH * (0.62f + 0.06f * (float) Math.sin(x * 0.006f) + 0.04f * (float) Math.sin(x * 0.017f + 1));
            rp.lineTo(x, y);
        }
        rp.lineTo(bw, tankH);
        rp.close();
        c.drawPath(rp, g);
        g.setColor(0x4422546A);
        for (int i = 0; i < 3; i++) {
            float cx = bw * (0.18f + 0.33f * i) + rnd.nextFloat() * 40 * dp, base = tankH * 0.8f, hh = tankH * (0.22f + 0.1f * rnd.nextFloat());
            Path a = new Path();
            a.moveTo(cx - hh * 0.6f, base);
            a.cubicTo(cx - hh * 0.6f, base - hh * 1.2f, cx + hh * 0.6f, base - hh * 1.2f, cx + hh * 0.6f, base);
            a.lineTo(cx + hh * 0.38f, base);
            a.cubicTo(cx + hh * 0.38f, base - hh * 0.7f, cx - hh * 0.38f, base - hh * 0.7f, cx - hh * 0.38f, base);
            a.close();
            c.drawPath(a, g);
        }
        // tiny drifting specks are drawn live; here, a haze toward the bottom
        g.setShader(new LinearGradient(0, tankH * 0.5f, 0, tankH, 0x00082A3A, 0x66082A3A, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, tankH, g);

        mid = Bitmap.createBitmap(bw, tankH, Bitmap.Config.ARGB_8888);
        c = new Canvas(mid);
        g.setShader(null);
        // rock clusters with a lit top edge
        for (int i = 0; i < 5; i++) {
            float cx = bw * (0.05f + 0.23f * i) + rnd.nextFloat() * 30 * dp, base = tankH * 0.9f;
            float rw = tankH * (0.12f + 0.08f * rnd.nextFloat()), rh = rw * (0.6f + 0.5f * rnd.nextFloat());
            Path k = new Path();
            k.moveTo(cx - rw, base);
            k.cubicTo(cx - rw * 0.9f, base - rh * 0.8f, cx - rw * 0.2f, base - rh * 1.1f, cx + rw * 0.2f, base - rh);
            k.cubicTo(cx + rw * 0.8f, base - rh * 0.9f, cx + rw, base - rh * 0.3f, cx + rw * 1.05f, base);
            k.close();
            g.setShader(new LinearGradient(0, base - rh, 0, base, 0xFF2D5C6B, 0xFF102C3A, Shader.TileMode.CLAMP));
            c.drawPath(k, g);
            g.setShader(null);
            g.setStyle(Paint.Style.STROKE);
            g.setStrokeWidth(2 * dp);
            g.setColor(0x5590E0E0);
            c.drawPath(k, g);
            g.setStyle(Paint.Style.FILL);
            // a coral fan on some rocks
            if (i % 2 == 0) coral(c, g, rnd, cx + rw * 0.1f, base - rh * 0.95f, rw * 0.9f, i == 0 ? 0xFFFF8A7A : 0xFFFFB35C);
        }
        sand = Bitmap.createBitmap(bw, tankH, Bitmap.Config.ARGB_8888);
        c = new Canvas(sand);
        float top = AquaSim.H * 0.86f * s;
        Path sp = new Path();
        sp.moveTo(0, tankH);
        for (int x = 0; x <= bw; x += 6) sp.lineTo(x, top - 6 * dp + 7 * dp * (float) Math.sin(x * 0.012f) + 4 * dp * (float) Math.sin(x * 0.031f));
        sp.lineTo(bw, tankH);
        sp.close();
        g.setShader(new LinearGradient(0, top - 12 * dp, 0, tankH, new int[]{0xFFF2D6A2, 0xFFD3AE76, 0xFF9C7446},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(sp, g);
        g.setShader(null);
        for (int i = 0; i < 260; i++) {   // pebbles and grains
            float x = rnd.nextFloat() * bw, y = top + rnd.nextFloat() * (tankH - top);
            g.setColor(rnd.nextInt(3) == 0 ? 0x55FFFFFF : 0x33603A10);
            c.drawCircle(x, y, (0.6f + rnd.nextFloat() * 1.8f) * dp, g);
        }
        for (int i = 0; i < 9; i++) {
            float x = rnd.nextFloat() * bw, y = top + (0.3f + 0.6f * rnd.nextFloat()) * (tankH - top);
            float rr = (4 + rnd.nextFloat() * 7) * dp;
            g.setShader(new RadialGradient(x - rr * 0.3f, y - rr * 0.4f, rr * 1.4f, 0xFFB7C2C4, 0xFF5D6A70, Shader.TileMode.CLAMP));
            c.drawOval(x - rr, y - rr * 0.6f, x + rr, y + rr * 0.6f, g);
            g.setShader(null);
        }
        // shells (little spirals)
        g.setStyle(Paint.Style.STROKE);
        g.setStrokeWidth(1.6f * dp);
        for (int i = 0; i < 4; i++) {
            float x = rnd.nextFloat() * bw, y = top + (0.4f + 0.4f * rnd.nextFloat()) * (tankH - top);
            g.setColor(0xCCFFE6E0);
            Path sh = new Path();
            for (int k = 0; k <= 30; k++) {
                double a = k * 0.45, rr = (1 + k * 0.28) * dp;
                if (k == 0) sh.moveTo(x, y);
                else sh.lineTo(x + (float) (Math.cos(a) * rr), y + (float) (Math.sin(a) * rr * 0.7));
            }
            c.drawPath(sh, g);
        }
        g.setStyle(Paint.Style.FILL);
    }

    /** A branching coral, recursive, seeded: the same coral every time. */
    private void coral(Canvas c, Paint g, Random rnd, float x, float y, float len, int color) {
        g.setStyle(Paint.Style.STROKE);
        g.setStrokeCap(Paint.Cap.ROUND);
        branch(c, g, rnd, x, y, -90f, len * 0.42f, 5, color);
        g.setStyle(Paint.Style.FILL);
    }

    private void branch(Canvas c, Paint g, Random rnd, float x, float y, float ang, float len, int depth, int color) {
        if (depth == 0 || len < 2 * dp) {
            g.setStyle(Paint.Style.FILL);
            g.setColor(AquaArt.lerpColor(color, 0xFFFFFFFF, 0.35f));
            c.drawCircle(x, y, 2.2f * dp, g);
            g.setStyle(Paint.Style.STROKE);
            return;
        }
        double a = Math.toRadians(ang);
        float ex = x + (float) Math.cos(a) * len, ey = y + (float) Math.sin(a) * len;
        g.setColor(AquaArt.lerpColor(0xFF7A3346, color, 1f - depth / 6f));
        g.setStrokeWidth(depth * 1.4f * dp);
        c.drawLine(x, y, ex, ey, g);
        int kids = 2;
        for (int k = 0; k < kids; k++) {
            float da = (k == 0 ? -1 : 1) * (14f + rnd.nextFloat() * 22f);
            branch(c, g, rnd, ex, ey, ang + da, len * (0.68f + rnd.nextFloat() * 0.18f), depth - 1, color);
        }
    }

    /** Caustic light: the edges of a tiling Voronoi pattern, white on transparent. */
    private static Bitmap makeCaustics(int n) {
        Random rnd = new Random(5);
        int k = 14;
        float[] cx = new float[k], cy = new float[k];
        for (int i = 0; i < k; i++) {
            cx[i] = rnd.nextFloat() * n;
            cy[i] = rnd.nextFloat() * n;
        }
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float d1 = Float.MAX_VALUE, d2 = Float.MAX_VALUE;
                for (int i = 0; i < k; i++) {
                    for (int oy = -1; oy <= 1; oy++) {
                        for (int ox = -1; ox <= 1; ox++) {
                            float dx = x - (cx[i] + ox * n), dy = y - (cy[i] + oy * n);
                            float d = dx * dx + dy * dy;
                            if (d < d1) {
                                d2 = d1;
                                d1 = d;
                            } else if (d < d2) d2 = d;
                        }
                    }
                }
                float e = (float) (Math.sqrt(d2) - Math.sqrt(d1));
                float v = Math.max(0f, 1f - e / 5f);
                v = v * v;
                px[y * n + x] = ((int) (v * 200) << 24) | 0xFFFFFF;
            }
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }

    // ---------------- time ----------------

    void advance(float dt) {
        invalidate();
        t += dt;
        if (w == 0) return;
        if (title) titleT += dt;
        if (titleOutT >= 0f) {
            titleOutT += dt;
            if (titleOutT > 0.7f) {
                titleOutT = -1f;
                title = false;
            }
        }
        boolean dk = host.dark();
        darkK += ((dk ? 1f : 0f) - darkK) * Math.min(1f, dt * 0.8f);
        sim.dark = dk;
        sim.step(dt);
        drainEvents();
        shake = Math.max(0f, shake - dt * 3f);
        flash = Math.max(0f, flash - dt * 3f);
        bump = Math.max(0f, bump - dt * 3.5f);
        if (alarmT >= 0f) {
            alarmT += dt;
            if (alarmT > 3.2f) alarmT = -1f;
        }
        if (buyT >= 0f) {
            buyT += dt;
            if (buyT > 1f) buyT = -1f;
        }
        for (int i = 0; i < 3; i++) press[i] = Math.max(0f, press[i] - dt * 4f);
        if (!title) shown += (sim.money - shown) * Math.min(1f, dt * 7f);
        // ambient bubbles from the sand and the kelp roots
        bubbleT -= dt;
        if (bubbleT <= 0f) {
            bubbleT = 0.18f + fx.nextFloat() * 0.3f;
            float bx = kelpX[fx.nextInt(kelpX.length)] * w + (fx.nextFloat() - 0.5f) * 30 * dp;
            spawn(BUBBLE, bx, tankH * 0.86f, 0, -(40 + fx.nextFloat() * 50) * dp, 6f, (2 + fx.nextFloat() * 5) * dp, 0);
        }
        // fish bought from the shop pop out of their bubble
        for (AquaSim.Fish f : sim.fish) {
            if (f.born < 0.9f && f.born + dt >= 0.9f && f.vy > 0f) burst(RING, f.x * s, f.y * s, 1, 0xFFFFFFFF);
        }
        for (int i = 0; i < pn; i++) {
            pl[i] += dt;
            if (pl[i] >= pm[i]) {
                kill(i);
                i--;
                continue;
            }
            switch (pk[i]) {
                case BUBBLE:
                    pvy[i] -= 20 * dp * dt;
                    px[i] += (float) Math.sin(pl[i] * 4f + pr[i]) * 18 * dp * dt;
                    if (py[i] < tankH * 0.035f) {   // pop at the surface
                        spawn(RING, px[i], py[i], 0, 0, 0.3f, ps[i] * 2f, 0x88FFFFFF);
                        kill(i);
                        i--;
                        continue;
                    }
                    break;
                case SPARK:
                case DROPLET:
                    pvx[i] *= 1f - dt * 2.5f;
                    pvy[i] = pvy[i] * (1f - dt * 2.5f) + (pk[i] == DROPLET ? 200 * dp * dt : 0);
                    pr[i] += dt * 6f;
                    break;
                case CRUMB:
                    pvy[i] += 60 * dp * dt;
                    break;
                case INK:
                    pvx[i] *= 1f - dt * 1.5f;
                    pvy[i] *= 1f - dt * 1.5f;
                    break;
                default:
                    break;
            }
            px[i] += pvx[i] * dt;
            py[i] += pvy[i] * dt;
        }
        for (int i = 0; i < NT; i++) if (tl[i] > 0f) tl[i] += dt;
        for (int i = 0; i < NT; i++) if (tl[i] > 1.2f) tl[i] = 0f;
        for (int i = 0; i < NF; i++) {
            if (!fon[i]) continue;
            fl[i] += dt;
            if (fl[i] >= 0.6f) {
                fon[i] = false;
                bump = 1f;
                burst(SPARK, counter.left + counter.height() / 2, counter.centerY(), 5, 0xFFFFE07A);
            }
        }
    }

    private void drainEvents() {
        boolean quiet = title;   // the attract tank behind the title is silent
        for (AquaSim.Event e : sim.events) {
            float x = e.x * s, y = e.y * s;
            switch (e.kind) {
                case AquaSim.EV_DROP:
                    spawn(RING, x, y, 0, 0, 0.45f, 26 * dp, 0xCCFFFFFF);
                    for (int i = 0; i < 4; i++) spawn(BUBBLE, x, y, (fx.nextFloat() - 0.5f) * 40 * dp, -(30 + fx.nextFloat() * 40) * dp, 1.5f, (2 + fx.nextFloat() * 3) * dp, 0);
                    break;
                case AquaSim.EV_EAT:
                    for (int i = 0; i < 6; i++) spawn(CRUMB, x, y, (fx.nextFloat() - 0.5f) * 90 * dp, (fx.nextFloat() - 0.8f) * 60 * dp, 0.6f, 2 * dp, 0xFFE0A050);
                    break;
                case AquaSim.EV_GROW:
                    burst(RING, x, y, 2, 0xFFFFFFFF);
                    burst(SPARK, x, y, 14, 0xFFFFF1A0);
                    flash = Math.max(flash, 0.25f);
                    break;
                case AquaSim.EV_COIN:
                    spawn(GLOW, x, y, 0, 0, 0.4f, 26 * dp, 0xFFFFE07A);
                    break;
                case AquaSim.EV_PICK:
                    burst(SPARK, x, y, 9, e.value >= 120 ? 0xFFFFF3A0 : 0xFFFFFFFF);
                    spawn(RING, x, y, 0, 0, 0.35f, 30 * dp, 0xFFFFE07A);
                    flyCoin(x, y, coinKindOf(e.value));
                    floatText(x, y, e.value);
                    break;
                case AquaSim.EV_LAND:
                    for (int i = 0; i < 5; i++) spawn(CRUMB, x, y + 10 * dp, (fx.nextFloat() - 0.5f) * 70 * dp, -fx.nextFloat() * 50 * dp, 0.5f, 1.6f * dp, 0xFFE8CC96);
                    break;
                case AquaSim.EV_SPLASH:
                    for (int i = 0; i < 16; i++) spawn(DROPLET, x, tankH * 0.03f, (fx.nextFloat() - 0.5f) * 260 * dp, (40 + fx.nextFloat() * 160) * dp, 0.8f, (2 + fx.nextFloat() * 3) * dp, 0xFFE8FFFF);
                    spawn(RING, x, tankH * 0.03f, 0, 0, 0.6f, 60 * dp, 0xCCFFFFFF);
                    break;
                case AquaSim.EV_BUY:
                    buyT = 0f;
                    break;
                case AquaSim.EV_ALARM:
                    alarmT = 0f;
                    break;
                case AquaSim.EV_HIT:
                    shake = Math.max(shake, 0.5f);
                    burst(INK, x, y, 6, 0xFF1C0C30);
                    burst(SPARK, x, y, 6, 0xFFE6D0FF);
                    spawn(RING, x, y, 0, 0, 0.3f, 50 * dp, 0xFFFFFFFF);
                    break;
                case AquaSim.EV_FLEE:
                    shake = 1f;
                    flash = 0.6f;
                    burst(INK, x, y, 26, 0xFF1C0C30);
                    burst(SPARK, x, y, 22, 0xFFFFC247);
                    burst(RING, x, y, 3, 0xFFFFFFFF);
                    break;
                case AquaSim.EV_DIE:
                case AquaSim.EV_CHOMP:
                    burst(INK, x, y, 8, 0xFF203040);
                    shake = Math.max(shake, 0.4f);
                    break;
                case AquaSim.EV_DENY:
                    if (e.y >= AquaSim.H) break;
                    spawn(RING, x, y, 0, 0, 0.3f, 18 * dp, 0xCCFF6060);
                    break;
                default:
                    break;
            }
            if (!quiet) {
                int snd = AquaSfx.forEvent(e.kind);
                if (snd >= 0) host.sfx(snd);
            }
        }
        sim.events.clear();
    }

    private static int coinKindOf(int value) {
        for (int k = 0; k < AquaSim.COIN_VALUE.length; k++) if (AquaSim.COIN_VALUE[k] == value) return k;
        return AquaSim.GOLD;
    }

    private void burst(int kind, float x, float y, int n, int color) {
        for (int i = 0; i < n; i++) {
            double a = fx.nextFloat() * Math.PI * 2;
            float sp;
            switch (kind) {
                case RING:
                    spawn(RING, x, y, 0, 0, 0.5f + i * 0.15f, (50 + i * 30) * dp, color);
                    continue;
                case INK:
                    sp = (30 + fx.nextFloat() * 160) * dp;
                    spawn(INK, x, y, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp, 1.2f + fx.nextFloat() * 0.8f, (10 + fx.nextFloat() * 22) * dp, color);
                    continue;
                default:
                    sp = (90 + fx.nextFloat() * 260) * dp;
                    spawn(SPARK, x, y, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp, 0.5f + fx.nextFloat() * 0.5f, (4 + fx.nextFloat() * 7) * dp, color);
            }
        }
    }

    private void spawn(int kind, float x, float y, float vx, float vy, float life, float size, int color) {
        if (pn >= NP) return;
        int i = pn++;
        pk[i] = kind;
        px[i] = x;
        py[i] = y;
        pvx[i] = vx;
        pvy[i] = vy;
        pl[i] = 0f;
        pm[i] = life;
        ps[i] = size;
        pc[i] = color;
        pr[i] = fx.nextFloat() * 6.28f;
    }

    private void kill(int i) {
        int j = --pn;
        pk[i] = pk[j];
        px[i] = px[j];
        py[i] = py[j];
        pvx[i] = pvx[j];
        pvy[i] = pvy[j];
        pl[i] = pl[j];
        pm[i] = pm[j];
        ps[i] = ps[j];
        pc[i] = pc[j];
        pr[i] = pr[j];
    }

    private void floatText(float x, float y, int v) {
        for (int i = 0; i < NT; i++) {
            if (tl[i] > 0f) continue;
            tx[i] = x;
            ty[i] = y;
            tv[i] = v;
            tl[i] = 0.0001f;
            return;
        }
    }

    private void flyCoin(float x, float y, int kind) {
        for (int i = 0; i < NF; i++) {
            if (fon[i]) continue;
            fon[i] = true;
            fx0[i] = x;
            fy0[i] = y;
            fl[i] = 0f;
            fk[i] = kind;
            return;
        }
    }

    // ---------------- input ----------------

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;   // swallow: no long-press edit mode from the tank
        tapAt(e.getX(), e.getY());
        return true;
    }

    /** A tap in view pixels (the video test calls this too). */
    void tapAt(float x, float y) {
        if (title) {
            if (titleOutT >= 0f) return;
            if (btnCalm.contains(x, y)) startGame(false);
            else if (btnHard.contains(x, y)) startGame(true);
            return;
        }
        for (int i = 0; i < 3; i++) {
            if (shop[i].contains(x, y)) {
                press[i] = 1f;
                int item = i == 0 ? AquaSim.BUY_ZARZIR : i == 1 ? AquaSim.BUY_LANTERN : AquaSim.BUY_FOOD;
                sim.buy(item);
                if (item == AquaSim.BUY_FOOD) burst(SPARK, shop[i].centerX(), shop[i].centerY(), 10, 0xFFFFE07A);
                return;
            }
        }
        if (y < tankH) sim.tap(x / s, y / s);
    }

    /** Screen position of a world point (tests aim their taps with it). */
    float screenX(float wx) { return wx * s; }
    float screenY(float wy) { return wy * s; }
    RectF shopRect(int i) { return shop[i]; }
    RectF calmRect() { return btnCalm; }
    RectF hardRect() { return btnHard; }

    // ---------------- drawing ----------------

    @Override protected void onDraw(Canvas c) {
        if (w == 0 || far == null) return;
        float sk = shake * shake * 10 * dp;
        float shx = sk * (float) Math.sin(t * 61f), shy = sk * (float) Math.cos(t * 47f);
        c.save();
        c.clipRect(0, 0, w, tankH);
        c.translate(shx, shy);
        // parallax: the far layer drifts less than the near one
        float sway = (float) Math.sin(t * 0.13f);
        c.drawBitmap(far, -pad + sway * 6 * dp, 0, bmp);
        drawRays(c);
        c.drawBitmap(mid, -pad + sway * 14 * dp, 0, bmp);
        drawSpecks(c);
        c.drawBitmap(sand, -pad + sway * 20 * dp, 0, bmp);
        drawCaustics(c);
        drawKelp(c, true);
        drawPellets(c);
        drawCoins(c);
        drawFish(c);
        drawInvader(c);
        drawKelp(c, false);
        drawParticles(c);
        drawSurface(c);
        if (darkK > 0.01f) {
            p.setShader(null);
            p.setColor(0xFF050A24);
            p.setAlpha((int) (darkK * 120));
            c.drawRect(0, 0, w, tankH, p);
            drawLanternLights(c);
        }
        p.setShader(vignette);
        p.setAlpha(255);
        c.drawRect(0, 0, w, tankH, p);
        if (alarmT >= 0f) drawAlarmTint(c);
        if (flash > 0f) {
            p.setShader(null);
            p.setColor(0xFFFFFFFF);
            p.setAlpha((int) (flash * 110));
            c.drawRect(0, 0, w, tankH, p);
        }
        c.restore();
        drawFloatTexts(c);
        if (!title || titleOutT >= 0f) {
            drawBar(c);
            drawCounter(c);
            drawFlyingCoins(c);
        }
        if (alarmT >= 0f) drawAlarmBanner(c);
        if (title) drawTitle(c);
    }

    private void drawRays(Canvas c) {
        ray.setShader(rayShader);
        for (int i = 0; i < 5; i++) {
            float x0 = w * (0.1f + 0.2f * i) + (float) Math.sin(t * 0.21f + i) * 30 * dp;
            float wd = w * (0.04f + 0.02f * (i % 2));
            float skew = w * 0.12f + (float) Math.sin(t * 0.17f + i * 2f) * 20 * dp;
            float a = 0.45f + 0.35f * (float) Math.sin(t * 0.6f + i * 1.7f);
            path.rewind();
            path.moveTo(x0, 0);
            path.lineTo(x0 + wd, 0);
            path.lineTo(x0 + wd * 2.6f + skew, tankH * 0.9f);
            path.lineTo(x0 - wd * 0.6f + skew, tankH * 0.9f);
            path.close();
            ray.setAlpha((int) (a * (1f - darkK * 0.8f) * 255));
            c.drawPath(path, ray);
        }
    }

    /** Drifting specks in the water (marine snow), on a slow loop. */
    private void drawSpecks(Canvas c) {
        p.setShader(null);
        for (int i = 0; i < 40; i++) {
            float bx = ((i * 97.13f) % 1f + i * 0.0731f) % 1f;
            float by = ((i * 53.7f) % 1f);
            float x = (bx * w + t * (4 + i % 5) * dp) % w;
            float y = (by * tankH * 0.85f + t * (3 + i % 3) * dp) % (tankH * 0.85f);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(40 + (i % 4) * 15);
            c.drawCircle(x, y, (0.8f + (i % 3) * 0.5f) * dp, p);
        }
    }

    private void drawCaustics(Canvas c) {
        float sc = 2.2f * dp;
        float top = tankH * 0.84f;
        for (int k = 0; k < 2; k++) {
            mx.reset();
            mx.setScale(sc * (k == 0 ? 1f : 1.37f), sc * 0.55f * (k == 0 ? 1f : 1.37f));
            mx.postTranslate(t * (k == 0 ? 9f : -6f) * dp, top + t * (k == 0 ? 3f : 5f) * dp);
            causticShader.setLocalMatrix(mx);
            caustic.setAlpha((int) ((k == 0 ? 120 : 90) * (1f - darkK * 0.7f)));
            c.drawRect(0, top, w, tankH, caustic);
        }
        // a faint shimmer high in the water
        mx.reset();
        mx.setScale(sc * 2.4f, sc * 2.4f);
        mx.postTranslate(-t * 5f * dp, t * 2f * dp);
        causticShader.setLocalMatrix(mx);
        caustic.setAlpha((int) (26 * (1f - darkK)));
        c.drawRect(0, 0, w, tankH * 0.84f, caustic);
    }

    /** Kelp blades swaying; `back` draws the ones behind the fish, the rest go in front. */
    private void drawKelp(Canvas c, boolean back) {
        float base = tankH * 0.875f;
        for (int k = 0; k < kelpX.length; k++) {
            boolean isBack = k % 3 != 1;
            if (isBack != back) continue;
            float x0 = kelpX[k] * w;
            float len = kelpH[k] * tankH;
            int n = 14;
            float wid = (isBack ? 9f : 12f) * dp;
            path.rewind();
            float px0 = 0, py0 = 0;
            float[] lx = kelpL, ly = kelpLy, rx = kelpR, ry = kelpRy;
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n;
                float x = x0 + (float) Math.sin(t * 0.9f + k * 1.3f - u * 2.2f) * 26 * dp * u * u + (float) Math.sin(t * 2.1f + k) * 4 * dp * u;
                float y = base - u * len;
                float half = wid * (1f - u * 0.75f) * (0.75f + 0.25f * (float) Math.sin(u * 9f + k));
                if (i > 0) {
                    float dx = x - px0, dy = y - py0;
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    float nx = -dy / d, ny = dx / d;
                    lx[i] = x + nx * half;
                    ly[i] = y + ny * half;
                    rx[i] = x - nx * half;
                    ry[i] = y - ny * half;
                } else {
                    lx[0] = x - half;
                    ly[0] = y;
                    rx[0] = x + half;
                    ry[0] = y;
                }
                px0 = x;
                py0 = y;
            }
            path.moveTo(lx[0], ly[0]);
            for (int i = 1; i <= n; i++) path.lineTo(lx[i], ly[i]);
            for (int i = n; i >= 0; i--) path.lineTo(rx[i], ry[i]);
            path.close();
            p.setShader(null);
            p.setColor(isBack ? 0xFF2E6B3E : 0xFF4E9A45);
            p.setAlpha(isBack ? 210 : 235);
            c.drawPath(path, p);
            // midrib highlight
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f * dp);
            p.setColor(0xFFB8E07A);
            p.setAlpha(isBack ? 60 : 110);
            path.rewind();
            path.moveTo((lx[0] + rx[0]) / 2, (ly[0] + ry[0]) / 2);
            for (int i = 1; i <= n; i++) path.lineTo((lx[i] + rx[i]) / 2, (ly[i] + ry[i]) / 2);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
    private final float[] kelpL = new float[15], kelpLy = new float[15], kelpR = new float[15], kelpRy = new float[15];

    private void drawPellets(Canvas c) {
        for (AquaSim.Pellet q : sim.pellets) {
            if (!q.alive) continue;
            float pop = Math.min(1f, q.age / 0.2f);
            float sc = 6.5f * s * look * (pop < 1f ? 1f + 0.4f * (float) Math.sin(pop * Math.PI) : 1f);
            int a = q.age > 12f ? (int) (255 * Math.max(0f, (14f - q.age) / 2f)) : 255;
            c.save();
            c.translate(q.x * s, q.y * s);
            c.scale(sc, sc);
            art.pellet(c, a);
            c.restore();
        }
    }

    private void drawCoins(Canvas c) {
        for (AquaSim.Coin k : sim.coins) {
            if (!k.alive) continue;
            float sx = 1f, sy = 1f;
            if (k.landT >= 0f && k.landT < 0.6f) {   // squash and stretch on landing, an elastic settle
                float e = (float) Math.exp(-k.landT * 7f) * (float) Math.cos(k.landT * 26f);
                sx = 1f + 0.38f * e;
                sy = 1f - 0.32f * e;
            } else if (k.floorT < 0f) {
                sy = 1f + Math.min(0.12f, k.vy * 0.0012f);   // a little stretch as it falls
                sx = 1f / sy;
            }
            int a = 255;
            if (k.floorT > 5f) a = ((int) (k.floorT * 8) % 2 == 0) ? 255 : 90;   // blinking: about to sink away
            float glint = (float) Math.max(0.0, Math.sin(k.age * 2.3f + k.x) - 0.82f) / 0.18f;
            float r = (k.kind == AquaSim.GOLD ? 19f : k.kind == AquaSim.PEARL ? 15f : 16f) * s * look;
            // glow halo for gold
            if (k.kind == AquaSim.GOLD) {
                c.save();
                c.translate(k.x * s, k.y * s);
                c.scale(r * 2.2f, r * 2.2f);
                art.softGlow(c, 70);
                c.restore();
            }
            c.save();
            c.translate(k.x * s, k.y * s + (sy < 1f ? r * (1f - sy) : 0f));
            c.scale(r, r);
            art.coin(c, k.kind, k.floorT >= 0f ? 0f : k.spin, sx, sy, a, glint);
            c.restore();
        }
    }

    private void drawFish(Canvas c) {
        for (AquaSim.Fish f : sim.fish) {
            if (!f.alive) continue;
            float size = f.size() * s;
            float sp = (float) Math.sqrt(f.vx * f.vx + f.vy * f.vy);
            float grow = f.grow > 0f ? 1f + 0.28f * (float) Math.sin(f.grow * Math.PI) * f.grow : 1f;
            int a = f.dieT >= 0f ? (int) (255 * Math.max(0f, 1f - f.dieT / 2.6f)) : 255;
            float hunger = f.hungry() ? Math.min(1f, (f.hunger - 7f) / 18f) : 0f;
            float blink = ((t + f.phase) % 4.1f) < 0.13f ? 1f : 0f;
            float lookX = Math.signum(f.vx) * f.face > 0 ? 1f : -0.4f, lookY = AquaSim.clamp(f.vy / 120f, -1f, 1f);
            // soft shadow on the sand, sharper as the fish comes down
            float floorY = AquaSim.H * 0.86f * s;
            float dist = Math.max(0f, floorY - f.y * s);
            p.setShader(null);
            p.setColor(0xFF06202C);
            p.setAlpha((int) (a * 0.22f * Math.max(0f, 1f - dist / (tankH * 0.8f))));
            c.drawOval(f.x * s - size * 0.4f, floorY - size * 0.06f + 4 * dp, f.x * s + size * 0.4f, floorY + size * 0.06f + 4 * dp, p);
            c.save();
            c.translate(f.x * s, f.y * s);
            if (f.born < 0.9f && f.vy > 0f) {   // a bought fish arrives inside a bubble
                float bs = size * 0.8f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.2f * dp);
                p.setColor(0xFFFFFFFF);
                p.setAlpha(170);
                c.drawCircle(0, 0, bs, p);
                p.setStyle(Paint.Style.FILL);
                p.setAlpha(50);
                c.drawCircle(0, 0, bs, p);
                p.setAlpha(200);
                c.drawCircle(-bs * 0.4f, -bs * 0.45f, bs * 0.12f, p);
            }
            float tilt = (float) Math.toDegrees(Math.atan2(f.vy, Math.max(20f, Math.abs(f.vx)))) * 0.45f;
            if (f.dieT >= 0f) tilt = 180f * Math.min(1f, f.dieT / 0.8f);
            float face = Math.abs(f.face) < 0.1f ? Math.copySign(0.1f, f.face) : f.face;
            c.rotate(tilt * Math.signum(face));
            c.scale(face * size * grow, size * grow);
            if (f.kind == AquaSim.LANTERN) {
                art.lantern(c, f.phase, sp, hunger, f.gulp, blink, lookX, lookY, darkK, t, a);
            } else {
                art.zarzir(c, f.phase, sp, hunger, f.gulp, blink, lookX, lookY, a);
            }
            c.restore();
            if (f.grow > 0.6f) {
                c.save();
                c.translate(f.x * s, f.y * s);
                c.scale(size * 1.3f, size * 1.3f);
                art.softGlow(c, (int) (200 * (f.grow - 0.6f) / 0.4f));
                c.restore();
            }
        }
    }

    private void drawLanternLights(Canvas c) {
        // in the dark, the lanterns light the water around them
        for (AquaSim.Fish f : sim.fish) {
            if (!f.alive || f.kind != AquaSim.LANTERN) continue;
            float size = f.size() * s;
            c.save();
            c.translate(f.x * s + f.face * size * 0.6f, f.y * s - size * 0.36f);
            c.scale(size * 3.2f, size * 3.2f);
            art.softGlow(c, (int) (darkK * 190));
            c.restore();
        }
    }

    private void drawInvader(Canvas c) {
        AquaSim.Invader v = sim.invader;
        if (v == null || !v.alive) return;
        float size = 210f * s * look;
        float in = Math.min(1f, v.t / 0.6f);
        float flee = v.fleeing() ? v.fleeT / 1.6f : 0f;
        int a = (int) (255 * in * (1f - flee));
        float hit = v.hitT >= 0f ? 1f - v.hitT / 0.35f : 0f;
        float squash = hit * (float) Math.cos(v.hitT * 30f);
        c.save();
        c.translate(v.x * s, v.y * s);
        c.rotate(flee * 540f);
        float sc = size * (1f - flee * 0.7f);
        float face = Math.abs(v.face) < 0.15f ? Math.copySign(0.15f, v.face) : v.face;
        c.scale(face * sc, sc);
        art.inkShadow(c, t, hit, v.hp / (float) v.maxHp, a, squash);
        c.restore();
    }

    private void drawParticles(Canvas c) {
        for (int i = 0; i < pn; i++) {
            float life = pl[i] / pm[i];
            switch (pk[i]) {
                case BUBBLE: {
                    int a = (int) (200 * Math.min(1f, (1f - life) * 3f) * Math.min(1f, pl[i] * 4f));
                    p.setShader(null);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, ps[i] * 0.18f));
                    p.setColor(0xFFE8FFFF);
                    p.setAlpha(a);
                    c.drawCircle(px[i], py[i], ps[i], p);
                    p.setStyle(Paint.Style.FILL);
                    p.setAlpha(a / 5);
                    c.drawCircle(px[i], py[i], ps[i], p);
                    p.setAlpha(a);
                    c.drawCircle(px[i] - ps[i] * 0.35f, py[i] - ps[i] * 0.35f, ps[i] * 0.22f, p);
                    break;
                }
                case SPARK: {
                    float r = ps[i] * (1f - life * 0.6f);
                    c.save();
                    c.translate(px[i], py[i]);
                    c.rotate((float) Math.toDegrees(pr[i]) * 0.3f);
                    art.star(c, 0, 0, r, pc[i], (int) (255 * (1f - life)));
                    c.restore();
                    break;
                }
                case CRUMB:
                case DROPLET:
                    p.setShader(null);
                    p.setColor(pc[i]);
                    p.setAlpha((int) (230 * (1f - life)));
                    c.drawCircle(px[i], py[i], ps[i], p);
                    break;
                case INK: {
                    float r = ps[i] * (0.6f + life * 1.6f);
                    p.setShader(null);
                    p.setColor(pc[i]);
                    p.setAlpha((int) (150 * (1f - life)));
                    c.drawCircle(px[i], py[i], r, p);
                    break;
                }
                case RING: {
                    float e = 1f - (1f - life) * (1f - life);
                    p.setShader(null);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3 * dp * (1f - life) + 0.5f);
                    p.setColor(pc[i]);
                    p.setAlpha((int) (((pc[i] >>> 24) & 0xFF) * (1f - life)));
                    c.drawCircle(px[i], py[i], ps[i] * e, p);
                    p.setStyle(Paint.Style.FILL);
                    break;
                }
                case GLOW: {
                    c.save();
                    c.translate(px[i], py[i]);
                    float r = ps[i] * (0.6f + life);
                    c.scale(r, r);
                    art.softGlow(c, (int) (160 * (1f - life)));
                    c.restore();
                    break;
                }
                default:
                    break;
            }
        }
    }

    private void drawSurface(Canvas c) {
        float y0 = tankH * 0.035f;
        path.rewind();
        path.moveTo(0, 0);
        path.lineTo(0, y0);
        for (int x = 0; x <= w; x += (int) (8 * dp)) {
            path.lineTo(x, y0 + (float) Math.sin(x * 0.012f / dp + t * 1.7f) * 3 * dp + (float) Math.sin(x * 0.031f / dp - t * 2.3f) * 1.5f * dp);
        }
        path.lineTo(w, 0);
        path.close();
        p.setShader(surfaceShader);
        p.setAlpha(255);
        c.drawPath(path, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * dp);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(110);
        path.rewind();
        for (int x = 0; x <= w; x += (int) (8 * dp)) {
            float yy = y0 + (float) Math.sin(x * 0.012f / dp + t * 1.7f) * 3 * dp + (float) Math.sin(x * 0.031f / dp - t * 2.3f) * 1.5f * dp;
            if (x == 0) path.moveTo(x, yy);
            else path.lineTo(x, yy);
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawAlarmTint(Canvas c) {
        float k = alarmT < 0.2f ? alarmT / 0.2f : alarmT > 2.6f ? Math.max(0f, (3.2f - alarmT) / 0.6f) : 1f;
        float pulse = 0.55f + 0.45f * (float) Math.abs(Math.sin(alarmT * 5f));
        p.setShader(alarmShader);
        p.setAlpha((int) (255 * k * pulse));
        c.drawRect(0, 0, w, tankH, p);
    }

    /** "פולש בדרך!" sweeps in, holds with a throb, and shrinks away (kinetic type). */
    private void drawAlarmBanner(Canvas c) {
        float in = Math.min(1f, alarmT / 0.45f);
        float e = 1f - (float) Math.pow(1f - in, 3) + (in < 1f ? 0f : 0f);
        float over = in < 1f ? (float) Math.sin(in * Math.PI) * 0.12f : 0f;
        float out = alarmT > 2.5f ? Math.min(1f, (alarmT - 2.5f) / 0.5f) : 0f;
        float cy = tankH * 0.42f;
        float bw = w * (0.5f + 0.5f * e) * (1f - out);
        float bh = 64 * dp * (1f - out * 0.5f);
        if (bw <= 1f) return;
        // a slanted ribbon
        path.rewind();
        path.moveTo(w / 2f - bw / 2f + 20 * dp, cy - bh / 2f);
        path.lineTo(w / 2f + bw / 2f, cy - bh / 2f);
        path.lineTo(w / 2f + bw / 2f - 20 * dp, cy + bh / 2f);
        path.lineTo(w / 2f - bw / 2f, cy + bh / 2f);
        path.close();
        p.setShader(null);
        p.setColor(0xFFB3122E);
        p.setAlpha((int) (230 * (1f - out)));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * dp);
        p.setColor(0xFFFFD0D8);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        float throb = 1f + 0.06f * (float) Math.sin(alarmT * 14f) + over;
        text.setShader(null);
        text.setColor(0xFFFFFFFF);
        text.setAlpha((int) (255 * (1f - out)));
        text.setTextSize(34 * dp * throb);
        text.setLetterSpacing(0.08f * (1f - e));
        c.drawText("פולש בדרך!", w / 2f, cy + 12 * dp * throb, text);
        text.setLetterSpacing(0f);
    }

    private void drawBar(Canvas c) {
        float out = title ? 1f - Math.min(1f, titleOutT / 0.6f) : 0f;   // slides up as the game starts
        float slide = out * barH;
        c.save();
        c.translate(0, slide);
        p.setShader(barShader);
        p.setAlpha(255);
        c.drawRect(0, tankH, w, h, p);
        p.setShader(null);
        p.setColor(0x55FFFFFF);
        c.drawRect(0, tankH, w, tankH + 1.5f * dp, p);
        for (int i = 0; i < 3; i++) {
            int item = i == 0 ? AquaSim.BUY_ZARZIR : i == 1 ? AquaSim.BUY_LANTERN : AquaSim.BUY_FOOD;
            drawShopButton(c, i, item, shop[i].left, shop[i].top, shop[i].right, shop[i].bottom);
        }
        c.restore();
    }

    private void drawShopButton(Canvas c, int i, int item, float l, float tp, float rt, float bt) {
        boolean can = sim.canBuy(item);
        float pr = press[i];
        float sc = 1f - 0.08f * (float) Math.sin(pr * Math.PI);
        float cx = (l + rt) / 2f, cy = (tp + bt) / 2f;
        c.save();
        c.scale(sc, sc, cx, cy);
        int a = can ? 255 : 120;
        r.set(l, tp, rt, bt);
        p.setShader(null);
        p.setColor(can ? 0x33FFFFFF : 0x18FFFFFF);
        c.drawRoundRect(r, 16 * dp, 16 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(can ? 0x88FFE3A0 : 0x33FFFFFF);
        c.drawRoundRect(r, 16 * dp, 16 * dp, p);
        p.setStyle(Paint.Style.FILL);
        if (can && buyT < 0f) {   // a light sweeps across what you can afford
            float sweep = ((t * 0.35f + i * 0.3f) % 1.6f) / 1.6f;
            float sxp = l + (rt - l + 80 * dp) * sweep - 40 * dp;
            c.save();
            c.clipRect(r);
            p.setColor(0x22FFFFFF);
            path.rewind();
            path.moveTo(sxp, tp);
            path.lineTo(sxp + 24 * dp, tp);
            path.lineTo(sxp + 4 * dp, bt);
            path.lineTo(sxp - 20 * dp, bt);
            path.close();
            c.drawPath(path, p);
            c.restore();
        }
        float bh = bt - tp;
        float icon = Math.min(bh * 0.62f, (rt - l) * 0.24f);   // narrow buttons (phone): a smaller icon, room for the text
        // icon on the right (RTL), text to its left
        float ix = rt - icon * 0.75f - 6 * dp, iy = cy;
        c.save();
        c.translate(ix, iy);
        if (item == AquaSim.BUY_FOOD) {
            for (int k = 0; k < 3; k++) {
                c.save();
                c.translate((k - 1) * icon * 0.22f, (k == 1 ? -1 : 1) * icon * 0.12f);
                c.scale(icon * 0.13f, icon * 0.13f);
                art.pellet(c, a);
                c.restore();
            }
        } else {
            float bob = (float) Math.sin(t * 2f + i) * 2 * dp;
            c.translate(0, bob);
            c.scale(-icon, icon);   // facing left, toward the label
            if (item == AquaSim.BUY_LANTERN) art.lantern(c, t * 5f, 40f, 0f, 0f, 0f, 1f, 0f, 0.6f, t, a);
            else art.zarzir(c, t * 6f, 60f, 0f, 0f, 0f, 1f, 0f, a);
        }
        c.restore();
        String name = item == AquaSim.BUY_ZARZIR ? "זרזיר" : item == AquaSim.BUY_LANTERN ? "דג-מנורה"
                : "מזון \u2066" + sim.food + "/" + AquaSim.FOOD_MAX + "\u2069";
        float room = (rt - l) - icon * 1.5f - 18 * dp;
        float tx0 = l + 8 * dp + room / 2f;
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFFFFF);
        text.setAlpha(a);
        text.setTextSize(Math.min(18 * dp, bh * 0.27f));
        while (text.getTextSize() > 9 * dp && text.measureText(name) > room) text.setTextSize(text.getTextSize() * 0.92f);
        c.drawText(name, tx0, cy - bh * 0.04f, text);
        text.setColor(0xFFFFD66B);
        text.setAlpha(a);
        text.setTextSize(Math.min(16 * dp, bh * 0.24f));
        String price0 = item == AquaSim.BUY_FOOD && sim.food >= AquaSim.FOOD_MAX ? "מקסימום" : AquaSim.PRICE[item] + " ●";
        while (text.getTextSize() > 9 * dp && text.measureText(price0) > room) text.setTextSize(text.getTextSize() * 0.92f);
        String price = item == AquaSim.BUY_FOOD && sim.food >= AquaSim.FOOD_MAX ? "מקסימום" : "⁦" + AquaSim.PRICE[item] + "⁩ ●";
        c.drawText(price, tx0, cy + bh * 0.28f, text);
        c.restore();
    }

    private void drawCounter(Canvas c) {
        float out = title ? 1f - Math.min(1f, titleOutT / 0.6f) : 0f;
        float hgt = 44 * dp, left = 12 * dp, top = 12 * dp - out * 80 * dp;
        String v = "⁦" + Math.round(shown) + "⁩";
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setTextSize(24 * dp);
        float tw = text.measureText(v);
        counter.set(left, top, left + hgt + tw + 22 * dp, top + hgt);
        float sc = 1f + 0.18f * (float) Math.sin(bump * Math.PI) * bump;
        c.save();
        c.scale(sc, sc, counter.left + hgt / 2, counter.centerY());
        p.setShader(null);
        p.setColor(0x66062030);
        c.drawRoundRect(counter, hgt / 2, hgt / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(0x88FFE3A0);
        c.drawRoundRect(counter, hgt / 2, hgt / 2, p);
        p.setStyle(Paint.Style.FILL);
        c.save();
        c.translate(counter.left + hgt / 2, counter.centerY());
        c.scale(hgt * 0.34f, hgt * 0.34f);
        art.coin(c, AquaSim.GOLD, (float) Math.sin(t * 1.6f) * 0.8f, 1f, 1f, 255, 0f);
        c.restore();
        text.setColor(0xFFFFFFFF);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(v, counter.left + hgt + 4 * dp, counter.centerY() + 8.5f * dp, text);
        text.setTextAlign(Paint.Align.CENTER);
        if (sim.challenge) {   // the mode, small, beside the counter
            text.setTextSize(13 * dp);
            text.setColor(0xFFFFB0B8);
            c.drawText("מצב אתגר", counter.centerX(), counter.bottom + 18 * dp, text);
        }
        c.restore();
    }

    private void drawFlyingCoins(Canvas c) {
        float ex = counter.left + counter.height() / 2, ey = counter.centerY();
        for (int i = 0; i < NF; i++) {
            if (!fon[i]) continue;
            float k = fl[i] / 0.6f;
            float e = k * k * (3f - 2f * k);
            float cx = (fx0[i] + ex) / 2f, cy = Math.min(fy0[i], ey) - 120 * dp;   // an arc up and over
            float x = (1 - e) * (1 - e) * fx0[i] + 2 * (1 - e) * e * cx + e * e * ex;
            float y = (1 - e) * (1 - e) * fy0[i] + 2 * (1 - e) * e * cy + e * e * ey;
            float r = 16 * s * look * (1f + 0.4f * (float) Math.sin(k * Math.PI)) * (1f - 0.35f * k);
            // a short trail
            for (int j = 1; j <= 3; j++) {
                float kj = Math.max(0f, k - j * 0.05f);
                float ej = kj * kj * (3f - 2f * kj);
                float xj = (1 - ej) * (1 - ej) * fx0[i] + 2 * (1 - ej) * ej * cx + ej * ej * ex;
                float yj = (1 - ej) * (1 - ej) * fy0[i] + 2 * (1 - ej) * ej * cy + ej * ej * ey;
                c.save();
                c.translate(xj, yj);
                c.scale(r * (1f - j * 0.2f), r * (1f - j * 0.2f));
                art.softGlow(c, 90 - j * 25);
                c.restore();
            }
            c.save();
            c.translate(x, y);
            c.scale(r, r);
            art.coin(c, fk[i], (float) Math.sin(k * 9f) * 0.9f, 1f, 1f, 255, 0f);
            c.restore();
        }
    }

    private void drawFloatTexts(Canvas c) {
        text.setShader(null);
        text.setLetterSpacing(0f);
        for (int i = 0; i < NT; i++) {
            if (tl[i] <= 0f) continue;
            float k = tl[i] / 1.2f;
            float pop = k < 0.15f ? 0.6f + 0.6f * (k / 0.15f) : k < 0.25f ? 1.2f - 0.2f * ((k - 0.15f) / 0.1f) : 1f;
            text.setTextSize(22 * dp * pop);
            text.setColor(0xFF3A2200);
            text.setAlpha((int) (200 * (1f - k)));
            String v = "⁦+" + tv[i] + "⁩";
            float y = ty[i] - 40 * dp * k - 18 * dp;
            c.drawText(v, tx[i] + 1.5f * dp, y + 1.5f * dp, text);
            text.setColor(tv[i] >= 120 ? 0xFFFFE36B : 0xFFFFFFFF);
            text.setAlpha((int) (255 * (1f - k)));
            c.drawText(v, tx[i], y, text);
        }
    }

    /** The title card: the name drops in letter by letter, the two modes pop up under it. */
    private void drawTitle(Canvas c) {
        float out = titleOutT >= 0f ? Math.min(1f, titleOutT / 0.6f) : 0f;
        p.setShader(null);
        p.setColor(0xFF04121C);
        p.setAlpha((int) (110 * (1f - out)));
        c.drawRect(0, 0, w, h, p);
        String name = "Falquarium";
        float size = Math.min(w / 7.5f, tankH * 0.17f);
        text.setTextSize(size);
        text.setLetterSpacing(0.02f);
        text.setShader(null);
        float total = text.measureText(name);
        float x = (w - total) / 2f;
        float cy = tankH * 0.36f;
        text.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < name.length(); i++) {
            String ch = name.substring(i, i + 1);
            float cw = text.measureText(ch);
            float lt = titleT - i * 0.07f;
            float y;
            float a;
            if (lt <= 0f) {
                x += cw;
                continue;
            }
            float drop = (float) Math.exp(-lt * 5f) * (float) Math.cos(lt * 13f);
            y = cy - drop * size * 0.9f + (float) Math.sin(t * 2.2f + i * 0.6f) * size * 0.04f;
            a = Math.min(1f, lt * 4f) * (1f - out);
            float rise = out * size * 1.4f * (0.6f + 0.4f * (float) Math.sin(i * 1.7f));
            text.setShader(null);
            text.setColor(0xFF062234);
            text.setAlpha((int) (160 * a));
            c.drawText(ch, x + size * 0.04f, y + size * 0.06f - rise, text);
            text.setShader(logoShader);
            text.setAlpha((int) (255 * a));
            c.save();
            c.translate(0, -rise);
            c.drawText(ch, x, y, text);
            c.restore();
            x += cw;
        }
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setTextAlign(Paint.Align.CENTER);
        // tagline
        float tag = Math.max(0f, Math.min(1f, (titleT - 0.9f) * 2f)) * (1f - out);
        text.setTextSize(Math.min(20 * dp, size * 0.24f));
        text.setColor(0xFFE8FFFF);
        text.setAlpha((int) (230 * tag));
        c.drawText("האקווריום של הבית", w / 2f, cy + size * 0.55f, text);
        // the two modes
        modeButton(c, btnCalm, "מצב רגוע", "בלי פולשים, בקצב שלכם", 0xFF2E9C8A, titleT - 1.2f, out);
        modeButton(c, btnHard, "מצב אתגר", "דגים רעבים ופולשים", 0xFFC2413A, titleT - 1.35f, out);
    }

    private void modeButton(Canvas c, RectF b, String label, String sub, int color, float lt, float out) {
        if (lt <= 0f) return;
        float pop = 1f + (float) Math.exp(-lt * 6f) * (float) Math.sin(lt * 14f) * 0.25f - (lt < 0.1f ? (0.1f - lt) * 6f : 0f);
        pop *= 1f - out * 0.3f;
        int a = (int) (255 * Math.min(1f, lt * 5f) * (1f - out));
        c.save();
        c.scale(pop, pop, b.centerX(), b.centerY());
        p.setShader(null);
        p.setColor(color);
        p.setAlpha(a * 220 / 255);
        c.drawRoundRect(b, b.height() / 2, b.height() / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * dp);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(a * 140 / 255);
        c.drawRoundRect(b, b.height() / 2, b.height() / 2, p);
        p.setStyle(Paint.Style.FILL);
        text.setShader(null);
        text.setColor(0xFFFFFFFF);
        text.setAlpha(a);
        text.setTextSize(b.height() * 0.3f);
        c.drawText(label, b.centerX(), b.centerY() - b.height() * 0.02f, text);
        text.setTextSize(b.height() * 0.19f);
        text.setAlpha(a * 210 / 255);
        c.drawText(sub, b.centerX(), b.centerY() + b.height() * 0.28f, text);
        c.restore();
    }

    // ---------------- the tray icon ----------------

    /** The Falquarium app icon for the games tray: a rounded square of water with a zarzir and bubbles, gently alive. */
    static final class Icon extends android.graphics.drawable.Drawable {
        private final AquaArt art = new AquaArt();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();
        float time;

        @Override public void draw(Canvas c) {
            android.graphics.Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            r.set(b.left, b.top, b.left + s, b.top + s);
            c.save();
            clip.rewind();
            clip.addRoundRect(r, s * 0.24f, s * 0.24f, Path.Direction.CW);
            c.clipPath(clip);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, new int[]{0xFF7FE0D8, 0xFF2A93A8, 0xFF0F4C68},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, s * 0.24f, s * 0.24f, p);
            p.setShader(new RadialGradient(r.left + s * 0.2f, r.top, s * 0.9f, 0x77FFD7A0, 0x00FFD7A0, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, s * 0.24f, s * 0.24f, p);
            p.setShader(null);
            p.setColor(0xFFE9CC94);
            c.drawOval(r.left - s * 0.2f, r.top + s * 0.8f, r.right + s * 0.2f, r.bottom + s * 0.3f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.018f);
            p.setColor(0xCCFFFFFF);
            c.drawCircle(r.left + s * 0.24f, r.top + s * 0.3f, s * 0.05f, p);
            c.drawCircle(r.left + s * 0.18f, r.top + s * 0.17f, s * 0.03f, p);
            c.drawCircle(r.left + s * 0.3f, r.top + s * 0.12f, s * 0.02f, p);
            p.setStyle(Paint.Style.FILL);
            c.save();
            c.translate(r.left + s * 0.55f, r.top + s * 0.52f);
            c.rotate(-8f);
            c.scale(-s * 0.62f, s * 0.62f);
            art.zarzir(c, time * 6f, 60f, 0f, 0f, 0f, 1f, 0f, 255);
            c.restore();
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.012f);
            p.setColor(0x66FFFFFF);
            c.drawRoundRect(r, s * 0.24f, s * 0.24f, p);
            p.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
