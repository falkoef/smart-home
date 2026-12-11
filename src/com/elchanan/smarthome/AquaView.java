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
        /** The player asked to leave the game (menu "יציאה" or back). */
        void exit();
        /** Progress changed: keep it (prefs). */
        void save(AquaSave save);
        boolean soundOn();
        void setSound(boolean on);
        boolean musicOn();
        void setMusic(boolean on);
    }

    static final int SCR_TITLE = 0, SCR_MAP = 1, SCR_PLAY = 2;

    private final Host host;
    private final AquaArt art = new AquaArt();
    private final float dp;
    private AquaSim sim;
    private AquaSave save = new AquaSave();
    private int screen = SCR_TITLE;
    private boolean title = true;         // the title card; an attract tank swims behind it (also behind the map)
    private float titleT, titleOutT = -1f, mapT, introT = -1f, endT = -1f, saveT;
    private boolean menu;                 // the pause menu over the game
    private float menuT;
    private boolean confirmReset;     // the map's "reset the levels" asks first
    private float confirmT;
    private final RectF resetBtn = new RectF();
    RectF resetRect() { return resetBtn; }
    private int world = -1;               // the world the layers were built for
    private float insetL, insetT, insetR, insetB;
    private final RectF menuBtn = new RectF(), btnGo = new RectF();
    private final RectF[] nodes = new RectF[AquaSim.LEVELS.length];
    private final RectF[] cardBtn = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private int cardN;
    private final int[] shopItem = new int[AquaSim.ITEMS + 1];   // what each shop button is (-1 = the chest)
    private int shopN;
    private float chestLid, chestShine, chestBump;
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
    private int alarmKind;
    private float shake, flash, alarmT = -1f, buyT = -1f, darkK;
    private float shown;                  // the counter as shown, rolling toward the real money
    private float bump;                   // counter pulse when a coin lands in it
    private final float[] press = new float[AquaSim.ITEMS + 1];
    // the shop scrolls sideways when its items do not fit; the chest stays put on the right
    private float shopScroll, shopScrollMax, itemsL, itemsR, shopW;
    private boolean shopOverflow;
    // touches in the shop bar: a drag scrolls, a lift taps, a long press explains
    private float downX, downY, dragX;
    private boolean dragging, longFired, downInBar;
    private final Runnable longPress = () -> {
        if (!downInBar || dragging) return;
        int i = shopAt(downX, downY);
        if (i >= 0) {
            longFired = true;
            openHelp(shopItem[i]);
        }
    };
    // the help card for a shop item (-2: closed, -1: the chest)
    private int helpItem = -2;
    private float helpT;
    private final RectF helpBtn = new RectF();
    private final RectF[] shop = new RectF[AquaSim.ITEMS + 1];
    private final RectF counter = new RectF(), btnCalm = new RectF(), btnHard = new RectF();
    private float[] kelpX;
    private float[] kelpH;
    private final Random fx = new Random(7);

    // particles (struct of arrays, fixed pool)
    private static final int NP = 420;
    private static final int BUBBLE = 0, SPARK = 1, CRUMB = 2, INK = 3, RING = 4, GLOW = 5, DROPLET = 6, CONFETTI = 7;
    private static final int[] CONFETTI_COLORS = {0xFFFFD34D, 0xFFFF6F7D, 0xFF6FE3C8, 0xFFB78CFF, 0xFFFFFFFF};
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
        setContentDescription("Falquarium: נגיעה במים מפילה מזון, נגיעה במטבע אוספת אותו. כפתור התפריט בפינה העליונה");
        for (int i = 0; i < shop.length; i++) shop[i] = new RectF();
        for (int i = 0; i < nodes.length; i++) nodes[i] = new RectF();
    }

    /** The saved progress; a level in progress shows "המשך" on the title. */
    void setSave(AquaSave sv) {
        if (sv != null) save = sv;
    }

    AquaSave save() {
        if (screen == SCR_PLAY && sim != null && !sim.won && !sim.lost) save.game = sim.toJson();
        return save;
    }

    int screen() { return screen; }
    boolean menuOpen() { return menu; }

    /** The floating menu button (and Back while it is open). */
    void toggleMenu() {
        if (screen == SCR_TITLE) return;
        menu = !menu;
        menuT = 0f;
        host.sfx(AquaSfx.CLICK);
    }

    /** Back: closes the reset question or the menu; false when there was nothing to close. */
    boolean dismiss() {
        if (helpItem > -2) {
            helpItem = -2;
            host.sfx(AquaSfx.CLICK);
            return true;
        }
        if (confirmReset) {
            confirmReset = false;
            host.sfx(AquaSfx.CLICK);
            return true;
        }
        if (menu) {
            toggleMenu();
            return true;
        }
        return false;
    }

    AquaSim sim() { return screen == SCR_PLAY ? sim : null; }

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
        tankH = h - barHeight();
        s = tankH / AquaSim.H;
        look = Math.max(1f, Math.min(2.6f, (w / 1100f) / s));
        pad = 24 * dp;
        float worldW = w / s;
        android.view.WindowInsets wi = getRootWindowInsets();
        if (wi != null) {
            insetL = wi.getSystemWindowInsetLeft();
            insetT = wi.getSystemWindowInsetTop();
            insetR = wi.getSystemWindowInsetRight();
            insetB = wi.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 28 && wi.getDisplayCutout() != null) {
                android.view.DisplayCutout dc = wi.getDisplayCutout();
                insetL = Math.max(insetL, dc.getSafeInsetLeft());
                insetT = Math.max(insetT, dc.getSafeInsetTop());
                insetR = Math.max(insetR, dc.getSafeInsetRight());
                insetB = Math.max(insetB, dc.getSafeInsetBottom());
            }
        }
        if (sim == null || screen != SCR_PLAY) sim = attract(worldW);
        else sim.resize(worldW, look);   // turned mid-level: the tank follows the new shape
        world = -1;
        buildLayers(screen == SCR_PLAY ? sim.world() : 0);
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

    /** The shop is one row; when it does not fit, it scrolls sideways. */
    private int rows() {
        return 1;
    }

    private int barHeight() {
        float row = Math.max(60 * dp, Math.min(84 * dp, h * 0.12f));
        barH = (int) (rows() * row + 6 * dp + insetB);
        return barH;
    }

    /**
     * The shop buttons, right to left (RTL), the chest first. If they fit they are centred; if not, the chest
     * stays on the right and the items scroll under a clip, by shopScroll (0: the first items in view).
     */
    private void layoutShop() {
        float sg = 8 * dp;
        float avail = w - insetL - insetR - 16 * dp;
        float sw = Math.min(250 * dp, (avail - sg * (shopN - 1)) / Math.max(1, shopN));
        float minW = 112 * dp;
        shopOverflow = sw < minW;
        if (shopOverflow) sw = minW;
        shopW = sw;
        float top = tankH + 6 * dp, bot = top + (barH - insetB - 6 * dp) - 6 * dp;
        if (!shopOverflow) {
            shopScroll = 0f;
            shopScrollMax = 0f;
            itemsL = 0f;
            itemsR = w;
            float x0 = insetL + (avail + 16 * dp + sw * shopN + sg * (shopN - 1)) / 2f;
            for (int i = 0; i < shopN; i++) {
                float right = x0 - i * (sw + sg);
                shop[i].set(right - sw, top, right, bot);
            }
            return;
        }
        float right0 = w - insetR - 8 * dp;
        shop[0].set(right0 - sw, top, right0, bot);
        itemsR = right0 - sw - sg;
        itemsL = insetL + 8 * dp;
        float total = (shopN - 1) * (sw + sg) - sg;
        shopScrollMax = Math.max(0f, total - (itemsR - itemsL));
        shopScroll = AquaSim.clamp(shopScroll, 0f, shopScrollMax);
        for (int i = 1; i < shopN; i++) {
            float right = itemsR - (i - 1) * (sw + sg) + shopScroll;
            shop[i].set(right - sw, top, right, bot);
        }
    }

    /** The shop button under a point (only the part of it in view), or -1. */
    private int shopAt(float x, float y) {
        for (int i = 0; i < shopN; i++) {
            if (!shop[i].contains(x, y)) continue;
            if (i > 0 && shopOverflow && (x < itemsL || x > itemsR)) continue;
            return i;
        }
        return -1;
    }

    private void openHelp(int item) {
        helpItem = item;
        helpT = 0f;
        host.sfx(AquaSfx.CLICK);
    }

    boolean helpOpen() { return helpItem > -2; }

    /** Where the mode buttons and the shop buttons are (taps can come before the first draw). */
    private void layoutHud() {
        float size = Math.min(w / 7.5f, tankH * 0.17f);
        float cy = tankH * 0.36f;
        float bw = Math.min(250 * dp, w * 0.4f), bh = Math.min(78 * dp, tankH * 0.16f), gap = 18 * dp;
        float by = Math.min(h - bh - 16 * dp, cy + size * 0.8f);
        float rightL = w / 2f + gap / 2f;
        btnCalm.set(rightL, by, rightL + bw, by + bh);           // RTL: calm on the right
        btnHard.set(w / 2f - gap / 2f - bw, by, w / 2f - gap / 2f, by + bh);
        btnGo.set(w / 2f - bw / 2f, by - bh - gap, w / 2f + bw / 2f, by - gap);   // "המשך" above the modes
        if (save.game != null) {   // with a game to continue the logo moves up a little
            btnCalm.offset(0, gap * 0.5f);
            btnHard.offset(0, gap * 0.5f);
        }
        // the shop: the chest first (right), then the level's items
        shopN = 0;
        shopItem[shopN++] = -1;
        if (sim != null && screen == SCR_PLAY) for (int it : sim.lv().items) if (sim.offers(it)) shopItem[shopN++] = it;
        layoutShop();
        menuBtn.set(w - insetR - 14 * dp - 52 * dp, insetT + 14 * dp, w - insetR - 14 * dp, insetT + 14 * dp + 52 * dp);
        // the map: three worlds side by side (wide) or one under the other (narrow)
        boolean wideMap = w > h;
        // the mode switch under the title: calm on the right, challenge on the left (RTL)
        float segW = Math.min(300 * dp, w * 0.7f), segH = 40 * dp;
        float segTop = insetT + Math.max(46 * dp, h * 0.09f) + 14 * dp;
        modeSeg[0].set(w / 2f, segTop, w / 2f + segW / 2f, segTop + segH);
        modeSeg[1].set(w / 2f - segW / 2f, segTop, w / 2f, segTop + segH);
        // "reset the levels" for the chosen mode, centred under the worlds
        float rbH = 40 * dp, rbW = Math.min(230 * dp, w * 0.6f);
        resetBtn.set(w / 2f - rbW / 2f, h - insetB - 14 * dp - rbH, w / 2f + rbW / 2f, h - insetB - 14 * dp);
        float mt = segTop + segH + 16 * dp, mb = resetBtn.top - 14 * dp;
        float ml = insetL + 20 * dp, mr = w - insetR - 20 * dp;
        for (int wd = 0; wd < 3; wd++) {
            RectF card = new RectF();
            if (wideMap) {
                float cw = (mr - ml - 2 * 16 * dp) / 3f;
                float right = mr - wd * (cw + 16 * dp);   // RTL: the first world on the right
                card.set(right - cw, mt, right, mb);
            } else {
                float ch = (mb - mt - 2 * 14 * dp) / 3f;
                card.set(ml, mt + wd * (ch + 14 * dp), mr, mt + wd * (ch + 14 * dp) + ch);
            }
            worldCard[wd] = card;
            float nr = Math.min(card.width() / 8f, card.height() / (wideMap ? 7f : 3.2f));
            nr = Math.min(nr, 40 * dp);
            for (int k = 0; k < 3; k++) {
                float cx, ny;
                if (wideMap) {
                    cx = card.centerX() + (k == 1 ? -1 : 1) * card.width() * 0.16f;
                    ny = card.top + card.height() * (0.38f + 0.21f * k);
                } else {
                    cx = card.right - card.width() * (0.2f + 0.3f * k);
                    ny = card.top + card.height() * (0.62f + (k == 1 ? -0.1f : 0.08f));
                }
                nodes[wd * 3 + k].set(cx - nr, ny - nr, cx + nr, ny + nr);
            }
        }
    }
    private final RectF[] worldCard = new RectF[3];
    private final RectF[] modeSeg = {new RectF(), new RectF()};
    RectF modeRect(boolean challenge) { return modeSeg[challenge ? 1 : 0]; }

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

    /** Title buttons: a mode opens the map (also used by the tests). */
    void startGame(boolean challenge) {
        save.challenge = challenge;
        host.save(save);
        openMap();
    }

    void openMap() {
        if (screen == SCR_PLAY && sim != null && !sim.won && !sim.lost) save.game = sim.toJson();
        screen = SCR_MAP;
        confirmReset = false;
        title = true;
        titleOutT = -1f;
        menu = false;
        endT = -1f;
        mapT = 0f;
        if (sim == null || sim.level >= 0 && !(sim.money == 0 && sim.chest == 0)) sim = attract(w / s);
        if (world != 0) buildLayers(0);
        host.sfx(AquaSfx.CLICK);
    }

    /** The map's reset, for the chosen mode only: back to level 1, and its level in progress is dropped. */
    void resetLevels() {
        int m = save.challenge ? 1 : 0;
        save.unlocked[m] = 1;
        if (save.game != null && save.game.optBoolean("challenge", false) == save.challenge) save.game = null;
        host.save(save);
        mapT = Math.min(mapT, 0.1f);   // the levels come in again, all but the first locked
    }

    /** Starts level `i` (0-based) in the saved mode. */
    void startLevel(int i) {
        sim = AquaSim.start(w / s, 42 + i, save.challenge, i, look);
        save.game = sim.toJson();
        host.save(save);
        beginPlay();
    }

    /** Back to the level kept in the save ("המשך"). */
    boolean resumeSaved() {
        if (save.game == null) return false;
        AquaSim g = AquaSim.fromJson(save.game, w / s, look, 77);
        if (g == null) {
            save.game = null;
            return false;
        }
        sim = g;
        save.challenge = g.challenge;   // the level goes on in the mode it was started in
        beginPlay();
        return true;
    }

    private void beginPlay() {
        screen = SCR_PLAY;
        confirmReset = false;
        title = false;
        menu = false;
        helpItem = -2;
        shopScroll = 0f;
        endT = sim.won || sim.lost ? 0f : -1f;
        introT = 0f;
        shown = sim.money;
        chestLid = 0f;
        chestShine = 0f;
        pn = 0;
        tankH = h - barHeight();
        s = tankH / AquaSim.H;
        if (w > 0 && s > 0f) {   // the tank always spans the screen it is shown on
            look = Math.max(1f, Math.min(2.6f, (w / 1100f) / s));
            sim.resize(w / s, look);
        }
        layoutHud();
        buildLayers(sim.world());
        host.sfx(AquaSfx.START);
        for (int i = 0; i < 40; i++) spawn(BUBBLE, fx.nextFloat() * w, tankH * (0.6f + fx.nextFloat() * 0.4f), 0, -60 * dp - fx.nextFloat() * 80 * dp, 2.5f, (3 + fx.nextFloat() * 6) * dp, 0);
    }

    boolean onTitle() { return screen != SCR_PLAY; }

    // the three worlds' colours: water (4), sand (3), warm light, kelp back/front, coral pair
    private static final int[][] WATER = {
            {0xFF6FD3CF, 0xFF2A93A8, 0xFF125C78, 0xFF0A3550},
            {0xFF8AD8EC, 0xFF3D9ECF, 0xFF20609E, 0xFF1A3C70},
            {0xFF2D6690, 0xFF17426C, 0xFF0B2244, 0xFF040C1E}};
    private static final int[][] SAND = {
            {0xFFF2D6A2, 0xFFD3AE76, 0xFF9C7446},
            {0xFFF7DEC8, 0xFFE2B496, 0xFFA87A5E},
            {0xFF7A8496, 0xFF545E70, 0xFF2C3444}};
    private static final int[] LIGHT = {0x66FFD7A0, 0x66FFC0D8, 0x2A7DF9FF};
    private static final int[][] KELP = {{0xFF2E6B3E, 0xFF4E9A45}, {0xFF2E6B5E, 0xFF52A88C}, {0xFF1E4656, 0xFF2E6E7A}};
    private static final int[][] REEF = {{0xFFFF8A7A, 0xFFFFB35C}, {0xFFFF7AB8, 0xFFB78CFF}, {0xFF5BC8D8, 0xFF7D6BE0}};

    private void buildLayers(int wd) {
        if (wd == world && far != null && far.getHeight() == tankH) return;   // the tank height changes with the shop's rows
        world = wd;
        int bw = w + (int) (2 * pad);
        Random rnd = new Random(3);
        far = Bitmap.createBitmap(bw, tankH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(far);
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new LinearGradient(0, 0, 0, tankH, WATER[wd],
                new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, bw, tankH, g);
        // warm light from the upper left (the app's warm-glass mood)
        g.setShader(new RadialGradient(bw * 0.22f, -tankH * 0.1f, tankH * 0.9f, LIGHT[wd], LIGHT[wd] & 0x00FFFFFF, Shader.TileMode.CLAMP));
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
            if (i % 2 == 0 || wd == 1) coral(c, g, rnd, cx + rw * 0.1f, base - rh * 0.95f, rw * 0.9f, REEF[wd][i % 2]);
        }
        sand = Bitmap.createBitmap(bw, tankH, Bitmap.Config.ARGB_8888);
        c = new Canvas(sand);
        float top = AquaSim.H * 0.86f * s;
        Path sp = new Path();
        sp.moveTo(0, tankH);
        for (int x = 0; x <= bw; x += 6) sp.lineTo(x, top - 6 * dp + 7 * dp * (float) Math.sin(x * 0.012f) + 4 * dp * (float) Math.sin(x * 0.031f));
        sp.lineTo(bw, tankH);
        sp.close();
        g.setShader(new LinearGradient(0, top - 12 * dp, 0, tankH, SAND[wd],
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
        if (screen == SCR_TITLE) titleT += dt;
        if (screen == SCR_MAP) mapT += dt;
        if (menu) menuT += dt;
        if (confirmReset) confirmT += dt;
        if (introT >= 0f) {
            introT += dt;
            if (introT > 2.6f) introT = -1f;
        }
        boolean dk = host.dark();
        float base = screen == SCR_PLAY && sim.world() == 2 ? 0.55f : 0f;   // the deep is always dim
        darkK += (Math.max(base, dk ? 1f : 0f) - darkK) * Math.min(1f, dt * 0.8f);
        sim.dark = dk;
        if (helpItem > -2) helpT += dt;
        if (!menu && helpItem < -1) sim.step(dt);
        if (endT >= 0f) endT += dt;
        // the chest: opens at the end, bumps on a deposit
        float lidTo = screen == SCR_PLAY && sim.won ? 1f : 0f;
        chestLid += (lidTo - chestLid) * Math.min(1f, dt * 3f);
        chestShine += ((screen == SCR_PLAY && sim.won ? 1f : 0f) - chestShine) * Math.min(1f, dt * 2f);
        chestBump = Math.max(0f, chestBump - dt * 3f);
        if (screen == SCR_PLAY && sim.won && endT >= 0f && endT < 2.2f && fx.nextFloat() < 0.7f) {   // a fountain of gold and confetti
            float cx = sim.chestX() * s, cy = (sim.chestY() - 50f) * s;
            spawn(SPARK, cx, cy, (fx.nextFloat() - 0.5f) * 260 * dp, -(220 + fx.nextFloat() * 260) * dp, 1.4f, (5 + fx.nextFloat() * 6) * dp, 0xFFFFE07A);
            spawn(CONFETTI, fx.nextFloat() * w, -10 * dp, (fx.nextFloat() - 0.5f) * 60 * dp, (80 + fx.nextFloat() * 90) * dp, 4f, (5 + fx.nextFloat() * 5) * dp,
                    CONFETTI_COLORS[fx.nextInt(CONFETTI_COLORS.length)]);
        }
        if (screen == SCR_PLAY && !sim.won && !sim.lost) {
            saveT += dt;
            if (saveT > 10f) {   // autosave
                saveT = 0f;
                save.game = sim.toJson();
                host.save(save);
            }
        }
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
        for (int i = 0; i < press.length; i++) press[i] = Math.max(0f, press[i] - dt * 4f);
        if (screen == SCR_PLAY) shown += (sim.money - shown) * Math.min(1f, dt * 7f);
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
                case CONFETTI:
                    pvx[i] = (float) Math.sin(pl[i] * 3f + pr[i]) * 50 * dp;
                    pr[i] += dt * 5f;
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
                if (fchest[i]) {
                    chestBump = 1f;
                    burst(SPARK, sim.chestX() * s, (sim.chestY() - 60f) * s, 3, 0xFFFFE07A);
                } else {
                    bump = 1f;
                    burst(SPARK, counter.left + counter.height() / 2, counter.centerY(), 5, 0xFFFFE07A);
                }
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
                    alarmKind = e.value;
                    break;
                case AquaSim.EV_HIT:
                    shake = Math.max(shake, 0.5f);
                    burst(INK, x, y, 6, 0xFF1C0C30);
                    burst(SPARK, x, y, 6, 0xFFE6D0FF);
                    spawn(RING, x, y, 0, 0, 0.3f, 50 * dp, 0xFFFFFFFF);
                    break;
                case AquaSim.EV_FLEE:
                    if (e.value < 0) {   // it left on its own (full, or tired): no celebration
                        burst(INK, x, y, 14, 0xFF1C0C30);
                        break;
                    }
                    shake = 1f;
                    flash = 0.6f;
                    burst(INK, x, y, 26, 0xFF1C0C30);
                    burst(SPARK, x, y, 22, 0xFFFFC247);
                    burst(RING, x, y, 3, 0xFFFFFFFF);
                    break;
                case AquaSim.EV_CHOMP:   // an invader took a fish: impossible to miss
                    burst(INK, x, y, 18, 0xFF203040);
                    spawn(RING, x, y, 0, 0, 0.45f, 70 * dp, 0xFFFF4040);
                    floatLabel(x, y - 30 * dp, "נטרף!", -1);
                    shake = Math.max(shake, 0.8f);
                    flash = Math.max(flash, 0.25f);
                    break;
                case AquaSim.EV_DIE:
                    burst(INK, x, y, 8, 0xFF203040);
                    shake = Math.max(shake, 0.4f);
                    break;
                case AquaSim.EV_GIFT:
                    floatLabel(x, y - 40 * dp, "זרזיר במתנה", 999);
                    burst(SPARK, x, y, 14, 0xFFFFE07A);
                    break;
                case AquaSim.EV_SICK:
                    spawn(RING, x, y, 0, 0, 0.5f, 26 * dp, 0xCCF0A030);
                    break;
                case AquaSim.EV_FEAST:   // the spine fish ate a small zarzir
                    for (int i = 0; i < 8; i++) spawn(CRUMB, x, y, (fx.nextFloat() - 0.5f) * 110 * dp, (fx.nextFloat() - 0.8f) * 70 * dp, 0.7f, 2.4f * dp, 0xFFFF9A5C);
                    spawn(RING, x, y, 0, 0, 0.4f, 40 * dp, 0xCCFFD24A);
                    break;
                case AquaSim.EV_BIRTH:
                    burst(RING, x, y, 2, 0xFFFFC0D8);
                    for (int k = 0; k < 8; k++) spawn(BUBBLE, x, y, (fx.nextFloat() - 0.5f) * 50 * dp, -(40 + fx.nextFloat() * 50) * dp, 1.6f, (2 + fx.nextFloat() * 3) * dp, 0);
                    floatLabel(x, y - 30 * dp, "זרזיר נולד", 999);
                    break;
                case AquaSim.EV_PUFF:
                    for (int k = 0; k < 10; k++) spawn(BUBBLE, x, y, (fx.nextFloat() - 0.5f) * 120 * dp, -(20 + fx.nextFloat() * 60) * dp, 1.4f, (2 + fx.nextFloat() * 4) * dp, 0);
                    spawn(RING, x, y, 0, 0, 0.4f, 50 * dp, 0xCCFFE070);
                    break;
                case AquaSim.EV_HEAL:
                    burst(SPARK, x, y, 14, 0xFF9CFFB0);
                    spawn(RING, x, y, 0, 0, 0.5f, 40 * dp, 0xCC9CFFB0);
                    floatLabel(x, y - 34 * dp, "הבריא", 999);
                    break;
                case AquaSim.EV_INTEREST:
                    burst(SPARK, x, y, 8, 0xFFE6D0FF);
                    floatText(x, y, e.value);
                    flyCoin(x, y, AquaSim.GOLD);
                    break;
                case AquaSim.EV_INK:
                    burst(INK, x, y, 20, 0xFF2A1040);
                    break;
                case AquaSim.EV_HELPER:
                    for (int i = 0; i < 12; i++) spawn(DROPLET, x, tankH * 0.03f, (fx.nextFloat() - 0.5f) * 200 * dp, (40 + fx.nextFloat() * 140) * dp, 0.8f, (2 + fx.nextFloat() * 3) * dp, 0xFFE8FFFF);
                    burst(SPARK, x, y, 12, 0xFFFFE07A);
                    break;
                case AquaSim.EV_DENY:
                    if (e.y >= AquaSim.H) break;
                    spawn(RING, x, y, 0, 0, 0.3f, 18 * dp, 0xCCFF6060);
                    break;
                case AquaSim.EV_DEPOSIT:
                    chestBump = 1f;
                    for (int k = 0; k < Math.min(8, 2 + e.value / 40); k++) flyCoin(counter.left + counter.height() / 2, counter.centerY(), AquaSim.GOLD, k * 0.06f);
                    break;
                case AquaSim.EV_WIN:
                    endT = 0f;
                    flash = 0.8f;
                    shake = 0.6f;
                    burst(RING, x, y - 30 * dp, 3, 0xFFFFE07A);
                    save.won(sim.level);
                    save.game = null;
                    host.save(save);
                    break;
                case AquaSim.EV_LOSE:
                    endT = 0f;
                    save.game = null;
                    host.save(save);
                    break;
                case AquaSim.EV_CORAL:
                    burst(RING, x, y, 2, 0xFFFFC0D0);
                    for (int k = 0; k < 12; k++) spawn(BUBBLE, x + (fx.nextFloat() - 0.5f) * 60 * dp, y, 0, -(60 + fx.nextFloat() * 60) * dp, 2f, (2 + fx.nextFloat() * 4) * dp, 0);
                    break;
                case AquaSim.EV_SWIRL:
                    burst(SPARK, x, y, 5, 0xFFBFF6FF);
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
            ts[i] = null;
            tl[i] = 0.0001f;
            return;
        }
    }

    /** A word instead of a number ("זרזיר במתנה"). */
    private void floatLabel(float x, float y, String label, int tone) {
        for (int i = 0; i < NT; i++) {
            if (tl[i] > 0f) continue;
            tx[i] = x;
            ty[i] = y;
            tv[i] = tone;   // 999 gold, -1 red
            ts[i] = label;
            tl[i] = 0.0001f;
            return;
        }
    }
    private final String[] ts = new String[NT];

    private void flyCoin(float x, float y, int kind) {
        flyCoin(x, y, kind, -1f);
    }

    /** A coin flying to the counter (delay < 0) or from the counter into the chest (delay >= 0: starts that much later). */
    private void flyCoin(float x, float y, int kind, float delay) {
        for (int i = 0; i < NF; i++) {
            if (fon[i]) continue;
            fon[i] = true;
            fx0[i] = x;
            fy0[i] = y;
            fl[i] = delay >= 0f ? -delay : 0f;
            fk[i] = kind;
            fchest[i] = delay >= 0f;
            return;
        }
    }
    private final boolean[] fchest = new boolean[NF];

    // ---------------- input ----------------

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                dragX = x;
                dragging = false;
                longFired = false;
                downInBar = screen == SCR_PLAY && !menu && helpItem < -1 && endT < 0f && y >= tankH && !menuBtn.contains(x, y);
                if (!downInBar) {
                    tapAt(x, y);   // the tank reacts at once
                    return true;
                }
                removeCallbacks(longPress);
                postDelayed(longPress, 450);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!downInBar) return true;
                if (!dragging && Math.abs(x - downX) > 10 * dp) {
                    dragging = true;
                    removeCallbacks(longPress);
                }
                if (dragging && shopOverflow) {
                    shopScroll = AquaSim.clamp(shopScroll + (x - dragX), 0f, shopScrollMax);   // RTL: drag right to see more
                    layoutShop();
                }
                dragX = x;
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (downInBar && !dragging && !longFired) tapAt(downX, downY);
                downInBar = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                downInBar = false;
                return true;
            default:
                return true;   // swallow: no long-press edit mode from the tank
        }
    }

    /** Tests: a long press on a shop button. */
    void longPressAt(float x, float y) {
        int i = shopAt(x, y);
        if (i >= 0) openHelp(shopItem[i]);
    }

    /** Tests: a sideways drag over the shop by dx pixels. */
    void dragShop(float dx) {
        if (!shopOverflow) return;
        shopScroll = AquaSim.clamp(shopScroll + dx, 0f, shopScrollMax);
        layoutShop();
    }

    float shopScrollMax() { return shopScrollMax; }

    /** A tap in view pixels (the video test calls this too). */
    void tapAt(float x, float y) {
        if (helpItem > -2) {   // the help card: any tap closes it
            helpItem = -2;
            host.sfx(AquaSfx.CLICK);
            return;
        }
        if (screen == SCR_TITLE) {
            if (save.game != null && btnGo.contains(x, y)) {
                if (!resumeSaved()) layoutHud();
            } else if (btnCalm.contains(x, y)) startGame(false);
            else if (btnHard.contains(x, y)) startGame(true);
            return;
        }
        if (confirmReset) {   // the reset question takes every tap until it is answered
            int b = cardHit(x, y);
            if (b == 0) resetLevels();
            if (b >= 0) confirmReset = false;
            return;
        }
        if (menuBtn.contains(x, y) && endT < 0f) {
            toggleMenu();
            return;
        }
        if (menu) {
            int b = cardHit(x, y);
            if (b == 0) toggleMenu();
            else if (b == 1) openMap();
            else if (b == 2) {
                host.setSound(!host.soundOn());
                host.sfx(AquaSfx.CLICK);
            } else if (b == 3) {
                host.setMusic(!host.musicOn());
                host.sfx(AquaSfx.CLICK);
            } else if (b == 4) host.exit();
            return;
        }
        if (screen == SCR_MAP) {
            if (resetBtn.contains(x, y)) {
                confirmReset = true;
                confirmT = 0f;
                host.sfx(AquaSfx.CLICK);
                return;
            }
            for (int m = 0; m < 2; m++) {
                if (modeSeg[m].contains(x, y)) {
                    if (save.challenge != (m == 1)) {
                        save.challenge = m == 1;
                        host.save(save);
                        mapT = Math.min(mapT, 0.1f);   // the levels come in again, in the other mode
                    }
                    host.sfx(AquaSfx.CLICK);
                    return;
                }
            }
            for (int i = 0; i < nodes.length; i++) {
                if (nodes[i].contains(x, y)) {
                    if (i < save.unlocked()) startLevel(i);
                    else host.sfx(AquaSfx.DENY);
                    return;
                }
            }
            return;
        }
        if (endT >= 0f) {   // the end card
            if (endT < 1.2f) return;
            int b = cardHit(x, y);
            if (b < 0) return;
            if (sim.won) {
                boolean last = sim.level >= AquaSim.LEVELS.length - 1;
                if (b == 0 && !last) startLevel(sim.level + 1);
                else openMap();
            } else {
                if (b == 0) startLevel(sim.level);
                else openMap();
            }
            return;
        }
        int si = shopAt(x, y);
        if (si >= 0) {
            int item = shopItem[si];
            RectF q = shop[si];
            if (x < q.left + q.height() * 0.42f && y < q.top + q.height() * 0.42f) {   // the "?" corner
                openHelp(item);
                return;
            }
            press[si] = 1f;
            if (item < 0) sim.deposit();
            else if (sim.buy(item) && !AquaSim.isFishItem(item)) burst(SPARK, q.centerX(), q.centerY(), 10, 0xFFFFE07A);
            return;
        }
        if (y >= tankH) return;
        if (y < tankH) sim.tap(x / s, y / s);
    }

    private int cardHit(float x, float y) {
        for (int i = 0; i < cardN; i++) if (cardBtn[i].contains(x, y)) {
            host.sfx(AquaSfx.CLICK);
            return i;
        }
        return -1;
    }

    /** Screen position of a world point (tests aim their taps with it). */
    float screenX(float wx) { return wx * s; }
    float screenY(float wy) { return wy * s; }
    RectF shopRect(int i) { return shop[i]; }
    /** The shop button for an item (or -1 for the chest), for the tests. */
    RectF shopFor(int item) {
        for (int i = 0; i < shopN; i++) {
            if (shopItem[i] != item) continue;
            if (i > 0 && shopOverflow) {   // scroll it into view
                RectF q = shop[i];
                if (q.left < itemsL) shopScroll += itemsL - q.left;
                else if (q.right > itemsR) shopScroll -= q.right - itemsR;
                shopScroll = AquaSim.clamp(shopScroll, 0f, shopScrollMax);
                layoutShop();
            }
            return shop[i];
        }
        return null;
    }
    RectF nodeRect(int level) { return nodes[level]; }
    RectF menuRect() { return menuBtn; }
    RectF cardRect(int i) { return cardBtn[i]; }
    RectF goRect() { return btnGo; }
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
        drawCorals(c);
        drawPellets(c);
        drawCoins(c);
        drawFish(c);
        drawHelpers(c);
        drawTargetMark(c);
        drawInvader(c);
        drawKelp(c, false);
        if (screen == SCR_PLAY) drawChest(c);   // in front of the kelp: its ring must be readable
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
        if (screen != SCR_PLAY && tankH < h) {   // no shop on the title and the map: the sand goes on to the bottom
            p.setShader(new LinearGradient(0, tankH, 0, h, SAND[world][1], SAND[world][2], Shader.TileMode.CLAMP));
            p.setAlpha(255);
            c.drawRect(0, tankH, w, h, p);
            p.setShader(null);
            p.setColor(0xFF02101A);
            p.setAlpha(70);
            c.drawRect(0, tankH, w, h, p);
        }
        drawFloatTexts(c);
        if (screen == SCR_PLAY) {
            drawBar(c);
            drawCounter(c);
            drawFlyingCoins(c);
            if (alarmT >= 0f) drawAlarmBanner(c);
            if (introT >= 0f && endT < 0f) drawIntro(c);
            drawConfettiTop(c);
            if (endT >= 0f) drawEnd(c);
        }
        if (screen == SCR_TITLE) drawTitle(c);
        if (screen == SCR_MAP) drawMap(c);
        if (screen == SCR_MAP && confirmReset) {
            String mode = save.challenge ? "מצב אתגר" : "מצב רגוע";
            card(c, Math.min(1f, confirmT / 0.25f), "לאפס את השלבים?", mode + ": כל השלבים ננעלים וחוזרים לשלב 1",
                    new String[]{"איפוס", "ביטול"}, new int[]{0xFFB33A3A, 0xFF2E7C9C});
        }
        if (screen != SCR_TITLE && endT < 0f) drawMenuButton(c);
        if (menu) drawMenu(c);
        if (helpItem > -2 && screen == SCR_PLAY) drawHelp(c);
    }

    /** What a shop item does: its picture, name and price, the text wrapped to the card, and "הבנתי". */
    private void drawHelp(Canvas c) {
        float k = Math.min(1f, helpT / 0.22f);
        int item = helpItem;
        p.setShader(null);
        p.setColor(0xFF020A12);
        p.setAlpha((int) (150 * k));
        c.drawRect(0, 0, w, h, p);
        float cw = Math.min(460 * dp, w - insetL - insetR - 40 * dp);
        String body = item < 0 ? AquaSim.CHEST_DESC : AquaSim.ITEM_DESC[item];
        float fs = Math.min(17 * dp, Math.max(12 * dp, h * 0.03f));
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setTextSize(fs);
        java.util.List<String> lines = wrap(body, cw - 48 * dp);
        float icon = Math.min(64 * dp, h * 0.11f);
        float bh = Math.min(52 * dp, h * 0.085f);
        float ch = 24 * dp + icon + 16 * dp + 34 * dp + 26 * dp + lines.size() * fs * 1.45f + 16 * dp + bh + 20 * dp;
        ch = Math.min(ch, h - insetT - insetB - 16 * dp);
        float cx = w / 2f, cy = h / 2f;
        float pop = k < 1f ? 0.7f + 0.3f * k + (float) Math.sin(k * Math.PI) * 0.08f : 1f;
        c.save();
        c.scale(pop, pop, cx, cy);
        r.set(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2);
        p.setColor(0xF0123548);
        p.setAlpha((int) (240 * k));
        c.drawRoundRect(r, 26 * dp, 26 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f * dp);
        p.setColor(0x88FFE3A0);
        p.setAlpha((int) (200 * k));
        c.drawRoundRect(r, 26 * dp, 26 * dp, p);
        p.setStyle(Paint.Style.FILL);
        float y = r.top + 24 * dp + icon / 2f;
        c.save();
        c.translate(cx, y);
        drawItemIcon(c, item, icon, (int) (255 * k), 0);
        c.restore();
        y += icon / 2f + 16 * dp + 24 * dp;
        String title = item < 0 ? "תיבת האוצר" : AquaSim.ITEM_NAME[item];
        text.setColor(0xFFFFFFFF);
        text.setAlpha((int) (255 * k));
        text.setTextSize(Math.min(26 * dp, cw / 12f));
        c.drawText(title, cx, y, text);
        y += 26 * dp;
        if (item >= 0) {
            text.setColor(0xFFFFD66B);
            text.setAlpha((int) (255 * k));
            text.setTextSize(15 * dp);
            String price = "\u2066" + sim.price(item) + "\u2069 ●" + (AquaSim.isHelperItem(item) ? "  ·  עוזר" : AquaSim.isFishItem(item) ? "  ·  דג" : "  ·  שדרוג");
            c.drawText(price, cx, y, text);
        }
        y += fs * 1.6f;
        text.setColor(0xFFDCF2F6);
        text.setAlpha((int) (255 * k));
        text.setTextSize(fs);
        for (String line : lines) {
            if (y > r.bottom - bh - 24 * dp) break;
            c.drawText(line, cx, y, text);
            y += fs * 1.45f;
        }
        helpBtn.set(cx - cw / 2 + 24 * dp, r.bottom - 20 * dp - bh, cx + cw / 2 - 24 * dp, r.bottom - 20 * dp);
        p.setColor(0xFF2E9C8A);
        p.setAlpha((int) (235 * k));
        c.drawRoundRect(helpBtn, bh / 2, bh / 2, p);
        text.setColor(0xFFFFFFFF);
        text.setAlpha((int) (255 * k));
        text.setTextSize(bh * 0.38f);
        c.drawText("הבנתי", helpBtn.centerX(), helpBtn.centerY() + bh * 0.13f, text);
        c.restore();
    }

    /** Words into lines no wider than `max` at the text paint's size. */
    private java.util.List<String> wrap(String s, float max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String tryLine = line.length() == 0 ? word : line + " " + word;
            if (text.measureText(tryLine) > max && line.length() > 0) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(tryLine);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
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
            p.setColor(KELP[Math.max(0, world)][isBack ? 0 : 1]);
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
            // hungry: a light grey; sick: pale green, deeper as death comes near
            float hunger = f.sick > 0f ? 0.4f + 0.6f * f.sick : f.hungry() ? 0.3f : 0f;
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
            float tilt = (float) Math.toDegrees(Math.atan2(f.vy, Math.max(20f, Math.abs(f.vx)))) * (f.kind == AquaSim.SEAHORSE ? 0.15f : 0.45f);
            tilt += f.sick * 28f;   // a sick fish swims nose down
            if (f.dieT >= 0f) tilt = 180f * Math.min(1f, f.dieT / 0.8f);
            float face = Math.abs(f.face) < 0.1f ? Math.copySign(0.1f, f.face) : f.face;
            c.rotate(tilt * Math.signum(face));
            c.scale(face * size * grow, size * grow);
            if (f.kind == AquaSim.LANTERN) {
                art.lantern(c, f.phase, sp, hunger, f.gulp, blink, lookX, lookY, darkK, t, a);
            } else if (f.kind == AquaSim.SPINE) {
                art.spineFish(c, f.phase, sp, hunger, f.gulp, blink, lookX, lookY, a);
            } else if (f.kind == AquaSim.SEAHORSE) {
                art.seahorse(c, f.phase, hunger, f.gulp, blink, lookX, lookY, a);
            } else {
                art.zarzir(c, f.phase, sp, hunger, f.gulp, blink, lookX, lookY, a);
            }
            c.restore();
            if (f.sick > 0f && f.dieT < 0f) drawSickMark(c, f.x * s, f.y * s - size * 0.62f, size, f.sick, f.phase);
            if (f.grow > 0.6f) {
                c.save();
                c.translate(f.x * s, f.y * s);
                c.scale(size * 1.3f, size * 1.3f);
                art.softGlow(c, (int) (200 * (f.grow - 0.6f) / 0.4f));
                c.restore();
            }
        }
    }

    /** The helpers: puffer, octopus, turtle and clam (no hunger, they never die). */
    private void drawHelpers(Canvas c) {
        AquaSim.Invader v = sim.invader;
        boolean fight = v != null && v.alive && !v.fleeing();
        for (AquaSim.Helper hp : sim.helpers) {
            float blink = ((t + hp.phase) % 3.7f) < 0.13f ? 1f : 0f;
            float face = Math.abs(hp.face) < 0.1f ? Math.copySign(0.1f, hp.face) : hp.face;
            c.save();
            c.translate(hp.x * s, hp.y * s + (hp.kind == AquaSim.CLAM ? 0f : (float) Math.sin(hp.phase * 0.7f) * 4 * dp));
            switch (hp.kind) {
                case AquaSim.PUFFER: {
                    float size = 62f * 0.95f * sim.look * s;
                    c.scale(face * size, size);
                    art.puffer(c, hp.phase, hp.puff, blink, 255);
                    break;
                }
                case AquaSim.OCTOPUS: {
                    float size = 62f * 1.1f * sim.look * s;
                    c.scale(size, size);
                    art.octopus(c, t + hp.phase, fight ? 1f : 0f, blink, 255);
                    break;
                }
                case AquaSim.TURTLE: {
                    float size = 62f * 1.25f * sim.look * s;
                    c.rotate((float) Math.toDegrees(Math.atan2(hp.vy, Math.max(30f, Math.abs(hp.vx)))) * 0.3f * Math.signum(face));
                    c.scale(face * size, size);
                    art.turtle(c, hp.phase, blink, 255);
                    break;
                }
                default: {
                    float size = 62f * 1.05f * sim.look * s;
                    c.scale(size, size);
                    art.clam(c, 0.12f + 0.88f * hp.puff, t, 255);
                }
            }
            c.restore();
        }
    }

    /** A small pulsing warning above a sick fish: feed me. Faster as it gets worse. */
    private void drawSickMark(Canvas c, float x, float y, float size, float sick, float phase) {
        float rr = Math.max(9 * dp, size * 0.13f);
        float pulse = 1f + 0.12f * (float) Math.sin(t * (5f + 6f * sick) + phase);
        y += (float) Math.sin(t * 2.2f + phase) * 3 * dp;
        int a = (int) (255 * Math.min(1f, sick * 4f));
        p.setShader(null);
        p.setColor(sick > 0.6f ? 0xFFE04848 : 0xFFF0A030);
        p.setAlpha(a);
        c.drawCircle(x, y, rr * pulse, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * dp);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(a);
        c.drawCircle(x, y, rr * pulse, p);
        p.setStyle(Paint.Style.FILL);
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFFFFF);
        text.setAlpha(a);
        text.setTextSize(rr * 1.5f);
        c.drawText("!", x, y + rr * 0.52f, text);
    }

    private void drawLanternLights(Canvas c) {
        // in the dark, the lanterns light the water around them
        for (AquaSim.Fish f : sim.fish) {
            if (!f.alive || f.kind != AquaSim.LANTERN) continue;
            float size = f.size() * s;
            c.save();
            c.translate(f.x * s + f.face * size * 0.6f, f.y * s - size * 0.36f);
            c.scale(size * 2.1f, size * 2.1f);
            art.softGlow(c, (int) (darkK * 85));
            c.restore();
        }
    }

    /** The fish the shadow is hunting: a pulsing red ring, so the player knows whom to save. */
    private void drawTargetMark(Canvas c) {
        AquaSim.Invader v = sim.invader;
        if (screen != SCR_PLAY || v == null || !v.hunting() || v.target == null || !v.target.alive) return;
        AquaSim.Fish f = v.target;
        float rr = f.size() * s * 0.75f * (1f + 0.12f * (float) Math.sin(t * 12f));
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * dp);
        p.setColor(0xFFFF4848);
        p.setAlpha((int) (170 + 80 * Math.sin(t * 12f)));
        c.drawCircle(f.x * s, f.y * s, rr, p);
        p.setStrokeWidth(1.5f * dp);
        p.setAlpha(110);
        c.drawCircle(f.x * s, f.y * s, rr * 1.3f, p);
        p.setStyle(Paint.Style.FILL);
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
        if (v.kind == AquaSim.WHIRL) {
            c.save();
            c.translate(v.x * s, v.y * s);
            float ws = size * 1.6f * (1f - flee) * (0.3f + 0.7f * in);
            c.scale(ws, ws);
            art.whirl(c, t, v.spin, v.hp / (float) v.maxHp, hit, a);
            c.restore();
            return;
        }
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
                case CONFETTI:
                    break;   // drawn above the HUD (drawConfettiTop)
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
        c.drawText(alarmKind == AquaSim.WHIRL ? "מערבולת!" : "פולש בדרך!", w / 2f, cy + 12 * dp * throb, text);
        text.setLetterSpacing(0f);
    }

    private void drawBar(Canvas c) {
        float slide = introT >= 0f ? barH * (float) Math.pow(Math.max(0f, 1f - introT / 0.6f), 3) : 0f;   // slides up as a level starts
        p.setShader(null);   // an opaque floor: the game is over the tray, nothing may show through
        p.setColor(0xFF051520);
        c.drawRect(0, tankH, w, h, p);
        c.save();
        c.translate(0, slide);
        p.setShader(barShader);
        p.setAlpha(255);
        c.drawRect(0, tankH, w, h, p);
        p.setShader(null);
        p.setColor(0x55FFFFFF);
        c.drawRect(0, tankH, w, tankH + 1.5f * dp, p);
        drawShopButton(c, 0, shopItem[0], shop[0].left, shop[0].top, shop[0].right, shop[0].bottom);
        c.save();
        if (shopOverflow) c.clipRect(itemsL, tankH, itemsR, h);
        for (int i = 1; i < shopN; i++) {
            if (shop[i].right < itemsL - 4 * dp || shop[i].left > itemsR + 4 * dp) continue;
            drawShopButton(c, i, shopItem[i], shop[i].left, shop[i].top, shop[i].right, shop[i].bottom);
        }
        c.restore();
        if (shopOverflow) {   // more items that way: a fade and a chevron at that edge
            if (shopScroll < shopScrollMax - 1f) drawShopEdge(c, itemsL, -1);
            if (shopScroll > 1f) drawShopEdge(c, itemsR, 1);
        }
        c.restore();
    }

    /** A fade at a scrolling edge of the shop, with a chevron pointing out (dir -1: left, 1: right). */
    private void drawShopEdge(Canvas c, float x, int dir) {
        float fw = 34 * dp, top = shop[0].top, bot = shop[0].bottom;
        p.setShader(new LinearGradient(x, 0, x - dir * fw, 0, 0xF00A2230, 0x000A2230, Shader.TileMode.CLAMP));
        p.setAlpha(255);
        c.drawRect(Math.min(x, x - dir * fw), top - 4 * dp, Math.max(x, x - dir * fw), bot + 4 * dp, p);
        p.setShader(null);
        float cx = x - dir * 12 * dp, cy = (top + bot) / 2f, hw = 7 * dp;
        float nudge = (float) Math.sin(t * 4f) * 2 * dp * dir;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(3 * dp);
        p.setColor(0xFFFFE3A0);
        c.drawLine(cx + nudge - dir * hw * 0.3f, cy - hw, cx + nudge + dir * hw * 0.5f, cy, p);
        c.drawLine(cx + nudge + dir * hw * 0.5f, cy, cx + nudge - dir * hw * 0.3f, cy + hw, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawShopButton(Canvas c, int i, int item, float l, float tp, float rt, float bt) {
        boolean isChest = item < 0;
        boolean can = isChest ? sim.money > 0 && !sim.won : sim.canBuy(item);
        float pr = press[i];
        float sc = 1f - 0.08f * (float) Math.sin(pr * Math.PI);
        float cx = (l + rt) / 2f, cy = (tp + bt) / 2f;
        c.save();
        c.scale(sc, sc, cx, cy);
        int a = can ? 255 : 120;
        r.set(l, tp, rt, bt);
        p.setShader(null);
        p.setColor(isChest ? 0x40FFC247 : can ? 0x33FFFFFF : 0x18FFFFFF);
        c.drawRoundRect(r, 16 * dp, 16 * dp, p);
        if (isChest) {   // the chest's progress fills the button from the right
            float k = Math.min(1f, sim.chest / (float) sim.goal());
            c.save();
            c.clipRect(rt - (rt - l) * k, tp, rt, bt);
            p.setColor(0x66FFC247);
            c.drawRoundRect(r, 16 * dp, 16 * dp, p);
            c.restore();
        }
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
        float ix = rt - icon * 0.75f - 6 * dp, iy = cy;
        c.save();
        c.translate(ix, iy);
        drawItemIcon(c, item, icon, a, i);
        c.restore();
        String name, price;
        if (isChest) {
            name = "לתיבה";
            price = "\u2066" + sim.chest + "/" + sim.goal() + "\u2069";
        } else {
            name = AquaSim.ITEM_NAME[item];
            if (item == AquaSim.BUY_FOOD) name += " \u2066" + sim.food + "/" + AquaSim.FOOD_MAX + "\u2069";
            if (item == AquaSim.BUY_NET) name += " \u2066" + sim.net + "/" + AquaSim.NET_MAX + "\u2069";
            price = sim.maxed(item) ? (AquaSim.isFishItem(item) ? "האקווריום מלא" : item == AquaSim.BUY_CURRENT || AquaSim.isHelperItem(item) ? "פועל" : "מקסימום")
                    : "\u2066" + sim.price(item) + "\u2069 ●";
        }
        float qr = Math.max(8 * dp, Math.min(11 * dp, bh * 0.14f));   // the "?" badge, top left
        float room = (rt - l) - icon * 1.5f - 18 * dp - qr * 1.4f;
        float tx0 = l + 8 * dp + qr * 1.4f + room / 2f;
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
        while (text.getTextSize() > 8 * dp && text.measureText(price) > room) text.setTextSize(text.getTextSize() * 0.92f);
        c.drawText(price, tx0, cy + bh * 0.28f, text);
        // the "?" badge in the top-left corner: tap it (or hold the button) for what the item does
        float qx = l + qr + 4 * dp, qy = tp + qr + 4 * dp;
        p.setShader(null);
        p.setColor(0xCC0A2230);
        c.drawCircle(qx, qy, qr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f * dp);
        p.setColor(0xAAFFE3A0);
        c.drawCircle(qx, qy, qr, p);
        p.setStyle(Paint.Style.FILL);
        text.setColor(0xFFFFE3A0);
        text.setAlpha(255);
        text.setTextSize(qr * 1.4f);
        c.drawText("?", qx, qy + qr * 0.5f, text);
        c.restore();
    }

    /** The little picture on a shop button, centred at (0,0), about `size` across. */
    private void drawItemIcon(Canvas c, int item, float size, int a, int i) {
        float bob = (float) Math.sin(t * 2f + i) * 2 * dp;
        switch (item) {
            case -1:
                c.translate(0, size * 0.38f + (chestBump > 0f ? -chestBump * 4 * dp : 0f));
                c.scale(size * 0.85f, size * 0.85f);
                art.chest(c, 0f, 0f, 0f, t, a);
                break;
            case AquaSim.BUY_FOOD:
                for (int k = 0; k < 3; k++) {
                    c.save();
                    c.translate((k - 1) * size * 0.22f, (k == 1 ? -1 : 1) * size * 0.12f);
                    c.scale(size * 0.13f, size * 0.13f);
                    art.pellet(c, a);
                    c.restore();
                }
                break;
            case AquaSim.BUY_CORAL:
                c.translate(0, size * 0.45f);
                c.scale(size * 0.9f, size * 0.9f);
                art.coral(c, t, 1, 3, 0f, a);
                break;
            case AquaSim.BUY_NET: {
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.6f * dp);
                p.setColor(0xFFE8FFFF);
                p.setAlpha(a);
                float rr = size * 0.42f;
                c.rotate(-20f + bob);
                c.drawCircle(0, -rr * 0.2f, rr, p);
                c.save();
                path.rewind();
                path.addCircle(0, -rr * 0.2f, rr, Path.Direction.CW);
                c.clipPath(path);
                for (int k = -3; k <= 3; k++) {
                    c.drawLine(k * rr * 0.3f, -rr * 1.3f, k * rr * 0.3f, rr, p);
                    c.drawLine(-rr, k * rr * 0.3f - rr * 0.2f, rr, k * rr * 0.3f - rr * 0.2f, p);
                }
                c.restore();
                p.setStrokeWidth(3 * dp);
                p.setColor(0xFFC98A3A);
                p.setAlpha(a);
                c.drawLine(0, rr * 0.8f, 0, rr * 1.6f, p);
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case AquaSim.BUY_CURRENT: {
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(2.4f * dp);
                p.setColor(0xFFBFF6FF);
                p.setAlpha(a);
                for (int k = 0; k < 3; k++) {
                    float y = (k - 1) * size * 0.26f;
                    float ph = t * 4f + k;
                    path.rewind();
                    path.moveTo(size * 0.45f, y);
                    path.cubicTo(size * 0.15f, y - size * 0.15f * (float) Math.sin(ph), -size * 0.15f, y + size * 0.15f * (float) Math.sin(ph),
                            -size * 0.45f, y);
                    c.drawPath(path, p);
                    c.drawLine(-size * 0.45f, y, -size * 0.32f, y - size * 0.1f, p);
                    c.drawLine(-size * 0.45f, y, -size * 0.32f, y + size * 0.1f, p);
                }
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case AquaSim.BUY_PUFFER:
                c.translate(0, bob);
                c.scale(-size * 1.15f, size * 1.15f);
                art.puffer(c, t * 4f, 0.5f + 0.5f * (float) Math.sin(t * 1.5f), 0f, a);
                break;
            case AquaSim.BUY_OCTOPUS:
                c.translate(0, bob + size * 0.1f);
                c.scale(size, size);
                art.octopus(c, t, 0f, 0f, a);
                break;
            case AquaSim.BUY_TURTLE:
                c.translate(0, bob + size * 0.05f);
                c.scale(-size * 1.05f, size * 1.05f);
                art.turtle(c, t * 3f, 0f, a);
                break;
            case AquaSim.BUY_CLAM:
                c.translate(0, size * 0.1f);
                c.scale(size, size);
                art.clam(c, 0.3f + 0.3f * (float) Math.sin(t * 1.3f), t, a);
                break;
            case AquaSim.BUY_SEAHORSE:
                c.translate(0, bob + size * 0.05f);
                c.scale(-size * 0.95f, size * 0.95f);
                art.seahorse(c, t * 3f, 0f, 0f, 0f, 1f, 0f, a);
                break;
            case AquaSim.BUY_SPINE:
                c.translate(0, bob);
                c.scale(-size, size);
                art.spineFish(c, t * 6f, 60f, 0f, 0f, 0f, 1f, 0f, a);
                break;
            default:
                c.translate(0, bob);
                c.scale(-size, size);   // facing left, toward the label
                if (item == AquaSim.BUY_LANTERN) art.lantern(c, t * 5f, 40f, 0f, 0f, 0f, 1f, 0f, 0.6f, t, a);
                else art.zarzir(c, t * 6f, 60f, 0f, 0f, 0f, 1f, 0f, a);
        }
    }

    private void drawCounter(Canvas c) {
        float out = introT >= 0f ? (float) Math.pow(Math.max(0f, 1f - introT / 0.6f), 3) : 0f;
        float hgt = 44 * dp, left = insetL + 14 * dp, top = insetT + 18 * dp - out * 90 * dp;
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
        } else if (sim.money < AquaSim.FOOD_COST) {   // calm mode, broke: food costs nothing, so the game never gets stuck
            text.setTextSize(13 * dp);
            text.setColor(0xFFB8F0E0);
            c.drawText("מזון חינם", counter.centerX(), counter.bottom + 18 * dp, text);
        }
        c.restore();
    }

    private void drawFlyingCoins(Canvas c) {
        for (int i = 0; i < NF; i++) {
            if (!fon[i] || fl[i] < 0f) continue;
            float ex = counter.left + counter.height() / 2, ey = counter.centerY();
            if (fchest[i]) {
                ex = sim.chestX() * s;
                ey = (sim.chestY() - 50f) * s;
            }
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
            String v = ts[i] != null ? ts[i] : "⁦+" + tv[i] + "⁩";
            float y = ty[i] - 40 * dp * k - 18 * dp;
            c.drawText(v, tx[i] + 1.5f * dp, y + 1.5f * dp, text);
            text.setColor(tv[i] < 0 ? 0xFFFF6060 : tv[i] >= 120 ? 0xFFFFE36B : 0xFFFFFFFF);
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
        // the two modes, and "continue" when a level is in progress
        if (save.game != null) {
            AquaSim.Level lv = AquaSim.LEVELS[Math.max(0, Math.min(8, save.game.optInt("level", 0)))];
            modeButton(c, btnGo, "המשך משחק", "שלב " + (save.game.optInt("level", 0) + 1) + " · " + AquaSim.WORLD_NAME[lv.world], 0xFFD08A1E, titleT - 1.05f, out);
        }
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
        while (text.getTextSize() > 8 * dp && text.measureText(sub) > b.width() - b.height() * 0.7f) text.setTextSize(text.getTextSize() * 0.92f);   // clear of the round ends
        text.setAlpha(a * 210 / 255);
        c.drawText(sub, b.centerX(), b.centerY() + b.height() * 0.28f, text);
        c.restore();
    }

    // ---------------- levels: chest, corals, intro, end, map, menu ----------------

    private void drawCorals(Canvas c) {
        for (AquaSim.Coral k : sim.corals) {
            float size = 150f * s * look;
            c.save();
            c.translate(k.x * s, AquaSim.H * 0.875f * s);
            c.scale(size, size);
            art.coral(c, t, k.stage, k.seed, k.grow, 255);
            c.restore();
            if (k.stage == 2 && k.pearlT > 20f) {   // a pearl is coming: a soft glow at the base
                c.save();
                c.translate(k.x * s, (AquaSim.H * 0.875f - 30f) * s);
                c.scale(40 * s * look, 40 * s * look);
                art.softGlow(c, (int) (120 * (k.pearlT - 20f) / 5f));
                c.restore();
            }
        }
    }

    private void drawChest(Canvas c) {
        float size = 120f * s * look;
        float x = sim.chestX() * s, y = sim.chestY() * s;
        float bumpY = chestBump > 0f ? (float) Math.sin(chestBump * Math.PI) * 6 * dp : 0f;
        c.save();
        c.translate(x, y - bumpY);
        float sq = 1f + 0.08f * chestBump;
        c.scale(size * sq, size / sq);
        art.chest(c, chestLid, Math.min(1f, sim.chest / (float) sim.goal()), chestShine, t, 255);
        c.restore();
        // the goal above it, with a ring that fills
        float k = Math.min(1f, sim.chest / (float) sim.goal());
        float rr = 22 * dp, cy = y - size * 0.9f - rr;
        p.setShader(null);
        p.setColor(0x88062030);
        c.drawCircle(x, cy, rr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * dp);
        p.setColor(0x44FFFFFF);
        c.drawCircle(x, cy, rr - 2 * dp, p);
        p.setColor(0xFFFFC247);
        r.set(x - rr + 2 * dp, cy - rr + 2 * dp, x + rr - 2 * dp, cy + rr - 2 * dp);
        c.drawArc(r, -90f, 360f * k, false, p);
        p.setStyle(Paint.Style.FILL);
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFFFFF);
        text.setTextSize(13 * dp);
        c.drawText(Math.round(k * 100) + "%", x, cy + 4.5f * dp, text);
    }

    /** "שלב 4 · שונית" sweeps in when a level starts. */
    private void drawIntro(Canvas c) {
        float in = Math.min(1f, introT / 0.5f), out = introT > 2f ? Math.min(1f, (introT - 2f) / 0.6f) : 0f;
        float e = 1f - (float) Math.pow(1f - in, 3);
        float y = tankH * 0.36f;
        float x = w / 2f + (1f - e) * w * 0.6f - out * w * 0.6f;
        text.setShader(null);
        text.setLetterSpacing(0.04f);
        text.setTextSize(Math.min(46 * dp, w / 12f));
        text.setColor(0xAA02101A);
        String a = "שלב " + (sim.level + 1);
        c.drawText(a, x + 2 * dp, y + 3 * dp, text);
        text.setColor(0xFFFFFFFF);
        c.drawText(a, x, y, text);
        text.setTextSize(Math.min(24 * dp, w / 22f));
        text.setColor(0xFFFFE6A0);
        String b = AquaSim.WORLD_NAME[sim.world()] + " · למלא את התיבה ב-⁦" + sim.goal() + "⁩ ●";
        c.drawText(b, w / 2f - (1f - e) * w * 0.6f + out * w * 0.6f, y + 38 * dp, text);
        text.setLetterSpacing(0f);
    }

    private void drawConfettiTop(Canvas c) {
        for (int i = 0; i < pn; i++) {
            if (pk[i] != CONFETTI) continue;
            float life = pl[i] / pm[i];
            c.save();
            c.translate(px[i], py[i]);
            c.rotate((float) Math.toDegrees(pr[i]));
            c.scale(1f, (float) Math.cos(pr[i] * 1.7f));
            p.setShader(null);
            p.setColor(pc[i]);
            p.setAlpha((int) (255 * Math.min(1f, (1f - life) * 3f)));
            c.drawRect(-ps[i] / 2, -ps[i] * 0.3f, ps[i] / 2, ps[i] * 0.3f, p);
            c.restore();
        }
    }

    /** The end of a level: won (the chest opens, gold and confetti, then a card) or lost. */
    private void drawEnd(Canvas c) {
        float k = Math.max(0f, Math.min(1f, (endT - 1.0f) / 0.5f));
        if (k <= 0f) return;
        if (sim.won) {
            boolean last = sim.level >= AquaSim.LEVELS.length - 1;
            String title = last ? "סיימתם את כל השלבים!" : "השלב הושלם!";
            String sub = "שלב " + (sim.level + 1) + " · " + AquaSim.WORLD_NAME[sim.world()] + " · התיבה מלאה";
            card(c, k, title, sub, last ? new String[]{"למפה"} : new String[]{"לשלב הבא", "למפה"},
                    last ? new int[]{0xFF2E9C8A} : new int[]{0xFFD08A1E, 0xFF2E7C9C});
        } else {
            card(c, k, "האקווריום התרוקן", "כל הדגים נעלמו. אפשר לנסות שוב", new String[]{"נסו שוב", "למפה"}, new int[]{0xFFD08A1E, 0xFF2E7C9C});
        }
    }

    private void drawMenuButton(Canvas c) {
        float pulse = menu ? 1f : 1f + 0.03f * (float) Math.sin(t * 2f);
        c.save();
        c.scale(pulse, pulse, menuBtn.centerX(), menuBtn.centerY());
        p.setShader(null);
        p.setColor(0x88062030);
        c.drawRoundRect(menuBtn, menuBtn.height() / 2, menuBtn.height() / 2, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(0x88FFE3A0);
        c.drawRoundRect(menuBtn, menuBtn.height() / 2, menuBtn.height() / 2, p);
        p.setStrokeWidth(3 * dp);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFFFFFFFF);
        float cx = menuBtn.centerX(), cy = menuBtn.centerY(), hw = menuBtn.width() * 0.22f;
        if (menu) {   // an X while open
            c.drawLine(cx - hw, cy - hw, cx + hw, cy + hw, p);
            c.drawLine(cx - hw, cy + hw, cx + hw, cy - hw, p);
        } else {
            for (int k = -1; k <= 1; k++) c.drawLine(cx - hw, cy + k * hw * 0.75f, cx + hw, cy + k * hw * 0.75f, p);
        }
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private void drawMenu(Canvas c) {
        float k = Math.min(1f, menuT / 0.25f);
        card(c, k, "המשחק מושהה", screen == SCR_PLAY ? "שלב " + (sim.level + 1) + " · " + AquaSim.WORLD_NAME[sim.world()] + (save.challenge ? " · מצב אתגר" : " · מצב רגוע") : "מפת השלבים",
                new String[]{"המשך", "מפת השלבים", host.soundOn() ? "צלילים: פועלים" : "צלילים: כבויים", host.musicOn() ? "מוזיקה: פועלת" : "מוזיקה: כבויה", "יציאה מהמשחק"},
                new int[]{0xFF2E9C8A, 0xFF2E7C9C, 0xFF4A5A6A, 0xFF4A5A6A, 0xFFB33A3A});
    }

    /** A glass card with a title, a line, and buttons one under the other; pops in with k 0..1. */
    private void card(Canvas c, float k, String title, String sub, String[] buttons, int[] colors) {
        p.setShader(null);
        p.setColor(0xFF020A12);
        p.setAlpha((int) (150 * k));
        c.drawRect(0, 0, w, h, p);
        float bh = Math.min(58 * dp, h * 0.09f), gap = 10 * dp;
        float cw = Math.min(420 * dp, w - insetL - insetR - 40 * dp);
        float ch = 120 * dp + buttons.length * (bh + gap);
        float cx = w / 2f, cy = h / 2f;
        float pop = k < 1f ? 0.7f + 0.3f * k + (float) Math.sin(k * Math.PI) * 0.08f : 1f;
        c.save();
        c.scale(pop, pop, cx, cy);
        r.set(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2);
        p.setColor(0xF0123548);
        p.setAlpha((int) (240 * k));
        c.drawRoundRect(r, 26 * dp, 26 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f * dp);
        p.setColor(0x88FFE3A0);
        p.setAlpha((int) (200 * k));
        c.drawRoundRect(r, 26 * dp, 26 * dp, p);
        p.setStyle(Paint.Style.FILL);
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFFFFF);
        text.setAlpha((int) (255 * k));
        text.setTextSize(Math.min(28 * dp, cw / 11f));
        c.drawText(title, cx, r.top + 50 * dp, text);
        text.setColor(0xFFBFE6EE);
        text.setAlpha((int) (255 * k));
        text.setTextSize(15 * dp);
        while (text.getTextSize() > 9 * dp && text.measureText(sub) > cw - 24 * dp) text.setTextSize(text.getTextSize() * 0.92f);
        c.drawText(sub, cx, r.top + 82 * dp, text);
        cardN = buttons.length;
        for (int i = 0; i < buttons.length; i++) {
            float top = r.top + 104 * dp + i * (bh + gap);
            // the buttons are where they will be at rest, so a tap during the pop still lands
            cardBtn[i].set(cx - cw / 2 + 24 * dp, top, cx + cw / 2 - 24 * dp, top + bh);
            p.setColor(colors[i]);
            p.setAlpha((int) (235 * k));
            c.drawRoundRect(cardBtn[i], bh / 2, bh / 2, p);
            text.setColor(0xFFFFFFFF);
            text.setAlpha((int) (255 * k));
            text.setTextSize(bh * 0.36f);
            c.drawText(buttons[i], cardBtn[i].centerX(), cardBtn[i].centerY() + bh * 0.13f, text);
        }
        c.restore();
    }

    /** The level map: three worlds, three levels each; done ones gold, the next one glowing, the rest locked. */
    private void drawMap(Canvas c) {
        p.setShader(null);
        p.setColor(0xFF04121C);
        p.setAlpha(120);
        c.drawRect(0, 0, w, h, p);
        float hk = Math.min(1f, mapT / 0.4f);
        drawResetButton(c, hk);
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFFFFF);
        text.setAlpha((int) (255 * hk));
        text.setTextSize(Math.min(32 * dp, w / 14f));
        float ty = insetT + Math.max(46 * dp, h * 0.09f) - (1f - hk) * 30 * dp;
        c.drawText("מפת השלבים", w / 2f, ty, text);
        // the mode switch: two halves of one pill, the chosen one filled
        float segR = modeSeg[0].height() / 2f;
        r.set(modeSeg[1].left, modeSeg[0].top, modeSeg[0].right, modeSeg[0].bottom);
        p.setShader(null);
        p.setColor(0xFF062030);
        p.setAlpha((int) (170 * hk));
        c.drawRoundRect(r, segR, segR, p);
        RectF on = modeSeg[save.challenge ? 1 : 0];
        p.setColor(save.challenge ? 0xFFB33A3A : 0xFF2E9C8A);
        p.setAlpha((int) (255 * hk));
        c.drawRoundRect(on, segR, segR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(0x88FFE3A0);
        p.setAlpha((int) (200 * hk));
        c.drawRoundRect(r, segR, segR, p);
        p.setStyle(Paint.Style.FILL);
        text.setTextSize(Math.min(17 * dp, modeSeg[0].height() * 0.45f));
        for (int m = 0; m < 2; m++) {
            boolean sel = save.challenge == (m == 1);
            text.setColor(sel ? 0xFFFFFFFF : 0xFFBFD8E0);
            text.setAlpha((int) (255 * hk));
            c.drawText(m == 1 ? "מצב אתגר" : "מצב רגוע", modeSeg[m].centerX(), modeSeg[m].centerY() + text.getTextSize() * 0.36f, text);
        }
        int open = save.unlocked();
        for (int wd = 0; wd < 3; wd++) {
            RectF card = worldCard[wd];
            if (card == null) continue;
            float lt = mapT - 0.1f - wd * 0.12f;
            if (lt <= 0f) continue;
            float e = Math.min(1f, lt / 0.45f);
            float rise = (1f - (1f - (float) Math.pow(1f - e, 3))) * 60 * dp;
            c.save();
            c.translate(0, rise);
            p.setShader(null);
            r.set(card);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, WATER[wd][1], WATER[wd][3], Shader.TileMode.CLAMP));
            p.setAlpha((int) (235 * e));
            c.drawRoundRect(r, 24 * dp, 24 * dp, p);
            p.setShader(null);
            // a strip of sand
            c.save();
            path.rewind();
            path.addRoundRect(r, 24 * dp, 24 * dp, Path.Direction.CW);
            c.clipPath(path);
            p.setColor(SAND[wd][1]);
            p.setAlpha((int) (255 * e));
            c.drawOval(r.left - r.width() * 0.2f, r.bottom - r.height() * 0.14f, r.right + r.width() * 0.2f, r.bottom + r.height() * 0.2f, p);
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f * dp);
            p.setColor(0x88FFFFFF);
            p.setAlpha((int) (140 * e));
            c.drawRoundRect(r, 24 * dp, 24 * dp, p);
            p.setStyle(Paint.Style.FILL);
            text.setColor(0xFFFFFFFF);
            text.setAlpha((int) (255 * e));
            text.setTextSize(Math.min(24 * dp, card.height() * 0.13f));
            c.drawText(AquaSim.WORLD_NAME[wd], card.centerX(), card.top + Math.min(36 * dp, card.height() * 0.2f), text);
            // the path between the levels
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * dp);
            p.setPathEffect(dash);
            p.setColor(0x99FFFFFF);
            p.setAlpha((int) (160 * e));
            path.rewind();
            for (int k = 0; k < 3; k++) {
                RectF n = nodes[wd * 3 + k];
                if (k == 0) path.moveTo(n.centerX(), n.centerY());
                else {
                    RectF pn0 = nodes[wd * 3 + k - 1];
                    path.quadTo((pn0.centerX() + n.centerX()) / 2 + 20 * dp, (pn0.centerY() + n.centerY()) / 2 - 10 * dp, n.centerX(), n.centerY());
                }
            }
            c.drawPath(path, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 3; k++) {
                int lvi = wd * 3 + k;
                RectF n = nodes[lvi];
                boolean done = lvi < open - 1, next = lvi == open - 1, locked = lvi >= open;
                float nr = n.width() / 2f;
                float pop = Math.min(1f, Math.max(0f, (lt - 0.15f - k * 0.08f) / 0.3f));
                float bounce = next ? (float) Math.abs(Math.sin(t * 3f)) * 5 * dp : 0f;
                c.save();
                c.translate(n.centerX(), n.centerY() - bounce);
                c.scale(pop * (1f + (pop < 1f ? (float) Math.sin(pop * Math.PI) * 0.25f : 0f)), pop);
                if (next) {   // a glowing ring
                    c.save();
                    c.scale(nr * 2.2f, nr * 2.2f);
                    art.softGlow(c, (int) (120 + 80 * Math.sin(t * 3f)));
                    c.restore();
                }
                p.setColor(done ? 0xFFFFC247 : next ? 0xFFFFFFFF : 0xFF3A4A58);
                c.drawCircle(0, 0, nr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f * dp);
                p.setColor(done ? 0xFFB57A00 : next ? 0xFFFFC247 : 0xFF22303C);
                c.drawCircle(0, 0, nr, p);
                p.setStyle(Paint.Style.FILL);
                if (locked) {   // a small padlock
                    p.setColor(0xFF8A9AA8);
                    r.set(-nr * 0.32f, -nr * 0.05f, nr * 0.32f, nr * 0.42f);
                    c.drawRoundRect(r, nr * 0.08f, nr * 0.08f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(nr * 0.1f);
                    r.set(-nr * 0.2f, -nr * 0.36f, nr * 0.2f, nr * 0.1f);
                    c.drawArc(r, 180f, 180f, false, p);
                    p.setStyle(Paint.Style.FILL);
                } else {
                    text.setColor(done ? 0xFF5A3A00 : 0xFF123548);
                    text.setAlpha(255);
                    text.setTextSize(nr * 0.95f);
                    c.drawText(String.valueOf(lvi + 1), 0, nr * 0.34f, text);
                }
                c.restore();
            }
            c.restore();
        }
    }
    private void drawResetButton(Canvas c, float k) {
        p.setShader(null);
        p.setColor(0xFF062030);
        p.setAlpha((int) (170 * k));
        float rr = resetBtn.height() / 2f;
        c.drawRoundRect(resetBtn, rr, rr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.4f * dp);
        p.setColor(0x88FFB0A0);
        p.setAlpha((int) (200 * k));
        c.drawRoundRect(resetBtn, rr, rr, p);
        // a small "start over" arrow, on the right of the words (RTL)
        float ic = resetBtn.height() * 0.22f, icx = resetBtn.right - rr - 4 * dp, icy = resetBtn.centerY();
        p.setStrokeWidth(2.2f * dp);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFFFFD0C0);
        p.setAlpha((int) (255 * k));
        r.set(icx - ic, icy - ic, icx + ic, icy + ic);
        c.drawArc(r, -60f, 290f, false, p);
        p.setStyle(Paint.Style.FILL);
        path.rewind();
        float ax = icx + ic * 0.5f, ay = icy - ic * 0.87f;
        path.moveTo(ax + ic * 0.55f, ay - ic * 0.25f);
        path.lineTo(ax - ic * 0.15f, ay - ic * 0.55f);
        path.lineTo(ax - ic * 0.05f, ay + ic * 0.3f);
        path.close();
        c.drawPath(path, p);
        text.setShader(null);
        text.setLetterSpacing(0f);
        text.setColor(0xFFFFE6E0);
        text.setAlpha((int) (255 * k));
        text.setTextSize(Math.min(16 * dp, resetBtn.height() * 0.4f));
        c.drawText("איפוס השלבים", resetBtn.centerX() - ic, resetBtn.centerY() + text.getTextSize() * 0.36f, text);
    }

    private final android.graphics.DashPathEffect dash = new android.graphics.DashPathEffect(new float[]{8f, 10f}, 0f);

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
