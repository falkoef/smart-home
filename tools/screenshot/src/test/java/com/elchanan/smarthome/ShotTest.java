package com.elchanan.smarthome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, manifest = Config.NONE)
/**
 * Draws the main screen with fixed sample data (no network, no secrets) and saves a PNG.
 * Sample data mirrors the owner's dashboard: five tiles, the sofa and kitchen table on, an AC on at 24 in heat mode,
 * rainy weather in Petah Tikva. See tools/screenshot/README.md.
 */
public class ShotTest {
    /** Robolectric has no manifest here, so give the app a sample version name for the corner label. */
    @org.junit.Before public void sampleVersion() {
        android.content.pm.PackageInfo pi = new android.content.pm.PackageInfo();
        pi.packageName = RuntimeEnvironment.getApplication().getPackageName();
        pi.versionName = "0.1.42";
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getPackageManager()).installPackage(pi);
    }
    static void set(Object o, String f, Object v) throws Exception {
        Field fl = o.getClass().getDeclaredField(f); fl.setAccessible(true); fl.set(o, v);
    }
    static Object get(Object o, String f) throws Exception {
        Field fl = o.getClass().getDeclaredField(f); fl.setAccessible(true); return fl.get(o);
    }
    Device dev(String id, String name, String cat, boolean on) {
        Device d = new Device(); d.id = id; d.name = name; d.category = cat; d.online = true; d.room = "";
        d.switches.add(new Device.Switch("switch_1", on)); return d;
    }
    /** 8" tablet, landscape: 1920x1040 px at 320 dpi = 960x520 dp (usable area, without the system bars). */
    @Test public void tablet8() throws Exception { run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8"); }
    /** A taller tablet (1920x1200 px at 320 dpi = 960x600 dp, kiosk with no system bars): the side column has spare height. */
    @Test public void tabletTall() throws Exception { run("iw-w960dp-h600dp-land-xhdpi", 1920, 1200, "tablet_tall"); }
    /** A phone in portrait, to check that the narrow layout (shared code) still works. */
    boolean wxHourly, wxNight;
    int vacBattery = 68;
    String vacStatus = "בטעינה";
    /** Extra switch tiles, to see the vacuum tile in a crowded grid (narrow cells, icon-only buttons). */
    int extraSwitches;
    @Test public void vacuumManyTablet() throws Exception { extraSwitches = 4; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_many_tablet8"); }
    @Test public void vacuumManyErrorTablet() throws Exception { extraSwitches = 4; vacError = "יש להתחבר מחדש"; vacBattery = 15; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_many_error_tablet8"); }
    boolean editShot;
    String themeShot;
    boolean vacBlack;
    @Test public void vacuumBlackTablet() throws Exception { vacBlack = true; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_black_tablet8"); }
    /** Edit mode, tap on the vacuum tile: the white / black choice. */
    @Test public void vacuumIconPicker() throws Exception {
        MainActivity a = sample("iw-w392dp-h850dp-port-xxhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("pickVacuumIcon");
        pm.setAccessible(true); pm.invoke(a);
        ShadowLooper.idleMainLooper();
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        View dv = d.getWindow().getDecorView();
        dv.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST));
        snap(dv, 1000, dv.getMeasuredHeight(), "vacuum_icon_picker");
    }
    @Test public void vacuumCleaningTablet() throws Exception { vacStatus = "מנקה"; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_cleaning_tablet8"); }
    @Test public void vacuumPausedTablet() throws Exception { vacStatus = "מושהה"; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_paused_tablet8"); }
    @Test public void vacuumCleaningPhone() throws Exception { vacStatus = "מנקה"; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "vacuum_cleaning_phone"); }
    @Test public void vacuumLightTablet() throws Exception { themeShot = "light"; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_light_tablet8"); }
    @Test public void vacuumEditTablet() throws Exception { editShot = true; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_edit_tablet8"); }
    @Test public void vacuumManyEditTablet() throws Exception { editShot = true; extraSwitches = 4; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_many_edit_tablet8"); }
    @Test public void vacuumManyPhone() throws Exception { extraSwitches = 4; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "vacuum_many_phone"); }
    String vacError;
    /** The robot-vacuum card in its error states (sign in again; low battery) and its settings page. */
    @Test public void vacuumErrorTablet() throws Exception { vacError = "יש להתחבר מחדש"; vacBattery = 15; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "vacuum_error_tablet8"); }
    @Test public void vacuumErrorPhone() throws Exception { vacError = "יש להתחבר מחדש"; vacBattery = 15; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "vacuum_error_phone"); }
    @Test public void vacuumSettingsPhone() throws Exception {
        MainActivity a = sample("iw-w392dp-h850dp-port-xxhdpi");
        java.lang.reflect.Method sp = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        sp.setAccessible(true);
        sp.invoke(a, "integrations", null);
        settle(a, 1176, 2550);
        snap((View) get(a, "root"), 1176, 2550, "integrations_phone");
        sp.invoke(a, "xiaomi", null);
        settle(a, 1176, 2550);
        snap((View) get(a, "root"), 1176, 2550, "vacuum_settings_phone");
    }
    /** Settings menu (with the log entry) and Settings → יומן תקלות with a crash in it. */
    @Test public void logsTablet() throws Exception { logShots("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8"); }
    @Test public void logsPhone() throws Exception { logShots("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone"); }
    void logShots(String q, int w, int h, String sfx) throws Exception {
        MainActivity a = sample(q);
        AppLog.init(a.getFilesDir());   // static: an earlier test in the same JVM had another folder
        AppLog.clear();
        AppLog.i("edit", "enter, automatic layout");
        AppLog.i("drag", "start w:weather");
        AppLog.i("drag", "drop w:weather on w:clock");
        AppLog.i("drag", "ended, applying the drop");
        AppLog.w("error", "java.net.UnknownHostException: Unable to resolve host \"api.met.no\"");
        try { Object o = null; o.toString(); } catch (NullPointerException e) {
            // what the crash handler writes
            java.lang.reflect.Method ln = AppLog.class.getDeclaredMethod("line", long.class, String.class, String.class, String.class, String.class, Throwable.class);
            ln.setAccessible(true);
            String text = (String) ln.invoke(null, System.currentTimeMillis(), AppLog.CRASH, "main", "crash", "uncaught exception", new IllegalStateException("drag ended twice", e));
            java.io.File f = new java.io.File(a.getFilesDir(), AppLog.NAME);
            java.nio.file.Files.write(f.toPath(), text.getBytes("UTF-8"), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
        AppLog.i("app", "process start, version 0.1.43 (1043), Android 13 (SDK 33), Lenovo TB-8505F");
        java.lang.reflect.Method ss = MainActivity.class.getDeclaredMethod("showSettings", Palette.class);
        ss.setAccessible(true); ss.invoke(a, (Object) null);
        settle(a, w, h);
        snap((View) get(a, "root"), w, h, "settings_menu_" + sfx);
        java.lang.reflect.Method sp = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        sp.setAccessible(true); sp.invoke(a, "logs", null);
        settle(a, w, h);
        snap((View) get(a, "root"), w, h, "logs_" + sfx);
    }
    /** Weather card after a tap: the next 24 hours. */
    @Test public void weatherNightTablet() throws Exception { wxNight = true; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "weather_night_tablet8"); }
    @Test public void weatherNightPhone() throws Exception { wxNight = true; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "weather_night_phone"); }
    @Test public void weatherNightHourlyPhone() throws Exception { wxNight = true; wxHourly = true; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "weather_night_hourly_phone"); }
    @Test public void weatherHourlyTablet() throws Exception { wxHourly = true; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "weather_hourly_tablet8"); }
    @Test public void weatherHourlyPhone() throws Exception { wxHourly = true; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "weather_hourly_phone"); }
    /** Mid-slide stills (the card is half way between the two views) and the end state after a tap, both directions. */
    @Test public void weatherSlideTablet() throws Exception { slideShots("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8"); }
    @Test public void weatherSlidePhone() throws Exception { slideShots("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone"); }
    void slideShots(String q, int w, int h, String sfx) throws Exception {
        for (boolean start : new boolean[]{false, true}) {
            wxHourly = start;
            MainActivity a = sample(q);
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            View root = (View) get(a, "root");
            settle(a, w, h);
            android.widget.FrameLayout card = findWeatherCard(root);
            card.performClick();
            PageSlide s = (PageSlide) get(a, "wxSlide");
            s.freeze(); s.setProgress(0.5f);
            snap(root, w, h, "weather_slide_" + (start ? "back_" : "to_") + sfx);
            s.finish();
            snap(root, w, h, "weather_after_" + (start ? "back_" : "to_") + sfx);
        }
    }
    static android.widget.FrameLayout findWeatherCard(View v) {
        if (v instanceof android.widget.FrameLayout && v.hasOnClickListeners() && "widget".equals(((View) v.getParent()).getTag())) return (android.widget.FrameLayout) v;
        if (v instanceof android.view.ViewGroup) { android.view.ViewGroup g = (android.view.ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) { android.widget.FrameLayout f = findWeatherCard(g.getChildAt(i)); if (f != null) return f; } }
        return null;
    }
    boolean skeletonShot;
    /** Cold start before any answer: blinking placeholder cards for the tiles and the weather. */
    @Test public void skeletonTablet() throws Exception { skeletonShot = true; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "skeleton_tablet8"); }
    @Test public void skeletonPhone() throws Exception { skeletonShot = true; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "skeleton_phone"); }
    @Test public void skeletonLightTablet() throws Exception { skeletonShot = true; themeShot = "light"; run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "skeleton_light_tablet8"); }
    @Test public void skeletonLightPhone() throws Exception { skeletonShot = true; themeShot = "light"; run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "skeleton_light_phone"); }
    @Test public void phone() throws Exception { run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone"); }
    /** The whole phone dashboard on a very tall screen, to see the quick-actions pills at the bottom. */
    @Test public void phoneFull() throws Exception { run("iw-w392dp-h2000dp-port-xxhdpi", 1176, 6000, "phone_full"); }
    /** Screen saver over sample photos (drawn here, no real photos), on the tablet and on a phone. */
    @Test public void saverTablet() throws Exception { saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_tablet8"); }
    @Test public void saverPhone() throws Exception { saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_phone"); }
    /** The same on a Saturday (fixed time, Sat 2026-12-12 15:42 Tel Aviv): the end-of-Shabbat time under the clock. */
    @Test public void saverShabbatTablet() throws Exception { shabbat(); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_shabbat_tablet8"); }
    @Test public void saverShabbatPhone() throws Exception { shabbat(); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_shabbat_phone"); }
    /** Half an hour after: "השבת יצאה" (Sat 2026-12-12 17:35 Tel Aviv). */
    @Test public void saverShabbatOutTablet() throws Exception { shabbat(17, 35); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_shabbat_out_tablet8"); }
    @Test public void saverShabbatOutPhone() throws Exception { shabbat(17, 35); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_shabbat_out_phone"); }
    /** Hanukkah, third day (Mon 2026-12-07 10:15 Tel Aviv): menorah and greeting at the top centre. */
    @Test public void saverHanukkahTablet() throws Exception { shabbat(2026, 11, 7, 10, 15); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_hanukkah_tablet8"); }
    @Test public void saverHanukkahPhone() throws Exception { shabbat(2026, 11, 7, 10, 15); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_hanukkah_phone"); }
    /** The same evening after sunset (17:30): the fourth candle, "יום רביעי של חנוכה". */
    @Test public void saverHanukkahEveningTablet() throws Exception { shabbat(2026, 11, 7, 17, 30); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_hanukkah_evening_tablet8"); }
    /** Sukkot, third day (Mon 2026-09-28): greeting without a menorah. */
    @Test public void saverSukkotTablet() throws Exception { shabbat(2026, 8, 28, 10, 15); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_sukkot_tablet8"); }
    @Test public void saverSukkotPhone() throws Exception { shabbat(2026, 8, 28, 10, 15); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_sukkot_phone"); }
    /** Every holiday icon (one date each) on the tablet, to check how they look. */
    @Test public void saverAllIcons() throws Exception {
        int[][] days = {{2026, 8, 12}, {2026, 8, 21}, {2026, 8, 28}, {2026, 9, 3}, {2026, 11, 7}, {2027, 0, 23}, {2027, 2, 23}, {2027, 3, 24}, {2027, 4, 12}, {2027, 4, 25}, {2027, 5, 11}};
        String[] names = {"rosh", "kippur", "sukkot", "shmini", "hanukkah", "tubishvat", "purim", "pesach", "independence", "lagbaomer", "shavuot"};
        // (y, month0, d); dates chosen below are checked by name in the file names only
        for (int i = 0; i < days.length; i++) { shabbat(days[i][0], days[i][1], days[i][2], 10, 15); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "icon_" + names[i]); }
    }
    /** Friday 2026-12-11 14:00: "כניסת שבת" and sunset. */
    @Test public void saverFridayTablet() throws Exception { shabbat(2026, 11, 11, 14, 0); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_friday_tablet8"); }
    @Test public void saverFridayPhone() throws Exception { shabbat(2026, 11, 11, 14, 0); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_friday_phone"); }
    /** First day of Pesach, Thu 2027-04-22 12:00: "צאת החג". */
    @Test public void saverChagTablet() throws Exception { shabbat(2027, 3, 22, 12, 0); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_chag_tablet8"); }
    @Test public void saverChagPhone() throws Exception { shabbat(2027, 3, 22, 12, 0); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_chag_phone"); }
    @Test public void saverPortraitPhotoTablet8() throws Exception { portraitPhoto = true; try { saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_portrait_photo_tablet8"); } finally { portraitPhoto = false; } }
    @Test public void saverNewsTablet() throws Exception { news = "ראש הממשלה הודיע הערב על כינוס הקבינט המדיני־ביטחוני בעקבות ההתפתחויות בצפון, ושרי הממשלה יגיעו לישיבה מיוחדת שתעסוק גם בהיערכות לקראת החורף ובתקציב המדינה לשנה הבאה"; shabbat(11, 0); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_news_tablet8"); }
    @Test public void saverNewsPhone() throws Exception { news = "ראש הממשלה הודיע הערב על כינוס הקבינט המדיני־ביטחוני בעקבות ההתפתחויות בצפון, ושרי הממשלה יגיעו לישיבה מיוחדת שתעסוק גם בהיערכות לקראת החורף ובתקציב המדינה לשנה הבאה"; shabbat(2026, 11, 12, 17, 10); saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_news_phone"); }
    @Test public void saverNewsShortTablet() throws Exception { news = "מבזק קצר: שריפה בחיפה"; shabbat(2026, 11, 12, 17, 10); saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_news_short_tablet8"); }
    /**
     * Frames of the motion: the digits of the dashboard clock and of the screen saver clock rolling, and the 8 ways out
     * of the screen saver. tools/screenshot/motion-video.sh makes an mp4 of them. The animators do not follow the
     * simulated clock in this environment, so each frame is put at its time by hand.
     */
    @Test public void motionVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("MOTION_VIDEO=1 only", "1".equals(System.getenv("MOTION_VIDEO")));
        final int w = 1920, h = 1040, ow = 1280, oh = 692;
        shabbat(2026, 11, 12, 11, 59);
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        View root = (View) get(a, "root");
        settle(a, w, h);
        Bitmap dash = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(dash));
        java.io.File dir = PhotoFrame.dir(a); dir.mkdirs();
        samplePhoto(new java.io.File(dir, "0000.jpg"), 1600, 1000);
        ScreenSaver s = new ScreenSaver(a, PhotoFrame.photos(a), () -> new java.util.HashSet<String>());
        s.setPhotoDates(f -> 1_700_000_000_000L);   // demo: a photo taken on 14 November 2023
        android.widget.FrameLayout stage = new android.widget.FrameLayout(a);
        android.widget.ImageView back = new android.widget.ImageView(a);
        back.setImageBitmap(dash);
        stage.addView(back, new android.widget.FrameLayout.LayoutParams(w, h));
        stage.addView(s, new android.widget.FrameLayout.LayoutParams(w, h));
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "motion"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        int[] n = {0};
        RollClock dashClock = findRoll(root);
        RollClock saverClock = (RollClock) get(s, "clock");
        dashClock.setTime("12:01", true); dashClock.setRollProgress(1f);   // the dashboard behind the saver shows the same time
        root.draw(new Canvas(dash));
        s.start();
        Object[] shown = (Object[]) get(s, "shown");
        for (int i = 0; i < 100 && shown[0] == null && shown[1] == null; i++) { Thread.sleep(20); ShadowLooper.idleMainLooper(); }
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
        // 1. the dashboard clock: 11:59 -> 12:00 (the 1 and the 9 roll, the 5 too)
        dashClock.setTime("11:59", true);
        hold(root, w, h, ow, oh, out, n, "השעון בדשבורד", 10);
        dashClock.setTime("12:00", true);
        for (int i = 0; i <= 14; i++) { dashClock.setRollProgress(i / 14f); frame(root, w, h, ow, oh, out, n, "השעון בדשבורד"); }
        hold(root, w, h, ow, oh, out, n, "השעון בדשבורד", 10);
        // 2. the screen saver clock: 12:00 -> 12:01
        saverClock.setTime("12:00", true);
        hold(stage, w, h, ow, oh, out, n, "השעון בשומר המסך", 10);
        saverClock.setTime("12:01", true);
        for (int i = 0; i <= 14; i++) { saverClock.setRollProgress(i / 14f); frame(stage, w, h, ow, oh, out, n, "השעון בשומר המסך"); }
        hold(stage, w, h, ow, oh, out, n, "השעון בשומר המסך", 8);
        // 3. the ways out
        String[] names = {"יציאה: מעבר בדהייה", "יציאה: התכווצות", "יציאה: התקרבות", "יציאה: החלקה למעלה", "יציאה: החלקה למטה", "יציאה: החלקה שמאלה", "יציאה: החלקה ימינה", "יציאה: הפיכת דף"};
        for (int st = 0; st < names.length; st++) {
            s.exitFrame(st, 0f);
            hold(stage, w, h, ow, oh, out, n, names[st], 8);
            for (int i = 0; i <= 13; i++) { s.exitFrame(st, i / 13f); frame(stage, w, h, ow, oh, out, n, names[st]); }
            hold(stage, w, h, ow, oh, out, n, names[st], 4);
        }
        s.stop();
        ScreenSaver.fixedNow = -1;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    /**
     * Frames of the screen saver's slow zoom, as usual and toward the faces, on a landscape photo and on a portrait one
     * (FACE_VIDEO=1; tools/screenshot/video.sh faceZoomVideoFrames FACE_VIDEO face). FaceDetector is native and does not
     * run here, so the faces are given as the detector would report them; the zoom itself is the app's (FaceFocus).
     * The 13.5 s of a photo are played in 3 s.
     */
    @Test public void faceZoomVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("FACE_VIDEO=1 only", "1".equals(System.getenv("FACE_VIDEO")));
        final int w = 1920, h = 1040, ow = 1280, oh = 692;
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers("iw-w960dp-h520dp-land-xhdpi");
        RuntimeEnvironment.setFontScale(1f);
        battery();
        shabbat(2026, 11, 10, 10, 15);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "face"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        int[] n = {0};
        float[][] group = {{430, 330, 34, 0.6f}, {560, 350, 32, 0.55f}};
        float[][] one = {{520, 330, 64, 0.6f}};
        faceScene(a, w, h, ow, oh, out, n, 1600, 1000, group, false, "זום רגיל");
        faceScene(a, w, h, ow, oh, out, n, 1600, 1000, group, true, "זום לפנים");
        faceScene(a, w, h, ow, oh, out, n, 1000, 1600, one, false, "תמונה לאורך: זום רגיל");
        faceScene(a, w, h, ow, oh, out, n, 1000, 1600, one, true, "תמונה לאורך: זום לפנים");
        ScreenSaver.fixedNow = -1;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    void faceScene(MainActivity a, int w, int h, int ow, int oh, java.io.File out, int[] n, int pw, int ph, float[][] faces,
                   boolean toFaces, String label) throws Exception {
        java.io.File dir = PhotoFrame.dir(a); dir.mkdirs();
        for (java.io.File f : dir.listFiles()) f.delete();
        peoplePhoto(new java.io.File(dir, "0000.jpg"), pw, ph, faces);
        ScreenSaver s = new ScreenSaver(a, PhotoFrame.photos(a), () -> new java.util.HashSet<String>());
        s.setPhotoDates(f -> 0);   // no date line: the label of the video is in that corner
        s.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        s.layout(0, 0, w, h);
        s.start();
        Object[] shown = (Object[]) get(s, "shown");
        for (int i = 0; i < 100 && shown[0] == null && shown[1] == null; i++) { Thread.sleep(20); ShadowLooper.idleMainLooper(); }
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
        android.widget.ImageView v = ((android.widget.ImageView[]) get(s, "layers"))[(Integer) get(s, "active")];
        Bitmap b = (Bitmap) shown[(Integer) get(s, "active")];
        v.animate().cancel();
        boolean fit = v.getScaleType() == android.widget.ImageView.ScaleType.FIT_CENTER;
        float base = fit && b.getHeight() > b.getWidth() ? 1.5f : 1f;
        float[] p = toFaces ? FaceFocus.plan(w, h, b.getWidth(), b.getHeight(), fit, base, FaceFocus.box(faces, pw, ph))
                : new float[]{base, 0, 0, base * FaceFocus.ZOOM, w * 0.015f, h * 0.015f};
        v.setAlpha(1f);
        int frames = 75;
        for (int i = 0; i <= frames; i++) {
            float t = i / (float) frames;
            v.setScaleX(p[0] + (p[3] - p[0]) * t); v.setScaleY(p[0] + (p[3] - p[0]) * t);
            v.setTranslationX(p[1] + (p[4] - p[1]) * t); v.setTranslationY(p[2] + (p[5] - p[2]) * t);
            frame(s, w, h, ow, oh, out, n, label);
            if (i == 0 || i == frames) hold(s, w, h, ow, oh, out, n, label, 12);
        }
        s.stop();
    }

    /** A made-up photo with people: the faces as FaceDetector reports them (point between the eyes, eye distance). */
    static void peoplePhoto(java.io.File f, int w, int h, float[][] faces) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, 0xFF3B6FB6, 0xFFF2B880, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p); p.setShader(null);
        p.setColor(0xFF4F7A45); c.drawOval(-w * 0.2f, h * 0.62f, w * 0.7f, h * 1.4f, p);
        p.setColor(0xFF2F5A34); c.drawOval(w * 0.35f, h * 0.7f, w * 1.3f, h * 1.5f, p);
        int[] shirts = {0xFFB0413E, 0xFF3E6DB0};
        for (int i = 0; i < faces.length; i++) {
            float x = faces[i][0], y = faces[i][1], e = faces[i][2];
            p.setColor(shirts[i % shirts.length]); c.drawOval(x - 2.2f * e, y + 1.9f * e, x + 2.2f * e, y + 9f * e, p);
            p.setColor(0xFF4A3426); c.drawCircle(x, y - 0.2f * e, 1.35f * e, p);
            p.setColor(0xFFE8B996); c.drawOval(x - 1.15f * e, y - 0.9f * e, x + 1.15f * e, y + 1.7f * e, p);
            p.setColor(0xFF222222); c.drawCircle(x - e / 2, y, e * 0.13f, p); c.drawCircle(x + e / 2, y, e * 0.13f, p);
            p.setColor(0xFFB5524A); c.drawOval(x - 0.4f * e, y + 0.85f * e, x + 0.4f * e, y + 1.1f * e, p);
        }
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, o); }
    }

    /** Page changes (settings, calendar, school) as video frames; run through tools/screenshot/transition-video.sh. */
    @Test public void transitionVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("TRANSITION_VIDEO=1 only", "1".equals(System.getenv("TRANSITION_VIDEO")));
        final int w = 1920, h = 1040, ow = 1280, oh = 692;
        shabbat(2026, 11, 12, 11, 59);
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        java.lang.reflect.Method ss = MainActivity.class.getDeclaredMethod("showSettings", Palette.class);
        java.lang.reflect.Method sp = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        java.lang.reflect.Method oc = MainActivity.class.getDeclaredMethod("openCalendar");
        java.lang.reflect.Method cc = MainActivity.class.getDeclaredMethod("closeCalendar");
        java.lang.reflect.Method os = MainActivity.class.getDeclaredMethod("openSchool");
        java.lang.reflect.Method cs = MainActivity.class.getDeclaredMethod("closeSchool");
        for (java.lang.reflect.Method m : new java.lang.reflect.Method[]{sm, ss, sp, oc, cc, os, cs}) m.setAccessible(true);
        sm.invoke(a, false);
        settle(a, w, h);
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "transition"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        int[] n = {0};
        View stage = a.findViewById(android.R.id.content);
        String[] label = {""};
        Runnable[] steps = {
            () -> { try { ss.invoke(a, (Object) null); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { sp.invoke(a, "saver", null); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { ss.invoke(a, (Object) null); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { sm.invoke(a, false); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { oc.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { cc.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { os.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } },
            () -> { try { cs.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } },
        };
        String[] names = {"פתיחה: דשבורד ← הגדרות", "פתיחה: הגדרות ← עמוד הגדרות", "סגירה: עמוד הגדרות ← הגדרות", "סגירה: הגדרות ← דשבורד",
            "פתיחה: דשבורד ← לוח שנה", "סגירה: לוח שנה ← דשבורד", "פתיחה: דשבורד ← תפריט בית ספר", "סגירה: תפריט בית ספר ← דשבורד"};
        for (int i = 0; i < steps.length; i++) {
            settle(a, w, h);
            hold(stage, w, h, ow, oh, out, n, "", 8);
            steps[i].run();
            PageSlide ps = (PageSlide) get(a, "pageSlide");
            org.junit.Assert.assertNotNull("no slide for " + names[i], ps);
            ps.freeze();
            for (int k = 0; k <= 14; k++) { ps.setProgress(k / 14f); frame(stage, w, h, ow, oh, out, n, names[i]); }
            ps.finish();
            settle(a, w, h);
            hold(stage, w, h, ow, oh, out, n, "", 4);
        }
        ScreenSaver.fixedNow = -1;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    /** The games tray and Falquarium (zoom, title, map, play, whirlpool, menu, win, lose), on the tablet and the phone. */
    @Test public void gameShots() throws Exception {
        gameShot("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8");
    }
    @Test public void gameShotsPhone() throws Exception {
        gameShot("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone");
    }

    void gameShot(String q, int w, int h, String name) throws Exception {
        shabbat(2026, 11, 10, 10, 15);
        MainActivity a = sample(q);
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        settle(a, w, h);
        call(a, "openTray");
        settle(a, w, h);
        View stage = a.getWindow().getDecorView();
        save(stage, w, h, "games_tray_" + name);
        call(a, "openGame");
        GameZoom z = (GameZoom) get(a, "gameFrame");
        z.freeze();
        AquaView v = (AquaView) get(a, "aquaView");
        v.freeze();
        for (int i = 0; i < 30; i++) v.advance(0.04f);
        z.setProgress(0.45f);
        save(stage, w, h, "game_zoom_" + name);
        z.finish();
        for (int i = 0; i < 40; i++) v.advance(0.04f);
        save(stage, w, h, "game_title_" + name);
        // the map in challenge mode with four levels done
        v.save().unlocked[1] = 5;
        v.startGame(true);
        for (int i = 0; i < 40; i++) v.advance(0.04f);
        save(stage, w, h, "game_map_" + name);
        // the reset asks first; "ביטול" keeps the levels
        v.tapAt(v.resetRect().centerX(), v.resetRect().centerY());
        for (int i = 0; i < 10; i++) v.advance(0.04f);
        save(stage, w, h, "game_map_reset_" + name);
        v.tapAt(v.cardRect(1).centerX(), v.cardRect(1).centerY());
        org.junit.Assert.assertEquals(5, v.save().unlocked[1]);
        v.tapAt(v.resetRect().centerX(), v.resetRect().centerY());
        v.tapAt(v.cardRect(0).centerX(), v.cardRect(0).centerY());
        org.junit.Assert.assertEquals(1, v.save().unlocked[1]);
        v.save().unlocked[1] = 5;
        // level 6 (the reef): corals, the chest a third full, a rich tank
        v.tapAt(v.nodeRect(4).centerX(), v.nodeRect(4).centerY());
        AquaSim g = v.sim();
        g.invaderT = 1e9f;
        g.money = 5000;
        v.tapAt(v.shopFor(AquaSim.BUY_CORAL).centerX(), v.shopFor(AquaSim.BUY_CORAL).centerY());
        v.tapAt(v.shopFor(AquaSim.BUY_CORAL).centerX(), v.shopFor(AquaSim.BUY_CORAL).centerY());
        v.tapAt(v.shopFor(AquaSim.BUY_LANTERN).centerX(), v.shopFor(AquaSim.BUY_LANTERN).centerY());
        for (int i = 0; i < 3; i++) v.tapAt(v.shopFor(AquaSim.BUY_ZARZIR).centerX(), v.shopFor(AquaSim.BUY_ZARZIR).centerY());
        for (AquaSim.Coral k : g.corals) { k.stage = 2; k.grow = 1f; }
        g.money = 640;
        g.chest = g.goal() / 3;
        for (int i = 0; i < 90; i++) v.advance(0.04f);
        for (AquaSim.Fish f : g.fish) { f.stage = Math.max(f.stage, 1); f.hunger = 0f; f.coinT = 0.4f; }
        for (int i = 0; i < 30; i++) v.advance(0.04f);
        v.tapAt(v.screenX(g.width * 0.45f), v.screenY(320f));
        for (int i = 0; i < 6; i++) v.advance(0.04f);
        save(stage, w, h, "game_" + name);
        g.spawnInvader(AquaSim.WHIRL);
        for (int i = 0; i < 40; i++) v.advance(0.04f);
        save(stage, w, h, "game_invader_" + name);
        v.toggleMenu();
        for (int i = 0; i < 10; i++) v.advance(0.04f);
        save(stage, w, h, "game_menu_" + name);
        v.toggleMenu();
        // the squid shadow hunting: the fish it is after carries a red ring
        g.invader = null;
        g.spawnInvader(AquaSim.SHADOW);
        for (int i = 0; i < 80 && !(g.invader != null && g.invader.hunting() && g.invader.target != null); i++) { for (AquaSim.Fish f : g.fish) f.hunger = 0f; v.advance(0.04f); }
        for (int i = 0; i < 12; i++) { for (AquaSim.Fish f : g.fish) f.hunger = 0f; v.advance(0.04f); }
        save(stage, w, h, "game_hunt_" + name);
        // a full chest: the level is won
        g.invader = null;
        g.money = 1_000_000;
        for (int i = 0; i < 200 && !g.won; i++) { v.tapAt(v.shopFor(-1).centerX(), v.shopFor(-1).centerY()); v.advance(0.04f); }
        for (int i = 0; i < 45; i++) v.advance(0.04f);
        save(stage, w, h, "game_win_" + name);
        // an empty tank in challenge mode: lost
        v.startLevel(2);
        AquaSim l = v.sim();
        l.invaderT = 1e9f;
        l.fish.clear();
        l.coins.clear();
        l.money = 10;
        for (int i = 0; i < 60; i++) v.advance(0.04f);
        save(stage, w, h, "game_lose_" + name);
        // night in the lagoon: three lantern fish light the water; and one sick fish
        ScreenSaver.fixedNow = new java.util.GregorianCalendar(2026, 11, 10, 20, 30).getTimeInMillis();
        v.save().challenge = false;
        v.startLevel(1);
        AquaSim nt = v.sim();
        for (int i = 0; i < 3; i++) nt.addFish(AquaSim.LANTERN, nt.width * (0.25f + 0.25f * i), 350f + 120f * i);
        for (int i = 0; i < 150; i++) { for (AquaSim.Fish f : nt.fish) if (f.kind == AquaSim.LANTERN) f.hunger = 0f; v.advance(0.04f); }
        AquaSim.Fish sickF = nt.fish.get(0);
        sickF.hunger = 55f;
        for (int i = 0; i < 20; i++) v.advance(0.04f);
        save(stage, w, h, "game_night_" + name);
        ScreenSaver.fixedNow = -1;
        // the last level in challenge mode: every fish kind and helper, bought through the (scrolling) shop
        v.save().challenge = true;
        v.startLevel(8);
        AquaSim cr = v.sim();
        cr.invaderT = 1e9f;
        cr.money = 50_000;
        int[] buyAll = {AquaSim.BUY_SPINE, AquaSim.BUY_SEAHORSE, AquaSim.BUY_PUFFER, AquaSim.BUY_OCTOPUS, AquaSim.BUY_TURTLE, AquaSim.BUY_CLAM,
                AquaSim.BUY_LANTERN, AquaSim.BUY_ZARZIR, AquaSim.BUY_ZARZIR, AquaSim.BUY_CORAL};
        for (int it : buyAll) {
            android.graphics.RectF bq = v.shopFor(it);
            v.tapAt(bq.centerX(), bq.bottom - bq.height() * 0.2f);
        }
        org.junit.Assert.assertEquals(4, cr.helpers.size());
        for (int i = 0; i < 120; i++) { for (AquaSim.Fish f : cr.fish) f.hunger = 0f; v.advance(0.04f); }
        cr.money = 2400;
        cr.chest = cr.goal() / 4;
        for (AquaSim.Helper hp : cr.helpers) if (hp.kind == AquaSim.PUFFER) hp.puff = 0.8f;
        for (int i = 0; i < 4; i++) v.advance(0.04f);
        save(stage, w, h, "game_creatures_" + name);
        // a long press on a shop item explains it; the tank waits meanwhile
        android.graphics.RectF tq = v.shopFor(AquaSim.BUY_TURTLE);
        v.longPressAt(tq.centerX(), tq.centerY());
        org.junit.Assert.assertTrue(v.helpOpen());
        float simT = cr.time;
        for (int i = 0; i < 10; i++) v.advance(0.04f);
        org.junit.Assert.assertEquals(simT, cr.time, 0f);
        save(stage, w, h, "game_help_" + name);
        v.tapAt(w / 2f, h / 2f);
        org.junit.Assert.assertFalse(v.helpOpen());
        // the shop scrolled to its far end
        v.dragShop(10_000f);
        for (int i = 0; i < 4; i++) v.advance(0.04f);
        save(stage, w, h, "game_shopend_" + name);
        // a level started with the screen the other way, then turned: food falls where the finger is,
        // and the tank (and the size of the fish) follows the new shape
        {
            int ow = h, oh = w;
            stage.measure(View.MeasureSpec.makeMeasureSpec(ow, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(oh, View.MeasureSpec.EXACTLY));
            stage.layout(0, 0, ow, oh);
            v.startLevel(3);
            AquaSim rt = v.sim();
            rt.invaderT = 1e9f;
            float fishX = rt.fish.get(0).x / rt.width;
            stage.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            stage.layout(0, 0, w, h);
            rt.pellets.clear();
            float tx = w * 0.8f, ty = v.screenY(300f);
            android.view.MotionEvent me = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, tx, ty, 0);
            v.dispatchTouchEvent(me);
            org.junit.Assert.assertEquals(1, rt.pellets.size());
            org.junit.Assert.assertEquals(tx, v.screenX(rt.pellets.get(0).x), 2f);
            org.junit.Assert.assertEquals(w, v.screenX(rt.width), 2f);
            org.junit.Assert.assertEquals(fishX, rt.fish.get(0).x / rt.width, 0.001f);
            for (int i = 0; i < 20; i++) v.advance(0.04f);
            save(stage, w, h, "game_turned_" + name);
        }
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    static void save(View v, int w, int h, String name) throws Exception {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));
        try (FileOutputStream o = new FileOutputStream(System.getProperty("shot.dir", "target") + "/" + name + ".png")) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /**
     * Falquarium video (GAME_VIDEO=1; tools/screenshot/game-video.sh): the card button, the games tray, the game zooming
     * out of its icon, the title, the level map, a level played to a full chest (feeding, growing, coins, the shop, a
     * coral, the whirlpool), the menu, and the game closing back into its icon. Runs the real views at 25 fps and writes
     * the sounds played to sound.wav next to the frames.
     */
    @Test public void gameVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("GAME_VIDEO=1 only", "1".equals(System.getenv("GAME_VIDEO")));
        final int w = 1920, h = 1040, ow = 1280, oh = 692;
        shabbat(2026, 11, 10, 10, 15);
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        settle(a, w, h);
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "game"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        int[] n = {0};
        final java.util.List<int[]> sounds = new java.util.ArrayList<>();
        AquaSound.recorder = k -> sounds.add(new int[]{n[0], k});
        View stage = a.getWindow().getDecorView();
        hold(stage, w, h, ow, oh, out, n, "כפתור הקלף ליד גלגל השיניים", 25);
        call(a, "openTray");
        PageSlide ps = (PageSlide) get(a, "pageSlide");
        if (ps != null) {
            ps.freeze();
            for (int k = 0; k <= 10; k++) { ps.setProgress(k / 10f); frame(stage, w, h, ow, oh, out, n, "מגש האפליקציות"); }
            ps.finish();
        }
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "מגש האפליקציות", 20);
        // the game grows out of its icon
        call(a, "openGame");
        GameZoom z = (GameZoom) get(a, "gameFrame");
        z.freeze();
        AquaView v = (AquaView) get(a, "aquaView");
        v.freeze();
        int musicAt = n[0];   // the music starts with the game
        for (int k = 0; k <= 11; k++) {
            float t = k / 11f;
            z.setProgress(1f - (float) Math.pow(1f - t, 3));
            v.advance(0.04f);
            frame(stage, w, h, ow, oh, out, n, "זום פנימה");
        }
        z.finish();
        play(v, stage, w, h, ow, oh, out, n, "מסך הפתיחה", 70);
        v.tapAt(v.calmRect().centerX(), v.calmRect().centerY());
        play(v, stage, w, h, ow, oh, out, n, "מפת השלבים", 45);
        v.save().unlocked[0] = 5;
        v.openMap();
        play(v, stage, w, h, ow, oh, out, n, "מפת השלבים", 30);
        v.tapAt(v.modeRect(true).centerX(), v.modeRect(true).centerY());
        play(v, stage, w, h, ow, oh, out, n, "מעבר למצב אתגר", 35);
        v.tapAt(v.modeRect(false).centerX(), v.modeRect(false).centerY());
        play(v, stage, w, h, ow, oh, out, n, "חזרה למצב רגוע", 35);
        v.tapAt(v.nodeRect(4).centerX(), v.nodeRect(4).centerY());
        play(v, stage, w, h, ow, oh, out, n, "שלב 5 · שונית", 70);
        AquaSim g = v.sim();
        g.invaderT = 1e9f;
        AquaSim.Fish f0 = g.fish.get(0);
        for (AquaSim.Fish f : g.fish) { f.hunger = 8f; f.fed = 2; }
        v.tapAt(v.screenX(f0.x + f0.face * 70f), v.screenY(f0.y - 60f));
        playUntil(v, stage, w, h, ow, oh, out, n, "האכלה וגדילה", 90, () -> f0.stage >= 1);
        play(v, stage, w, h, ow, oh, out, n, "גדילה", 15);
        // coins
        for (AquaSim.Fish f : g.fish) { f.hunger = 0f; f.coinT = 0.2f; }
        play(v, stage, w, h, ow, oh, out, n, "מטבעות", 30);
        for (AquaSim.Coin c : new java.util.ArrayList<>(g.coins)) { v.tapAt(v.screenX(c.x), v.screenY(c.y)); play(v, stage, w, h, ow, oh, out, n, "איסוף", 4); }
        // a fish nobody fed gets sick: pale, slow, sinking, a warning mark; food makes it well
        AquaSim.Fish sk = g.fish.get(g.fish.size() - 1);
        sk.hunger = 45f;
        play(v, stage, w, h, ow, oh, out, n, "דג חולה: לא האכילו אותו", 50);
        v.tapAt(v.screenX(sk.x + sk.face * 70f), v.screenY(sk.y - 60f));
        playUntil(v, stage, w, h, ow, oh, out, n, "האכלה מבריאה אותו", 90, () -> sk.sick == 0f);
        play(v, stage, w, h, ow, oh, out, n, "בריא", 20);
        // the shop: a coral, a lantern fish
        g.money += 1500;
        play(v, stage, w, h, ow, oh, out, n, "חנות", 12);
        v.tapAt(v.shopFor(AquaSim.BUY_CORAL).centerX(), v.shopFor(AquaSim.BUY_CORAL).centerY());
        play(v, stage, w, h, ow, oh, out, n, "אלמוג", 40);
        v.tapAt(v.shopFor(AquaSim.BUY_LANTERN).centerX(), v.shopFor(AquaSim.BUY_LANTERN).centerY());
        play(v, stage, w, h, ow, oh, out, n, "דג-מנורה", 50);
        for (AquaSim.Coral k : g.corals) { k.stage = 2; k.grow = 1f; }
        play(v, stage, w, h, ow, oh, out, n, "האלמוג גדל", 25);
        // the whirlpool
        g.spawnInvader(AquaSim.WHIRL);
        play(v, stage, w, h, ow, oh, out, n, "מערבולת!", 60);
        for (int k = 0; k < 40 && g.invader != null && !g.invader.fleeing(); k++) {
            v.tapAt(v.screenX(g.invader.x), v.screenY(g.invader.y));
            play(v, stage, w, h, ow, oh, out, n, "מפרקים את המערבולת", 4);
        }
        play(v, stage, w, h, ow, oh, out, n, "המערבולת נעלמה", 30);
        // the chest fills: the level is won
        g.money += 6000;
        for (int k = 0; k < 60 && !g.won; k++) {
            v.tapAt(v.shopFor(-1).centerX(), v.shopFor(-1).centerY());
            play(v, stage, w, h, ow, oh, out, n, "מילוי התיבה", 6);
        }
        play(v, stage, w, h, ow, oh, out, n, "השלב הושלם!", 90);
        // the floating menu, then out
        v.tapAt(v.cardRect(1).centerX(), v.cardRect(1).centerY());
        play(v, stage, w, h, ow, oh, out, n, "למפה", 45);
        v.tapAt(v.menuRect().centerX(), v.menuRect().centerY());
        play(v, stage, w, h, ow, oh, out, n, "תפריט", 25);
        v.tapAt(v.cardRect(4).centerX(), v.cardRect(4).centerY());   // "יציאה מהמשחק": closes into the icon
        settle(a, w, h);
        for (int k = 0; k <= 9; k++) {
            float t = k / 9f;
            z.setProgress(1f - t * t * (3f - 2f * t));
            frame(stage, w, h, ow, oh, out, n, "זום החוצה");
        }
        z.finish();
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "חזרה למגש", 20);
        AquaSound.recorder = null;
        int[] kinds = new int[sounds.size()];
        float[] at = new float[sounds.size()];
        for (int i = 0; i < kinds.length; i++) { kinds[i] = sounds.get(i)[1]; at[i] = sounds.get(i)[0] / 25f; }
        short[] fx = AquaSfx.mix(kinds, at, n[0] / 25f + 0.5f);
        short[] mu = AquaMusic.pcm();   // the background loop under the effects, at the tablet's relative volume (0.6 / 0.7)
        int musicFrom = (int) (musicAt / 25f * AquaSfx.RATE);
        for (int i = musicFrom; i < fx.length; i++) {
            int sv = fx[i] + Math.round(mu[(i - musicFrom) % mu.length] * (0.6f / 0.7f));
            fx[i] = (short) Math.max(-32768, Math.min(32767, sv));
        }
        java.nio.file.Files.write(new java.io.File(out, "sound.wav").toPath(), AquaSfx.wav(fx));
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    static void play(AquaView v, View stage, int w, int h, int ow, int oh, java.io.File out, int[] n, String label, int frames) throws Exception {
        for (int i = 0; i < frames; i++) { v.advance(0.04f); frame(stage, w, h, ow, oh, out, n, label); }
    }

    static void playUntil(AquaView v, View stage, int w, int h, int ow, int oh, java.io.File out, int[] n, String label, int max, java.util.function.BooleanSupplier done) throws Exception {
        for (int i = 0; i < max && !done.getAsBoolean(); i++) { v.advance(0.04f); frame(stage, w, h, ow, oh, out, n, label); }
    }

    /** Moves inside the calendar (days, views) and the school menu (days) as video frames; tools/screenshot/video.sh withinVideoFrames WITHIN_VIDEO within. */
    @Test public void withinVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("WITHIN_VIDEO=1 only", "1".equals(System.getenv("WITHIN_VIDEO")));
        final int w = 1920, h = 1040, ow = 1280, oh = 692;
        shabbat(2026, 11, 12, 11, 59);
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        UiStore st = (UiStore) get(a, "store");
        CalendarEvents ce = new CalendarEvents();
        ce.add("אסיפת הורים", HebrewDate.rata(2026, 12, 7), CalendarEvents.ALL_DAY);
        ce.add("חוג כדורגל", HebrewDate.rata(2026, 12, 9), 17 * 60);
        st.calendarEvents = ce.toJson();
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        java.lang.reflect.Method oc = MainActivity.class.getDeclaredMethod("openCalendar");
        java.lang.reflect.Method cc = MainActivity.class.getDeclaredMethod("closeCalendar");
        java.lang.reflect.Method os = MainActivity.class.getDeclaredMethod("openSchool");
        java.lang.reflect.Method sl = MainActivity.class.getDeclaredMethod("slideWithin", int.class, Runnable.class);
        java.lang.reflect.Method rd = MainActivity.class.getDeclaredMethod("render");
        for (java.lang.reflect.Method m : new java.lang.reflect.Method[]{sm, oc, cc, os, sl, rd}) m.setAccessible(true);
        sm.invoke(a, false);
        settle(a, w, h);
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "within"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        int[] n = {0};
        View stage = a.findViewById(android.R.id.content);
        oc.invoke(a);
        ((PageSlide) get(a, "pageSlide")).finish();
        // each step is a state change inside the page, run through the same slide() the screen uses
        Object[][] steps = {
            {"לוח שנה: יום הבא", 1, (Runnable) () -> { try { set(a, "calDayOnce", true); set(a, "calAnchor", (Long) get(a, "calAnchor") + 1); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"לוח שנה: יום קודם", -1, (Runnable) () -> { try { set(a, "calAnchor", (Long) get(a, "calAnchor") - 1); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"לוח שנה: מעבר לתצוגת שבוע", 1, (Runnable) () -> { try { set(a, "calDayOnce", false); st.calendarView = CalendarScreen.WEEK; rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"לוח שנה: מעבר לתצוגת חודש", 1, (Runnable) () -> { try { st.calendarView = CalendarScreen.MONTH; rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"לוח שנה: חודש הבא", 1, (Runnable) () -> { try { set(a, "calAnchor", CalendarScreen.step(CalendarScreen.MONTH, (Long) get(a, "calAnchor"), 1)); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"לוח שנה: חזרה לתצוגת יום", -1, (Runnable) () -> { try { st.calendarView = CalendarScreen.DAY; rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
        };
        for (Object[] step : steps) play(a, stage, sl, step, w, h, ow, oh, out, n);
        cc.invoke(a);
        ((PageSlide) get(a, "pageSlide")).finish();
        os.invoke(a);
        ((PageSlide) get(a, "pageSlide")).finish();
        set(a, "schoolDay", 0);
        rd.invoke(a);
        Object[][] school = {
            {"בית ספר: יום ראשון ← שלישי", 1, (Runnable) () -> { try { set(a, "schoolDay", 2); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"בית ספר: שלישי ← חמישי", 1, (Runnable) () -> { try { set(a, "schoolDay", 4); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
            {"בית ספר: חמישי ← שני", -1, (Runnable) () -> { try { set(a, "schoolDay", 1); rd.invoke(a); } catch (Exception e) { throw new RuntimeException(e); } }},
        };
        for (Object[] step : school) play(a, stage, sl, step, w, h, ow, oh, out, n);
        // real swipes on the school menu, in view mode and then in edit mode
        set(a, "schoolDay", 2);
        rd.invoke(a);
        playSwipe(a, stage, 250, w, h, ow, oh, out, n, "בית ספר: החלקה ימינה (יום הבא)");
        playSwipe(a, stage, -250, w, h, ow, oh, out, n, "בית ספר: החלקה שמאלה (יום קודם)");
        set(a, "schoolEdit", true);
        rd.invoke(a);
        playSwipe(a, stage, 250, w, h, ow, oh, out, n, "מצב עריכה: החלקה ימינה (יום הבא)");
        playSwipe(a, stage, -250, w, h, ow, oh, out, n, "מצב עריכה: החלקה שמאלה (יום קודם)");
        ScreenSaver.fixedNow = -1;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }

    static void play(MainActivity a, View stage, java.lang.reflect.Method slide, Object[] step, int w, int h, int ow, int oh, java.io.File out, int[] n) throws Exception {
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "", 8);
        slide.invoke(a, step[1], step[2]);
        PageSlide ps = (PageSlide) get(a, "pageSlide");
        org.junit.Assert.assertNotNull("no slide for " + step[0], ps);
        ps.freeze();
        for (int k = 0; k <= 14; k++) { ps.setProgress(k / 14f); frame(stage, w, h, ow, oh, out, n, (String) step[0]); }
        ps.finish();
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "", 4);
    }

    static void playSwipe(MainActivity a, View stage, float dx, int w, int h, int ow, int oh, java.io.File out, int[] n, String label) throws Exception {
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "", 8);
        long t = 1000;
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 600, 500, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_MOVE, 600 + dx / 2, 500, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 100, android.view.MotionEvent.ACTION_UP, 600 + dx, 500, 0));
        PageSlide ps = (PageSlide) get(a, "pageSlide");
        org.junit.Assert.assertNotNull("no slide for " + label, ps);
        ps.freeze();
        for (int k = 0; k <= 14; k++) { ps.setProgress(k / 14f); frame(stage, w, h, ow, oh, out, n, label); }
        ps.finish();
        settle(a, w, h);
        hold(stage, w, h, ow, oh, out, n, "", 4);
    }

    /** A swipe on the school menu moves a day, in view and in edit mode; the ends do not wrap. */
    @Test public void schoolSwipe() throws Exception {
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        java.lang.reflect.Method os = MainActivity.class.getDeclaredMethod("openSchool");
        sm.setAccessible(true); os.setAccessible(true);
        sm.invoke(a, false); os.invoke(a);
        float d = a.getResources().getDisplayMetrics().density;
        for (boolean edit : new boolean[]{false, true}) {
            set(a, "schoolEdit", edit);
            org.junit.Assert.assertEquals(3, schoolSwipe(a, 2, 200 * d, 0));
            org.junit.Assert.assertEquals(1, schoolSwipe(a, 2, -200 * d, 10 * d));
            org.junit.Assert.assertEquals(2, schoolSwipe(a, 2, 40 * d, 0));
            org.junit.Assert.assertEquals(0, schoolSwipe(a, 0, -200 * d, 0));
            int last = SchoolMenu.DAYS.length - 1;
            org.junit.Assert.assertEquals(last, schoolSwipe(a, last, 200 * d, 0));
        }
    }

    int schoolSwipe(MainActivity a, int from, float dx, float dy) throws Exception {
        set(a, "schoolDay", from);
        long t = 1000;
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 600, 500, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_MOVE, 600 + dx / 2, 500 + dy / 2, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 100, android.view.MotionEvent.ACTION_UP, 600 + dx, 500 + dy, 0));
        PageSlide ps = (PageSlide) get(a, "pageSlide");
        if (ps != null) ps.finish();
        return (Integer) get(a, "schoolDay");
    }

    /** A horizontal swipe on the calendar pages it (right = next); a short or vertical one does not. */
    @Test public void calendarSwipe() throws Exception {
        MainActivity a = sample("iw-w960dp-h520dp-land-xhdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        java.lang.reflect.Method oc = MainActivity.class.getDeclaredMethod("openCalendar");
        sm.setAccessible(true); oc.setAccessible(true);
        sm.invoke(a, false); oc.invoke(a);
        long start = (Long) get(a, "calAnchor");
        float d = a.getResources().getDisplayMetrics().density;
        org.junit.Assert.assertEquals(start + 1, swipe(a, start, 200 * d, 0));
        org.junit.Assert.assertEquals(start, swipe(a, start + 1, -200 * d, 10 * d));
        org.junit.Assert.assertEquals(start, swipe(a, start, 40 * d, 0));
        org.junit.Assert.assertEquals(start, swipe(a, start, 200 * d, 300 * d));
    }

    long swipe(MainActivity a, long from, float dx, float dy) throws Exception {
        set(a, "calAnchor", from);
        set(a, "calDayOnce", true);
        long t = 1000;
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 600, 500, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_MOVE, 600 + dx / 2, 500 + dy / 2, 0));
        a.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 100, android.view.MotionEvent.ACTION_UP, 600 + dx, 500 + dy, 0));
        PageSlide ps = (PageSlide) get(a, "pageSlide");
        if (ps != null) ps.finish();
        return (Long) get(a, "calAnchor");
    }

    static RollClock findRoll(View v) {
        if (v instanceof RollClock) return (RollClock) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { RollClock r = findRoll(g.getChildAt(i)); if (r != null) return r; }
        }
        return null;
    }

    static void hold(View v, int w, int h, int ow, int oh, java.io.File out, int[] n, String label, int frames) throws Exception {
        for (int i = 0; i < frames; i++) frame(v, w, h, ow, oh, out, n, label);
    }

    static void frame(View v, int w, int h, int ow, int oh, java.io.File out, int[] n, String label) throws Exception {
        fixHs(v);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.scale(ow / (float) w, oh / (float) h);
        v.draw(c);
        c.setMatrix(null);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(30); p.setColor(0xFFFFFFFF); p.setShadowLayer(4, 0, 1, 0xFF000000); p.setTextAlign(android.graphics.Paint.Align.RIGHT);
        c.drawText(label, ow - 24, oh - 20, p);
        try (FileOutputStream o = new FileOutputStream(new java.io.File(out, String.format("m%04d.png", n[0]++)))) { bm.compress(Bitmap.CompressFormat.PNG, 90, o); }
    }

    /** Frames (25 per second) of the screen saver while three headlines change; tools/screenshot/news-video.sh makes an mp4 of them. */
    @Test public void newsVideoFrames() throws Exception {
        org.junit.Assume.assumeTrue("NEWS_VIDEO=1 only (350 frames)", "1".equals(System.getenv("NEWS_VIDEO")));
        android.animation.ValueAnimator.class.getMethod("setDurationScale", float.class).invoke(null, 1f);   // Robolectric plays animations instantly otherwise
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers("iw-w960dp-h520dp-land-xhdpi");
        RuntimeEnvironment.setFontScale(1f);
        battery();
        shabbat(11, 0);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        java.io.File dir = PhotoFrame.dir(a); dir.mkdirs();
        samplePhoto(new java.io.File(dir, "0000.jpg"), 1600, 1000);
        final int w = 1920, h = 1040, ow = 1280, oh = 693;
        ScreenSaver s = new ScreenSaver(a, PhotoFrame.photos(a), () -> new java.util.HashSet<String>());
        s.setPhotoDates(f -> 1_700_000_000_000L);   // demo: a photo taken on 14 November 2023
        s.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        s.layout(0, 0, w, h);
        ((android.view.ViewGroup) a.getWindow().getDecorView()).addView(s, new android.widget.FrameLayout.LayoutParams(w, h));   // attached: animations run only then
        final long t0 = ScreenSaver.fixedNow;
        final java.util.List<NewsFeed.Item> its = java.util.Arrays.asList(
                new NewsFeed.Item("הממשלה אישרה את תקציב המדינה לשנה הבאה לאחר דיון ארוך", t0 - 4 * 60_000L),
                new NewsFeed.Item("שריפה פרצה ביער ליד חיפה, כוחות הכיבוי פועלים במקום", t0 - 9 * 60_000L),
                new NewsFeed.Item("ראש הממשלה הודיע הערב על כינוס הקבינט המדיני־ביטחוני בעקבות ההתפתחויות בצפון, ושרי הממשלה יגיעו לישיבה מיוחדת שתעסוק גם בהיערכות לקראת החורף", t0 - 15 * 60_000L));
        s.setNewsSource(new ScreenSaver.NewsSource() {
            @Override public java.util.List<NewsFeed.Item> headlines(long now) { return its; }
            @Override public int rotateSec() { return 4; }
        });
        s.start();
        java.io.File out = new java.io.File(System.getProperty("shot.dir", "target"), "video"); out.mkdirs();
        for (java.io.File f : out.listFiles()) f.delete();
        Object[] shown = (Object[]) get(s, "shown");
        for (int i = 0; i < 100 && shown[0] == null && shown[1] == null; i++) { Thread.sleep(20); ShadowLooper.idleMainLooper(); }
        android.animation.ValueAnimator lastAnim = null;
        int animFrames = 0;
        for (int i = 0; i < 25 * 14; i++) {
            ScreenSaver.fixedNow += 40;
            ShadowLooper.idleMainLooper(40, java.util.concurrent.TimeUnit.MILLISECONDS);
            // Animators do not follow the simulated clock here: put the headline animation at this frame's time by hand.
            android.animation.ValueAnimator an = (android.animation.ValueAnimator) get(s, "newsAnim");
            if (an != lastAnim) { lastAnim = an; animFrames = 0; }
            if (an != null && animFrames * 40L <= an.getDuration()) an.setCurrentPlayTime(animFrames * 40L);
            animFrames++;
            fixHs(s);
            s.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            s.layout(0, 0, w, h);
            Bitmap bm = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            c.scale(ow / (float) w, oh / (float) h);
            s.draw(c);
            try (FileOutputStream o = new FileOutputStream(new java.io.File(out, String.format("f%04d.png", i)))) { bm.compress(Bitmap.CompressFormat.PNG, 90, o); }
        }
        s.stop();
        ScreenSaver.fixedNow = -1;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }
    static String news;
    static long fixedNowMs() { return ScreenSaver.fixedNow; }
    static boolean portraitPhoto;
    static final java.util.TimeZone DEFAULT_TZ = java.util.TimeZone.getDefault();
    static void shabbat() { shabbat(15, 42); }
    static void shabbat(int hh, int mm) { shabbat(2026, 11, 12, hh, mm); }
    static void shabbat(int y, int mo, int d, int hh, int mm) {
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Jerusalem"));
        c.clear(); c.set(y, mo, d, hh, mm, 0);
        ScreenSaver.fixedNow = c.getTimeInMillis();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Jerusalem")); // the clock shows device time
    }
    /** Settings > weather: forecast source (Open-Meteo, Google with the key box, Google that fell back with the reason). */
    @Test public void settingsWeather() throws Exception { settingsWeather("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, ""); }
    @Test public void settingsWeatherPhone() throws Exception { settingsWeather("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "_phone"); }
    void settingsWeather(String q, int w, int h, String sfx) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        UiStore st = (UiStore) get(a, "store"); st.city = "תל אביב"; st.place = "תל אביב-יפו"; st.lat = 32.08; st.lon = 34.78; st.save();
        java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        pm.setAccessible(true);
        pm.invoke(a, "weather", null); settle(a, w, h);
        snap((View) get(a, "root"), w, h, "settings_weather" + sfx);
        st.weatherProvider = Weather.SRC_METNO;
        Weather.Report r = new Weather.Report(); r.temp = 20; r.note = "MET Norway: HTTP 429 Too Many Requests";
        set(a, "weather", r);
        pm.invoke(a, "weather", null); settle(a, w, h);
        snap((View) get(a, "root"), w, h, "settings_weather_metno" + sfx);
    }

    /** The settings menu and some of its pages. */
    @Test public void settings() throws Exception { settings("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, ""); }
    @Test public void settingsPhone() throws Exception { settings("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "_phone"); }
    void settings(String q, int w, int h, String sfx) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        UiStore st = (UiStore) get(a, "store"); st.quietOn = true; st.newsOn = true; st.shabbatCity = "jlm"; st.save(); // show the quiet-hours card with its time buttons
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showSettings", Palette.class);
        java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        sm.setAccessible(true); pm.setAccessible(true);
        sm.invoke(a, (Object) null);
        settle(a, w, h);
        snap((View) get(a, "root"), w, h, "settings_menu" + sfx);
        for (String key : new String[]{"integrations", "tuya", "xiaomi", "lock", "google", "backup", "saver", "quiet", "alerts", "shabbat"}) {
            pm.invoke(a, key, null);
            settle(a, w, h);
            snap((View) get(a, "root"), w, h, "settings_" + key + sfx);
        }
        java.lang.reflect.Method dm = MainActivity.class.getDeclaredMethod("showDevices");
        dm.setAccessible(true); dm.invoke(a);
        settle(a, w, h);
        snap((View) get(a, "root"), w, h, "settings_devices" + sfx);
    }


    /** The Google connection and backup pages in each state: connected, no Drive permission, expired, waiting for the first-run choice. */
    @Test public void backupStates() throws Exception { backupStates("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, ""); }
    @Test public void backupStatesPhone() throws Exception { backupStates("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "_phone"); }
    void backupStates(String q, int w, int h, String sfx) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        android.content.SharedPreferences prefs = (android.content.SharedPreferences) get(a, "prefs");
        java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
        pm.setAccessible(true);
        String both = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly " + SettingsBackup.DRIVE_SCOPE;
        SecretStore.testKey = new javax.crypto.spec.SecretKeySpec(new byte[32], "AES");   // no Android Keystore under Robolectric
        SecretStore.saveValue(prefs, PhotoFrame.PREF_SECRET, "demo-secret");
        SecretStore.saveValue(prefs, PhotoFrame.PREF_REFRESH, "demo-refresh");
        long now = System.currentTimeMillis();
        prefs.edit().putString(PhotoFrame.PREF_CLIENT_ID, "demo.apps.example").putLong(PhotoFrame.PREF_ACCOUNT_AT, now)
                .putString(PhotoFrame.PREF_SCOPES, both).putLong(DriveBackup.PREF_OK_AT, now - 3 * 3600_000L).commit();
        ((android.content.Context) a).getSharedPreferences("smarthome_ui", android.content.Context.MODE_PRIVATE).edit().putString("ui_before_restore", "{}").commit();
        for (String key : new String[]{"google", "backup"}) { pm.invoke(a, key, null); settle(a, w, h); snap((View) get(a, "root"), w, h, "settings_" + key + "_ready" + sfx); }
        // a failed last try
        prefs.edit().putString(DriveBackup.PREF_ERROR, "Google Drive לא זמין כרגע. ננסה שוב בהמשך.").commit();
        pm.invoke(a, "backup", null); settle(a, w, h); 
        snap((View) get(a, "root"), w, h, "settings_backup_error" + sfx);
        prefs.edit().remove(DriveBackup.PREF_ERROR).commit();
        // waiting for the first-run choice
        prefs.edit().remove(DriveBackup.PREF_OK_AT).putInt(DriveBackup.PREF_CLOUD_N, 5).commit();
        pm.invoke(a, "backup", null); settle(a, w, h); snap((View) get(a, "root"), w, h, "settings_backup_choice" + sfx);
        prefs.edit().remove(DriveBackup.PREF_CLOUD_N).commit();
        // an old token: Photos only
        prefs.edit().putString(PhotoFrame.PREF_SCOPES, "https://www.googleapis.com/auth/photospicker.mediaitems.readonly").commit();
        for (String key : new String[]{"google", "backup"}) { pm.invoke(a, key, null); settle(a, w, h); snap((View) get(a, "root"), w, h, "settings_" + key + "_nodrive" + sfx); }
        // the token was dropped by Google: connect again
        SecretStore.saveValue(prefs, PhotoFrame.PREF_REFRESH, "");
        for (String key : new String[]{"google", "backup"}) { pm.invoke(a, key, null); settle(a, w, h); snap((View) get(a, "root"), w, h, "settings_" + key + "_expired" + sfx); }
    }

    static void settle(MainActivity a, int w, int h) throws Exception {
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 3; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
    }

    static void battery() {
        android.content.Intent b = new android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED);
        b.putExtra(android.os.BatteryManager.EXTRA_LEVEL, 76); b.putExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        b.putExtra(android.os.BatteryManager.EXTRA_STATUS, android.os.BatteryManager.BATTERY_STATUS_CHARGING);
        b.putExtra(android.os.BatteryManager.EXTRA_PLUGGED, 1);
        RuntimeEnvironment.getApplication().sendStickyBroadcast(b);
    }

    /** A made-up "photo": sky gradient, sun, hills. Landscape, so it fills the tablet. */
    static void samplePhoto(java.io.File f, int w, int h) throws Exception {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, 0xFF3B6FB6, 0xFFF2B880, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p); p.setShader(null);
        p.setColor(0xFFFFE7A8); c.drawCircle(w * 0.68f, h * 0.38f, h * 0.09f, p);
        p.setColor(0xFF4F7A45); c.drawOval(-w * 0.2f, h * 0.62f, w * 0.7f, h * 1.4f, p);
        p.setColor(0xFF2F5A34); c.drawOval(w * 0.35f, h * 0.7f, w * 1.3f, h * 1.5f, p);
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, o); }
    }

    void saver(String q, int w, int h, String name) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        battery();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        java.io.File dir = PhotoFrame.dir(a); dir.mkdirs();
        samplePhoto(new java.io.File(dir, "0000.jpg"), portraitPhoto ? 1000 : 1600, portraitPhoto ? 1600 : 1000);
        ScreenSaver s = new ScreenSaver(a, PhotoFrame.photos(a), () -> new java.util.HashSet<String>());
        s.setPhotoDates(f -> 1_700_000_000_000L);   // demo: a photo taken on 14 November 2023
        if (saverFamily) s.setFamily(sampleFamily());
        s.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        s.layout(0, 0, w, h);
        if (news != null) {
            final java.util.List<NewsFeed.Item> its = java.util.Collections.singletonList(new NewsFeed.Item(news, fixedNowMs() - 7 * 60_000L));
            s.setNewsSource(new ScreenSaver.NewsSource() {
                @Override public java.util.List<NewsFeed.Item> headlines(long now) { return its; }
                @Override public int rotateSec() { return 8; }
            });
        }
        s.start();
        // Wait (at most 2 s) until the first photo is on screen, instead of a fixed 2 s sleep.
        Object[] shown = (Object[]) get(s, "shown");
        for (int i = 0; i < 100 && shown[0] == null && shown[1] == null; i++) { Thread.sleep(20); ShadowLooper.idleMainLooper(); }
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS);
        fixHs(s);
        if (alertOverSaver) {
            MainActivity a2 = sample(q);
            android.widget.FrameLayout f = new android.widget.FrameLayout(a);
            f.addView(s, new android.widget.FrameLayout.LayoutParams(-1, -1));
            f.addView(alertBar(a2, RedAlert.Kind.ALERT, RedAlert.sampleAreas(), true));
            f.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            for (int pass = 0; pass < 3; pass++) {
                f.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                f.layout(0, 0, w, h);
                ShadowLooper.idleMainLooper();
                fixHs(f);
            }
            snap(f, w, h, name);
        } else snap(s, w, h, name);
        s.stop();
        ScreenSaver.fixedNow = -1;
        news = null;
        java.util.TimeZone.setDefault(DEFAULT_TZ);
    }


    // ---- red-alert banner: pre-alert, alert, release, a very long list, and the bar at the bottom ----
    @Test public void alertTablet() throws Exception { alerts("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8"); }
    @Test public void alertPhone() throws Exception { alerts("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone"); }
    @Test public void alertOverSaverTablet() throws Exception { alertOverSaver = true; try { saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "alert_saver_tablet8"); } finally { alertOverSaver = false; } }
    @Test public void alertOverSaverPhone() throws Exception { alertOverSaver = true; try { saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "alert_saver_phone"); } finally { alertOverSaver = false; } }
    boolean alertOverSaver;

    /** The bar the way renderAlert builds it (real layout params), moved from the decor view into the snapshot root. */
    View alertBar(MainActivity a, RedAlert.Kind k, List<String> areas, boolean top) throws Exception {
        UiStore st = (UiStore) get(a, "store");
        st.alertTop = top;
        RedAlert.Tracker t = (RedAlert.Tracker) get(a, "alerts");
        t.clear();
        t.feed(1000, new RedAlert.Msg(k, "", areas));
        java.lang.reflect.Method rm = MainActivity.class.getDeclaredMethod("renderAlert");
        rm.setAccessible(true);
        android.os.SystemClock.setCurrentTimeMillis(1000);
        rm.invoke(a);
        View b = (View) get(a, "banner");
        if (b == null || b.getParent() == null) throw new IllegalStateException("no banner for " + k);
        ((android.view.ViewGroup) b.getParent()).removeView(b);
        return b;
    }

    void alerts(String q, int w, int h, String sfx) throws Exception {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) many.addAll(RedAlert.sampleAreas());
        Object[][] cases = {
                {"alert_pre", RedAlert.Kind.PRE, RedAlert.sampleAreas(), true},
                {"alert_red", RedAlert.Kind.ALERT, RedAlert.sampleAreas(), true},
                {"alert_release", RedAlert.Kind.RELEASE, RedAlert.sampleAreas(), true},
                {"alert_long", RedAlert.Kind.ALERT, many, true},
                {"alert_one", RedAlert.Kind.ALERT, Arrays.asList("שדרות"), true},
                {"alert_bottom", RedAlert.Kind.ALERT, RedAlert.sampleAreas(), false}};
        for (Object[] c : cases) {
            MainActivity a = sample(q);
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            View b = alertBar(a, (RedAlert.Kind) c[1], (List<String>) c[2], (Boolean) c[3]);
            android.widget.FrameLayout root = (android.widget.FrameLayout) get(a, "root");
            root.addView(b);
            settle(a, w, h);
            snap(root, w, h, c[0] + "_" + (w > h ? "tablet8" : "phone"));
        }
    }

    static void snap(View root, int w, int h, String name) throws Exception {
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        try (FileOutputStream o = new FileOutputStream(System.getProperty("shot.dir", "target") + "/" + name + ".png")) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /** The activity with the sample data in place, before the main screen is built. */
    MainActivity sample(String q) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        battery();
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        Object store = get(a, "store");
        List<Device> ds = new ArrayList<>();
        String[][] t = {{"1","שולחן מטבח","dining"},{"2","מטבח","kitchen"},{"3","תאורה מרפסת","plant"},{"4","פינת אוכל","dining"},{"5","סלון","sofa"}};
        Device air = new Device(); air.id="ac1"; air.name="מזגן ראשי"; air.category="infrared_ac"; air.online=true; air.room="";
        ds.add(air);
        String[] icons = {"ceiling","kitchen","plant","dining","sofa"};
        for (int i = 0; i < 5; i++) {
            Device d = dev(t[i][0], t[i][1], "dj", i == 4 || i == 0);
            ds.add(d);
            UiStore.Override ov = new UiStore.Override(); ov.name = t[i][1]; ov.icon = icons[i];
            ((UiStore) store).overrides.put(d.id + "/switch_1", ov);
            ((UiStore) store).tileOrder.add(d.id + "/switch_1");
        }
        String[] more = {"חדר שינה","מסדרון","מקלחת","חדר ילדים","מרפסת שירות"};
        for (int i = 0; i < extraSwitches; i++) {
            Device d = dev("m" + i, more[i], "dj", i % 2 == 0);
            ds.add(d);
            ((UiStore) store).tileOrder.add(d.id + "/switch_1");
        }
        if (extraSwitches > 0) ((UiStore) store).tileOrder.add(2, Model.VACUUM_TILE);   // moved among the lights
        ((UiStore) store).city = "פתח תקווה"; ((UiStore) store).lat = 32; ((UiStore) store).lon = 34; ((UiStore) store).place = "פתח תקווה";
        Weather.Report r = new Weather.Report(); r.temp = 15; r.humidity = 88; r.code = 61; r.aqi = 20; r.fetchedAt = System.currentTimeMillis();
        int[] codes = {61,61,61,61,3}; double[] mx = {16,17,15,14,16}, mn = {12,12,10,10,11};
        r.days = new Weather.Day[5];
        for (int i = 0; i < 5; i++) { Weather.Day d = new Weather.Day(); d.date = "2026-12-0" + (6 + i); d.code = codes[i]; d.max = mx[i]; d.min = mn[i]; r.days[i] = d; }
        r.hours = new Weather.Hour[24];
        int[] hc = {61,61,63,61,3,3,2,1,0,0,1,2,3,3,61,80,95,61,3,2,1,0,0,1}; int[] hr = {70,80,90,60,20,10,10,0,0,0,5,10,20,30,60,70,80,70,30,10,0,0,0,5};
        for (int i = 0; i < 24; i++) {
            Weather.Hour h = new Weather.Hour(); int hh = (14 + i) % 24;
            h.time = "2026-12-" + (hh < 14 ? "09" : "08") + String.format("T%02d:00", hh); h.code = hc[i]; h.temp = 15 - Math.abs(hh - 14) % 12 * 0.6; h.rain = hr[i]; h.day = !wxNight && hh >= 6 && hh < 17; if (wxNight) h.code = i % 3 == 0 ? 2 : i % 3 == 1 ? 0 : 3;
            r.hours[i] = h;
        }
        if (wxNight) { r.code = 2; r.temp = 12; r.days[0].code = 2; }   // partly cloudy at night: moon behind a cloud
        set(a, "weather", r); set(a, "devices", ds); set(a, "weatherHourly", wxHourly);
        set(a, "acPower", true); set(a, "acMode", 1); set(a, "acTemp", 24); set(a, "acKnown", true); set(a, "acWind", 1);
        ((UiStore) store).acRemote = "ac1";
        Vacuum vc = (Vacuum) get(a, "vac");   // sample robot vacuum: no network, no account
        vc.did = "demo"; vc.name = "Xiaomi Robot Vacuum X20+"; vc.battery = vacBattery; vc.status = vacStatus; vc.error = vacError;
        if (skeletonShot) {
            set(a, "devices", new ArrayList<Device>()); set(a, "weather", null);
            set(a, "client", new TuyaClient("https://openapi.tuyaeu.com", "x", "y"));
            set(a, "acKnown", false);
            ((UiStore) store).widgetOrder.add(UiStore.sensorWidget("s1"));   // a saved sensor card whose device has not come yet
            Vacuum sv = (Vacuum) get(a, "vac"); sv.battery = -1; sv.status = ""; sv.polled = false;
        }
        return a;
    }

    /** One light offline ("לא מחובר" tile, greyed) and the night-mode light picked in the device page. */
    @Test public void offlineTablet() throws Exception { offline("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "offline_tablet8"); }
    @Test public void offlinePhone() throws Exception { offline("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "offline_phone"); }
    void offline(String q, int w, int h, String name) throws Exception {
        MainActivity a = sample(q);
        List<Device> ds = (List<Device>) get(a, "devices");
        for (Device d : ds) if ("3".equals(d.id)) d.online = false;
        ((UiStore) get(a, "store")).nightTile = "5/switch_1";
        set(a, "acCmdAt", 1767261120000L);   // a command sent earlier: "נשלח HH:mm" under the temperature
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        settle(a, w, h);
        snap((View) get(a, "root"), w, h, name);
        java.lang.reflect.Method dm = MainActivity.class.getDeclaredMethod("showDevices");
        dm.setAccessible(true); dm.invoke(a);
        settle(a, w, h * 2);   // the page scrolls: render it twice as tall to see the night-mode picker below the devices
        snap((View) get(a, "root"), w, h * 2, name.replace("offline", "night_picker"));
    }

    /** Custom layout: sizes as "id=s|m|l" (the same for the tablet and the phone); null = the automatic layout. */
    String[] flowSizes;
    String[] flowOrder;
    static final String T1 = "t:1/switch_1";
    void flow(String q, int w, int h, String name, boolean edit, String... sizes) throws Exception {
        flowSizes = sizes;
        editShot = edit;
        run(q, w, h, name);
    }
    static final String TAB = "iw-w960dp-h520dp-land-xhdpi", PH = "iw-w392dp-h850dp-port-xxhdpi";
    @Test public void flowDefaultTablet() throws Exception { flow(TAB, 1920, 1040, "flow_default_tablet8", false); }
    @Test public void flowSmallTablet() throws Exception { flow(TAB, 1920, 1040, "flow_small_tablet8", false, "w:ac=s", "t:vacuum=s", "w:weather=s", "w:clock=s", "q:quick=s", "w:sensor:s1=s"); }
    @Test public void flowMediumTablet() throws Exception { flow(TAB, 1920, 1040, "flow_medium_tablet8", false, "w:ac=m", "t:vacuum=m", "q:quick=m", T1 + "=l"); }
    @Test public void flowLargeTablet() throws Exception { flow(TAB, 1920, 1040, "flow_large_tablet8", false, "w:ac=l", "t:vacuum=l", "w:weather=l", T1 + "=l"); }
    @Test public void flowEditTablet() throws Exception { flow(TAB, 1920, 1040, "flow_edit_tablet8", true, "w:ac=m", "t:vacuum=s"); }
    @Test public void flowDefaultPhone() throws Exception { flow(PH, 1176, 2550, "flow_default_phone", false); }
    @Test public void flowSizesPhone() throws Exception { flow(PH, 1176, 2550, "flow_sizes_phone", false, "w:ac=s", "t:vacuum=m", "w:weather=s", T1 + "=l"); }
    @Test public void flowFreeTablet() throws Exception { flow(TAB, 1920, 1040, "flow_free_tablet8", false, "w:weather=5x6", "w:ac=4x2", "t:vacuum=3x4", "w:clock=3x2", "q:quick=7x2", T1 + "=2x4"); }
    @Test public void flowFreePhone() throws Exception { flow(PH, 1176, 2550, "flow_free_phone", false, "w:weather=6x4", "w:ac=3x4", "t:vacuum=3x2", "w:clock=6x2", "q:quick=6x2", T1 + "=3x6"); }
    @Test public void flowTiny1x1Tablet() throws Exception { flow(TAB, 1920, 1040, "flow_1x1_tablet8", false, T1 + "=1x1", "t:2/switch_1=1x1", "t:3/switch_1=1x1", "t:4/switch_1=2x2", "t:5/switch_1=1x4"); }
    @Test public void flowTiny1x1Phone() throws Exception { flow(PH, 1176, 2550, "flow_1x1_phone", false, T1 + "=1x1", "t:2/switch_1=1x1", "t:3/switch_1=1x1", "t:4/switch_1=2x2"); }
    @Test public void flowEdit1x1Tablet() throws Exception { flow(TAB, 1920, 1040, "flow_edit_1x1_tablet8", true, T1 + "=1x1", "t:2/switch_1=1x1", "t:3/switch_1=2x2", "w:ac=4x2"); }
    @Test public void flowEditFreeTablet() throws Exception { flow(TAB, 1920, 1040, "flow_edit_free_tablet8", true, "w:weather=4x6", "w:ac=3x2"); }
    @Test public void flowEditPhone() throws Exception { flow(PH, 1176, 2550, "flow_edit_phone", true, "w:ac=m", "t:vacuum=s"); }
    /** Edit mode on a page that scrolls, scrolled down: the cards stay under the header, never over it. */
    @Test public void flowEditScrolledPhone() throws Exception { scrollShotPx = 700; flow(PH, 1176, 2550, "flow_edit_scrolled_phone", true, "w:ac=m", "t:vacuum=s", "w:weather=l", T1 + "=l", "t:2/switch_1=l"); }
    /** The size chip in the automatic layout switches to the custom one; "cancel" restores the automatic one; "reset" drops the custom one. */
    @Test public void flowChipLifecycle() throws Exception {
        MainActivity a = sample(TAB);
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        UiStore st = (UiStore) get(a, "store");
        java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
        java.lang.reflect.Method chip = MainActivity.class.getDeclaredMethod("onSizeChip", String.class); chip.setAccessible(true);
        org.junit.Assert.assertFalse(st.flowOn);
        chip.invoke(a, "w:ac");
        org.junit.Assert.assertTrue(st.flowOn);
        org.junit.Assert.assertTrue("first chip tap turns the custom layout on, everything still automatic", st.sizesWide.isEmpty());
        org.junit.Assert.assertTrue(st.flowOrder.contains("w:ac") && st.flowOrder.contains("q:quick") && st.flowOrder.contains("t:vacuum"));
        java.lang.reflect.Method ss = MainActivity.class.getDeclaredMethod("setSize", String.class, String.class); ss.setAccessible(true);
        ss.invoke(a, "w:ac", "5x2");
        org.junit.Assert.assertEquals("5x2", st.sizesWide.get("w:ac"));
        org.junit.Assert.assertEquals("5x2", new UiStore(a).sizesWide.get("w:ac"));   // a free size survives a reload
        chip.invoke(a, "w:ac");   // in the custom layout the chip puts the item back to automatic
        org.junit.Assert.assertFalse("all automatic again: back to the automatic layout", st.flowOn);
        chip.invoke(a, "t:vacuum");
        org.junit.Assert.assertTrue(st.flowOn);
        java.lang.reflect.Method cm = MainActivity.class.getDeclaredMethod("cancelEdit"); cm.setAccessible(true); cm.invoke(a);
        org.junit.Assert.assertFalse("cancel restores the layout from when edit mode started", st.flowOn);
        org.junit.Assert.assertTrue(st.sizesWide.isEmpty());
        UiStore re = new UiStore(a);   // what was saved loads back
        org.junit.Assert.assertFalse(re.flowOn);
        st.flowOn = true; st.flowOrder.add("w:clock"); st.sizesPhone.put("w:clock", "l"); st.save();
        UiStore re2 = new UiStore(a);
        org.junit.Assert.assertTrue(re2.flowOn && re2.flowOrder.contains("w:clock") && "l".equals(re2.sizesPhone.get("w:clock")));
    }
    /** The corner handle: a drag to the left and down widens and heightens the card (RTL); a tap on an automatic card changes nothing. */
    @Test public void flowResizeHandleDrag() throws Exception {
        MainActivity a = sample(TAB);
        UiStore st = (UiStore) get(a, "store");
        st.flowOn = true;
        st.flowOrder.addAll(Arrays.asList("w:clock", "w:weather", "w:ac", T1));
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
        ShadowLooper.idleMainLooper();
        View root = (View) get(a, "root");
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1040, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 1040);
        View h = root.findViewWithTag("resize:" + T1);
        org.junit.Assert.assertNotNull("handle", h);
        long t0 = android.os.SystemClock.uptimeMillis();
        // a tap on a card that is still automatic keeps the custom layout
        h.dispatchTouchEvent(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 100, 100, 0));
        h.dispatchTouchEvent(MotionEvent.obtain(t0, t0 + 50, MotionEvent.ACTION_UP, 100, 100, 0));
        org.junit.Assert.assertTrue("tap on an automatic card keeps the layout", st.flowOn);
        org.junit.Assert.assertNull(st.sizesWide.get(T1));
        ShadowLooper.idleMainLooper();
        root = (View) get(a, "root");
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1040, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 1040);
        h = root.findViewWithTag("resize:" + T1);
        long t1 = android.os.SystemClock.uptimeMillis();
        h.dispatchTouchEvent(MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, 1000, 500, 0));
        h.dispatchTouchEvent(MotionEvent.obtain(t1, t1 + 20, MotionEvent.ACTION_MOVE, 1000 - 2 * 140, 500 + 130, 0));
        h.dispatchTouchEvent(MotionEvent.obtain(t1, t1 + 40, MotionEvent.ACTION_UP, 1000 - 2 * 140, 500 + 130, 0));
        ShadowLooper.idleMainLooper();   // the size is saved after the touch, not inside it
        String got = st.sizesWide.get(T1);
        org.junit.Assert.assertNotNull("a size was stored", got);
        int[] g = DashLayout.parse(got);
        int[] def = DashLayout.span(DashLayout.TILE, "", true);
        org.junit.Assert.assertTrue("wider and taller than the default: " + got, g[0] > def[0] && g[1] > def[1]);
    }
    /** The hide button of the custom layout maps every kind of item to the right hidden set. */
    @Test public void flowHideOverlayMapping() throws Exception {
        MainActivity a = sample(TAB);
        UiStore st = (UiStore) get(a, "store");
        st.flowOn = true;
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
        ShadowLooper.idleMainLooper();
        for (String id : new String[]{"w:ac", "t:vacuum", T1, "w:weather"}) {
            View root = (View) get(a, "root");
            View h = root.findViewWithTag("hide:" + id);
            org.junit.Assert.assertNotNull("hide button of " + id, h);
            h.performClick();
            ShadowLooper.idleMainLooper();
        }
        org.junit.Assert.assertTrue(st.hiddenWidgets.contains(UiStore.W_AC) && st.hiddenWidgets.contains(UiStore.W_WEATHER));
        org.junit.Assert.assertTrue(st.hiddenTiles.contains(Model.VACUUM_TILE) && st.hiddenTiles.contains("1/switch_1"));
    }
    boolean hiddenShot;
    /** A narrow phone (360dp): the edit header still fits in one row with the hidden-items count. */
    @Test public void editHiddenNarrowPhone() throws Exception { hiddenShot = true; editShot = true; run("iw-w360dp-h780dp-port-xxhdpi", 1080, 2340, "edit_hidden_narrow_phone"); }
    @Test public void flowEditHiddenPhone() throws Exception { hiddenShot = true; flow(PH, 1176, 2550, "flow_edit_hidden_phone", true, "w:ac=m"); }
    @Test public void editHiddenPhone() throws Exception { hiddenShot = true; editShot = true; run(PH, 1176, 2550, "edit_hidden_phone"); }
    /** An open popup does not survive a rebuilt root, and expand works again afterwards. */
    @Test public void popupAfterRootRebuilt() throws Exception {
        MainActivity a = sample(TAB);
        UiStore st = (UiStore) get(a, "store");
        st.flowOn = true; st.sizesWide.put("w:ac", "s");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        ShadowLooper.idleMainLooper();
        java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("openPopup", String.class, View.class);
        pm.setAccessible(true);
        java.util.Map<String, View> cells = (java.util.Map<String, View>) get(a, "flowCells");
        pm.invoke(a, "w:ac", cells.get("w:ac"));
        org.junit.Assert.assertNotNull(get(a, "popupScrim"));
        sm.invoke(a, false);   // leaving to settings and back builds a new root
        org.junit.Assert.assertNull("the old popup is forgotten", get(a, "popupScrim"));
        ShadowLooper.idleMainLooper();
        cells = (java.util.Map<String, View>) get(a, "flowCells");
        pm.invoke(a, "w:ac", cells.get("w:ac"));
        org.junit.Assert.assertNotNull("expand opens again", get(a, "popupScrim"));
        java.lang.reflect.Method cp = MainActivity.class.getDeclaredMethod("closePopup", boolean.class);
        cp.setAccessible(true); cp.invoke(a, false);
        org.junit.Assert.assertNull(get(a, "popupScrim"));
    }
    @Test public void flowDragKeepsHiddenPlaces() throws Exception {
        MainActivity a = sample(TAB);
        UiStore st = (UiStore) get(a, "store");
        st.flowOn = true;
        st.flowOrder.addAll(Arrays.asList("w:clock", "w:weather", "w:ac", "t:vacuum", T1, "t:2/switch_1", "t:3/switch_1", "q:quick"));
        st.hiddenTiles.add("2/switch_1");   // hidden: not on screen, but its place is kept
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        ShadowLooper.idleMainLooper();
        java.lang.reflect.Method dm = MainActivity.class.getDeclaredMethod("onDrop", String.class, String.class);
        dm.setAccessible(true); dm.invoke(a, "w:clock", "t:3/switch_1");
        List<String> o = st.flowOrder;
        org.junit.Assert.assertTrue("the hidden tile keeps its slot: " + o, o.indexOf("t:2/switch_1") > o.indexOf(T1) && o.indexOf("t:2/switch_1") < o.indexOf("q:quick"));
        org.junit.Assert.assertTrue("the dragged item moved: " + o, o.indexOf("w:clock") > o.indexOf("w:weather"));
    }

    static DragEvent dragEv(int action, float x, float y, Object local, boolean result) throws Exception {
        for (java.lang.reflect.Method m : DragEvent.class.getDeclaredMethods()) {
            if (!m.getName().equals("obtain") || m.getParameterCount() < 8) continue;
            m.setAccessible(true);
            Class<?>[] pt = m.getParameterTypes();
            Object[] args = new Object[pt.length];
            int f = 0;
            for (int i = 0; i < pt.length; i++) {
                if (pt[i] == int.class) args[i] = i == 0 ? action : 0;
                else if (pt[i] == float.class) args[i] = f == 0 ? x : f == 1 ? y : 0f; 
                else if (pt[i] == boolean.class) args[i] = result;
                else if (pt[i] == Object.class) args[i] = local;
                else if (pt[i] == android.content.ClipDescription.class) args[i] = new android.content.ClipDescription("id", new String[]{"text/plain"});
                if (pt[i] == float.class) f++;
            }
            return (DragEvent) m.invoke(null, args);
        }
        throw new IllegalStateException("no DragEvent.obtain");
    }
    /**
     * A drag through the attached view tree (started, moved, dropped, ended) between widgets, in the automatic and the
     * custom layout, also with the page rebuilt in the middle of the drag. The drop is applied only after the drag ends.
     */
    @Test public void editDragWidgets() throws Exception {
        java.lang.reflect.Method rm = MainActivity.class.getDeclaredMethod("render"); rm.setAccessible(true);
        for (String q : new String[]{TAB, PH}) for (int mode = 0; mode < 4; mode++) {
            boolean renderMid = mode >= 2;
            MainActivity a = sample(q);
            UiStore st = (UiStore) get(a, "store");
            if (mode % 2 == 1) st.flowOn = true;
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
            int w = q == TAB ? 1920 : 1176, h = q == TAB ? 1040 : 2550;
            View decor = a.getWindow().getDecorView();
            a.getWindowManager().addView(decor, a.getWindow().getAttributes());   // attached, like on the device (drag focus needs a ViewRootImpl)
            settle(a, w, h);
            List<String> ids = new ArrayList<>(Arrays.asList("w:clock", "w:weather", "w:ac", "q:quick", T1));
            int moved = 0;
            for (String x : ids) for (String y : ids) {
                if (x.equals(y)) continue;
                View target = findDrag(decor, y);
                if (target == null) continue;
                int[] loc = new int[2]; target.getLocationInWindow(loc);
                float cx = loc[0] + target.getWidth() / 2f, cy = loc[1] + target.getHeight() / 2f;
                String before = st.flowOrder + "|" + st.widgetOrder + "|" + st.tileOrder;
                try {
                    decor.dispatchDragEvent(dragEv(DragEvent.ACTION_DRAG_STARTED, 5, 5, x, false));
                    decor.dispatchDragEvent(dragEv(DragEvent.ACTION_DRAG_LOCATION, cx - 3, cy - 3, x, false));
                    if (renderMid) { rm.invoke(a); settle(a, w, h); }   // something asked for a rebuild during the drag
                    decor.dispatchDragEvent(dragEv(DragEvent.ACTION_DRAG_LOCATION, cx, cy, x, false));
                    decor.dispatchDragEvent(dragEv(DragEvent.ACTION_DROP, cx, cy, x, false));
                    org.junit.Assert.assertEquals("nothing moves before the drag ends", before, st.flowOrder + "|" + st.widgetOrder + "|" + st.tileOrder);
                    decor.dispatchDragEvent(dragEv(DragEvent.ACTION_DRAG_ENDED, cx, cy, x, true));
                    settle(a, w, h);
                } catch (Throwable e) {
                    throw new AssertionError("drag " + x + " -> " + y + " in mode " + mode + " " + q, e);
                }
                if (!before.equals(st.flowOrder + "|" + st.widgetOrder + "|" + st.tileOrder)) moved++;
            }
            org.junit.Assert.assertTrue("drops were applied in mode " + mode + " " + q, moved > 0);
            a.getWindowManager().removeView(decor);
        }
    }
    /**
     * The crash from the device log: releasing the size corner rebuilt the page inside the touch, the removed handle got
     * a cancel that rebuilt it again, and the outer rebuild met a hole. Now the size is saved after the touch.
     */
    @Test public void resizeReleaseNoNestedRebuild() throws Exception {
        for (String q : new String[]{TAB, PH}) {
            MainActivity a = sample(q);
            UiStore st = (UiStore) get(a, "store");
            st.flowOn = true;
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
            int w = q == TAB ? 1920 : 1176, h = q == TAB ? 1040 : 2550;
            View decor = a.getWindow().getDecorView();
            a.getWindowManager().addView(decor, a.getWindow().getAttributes());
            settle(a, w, h);
            View handle = findTag(decor, "resize:w:clock");
            org.junit.Assert.assertNotNull("size handle " + q, handle);
            int[] loc = new int[2]; handle.getLocationInWindow(loc);
            float x = loc[0] + handle.getWidth() / 2f, y = loc[1] + handle.getHeight() / 2f;
            View cellBefore = ((java.util.Map<String, View>) get(a, "flowCells")).get("w:clock");
            long t0 = android.os.SystemClock.uptimeMillis();
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, x, y, 0));
            float dx = -(q == TAB ? 400 : 500);   // to the left: wider
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 50, android.view.MotionEvent.ACTION_MOVE, x + dx / 2, y + 150, 0));
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 100, android.view.MotionEvent.ACTION_MOVE, x + dx, y + 300, 0));
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 150, android.view.MotionEvent.ACTION_UP, x + dx, y + 300, 0));
            org.junit.Assert.assertSame("no rebuild inside the touch " + q, cellBefore, ((java.util.Map<String, View>) get(a, "flowCells")).get("w:clock"));
            settle(a, w, h);
            String size = (q == TAB ? st.sizesWide : st.sizesPhone).get("w:clock");
            org.junit.Assert.assertNotNull("size saved after the touch " + q, size);
            // a cancel (the gesture taken away) puts the cell back and saves nothing
            handle = findTag(decor, "resize:w:clock");
            handle.getLocationInWindow(loc);
            x = loc[0] + handle.getWidth() / 2f; y = loc[1] + handle.getHeight() / 2f;
            t0 = android.os.SystemClock.uptimeMillis();
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, x, y, 0));
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 50, android.view.MotionEvent.ACTION_MOVE, x + 300, y - 200, 0));
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 100, android.view.MotionEvent.ACTION_CANCEL, x + 300, y - 200, 0));
            settle(a, w, h);
            org.junit.Assert.assertEquals("cancel saves nothing " + q, size, (q == TAB ? st.sizesWide : st.sizesPhone).get("w:clock"));
            a.getWindowManager().removeView(decor);
        }
    }

    /** In the automatic layout the air conditioner and the quick actions move too (to the custom layout). */
    @Test public void autoDragAcAndQuick() throws Exception {
        for (String[] mv : new String[][]{{"w:ac", "w:clock"}, {"q:quick", "w:weather"}}) {
            MainActivity a = sample(TAB);
            UiStore st = (UiStore) get(a, "store");
            st.resetFlow();
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
            settle(a, 1920, 1040);
            java.lang.reflect.Method od = MainActivity.class.getDeclaredMethod("onDrop", String.class, String.class); od.setAccessible(true);
            od.invoke(a, mv[0], mv[1]);
            settle(a, 1920, 1040);
            org.junit.Assert.assertTrue("custom layout after moving " + mv[0], st.flowOn);
            org.junit.Assert.assertTrue(mv[0] + " before " + mv[1] + ": " + st.flowOrder, st.flowOrder.indexOf(mv[0]) >= 0 && st.flowOrder.indexOf(mv[0]) < st.flowOrder.indexOf(mv[1]));
        }
        // the card's frame takes a press on its buttons (a drag from anywhere), not one on an edit button
        MainActivity a = sample(TAB);
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
        settle(a, 1920, 1040);
        View root = (View) get(a, "root");
        for (String id : new String[]{"w:ac", "q:quick"}) {
            View hide = findTag(root, "resize:" + id);
            org.junit.Assert.assertNotNull("edit button of " + id, hide);
            android.view.ViewGroup f = (android.view.ViewGroup) hide.getParent();
            org.junit.Assert.assertTrue(id + " in an edit frame", f instanceof MainActivity.EditFrame);
            long t0 = android.os.SystemClock.uptimeMillis();
            org.junit.Assert.assertTrue(id + ": a press on the card is the frame's",
                    f.onInterceptTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, f.getWidth() / 2f, f.getHeight() / 2f, 0)));
            org.junit.Assert.assertFalse(id + ": a press on the size button is the button's",
                    f.onInterceptTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, hide.getLeft() + 5, hide.getTop() + 5, 0)));
        }
    }

    /** In edit mode a swipe on a card still scrolls the page (a drag there needs a long press). */
    @Test public void editSwipeScrolls() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            String q = mode < 2 ? PH : TAB;
            boolean flow = mode >= 1;
            int w = q == TAB ? 1920 : 1176, h = q == TAB ? 1040 : 2550;
            MainActivity a = sample(q);
            UiStore st = (UiStore) get(a, "store");
            if (flow) { st.flowOn = true; (q == TAB ? st.sizesWide : st.sizesPhone).put("w:ac", q == TAB ? "6x4" : "6x4"); }
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
            View decor = a.getWindow().getDecorView();
            a.getWindowManager().addView(decor, a.getWindow().getAttributes());
            settle(a, w, h);
            View ac = findTag(decor, "resize:w:ac");
            org.junit.Assert.assertNotNull("ac in mode " + mode, ac);
            View card = (View) ac.getParent();
            android.widget.ScrollView sv = null;
            for (android.view.ViewParent p = card.getParent(); p instanceof View; p = p.getParent()) if (p instanceof android.widget.ScrollView) { sv = (android.widget.ScrollView) p; break; }
            org.junit.Assert.assertNotNull("a scrolling page in mode " + mode, sv);
            int[] loc = new int[2]; card.getLocationInWindow(loc);
            float x = loc[0] + card.getWidth() / 2f, y = Math.min(h - 100, loc[1] + card.getHeight() / 2f);
            int before = sv.getScrollY();
            long t0 = android.os.SystemClock.uptimeMillis();
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, x, y, 0));
            for (int i = 1; i <= 10; i++) decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + i * 16, android.view.MotionEvent.ACTION_MOVE, x, y - i * 60, 0));
            decor.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 200, android.view.MotionEvent.ACTION_UP, x, y - 600, 0));
            org.junit.Assert.assertTrue("swipe on the air conditioner scrolls in mode " + mode + " (" + before + " -> " + sv.getScrollY() + ")", sv.getScrollY() > before + 100);
            org.junit.Assert.assertFalse("no drag from a swipe", Dragger.busy());
            a.getWindowManager().removeView(decor);
        }
    }

    static View findTag(View v, String tag) {
        if (tag.equals(v.getTag())) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            View r = findTag(((android.view.ViewGroup) v).getChildAt(i), tag);
            if (r != null) return r;
        }
        return null;
    }

    static View findDrag(View v, String id) {
        if (id.equals(v.getTag(DRAG_KEY))) return v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) {
            View r = findDrag(((android.view.ViewGroup) v).getChildAt(i), id);
            if (r != null) return r;
        }
        return null;
    }
    static final int DRAG_KEY = Dragger.TAG_KEY;

    /**
     * Every free size (all items of the custom layout at W x H at once), tablet and phone, in view and edit mode:
     * nothing sticks out of its card, no text is cut, and content stays clear of the corner buttons.
     * SIZES_REPORT=1 prints every problem instead of failing on the first size.
     */
    @Test public void flowEverySizeFits() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String q : new String[]{TAB, PH}) {
            boolean tab = q == TAB;
            int cols = tab ? 12 : 6, w = tab ? 1920 : 1176, h = tab ? 1040 : 2550;
            for (int sw = 1; sw <= cols; sw++) for (int sh = 1; sh <= 6; sh++) if (System.getenv("ONE") == null || System.getenv("ONE").equals(sw + "x" + sh)) for (int edit = 0; edit < 2; edit++) {
                MainActivity a = sample(q);
                UiStore st = (UiStore) get(a, "store");
                st.flowOn = true;
                for (String id : new String[]{"w:clock", "w:weather", "w:ac", "t:vacuum", T1, "t:2/switch_1", "q:quick"}) {
                    (tab ? st.sizesWide : st.sizesPhone).put(id, sw + "x" + sh);
                }
                st.overrides.get("2/switch_1").name = "תאורה מרפסת אחורית";   // a long name
                java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
                sm.setAccessible(true); sm.invoke(a, false);
                if (edit == 1) { java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a); }
                settle(a, w, h);
                java.util.Map<String, View> cells = (java.util.Map<String, View>) get(a, "flowCells");
                for (java.util.Map.Entry<String, View> c : cells.entrySet()) {
                    String where = (tab ? "tablet " : "phone ") + sw + "x" + sh + (edit == 1 ? " edit " : " view ") + c.getKey() + ": ";
                    tabletShot = tab;
                    checkCell(c.getValue(), where, problems);
                }
            }
        }
        // the automatic layout in edit mode: every card with its buttons
        for (String q : new String[]{TAB, PH}) for (int extra = 0; extra <= 4; extra += 4) {
            boolean tab = q == TAB;
            extraSwitches = extra;
            MainActivity a = sample(q);
            extraSwitches = 0;
            UiStore st0 = (UiStore) get(a, "store");
            st0.resetFlow();   // the loop above saved a custom layout; this part is about the automatic one
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a);
            settle(a, tab ? 1920 : 1176, tab ? 1040 : 2550);
            if (tab) {   // the automatic layout does not scroll on the tablet, in edit mode too
                List<View> all = new ArrayList<>();
                allViews((View) get(a, "root"), all);
                for (View v : all) if (v instanceof TileGrid && v.getParent() instanceof android.widget.ScrollView) {
                    View sv = (View) v.getParent();
                    if (v.getHeight() > sv.getHeight() + 2) problems.add("tablet auto+" + extra + " edit: the tiles scroll (" + v.getHeight() + " > " + sv.getHeight() + ")");
                }
            }
            List<View> btns = new ArrayList<>();
            buttons((View) get(a, "root"), btns);
            Set<View> cells = new LinkedHashSet<>();
            for (View b : btns) cells.add((View) b.getParent());
            org.junit.Assert.assertTrue("edit buttons in the automatic layout", cells.size() >= 6);
            for (View c : cells) {
                Object t = btns.get(0).getTag();
                String id = "";
                for (View b : btns) if (b.getParent() == c) id = String.valueOf(b.getTag()).replaceFirst("^(hide|resize):", "");
                checkCell(c, (tab ? "tablet " : "phone ") + "auto+" + extra + " edit " + id + ": ", problems);
            }
        }
        for (String p : problems) System.out.println("FIT " + p);
        if (System.getenv("SIZES_REPORT") == null) org.junit.Assert.assertTrue(problems.size() + " problems, first: " + (problems.isEmpty() ? "" : problems.get(0)), problems.isEmpty());
    }

    /** Position from the layout itself (the test's views are not attached to a window, so getLocationInWindow is 0). */
    static android.graphics.Rect winRect(View v) {
        float x = 0, y = 0;
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            x += p.getLeft() + p.getTranslationX();
            y += p.getTop() + p.getTranslationY();
            if (p != v) { x -= p.getScrollX(); y -= p.getScrollY(); }
        }
        return new android.graphics.Rect(Math.round(x), Math.round(y), Math.round(x) + v.getWidth(), Math.round(y) + v.getHeight());
    }

    static boolean shown(View v) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) {
            if (x.getVisibility() != View.VISIBLE || x.getAlpha() == 0f) return false;
        }
        return true;
    }

    static List<View> bgs = new ArrayList<>(), bgs3 = new ArrayList<>();
    static View cellRoot;
    static int depth(View v) {
        int n = 0;
        for (View p = v; p != null && p != cellRoot; p = p.getParent() instanceof View ? (View) p.getParent() : null) n++;
        return n;
    }
    static void leaves(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        Object t = v.getTag();
        if (t instanceof String && (((String) t).startsWith("hide:") || ((String) t).startsWith("resize:") || ((String) t).startsWith("expand:"))) return;
        if (v instanceof android.view.ViewGroup && !(v instanceof Skeleton)) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            if (v.getBackground() != null && depth(v) > 3) bgs.add(v);   // a chip or a button: its box must be inside too
            if (v.getBackground() != null && (depth(v) >= 3 || depth(v) == 2 && v.isClickable())) bgs3.add(v);   // ... and not under an edit button
            for (int i = 0; i < g.getChildCount(); i++) leaves(g.getChildAt(i), out);
            return;
        }
        if (v.getClass() == View.class || v.getWidth() == 0 || v.getHeight() == 0) return;
        if (v instanceof android.widget.TextView && ((android.widget.TextView) v).getText().length() == 0) return;
        out.add(v);
    }

    static void allViews(View v, List<View> out) {
        out.add(v);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) allViews(((android.view.ViewGroup) v).getChildAt(i), out);
    }

    static void buttons(View v, List<View> out) {
        Object t = v.getTag();
        if (t instanceof String && (((String) t).startsWith("hide:") || ((String) t).startsWith("resize:") || ((String) t).startsWith("expand:")) && v.getVisibility() == View.VISIBLE) out.add(v);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) buttons(((android.view.ViewGroup) v).getChildAt(i), out);
    }

    /** Where a view actually draws: the text's lines or the image's drawable, not the whole box. */
    static android.graphics.Rect inkRect(View l, android.graphics.Rect r) {
        if (l instanceof android.widget.TextView && ((android.widget.TextView) l).getLayout() != null) {
            android.widget.TextView tv = (android.widget.TextView) l;
            android.text.Layout lay = tv.getLayout();
            int availH = tv.getHeight() - tv.getExtendedPaddingTop() - tv.getExtendedPaddingBottom();
            int vg = tv.getGravity() & android.view.Gravity.VERTICAL_GRAVITY_MASK;
            int dy = vg == android.view.Gravity.CENTER_VERTICAL ? (availH - lay.getHeight()) / 2 : vg == android.view.Gravity.BOTTOM ? availH - lay.getHeight() : 0;
            float left = Float.MAX_VALUE, right = -Float.MAX_VALUE;
            for (int i = 0; i < lay.getLineCount(); i++) { left = Math.min(left, lay.getLineLeft(i)); right = Math.max(right, lay.getLineRight(i)); }
            int x0 = r.left + tv.getCompoundPaddingLeft() - tv.getScrollX(), y0 = r.top + tv.getExtendedPaddingTop() + Math.max(0, dy);
            return new android.graphics.Rect(x0 + Math.round(left), y0, x0 + Math.round(right), y0 + Math.min(lay.getHeight(), availH));
        }
        if (l instanceof RollClock) {   // draws its time centred in its box
            l.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int nw = Math.min(r.width(), l.getMeasuredWidth()), cx = r.centerX();
            return new android.graphics.Rect(cx - nw / 2, r.top, cx + nw / 2, r.bottom);
        }
        if (l instanceof android.widget.ImageView && ((android.widget.ImageView) l).getDrawable() != null) {
            android.widget.ImageView iv = (android.widget.ImageView) l;
            android.graphics.drawable.Drawable d = iv.getDrawable();
            android.graphics.RectF f = new android.graphics.RectF(0, 0, d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : iv.getWidth(), d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : iv.getHeight());
            if (iv.getImageMatrix() != null) iv.getImageMatrix().mapRect(f);
            android.graphics.Rect out = new android.graphics.Rect(r.left + iv.getPaddingLeft() + Math.round(f.left), r.top + iv.getPaddingTop() + Math.round(f.top),
                    r.left + iv.getPaddingLeft() + Math.round(f.right), r.top + iv.getPaddingTop() + Math.round(f.bottom));
            out.intersect(r);
            return out;
        }
        return r;
    }

    static boolean tabletShot;   // on the tablet the expand button sits a little outside the corner, by design
    static void checkCell(View cell, String where, List<String> problems) {
        android.graphics.Rect cr = winRect(cell);
        List<View> ls = new ArrayList<>(), bs = new ArrayList<>();
        bgs.clear(); bgs3.clear();
        cellRoot = cell;
        leaves(cell, ls);
        for (View g : bgs) {
            if (!shown(g)) continue;
            android.graphics.Rect r = winRect(g);
            if (r.left < cr.left - 2 || r.top < cr.top - 2 || r.right > cr.right + 2 || r.bottom > cr.bottom + 2) problems.add(where + g.getClass().getSimpleName() + " box sticks out of the card " + r.toShortString() + " in " + cr.toShortString());
        }
        buttons(cell, bs);
        int tol = 2;
        for (View g : bgs3) {   // a chip or a pill must not sit under an edit button either, not only its text
            if (!shown(g)) continue;
            android.graphics.Rect r = winRect(g);
            if (r.width() * (long) r.height() > cr.width() * (long) cr.height() / 2) continue;
            for (View b : bs) {
                android.graphics.Rect x = new android.graphics.Rect(r);
                if (x.intersect(winRect(b)) && x.width() > 4 && x.height() > 4) problems.add(where + g.getClass().getSimpleName() + " box under the button " + b.getTag() + " box " + r.toShortString() + " btn " + winRect(b).toShortString());
            }
        }
        for (View b : bs) {
            android.graphics.Rect br = winRect(b);
            if (br.left < cr.left - tol || br.top < cr.top - tol || br.right > cr.right + tol || br.bottom > cr.bottom + tol) {
                if (!String.valueOf(b.getTag()).startsWith("expand:") || !tabletShot) problems.add(where + "button " + b.getTag() + " outside the card");
            }
        }
        for (View l : ls) {
            if (!shown(l)) continue;
            android.graphics.Rect r = winRect(l);
            // the rain and the air conditioner's airflow are animated decoration, drawn under everything
            if (l instanceof RainView || l instanceof AirflowView) continue;
            // a 1x1 switch in edit mode is only its icon, with the two buttons in its corners
            if (where.contains(" 1x1 edit t:") && l instanceof android.widget.ImageView) continue;
            // a layer over the whole card (rain, airflow, a scrim) is decoration, not content
            if (!(l instanceof android.widget.TextView) && r.width() * (long) r.height() > cr.width() * (long) cr.height() / 2) continue;
            String name = l.getClass().getSimpleName() + (l instanceof android.widget.TextView ? " \"" + ((android.widget.TextView) l).getText() + "\"" : "");
            if (r.left < cr.left - tol || r.top < cr.top - tol || r.right > cr.right + tol || r.bottom > cr.bottom + tol) {
                problems.add(where + name + " sticks out of the card " + r.toShortString() + " in " + cr.toShortString());
            }
            android.graphics.Rect ink = inkRect(l, r);
            for (View b : bs) {
                android.graphics.Rect br = winRect(b);
                android.graphics.Rect x = new android.graphics.Rect(ink);
                if (x.intersect(br) && x.width() > 4 && x.height() > 4) problems.add(where + name + " under the button " + b.getTag() + b.getContentDescription() + " ink " + ink.toShortString() + " btn " + br.toShortString() + " cell " + cr.toShortString());
            }
            if (l instanceof android.widget.TextView) {
                android.widget.TextView tv = (android.widget.TextView) l;
                android.text.Layout lay = tv.getLayout();
                if (lay == null) continue;
                int avail = tv.getWidth() - tv.getTotalPaddingLeft() - tv.getTotalPaddingRight();
                boolean ell = false;
                for (int i = 0; i < lay.getLineCount(); i++) {
                    if (lay.getEllipsisCount(i) > 0) ell = true;
                    if (lay.getLineWidth(i) > avail + 2) problems.add(where + name + " cut sideways (" + Math.round(lay.getLineWidth(i)) + " > " + avail + ")");
                }
                int availH = tv.getHeight() - tv.getTotalPaddingTop() - tv.getTotalPaddingBottom();
                if (lay.getHeight() > availH + 3) problems.add(where + name + " cut at the bottom (" + lay.getHeight() + " > " + availH + ")");
                // cut by the card itself (an ancestor smaller than the text)
                for (View p = tv.getParent() instanceof View ? (View) tv.getParent() : null; p != null && p != cell; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
                    android.graphics.Rect pr = winRect(p), in = inkRect(tv, r);
                    if (in.left < pr.left - tol || in.right > pr.right + tol || in.top < pr.top - tol || in.bottom > pr.bottom + tol) { problems.add(where + name + " clipped by its parent " + p.getClass().getSimpleName()); break; }
                }
            }
        }
    }

    /** Development helper: FLOW_SIZES="id=WxH,..." FLOW_ALL=WxH FLOW_PHONE=1 FLOW_EDIT=1 FLOW_NAME=name. Skipped without FLOW_NAME. */
    @Test public void flowEnvShot() throws Exception {
        String name = System.getenv("FLOW_NAME");
        if (name == null) return;
        List<String> sz = new ArrayList<>();
        String all = System.getenv("FLOW_ALL");
        if (all != null) for (String id : new String[]{"w:clock", "w:weather", "w:ac", "t:vacuum", T1, "t:2/switch_1", "t:3/switch_1", "q:quick"}) sz.add(id + "=" + all);
        String list = System.getenv("FLOW_SIZES");
        if (list != null) sz.addAll(Arrays.asList(list.split(",")));
        boolean phone = System.getenv("FLOW_PHONE") != null;
        flow(phone ? PH : TAB, phone ? 1176 : 1920, phone ? 2550 : 1040, name, System.getenv("FLOW_EDIT") != null, sz.toArray(new String[0]));
    }
    String popupOpen;
    @Test public void flowPopupWeatherTablet() throws Exception { popupOpen = "w:weather"; flow(TAB, 1920, 1040, "flow_popup_weather_tablet8", false, "w:weather=s", "w:ac=s"); }
    @Test public void flowWeatherSizesTablet() throws Exception { flow(TAB, 1920, 1040, "flow_weather_m_tablet8", false, "w:weather=m", "w:clock=s", "w:ac=m", "t:vacuum=m"); }
    @Test public void flowPopupAcTablet() throws Exception { popupOpen = "w:ac"; flow(TAB, 1920, 1040, "flow_popup_ac_tablet8", false, "w:ac=s", "t:vacuum=s"); }
    @Test public void flowPopupVacuumTablet() throws Exception { popupOpen = "t:vacuum"; flow(TAB, 1920, 1040, "flow_popup_vacuum_tablet8", false, "w:ac=m", "t:vacuum=s"); }
    @Test public void flowPopupAcPhone() throws Exception { popupOpen = "w:ac"; flow(PH, 1176, 2550, "flow_popup_ac_phone", false, "w:ac=s", "t:vacuum=s"); }
    @Test public void flowSkeletonTablet() throws Exception {
        skeletonShot = true;
        flowOrder = new String[]{"w:clock", "w:weather", "w:sensor:s1", "w:ac", "t:vacuum", T1, "t:2/switch_1", "t:3/switch_1", "t:4/switch_1", "t:5/switch_1", "q:quick"};
        flow(TAB, 1920, 1040, "flow_skeleton_tablet8", false, "w:ac=m", "t:vacuum=s", T1 + "=l");
    }

    /** After the page has settled, scroll its ScrollView down by this many pixels (0 = no scroll). */
    int scrollShotPx;
    static android.widget.ScrollView findScroll(View v) {
        if (v instanceof android.widget.ScrollView) return (android.widget.ScrollView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { android.widget.ScrollView s = findScroll(g.getChildAt(i)); if (s != null) return s; }
        }
        return null;
    }
    void run(String q, int w, int h, String name) throws Exception {
        MainActivity a = sample(q);
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true);
        if (hiddenShot) ((UiStore) get(a, "store")).hiddenTiles.add("2/switch_1");
        if (flowSizes != null) {
            UiStore fs = (UiStore) get(a, "store");
            fs.flowOn = true;
            if (flowOrder != null) fs.flowOrder.addAll(Arrays.asList(flowOrder));
            for (String kv : flowSizes) {
                int i = kv.lastIndexOf('=');
                fs.sizesWide.put(kv.substring(0, i), kv.substring(i + 1));
                fs.sizesPhone.put(kv.substring(0, i), kv.substring(i + 1));
            }
        }
        sm.invoke(a, false);
        if (popupOpen != null) {
            ShadowLooper.idleMainLooper();
            java.util.Map<String, View> cells = (java.util.Map<String, View>) get(a, "flowCells");
            java.lang.reflect.Method pm = MainActivity.class.getDeclaredMethod("openPopup", String.class, View.class);
            pm.setAccessible(true); pm.invoke(a, popupOpen, cells.get(popupOpen));
        }
        if (vacBlack) { ((UiStore) get(a, "store")).override(Model.VACUUM_TILE).icon = Model.VACUUM_BLACK; sm.invoke(a, false); }
        if (themeShot != null) { ((UiStore) get(a, "store")).theme = themeShot; set(a, "pal", Palette.of(themeShot)); sm.invoke(a, false); }
        if (editShot) { java.lang.reflect.Method em = MainActivity.class.getDeclaredMethod("enterEdit"); em.setAccessible(true); em.invoke(a); }
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 5; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        fixHs(root);
        if (scrollShotPx > 0) {
            android.widget.ScrollView sv = findScroll(root);
            org.junit.Assert.assertNotNull("the page has a ScrollView", sv);
            sv.scrollTo(0, scrollShotPx);
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        try (FileOutputStream o = new FileOutputStream(System.getProperty("shot.dir", "target") + "/" + name + ".png")) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /**
     * Frames of the AC vapour for a short video: a grid of real AC cards, rows = mode (cool, heat, fan) and
     * columns = fan speed (low, mid, high). Runs only when SHOT_VIDEO names the frame folder (see README);
     * the clock moves 1/30 s between frames. Theme from SHOT_VIDEO_THEME (dark by default).
     */
    @Test public void acVideo() throws Exception {
        String out = System.getenv("SHOT_VIDEO");
        org.junit.Assume.assumeTrue(out != null && !out.isEmpty());
        String theme = System.getenv("SHOT_VIDEO_THEME") == null ? "dark" : System.getenv("SHOT_VIDEO_THEME");
        MainActivity a = sample("iw-w960dp-h520dp-land-hdpi");
        Object store = get(a, "store");
        ((UiStore) store).theme = theme;
        set(a, "pal", Palette.of(theme));
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        View root = (View) get(a, "root");
        java.lang.reflect.Method aw = MainActivity.class.getDeclaredMethod("acWidget", boolean.class);
        aw.setAccessible(true);
        float d = a.getResources().getDisplayMetrics().density;
        Palette pal = Palette.of(theme);
        android.widget.LinearLayout grid = new android.widget.LinearLayout(a);
        grid.setOrientation(android.widget.LinearLayout.VERTICAL);
        grid.setBackground(root.getBackground());
        grid.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        int[] modes = {0, 1, 3}; int[] winds = {1, 2, 3};
        String[] mn = {"קירור", "חימום", "מאוורר"}; String[] wn = {"נמוכה", "בינונית", "גבוהה"};
        for (int m = 0; m < 3; m++) {
            android.widget.LinearLayout row = new android.widget.LinearLayout(a);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            for (int k = 0; k < 3; k++) {
                set(a, "acMode", modes[m]); set(a, "acWind", winds[k]);
                android.widget.LinearLayout cell = new android.widget.LinearLayout(a);
                cell.setOrientation(android.widget.LinearLayout.VERTICAL);
                cell.addView(Views.text(a, mn[m] + " · מהירות " + wn[k], 15, pal.text, true));
                cell.addView((View) aw.invoke(a, true), new android.widget.LinearLayout.LayoutParams(-1, -2));
                android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins((int) (6 * d), (int) (4 * d), (int) (6 * d), (int) (4 * d));
                row.addView(cell, lp);
            }
            grid.addView(row);
        }
        int w = (int) (1400 * d) & ~1;
        grid.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = grid.getMeasuredHeight() & ~1;
        for (int pass = 0; pass < 3; pass++) {
            grid.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            grid.layout(0, 0, w, h);
            fixHs(grid);
        }
        new java.io.File(out).mkdirs();
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        List<AirflowView> airs = new ArrayList<>();
        findAir(grid, airs);
        int edge = 0;   // the strongest alpha that reaches the left, right or bottom edge of any AirflowView
        for (int f = 0; f < 180; f++) {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(33));
            for (AirflowView v : airs) {
                Bitmap ab = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
                v.draw(new Canvas(ab));
                int aw2 = ab.getWidth(), ah = ab.getHeight();
                for (int y = 0; y < ah; y++) edge = Math.max(edge, Math.max(ab.getPixel(0, y) >>> 24, ab.getPixel(aw2 - 1, y) >>> 24));
                for (int x = 0; x < aw2; x++) edge = Math.max(edge, ab.getPixel(x, ah - 1) >>> 24);
            }
            bm.eraseColor(0);
            grid.draw(new Canvas(bm));
            try (FileOutputStream o = new FileOutputStream(String.format("%s/f%04d.png", out, f))) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
        System.err.println("acVideo: max vapour alpha at the view edges = " + edge + "/255");
        org.junit.Assert.assertTrue("vapour is cut at the edge of its view (alpha " + edge + ")", edge <= 8);
    }

    /** Night mode switches the lights only when the scene ends, not when the pill is tapped; then the screen may go off. */
    @Test public void nightModeSwitchesAtEnd() throws Exception {
        MainActivity a = sample("iw-w960dp-h520dp-land-hdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        set(a, "resumed", true);
        // No network here: commands are dropped, so a failed send never flips the switch back during the test.
        set(a, "cmd", new java.util.concurrent.AbstractExecutorService() {
            public void execute(Runnable r) { }
            public void shutdown() { }
            public List<Runnable> shutdownNow() { return new ArrayList<>(); }
            public boolean isShutdown() { return false; }
            public boolean isTerminated() { return false; }
            public boolean awaitTermination(long t, java.util.concurrent.TimeUnit u) { return true; }
        });
        Device.Switch salon = null;
        for (Object o : (List<?>) get(a, "devices")) { Device d = (Device) o; if ("5".equals(d.id)) salon = d.switches.get(0); }
        org.junit.Assert.assertTrue(salon.on);
        java.lang.reflect.Method nm = MainActivity.class.getDeclaredMethod("nightMode");
        nm.setAccessible(true); nm.invoke(a);
        org.junit.Assert.assertNotNull(get(a, "goodnight"));
        org.junit.Assert.assertTrue("lights must wait for the end of the scene", salon.on);
        ShadowLooper.idleMainLooper(GoodnightView.DURATION_MS + 100, java.util.concurrent.TimeUnit.MILLISECONDS);
        org.junit.Assert.assertFalse("night mode turns the living room off at the end", salon.on);
        GoodnightView g = (GoodnightView) get(a, "goodnight");
        org.junit.Assert.assertTrue("ends on a black screen", g != null && g.isFinished() && !g.getKeepScreenOn());
        int keep = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        org.junit.Assert.assertEquals("then the tablet may go off (no keep-screen-on)", 0, a.getWindow().getAttributes().flags & keep);
        long now = android.os.SystemClock.uptimeMillis();
        g.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0));
        g.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_UP, 10, 10, 0));
        org.junit.Assert.assertNull(get(a, "goodnight"));
        org.junit.Assert.assertEquals("a tap brings back the dashboard that stays on", keep, a.getWindow().getAttributes().flags & keep);
    }

    /** The scene must turn black by the timer even when nothing draws it (Robolectric never draws here); a tap ends it. */
    @Test public void goodnightEndsByTimer() throws Exception {
        MainActivity a = sample("iw-w960dp-h520dp-land-hdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        set(a, "resumed", true);
        java.lang.reflect.Method sg = MainActivity.class.getDeclaredMethod("showGoodnight", boolean.class);
        sg.setAccessible(true); sg.invoke(a, false);
        org.junit.Assert.assertNotNull(get(a, "goodnight"));
        sg.invoke(a, false); // does not stack
        android.view.ViewGroup decor = (android.view.ViewGroup) a.getWindow().getDecorView();
        int n = decor.getChildCount();
        ShadowLooper.idleMainLooper(GoodnightView.DURATION_MS + 100, java.util.concurrent.TimeUnit.MILLISECONDS);
        GoodnightView g = (GoodnightView) get(a, "goodnight");
        org.junit.Assert.assertTrue("black screen after the scene", g != null && g.isFinished() && !g.getKeepScreenOn());
        org.junit.Assert.assertEquals(n, decor.getChildCount());
        long now = android.os.SystemClock.uptimeMillis();
        g.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0));
        g.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_UP, 10, 10, 0));
        org.junit.Assert.assertNull("a tap on the black screen brings the dashboard back", get(a, "goodnight"));
        org.junit.Assert.assertEquals(n - 1, decor.getChildCount());
    }

    /**
     * The "good night" scene over the real dashboard: 150 frames (5 s at 30 fps) into SHOT_VIDEO_GN, plus stills.
     * Runs only when SHOT_VIDEO_GN names the frame folder (see README); phone = SHOT_VIDEO_GN_PHONE=1.
     */
    @Test public void goodnightVideo() throws Exception {
        String out = System.getenv("SHOT_VIDEO_GN");
        org.junit.Assume.assumeTrue(out != null && !out.isEmpty());
        boolean phone = "1".equals(System.getenv("SHOT_VIDEO_GN_PHONE"));
        int w = phone ? 1176 : 1920, h = phone ? 2550 : 1040;
        MainActivity a = sample(phone ? "iw-w392dp-h850dp-port-xxhdpi" : "iw-w960dp-h520dp-land-hdpi");
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 5; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        Bitmap base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(base));
        GoodnightView g = new GoodnightView(a);
        new java.io.File(out).mkdirs();
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        for (int f = 0; f < 150; f++) {
            Canvas c = new Canvas(bm);
            c.drawBitmap(base, 0, 0, null);
            g.drawScene(c, w, h, f / 149f);
            try (FileOutputStream o = new FileOutputStream(String.format("%s/f%04d.png", out, f))) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
    }

    static void findAir(View v, List<AirflowView> out) {
        if (v instanceof AirflowView) out.add((AirflowView) v);
        if (v instanceof android.view.ViewGroup)
            for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) findAir(((android.view.ViewGroup) v).getChildAt(i), out);
    }
    /**
     * Robolectric's native text layout puts a single-line, centred TextView's text a million pixels to the right
     * (the "scrolling" layout is that wide), so it never shows. Real devices do not do that; this only fixes the render.
     */
    // ---- holiday mode: the popup and the button (2 Sep 2026, ten days before Rosh Hashana) ----
    @Test public void holidayMenuTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_menu_tablet8", "menu", "ready"); }
    @Test public void holidayMenuPhone() throws Exception { holiday("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "holiday_menu_phone", "menu", "ready"); }
    @Test public void holidayMenuWaitingTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_menu_waiting_tablet8", "menu", "waiting"); }
    @Test public void holidayMenuFailedTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_menu_failed_tablet8", "menu", "failed"); }
    @Test public void holidayMenuLightTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_menu_light_tablet8", "menu", "ready", "light"); }
    @Test public void holidayPickerTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_picker_tablet8", "picker", "ready"); }
    @Test public void holidayPickerPhone() throws Exception { holiday("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "holiday_picker_phone", "picker", "ready"); }
    @Test public void holidayPreviewTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_preview_tablet8", "preview", "ready"); }
    @Test public void holidayPreviewPhone() throws Exception { holiday("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "holiday_preview_phone", "preview", "ready"); }
    @Test public void holidayErrorTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_error_tablet8", "error", "failed"); }
    @Test public void holidayDeleteTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_delete_tablet8", "delete", "ready"); }
    /** The main screen with the button in its states: not set up, waiting, ready, failed. */
    @Test public void holidaySettingsTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_settings_tablet8", "settings", "ready"); }
    @Test public void holidaySettingsMenuTablet() throws Exception { holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_settings_menu_tablet8", "settingsmenu", "ready"); }
    @Test public void holidayPillStates() throws Exception {
        String[] st = {"none", "far", "waiting", "ready", "failed"};
        for (String x : st) holiday("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "holiday_pill_" + x + "_tablet8", "pill", x);
    }

    static Object entry(Class<?> cls, String id, String name, String loops, boolean timer) throws Exception {
        java.lang.reflect.Constructor<?> k = cls.getDeclaredConstructor();
        k.setAccessible(true);
        Object e = k.newInstance();
        set(e, "id", id); set(e, "name", name); set(e, "homeId", 1L); set(e, "enabled", true);
        String cond = timer ? "{\"entity_type\":6,\"display\":{\"loops\":\"" + loops + "\",\"time\":\"16:30\"}}" : "{\"entity_type\":1,\"display\":{}}";
        set(e, "json", new org.json.JSONObject("{\"name\":\"" + name + "\",\"conditions\":[" + cond + "]}"));
        return e;
    }

    void holiday(String q, int w, int h, String name, String what, String state) throws Exception { holiday(q, w, h, name, what, state, "dark"); }

    void holiday(String q, int w, int h, String name, String what, String state, String theme) throws Exception {
        shabbat(2026, 8, 2, 10, 0);
        try {
            MainActivity a = sample(q);
            UiStore st = (UiStore) get(a, "store");
            st.theme = theme;
            set(a, "pal", Palette.of(theme));
            if (!state.equals("none")) {
                st.holidayAutos = "[{\"homeId\":1,\"id\":\"s1\",\"name\":\"הדלקת אורות שבת\"},{\"homeId\":1,\"id\":\"s2\",\"name\":\"כיבוי תאורת מרפסת בשבת\"}]";
            }
            if (state.equals("ready") || state.equals("failed")) {
                st.holidayCopies = "[{\"homeId\":1,\"id\":\"c1\",\"name\":\"הדלקת אורות שבת (חג ראש השנה)\",\"sourceId\":\"s1\",\"seg\":\"20260912\",\"lastDay\":\"20260913\",\"firings\":[\"20260913 18:20\"]}]";
                st.holidayReady = "20260912";
            }
            if (what.equals("settings") || what.equals("settingsmenu")) {   // the button and the popup inside the Shabbat settings page
                java.lang.reflect.Method sp = MainActivity.class.getDeclaredMethod("showSettingsPage", String.class, Palette.class);
                sp.setAccessible(true); sp.invoke(a, "shabbat", null);
                if (what.equals("settingsmenu")) call(a, "holidayMenu");
                ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
                View sroot = (View) get(a, "root");
                for (int pass = 0; pass < 4; pass++) {
                    sroot.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                    sroot.layout(0, 0, w, h);
                    ShadowLooper.idleMainLooper();
                    fixHs(sroot);
                }
                snap(sroot, w, h, name);
                return;
            }
            java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
            sm.setAccessible(true); sm.invoke(a, false);
            if (state.equals("failed")) {
                set(a, "holidayFailed", true);
                set(a, "holidayLog", "• יצירת העתק ל„הדלקת אורות שבת“ (ראש השנה) נכשלה (Tuya 1100: param is empty)");
                set(a, "holidayLastDetails", "x");
            }
            if (state.equals("ready")) set(a, "holidayLog", "• נוצר העתק: הדלקת אורות שבת (חג ראש השנה) (יום א׳ 13.9, 18:20)\n• „כיבוי תאורת מרפסת בשבת“: אין מה ליצור לראש השנה");
            if (state.equals("far")) { shabbat(2026, 7, 20, 10, 0); }
            java.lang.reflect.Method render = MainActivity.class.getDeclaredMethod("render");
            render.setAccessible(true); render.invoke(a);
            Class<?> entry = Class.forName("com.elchanan.smarthome.MainActivity$AutoEntry");
            switch (what) {
                case "menu": call(a, "holidayMenu"); break;
                case "picker": {
                    List<Object> found = new ArrayList<>();
                    found.add(entry(entry, "s1", "הדלקת אורות שבת", "0000010", true));
                    found.add(entry(entry, "s2", "כיבוי תאורת מרפסת בשבת", "0000001", true));
                    found.add(entry(entry, "s3", "כיבוי הכול בלילה", "1111111", true));
                    found.add(entry(entry, "s4", "מזגן נדלק כשחם", "0000000", false));
                    found.add(entry(entry, "s5", "הדלקת אורות בערב", "1111100", true));
                    found.add(entry(entry, "s6", "תאורת גינה בשבת", "0000011", true));
                    found.add(entry(entry, "s7", "הדלקת מחשב", "0111110", true));
                    java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("holidayShowPicker", List.class);
                    m.setAccessible(true); m.invoke(a, found); break;
                }
                case "preview": {
                    HolidayCopies.Preview pv = new HolidayCopies.Preview();
                    HolidayCopies.Item i1 = new HolidayCopies.Item();
                    i1.autoName = "הדלקת אורות שבת"; i1.segName = "ראש השנה"; i1.body = new org.json.JSONObject();
                    i1.firings.add("20260913 18:20");
                    i1.warnings.add("החג צמוד לשבת: טיימרים של שבת רגילה ממשיכים לרוץ כרגיל");
                    HolidayCopies.Item i2 = new HolidayCopies.Item();
                    i2.autoName = "כיבוי תאורת מרפסת בשבת"; i2.segName = "ראש השנה"; i2.skip = "אין מה ליצור";
                    pv.items.add(i1); pv.items.add(i2); pv.toDelete = 1;
                    java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("holidayShowPreview", HolidayCopies.Preview.class, String.class);
                    m.setAccessible(true); m.invoke(a, pv, "20260911"); break;   // Friday: the warning shows
                }
                case "error": {
                    set(a, "holidayDetails", "POST /automations\n{}");
                    java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("holidayStatus", String.class, boolean.class);
                    m.setAccessible(true); m.invoke(a, "יצירת העתק ל„הדלקת אורות שבת“ (ראש השנה) נכשלה (Tuya 1100: param is empty)", false); break;
                }
                case "delete": call(a, "holidayDeleteAll"); break;
                default: break;
            }
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS);
            View root = (View) get(a, "root");
            for (int pass = 0; pass < 4; pass++) {
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, w, h);
                ShadowLooper.idleMainLooper();
                fixHs(root);
            }
            snap(root, w, h, name);
        } finally {
            ScreenSaver.fixedNow = -1;
            java.util.TimeZone.setDefault(DEFAULT_TZ);
        }
    }

    static void call(Object o, String m) throws Exception {
        java.lang.reflect.Method x = o.getClass().getDeclaredMethod(m);
        x.setAccessible(true); x.invoke(o);
    }

    // ---- school menu (made-up children and a made-up week; Monday 2026-12-07 10:15 so the tab opens on Monday) ----
    @Test public void schoolTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_tablet8", false, null); }
    @Test public void schoolEditTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_edit_tablet8", true, null); }
    @Test public void schoolCellTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_cell_tablet8", true, "cell"); }
    @Test public void schoolFamilyTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_family_tablet8", true, "family"); }
    @Test public void schoolPhone() throws Exception { school("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "school_phone", false, null); }
    @Test public void schoolEditPhone() throws Exception { school("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "school_edit_phone", true, null); }
    /** The paper's density: four items in each meal, one long, and a fourth child. */
    @Test public void schoolDenseTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_dense_tablet8", false, "dense"); }
    @Test public void schoolEmptyTablet8() throws Exception { school("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "school_empty_tablet8", false, "empty"); }

    static SchoolMenu sampleMenu() {
        SchoolMenu m = new SchoolMenu();
        SchoolMenu.Child a = m.addChild("ילד א׳"), b = m.addChild("ילד ב׳"), c = m.addChild("ילד ג׳");
        c.days[0] = true; c.days[1] = true; c.days[2] = true; c.days[3] = true; c.days[4] = true; c.days[5] = true;
        for (int d = 0; d < 6; d++) a.days[d] = d < 5;
        String[][] br = {{"פיתה עם גבינה", "ירקות", "אוכמניות"}, {"פיתה עם שניצל", "ירקות"}, {"פיתה עם חומוס", "ירקות", "פומלה"}};
        String[][] lu = {{"פסטה עם גבינה", "ירקות", "פומלה"}, {"אורז עם פרגיות", "ירקות"}, {"שניצל", "צ׳יפס", "תפוח"}};
        for (int d = 0; d < 3; d++) {
            for (SchoolMenu.Child ch : new SchoolMenu.Child[]{a, b, c}) {
                SchoolMenu.Cell x = new SchoolMenu.Cell(); for (String s : br[d]) x.items.add(s);
                SchoolMenu.Cell y = new SchoolMenu.Cell(); for (String s : lu[(d + ch.id.length()) % 3]) y.items.add(s);
                m.put(ch.id, d, 0, x); m.put(ch.id, d, 1, y);
            }
        }
        SchoolMenu.Cell off = new SchoolMenu.Cell(); off.off = true;
        m.put(b.id, 1, 0, off);
        m.put(a.id, 5, 0, off); m.put(b.id, 5, 0, off);
        String[] known = {"פיתה עם גבינה", "פיתה עם שניצל", "פיתה עם חומוס", "ירקות", "אוכמניות", "פומלה", "פסטה עם גבינה", "אורז עם פרגיות", "שניצל", "צ׳יפס", "תפוח", "עוגייה"};
        for (String k : known) m.know(k);
        return m;
    }

    // ---- calendar (Monday 2026-12-07: the week of Hanukkah, Rosh Chodesh Tevet and Shabbat) ----
    @Test public void calendarWeekTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_week_tablet8", 1, 0, 0); }
    @Test public void calendarMonthTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_month_tablet8", 2, 0, 0); }
    @Test public void calendarDayTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_day_tablet8", 0, 4, 0); }
    @Test public void calendarWeekPhone() throws Exception { calendar("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_week_phone", 1, 0, 0); }
    @Test public void calendarMonthPhone() throws Exception { calendar("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_month_phone", 2, 0, 0); }
    /** The week of Tisha B'Av and a Friday with candle lighting (Thursday 2026-07-23). */
    @Test public void calendarFastTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_fast_tablet8", 1, 0, -20); }
    @Test public void calendarOmerTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_omer_tablet8", 1, 0, -35); }

    // events of the user and family events (made up), Monday 2026-12-07
    @Test public void calendarEventsWeekTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_events_week_tablet8", 1, 0, null); }
    @Test public void calendarEventsMonthTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_events_month_tablet8", 2, 0, null); }
    @Test public void calendarEventsDayTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_events_day_tablet8", 0, 0, null); }
    @Test public void calendarEventsDayPhone() throws Exception { calendarData("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_events_day_phone", 0, 0, null); }
    @Test public void calendarEventsWeekPhone() throws Exception { calendarData("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_events_week_phone", 1, 0, null); }
    @Test public void calendarEventDialogTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_event_dialog_tablet8", 0, 0, "event"); }
    @Test public void calendarEventDialogPhone() throws Exception { calendarData("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_event_dialog_phone", 0, 0, "event"); }
    @Test public void calendarFamilyListTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_family_list_tablet8", 1, 0, "familylist"); }
    @Test public void calendarAgendaTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_agenda_tablet8", 1, 0, "agenda"); }
    @Test public void calendarAgendaPhone() throws Exception { calendarData("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_agenda_phone", 1, 0, "agenda"); }
    @Test public void calendarFamilyEditTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_family_edit_tablet8", 1, 0, "familyedit"); }
    @Test public void calendarFamilyEditSunsetTablet8() throws Exception { calendarData("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_family_edit_sunset_tablet8", 1, 0, "familysunset"); }
    @Test public void calendarFamilyEditSunsetPhone() throws Exception { calendarData("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "calendar_family_edit_sunset_phone", 1, 0, "familysunset"); }
    @Test public void saverFamilyTablet() throws Exception { shabbat(2026, 11, 7, 10, 15); saverFamily = true; saver("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "saver_family_tablet8"); saverFamily = false; }
    @Test public void saverFamilyPhone() throws Exception { shabbat(2026, 11, 7, 10, 15); saverFamily = true; saver("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "saver_family_phone"); saverFamily = false; }

    static boolean saverFamily;

    static FamilyEvents sampleFamily() {
        FamilyEvents f = new FamilyEvents();
        f.add("יום הולדת סבתא", FamilyEvents.BIRTHDAY, false, 1990, 12, 7, FamilyEvents.BOTH);        // 7.12 (Gregorian)
        f.add("יום נישואין", FamilyEvents.ANNIVERSARY, true, 5780, 3, 29, FamilyEvents.BOTH);          // 29 Kislev
        f.add("יום הולדת אלי", FamilyEvents.BIRTHDAY, false, 2015, 12, 10, FamilyEvents.GREGORIAN).afterSunset = true;   // 10.12, after sunset
        return f;
    }

    void calendarData(String q, int w, int h, String name, int view, int dayOffset, String what) throws Exception {
        shabbat(2026, 11, 7, 10, 15);
        MainActivity a = sample(q);
        UiStore st = (UiStore) get(a, "store");
        st.calendarView = view;
        st.familyEvents = sampleFamily().toJson();
        CalendarEvents ce = new CalendarEvents();
        ce.add("רופא שיניים", HebrewDate.rata(2026, 12, 7), 16 * 60 + 30);
        ce.add("אסיפת הורים", HebrewDate.rata(2026, 12, 7), CalendarEvents.ALL_DAY);
        ce.add("חוג כדורגל", HebrewDate.rata(2026, 12, 9), 17 * 60);
        ce.add("ארוחת שישי אצל סבא", HebrewDate.rata(2026, 12, 11), CalendarEvents.ALL_DAY);
        st.calendarEvents = ce.toJson();
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method oc = MainActivity.class.getDeclaredMethod("openCalendar");
        oc.setAccessible(true); oc.invoke(a);
        set(a, "calAnchor", (Long) get(a, "calAnchor") + dayOffset);
        java.lang.reflect.Method rd = MainActivity.class.getDeclaredMethod("render");
        rd.setAccessible(true); rd.invoke(a);
        if ("agenda".equals(what)) {
            java.lang.reflect.Method tg = MainActivity.class.getDeclaredMethod("render");
            set(a, "calListOpen", true);
            tg.setAccessible(true); tg.invoke(a);
        }
        if ("event".equals(what)) {
            for (java.lang.reflect.Method m : MainActivity.class.getDeclaredMethods()) if (m.getName().equals("eventDialog")) { m.setAccessible(true); m.invoke(a, "e1", HebrewDate.rata(2026, 12, 7), null); }
        } else if (what != null && what.startsWith("family")) {
            for (java.lang.reflect.Method m : MainActivity.class.getDeclaredMethods()) {
                if ("familylist".equals(what) && m.getName().equals("familyList")) { m.setAccessible(true); m.invoke(a); }
                if (!"familylist".equals(what) && m.getName().equals("familyEdit")) { m.setAccessible(true); m.invoke(a, "familyedit".equals(what) ? "f1" : "f3", null); }
            }
        }
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 4; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        snap(root, w, h, name);
    }

    @Test public void calendarWeekLightTablet8() throws Exception { calendar("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "calendar_week_light_tablet8", 1, 0, 0, true); }

    void calendar(String q, int w, int h, String name, int view, int dayOffset, int weeks) throws Exception { calendar(q, w, h, name, view, dayOffset, weeks, false); }

    void calendar(String q, int w, int h, String name, int view, int dayOffset, int weeks, boolean light) throws Exception {
        shabbat(2026, 11, 7, 10, 15);
        MainActivity a = sample(q);
        if (light) { ((UiStore) get(a, "store")).theme = "light"; set(a, "pal", Palette.of("light")); }
        ((UiStore) get(a, "store")).calendarView = view;
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method oc = MainActivity.class.getDeclaredMethod("openCalendar");
        oc.setAccessible(true); oc.invoke(a);
        set(a, "calAnchor", (Long) get(a, "calAnchor") + dayOffset + 7L * weeks);
        java.lang.reflect.Method rd = MainActivity.class.getDeclaredMethod("render");
        rd.setAccessible(true); rd.invoke(a);
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 4; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        snap(root, w, h, name);
    }

    void school(String q, int w, int h, String name, boolean edit, String what) throws Exception {
        shabbat(2026, 11, 7, 10, 15);
        MainActivity a = sample(q);
        SchoolMenu sm0 = sampleMenu();
        if ("dense".equals(what)) {
            SchoolMenu.Child d = sm0.addChild("ילד ד׳");
            String[] b = {"לחמניה עם גבינה צהובה וירקות", "חטיף", "תפוח", "מים"}, l = {"שניצל", "צ׳יפס", "מלפפון חמוץ", "קטשופ"};
            for (SchoolMenu.Child ch : sm0.children) {
                SchoolMenu.Cell x = new SchoolMenu.Cell(); for (String s : b) x.items.add(s);
                SchoolMenu.Cell y = new SchoolMenu.Cell(); for (String s : l) y.items.add(s);
                sm0.put(ch.id, 1, 0, x); sm0.put(ch.id, 1, 1, y);
            }
        }
        ((UiStore) get(a, "store")).schoolMenu = "empty".equals(what) ? "" : sm0.toJson();
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        java.lang.reflect.Method os = MainActivity.class.getDeclaredMethod("openSchool");
        os.setAccessible(true); os.invoke(a);
        set(a, "schoolEdit", edit);
        java.lang.reflect.Method rd = MainActivity.class.getDeclaredMethod("render");
        rd.setAccessible(true); rd.invoke(a);
        if ("cell".equals(what)) {
            SchoolMenu m = sampleMenu();
            java.lang.reflect.Method ec = MainActivity.class.getDeclaredMethod("schoolEditCell", String.class, int.class, int.class);
            ec.setAccessible(true); ec.invoke(a, m.children.get(0).id, 0, 0);
        } else if ("family".equals(what)) {
            java.lang.reflect.Method fm = MainActivity.class.getDeclaredMethod("schoolFamily");
            fm.setAccessible(true); fm.invoke(a);
        }
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 4; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        snap(root, w, h, name);
    }

    static void fixHs(View v) {
        if (v instanceof android.widget.TextView) ((android.widget.TextView) v).setHorizontallyScrolling(false);
        if (v instanceof android.view.ViewGroup) { android.view.ViewGroup g = (android.view.ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) fixHs(g.getChildAt(i)); }
    }
}
