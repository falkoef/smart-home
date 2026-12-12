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
    private final RollClock clock;
    private final TextView dateLine;   // "יום שבת, 12 בדצמבר 2026", under the clock
    private final android.widget.LinearLayout holiday;   // top centre, one line: icon and "יום שלישי של חנוכה, חנוכה שמח"
    private final HolidayIcon holidayIcon;
    private final TextView holidayText;
    /** Family events of today, under the holiday greeting (or in its place on a day without a holiday). */
    private final TextView familyLine;
    private FamilyEvents family;
    private final int shadeTopDp;
    private final View shadeTop;
    private final TextView news;   // a headline at the bottom, only on Shabbat / yom tov and with news switched on
    private int newsIndex = -1;
    private long newsAt;
    private String newsShown;
    /** Where the headlines come from; null = none. Called every second on the UI thread, so it must not block. */
    interface NewsSource {
        List<NewsFeed.Item> headlines(long now);

        int rotateSec();
    }

    private NewsSource newsSource;
    /** The date the photo on screen was taken, small, bottom right. */
    private final TextView photoDate;
    /** When a photo was taken (ms), 0 = unknown or switched off. Called on the UI thread each time a photo comes up. */
    interface PhotoDates {
        long of(File photo);
    }

    private PhotoDates photoDates;
    private boolean dateShown;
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

    /** Told about a photo that could not be opened (a damaged file), on the UI thread. */
    interface OnBroken {
        void broken(File photo);
    }

    private OnBroken onBroken;

    /** The slow zoom goes toward the faces in the photo (when found); off = the zoom in a random direction. */
    private volatile boolean faceZoom;
    /** Face boxes by photo path ({@link FaceFocus#box}; an empty array = no face), so a photo is searched once. */
    private static final java.util.Map<String, float[]> FACES = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, float[]>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, float[]> e) { return size() > 500; }
            });

    /** The names of the photos already shown, for the order (a copy; called on the decoder thread). */
    interface ShownNames {
        java.util.Set<String> get();
    }

    private final ShownNames shownNames;
    private int active = -1, index = -1;
    private boolean running;
    private int generation;

    ScreenSaver(Context c, List<File> files, ShownNames shownNames) {
        this(c, files, shownNames, null);
    }

    /** {@code last}: the photo the previous screen saver ended on, so this one does not open with it. */
    ScreenSaver(Context c, List<File> files, ShownNames shownNames, File last) {
        super(c);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setBackgroundColor(Color.BLACK);
        setClickable(true);
        this.shownNames = shownNames;
        lastFile = last;
        photos = order(files, last);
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
        clock = new RollClock(c);
        clock.setColor(Color.WHITE);
        clock.setTextSp(big ? 84 : 60);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setShadow(dp(6), dp(1), 0x99000000);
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

        photoDate = new TextView(c);
        photoDate.setTextColor(0xCCFFFFFF);
        photoDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 14 : 11);
        photoDate.setIncludeFontPadding(false);
        photoDate.setSingleLine(true);
        photoDate.setShadowLayer(dp(4), 0, dp(1), 0xB3000000);
        photoDate.setTextDirection(View.TEXT_DIRECTION_RTL);
        photoDate.setVisibility(View.GONE);
        LayoutParams dtp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        dtp.rightMargin = dp(big ? 36 : 14);
        dtp.bottomMargin = dp(big ? 10 : 8);
        addView(photoDate, dtp);

        // A headline (up to two lines): to the right of the clock on a tablet, above it on a phone.
        news = new TextView(c);
        news.setTextColor(Color.WHITE);
        news.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 24 : 17);
        news.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        news.setIncludeFontPadding(false);
        news.setMaxLines(3);
        news.setEllipsize(android.text.TextUtils.TruncateAt.END);
        news.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        news.setTextDirection(View.TEXT_DIRECTION_RTL);
        news.setGravity(Gravity.BOTTOM | Gravity.RIGHT);
        news.setVisibility(View.GONE);
        final LayoutParams nlp = new LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.LEFT);
        addView(news, nlp);
        final int colBottom = dp(big ? 26 : 22), colLeft = dp(big ? 36 : 24), gap = dp(big ? 28 : 8);
        news.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            // The width is known only after layout (and changes with the clock column): fit the text to it.
            if (newsShown != null && !(newsShown + "|" + (r - l)).equals(fittedFor)) fitNews(newsShown);
        });
        col.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (big) {
                nlp.leftMargin = colLeft + (r - l) + gap;
                nlp.rightMargin = dp(36);
                // The headline sits bottom right too: above the photo date when that is shown.
                nlp.bottomMargin = dateShown ? dp(34) : colBottom;
            } else {
                nlp.leftMargin = colLeft;
                nlp.rightMargin = colLeft;
                nlp.bottomMargin = colBottom + (b - t) + gap;
            }
            news.setLayoutParams(nlp);
        });

        // Holiday greeting, top centre (only on holiday days).
        holiday = new android.widget.LinearLayout(c);
        holiday.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        holiday.setLayoutDirection(View.LAYOUT_DIRECTION_RTL); // reads right to left: the text, then the icon at its end
        holiday.setGravity(Gravity.CENTER_VERTICAL);
        holiday.setVisibility(View.GONE);
        holidayIcon = new HolidayIcon(c);
        holidayText = greetingText(c, big ? 26 : 17);
        holiday.addView(holidayText, new android.widget.LinearLayout.LayoutParams(-2, -2));
        android.widget.LinearLayout.LayoutParams ilp = new android.widget.LinearLayout.LayoutParams(-2, dp(big ? 46 : 32));
        ilp.setMarginStart(dp(10)); // the icon after the text (to its left, as the text reads right to left)
        holiday.addView(holidayIcon, ilp);
        // Phone: under the battery chip (which sits top right and would be too close to a centred line); tablet: top.
        LayoutParams hlp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hlp.topMargin = dp(big ? 18 : 64);
        addView(holiday, hlp);
        familyLine = greetingText(c, big ? 24 : 16);
        familyLine.setSingleLine(false);
        familyLine.setMaxLines(2);
        familyLine.setVisibility(View.GONE);
        addView(familyLine, new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        shadeTopDp = big ? 84 : 112;

        // Same place as on the dashboard (top right), always in the dark style: it sits on a photo.
        battery = new BatteryChip(c, Palette.of("dark"));
        LayoutParams blp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        blp.topMargin = dp(16);
        blp.rightMargin = dp(12);
        addView(battery, blp);
        updateClock();
    }

    /** The headlines for the bottom line (null = none). Shown while the source returns some. */
    void setNewsSource(NewsSource n) {
        newsSource = n;
        updateNews(now());
    }

    private long now() {
        return fixedNow >= 0 ? fixedNow : System.currentTimeMillis();
    }

    private void updateNews(long now) {
        List<NewsFeed.Item> list = newsSource == null ? null : newsSource.headlines(now);
        if (list == null || list.isEmpty()) {
            if (newsShown != null) {
                if (newsAnim != null) newsAnim.cancel();
                news.setVisibility(View.GONE);
            }
            newsShown = null;
            newsIndex = -1;
            return;
        }
        if (newsShown != null && now < newsAt && newsAt - now <= 60_000L) return;   // still on its turn
        newsIndex++;
        newsAt = now + Math.max(3, newsSource.rotateSec()) * 1000L;
        NewsFeed.Item it = NewsFeed.item(list, newsIndex);
        String t = it.dated ? "\u2066" + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(it.timeMs)) + "\u2069 · " + it.title : it.title;
        if (t.equals(newsShown)) return;
        boolean had = newsShown != null;
        newsShown = t;
        if (newsAnim != null) newsAnim.cancel();
        final float shift = dp(16), split = 0.375f;   // the first 300 ms of 800: the old headline floats up and out
        final boolean[] swapped = {!had};
        final CharSequence old = news.getText();
        if (!had) {   // the first one only rises in
            news.setText(t);
            fitNews(t);
            news.setVisibility(View.VISIBLE);
        }
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(had ? 0f : split, 1f);
        an.setDuration((long) ((1f - (had ? 0f : split)) * 800));
        an.setInterpolator(new android.view.animation.LinearInterpolator());
        an.addUpdateListener(v -> {
            float f = (Float) v.getAnimatedValue();
            if (f < split) {
                if (swapped[0]) {   // played backwards (or restarted): the old headline is back
                    swapped[0] = false;
                    news.setText(old);
                }
                float p = f / split;
                p *= p;
                news.setAlpha(1f - p);
                news.setTranslationY(-shift * p);
                return;
            }
            if (!swapped[0]) {
                swapped[0] = true;
                news.setText(t);
                fitNews(t);
                news.setVisibility(View.VISIBLE);
            }
            float q = (f - split) / (1f - split);
            q = 1f - (1f - q) * (1f - q);
            news.setAlpha(q);
            news.setTranslationY(shift * (1f - q));
        });
        newsAnim = an;
        an.start();
    }

    private android.animation.ValueAnimator newsAnim;

    /** The biggest text size (of 4) at which the headline fits in 3 lines; the smallest one when none does (then it is cut). */
    private void fitNews(String t) {
        int w = news.getWidth();
        float top = news.getTextSize() / getResources().getDisplayMetrics().scaledDensity;
        if (newsBaseSp == 0) newsBaseSp = top;
        if (w <= 0) return;
        android.text.TextPaint p = new android.text.TextPaint(news.getPaint());
        float sp = newsBaseSp;
        for (int i = 0; i < 4; i++, sp *= 0.88f) {
            p.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
            android.text.StaticLayout l = new android.text.StaticLayout(t, p, w, android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            if (l.getLineCount() <= 3 || i == 3) break;
        }
        news.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        fittedFor = t + "|" + w;
    }

    private String fittedFor = "";

    private float newsBaseSp;

    /** Zoom toward the faces in the photos (found on the tablet itself; nothing leaves the device). */
    void setFaceZoom(boolean on) {
        faceZoom = on;
    }

    /** Where the photo dates come from (null = no date line). */
    void setPhotoDates(PhotoDates d) {
        photoDates = d;
    }

    /** Date text for the photo on screen; hidden when the date is unknown. */
    private void showPhotoDate(File f) {
        long t = photoDates == null || f == null ? 0 : photoDates.of(f);
        boolean has = t > 0;
        if (has) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(t);
            photoDate.setText(c.get(java.util.Calendar.DAY_OF_MONTH) + " ב" + MONTHS[c.get(java.util.Calendar.MONTH)]
                    + " " + c.get(java.util.Calendar.YEAR));
        }
        photoDate.setVisibility(has ? View.VISIBLE : View.GONE);
        if (has != dateShown) {
            dateShown = has;
            if (getResources().getConfiguration().screenWidthDp >= 700) { // tablet: the headline is bottom right too
                LayoutParams nl = (LayoutParams) news.getLayoutParams();
                nl.bottomMargin = has ? dp(34) : dp(26);
                news.setLayoutParams(nl);
            }
        }
    }

    void setOnShown(OnShown l) {
        onShown = l;
    }

    void setOnBroken(OnBroken l) {
        onBroken = l;
    }

    void start() {
        if (running) return;
        running = true;
        battery.start();
        updateClock();
        next();
    }

    // ---- leaving: a different way out each time ----

    static final int EXIT_STYLES = 8;
    static final long EXIT_MS = 500;
    private static int lastExit = -1;
    private android.animation.ValueAnimator exitAnim;

    /** Plays one of {@link #EXIT_STYLES} exits, never the same as the last one, then runs {@code end}. */
    void animateOut(Runnable end) {
        int st;
        do {
            st = new java.util.Random().nextInt(EXIT_STYLES);
        } while (st == lastExit);
        lastExit = st;
        animateOut(st, end);
    }

    void animateOut(int style, Runnable end) {
        animate().cancel();
        if (exitAnim != null) exitAnim.cancel();
        android.animation.ValueAnimator an = android.animation.ValueAnimator.ofFloat(0f, 1f);
        exitAnim = an;
        an.setDuration(EXIT_MS);
        an.setInterpolator(new android.view.animation.LinearInterpolator());
        an.addUpdateListener(v -> exitFrame(style, (Float) v.getAnimatedValue()));
        an.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean done;

            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (done) return;
                done = true;
                end.run();
            }

            @Override public void onAnimationCancel(android.animation.Animator a) {
                done = true;
                end.run();
            }
        });
        an.start();
    }

    /** The exit {@code style} at {@code f} (0 = untouched, 1 = gone). Public to the package for the demo video. */
    void exitFrame(int style, float f) {
        float w = getWidth(), h = getHeight(), e = f * f;
        setAlpha(1f);
        setScaleX(1f);
        setScaleY(1f);
        setTranslationX(0f);
        setTranslationY(0f);
        setRotationY(0f);
        switch (style) {
            case 0:   // fade
                setAlpha(1f - f);
                break;
            case 1:   // shrinks away
                setScaleX(1f - 0.3f * e);
                setScaleY(1f - 0.3f * e);
                setAlpha(1f - f);
                break;
            case 2:   // grows towards you and fades
                setScaleX(1f + 0.35f * e);
                setScaleY(1f + 0.35f * e);
                setAlpha(1f - f);
                break;
            case 3:   // slides up
                setTranslationY(-h * e);
                break;
            case 4:   // slides down
                setTranslationY(h * e);
                break;
            case 5:   // slides left
                setTranslationX(-w * e);
                break;
            case 6:   // slides right
                setTranslationX(w * e);
                break;
            default:  // turns away like a page
                setCameraDistance(getResources().getDisplayMetrics().density * 9000f);
                setRotationY(-90f * e);
                setAlpha(1f - f * f);
                break;
        }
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
        long now = now();
        updateNews(now);
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.US);
        clock.setTime(f.format(new Date(now)), (now / 1000) % 2 == 0);
        String end = Shabbat.text(now);
        shabbatEnd.setVisibility(end == null ? View.GONE : View.VISIBLE);
        dateLine.setText(dateText(now));
        HolidayGreeting.Result greeting = HolidayGreeting.forTime(now);
        showHoliday(greeting);
        showFamily(now, greeting != null);
        if (end != null) shabbatEnd.setText(end);
        now = System.currentTimeMillis();
        if (running) ui.postDelayed(this::updateClock, 1000 - now % 1000 + 5);
    }

    /** The family events of today (see {@link FamilyEvents#forTime}); null clears. */
    void setFamily(FamilyEvents f) {
        family = f;
        shownFamily = "?";   // forces the next clock tick to redraw
    }

    private String shownFamily;

    private void showFamily(long now, boolean holidayShown) {
        StringBuilder sb = new StringBuilder();
        if (family != null) for (FamilyEvents.Occurrence o : family.forTime(now)) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append(o.icon()).append(' ').append(o.text());
        }
        String key = sb + "|" + holidayShown;
        if (key.equals(shownFamily)) return;
        shownFamily = key;
        familyLine.setVisibility(sb.length() == 0 ? View.GONE : View.VISIBLE);
        familyLine.setText(sb.toString());
        boolean big = getResources().getConfiguration().screenWidthDp >= 700;
        LayoutParams lp = (LayoutParams) familyLine.getLayoutParams();
        // Under the holiday greeting when there is one, else where the greeting would be.
        lp.topMargin = dp(big ? (holidayShown ? 72 : 18) : (holidayShown ? 100 : 64));
        familyLine.setLayoutParams(lp);
        if (sb.length() > 0 && !holidayShown) {
            shadeTop.getLayoutParams().height = dp(shadeTopDp);
            shadeTop.requestLayout();
        }
    }

    private String shownGreeting;

    private void showHoliday(HolidayGreeting.Result g) {
        String key = g == null ? null : g.text() + "|" + g.icon + "|" + g.candles;
        if (java.util.Objects.equals(key, shownGreeting)) return;
        shownGreeting = key;
        holiday.setVisibility(g == null ? View.GONE : View.VISIBLE);
        if (g != null) {
            holidayText.setText(g.text());
            holidayIcon.set(g.icon, g.candles);
        }
        // A little more dark gradient behind the greeting so it reads on any photo.
        shadeTop.getLayoutParams().height = dp(g == null ? 80 : shadeTopDp);
        shadeTop.requestLayout();
    }

    private TextView greetingText(Context c, int sp) {
        TextView t = new TextView(c);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setShadowLayer(dp(6), 0, dp(1), 0x99000000);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        return t;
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
                final List<File> broken = new ArrayList<>();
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
                    else if (f.isFile()) broken.add(f);
                }
                final Bitmap b = bm;
                final float[] box = bm != null && faceZoom ? faces(f, bm) : null;
                final File shownFile = f;
                final int size = photos.size();
                ui.post(() -> {
                    if (onBroken != null) for (File x : broken) onBroken.broken(x);
                    if (!running || gen != generation) return;
                    if (b != null) {
                        show(b, w, h, box);
                        showPhotoDate(shownFile);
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

    /**
     * The faces in a photo as one box ({@link FaceFocus#box}), or null. Searched on a small copy, since
     * FaceDetector wants RGB_565 and an even width; a failure (or no native detector) counts as no face.
     */
    static float[] faces(File f, Bitmap bm) {
        String key = f.getPath() + ":" + f.length();
        float[] known = FACES.get(key);
        if (known != null) return known.length == 0 ? null : known;
        float[] box = null;
        Bitmap small = null, rgb = null;
        try {
            int sw = Math.max(2, Math.min(bm.getWidth(), 480) & ~1);
            int sh = Math.max(1, Math.round(bm.getHeight() * sw / (float) bm.getWidth()));
            small = Bitmap.createScaledBitmap(bm, sw, sh, true);
            rgb = small.copy(Bitmap.Config.RGB_565, false);
            android.media.FaceDetector.Face[] found = new android.media.FaceDetector.Face[6];
            int n = new android.media.FaceDetector(sw, sh, found.length).findFaces(rgb, found);
            float[][] rows = new float[n][];
            android.graphics.PointF mid = new android.graphics.PointF();
            for (int i = 0; i < n; i++) {
                found[i].getMidPoint(mid);
                rows[i] = new float[]{mid.x, mid.y, found[i].eyesDistance(), found[i].confidence()};
            }
            box = FaceFocus.box(rows, sw, sh);
        } catch (Throwable e) {
            box = null;
        } finally {
            if (rgb != null && rgb != small) rgb.recycle();
            if (small != null && small != bm) small.recycle();
        }
        FACES.put(key, box == null ? new float[0] : box);
        return box;
    }

    private void show(Bitmap b, int w, int h, float[] faceBox) {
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
        // Toward the faces: they come to the middle and the zoom grows while they fit. Else a random direction.
        float[] p = faceBox == null ? new float[]{base, 0, 0, base * FaceFocus.ZOOM,
                (Math.random() < 0.5 ? -1 : 1) * w * 0.015f, (Math.random() < 0.5 ? -1 : 1) * h * 0.015f}
                : FaceFocus.plan(w, h, b.getWidth(), b.getHeight(), fit, base, faceBox);
        v.setScaleX(p[0]);
        v.setScaleY(p[0]);
        v.setTranslationX(p[1]);
        v.setTranslationY(p[2]);
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(FADE_MS).start();
        v.animate().scaleX(p[3]).scaleY(p[3]).translationX(p[4]).translationY(p[5])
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
