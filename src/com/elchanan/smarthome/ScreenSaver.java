package com.elchanan.smarthome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen slideshow of the downloaded Google Photos (see {@link PhotoFrame}), shown after the dashboard
 * has not been touched for a while. Two stacked images crossfade with a slow zoom (Ken Burns), as in the
 * google-photos-frame TV app. The battery chip stays in its corner (top right) and the time is in the
 * bottom-left corner, with the weekday and date under it.
 */
final class ScreenSaver extends FrameLayout {
    static final long SLIDE_MS = 12_000, FADE_MS = 1_500;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final ImageView[] layers = new ImageView[2];
    private final Bitmap[] shown = new Bitmap[2];
    private final FrameLayout photoBox;   // the two photo layers, below the clock and battery
    private final TextView clock;
    private final TextView dateLine;   // "יום שבת, 12 בדצמבר 2026", under the clock
    private final android.widget.LinearLayout holiday;   // top centre: menorah (Hanukkah), "יום שלישי של חנוכה", "חנוכה שמח"
    private final Menorah menorah;
    private final TextView holidayTitle, holidayWish;
    private final View shadeTop;
    private final TextView shabbatEnd;   // "צאת השבת HH:mm", only on Saturdays, under the date
    /** For screenshots/tests: a fixed "now" (ms) instead of the real time; negative = real time. */
    static long fixedNow = -1;
    private final BatteryChip battery;
    /** Read and replaced only on the decoder thread: re-read from disk at the end of each round. */
    private List<File> photos;
    /** The photo last put on screen (decoder thread), so a new round does not start with it. */
    private File lastFile;
    /** Told about each photo when it comes on screen (on the UI thread). */
    interface OnShown {
        void shown(File photo);
    }

    private OnShown onShown;

    /** The names of the photos already shown, for the order (a copy; called on the decoder thread). */
    interface ShownNames {
        java.util.Set<String> get();
    }

    private final ShownNames shownNames;
    private int active = -1, index = -1;
    private boolean running;
    private int generation;

    ScreenSaver(Context c, List<File> files, ShownNames shownNames) {
        super(c);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setBackgroundColor(Color.BLACK);
        setClickable(true);
        this.shownNames = shownNames;
        photos = order(files, null);
        photoBox = new FrameLayout(c);
        addView(photoBox, new LayoutParams(-1, -1));
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(c);
            v.setAlpha(0f);
            photoBox.addView(v, new LayoutParams(-1, -1));
            layers[i] = v;
        }

        // A soft dark gradient behind the clock and the battery, so they read on any photo.
        shadeTop = new View(c);
        shadeTop.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x66000000, 0x00000000}));
        addView(shadeTop, new LayoutParams(-1, dp(80), Gravity.TOP));
        View shadeBottom = new View(c);
        shadeBottom.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x80000000, 0x00000000}));
        addView(shadeBottom, new LayoutParams(-1, dp(170), Gravity.BOTTOM));

        boolean big = getResources().getConfiguration().screenWidthDp >= 700;
        clock = new TextView(c);
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 84 : 60);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setIncludeFontPadding(false);
        clock.setSingleLine(true);
        clock.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        clock.setTextDirection(View.TEXT_DIRECTION_LTR);
        shabbatEnd = new TextView(c);
        shabbatEnd.setTextColor(0xF2FFFFFF);
        shabbatEnd.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 28 : 20);
        shabbatEnd.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        shabbatEnd.setIncludeFontPadding(false);
        shabbatEnd.setSingleLine(true);
        shabbatEnd.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        shabbatEnd.setTextDirection(View.TEXT_DIRECTION_RTL);
        shabbatEnd.setVisibility(View.GONE);
        dateLine = new TextView(c);
        dateLine.setTextColor(0xF2FFFFFF);
        dateLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 28 : 20);
        dateLine.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        dateLine.setIncludeFontPadding(false);
        dateLine.setSingleLine(true);
        dateLine.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        dateLine.setTextDirection(View.TEXT_DIRECTION_RTL);
        // Clock, date and (Saturdays) the end of Shabbat, stacked in the bottom-left corner.
        android.widget.LinearLayout col = new android.widget.LinearLayout(c);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.addView(clock, new android.widget.LinearLayout.LayoutParams(-2, -2));
        android.widget.LinearLayout.LayoutParams dlp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        dlp.leftMargin = dp(4);
        dlp.topMargin = dp(big ? 2 : 0);
        col.addView(dateLine, dlp);
        android.widget.LinearLayout.LayoutParams slp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = dp(4);
        slp.topMargin = dp(big ? 4 : 2);
        col.addView(shabbatEnd, slp);
        LayoutParams clp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        clp.leftMargin = dp(big ? 36 : 24);
        clp.bottomMargin = dp(big ? 26 : 22);
        addView(col, clp);

        // Holiday greeting, top centre (only on holiday days).
        holiday = new android.widget.LinearLayout(c);
        holiday.setOrientation(android.widget.LinearLayout.VERTICAL);
        holiday.setGravity(Gravity.CENTER_HORIZONTAL);
        holiday.setVisibility(View.GONE);
        menorah = new Menorah(c);
        holiday.addView(menorah, new android.widget.LinearLayout.LayoutParams(dp(big ? 150 : 110), dp(big ? 100 : 74)));
        holidayTitle = greetingText(c, big ? 24 : 17, false);
        holiday.addView(holidayTitle, new android.widget.LinearLayout.LayoutParams(-2, -2));
        holidayWish = greetingText(c, big ? 40 : 28, true);
        android.widget.LinearLayout.LayoutParams wlp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        wlp.topMargin = dp(big ? 2 : 0);
        holiday.addView(holidayWish, wlp);
        LayoutParams hlp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hlp.topMargin = dp(big ? 14 : 12);
        addView(holiday, hlp);

        // Same place as on the dashboard (top right), always in the dark style: it sits on a photo.
        battery = new BatteryChip(c, Palette.of("dark"));
        LayoutParams blp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        blp.topMargin = dp(16);
        blp.rightMargin = dp(12);
        addView(battery, blp);
        updateClock();
    }

    void setOnShown(OnShown l) {
        onShown = l;
    }

    void start() {
        if (running) return;
        running = true;
        battery.start();
        updateClock();
        next();
    }

    /** Stops the slideshow and the clock. The view can be faded out and thrown away afterwards. */
    void stop() {
        running = false;
        generation++;
        ui.removeCallbacksAndMessages(null);
        battery.stop();
        decoder.shutdownNow();
        // The photos stay on screen for the fade-out; the bitmaps go with the view (never recycled while drawn).
    }

    private void updateClock() {
        long now = fixedNow >= 0 ? fixedNow : System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.US);
        clock.setText(f.format(new Date(now)));
        ColonBlink.apply(clock, (now / 1000) % 2 == 0);
        String end = Shabbat.text(now);
        shabbatEnd.setVisibility(end == null ? View.GONE : View.VISIBLE);
        dateLine.setText(dateText(now));
        showHoliday(HolidayGreeting.forTime(now));
        if (end != null) shabbatEnd.setText(end);
        now = System.currentTimeMillis();
        if (running) ui.postDelayed(this::updateClock, 1000 - now % 1000 + 5);
    }

    private String shownGreeting;

    private void showHoliday(HolidayGreeting.Result g) {
        String key = g == null ? null : g.title + "|" + g.wish + "|" + g.candles;
        if (java.util.Objects.equals(key, shownGreeting)) return;
        shownGreeting = key;
        holiday.setVisibility(g == null ? View.GONE : View.VISIBLE);
        if (g == null) {
            shadeTop.getLayoutParams().height = dp(80);
            shadeTop.requestLayout();
            return;
        }
        holidayTitle.setText(g.title);
        holidayWish.setText(g.wish);
        menorah.setCandles(g.candles);
        menorah.setVisibility(g.candles > 0 ? View.VISIBLE : View.GONE);
        // Taller dark gradient behind the greeting so it reads on any photo.
        shadeTop.getLayoutParams().height = dp(g.candles > 0 ? 250 : 120);
        shadeTop.requestLayout();
    }

    private TextView greetingText(Context c, int sp, boolean bold) {
        TextView t = new TextView(c);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(bold ? "sans-serif" : "sans-serif-light", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        return t;
    }

    /** A Hanukkah menorah: nine branches (shamash in the middle, higher), the first {@code candles} lit from the right. */
    private static final class Menorah extends View {
        private int candles;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        Menorah(Context c) {
            super(c);
        }

        void setCandles(int n) {
            candles = n;
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight();
            float step = w / 10f, baseY = h * 0.92f, armY = h * 0.66f, stroke = Math.max(2f, w / 34f);
            int gold = 0xFFE9C46A;
            p.setColor(gold);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            // Arm: a line across the bottom, a stem at the middle, and a short stem up to each candle.
            float x0 = step, x1 = w - step, mid = w / 2f;
            cv.drawLine(x0, armY, x1, armY, p);
            cv.drawLine(mid, armY, mid, baseY, p);
            cv.drawLine(mid - step * 2, baseY, mid + step * 2, baseY, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            for (int i = 0; i < 9; i++) {
                float x = step * (i + 1);
                boolean shamash = i == 4;
                float top = shamash ? h * 0.22f : h * 0.42f;
                p.setColor(gold);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                cv.drawLine(x, armY, x, top + h * 0.12f, p);
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0xFFF4F1E8);
                cv.drawRect(x - stroke * 0.55f, top + h * 0.1f, x + stroke * 0.55f, top + h * 0.26f, p);
                // Candles are placed from the right: day n lights the n rightmost ones (the shamash is always lit).
                int slot = i < 4 ? i + 1 : i; // 1..8 from the left, without the shamash
                boolean lit = shamash || slot > 8 - candles;
                if (lit) {
                    p.setColor(0xFFFFB703);
                    cv.drawOval(x - stroke * 0.8f, top - h * 0.04f, x + stroke * 0.8f, top + h * 0.11f, p);
                    p.setColor(0xFFFFE8A3);
                    cv.drawOval(x - stroke * 0.4f, top + h * 0.02f, x + stroke * 0.4f, top + h * 0.1f, p);
                }
            }
        }
    }

    private static final String[] DAYS = {"ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת"};
    private static final String[] MONTHS = {"ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט",
            "ספטמבר", "אוקטובר", "נובמבר", "דצמבר"};

    /** "יום שבת, 12 בדצמבר 2026": the weekday and the Gregorian date, in the device's time zone. */
    static String dateText(long now) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(now);
        return "יום " + DAYS[c.get(java.util.Calendar.DAY_OF_WEEK) - 1] + ", " + c.get(java.util.Calendar.DAY_OF_MONTH)
                + " ב" + MONTHS[c.get(java.util.Calendar.MONTH)] + " " + c.get(java.util.Calendar.YEAR);
    }

    private final Runnable advance = this::next;

    private void next() {
        if (!running) return;
        final int gen = generation;
        final int tries = 5;
        final int w = Math.max(getWidth(), getResources().getDisplayMetrics().widthPixels);
        final int h = Math.max(getHeight(), getResources().getDisplayMetrics().heightPixels);
        try {
            decoder.execute(() -> {
                Bitmap bm = null;
                File f = null;
                for (int t = 0; t < tries && bm == null; t++) {
                    if (index + 1 >= photos.size()) {
                        // End of the round: a new batch may have arrived meanwhile (and the old one been deleted).
                        List<File> fresh = PhotoFrame.photos(getContext());
                        if (!fresh.isEmpty()) photos = order(fresh, lastFile);
                        index = -1;
                    }
                    if (photos.isEmpty()) break;
                    index++;
                    f = photos.get(index);
                    if (!f.isFile()) { // replaced by a new batch: re-read the folder on the next try
                        index = photos.size() - 1;
                        continue;
                    }
                    bm = decode(f, w, h);
                    if (bm != null) lastFile = f;
                }
                final Bitmap b = bm;
                final File shownFile = f;
                final int size = photos.size();
                ui.post(() -> {
                    if (!running || gen != generation) return;
                    if (b != null) {
                        show(b, w, h);
                        if (onShown != null) onShown.shown(shownFile);
                    }
                    ui.postDelayed(advance, size > 1 || b == null ? SLIDE_MS : 60_000);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // stopped
        }
    }

    /** Not-yet-shown photos first (see {@link SharedAlbum#playOrder}); {@code last} is not put first. */
    private List<File> order(List<File> files, File last) {
        java.util.Map<String, File> byName = new java.util.LinkedHashMap<>();
        for (File f : files) byName.put(f.getName(), f);
        List<String> names = SharedAlbum.playOrder(new ArrayList<>(byName.keySet()), shownNames.get(),
                last == null ? null : last.getName(), new java.util.Random());
        List<File> out = new ArrayList<>();
        for (String n : names) out.add(byName.get(n));
        return out;
    }

    private void show(Bitmap b, int w, int h) {
        int in = active < 0 ? 0 : 1 - active;
        ImageView v = layers[in];
        // Close to the screen's shape: fill it. Much taller or wider (e.g. a portrait photo): show it whole.
        float ratio = (b.getWidth() / (float) b.getHeight()) / (w / (float) h);
        boolean fit = !(ratio > 0.75f && ratio < 1.35f);
        v.setScaleType(fit ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        // Portrait photos on a landscape screen (shown whole, with side bars) are zoomed to 150%: bigger, with a little cropped top and bottom.
        float base = fit && w > h && b.getHeight() > b.getWidth() ? 1.5f : 1f;
        v.setImageBitmap(b);
        shown[in] = b;
        v.animate().cancel();
        v.setScaleX(base);
        v.setScaleY(base);
        v.setTranslationX(0);
        v.setTranslationY(0);
        photoBox.bringChildToFront(v);
        float dx = (Math.random() < 0.5 ? -1 : 1) * w * 0.015f, dy = (Math.random() < 0.5 ? -1 : 1) * h * 0.015f;
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(FADE_MS).start();
        v.animate().scaleX(base * 1.07f).scaleY(base * 1.07f).translationX(dx).translationY(dy)
                .setDuration(SLIDE_MS + FADE_MS).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        if (active >= 0) {
            ImageView old = layers[active];
            final int oldIdx = active;
            old.animate().cancel();
            old.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> {
                if (oldIdx != active) {
                    old.setImageDrawable(null);
                    shown[oldIdx] = null;
                }
            }).start();
        }
        active = in;
    }

    /** Decodes at about screen size, so a big photo never costs more memory than the screen needs. */
    static Bitmap decode(File f, int w, int h) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getPath(), d);
        } catch (OutOfMemoryError | RuntimeException e) {
            return null;
        }
    }

    private int dp(float v) {
        return Views.dp(getContext(), v);
    }
}
