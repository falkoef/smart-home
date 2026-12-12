package com.elchanan.smarthome;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextClock;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {

    /** Tuya data centers: label, OpenAPI base URL. Israeli Smart Life accounts are usually Central Europe. */
    static final String[][] REGIONS = {
            {"מרכז אירופה (בדרך כלל בישראל)", "https://openapi.tuyaeu.com"},
            {"מערב אירופה", "https://openapi-weaz.tuyaeu.com"},
            {"ארה\"ב מערב", "https://openapi.tuyaus.com"},
            {"ארה\"ב מזרח", "https://openapi-ueaz.tuyaus.com"},
            {"סין", "https://openapi.tuyacn.com"},
            {"הודו", "https://openapi.tuyain.com"},
    };
    static final String NO_ROOM = "ללא חדר";
    static final long REFRESH_MS = 60_000, WEATHER_MS = 30 * 60_000;
    /** How often an open app checks for a new build, and how long a failed/cancelled build is left alone. */
    static final long UPDATE_CHECK_MS = 55_000, UPDATE_RETRY_MS = 6 * 60 * 60_000;
    static final String[] DAY_LETTERS = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳"};

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    /** Switch commands run here, in parallel, so one slow device never holds up the others (or refreshes on bg). */
    private final ExecutorService cmd = Executors.newFixedThreadPool(6);
    /** Last command per tile id (UI thread only): a refresh that was already in flight must not undo it. */
    private final java.util.Map<String, Long> cmdAt = new java.util.HashMap<>();
    private final java.util.Map<String, Boolean> cmdTarget = new java.util.HashMap<>();
    private static final long CMD_SETTLE_MS = 4_000;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // IR air conditioner (one). Tuya keeps its last known state in the cloud; the unit cannot report back.
    private boolean acPower;
    private int acMode, acTemp = 24, acWind = 3;
    private boolean acKnown, acFailed;           // acFailed: stop calling the IR API for this launch
    private String acError;                      // shown on the card
    private long acCmdAt;                        // last tap: a refresh already in flight must not undo it
    private static final long AC_SETTLE_MS = 8_000, AC_DEBOUNCE_MS = 600;
    private final Runnable acFlush = this::acSend;

    private SharedPreferences prefs;       // credentials: "smarthome"
    private UiStore store;                 // user customisation: "smarthome_ui"
    private Palette pal;
    private TuyaClient client;
    private Vacuum vac;   // Xiaomi robot vacuum: its own thread and credentials
    private List<Device> devices = new ArrayList<>();
    private final Map<String, int[]> sensorScales = new java.util.concurrent.ConcurrentHashMap<>();
    private TuyaClient.Rooms rooms = new TuyaClient.Rooms();
    private boolean roomsFresh, loading, onMain, resumed, editMode, inManage;
    /** The first device list answer (or failure) came in: until then an empty grid shows blinking placeholders. */
    private boolean devicesAnswered;
    /** The slower lookups of the first refresh (sensor scales, AC state) are done: until then those values blink. */
    private boolean detailsLoaded;

    /** Cold start: the device list is still on its way. */
    private boolean waitingForDevices() {
        return client != null && !devicesAnswered;
    }

    private boolean acLoading() {
        return client != null && !detailsLoaded && !acKnown && acError == null;
    }
    private Weather.Report weather;
    private String weatherError;
    private boolean weatherLoading;
    /** Wide-column weather card: its height with no spare space (px, -1 = not measured yet), and the spare it was last built for. */
    private int wxBaseH = -1, wxBuiltSpare;
    /** The weather card shows the next 24 hours instead of the 5 days. Kept across render(), not saved. */
    private boolean weatherHourly;
    private PageSlide wxSlide;
    private int wxScrollX;   // the hour strip's scroll, so a refresh does not snap it back to "now"

    private FrameLayout root;
    private LinearLayout content;           // swapped by render()
    private TextView status;
    private Button doneBtn;
    private TextView toast;
    private BatteryChip battery;           // top-right corner: battery level + charging
    private LinearLayout headerBar;         // "done", cancel, reset, hidden: shown only in edit mode
    private boolean updating;               // an update download/install is in progress
    private boolean editResize;             // edit mode just showed the header: re-fit the tiles once
    private List<Model.Tile> shownTiles = new ArrayList<>();
    private TextView onChip;                // "n on" in the leaving-home card
    private int tileW;                      // estimated tile width (px) in the wide layout, 0 when unknown
    private int tilesAvailH;                // last known height of the tile area (px), so re-renders keep the size
    private boolean tilesBig;               // few tiles: big icon and text
    private final List<ObjectAnimator> wiggles = new ArrayList<>();

    /** Screen saver (Google Photos slideshow) after this long without a touch on the dashboard. */
    static final long IDLE_MS = 2 * 60_000;
    private ScreenSaver saver;
    /** The last photo the screen saver put on screen, so the next screen saver does not open with it. */
    private String lastSaverPhoto;
    private boolean wakingTouch;            // the touch that closes the saver is swallowed until it lifts
    private final Runnable idle = this::maybeShowSaver;

    // ---------------- lifecycle ----------------

    @Override
    protected void onCreate(Bundle saved) {
        startLog(this);
        super.onCreate(saved);
        // A wall tablet: the screen stays on while the app is in front (only then; the flag goes with the window).
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handleWake(getIntent());
        prefs = getSharedPreferences("smarthome", MODE_PRIVATE);
        store = new UiStore(this);
        vac = new Vacuum(prefs, ui, () -> {
            if (onMain && !editMode) render();
        });
        applyWakeFlags();
        pal = Palette.of(store.theme);
        weather = store.weatherJson.isEmpty() ? null : Weather.fromJson(store.weatherJson);
        loadRoomCache();
        if (makeClient()) showMain(false);
        else showSettingsPage("tuya", null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleWake(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        applyImmersive();
        if (battery != null) battery.start();
        bumpIdle();
        startPowerWatch();
        applyQuiet();
        try {
            QuietWakeReceiver.schedule(this);
        } catch (RuntimeException ignored) {
        }
        lockKiosk();
        gameRun();
        ui.removeCallbacks(alertTick);
        ui.post(alertTick);
        gangSynced.clear(); // coming back to the app counts as opening it: re-read Smart Life switch names
        if (onMain) {
            refresh();
            ensureWeather(false);
            scheduleTick();
            autoUpdate();
            maybeSyncAlbum();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (battery != null) battery.stop();
        ui.removeCallbacks(tick);
        ui.removeCallbacks(idle);
        ui.removeCallbacks(quietTick);
        ui.removeCallbacks(alertTick);
        stopPowerWatch();
        hideSaver(false);
        hideGoodnight();
        lockAfterGoodnight = false;
        if (aquaView != null) {
            aquaView.pause();
            if (gameOpen) gameSave(aquaView.save());
        }
        if (aquaSound != null) aquaSound.release();   // audio tracks are a limited resource: made again on the next sound
        super.onPause();
    }

    private void scheduleTick() {
        ui.removeCallbacks(tick);
        if (resumed && onMain) ui.postDelayed(tick, REFRESH_MS);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!resumed || !onMain) return;
            refresh();
            ensureWeather(false);
            scheduleTick();
            autoUpdate();
            maybeSyncAlbum();
            holidayAutoSync();
        }
    };

    // ---------------- screen saver ----------------

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        int a = e.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            // A tap on the alert bar only hides the bar: it must not also wake the saver or switch a tile.
            android.graphics.Rect r = new android.graphics.Rect();
            bannerTouch = banner != null && banner.getParent() != null && banner.getGlobalVisibleRect(r)
                    && r.contains((int) e.getRawX(), (int) e.getRawY());
        }
        if (bannerTouch) {
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) bannerTouch = false;
            bumpIdle();
            return super.dispatchTouchEvent(e);
        }
        if (saver != null && a == android.view.MotionEvent.ACTION_DOWN) {
            // A touch only wakes the dashboard: it must not also switch the tile under the finger.
            wakingTouch = true;
            hideSaver(true);
        }
        if (wakingTouch) {
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) wakingTouch = false;
            bumpIdle();
            return true;
        }
        if (a == android.view.MotionEvent.ACTION_DOWN || a == android.view.MotionEvent.ACTION_UP) bumpIdle();
        int swipe = calSwipe(e);
        if (swipe != 0) {
            // The finger lifting after a swipe must not also click what is under it.
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(e);
            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            if (schoolOpen) schoolMove(swipe); else calMove(swipe);
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    // ---------------- red-alert banner: polls the Home Front Command feed while the app is open ----------------

    static final long ALERT_POLL_MS = 3_000;
    private final RedAlert.Tracker alerts = new RedAlert.Tracker();
    /** Its own thread: a slow Tuya or weather call on bg must never delay an alert. */
    private final ExecutorService alertNet = Executors.newSingleThreadExecutor();
    private boolean alertInFlight, bannerTouch;
    private AlertBanner banner;
    private final Runnable alertTick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            ui.postDelayed(this, ALERT_POLL_MS);
            if (!store.alertOn) {
                renderAlert();
                return;
            }
            if (alertInFlight) return;
            alertInFlight = true;
            alertNet.execute(() -> {
                RedAlert.Msg msg = null;
                boolean ok = false;
                try {
                    String body = fetchAlerts();
                    ok = RedAlert.readable(body);   // a block page or garbage is not "connected"
                    msg = RedAlert.parse(body);
                } catch (Exception ignored) {
                }
                final RedAlert.Msg m = msg;
                final boolean good = ok;
                ui.post(() -> {
                    alertInFlight = false;
                    if (good) alerts.onPoll(android.os.SystemClock.elapsedRealtime(), m);
                    renderAlert();
                });
            });
        }
    };

    private static String fetchAlerts() throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(RedAlert.URL).openConnection();
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setUseCaches(false);
            c.setRequestProperty("Referer", RedAlert.REFERER);
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36");
            if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0 && bos.size() < 2_000_000) bos.write(buf, 0, n);
            return RedAlert.decode(bos.toByteArray());
        } finally {
            c.disconnect();
        }
    }

    /** Shows, updates or removes the bar from the tracker's state. It lives on the decor view, above everything. */
    private void renderAlert() {
        alerts.setShowPre(store.alertPre);
        RedAlert.Banner b = store.alertOn ? alerts.current(android.os.SystemClock.elapsedRealtime()) : null;
        alertActive = b != null;
        gameRun();
        if (b == null) {
            if (banner != null && banner.getParent() instanceof ViewGroup) ((ViewGroup) banner.getParent()).removeView(banner);
            return;
        }
        if (banner == null) {
            banner = new AlertBanner(this);
            banner.setOnClickListener(v -> {
                alerts.dismiss();
                renderAlert();
            });
        }
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        int grav = store.alertTop ? Gravity.TOP : Gravity.BOTTOM;
        if (banner.getParent() == null) decor.addView(banner, new FrameLayout.LayoutParams(-1, -2, grav));
        else {
            // Every poll lands here: touch the layout only when something changed, or a long list would restart its scroll.
            FrameLayout.LayoutParams cur = (FrameLayout.LayoutParams) banner.getLayoutParams();
            if (cur.gravity != grav) {
                cur.gravity = grav;
                banner.setLayoutParams(cur);
            }
            if (decor.getChildAt(decor.getChildCount() - 1) != banner) banner.bringToFront();
        }
        banner.show(b);
    }

    /** Keeps the bar above a view that was just added to the decor (saver, goodnight). */
    private void alertToFront() {
        if (banner != null && banner.getParent() != null) banner.bringToFront();
    }

    // ---------------- quiet hours: the screen may sleep, and the alarm wakes it at the end ----------------

    private boolean quiet;
    /** On battery: no keep-screen-on and no photo saver, so the system's own timeout turns the screen off. */
    private boolean onBattery;
    private boolean powerWatching;
    private final android.content.BroadcastReceiver powerReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            boolean was = onBattery;
            onBattery = isOnBattery(i);
            if (was != onBattery && resumed) {
                applyQuiet();
                bumpIdle();
            }
        }
    };

    /** On battery and the setting says the screen should then follow the system timeout. */
    private boolean batterySleep() {
        return onBattery && store.chargeOnly;
    }

    /** What the app sees right now: charger, whether the window holds the screen on, and the system timeout. */
    private String powerDiag() {
        boolean flag = (getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
        String timeout;
        try {
            int t = android.provider.Settings.System.getInt(getContentResolver(), android.provider.Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
            timeout = t < 0 || t > 3_600_000 * 24 ? "אף פעם" : (t >= 60_000 ? (t / 60_000) + " דקות" : (t / 1000) + " שניות");
        } catch (RuntimeException e) {
            timeout = "לא ידוע";
        }
        return "מצב עכשיו: " + (onBattery ? "ללא מטען" : "מחובר למטען") + ". האפליקציה "
                + (flag ? "מחזיקה" : "לא מחזיקה") + " את המסך דלוק. זמן כיבוי המסך של המערכת: " + timeout + ".";
    }

    private static boolean isOnBattery(Intent i) {
        return i != null && i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) == 0;
    }

    private void startPowerWatch() {
        if (powerWatching) return;
        onBattery = isOnBattery(registerReceiver(powerReceiver, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        powerWatching = true;
    }

    private void stopPowerWatch() {
        if (!powerWatching) return;
        try {
            unregisterReceiver(powerReceiver);
        } catch (RuntimeException ignored) {
        }
        powerWatching = false;
    }
    /** Only the timed tick may turn the screen off: a wake-up in the night (onResume) must never lock it again at once. */
    private final Runnable quietTick = () -> applyQuiet(true);

    /**
     * With quiet hours on, the window turns the screen on and shows over the lock screen whenever it is started.
     * It must be set before the screen goes dark: the alarm's start reaches a stopped activity behind the keyguard,
     * and only a flag that is already there makes the system wake the screen for it (a wake lock alone is ignored
     * on some devices). The cost: any start at night (reboot, update) lights the screen too.
     */
    @SuppressWarnings("deprecation")
    private void applyWakeFlags() {
        boolean on = store.quietOn;
        try {
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(on);
                setTurnScreenOn(on);
            } else {
                int f = android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;
                if (on) getWindow().addFlags(f);
                else getWindow().clearFlags(f);
            }
        } catch (RuntimeException ignored) {
        }
    }

    /** Started by the end-of-quiet-hours alarm: a swipe lock is removed (a code lock stays, the dashboard shows over it). */
    @SuppressWarnings("deprecation")
    private void handleWake(Intent i) {
        if (i == null || !i.getBooleanExtra(QuietWakeReceiver.EXTRA_WAKE, false)) return;
        i.removeExtra(QuietWakeReceiver.EXTRA_WAKE);
        try { // prefs field is not set yet when this runs from onCreate
            getSharedPreferences("smarthome", MODE_PRIVATE).edit()
                    .putLong(QuietWakeReceiver.PREF_WAKE_UI, System.currentTimeMillis()).apply();
        } catch (RuntimeException ignored) {
        }
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km == null || km.isKeyguardSecure()) return;
            if (Build.VERSION.SDK_INT >= 26) km.requestDismissKeyguard(this, null);
            else getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        } catch (RuntimeException ignored) {
        }
    }

    private android.content.ComponentName adminComponent() {
        return new android.content.ComponentName(this, KioskAdmin.class);
    }

    /** Device admin with "lock the screen": the screen can be turned off at the start of the window, not only by the timeout. */
    private boolean canForceLock() {
        try {
            android.app.admin.DevicePolicyManager dpm = (android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isAdminActive(adminComponent())
                    && dpm.hasGrantedPolicy(adminComponent(), android.app.admin.DeviceAdminInfo.USES_POLICY_FORCE_LOCK);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void askForceLock() {
        leaveLock(() -> {
            try {
                startActivity(new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent())
                        .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "כדי לכבות את המסך בדיוק בשעת הכיבוי של שעות כיבוי המסך."));
            } catch (RuntimeException e) {
                android.widget.Toast.makeText(this, "לא ניתן לפתוח את מסך ההרשאה", android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private boolean inQuietHours() {
        return store.quietOn && QuietHours.isQuiet(store.quietFrom, store.quietTo, System.currentTimeMillis());
    }

    /**
     * Inside the window: no keep-screen-on and no saver, so the system's own timeout turns the screen off.
     * Outside: back to a screen that stays on. Re-evaluated at every change of the window while the app is open.
     */
    private void applyQuiet() {
        applyQuiet(false);
    }

    private void applyQuiet(boolean tick) {
        ui.removeCallbacks(quietTick);
        boolean was = quiet;
        quiet = inQuietHours();
        gameRun();
        boolean startNight = tick && quiet && !was && resumed;
        if (quiet || batterySleep()) {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            hideSaver(false);
        } else if (goodnight == null || !goodnight.isFinished()) { // a black screen after the scene may time out
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (startNight) {
            // The start of the window: the scene only (no switching), then black and locked (device admin) or timed out.
            if (goodnight != null && goodnight.isFinished()) lockScreenNow(); // already black (night mode just before)
            else showGoodnight(true);
        } else if (was && !quiet) {
            hideGoodnight(); // morning: a black screen left from the night must not stay
        } else if (tick && quiet && !was && canForceLock()) {
            lockScreenNow(); // not in front (no scene to show): lock right at the start of the window
        }
        if (resumed && store.quietOn) {
            long next = QuietHours.nextChange(store.quietFrom, store.quietTo, System.currentTimeMillis());
            if (next > 0) ui.postDelayed(quietTick, Math.max(1000, next - System.currentTimeMillis() + 500));
        }
    }

    // ---------------- good-night scene: night mode and the start of the quiet hours ----------------

    private GoodnightView goodnight;
    /** Lock the screen (device admin) when the scene ends; kept here, not in a callback applyQuiet() could cancel. */
    private boolean lockAfterGoodnight;

    private void lockScreenNow() {
        if (!canForceLock()) return;
        try {
            ((android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).lockNow();
        } catch (RuntimeException ignored) {
        }
    }

    /** 5 seconds "לילה טוב" over everything; the view holds the screen on while it plays. Never stacks. */
    private void showGoodnight(boolean lockAtEnd) {
        if (!resumed) return;
        if (lockAtEnd) lockAfterGoodnight = true;
        if (goodnight != null) return;
        closePopup(false);
        final GoodnightView g = new GoodnightView(this);
        goodnight = g;
        // The timer, not the view's drawing, ends the scene: a view that stops being drawn must never stay over the dashboard.
        ui.postDelayed(endGoodnight, GoodnightView.DURATION_MS);
        g.setOnBlackTap(this::hideGoodnight);
        ((ViewGroup) getWindow().getDecorView()).addView(g, new FrameLayout.LayoutParams(-1, -1));
        alertToFront();
    }

    /** The end of the scene: black screen, then the switches (night mode only), then the tablet goes off. */
    private final Runnable endGoodnight = () -> {
        if (goodnight != null) goodnight.finish();
        runAfterGoodnight();
        // The tablet goes off: locked now with device admin, otherwise the system timeout (nothing holds the screen on).
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boolean lock = lockAfterGoodnight;
        lockAfterGoodnight = false;
        if (lock) lockScreenNow();
    };

    private void hideGoodnight() {
        ui.removeCallbacks(endGoodnight);
        GoodnightView g = goodnight;
        goodnight = null;
        if (g != null) ((ViewGroup) getWindow().getDecorView()).removeView(g);
        if (resumed && g != null && g.isFinished() && !quiet && !batterySleep()) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // back to the dashboard
        }
        runAfterGoodnight();
    }

    /** What waits for the end of the scene (night mode's switching). Runs once, however the scene ended. */
    private Runnable afterGoodnight;

    private void runAfterGoodnight() {
        Runnable r = afterGoodnight;
        afterGoodnight = null;
        if (r != null) r.run();
    }

    private void bumpIdle() {
        ui.removeCallbacks(idle);
        if (resumed) ui.postDelayed(idle, IDLE_MS);
    }

    /** Only on the dashboard (not in edit mode or settings), when it is on and there are photos. */
    private void maybeShowSaver() {
        if (!resumed || saver != null) return;
        if (goodnight != null || quiet || batterySleep() || !onMain || editMode || schoolEdit || calendarOpen || !store.saverOn || PhotoFrame.count(this) == 0) {
            bumpIdle();
            return;
        }
        if (schoolOpen) closeSchool();   // the saver ends on the dashboard, not on the menu
        if (trayOpen || gameOpen) {   // the game is saved and left; it goes on from "המשך" on its title
            removeGame();
            trayOpen = false;
            render();
        }
        showSaver();
    }

    private void showSaver() {
        if (saver != null) return;
        closePopup(false);
        List<java.io.File> photos = PhotoFrame.photos(this);
        if (photos.isEmpty()) return;
        java.io.File last = lastSaverPhoto == null ? null : new java.io.File(PhotoFrame.dir(this), lastSaverPhoto);
        saver = new ScreenSaver(this, photos, () -> PhotoFrame.shownCopy(this, PhotoFrame.logFor(prefs)), last);
        saver.setFamily(family());
        saver.setPhotoDates(f -> store.saverDate ? PhotoFrame.takenAt(this, f.getName()) : 0);
        saver.setFaceZoom(store.saverFaces);
        saver.setOnShown(f -> {
            lastSaverPhoto = f.getName();
            if (PhotoFrame.albumLink(prefs).isEmpty()) {
                // Picked photos: a history too, so a touch does not start the set over (a new round when all are shown).
                PhotoFrame.markPicked(this, f.getName());
                return;
            }
            // Album: the history decides which photos the next batch may bring.
            PhotoFrame.markShown(this, f.getName());
            maybeSyncAlbum();
        });
        saver.setOnBroken(f -> {
            PhotoFrame.dropBroken(this, prefs, f);
            maybeSyncAlbum();
        });
        saver.setNewsSource(new ScreenSaver.NewsSource() {
            @Override public List<NewsFeed.Item> headlines(long now) { return NewsTicker.headlines(store, now); }
            @Override public int rotateSec() { return store.newsRotateSec; }
        });
        saver.setAlpha(0f);
        ((ViewGroup) getWindow().getDecorView()).addView(saver, new FrameLayout.LayoutParams(-1, -1));
        saver.animate().alpha(1f).setDuration(800).start();
        saver.start();
        alertToFront();
    }

    private void hideSaver(boolean fade) {
        if (saver == null) return;
        final ScreenSaver s = saver;
        saver = null;
        s.stop();
        Runnable remove = () -> {
            if (s.getParent() instanceof ViewGroup) ((ViewGroup) s.getParent()).removeView(s);
        };
        if (fade) s.animateOut(remove);
        else remove.run();
        bumpIdle();
    }

    @Override
    public void onBackPressed() {
        if (popupScrim != null) {
            closePopup(true);
        } else if (holidaySheet != null && holidaySheet.isShowing()) {
            holidaySheet.dismiss();
        } else if (schoolSheet != null && schoolSheet.isShowing()) {
            schoolSheet.dismiss();
        } else if (calendarOpen) {
            closeCalendar();
        } else if (schoolOpen) {
            closeSchool();
        } else if (gameOpen) {
            if (aquaView == null || !aquaView.dismiss()) closeGame();
        } else if (trayOpen) {
            closeTray();
        } else if (editMode) {
            exitEdit();
        } else if (inManage || settingsPage != null) {
            settingsBack();
        } else if (!onMain && client != null) {
            showMain(false);
            refresh();
        } else if (pinSet()) {
            askPin("יציאה מהאפליקציה", this::exitApp);
        } else {
            super.onBackPressed();
        }
    }

    // ---------------- kiosk lock: the app can be left only with the 4-digit admin code ----------------

    private static final String PREF_PIN = "admin_pin", PREF_PIN_FAILS = "admin_pin_fails", PREF_PIN_UNTIL = "admin_pin_until";
    private boolean pinAsked;   // screen pinning is requested once per start (and again after a trip outside)

    private boolean pinSet() {
        return !prefs.getString(PREF_PIN, "").isEmpty();
    }

    /** Settings from the main screen: behind the admin code when one is set. */
    private void openSettings() {
        askPin("כניסה להגדרות", () -> showSettings(null));
    }

    private boolean deviceOwner() {
        android.app.admin.DevicePolicyManager dpm = (android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
    }

    /** With a code set: lock task (device owner: no way out at all; otherwise screen pinning, asked once). */
    @SuppressWarnings("deprecation")
    private void lockKiosk() {
        if (!pinSet()) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am.getLockTaskModeState() != android.app.ActivityManager.LOCK_TASK_MODE_NONE) return;
            boolean owner = deviceOwner();
            if (owner) {
                ((android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).setLockTaskPackages(
                        new android.content.ComponentName(this, KioskAdmin.class), new String[]{getPackageName()});
            } else if (pinAsked) {
                return;
            }
            pinAsked = true;
            startLockTask();
        } catch (RuntimeException ignored) {
            // Not allowed on this device: the Back button is still guarded by the code.
        }
    }

    private void unlockKiosk() {
        pinAsked = false;
        try {
            stopLockTask();
        } catch (RuntimeException ignored) {
        }
    }

    private void exitApp() {
        unlockKiosk();
        finishAndRemoveTask();
    }

    /** Runs {@code then} after the admin code (no code set: at once). */
    private void askPin(String title, Runnable then) {
        if (!pinSet()) {
            then.run();
            return;
        }
        long wait = prefs.getLong(PREF_PIN_UNTIL, 0) - System.currentTimeMillis();
        if (wait > 0) {
            showToast("יותר מדי ניסיונות. אפשר לנסות שוב בעוד " + (wait / 1000 + 1) + " שניות");
            return;
        }
        EditText code = pinField();
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title)
                .setMessage("קוד מנהל (4 ספרות)")
                .setView(code)
                .setPositiveButton("אישור", null)
                .setNegativeButton("ביטול", null)
                .create();
        d.setOnShowListener(x -> {
            d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (AdminPin.verify(code.getText().toString(), prefs.getString(PREF_PIN, ""))) {
                    prefs.edit().remove(PREF_PIN_FAILS).remove(PREF_PIN_UNTIL).apply();
                    d.dismiss();
                    then.run();
                    return;
                }
                int fails = prefs.getInt(PREF_PIN_FAILS, 0) + 1;
                SharedPreferences.Editor ed = prefs.edit();
                if (fails >= AdminPin.MAX_TRIES) {
                    ed.putInt(PREF_PIN_FAILS, 0).putLong(PREF_PIN_UNTIL, System.currentTimeMillis() + AdminPin.LOCKOUT_MS);
                    d.dismiss();
                    showToast("הקוד שגוי. הכניסה נחסמה לדקה");
                } else {
                    ed.putInt(PREF_PIN_FAILS, fails);
                    code.setText("");
                    code.setError("קוד שגוי");
                }
                ed.apply();
            });
        });
        d.setOnDismissListener(x -> applyImmersive());
        d.show();
    }

    private EditText pinField() {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setGravity(Gravity.CENTER);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        return e;
    }

    /** The system screens (permissions, browser sign-in) are other apps: they need the lock off, so behind the code. */
    private void leaveLock(Runnable then) {
        askPin("יציאה זמנית מהנעילה", () -> {
            unlockKiosk();
            then.run();
        });
    }

    /** Settings > admin code: set it (the lock starts with it), change it, or remove it, and leave the app. */
    private void fillPinSection(LinearLayout box) {
        box.removeAllViews();
        boolean has = pinSet();
        box.addView(Views.text(this, has
                ? "האפליקציה נעולה: אי אפשר לצאת ממנה או לסגור אותה בלי הקוד."
                : "אין קוד מנהל, ולכן אפשר לצאת מהאפליקציה בחופשיות. הגדרת קוד (4 ספרות) נועלת אותה: "
                + "יציאה וסגירה רק אחרי הקוד.", 13, pal.sub, false));
        if (has) {
            box.addView(Views.text(this, deviceOwner() ? "נעילה מלאה (Device Owner) פעילה."
                    : "נעילה חלקית (הצמדת מסך). לנעילה מלאה ראו את ה-README.", 13, pal.sub, false));
        }
        EditText a = pinField(), b = pinField();
        a.setTextColor(pal.text);
        b.setTextColor(pal.text);
        a.setHint("קוד חדש");
        b.setHint("אימות הקוד");
        a.setHintTextColor(pal.sub);
        b.setHintTextColor(pal.sub);
        TextView res = Views.text(this, "", 13, pal.error, false);
        box.addView(a, topLp(-1, -2, dp(10)));
        box.addView(b, topLp(-1, -2, dp(4)));
        Button set = primary(has ? "שינוי קוד" : "הגדרת קוד ונעילה");
        box.addView(set, topLp(-1, dp(50), dp(8)));
        box.addView(res);
        set.setOnClickListener(v -> {
            String x = a.getText().toString();
            if (!AdminPin.valid(x)) {
                res.setText("הקוד חייב להיות 4 ספרות.");
            } else if (!x.equals(b.getText().toString())) {
                res.setText("שני הקודים לא זהים.");
            } else {
                Runnable save = () -> {
                    prefs.edit().putString(PREF_PIN, AdminPin.hash(x)).remove(PREF_PIN_FAILS).remove(PREF_PIN_UNTIL).apply();
                    showToast("הקוד נשמר");
                    fillPinSection(box);
                    lockKiosk();
                };
                if (has) askPin("שינוי קוד", save);
                else save.run();
            }
        });
        if (has) {
            Button out = secondary("יציאה מהאפליקציה");
            box.addView(out, topLp(-1, dp(50), dp(10)));
            out.setOnClickListener(v -> askPin("יציאה מהאפליקציה", this::exitApp));
            Button off = secondary("הסרת הקוד ופתיחת הנעילה");
            box.addView(off, topLp(-1, dp(50), dp(10)));
            off.setOnClickListener(v -> askPin("הסרת הקוד", () -> {
                unlockKiosk();
                if (deviceOwner()) {
                    try {
                        ((android.app.admin.DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE))
                                .clearDeviceOwnerApp(getPackageName());
                    } catch (RuntimeException ignored) {
                    }
                }
                prefs.edit().remove(PREF_PIN).remove(PREF_PIN_FAILS).remove(PREF_PIN_UNTIL).apply();
                fillPinSection(box);
            }));
        }
    }

    @Override
    protected void onDestroy() {
        stopWiggle();
        bg.shutdownNow();
        cmd.shutdownNow();
        super.onDestroy();
    }

    private boolean makeClient() {
        String id = prefs.getString("access_id", ""), secret = SecretStore.load(prefs);
        if (id.isEmpty() || secret.isEmpty()) return false;
        client = new TuyaClient(REGIONS[regionIndex()][1], id, secret);
        return true;
    }

    private int regionIndex() {
        int i = prefs.getInt("region", 0);
        return i >= 0 && i < REGIONS.length ? i : 0;
    }

    // ---------------- window / background ----------------

    private FrameLayout newRoot(Palette bgFrom) {
        holidaySheet = null;   // the old root, and the popup in it, are gone
        popupScrim = null;
        popupHolder = null;
        popupId = null;
        FrameLayout r = new FrameLayout(this);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Glass.Background g = new Glass.Background(getResources(), pal);
        r.setBackground(g);
        if (bgFrom != pal) {
            g.setColors(bgFrom.top, bgFrom.bottom);
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(450);
            ArgbEvaluator ev = new ArgbEvaluator();
            a.addUpdateListener(v -> {
                float f = (Float) v.getAnimatedValue();
                g.setColors((Integer) ev.evaluate(f, bgFrom.top, pal.top), (Integer) ev.evaluate(f, bgFrom.bottom, pal.bottom));
            });
            a.start();
        }
        getWindow().setStatusBarColor(pal.top);
        getWindow().setNavigationBarColor(pal.bottom);
        // Fullscreen: keep content clear of a camera cutout / the bars if they swipe in.
        r.setOnApplyWindowInsetsListener((v, in) -> {
            int top = Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null ? in.getDisplayCutout().getSafeInsetTop() : 0;
            v.setPadding(0, Math.max(top, dp(8)), 0, 0);
            return in;
        });
        return r;
    }

    /** Full screen: no status bar, no navigation bar (a swipe from the edge shows them briefly). */
    @SuppressWarnings("deprecation")
    private void applyImmersive() {
        try {
            android.view.Window win = getWindow();
            View decor = win.getDecorView(); // make sure the decor exists first
            if (Build.VERSION.SDK_INT >= 28) {
                android.view.WindowManager.LayoutParams lp = win.getAttributes();
                lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                win.setAttributes(lp);
            }
            android.view.WindowInsetsController ic = Build.VERSION.SDK_INT >= 30 ? win.getInsetsController() : null;
            if (ic != null) {
                ic.hide(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.navigationBars());
                ic.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            } else {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            }
        } catch (RuntimeException ignored) {
            // Fullscreen is cosmetic: never let it stop the app from starting.
        }
    }

    /** The manifest handles orientation changes itself, so re-render at once instead of waiting for a tick. */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (!onMain) return;
        tilesAvailH = 0;
        editResize = true;
        render();
        applyImmersive();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    // ---------------- page change animation ----------------

    private PageSlide pageSlide;

    /** 0 main screen, 1 settings menu, 2 a settings page: deeper = opening (right to left), shallower = closing (left to right). */
    private int pageDepth() {
        return inManage ? 2 : settingsPage != null ? (settingsParent(settingsPage) != null ? 3 : 2) : onMain ? 0 : 1;
    }

    /**
     * A move inside the calendar or the school menu (a day, a view): only the body slides, the header, the view buttons
     * and the date row stay where they are. Taps during it are not swallowed.
     * `dir` is the direction in the sense of the callers (later day / deeper view = +1); on the screen it is the other way round:
     * the later one comes in from the left, the earlier one from the right.
     */
    private void slideWithin(int dir, Runnable swap) {
        dir = -dir;
        if (pageSlide != null) pageSlide.finish();
        View body = content == null || content.getChildCount() == 0 ? null : content.getChildAt(content.getChildCount() - 1);
        PageSlide s = root == null ? null : PageSlide.begin(root, body, dir, true);
        swap.run();
        if (s == null || content == null || content.getChildCount() == 0) {
            if (s != null) s.finish();
            return;
        }
        pageSlide = s;
        s.start(content.getChildAt(content.getChildCount() - 1), () -> { if (pageSlide == s) pageSlide = null; });
    }

    /** Runs `swap` (which replaces the page) with the old page sliding out: dir +1 opening, -1 closing, 0 none. */
    private void slide(int dir, Runnable swap) {
        if (pageSlide != null) pageSlide.finish();
        FrameLayout host = findViewById(android.R.id.content);
        PageSlide s = PageSlide.begin(host, host == null ? null : host.getChildAt(0), dir, false);
        swap.run();
        if (s == null) return;
        pageSlide = s;
        s.start(host.getChildAt(host.getChildCount() - 1), () -> { if (pageSlide == s) pageSlide = null; });
    }

    /** The new root is built: show it, sliding when the page level changed from `from`. */
    private void setPage(int from) {
        int to = pageDepth();
        slide(Integer.compare(to, from), () -> setContentView(root));
    }

    // ---------------- main screen ----------------

    private void showMain(boolean fadeIn) {
        showMain(fadeIn, pal);
    }

    private void showMain(boolean fadeIn, Palette bgFrom) {
        final int fromDepth = pageDepth();
        hideSaver(false);
        inManage = false;
        settingsPage = null;
        onMain = true;
        editMode = false;
        schoolOpen = false;
        schoolEdit = false;
        schoolSheet = null;
        calendarOpen = false;
        trayOpen = false;
        removeGame();
        root = newRoot(bgFrom);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(12), dp(14), dp(10));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        // Header, shown only in edit mode: "done", then cancel / reset / hidden, all in one row. RTL: from the right.
        // Settings are not here: the gear in the corner opens them outside edit mode.
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setVisibility(View.GONE);
        headerBar = bar;
        boolean roomy = wide();
        int barH = dp(roomy ? 52 : 46);

        doneBtn = new Button(this);
        doneBtn.setAllCaps(false);
        doneBtn.setText("סיום");
        doneBtn.setTextColor(Color.WHITE);
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        doneBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        doneBtn.setBackground(Glass.accentPill(pal, dp(26), density()));
        doneBtn.setStateListAnimator(null);
        doneBtn.setMinWidth(0);
        doneBtn.setMinimumWidth(0);
        doneBtn.setMinHeight(0);
        doneBtn.setMinimumHeight(0);
        doneBtn.setPadding(dp(roomy ? 28 : 18), 0, dp(roomy ? 28 : 18), 0);
        doneBtn.setSingleLine(true);
        doneBtn.setOnClickListener(v -> exitEdit());
        bar.addView(doneBtn, new LinearLayout.LayoutParams(roomy ? dp(100) : -2, barH));

        TextView cancelBtn = headerPill("ביטול");
        cancelBtn.setOnClickListener(v -> cancelEdit());
        TextView resetBtn = headerPill("איפוס");
        resetBtn.setOnClickListener(v -> resetLayout());
        hiddenBtn = headerPill("מוסתרים");
        hiddenBtn.setOnClickListener(v -> showHiddenItems());
        for (TextView pill : new TextView[]{cancelBtn, resetBtn, hiddenBtn}) {
            if (!roomy) pill.setPadding(dp(12), 0, dp(12), 0);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, barH);
            plp.setMarginStart(dp(roomy ? 10 : 7));
            bar.addView(pill, plp);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.bottomMargin = dp(4);
        page.addView(bar, blp);
        // Long-press on the background or the status line also opens edit mode, so the layout stays
        // editable even when no tile or widget is on screen (e.g. the connection is broken).
        View.OnLongClickListener editLc = v -> {
            if (!editMode) enterEdit();
            return true;
        };
        page.setOnLongClickListener(editLc);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, 0, 1);
        clp.topMargin = dp(30);   // the battery chip and the status line sit in the top strip
        page.addView(content, clp);

        toast = Views.text(this, "", 16, pal.text, true);
        toast.setPadding(dp(24), dp(13), dp(24), dp(13));
        toast.setBackground(Views.shape(pal.dark ? 0xE6322C26 : 0xF2FFFFFF, pal.stroke, dp(1), dp(28)));
        toast.setAlpha(0f);
        toast.setVisibility(View.GONE);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tlp.bottomMargin = dp(36);
        root.addView(toast, tlp);

        if (battery != null) battery.stop();
        battery = new BatteryChip(this, pal);
        FrameLayout.LayoutParams blp2 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        blp2.topMargin = dp(8);
        blp2.rightMargin = dp(12);
        root.addView(battery, blp2);

        // Status ("updated at ...") in the same strip, right after (to the left of) the battery chip.
        status = Views.text(this, "", 12, pal.sub, false);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setMaxLines(2);
        status.setOnLongClickListener(editLc);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-2, dp(30), Gravity.TOP | Gravity.RIGHT);
        slp.topMargin = dp(8);
        slp.rightMargin = dp(12 + 86 + 8);
        slp.leftMargin = dp(70);   // clear of the version in the corner
        root.addView(status, slp);
        if (resumed) battery.start();

        // Settings, the calendar, the school menu and the game live in the apps tray (button in the quick actions card).

        // Installed version, top-left corner (not on the screensaver).
        TextView ver = Views.text(this, shortVersion(), 11, pal.sub, false);
        ver.setGravity(Gravity.CENTER_VERTICAL);
        ver.setAlpha(0.8f);
        FrameLayout.LayoutParams verLp = new FrameLayout.LayoutParams(-2, dp(30), Gravity.TOP | Gravity.LEFT);
        verLp.topMargin = dp(8);
        verLp.leftMargin = dp(12);
        root.addView(ver, verLp);
        cornerVer = ver;

        setPage(fromDepth);
        applyImmersive();
        render();
        scheduleTick();
        if (fadeIn) {
            content.setAlpha(0f);
            content.animate().alpha(1f).setDuration(350).start();
        }
    }

    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= 700;
    }

    /** A short landscape screen: the side column (clock, weather, quick actions) is drawn tighter so it fits without scrolling. */
    private boolean shortScreen() {
        return wide() && getResources().getConfiguration().screenHeightDp < 640;
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private boolean rendering;

    private void render() {
        // A rebuild asked for while one runs (e.g. a removed view's cancel event) waits for the first to finish:
        // a nested rebuild left a hole in the page being built and crashed the app.
        if (rendering) {
            AppLog.w("render", "asked during a rebuild, posted");
            ui.post(this::render);
            return;
        }
        rendering = true;
        try {
            renderMain();
            refreshPopup();
        } finally {
            rendering = false;
        }
    }

    private void renderMain() {
        if (content == null || !onMain) return;
        if (Dragger.busy()) {   // never rebuild the page under a running drag; it is rebuilt when the drag ends
            if (Dragger.deferred == null) AppLog.i("drag", "rebuild asked during the drag, waits for its end");
            Dragger.deferred = this::render;
            return;
        }
        stopWiggle();
        content.removeAllViews();
        onChip = null;
        boolean games = trayOpen || gameOpen;
        if (cornerGear != null) cornerGear.setVisibility(editMode || schoolOpen || calendarOpen || games ? View.GONE : View.VISIBLE);
        if (cornerVer != null) cornerVer.setVisibility(editMode || games ? View.GONE : View.VISIBLE);
        if (trayOpen && !schoolOpen && !calendarOpen) {   // the calendar and the school menu open from the tray and return to it
            buildTray();
            return;
        }
        if (aquaView != null) aquaView.pause();
        if (schoolOpen) {
            buildSchool();
            return;
        }
        if (calendarOpen) {
            buildCalendar();
            return;
        }

        List<Model.Tile> tiles = visibleTiles(false, true);   // hidden tiles are restored from settings > device management
        shownTiles = tiles;
        if (vac.shown() && !store.tileOrder.contains(Model.VACUUM_TILE)) {   // a new vacuum goes after the lights
            store.tileOrder.add(Model.VACUUM_TILE);
            store.save();
        }

        Dragger.anyKind = true;   // the automatic layout moves to the custom one for a drop between groups (onDrop)
        updateHiddenBtn();
        if (store.flowOn) {
            buildFlow(tiles);
            if (editMode) startWiggle(content);
            return;
        }

        if (wide()) {
            LinearLayout row = new LinearLayout(this);
            row.setBaselineAligned(false);
            content.addView(row, new LinearLayout.LayoutParams(-1, -1));

            // RTL: the first child is on the right, like the mockup.
            // No scrolling here: the widgets take what is left and the quick-actions card stays pinned to the bottom.
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            LinearLayout wcol = column();
            buildWidgets(wcol, true);
            left.addView(wcol, new LinearLayout.LayoutParams(-1, 0, 1));
            if (!tiles.isEmpty() || waitingForDevices()) {
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
                elp.topMargin = dp(shortScreen() ? 8 : 12);
                left.addView(editMode ? autoEditFrame(exitCard(), DashLayout.ID_QUICK, false) : exitCard(), elp);
            }
            row.addView(left, new LinearLayout.LayoutParams(dp(340), -1));

            // The AC card sits above the tiles; the tiles' ScrollView below it measures only what is left.
            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            View acCard = (acAvailable() || acExpected()) && !store.hiddenWidgets.contains(UiStore.W_AC) ? acWidget(true) : null;
            if (acCard != null) {
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
                alp.bottomMargin = dp(12);
                right.addView(acCard, alp);
            }
            ScrollView ts = new Dragger.EdgeScrollView(this);
            ts.setVerticalScrollBarEnabled(false);
            TileGrid grid = new TileGrid(this);
            grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            grid.availHeight = tilesAvailH;
            int n = tiles.size() + (vacTileShown() ? 1 : 0), cols = Math.min(grid.maxCols, Model.gridCols(n));
            int rows = n == 0 ? 0 : (n + cols - 1) / cols;
            tileW = (Math.round(getResources().getConfiguration().screenWidthDp * density())
                    - dp(28 + 340 + 14) - grid.gap * (cols - 1)) / Math.max(1, cols);
            if (tileW > 0 && tileW < dp(190) && !shortScreen()) grid.minRow = Math.max(grid.minRow, dp(146)); // stacked tiles need more height
            if (editMode) grid.minRow = dp(84);   // the edit header takes height: the tiles shrink (row mode) rather than scroll
            tilesBig = tilesAvailH > 0 && Model.rowHeight(tilesAvailH, rows, grid.gap, grid.minRow, grid.maxRow) >= dp(196);
            buildTiles(grid, tiles);
            ts.addView(grid);
            // First render only: the height is known after layout, then render once more with it.
            ts.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int h = b - t;
                if (h > 0 && h != tilesAvailH) {
                    tilesAvailH = h;
                    v.post(() -> {
                        if (!editMode || grid.availHeight == 0 || editResize) {
                            editResize = false;
                            render();
                        }
                    });
                }
            });
            right.addView(ts, new LinearLayout.LayoutParams(-1, 0, 1));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -1, 1);
            tlp.setMarginStart(dp(14));
            row.addView(right, tlp);
        } else {
            ScrollView s = new Dragger.EdgeScrollView(this);
            LinearLayout col = column();
            col.setPadding(0, 0, 0, dp(24));
            buildWidgets(col, false);
            if ((acAvailable() || acExpected()) && !store.hiddenWidgets.contains(UiStore.W_AC)) {
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
                alp.topMargin = dp(12);
                col.addView(acWidget(false), alp);
            }
            TileGrid grid = new TileGrid(this);
            grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            grid.maxCols = getResources().getConfiguration().screenWidthDp >= 480 ? 3 : 2;
            tilesBig = false;
            tileW = 0;
            buildTiles(grid, tiles);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
            glp.topMargin = dp(12);
            col.addView(grid, glp);
            if (!tiles.isEmpty() || waitingForDevices()) {
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
                elp.topMargin = dp(12);
                col.addView(editMode ? autoEditFrame(exitCard(), DashLayout.ID_QUICK, false) : exitCard(), elp);
            }
            s.addView(col);
            content.addView(s, new LinearLayout.LayoutParams(-1, -1));
        }
        if (editMode) startWiggle(content);
    }

    // ---------------- tiles ----------------

    private List<Model.Tile> allTiles() {
        return Model.split(devices);
    }

    /** In the user's order, hiding offline devices. */
    private List<Model.Tile> visibleTiles() {
        return visibleTiles(false);
    }

    private List<Model.Tile> visibleTiles(boolean withHidden) {
        return visibleTiles(withHidden, false);
    }

    /**
     * @param withOffline the dashboard shows offline devices as greyed tiles ("לא מחובר"); everything that acts on
     *                    devices (night mode, the "on" count) keeps using the online-only list.
     */
    private List<Model.Tile> visibleTiles(boolean withHidden, boolean withOffline) {
        List<Model.Tile> all = allTiles();
        java.util.Map<String, Model.Tile> byId = new java.util.HashMap<>();
        for (Model.Tile t : all) byId.put(t.id(), t);
        List<Model.Tile> out = new ArrayList<>();
        for (String id : store.tileOrder) {
            Model.Tile t = byId.remove(id);
            if (t != null && (withOffline || t.device.online) && (withHidden || !store.hiddenTiles.contains(id))) out.add(t);
        }
        for (Model.Tile t : all) if (byId.containsKey(t.id()) && (withOffline || t.device.online) && (withHidden || !store.hiddenTiles.contains(t.id()))) out.add(t);
        return out;
    }

    private String nameOf(Model.Tile t) {
        UiStore.Override o = store.overrides.get(t.id());
        if (o != null && o.name != null && !o.name.trim().isEmpty()) return o.name;
        return Model.defaultName(t, store.gangNames);
    }

    private String iconOf(Model.Tile t) {
        UiStore.Override o = store.overrides.get(t.id());
        if (o != null && Model.knownIcon(o.icon)) return o.icon;
        return Model.defaultIcon(t.device.category, t.device.name);
    }

    private boolean vacTileShown() {
        return vac.shown() && !store.hiddenTiles.contains(Model.VACUUM_TILE);
    }

    /** Ids of the tiles on screen, in screen order, with the vacuum tile in its place. */
    private List<String> shownIds(List<Model.Tile> tiles) {
        List<String> ids = new ArrayList<>();
        for (Model.Tile t : tiles) ids.add(t.id());
        if (vacTileShown()) {
            int at = Model.vacuumSlot(store.tileOrder, ids);
            ids.add(at < 0 ? ids.size() : at, Model.VACUUM_TILE);
        }
        return ids;
    }

    private void buildTiles(TileGrid grid, List<Model.Tile> tiles) {
        if (tiles.isEmpty() && client != null && !devicesAnswered && !editMode) {
            // Cold start: blink until the device list arrives (the vacuum tile has its own source, so it stays real).
            // As many placeholders as the saved order has tiles, so the grid does not reflow when the real ones arrive.
            List<String> saved = new ArrayList<>();
            for (String id : store.tileOrder) if (!Model.VACUUM_TILE.equals(id) && !store.hiddenTiles.contains(id)) saved.add(id);
            int n = saved.isEmpty() ? 6 : saved.size();
            int vacAt = vacTileShown() ? Model.vacuumSlot(store.tileOrder, saved) : -2;
            if (vacAt == -1) vacAt = n;
            for (int i = 0; i <= n; i++) {
                if (i == vacAt) grid.addView(vacuumTile());
                if (i < n) grid.addView(new Skeleton(this, pal, Skeleton.TILE));
            }
            return;
        }
        if (tiles.isEmpty() && vacTileShown()) {
            View v = vacuumTile();
            grid.addView(editMode ? autoEditFrame(v, "t:" + Model.VACUUM_TILE, true) : v);
            return;
        }
        if (tiles.isEmpty()) {
            boolean anyHidden = false;
            for (Model.Tile x : allTiles()) if (store.hiddenTiles.contains(x.id())) anyHidden = true;
            TextView empty = Views.text(this, client == null ? "" : (loading ? "טוען…"
                    : anyHidden ? "כל המכשירים מוסתרים. אפשר להחזיר אותם בהגדרות ← ניהול מכשירים."
                    : "אין מכשירים מחוברים להצגה."), 15, pal.sub, false);
            empty.setPadding(dp(8), dp(24), dp(8), dp(8));
            grid.addView(empty);
            return;
        }
        java.util.Map<String, Model.Tile> byId = new java.util.HashMap<>();
        for (Model.Tile t : tiles) byId.put(t.id(), t);
        for (String id : shownIds(tiles)) {
            View v = Model.VACUUM_TILE.equals(id) ? vacuumTile() : tileView(byId.get(id));
            grid.addView(editMode ? autoEditFrame(v, "t:" + id, true) : v);
        }
    }

    private static final class TileView {
        TileCard card;
        ImageView icon;
        TextView status;
        Model.Tile tile;
        boolean big;
    }

    /**
     * A tile that sizes its own icon and text from the space it is given (the grid makes tiles bigger when there
     * are few of them, and a short last row wider), so a big tile is not mostly empty. Done while measuring,
     * so no extra render is needed.
     */
    private static final class TileCard extends LinearLayout {
        ImageView icon;
        TextView name, status;
        LinearLayout top, texts;
        View topSpacer, midSpacer;
        boolean editing;
        private int lastW, lastH;

        TileCard(android.content.Context c) {
            super(c);
            setOrientation(VERTICAL);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
            if (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY && w > 0 && h > 0 && (w != lastW || h != lastH)) {
                lastW = w;
                lastH = h;
                float d = getResources().getDisplayMetrics().density;
                float hd = h / d, wd = w / d;
                boolean narrow = wd < 90;   // one grid column: the icon alone fills the square
                int pad = Math.round((narrow ? 5 : clamp(hd * 0.10f, 12, 22)) * d);
                setPadding(pad, pad, pad, pad);
                // one column: the icon fills the square (smaller in edit mode, between the two corner buttons)
                int ic = Math.round((narrow ? Math.max(20, Math.min(wd, hd) - (editing ? 30 : 10))
                        : hd < 100 && wd >= hd * 1.5f ? clamp(hd - 2 * (pad / d) - 4, 28, 56)
                        : clamp(Math.min(hd * 0.42f, wd * 0.42f), 36, 104)) * d);
                int vis = narrow ? GONE : VISIBLE;
                name.setVisibility(vis);
                status.setVisibility(vis);
                if (midSpacer != null) midSpacer.setVisibility(vis);
                if (topSpacer != null) topSpacer.setVisibility(vis);
                // short and wide (one row): icon beside the name and state instead of above them
                boolean row = !narrow && hd < 100 && wd >= hd * 1.5f;
                setOrientation(row ? HORIZONTAL : VERTICAL);
                if (top != null) {
                    top.setGravity(narrow || row ? Gravity.CENTER : Gravity.TOP);
                    top.setLayoutParams(row ? new LinearLayout.LayoutParams(-2, -1) : new LinearLayout.LayoutParams(-1, -2));
                }
                if (texts != null) {
                    LinearLayout.LayoutParams tl = row ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
                    if (row) { tl.gravity = Gravity.CENTER_VERTICAL; tl.setMarginStart(Math.round(10 * d)); }
                    texts.setLayoutParams(tl);
                }
                if (row && midSpacer != null) midSpacer.setVisibility(GONE);
                if (row && topSpacer != null) topSpacer.setVisibility(GONE);
                // edit mode: the icon keeps clear of the hide button in the top right corner
                int clear = editing && !narrow ? Math.max(0, Math.round(EDIT_CLEAR_DP * d) - pad) : 0;
                if (top != null) top.setPadding(0, 0, clear, 0);
                setGravity(narrow ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
                ViewGroup.LayoutParams lp = icon.getLayoutParams();
                lp.width = ic;
                lp.height = ic;
                if (!narrow) {
                    float nameSp = hd < 100 ? 15 : clamp(hd * 0.14f, 15, 24);
                    name.setTextSize(TypedValue.COMPLEX_UNIT_SP, nameSp);
                    name.setMaxLines(hd < 150 ? 1 : 2);
                    // a row too short for two lines: the name alone (on / off still shows in the card's colour)
                    // a row too short for two lines, or a short stacked tile in edit mode: the name alone
                    status.setVisibility(row && hd < 72 || !row && editing && hd < 100 ? GONE : VISIBLE);
                    status.setTextSize(TypedValue.COMPLEX_UNIT_SP, clamp(nameSp * 0.7f, 12, 16));
                    // edit mode: a name long enough to reach the size button (bottom left) stops before it
                    if (texts != null && row && editing && pad + name.getPaint().getFontSpacing() <= h - EDIT_CLEAR_DP * d) {
                        // a row in edit mode: the name and state go to the free top-left corner, above the size button,
                        // so they keep the full width beside the icon; the state goes if the two lines do not fit there
                        ((LinearLayout.LayoutParams) texts.getLayoutParams()).gravity = Gravity.TOP;
                        texts.setPadding(0, 0, 0, 0);
                        float lines = name.getPaint().getFontSpacing() + (status.getVisibility() == VISIBLE ? status.getPaint().getFontSpacing() : 0);
                        if (pad + lines > h - EDIT_CLEAR_DP * d) status.setVisibility(GONE);
                    } else if (texts != null) {
                        float room = w - 2 * pad - (row ? ic + clear + 10 * d : 0);
                        float need = Math.max(name.getPaint().measureText(name.getText().toString()), status.getPaint().measureText(status.getText().toString()));
                        texts.setPadding(clear > 0 && need > room - clear ? clear : 0, 0, 0, 0);
                    }
                }
            }
            super.onMeasure(wSpec, hSpec);
        }

        private static float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }
    }

    private View tileView(Model.Tile t) {
        TileView h = new TileView();
        h.tile = t;

        TileCard card = new TileCard(this);
        card.editing = editMode;
        h.card = card;

        // Icon at the top (start side), name and on/off state at the bottom; sizes follow the tile (TileCard).
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.TOP);
        h.icon = Views.icon3d(this, iconOf(t), 38);
        card.icon = h.icon;
        top.addView(h.icon);
        card.topSpacer = new View(this);
        top.addView(card.topSpacer, new LinearLayout.LayoutParams(0, 1, 1));
        card.top = top;
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));
        card.midSpacer = new View(this);
        card.addView(card.midSpacer, new LinearLayout.LayoutParams(1, 0, 1));

        TextView name = Views.text(this, nameOf(t), 14, pal.text, true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        name.setLineSpacing(0, 0.95f);
        shadow(name);
        card.name = name;
        card.setContentDescription(nameOf(t));
        LinearLayout texts = column();
        card.texts = texts;
        texts.addView(name, new LinearLayout.LayoutParams(-1, -2));
        card.addView(texts, new LinearLayout.LayoutParams(-1, -2));
        h.status = Views.text(this, "", 12, pal.sub, false);
        h.status.setSingleLine(true);
        h.status.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        shadow(h.status);
        card.status = h.status;
        texts.addView(h.status, new LinearLayout.LayoutParams(-1, -2));

        h.big = tilesBig;

        bindState(h, false);
        card.setTag(h);
        card.setOnClickListener(v -> {
            if (editMode) pick(t); else toggle(h);
        });
        card.setOnLongClickListener(v -> {
            if (!editMode) enterEdit();
            return true;
        });
        Dragger.attach(card, "t:" + t.id(), () -> editMode, this::onDrop);
        return card;
    }

    /** Paints a tile for its current on/off/pending state. */
    private void bindState(TileView h, boolean animate) {
        boolean offline = !h.tile.device.online;
        boolean on = h.tile.sw.on && !offline;
        float r = dp(h.big ? 22 : 16);
        h.card.setBackground(on ? Glass.onCard(pal, r, density()) : Glass.card(pal, r, density()));
        h.icon.setColorFilter(on ? null : Glass.offFilter(pal.dark));
        if (h.status != null) {
            h.status.setText(offline ? "לא מחובר" : on ? "דלוק" : "כבוי");
            h.status.setTextColor(on ? pal.text : pal.sub);
        }
        h.card.setAlpha(offline ? 0.55f : h.tile.sw.pending ? 0.65f : 1f);
        updateOnChip();
        String room = h.tile.device.room == null ? "" : h.tile.device.room.trim();
        h.card.setContentDescription(nameOf(h.tile) + (room.isEmpty() ? "" : ", " + room) + ": "
                + (offline ? "לא מחובר" : on ? "דלוק" : "כבוי")
                + (editMode ? ". גררו לשינוי מיקום, הקישו לבחירת אייקון ושם" : ""));
        if (animate) {
            h.icon.setScaleX(0.85f);
            h.icon.setScaleY(0.85f);
            h.icon.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
        }
    }

    /** A tile or widget was dropped on another one of the same kind. */
    private void onDrop(String dragged, String target) {
        if (store.flowOn) {
            // The saved list (hidden and not yet loaded items keep their places) plus whatever is shown and not saved yet.
            List<String> order = new ArrayList<>(store.flowOrder);
            for (String id : flowShown) if (!order.contains(id)) order.add(id);
            if (Model.moveTo(order, new ArrayList<>(flowShown), dragged, target)) {
                store.flowOrder.clear();
                store.flowOrder.addAll(order);
                store.save();
                render();
            }
            return;
        }
        boolean tiles = dragged.startsWith("t:") && target.startsWith("t:");
        boolean widgets = dragged.startsWith("w:") && target.startsWith("w:")
                && store.widgetOrder.contains(dragged.substring(2)) && store.widgetOrder.contains(target.substring(2));
        if (!tiles && !widgets) {
            // between groups (or the air conditioner / quick actions, which have fixed places in the automatic layout):
            // the dashboard moves to the custom layout, where everything is in one order, and the move is made there
            if (!switchToFlow()) return;
            List<String> order = new ArrayList<>(store.flowOrder);
            if (Model.moveTo(order, new ArrayList<>(order), dragged, target)) {
                store.flowOrder.clear();
                store.flowOrder.addAll(order);
            }
            store.save();
            showToast("הדשבורד עבר לפריסה מותאמת. \"איפוס\" מחזיר לאוטומטית");
            editResize = true;
            render();
            return;
        }
        if (tiles) {
            List<String> ids = shownIds(shownTiles);
            List<String> order = new ArrayList<>(Model.mergeOrder(store.tileOrder, Model.knownIds(devices, store.tileOrder)));
            if (Model.moveTo(order, ids, dragged.substring(2), target.substring(2))) {
                store.tileOrder.clear();
                store.tileOrder.addAll(order);
                store.save();
                render();
            }
        } else {
            List<String> order = new ArrayList<>(store.widgetOrder);
            if (Model.moveTo(order, new ArrayList<>(order), dragged.substring(2), target.substring(2))) {
                store.widgetOrder.clear();
                store.widgetOrder.addAll(order);
                store.save();
                render();
            }
        }
    }

    private void updateOnChip() {
        if (onChip == null) return;
        int n = 0;
        for (Model.Tile x : visibleTiles()) if (x.sw.on) n++;
        onChip.setText(n == 0 ? "הכול כבוי" : n == 1 ? "אחד דלוק" : n + " דלוקים");
    }

    private void shadow(TextView t) {
        if (pal.dark) t.setShadowLayer(dp(2), 0, dp(1), pal.shadow);
    }

    // ---------------- toggling ----------------

    private void toggle(TileView h) {
        Model.Tile t = h.tile;
        if (t.sw.pending) return;
        if (!t.device.online) {
            showToast("\"" + nameOf(t) + "\" לא מחובר כרגע");
            return;
        }
        setSwitch(t, !t.sw.on, h);
    }

    private void setSwitch(Model.Tile t, boolean target, TileView h) {
        Device d = t.device;
        Device.Switch s = t.sw;
        s.on = target;
        s.pending = true;
        cmdAt.put(t.id(), System.currentTimeMillis());
        cmdTarget.put(t.id(), target);
        if (h != null) bindState(h, true);
        cmd.execute(() -> {
            try {
                client.sendCommand(d.id, s.code, target);
                ui.post(() -> {
                    s.pending = false;
                    cmdAt.put(t.id(), System.currentTimeMillis());
                    if (h != null && h.card.getTag() == h) bindState(h, false);
                });
                // Read the device back so the screen shows what actually happened.
                Thread.sleep(2000);
                Device fresh = client.getDevice(d.id);
                ui.post(() -> {
                    d.online = fresh.online;
                    for (Device.Switch f : fresh.switches) {
                        if (f.code.equals(s.code) && !s.pending && f.on != s.on) {
                            s.on = f.on;
                            if (h != null && h.card.getTag() == h) bindState(h, true);
                        }
                    }
                });
            } catch (InterruptedException ignored) {
                // activity closing
            } catch (Exception e) {
                ui.post(() -> {
                    cmdAt.remove(t.id());
                    if (s.pending) s.on = !target;
                    s.pending = false;
                    if (h != null && h.card.getTag() == h) bindState(h, true);
                    setStatus("הפקודה ל\"" + d.name + "\" נכשלה: " + describe(e), true);
                });
            }
        });
    }

    /**
     * Night mode: the kitchen table light stays on (turned on if needed), everything else goes off, all at once,
     * when the 5-second "לילה טוב" scene ends (or right away if the scene is cut short, e.g. the screen goes off);
     * then the tablet goes off like at the start of the quiet hours.
     */
    private void nightMode() {
        if (waitingForDevices()) {
            showToast("המכשירים עדיין נטענים");
            return;
        }
        List<String> names = new ArrayList<>(), ids = new ArrayList<>();
        for (Model.Tile t : visibleTiles()) { names.add(nameOf(t)); ids.add(t.id()); }
        if (!store.nightTile.isEmpty() && !ids.contains(store.nightTile)) {
            for (Model.Tile t : allTiles()) {
                if (t.id().equals(store.nightTile)) {
                    showToast("\"" + nameOf(t) + "\" לא מחובר כרגע, מצב לילה לא הופעל");
                    return;
                }
            }
        }
        if (Model.nightKeeper(names, ids, store.nightTile) < 0) {
            showToast("לא נמצא אור שנשאר דלוק במצב לילה. בוחרים אותו בהגדרות ← ניהול מכשירים");
            return;
        }
        afterGoodnight = this::applyNight;
        showGoodnight(true); // then the tablet goes off, as at the scheduled time
        if (goodnight == null) runAfterGoodnight(); // not shown (activity not in front): switch now
    }

    /** The switching itself, from the tiles as they are now (they may have changed during the scene). */
    private void applyNight() {
        List<Model.Tile> tiles = visibleTiles();
        List<String> names = new ArrayList<>(), ids = new ArrayList<>();
        for (Model.Tile t : tiles) { names.add(nameOf(t)); ids.add(t.id()); }
        int keep = Model.nightKeeper(names, ids, store.nightTile);
        if (keep < 0) return;
        for (int i = 0; i < tiles.size(); i++) {
            Model.Tile t = tiles.get(i);
            if (t.sw.pending) continue;
            if (i != keep && !Model.nightSwitchable(iconOf(t))) continue;
            boolean want = i == keep;
            if (t.sw.on != want) setSwitch(t, want, findHolder(content, t));
        }
    }

    private TileView findHolder(View v, Model.Tile t) {
        if (v.getTag() instanceof TileView && ((TileView) v.getTag()).tile.id().equals(t.id())) {
            return (TileView) v.getTag();
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TileView r = findHolder(g.getChildAt(i), t);
                if (r != null) return r;
            }
        }
        return null;
    }

    private void showToast(String msg) {
        if (toast == null) return;
        toast.animate().cancel();
        toast.setText(msg);
        toast.setVisibility(View.VISIBLE);
        toast.setTranslationY(dp(16));
        toast.animate().alpha(1f).translationY(0).setStartDelay(0).setDuration(220).withEndAction(() ->
                toast.animate().alpha(0f).setStartDelay(1800).setDuration(300)
                        .withEndAction(() -> toast.setVisibility(View.GONE)).start()).start();
    }

    // ---------------- edit mode ----------------

    private FrameLayout cornerGear;
    /** The layout when edit mode was entered, for "cancel". */
    private String editSnapshot;
    private List<String> flowShown = new ArrayList<>();
    private int flowAvailH;
    private TextView hiddenBtn;
    private TextView cornerVer;

    private void enterEdit() {
        if (schoolOpen || calendarOpen) return;
        closePopup(false);   // the school menu has its own edit mode
        editMode = true;
        AppLog.i("edit", "enter, " + (store.flowOn ? "custom" : "automatic") + " layout");
        editSnapshot = store.layoutSnapshot();
        editResize = true;   // the header takes height from the tiles; no drag can be running yet
        if (headerBar != null) headerBar.setVisibility(View.VISIBLE);
        if (status != null) status.setVisibility(View.GONE);
        if (cornerGear != null) cornerGear.setVisibility(View.GONE);
        if (battery != null) battery.setVisibility(View.GONE);   // the header's "done" button takes that corner
        render();
    }

    private void exitEdit() {
        editMode = false;
        AppLog.i("edit", "exit");
        editResize = false;
        if (headerBar != null) headerBar.setVisibility(View.GONE);
        if (status != null) status.setVisibility(View.VISIBLE);
        if (battery != null) battery.setVisibility(View.VISIBLE);
        if (cornerGear != null) cornerGear.setVisibility(View.VISIBLE);
        render();
        refresh();
    }

    /**
     * Wiggles every item of the page in edit mode. An item is the edit frame around a card (tiles, the air conditioner,
     * quick actions, the vacuum, every cell of the custom layout) or a widget; it wiggles as one, so nothing inside it
     * gets a second animation.
     */
    private void startWiggle(View v) {
        if (v instanceof EditFrame || v.getTag() instanceof TileView || "widget".equals(v.getTag())) {
            ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ROTATION, -0.9f, 0.9f);
            a.setDuration(130 + (int) (Math.random() * 60));
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.setStartDelay((long) (Math.random() * 120));
            a.start();
            wiggles.add(a);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch != null) startWiggle(ch);
            }
        }
    }

    private void stopWiggle() {
        for (ObjectAnimator a : wiggles) {
            a.cancel();
            Object t = a.getTarget();
            if (t instanceof View) ((View) t).setRotation(0);
        }
        wiggles.clear();
    }

    /** Icon grid + name field for one tile. */
    private void pick(Model.Tile t) {
        final String[] chosen = {iconOf(t)};
        final String defName = Model.defaultName(t, store.gangNames);
        UiStore.Override cur = store.overrides.get(t.id());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setHint(defName);
        name.setText(cur != null && cur.name != null ? cur.name : "");
        name.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        sv.addView(grid);
        final List<ImageView> cells = new ArrayList<>();
        final List<String> cellIds = new ArrayList<>();
        int per = 5;
        LinearLayout row = null;
        for (int i = 0; i < Model.PICKER_ICONS.length; i++) {
            if (i % per == 0) {
                row = new LinearLayout(this);
                grid.addView(row);
            }
            String id = Model.PICKER_ICONS[i];
            ImageView c = Views.icon3d(this, id, 32);
            c.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            c.setLayoutParams(lp);
            cells.add(c);
            cellIds.add(id);
            c.setOnClickListener(v -> {
                chosen[0] = id;
                for (int k = 0; k < cells.size(); k++) {
                    cells.get(k).setBackground(cellIds.get(k).equals(id)
                            ? Views.shape(0x331E66F5, 0xFF1E66F5, dp(2), dp(12)) : null);
                }
            });
            row.addView(c);
        }
        for (int k = 0; k < cells.size(); k++) {
            if (cellIds.get(k).equals(chosen[0])) cells.get(k).setBackground(Views.shape(0x331E66F5, 0xFF1E66F5, dp(2), dp(12)));
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(260));
        slp.topMargin = dp(10);
        box.addView(sv, slp);

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("אייקון ושם")
                .setView(box)
                .setPositiveButton("שמירה", (d, w) -> {
                    UiStore.Override o = store.override(t.id());
                    String n = name.getText().toString().trim();
                    o.name = n.isEmpty() || n.equals(defName) ? null : n;
                    o.icon = chosen[0].equals(Model.defaultIcon(t.device.category, t.device.name)) ? null : chosen[0];
                    store.save();
                    render();
                })
                .setNeutralButton("איפוס", (d, w) -> {
                    store.overrides.remove(t.id());
                    store.save();
                    render();
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    // ---------------- robot vacuum (Xiaomi) ----------------

    private static final String RELOGIN = "יש להתחבר מחדש";

    /**
     * The robot vacuum as a tile of the grid: the same box as a switch tile (padding and corners follow the cell),
     * draggable among the switches, hidden like them. Inside: icon, name and state, battery, and two equal buttons.
     */
    private View vacuumTile() {
        return vacuumTile(-1);
    }

    /** @param tier -1 or large: the full tile; medium / small (custom layout): start / stop and an expand button only */
    private View vacuumTile(int tier) {
        boolean compact = tier == DashLayout.TIER_MEDIUM || tier == DashLayout.TIER_SMALL;
        VacuumCard c = new VacuumCard(this);
        c.tiny = tier == DashLayout.TIER_SMALL;
        c.setBackground(Glass.card(pal, dp(tilesBig ? 22 : 16), density()));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        c.icon = Views.icon3d(this, vacIcon(), 36);
        head.addView(c.icon);
        c.head = head;
        // the expand button (or, in edit mode, the hide button) sits in the top right corner
        if (compact || editMode) { int rp = editMode ? EDIT_CLEAR_DP : 24; head.setPadding(0, 0, dp(rp), 0); c.extraPadDp = rp; }
        c.headGap = new View(this);
        c.headGap.setVisibility(View.GONE);
        head.addView(c.headGap, new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout names = column();
        c.names = names;
        names.setPadding(dp(8), 0, dp(8), 0);
        c.name = Views.text(this, "שואב", 15, pal.text, true);
        shadow(c.name);
        c.name.setSingleLine(true);
        c.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        names.addView(c.name, new LinearLayout.LayoutParams(-1, -2));
        String err = vac.error;
        String line = err != null ? err : vac.status.isEmpty() ? "טוען…" : vac.status;
        c.status = Views.text(this, line, 12, err != null ? pal.error : pal.sub, err != null);
        c.hasError = err != null;
        c.status.setMaxLines(err != null ? 3 : 1);
        c.status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.status.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        names.addView(c.status, new LinearLayout.LayoutParams(-1, -2));
        boolean vacLoading = vac.loading();
        if (vacLoading) Skeleton.blink(c.status, pal, "בטעינה");
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        {
            boolean low = vac.battery >= 0 && vac.battery <= 20;
            c.battery = Views.text(this, vac.battery >= 0 ? vac.battery + "%" : "—", 22, low ? 0xFFE5534B : pal.text, true);
            c.battery.setTextDirection(View.TEXT_DIRECTION_LTR);
            c.battery.setContentDescription("סוללה");
            shadow(c.battery);
            if (vacLoading) Skeleton.blink(c.battery, pal, "00%");
            head.addView(c.battery);
            c.side = c.battery;
        }
        c.addView(head, new LinearLayout.LayoutParams(-1, -2));
        c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        MiotClient.Spec sp = vac.spec;
        if ((sp == null || sp.usable()) && !RELOGIN.equals(vac.error)) {
            LinearLayout row = new LinearLayout(this);
            boolean live = !vac.busy && !editMode && !vacLoading;
            int phase = vac.phase();
            boolean canHalt = sp == null || sp.canHalt();
            if (phase == 1 && canHalt) {
                c.go = vacButton("stop", "עצירה", 0xFFD93025);
                c.go.setContentDescription("עצירת הניקוי");
            } else if (phase == 2) {
                c.go = vacButton("play", "המשך", 0xFFF28B00);
                c.go.setContentDescription("המשך ניקוי");
            } else {
                c.go = vacButton("play", "התחלה", 0);
                c.go.setContentDescription("התחלת ניקוי");
            }
            c.home = vacButton("home", "חזרה לבית", -1);
            c.home.setContentDescription("חזרה לתחנה");
            c.go.setAlpha(vac.busy ? 0.5f : 1f);
            c.home.setAlpha(vac.busy ? 0.5f : 1f);
            if (live) {
                c.go.setOnClickListener(v -> { if (phase == 1 && canHalt) vac.halt(); else vac.start(); });
                c.home.setOnClickListener(v -> vac.dock());
            }
            if (phase == 1) Skeleton.wobble(c.icon);   // cleaning: the robot sways
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1);
            l1.setMarginEnd(dp(6));
            row.addView(c.go, l1);
            if (compact) {
                c.home = null;   // "back to the station" is in the expanded card
            } else {
                row.addView(c.home, new LinearLayout.LayoutParams(0, -2, 1));   // equal widths
            }
            if (vacLoading) Skeleton.pulse(row);   // start / continue depends on a status that is not known yet
            if (editMode) row.setPadding(dp(EDIT_CLEAR_DP - 14), 0, 0, 0);   // clear of the size button (bottom left)
            c.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        c.setContentDescription("שואב" + (vac.battery >= 0 ? ", סוללה " + vac.battery + "%" : "") + ", " + line
                + (editMode ? ". גררו לשינוי מיקום" : ""));
        c.setOnLongClickListener(v -> {
            if (!editMode) enterEdit();
            return true;
        });
        c.setOnClickListener(v -> {
            if (editMode) pickVacuumIcon();   // like a switch tile: a tap in edit mode picks the icon
        });
        Dragger.attach(c, "t:" + Model.VACUUM_TILE, () -> editMode, this::onDrop);
        return c;
    }

    /** The vacuum's icon: the white robot (default) or the same robot in black, chosen in edit mode. */
    private String vacIcon() {
        UiStore.Override o = store.overrides.get(Model.VACUUM_TILE);
        return o != null && Model.VACUUM_BLACK.equals(o.icon) ? Model.VACUUM_BLACK : "vacuum";
    }

    /** Edit mode, tap on the vacuum tile: white or black. */
    private void pickVacuumIcon() {
        LinearLayout box = column();
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(20), dp(18), dp(20), dp(4));
        TextView title = Views.text(this, "אייקון השואב", 20, 0xFF202124, true);
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        box.addView(title, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout row = new LinearLayout(this);
        box.addView(row, topLp(-1, -2, dp(14)));
        final AlertDialog[] dlg = new AlertDialog[1];
        String cur = vacIcon();
        String[][] opts = {{"vacuum", "לבן"}, {Model.VACUUM_BLACK, "שחור"}};
        for (String[] o : opts) {
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(8), dp(10), dp(8), dp(10));
            if (o[0].equals(cur)) cell.setBackground(Views.shape(0x331E66F5, 0xFF1E66F5, dp(2), dp(14)));
            ImageView iv = Views.icon3d(this, o[0], 72);
            cell.addView(iv);
            TextView t = Views.text(this, o[1], 15, 0xFF202124, true);
            t.setGravity(Gravity.CENTER);
            cell.addView(t, topLp(-2, -2, dp(6)));
            cell.setContentDescription("אייקון שואב " + o[1]);
            cell.setOnClickListener(v -> {
                if (Model.VACUUM_BLACK.equals(o[0])) store.override(Model.VACUUM_TILE).icon = Model.VACUUM_BLACK;
                else store.overrides.remove(Model.VACUUM_TILE);
                store.save();
                if (dlg[0] != null) dlg[0].dismiss();
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(6), 0, dp(6), 0);
            row.addView(cell, lp);
        }
        dlg[0] = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setView(box)
                .setNegativeButton("ביטול", null)
                .show();
    }

    /** A pill button: icon over the label. color 0 = gold (start), -1 = plain chip, else a solid colour (red stop, orange continue). VacuumCard hides the label when the cell is narrow. */
    private LinearLayout vacButton(String icon, String label, int color) {
        boolean primary = color != -1;
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(3), dp(5), dp(3), dp(5));
        b.setBackground(color == 0 ? Glass.accentPill(pal, dp(22), density())
                : color == -1 ? Glass.chip(pal, dp(22), density()) : Glass.colorPill(color, dp(22), density()));
        ImageView ic = Views.icon(this, icon, 17, primary ? Color.WHITE : pal.text);
        b.addView(ic, new LinearLayout.LayoutParams(dp(17), dp(17)));
        TextView t = Views.text(this, label, 12, primary ? Color.WHITE : pal.text, true);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        b.addView(t, topLp(-2, -2, dp(1)));
        return b;
    }

    /**
     * Sizes the vacuum tile's content from its cell, like TileCard: padding, icon and text grow with the tile;
     * buttons too narrow for their labels show the icon only (the description still names them).
     */
    private static final class VacuumCard extends LinearLayout {
        ImageView icon;
        TextView name, status, battery;
        /** The top row, a gap that pushes the battery to the far side when the names leave it, the names column. */
        LinearLayout head, names;
        View headGap, side;
        boolean hasError;
        LinearLayout go, home;
        /** A small cell of the custom layout: no names, just the icon, the battery and the buttons. */
        boolean tiny;
        float extraPadDp;   // room kept for the expand button in the head row
        private int lastW, lastH;

        VacuumCard(android.content.Context c) {
            super(c);
            setOrientation(VERTICAL);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
            if (MeasureSpec.getMode(hSpec) == MeasureSpec.EXACTLY && w > 0 && h > 0 && (w != lastW || h != lastH)) {
                lastW = w;
                lastH = h;
                float d = getResources().getDisplayMetrics().density;
                float hd = h / d, wd = w / d;
                boolean low = hd < 110;   // a short tile (the automatic layout in edit mode): tighter, so the buttons stay in
                float padDp = low ? 8 : clamp(hd * 0.10f, 12, 22);
                int pad = Math.round(padDp * d);
                setPadding(pad, pad, pad, pad);
                int ic = Math.round(clamp(Math.min(hd * 0.32f, wd * 0.22f), low ? 26 : 30, 80) * d);
                icon.getLayoutParams().width = ic;
                icon.getLayoutParams().height = ic;
                float nameSp = clamp(Math.min(hd * 0.13f, wd * 0.10f), 14, 22);
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, nameSp);
                status.setTextSize(TypedValue.COMPLEX_UNIT_SP, clamp(nameSp * 0.75f, 12, 16));
                if (battery != null) {
                    // the battery shrinks to fit beside the icon in a narrow cell, and goes when even 14sp does not fit
                    float bsp = clamp(Math.min(hd * 0.19f, wd * 0.13f), 20, 34);
                    float room = (wd - 2 * padDp - extraPadDp - 8) * d - ic;
                    android.graphics.Paint bp = new android.graphics.Paint(battery.getPaint());
                    for (; bsp >= 14; bsp -= 1) {
                        bp.setTextSize(bsp * getResources().getDisplayMetrics().scaledDensity);
                        if (bp.measureText(battery.getText().toString()) <= room) break;
                    }
                    battery.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(14, bsp));
                    battery.setVisibility(bsp >= 14 ? VISIBLE : GONE);
                }
                // A narrow cell: the name and status get a row of their own under the icon (like a switch tile)
                float sideDp = 0;
                if (side != null && side.getVisibility() != GONE) {
                    side.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                    sideDp = side.getMeasuredWidth() / d;
                }
                // the names need the name's width and some of the status (a long status ellipsizes or wraps)
                float needDp = Math.max(name.getPaint().measureText(name.getText().toString()),
                        Math.min(status.getPaint().measureText(status.getText().toString()), 56 * d)) / d;
                boolean stacked = wd - 2 * padDp - extraPadDp - ic / d - sideDp - 16 < needDp;
                if (stacked && names.getParent() == head) {
                    head.removeView(names);
                    LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
                    nl.topMargin = Math.round(4 * d);
                    addView(names, 1, nl);
                    names.setPadding(0, 0, 0, 0);
                    headGap.setVisibility(VISIBLE);
                } else if (!stacked && names.getParent() != head) {
                    removeView(names);
                    names.setPadding(Math.round(8 * d), 0, Math.round(8 * d), 0);
                    head.addView(names, head.indexOfChild(headGap) + 1, new LinearLayout.LayoutParams(0, -2, 1));
                    headGap.setVisibility(GONE);
                }
                // stacked, but no height for a line between the icon and the buttons: the name goes (an error stays)
                boolean noRoom = stacked && go != null && hd - 2 * padDp - ic / d - 52 < 26;
                names.setVisibility(tiny || (noRoom && !hasError) ? GONE : VISIBLE);
                if (tiny) headGap.setVisibility(VISIBLE);
                // stacked over the buttons there is room for one line: the error if there is one, else the name
                boolean oneLine = stacked && go != null;
                name.setVisibility(oneLine && hasError ? GONE : VISIBLE);
                status.setVisibility(oneLine && !hasError ? GONE : VISIBLE);
                status.setMaxLines(oneLine ? 1 : hasError ? 3 : 1);
                if (go != null) {
                    float rowPad = go.getParent() instanceof View ? ((View) go.getParent()).getPaddingLeft() / d : 0;   // edit mode
                    float btnDp = (wd - 2 * padDp - 6 - rowPad) / (home == null ? 1 : 2);
                    // the largest size (15sp down to 10sp) at which both labels fit their button; none: icons only
                    float btnSp = clamp(hd * 0.10f, 12, 15), room = (btnDp - 16) * d;
                    LinearLayout[] btns = home == null ? new LinearLayout[]{go} : new LinearLayout[]{go, home};
                    android.graphics.Paint pt = new android.graphics.Paint(((TextView) go.getChildAt(1)).getPaint());
                    boolean labels = false;
                    for (; btnSp >= 10; btnSp -= 0.5f) {
                        pt.setTextSize(btnSp * getResources().getDisplayMetrics().scaledDensity);
                        float need = 0;
                        for (LinearLayout b : btns) need = Math.max(need, pt.measureText(((TextView) b.getChildAt(1)).getText().toString()));
                        if (need <= room) { labels = true; break; }
                    }
                    int gi = Math.round(clamp(hd * 0.14f, 17, 26) * d);
                    // a short tile: the labels only if a line fits under the icons too (the head row is the icon high)
                    if (low && !stacked && hd - 2 * padDp - ic / d - 4 - gi / d - 6 < btnSp * 1.35f) labels = false;
                    for (LinearLayout b : btns) {
                        b.getChildAt(0).getLayoutParams().width = gi;
                        b.getChildAt(0).getLayoutParams().height = gi;
                        TextView t = (TextView) b.getChildAt(1);
                        t.setVisibility(labels ? VISIBLE : GONE);
                        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
                        int vp = Math.round((labels ? (low ? 3 : 5) : low ? 4 : 9) * d);
                        b.setPadding(b.getPaddingLeft(), vp, b.getPaddingRight(), vp);
                    }
                }
            }
            super.onMeasure(wSpec, hSpec);
        }

        private static float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }
    }

    /** Settings > integrations: one row per service, each opening its own page. */
    private void addIntegrationsPage(LinearLayout c) {
        String tuya = client != null ? "מחובר" : "לא מוגדר";
        String xiaomi = !vac.signedIn() ? "לא מחובר" : vac.shown() ? "מחובר · " + (vac.name.isEmpty() ? vac.model : vac.name) : "מחובר";
        String google = PhotoFrame.signedIn(prefs) ? "מחובר" : "לא מחובר";
        c.addView(integrationRow("plug", "חיבור ל-Tuya", "אורות, מתגים, מזגן וחיישנים · " + tuya, "tuya"), topLp(-1, -2, dp(12)));
        c.addView(integrationRow("plug", "חיבור ל-Xiaomi Home", "שואב רובוט · " + xiaomi, "xiaomi"), topLp(-1, -2, dp(12)));
        c.addView(integrationRow("account", "חיבור ל-Google", "תמונות לשומר המסך וגיבוי ל-Drive · " + google, "google"), topLp(-1, -2, dp(12)));
    }

    private View integrationRow(String icon, String title, String sub, String page) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Glass.card(pal, dp(22), density()));
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        r.addView(Views.icon(this, icon, 28, pal.text), new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout col = column();
        col.setPadding(dp(12), 0, dp(12), 0);
        TextView t = Views.text(this, title, 17, pal.text, true);
        col.addView(t);
        TextView st = Views.text(this, sub, 13, pal.sub, false);
        st.setPadding(0, dp(2), 0, 0);
        col.addView(st);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(Views.icon(this, "chev_l", 20, pal.sub), new LinearLayout.LayoutParams(dp(20), dp(20)));
        r.setContentDescription(title);
        r.setOnClickListener(v -> showSettingsPage(page, null));
        return r;
    }

    /** Settings > Xiaomi vacuum: region, sign in (Xiaomi's own login page), the check button, sign out. */
    private void addXiaomiPage(LinearLayout c) {
        LinearLayout box = section("חיבור ל-Xiaomi Home");
        TextView help = Views.text(this, "ההתחברות נעשית בדף של Xiaomi עצמו, והאפליקציה לא רואה את הסיסמה (נשמר רק מפתח התחברות מוצפן). "
                + "היא מזדהה מול Xiaomi כמו האינטגרציה של Home Assistant, ולכן Xiaomi עשויה לחסום אותה. לא אומת על הטאבלט: "
                + "אחרי ההתחברות לחצו \"בדיקת שואב\" וכתבו לי מה מוצג.", 13, pal.sub, false);
        help.setPadding(0, 0, 0, dp(10));
        box.addView(help);
        box.addView(Views.text(this, "אזור החשבון ב-Xiaomi Home", 13, pal.text, true));
        Spinner region = new Spinner(this);
        String[] labels = new String[MiotClient.REGIONS.length];
        int sel = 0;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = MiotClient.REGIONS[i][1];
            if (MiotClient.REGIONS[i][0].equals(vac.region())) sel = i;
        }
        region.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels) {
            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                View v = super.getView(position, convert, parent);
                if (v instanceof TextView) ((TextView) v).setTextColor(pal.text);
                return v;
            }
        });
        region.setSelection(sel);
        box.addView(region, new LinearLayout.LayoutParams(-1, dp(52)));
        final TextView result = Views.text(this, vac.signedIn()
                ? "מחובר" + (vac.shown() ? ". שואב: " + (vac.name.isEmpty() ? vac.model : vac.name) : "") : "לא מחובר", 13, pal.sub, false);
        result.setPadding(0, dp(10), 0, 0);
        Button login = primary(vac.signedIn() ? "התחברות מחדש" : "התחברות לחשבון Xiaomi");
        box.addView(login, topLp(-1, dp(50), dp(14)));
        Button check = secondary("בדיקת שואב");
        box.addView(check, topLp(-1, dp(46), dp(10)));
        Button out = secondary("התנתקות");
        box.addView(out, topLp(-1, dp(46), dp(10)));
        box.addView(result);
        c.addView(box, cardLp());
        login.setOnClickListener(v -> {
            String url = vac.beginLogin(MiotClient.REGIONS[region.getSelectedItemPosition()][0]);
            MiotLogin.show(this, url, "ביטול", redirect -> {
                result.setTextColor(pal.sub);
                result.setText("מתחבר…");
                vac.finishLogin(redirect, (msg, ok) -> {
                    result.setTextColor(ok ? pal.sub : pal.error);
                    result.setText(msg);
                });
            });
        });
        check.setOnClickListener(v -> {
            check.setEnabled(false);
            result.setTextColor(pal.sub);
            result.setText("בודק…");
            vac.diagnose(text -> {
                check.setEnabled(true);
                result.setTextColor(text.contains("שגיאה") ? pal.error : pal.sub);
                result.setText(text);
            });
        });
        out.setOnClickListener(v -> {
            vac.logout();
            result.setTextColor(pal.sub);
            result.setText("לא מחובר");
        });
    }

    // ---------------- expanded device card (popup above the dashboard) ----------------

    private FrameLayout popupScrim, popupHolder;
    private String popupId;

    private boolean animationsOn() {
        return android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    /** The full card of the air conditioner or the vacuum, in a panel; opens from the small card and closes back into it. */
    private void openPopup(String id, View source) {
        if (popupScrim != null || root == null) return;
        popupId = id;
        FrameLayout scrim = new FrameLayout(this);
        scrim.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scrim.setBackgroundColor(pal.dark ? 0xB3000000 : 0x80000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> closePopup(true));
        FrameLayout panel = new FrameLayout(this);
        panel.setBackground(Views.shape(pal.dark ? 0xF5241E18 : 0xFAFFF9F0, pal.stroke, dp(1.5f), dp(26)));
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        panel.setClickable(true);   // taps on the panel must not reach the scrim
        popupHolder = panel;
        panel.addView(popupCard(id));
        int w = Math.min(dp(getResources().getConfiguration().screenWidthDp - 40), dp(DashLayout.ID_AC.equals(id) ? 580 : 420));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(w, -2, Gravity.CENTER);
        scrim.addView(panel, plp);
        TextView close = Views.text(this, "✕", 18, pal.text, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Views.shape(pal.dark ? 0x33FFFFFF : 0x22000000, 0, 0, dp(20)));
        close.setContentDescription("סגירה");
        close.setOnClickListener(v -> closePopup(true));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        clp.setMargins(dp(16), dp(16), dp(16), dp(16));
        scrim.addView(close, clp);
        popupScrim = scrim;
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        long dur = animationsOn() ? 300 : 0;
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(dur).start();
        panel.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                panel.getViewTreeObserver().removeOnPreDrawListener(this);
                setFromSource(panel, source);
                panel.animate().scaleX(1f).scaleY(1f).translationX(0).translationY(0).alpha(1f).setDuration(dur)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
                return true;
            }
        });
    }

    /** Puts the panel where the small card is (scaled to its size), the start of the opening / the end of the closing. */
    private void setFromSource(View panel, View source) {
        panel.setPivotX(0);
        panel.setPivotY(0);
        if (source != null && source.isAttachedToWindow() && panel.getWidth() > 0 && panel.getHeight() > 0) {
            int[] a = new int[2], b = new int[2];
            source.getLocationInWindow(a);
            panel.getLocationInWindow(b);
            panel.setScaleX(source.getWidth() / (float) panel.getWidth());
            panel.setScaleY(source.getHeight() / (float) panel.getHeight());
            panel.setTranslationX(a[0] - b[0] + panel.getTranslationX());
            panel.setTranslationY(a[1] - b[1] + panel.getTranslationY());
            panel.setAlpha(0.2f);
        } else {
            panel.setPivotX(panel.getWidth() / 2f);
            panel.setPivotY(panel.getHeight() / 2f);
            panel.setScaleX(0.85f);
            panel.setScaleY(0.85f);
            panel.setAlpha(0f);
        }
    }

    private void closePopup(boolean animate) {
        final FrameLayout scrim = popupScrim;
        if (scrim == null) return;
        final FrameLayout panel = popupHolder;
        final String id = popupId;
        popupScrim = null;
        popupHolder = null;
        popupId = null;
        Runnable remove = () -> {
            if (scrim.getParent() instanceof ViewGroup) ((ViewGroup) scrim.getParent()).removeView(scrim);
        };
        if (!animate || !animationsOn() || panel == null) {
            remove.run();
            return;
        }
        View source = flowCells.get(id);
        scrim.setClickable(false);
        scrim.animate().alpha(0f).setDuration(260).start();
        if (source != null && source.isAttachedToWindow() && panel.getWidth() > 0) {
            int[] a = new int[2], b = new int[2];
            source.getLocationInWindow(a);
            panel.getLocationInWindow(b);
            panel.setPivotX(0);
            panel.setPivotY(0);
            panel.animate().scaleX(source.getWidth() / (float) panel.getWidth()).scaleY(source.getHeight() / (float) panel.getHeight())
                    .translationX(a[0] - b[0] + panel.getTranslationX()).translationY(a[1] - b[1] + panel.getTranslationY())
                    .alpha(0.2f).setDuration(260).setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                    .withEndAction(remove).start();
        } else {
            panel.animate().scaleX(0.85f).scaleY(0.85f).alpha(0f).setDuration(220).withEndAction(remove).start();
        }
    }

    /** The full card for the popup. Built like the dashboard's own, so it is refreshed in place on every render. */
    private View popupCard(String id) {
        if (DashLayout.ID_AC.equals(id)) return acWidget(wide(), DashLayout.TIER_LARGE);
        if ("w:weather".equals(id)) {
            wxCellW = 420;
            wxCellH = 400;
            View wv = weatherWidget(true, DashLayout.TIER_LARGE);
            wv.setLayoutParams(new FrameLayout.LayoutParams(-1, dp(400)));
            return wv;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(210));
        View v = vacuumTile(DashLayout.TIER_LARGE);
        v.setLayoutParams(lp);
        return v;
    }

    /** render() rebuilds the dashboard under the popup; the popup keeps its place and gets fresh content. */
    private void refreshPopup() {
        if (popupScrim == null || popupHolder == null || popupId == null) return;
        if (editMode) {
            closePopup(false);
            return;
        }
        popupHolder.removeAllViews();
        popupHolder.addView(popupCard(popupId));
    }

    // ---------------- custom layout (sizes) ----------------

    /** Size of the edit-mode buttons (hide, size) in dp: one size everywhere, the same as the expand button. */
    static final int EDIT_BTN_DP = 30, EDIT_INSET_DP = 6;
    /** Room a card's content leaves free next to an edit button (button + inset + a small gap). */
    static final int EDIT_CLEAR_DP = 40;

    /** A round edit-mode button: dark glass with a white icon, EDIT_BTN_DP across. */
    private FrameLayout editButton(String icon, String desc, String tag) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Views.shape(0xD9000000, 0x8CFFFFFF, dp(1), dp(EDIT_BTN_DP / 2f)));
        b.addView(Views.icon(this, icon, 18, Color.WHITE), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        b.setContentDescription(desc);
        b.setTag(tag);
        b.setElevation(dp(3));
        return b;
    }

    /** Hide (top right) and size (bottom left) buttons over a card in edit mode; both inside the card. */
    private void addEditButtons(FrameLayout frame, String id, boolean canHide) {
        if (canHide) {
            FrameLayout h = editButton("eye_off", "הסתר", "hide:" + id);
            h.setOnClickListener(v -> hideItem(id));
            frame.addView(h, editButtonLp(Gravity.TOP | Gravity.RIGHT));
        }
        FrameLayout sz = editButton("resize", "שינוי גודל", "resize:" + id);
        sz.setOnClickListener(v -> onSizeChip(id));
        frame.addView(sz, editButtonLp(Gravity.BOTTOM | Gravity.LEFT));
    }

    private FrameLayout.LayoutParams editButtonLp(int gravity) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(EDIT_BTN_DP), dp(EDIT_BTN_DP), gravity);
        lp.setMargins(dp(EDIT_INSET_DP), dp(EDIT_INSET_DP), dp(EDIT_INSET_DP), dp(EDIT_INSET_DP));
        return lp;
    }

    /**
     * A card's frame that, in edit mode, takes the whole gesture unless it starts on an edit button: a card full of
     * buttons (air conditioner, quick actions, vacuum) is dragged from anywhere on it. A tap goes on to the card.
     */
    static final class EditFrame extends FrameLayout {
        final Dragger.Editing editing;

        EditFrame(android.content.Context c, Dragger.Editing editing) {
            super(c);
            this.editing = editing;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && editing.on() && !onEditButton(ev.getX(), ev.getY())) return true;
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            boolean r = super.onTouchEvent(ev);
            if (editing.on() && ev.getActionMasked() == MotionEvent.ACTION_UP && !r && getChildCount() > 0) {
                getChildAt(0).performClick();   // a tap in edit mode still reaches the card (a tile opens its editor)
                return true;
            }
            return r || (editing.on() && ev.getActionMasked() == MotionEvent.ACTION_DOWN);   // keep the gesture
        }

        private boolean onEditButton(float x, float y) {
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                Object t = c.getTag();
                if (c.getVisibility() == VISIBLE && t instanceof String && (((String) t).startsWith("hide:") || ((String) t).startsWith("resize:")
                        || ((String) t).startsWith("expand:")) && x >= c.getLeft() && x < c.getRight() && y >= c.getTop() && y < c.getBottom()) return true;
            }
            return false;
        }
    }

    /** An edit frame that drags as `id`. */
    private EditFrame editFrame(String id) {
        EditFrame f = new EditFrame(this, () -> editMode);
        Dragger.attach(f, id, () -> editMode, this::onDrop);
        return f;
    }

    /** A card of the automatic layout in edit mode, in a frame with the edit buttons; the frame drags the card. */
    private FrameLayout autoEditFrame(View card, String id, boolean canHide) {
        FrameLayout f = editFrame(id);
        f.addView(card, new FrameLayout.LayoutParams(-1, -1));
        addEditButtons(f, id, canHide);
        return f;
    }

    private TextView headerPill(String text) {
        TextView t = Views.text(this, text, 14, pal.text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setSingleLine(true);
        t.setBackground(Glass.card(pal, dp(26), density()));
        return t;
    }

    /** The ids the custom layout can show now, in the default order (before the user's order is applied). */
    private List<String> flowAvailable(List<Model.Tile> tiles) {
        List<String> widgets = new ArrayList<>();
        for (String id : store.widgetOrder) {
            if (store.hiddenWidgets.contains(id)) continue;
            if (UiStore.W_CLOCK.equals(id) || UiStore.W_WEATHER.equals(id)) widgets.add("w:" + id);
            else if (id.startsWith(UiStore.SENSOR_PREFIX) && (sensorDevice(id) != null || waitingForDevices())) widgets.add("w:" + id);
        }
        boolean ac = (acAvailable() || acExpected()) && !store.hiddenWidgets.contains(UiStore.W_AC);
        List<String> tileIds = new ArrayList<>();
        for (String id : shownIds(tiles)) tileIds.add("t:" + id);
        return DashLayout.initialOrder(widgets, ac, tileIds);
    }

    /** The size chip was tapped: the first one switches the dashboard to the custom layout (where every card gets a
     * resize handle); in the custom layout it puts the item back to its automatic size. */
    private void onSizeChip(String id) {
        if (!store.flowOn) {
            if (!switchToFlow()) return;
            showToast("גוררים את הפינה התחתונה של כל כרטיס כדי לשנות את הגודל");
            store.save();
            editResize = true;
            render();
            return;
        }
        setSize(id, DashLayout.AUTO);
    }

    /** Hides a tile ("t:...") or a widget ("w:...") from the dashboard. */
    private void hideItem(String id) {
        AppLog.i("edit", "hide " + id);
        if (id.startsWith("t:")) store.hiddenTiles.add(id.substring(2));
        else store.hiddenWidgets.add(id.substring(2));
        store.save();
        editResize = true;
        render();
    }

    /** Turns the custom layout on (everything automatic, in the automatic order). False when it has to wait. */
    private boolean switchToFlow() {
        if (client != null && !devicesAnswered) {
            showToast("ממתינים לרשימת המכשירים, אפשר לשנות גודל בעוד רגע");
            return false;
        }
        store.flowOrder.clear();
        store.flowOrder.addAll(flowAvailable(shownTiles));
        store.flowOn = true;
        AppLog.i("edit", "switched to the custom layout");
        return true;
    }

    /** Sets the size of one item ("" = automatic, "WxH" = free) in the current screen class. */
    private void setSize(String id, String size) {
        AppLog.i("edit", "size " + id + " -> " + (size.isEmpty() ? "auto" : size));
        if (!store.flowOn && !switchToFlow()) return;
        Map<String, String> m = wide() ? store.sizesWide : store.sizesPhone;
        if (size.isEmpty()) m.remove(id); else m.put(id, size);
        // Everything back to automatic and nobody moved: that is the automatic layout again.
        if (store.sizesWide.isEmpty() && store.sizesPhone.isEmpty() && store.flowOrder.equals(flowAvailable(shownTiles))) store.resetFlow();
        store.save();
        editResize = true;
        render();
    }

    /** The corner handle of a card in the custom layout's edit mode: drag to change the span; the grid reflows live. */
    private View resizeHandle(String id, FlowGrid grid, FrameLayout cell, int[] startSpan) {
        final int kind = DashLayout.kindOf(id);
        final boolean wide = wide();
        FrameLayout h = editButton("resize", "שינוי גודל, גוררים. עכשיו " + DashLayout.sizeLabel(DashLayout.sizeOf(startSpan)), "resize:" + id);
        // The size while dragging, in the middle of the card (the button itself keeps its size).
        TextView label = Views.text(this, "", 15, 0xFFFFFFFF, true);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(12), dp(4), dp(12), dp(4));
        label.setBackground(Views.shape(0xD9000000, 0x8CFFFFFF, dp(1), dp(14)));
        label.setTextDirection(View.TEXT_DIRECTION_LTR);
        label.setVisibility(View.GONE);
        label.setElevation(dp(4));
        cell.addView(label, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        final float[] down = new float[2];
        final int[] cur = {startSpan[0], startSpan[1]};
        h.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getRawX();
                    down[1] = e.getRawY();
                    cur[0] = startSpan[0];
                    cur[1] = startSpan[1];
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float unit = (grid.getWidth() - grid.gap * (grid.gridCols - 1)) / (float) grid.gridCols + grid.gap;
                    float row = Math.max(1, grid.rowHeight()) + grid.gap;
                    // the grid grows to the left (RTL), so a drag to the left is a wider card
                    int[] n = DashLayout.resize(startSpan, Math.round((down[0] - e.getRawX()) / unit), Math.round((e.getRawY() - down[1]) / row), kind, wide);
                    if (n[0] != cur[0] || n[1] != cur[1]) {
                        cur[0] = n[0];
                        cur[1] = n[1];
                        cell.setLayoutParams(new FlowGrid.LP(n[0], n[1]));
                        label.setText(DashLayout.sizeLabel(DashLayout.sizeOf(n)));
                        label.setVisibility(View.VISIBLE);
                        grid.requestLayout();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                    // the page is rebuilt after this touch has been dispatched, never inside it
                    if (cur[0] != startSpan[0] || cur[1] != startSpan[1]) {
                        String size = DashLayout.sizeOf(cur);
                        ui.post(() -> setSize(id, size));
                    } else if (Math.hypot(e.getRawX() - down[0], e.getRawY() - down[1]) < dp(8)) {
                        // a tap, not a drag: back to the automatic size (nothing to do when it already is)
                        Map<String, String> sm = wide ? store.sizesWide : store.sizesPhone;
                        if (sm.containsKey(id)) {
                            showToast("הגודל חזר לאוטומטי");
                            ui.post(() -> setSize(id, DashLayout.AUTO));
                        } else showToast("גוררים את הפינה כדי לשנות גודל");
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    // the gesture was taken away (often because the page is being rebuilt): put the cell back, no rebuild
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                    if (cur[0] != startSpan[0] || cur[1] != startSpan[1]) {
                        cur[0] = startSpan[0];
                        cur[1] = startSpan[1];
                        cell.setLayoutParams(new FlowGrid.LP(startSpan[0], startSpan[1]));
                        grid.requestLayout();
                    }
                    label.setVisibility(View.GONE);
                    return true;
                default:
                    return true;
            }
        });
        return h;
    }

    private void buildFlow(List<Model.Tile> tiles) {
        boolean wide = wide();
        List<String> avail = flowAvailable(tiles);
        if (tiles.isEmpty() && client != null && !devicesAnswered && !editMode) {
            // Cold start: a placeholder for every saved device tile, in its saved size, so nothing moves when they arrive.
            for (String id : store.flowOrder) {
                if (id.startsWith("t:") && !id.equals("t:" + Model.VACUUM_TILE) && !store.hiddenTiles.contains(id.substring(2)) && !avail.contains(id)) avail.add(id);
            }
        }
        List<String> order = DashLayout.arrange(store.flowOrder, avail);
        flowShown = order;
        Map<String, String> sizes = wide ? store.sizesWide : store.sizesPhone;
        java.util.Map<String, Model.Tile> byId = new java.util.HashMap<>();
        for (Model.Tile t : tiles) byId.put(t.id(), t);

        FlowGrid grid = new FlowGrid(this);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.gridCols = DashLayout.cols(wide);
        grid.availHeight = flowAvailH;
        grid.setPadding(0, 0, 0, dp(12));
        grid.setClipChildren(false);
        tilesBig = true;
        // Sizes of the cells in dp, so a device card can pick its content before it is built.
        int[][] spans = new int[order.size()][];
        for (int i = 0; i < spans.length; i++) spans[i] = DashLayout.span(DashLayout.kindOf(order.get(i)), sizes.get(order.get(i)), wide);
        int rows = DashLayout.pack(spans, grid.gridCols)[spans.length][1];
        float d = density();
        float gapDp = grid.gap / d;
        float unitDp = ((getResources().getConfiguration().screenWidthDp - 28) - gapDp * (grid.gridCols - 1)) / grid.gridCols;
        float rowDp = unitDp;   // square cells
        flowCells.clear();
        for (int i = 0; i < order.size(); i++) {
            String id = order.get(i);
            int kind = DashLayout.kindOf(id);
            int[] sp = spans[i];
            float[] cell = {sp[0] * unitDp + (sp[0] - 1) * gapDp, sp[1] * rowDp + (sp[1] - 1) * gapDp};
            View v = flowItem(id, kind, sp, cell, byId);
            if (v != null) {
                if ((flowExpand && !editMode) || (editMode && store.flowOn)) {
                    // The expand button is always in the top right corner, a little outside the card.
                    FrameLayout cellFrame = editMode ? editFrame(id) : new FrameLayout(this);
                    cellFrame.setClipChildren(false);
                    cellFrame.addView(v, new FrameLayout.LayoutParams(-1, -1));
                    if (editMode && !id.equals(DashLayout.ID_QUICK)) {
                        FrameLayout h = editButton("eye_off", "הסתר", "hide:" + id);
                        h.setOnClickListener(x -> hideItem(id));
                        cellFrame.addView(h, editButtonLp(Gravity.TOP | Gravity.RIGHT));
                    }
                    if (editMode) cellFrame.addView(resizeHandle(id, grid, cellFrame, sp), editButtonLp(Gravity.BOTTOM | Gravity.LEFT));
                    if (!editMode) {
                        FrameLayout.LayoutParams exLp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.RIGHT);
                        // On a phone the screen edge clips what sticks out, so the button sits inside the corner there.
                        exLp.topMargin = wide() ? -dp(6) : dp(4);
                        exLp.rightMargin = wide() ? -dp(6) : dp(4);
                        cellFrame.addView(expandButton(id), exLp);
                    }
                    v = cellFrame;
                }
                flowExpand = false;
                grid.addView(v, new FlowGrid.LP(sp[0], sp[1]));
                flowCells.put(id, v);
            } else flowExpand = false;
        }
        if (grid.getChildCount() == 0) {
            TextView empty = Views.text(this, "אין פריטים להצגה. אפשר להחזיר פריטים מוסתרים בעריכה.", 15, pal.sub, false);
            empty.setPadding(dp(8), dp(24), dp(8), dp(8));
            grid.addView(empty, new FlowGrid.LP(grid.gridCols, 1));
        }
        ScrollView sv = new Dragger.EdgeScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        // Room around the grid for the expand buttons that stick out of the cards' corners.
        sv.setPadding(dp(12), dp(12), dp(12), 0);
        sv.setClipToPadding(false);
        content.setClipChildren(false);
        if (content.getParent() instanceof ViewGroup) ((ViewGroup) content.getParent()).setClipChildren(false);
        // The frame clips the scrolled grid to the scroll area: without it the cards scrolled up were drawn over the
        // edit header above the page.
        FrameLayout clip = new FrameLayout(this);
        clip.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        sv.addView(grid);
        sv.setOnScrollChangeListener((v, x, y, ox, oy) -> flowScrollY = y);
        // The visible height decides fill or scroll. It does not depend on the grid, so this settles after one render.
        sv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            if (h > 0 && h != flowAvailH) {
                flowAvailH = h;
                v.post(this::render);
            }
        });
        final int keep = flowScrollY;
        sv.post(() -> sv.scrollTo(0, keep));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, -1);
        svlp.setMargins(-dp(12), -dp(12), -dp(12), 0);
        content.addView(clip, svlp);
    }

    private int flowScrollY;
    /** The cells of the custom layout by item id (the popup's source and the expand buttons look them up). */
    private final Map<String, View> flowCells = new java.util.HashMap<>();
    private boolean sensorNoFacts, flowExpand;

    private View flowItem(String id, int kind, int[] sp, float[] cell, Map<String, Model.Tile> byId) {
        boolean wide = wide();
        switch (kind) {
            case DashLayout.QUICK: {
                View c = exitCard(cell[0], cell[1]);
                if (c instanceof LinearLayout) ((LinearLayout) c).setGravity(Gravity.CENTER_VERTICAL);
                c.setOnLongClickListener(v -> {
                    if (!editMode) enterEdit();
                    return true;
                });
                Dragger.attach(c, DashLayout.ID_QUICK, () -> editMode, this::onDrop);
                if (editMode) c.setForeground(Views.shape(0, pal.dark ? 0x99FFFFFF : 0x80000000, dp(2), dp(20)));
                return c;
            }
            case DashLayout.AC: {
                int at = DashLayout.tier(DashLayout.AC, cell[0], cell[1]);
                flowExpand = at != DashLayout.TIER_LARGE;
                View v = acWidget(wide, at);
                if (v instanceof FrameLayout && ((FrameLayout) v).getChildCount() > 0) {
                    View card = ((FrameLayout) v).getChildAt(0);
                    card.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
                    if (card instanceof LinearLayout) ((LinearLayout) card).setGravity(Gravity.CENTER_VERTICAL);
                    Dragger.attach(card, DashLayout.ID_AC, () -> editMode, this::onDrop);
                }
                return v;
            }
            case DashLayout.VAC: {
                int vt = DashLayout.tier(DashLayout.VAC, cell[0], cell[1]);
                flowExpand = vt != DashLayout.TIER_LARGE;
                return vacuumTile(vt);
            }
            case DashLayout.CLOCK:
                return widgetWrap(UiStore.W_CLOCK, clockWidget(cell[0], cell[1]), true, true);
            case DashLayout.WEATHER:
                int wt = DashLayout.weatherTier(cell[0], cell[1]);
                wxCellW = cell[0];
                wxCellH = cell[1];
                flowExpand = wt != DashLayout.TIER_LARGE && weather != null;
                View wx = weatherWidget(true, wt);
                return widgetWrap(UiStore.W_WEATHER, wx, true, false);
            case DashLayout.SENSOR: {
                String wid = id.substring(2);
                Device sd = sensorDevice(wid);
                if (sd == null && !waitingForDevices()) return null;
                sensorNoFacts = cell[1] < 150;
                View sv = sd == null ? new Skeleton(this, pal, Skeleton.SENSOR) : sensorWidget(sd);
                sensorNoFacts = false;
                return widgetWrap(wid, sv, true, true);
            }
            default: {
                Model.Tile t = byId.get(id.substring(2));
                return t != null ? tileView(t) : new Skeleton(this, pal, Skeleton.TILE);
            }
        }
    }

    // ---- hidden items, reset and cancel (edit mode header) ----

    /** Hidden items that exist now: {id, label}; ids are "t:..." (tiles) or "w:..." (widgets). */
    private List<String[]> hiddenItems() {
        List<String[]> out = new ArrayList<>();
        for (String id : store.widgetOrder) {
            if (!store.hiddenWidgets.contains(id)) continue;
            Device sd = id.startsWith(UiStore.SENSOR_PREFIX) ? sensorDevice(id) : null;
            String label = UiStore.W_CLOCK.equals(id) ? "שעון" : UiStore.W_WEATHER.equals(id) ? "מזג אוויר" : sd != null ? "חיישן · " + sd.name : null;
            if (label != null) out.add(new String[]{"w:" + id, label});
        }
        if (store.hiddenWidgets.contains(UiStore.W_AC) && acAvailable()) out.add(new String[]{"w:" + UiStore.W_AC, "מזגן"});
        if (store.hiddenTiles.contains(Model.VACUUM_TILE) && vac.shown()) out.add(new String[]{"t:" + Model.VACUUM_TILE, "שואב"});
        for (Model.Tile t : allTiles()) if (store.hiddenTiles.contains(t.id())) out.add(new String[]{"t:" + t.id(), nameOf(t)});
        return out;
    }

    private void updateHiddenBtn() {
        if (hiddenBtn == null) return;
        int n = hiddenItems().size();
        hiddenBtn.setText("מוסתרים (" + n + ")");
        hiddenBtn.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }

    private void showHiddenItems() {
        List<String[]> items = hiddenItems();
        if (items.isEmpty()) return;
        GlassSheet sh = new GlassSheet(this, pal, root, "פריטים מוסתרים");
        sh.note("הקישו על פריט כדי להחזיר אותו לדשבורד");
        for (String[] it : items) {
            sh.row(it[1], "", false, () -> {
                if (it[0].startsWith("t:")) store.hiddenTiles.remove(it[0].substring(2)); else store.hiddenWidgets.remove(it[0].substring(2));
                store.save();
                sh.dismiss();
                editResize = true;
                render();
            });
        }
        sh.show();
    }

    private void cancelEdit() {
        store.restoreLayout(editSnapshot);
        store.save();
        exitEdit();
    }

    private void resetLayout() {
        GlassSheet sh = new GlassSheet(this, pal, root, "איפוס פריסה");
        sh.text("הגדלים והסדר שהגדרתם יאופסו, והדשבורד יחזור לפריסה האוטומטית. פריטים מוסתרים יישארו מוסתרים.");
        sh.row("איפוס", "", true, () -> {
            AppLog.i("edit", "reset to the automatic layout");
            store.resetFlow();
            store.tileOrder.clear();
            store.save();
            sh.dismiss();
            editResize = true;
            render();
        });
        sh.row("ביטול", "", false, sh::dismiss);
        sh.show();
    }

    // ---------------- widgets ----------------

    /** Clock and weather in the user's order; on a tablet the "leaving home" card sits at the bottom. */
    private void buildWidgets(LinearLayout parent, boolean wideColumn) {
        // Sensors get a widget of their own; new ones are appended so the saved order survives.
        boolean added = false;
        for (Device d : devices) {
            if (d.isClimate() && !store.widgetOrder.contains(UiStore.sensorWidget(d.id))) {
                store.widgetOrder.add(UiStore.sensorWidget(d.id));
                added = true;
            }
        }
        if (added) store.save();
        for (int i = 0; i < store.widgetOrder.size(); i++) {
            String id = store.widgetOrder.get(i);
            if (store.hiddenWidgets.contains(id)) continue;
            View card;
            if (UiStore.W_CLOCK.equals(id)) card = clockWidget();
            else if (UiStore.W_WEATHER.equals(id)) card = weatherWidget(wideColumn);
            else if (id.startsWith(UiStore.SENSOR_PREFIX)) {
                Device sd = sensorDevice(id);
                if (sd == null && !waitingForDevices()) continue;
                card = sd == null ? new Skeleton(this, pal, Skeleton.SENSOR) : sensorWidget(sd);
            } else continue;
            // The weather card fills what the wide column has left, so nothing below it is a blank gap.
            boolean fill = wideColumn && UiStore.W_WEATHER.equals(id);
            FrameLayout wrap = widgetWrap(id, card, fill, false);
            LinearLayout.LayoutParams lp = fill ? new LinearLayout.LayoutParams(-1, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
            if (parent.getChildCount() > 0) lp.topMargin = dp(shortScreen() ? 8 : 12);
            parent.addView(wrap, lp);
        }
    }

    /** A widget card in its frame: long press, drag and, in edit mode, the hide / size chips. */
    private FrameLayout widgetWrap(String id, View card, boolean fill, boolean centered) {
        FrameLayout wrap = editFrame("w:" + id);
        wrap.setTag("widget");
        wrap.addView(card, new FrameLayout.LayoutParams(-1, fill ? -1 : -2));
        if (centered && card instanceof LinearLayout) ((LinearLayout) card).setGravity(Gravity.CENTER_VERTICAL);
        View.OnLongClickListener lc = v -> {
            if (!editMode) enterEdit();
            return true;
        };
        wrap.setOnLongClickListener(lc);
        card.setOnLongClickListener(lc);
        Dragger.attach(card, "w:" + id, () -> editMode, this::onDrop);
        if (editMode) {
            wrap.setForeground(Views.shape(0, pal.dark ? 0x99FFFFFF : 0x80000000, dp(2), dp(20)));
            if (!store.flowOn) addEditButtons(wrap, "w:" + id, true);   // the custom layout adds them to its cell
        }
        return wrap;
    }

    // ---------------- holiday mode ----------------
    // Before a holiday a temporary one-time copy of each chosen Shabbat automation is created in Tuya and deleted
    // afterwards (HolidayCopies). The real automations are never edited.

    private static final String ENABLED_FIXED = "מצב ההפעלה השתנה בעדכון ותוקן";
    private static final String NOTHING_TO_RESTORE = "nothing-to-restore";
    /** Error text and the request that was sent, offered by the "copy details" button of the next dialog. */
    private String holidayDetails;
    private boolean holidayBusy;
    /** The last run (manual or automatic) failed: the button shows a warning until a run succeeds. */
    private boolean holidayFailed;
    /** Request and error of the last failed run, kept for the "copy details" button of the menu. */
    private String holidayLastDetails;
    /** The holiday popup, when open (it lives inside root, so a new root drops it). */
    private GlassSheet holidaySheet;
    private long holidayLastSync;
    /** After a failed automatic run nothing runs by itself until the next launch or a manual run (no toast every 3 hours). */
    private boolean holidayPaused;
    /** What the last holiday run did, shown by "current status". */
    private String holidayLog = "";

    /** One automation found in the account, for the picker. */
    private static final class AutoEntry {
        long homeId;
        String id, name;
        boolean enabled;
        /** Uses a device Tuya reports as not connected: its test copy cannot switch anything. */
        boolean deviceOffline;
        org.json.JSONObject json;
    }

    private static String todayYmd() {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        if (ScreenSaver.fixedNow >= 0) c.setTimeInMillis(ScreenSaver.fixedNow);   // fixed clock of the screenshot renders
        return String.format(Locale.US, "%04d%02d%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.DAY_OF_MONTH));
    }

    /** The "holiday mode" button in the Shabbat settings page, refilled when the state changes. */
    private LinearLayout holidayBox;

    private void fillHolidaySection() {
        if (holidayBox == null) return;
        holidayBox.removeAllViews();
        holidayBox.addView(Views.text(this, "עותקים לאוטומציות של שבת לפני כל חג. הכפתור מראה את המצב ופותח את התפריט.", 13, pal.sub, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(46));
        lp.topMargin = dp(10);
        holidayBox.addView(holidayPill(), lp);
    }

    private View holidayPill() {
        HolidayCopies.Pill st = HolidayCopies.pill(todayYmd(), !HolidayCopies.parseAutos(store.holidayAutos).isEmpty(),
                holidayFailed, store.holidayReady, HolidayCopies.parseCopies(store.holidayCopies));
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), 0, dp(12), 0);
        android.graphics.drawable.GradientDrawable bg = Glass.chip(pal, dp(22), density());
        if (st.warn) bg.setStroke(dp(1.5f), pal.error);
        pill.setBackground(bg);
        pill.setContentDescription("מצב חג: " + st.text + ". הגדרות ועותקים לאוטומציות של שבת");
        pill.addView(Views.icon(this, "clock", 18, st.warn ? pal.error : pal.sub));
        TextView label = Views.text(this, st.text, 14, st.warn ? pal.error : pal.text, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(8));
        pill.addView(label, lp);
        pill.setOnClickListener(v -> {
            if (!editMode) holidayMenu();
        });
        return pill;
    }

    private String holidayName() {
        try {
            return new org.json.JSONObject(store.holiday).optString("name");
        } catch (Exception e) {
            return "";
        }
    }

    private void holidayStatus(String msg, boolean busy) {
        holidayBusy = busy;
        if (!editMode) render();
        if (!onMain) fillHolidaySection();
        if (msg == null) return;
        if (busy) showToast(msg);
        else {
            final String details = holidayDetails;
            holidayDetails = null;
            if (details != null) holidayLastDetails = details;
            GlassSheet sh = holidayNewSheet("מצב חג");
            if (sh == null) return;
            sh.text(msg);
            sh.primary("אישור", null);
            if (details != null) sh.secondary("העתק פרטים", () -> holidayCopyDetails(details));
            sh.show();
        }
    }

    /** A new holiday popup (closing any open one); null when the main screen is not showing. */
    private GlassSheet holidayNewSheet(String title) {
        if (holidaySheet != null) holidaySheet.dismiss();
        holidaySheet = null;
        if (root == null || !(onMain || "shabbat".equals(settingsPage))) return null;   // the main screen, or the Shabbat settings page
        holidaySheet = new GlassSheet(this, pal, root, title);
        return holidaySheet;
    }

    private void holidayCopyDetails(String details) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("holiday", details));
        showToast("הועתק");
    }

    /** Tuya's own code and message, so a missing API service shows up as it is. */
    private static String holidayError(Exception e) {
        if (e instanceof TuyaClient.ApiException) {
            return "Tuya " + ((TuyaClient.ApiException) e).code + ": " + e.getMessage();
        }
        return describe(e);
    }

    private HolidayCopies.Cloud holidayCloud() {
        final TuyaClient c = client;
        return new HolidayCopies.Cloud() {
            public org.json.JSONObject get(long home, String id) throws Exception {
                return c.getAutomation(home, id);
            }

            public String create(long home, org.json.JSONObject body) throws Exception {
                return c.createAutomation(home, body);
            }

            public void enable(long home, String id, boolean on) throws Exception {
                c.setAutomationEnabled(home, id, on);
            }

            public void delete(long home, String id) throws Exception {
                c.deleteAutomation(home, id);
            }

            public String findByName(long home, String name) throws Exception {
                org.json.JSONArray a = c.listAutomations(home);
                for (int i = 0; i < a.length(); i++) {
                    org.json.JSONObject o = a.getJSONObject(i);
                    if (name.equals(o.optString("name"))) return o.optString("automation_id", o.optString("id"));
                }
                return "";
            }
        };
    }

    private void holidayMenu() {
        if (!onMain) fillHolidaySection();
        GlassSheet sh = holidayNewSheet("מצב חג");
        if (sh == null) return;
        List<HolidayCopies.Auto> autos = HolidayCopies.parseAutos(store.holidayAutos);
        List<HolidayCopies.Copy> copies = HolidayCopies.parseCopies(store.holidayCopies);
        sh.add(holidayStatusBox(sh, autos, copies));
        sh.row("בחירת האוטומציות של שבת", autos.isEmpty() ? "עוד לא נבחרו" : autos.size() + " נבחרו", false, this::holidayPickAutos);
        sh.row("יצירת עותקים לחג הקרוב", "תצוגה מקדימה, ואישור לפני שנוצר משהו", false, () -> holidaySyncNow(true));
        if (!copies.isEmpty()) sh.row("מחיקת כל העותקים", copies.size() + " עותקים קיימים", true, this::holidayDeleteAll);
        if (holidayLastDetails != null) {
            final String d = holidayLastDetails;
            sh.row("העתקת פרטי השגיאה", "לשליחה לבדיקה", false, () -> {
                holidayCopyDetails(d);
                holidayMenu();
            });
        }
        holidayDetailsNotes(sh, autos);
        sh.primary("סגירה", null);
        sh.secondary("מתקדם", this::holidayAdvanced);
        sh.show();
    }

    /** The status at the top of the menu: next holiday, readiness, the copies with their times, the last run. */
    private View holidayStatusBox(GlassSheet sh, List<HolidayCopies.Auto> autos, List<HolidayCopies.Copy> copies) {
        final String today = todayYmd();
        LinearLayout b = sh.box(holidayFailed ? pal.error : 0);
        if (holidayFailed) b.addView(sh.line("⚠ הפעולה האחרונה נכשלה", 16, pal.error, true));
        if (autos.isEmpty()) {
            b.addView(sh.line("עוד לא נבחרו אוטומציות", 16, pal.text, true));
            b.addView(sh.line("בחרו את האוטומציות של שבת, והאפליקציה תכין להן עותקים לפני כל חג.", 13, pal.sub, false));
            return b;
        }
        YomTov.Segment next = HolidayCopies.nextHoliday(today, 60);
        if (next == null) {
            b.addView(sh.line("אין חג ב-60 הימים הקרובים", 16, pal.text, true));
        } else {
            String key = next.days.get(0);
            int n = YomTov.daysBetween(today, key);
            b.addView(sh.line(next.name + " · " + YomTov.dateLabel(key)
                    + (n <= 0 ? " (עכשיו)" : " (בעוד " + n + (n == 1 ? " יום" : " ימים") + ")"), 16, pal.text, true));
            String state;
            int color = pal.sub;
            if (n > HolidayCopies.HORIZON_DAYS) {
                state = "העותקים ייווצרו בעוד " + (n - HolidayCopies.HORIZON_DAYS) + " ימים (עד " + HolidayCopies.HORIZON_DAYS + " ימים לפני החג)";
            } else if (holidayFailed) {
                state = "העותקים לא עודכנו בגלל השגיאה";
                color = pal.error;
            } else if (HolidayCopies.isReady(store.holidayReady, key)) {
                state = "✓ הכול מוכן לחג";
                color = pal.good;
            } else {
                state = "ממתין ליצירת עותקים";
            }
            b.addView(sh.line(state, 14, color, true));
        }
        if (!copies.isEmpty()) {
            for (HolidayCopies.Copy c : copies) {
                StringBuilder when = new StringBuilder();
                for (String f : c.firings) {
                    if (when.length() > 0) when.append(" · ");
                    when.append(YomTov.firingLabel(f));
                }
                if (when.length() == 0 && !c.lastDay.isEmpty()) when.append("עד ").append(YomTov.dateLabel(c.lastDay));
                TextView t = sh.line("• " + c.name + (when.length() == 0 ? "" : ": " + when), 13, pal.sub, false);
                t.setPadding(0, dp(4), 0, 0);
                b.addView(t);
            }
        } else if (next != null && HolidayCopies.isReady(store.holidayReady, next.days.get(0))) {
            b.addView(sh.line("לא נדרשו עותקים: הטיימרים הרגילים כבר מכסים את ימי החג", 13, pal.sub, false));
        }
        return b;
    }

    /** Below the actions: the chosen automations, the last run and how it works. Scrolls with the rest. */
    private void holidayDetailsNotes(GlassSheet sh, List<HolidayCopies.Auto> autos) {
        if (!autos.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (HolidayCopies.Auto a : autos) {
                if (names.length() > 0) names.append(", ");
                names.append(a.name);
            }
            sh.section("אוטומציות שנבחרו");
            sh.note(names.toString());
        }
        if (!holidayLog.isEmpty()) {
            sh.section("הפעולה האחרונה");
            sh.note(holidayLog);
        }
        sh.section("איך זה עובד");
        sh.note("העותקים נוצרים אוטומטית עד " + HolidayCopies.HORIZON_DAYS + " ימים לפני חג ונמחקים אחריו. האפליקציה לא כותבת ל-Tuya בשישי, בשבת, בערב חג ובחג.");
    }

    private void holidayAdvanced() {
        GlassSheet sh = holidayNewSheet("מתקדם");
        if (sh == null) return;
        sh.row("עותק בדיקה חי", "יוצר אוטומציה חד-פעמית שתרוץ באמת בעוד 5 דקות", false, this::holidayPickTest);
        if (!store.holiday.isEmpty()) sh.row("החזרת אוטומציה שנערכה בניסוי הקודם", holidayName(), false, this::holidayRestoreAsk);
        sh.primary("חזרה", this::holidayMenu);
        sh.show();
    }


    /**
     * Loads the account's automations (background thread) and hands them to {@code then} on the UI thread.
     * {@code onlyUsable}: leave out disabled automations and those that use a device that is offline.
     */
    private void holidayLoadAutomations(boolean onlyUsable, java.util.function.Consumer<List<AutoEntry>> then) {
        if (client == null) {
            holidayStatus("אין חיבור ל-Tuya Cloud.", false);
            return;
        }
        holidayStatus("טוען אוטומציות…", true);
        Set<String> uids = new HashSet<>();
        Set<String> offline = new HashSet<>();   // devices Tuya reports as not connected
        for (Device d : devices) {
            uids.add(d.uid);
            if (!d.online) offline.add(d.id);
        }
        cmd.execute(() -> {
            try {
                List<AutoEntry> found = new ArrayList<>();
                for (long home : client.homeIds(uids)) {
                    org.json.JSONArray a = client.listAutomations(home);
                    for (int i = 0; i < a.length(); i++) {
                        org.json.JSONObject o = a.getJSONObject(i);
                        AutoEntry e = new AutoEntry();
                        e.homeId = home;
                        e.id = o.optString("automation_id", o.optString("id"));
                        e.name = o.optString("name");
                        e.enabled = o.optBoolean("enabled", true);
                        e.json = o;
                        if (e.id.isEmpty()) continue;
                        boolean down = false;
                        for (String dev : HolidayMode.deviceIds(o)) if (offline.contains(dev)) down = true;
                        e.deviceOffline = down;
                        if (!onlyUsable || e.enabled && !down) found.add(e);
                    }
                }
                ui.post(() -> {
                    holidayStatus(null, false);
                    if (found.isEmpty()) holidayStatus(onlyUsable ? "לא נמצאו אוטומציות פעילות שכל המכשירים שלהן מחוברים." : "לא נמצאו אוטומציות בחשבון.", false);
                    else then.accept(found);
                });
            } catch (Exception e) {
                final String m = holidayError(e);
                ui.post(() -> holidayStatus(m, false));
            }
        });
    }

    private static String autoLabel(AutoEntry e) {
        return e.name + "\n" + HolidayMode.summary(e.json) + (e.enabled ? "" : " · כבויה")
                + (e.deviceOffline ? " · מכשיר לא מחובר" : "");
    }

    private void holidayPickAutos() {
        holidayLoadAutomations(true, this::holidayShowPicker);
    }

    private void holidayShowPicker(List<AutoEntry> found) {
        {
            List<HolidayCopies.Auto> chosen = HolidayCopies.parseAutos(store.holidayAutos);
            final boolean[] on = new boolean[found.size()];
            GlassSheet sh = holidayNewSheet("אילו אוטומציות להעתיק לחג?");
            if (sh == null) return;
            sh.note("מסמנים את האוטומציות של שבת. לכל אחת ייווצר לפני חג עותק חד-פעמי, והמקור לא ישתנה.");
            for (int i = 0; i < on.length; i++) {
                final int idx = i;
                AutoEntry e = found.get(i);
                String reason = HolidayMode.supportReason(e.json);
                boolean was = false;
                for (HolidayCopies.Auto a : chosen) if (a.id.equals(e.id)) was = true;
                on[i] = reason == null && (chosen.isEmpty() ? e.name.contains("שבת") : was);
                sh.check(e.name, HolidayMode.summary(e.json), reason, on[i], v -> on[idx] = v);
            }
            sh.primary("שמירה", () -> {
                List<HolidayCopies.Auto> out = new ArrayList<>();
                for (int i = 0; i < on.length; i++) {
                    if (!on[i]) continue;
                    HolidayCopies.Auto a = new HolidayCopies.Auto();
                    a.homeId = found.get(i).homeId;
                    a.id = found.get(i).id;
                    a.name = found.get(i).name;
                    out.add(a);
                }
                String json = HolidayCopies.autosJson(out);
                if (!json.equals(store.holidayAutos)) store.holidayReady = "";   // a new choice has not been synced yet
                store.holidayAutos = json;
                store.save();
                render();
                showToast(out.isEmpty() ? "לא נבחרו אוטומציות" : "נשמרו " + out.size() + " אוטומציות");
                holidayMenu();
            });
            sh.secondary("ביטול", this::holidayMenu);
            sh.show();
        }
    }

    private void holidayApplyResult(HolidayCopies.Result r) {
        List<HolidayCopies.Copy> copies = HolidayCopies.parseCopies(store.holidayCopies);
        for (HolidayCopies.Copy gone : r.removed) {
            for (int i = copies.size() - 1; i >= 0; i--) if (copies.get(i).id.equals(gone.id)) copies.remove(i);
        }
        copies.addAll(r.created);
        store.holidayCopies = HolidayCopies.copiesJson(copies);
        store.save();
        StringBuilder sb = new StringBuilder();
        for (String l : r.log) sb.append("• ").append(l).append('\n');
        holidayLog = sb.toString().trim();
        holidayDetails = r.details;
        holidayLastDetails = r.details;
        holidayFailed = r.failed;
    }

    private void holidaySyncNow(boolean manual) {
        if (manual) holidayPreview();
        else holidayRunSync(false);
    }

    /** True when the sync can run: connected and some automation chosen. A manual run says what is missing. */
    private boolean holidayReadyToRun(boolean manual) {
        if (client == null) {
            if (manual) holidayStatus("אין חיבור ל-Tuya Cloud.", false);
            return false;
        }
        if (HolidayCopies.parseAutos(store.holidayAutos).isEmpty()) {
            if (manual) holidayStatus("עוד לא נבחרו אוטומציות. בחרו אותן בתפריט מצב חג.", false);
            return false;
        }
        return true;
    }

    /** Manual run, step one: reads what would be created (nothing is written) and asks before creating. */
    private void holidayPreview() {
        if (!holidayReadyToRun(true)) return;
        final List<HolidayCopies.Auto> autos = HolidayCopies.parseAutos(store.holidayAutos);
        final List<HolidayCopies.Copy> copies = HolidayCopies.parseCopies(store.holidayCopies);
        final String today = todayYmd();
        holidayStatus("בודק מה צריך ליצור…", true);
        cmd.execute(() -> {
            HolidayCopies.Preview p = HolidayCopies.preview(holidayCloud(), autos, copies, today, HolidayCopies.HORIZON_DAYS);
            ui.post(() -> {
                holidayBusy = false;
                if (p.error != null) {
                    holidayFailed = true;
                    holidayDetails = p.details;
                    holidayLastDetails = p.details;
                    holidayStatus(p.error, false);
                } else {
                    holidayShowPreview(p, today);
                }
            });
        });
    }

    private void holidayShowPreview(HolidayCopies.Preview p, String today) {
        GlassSheet sh = holidayNewSheet("יצירת עותקים לחג");
        if (sh == null) return;
        if (HolidayCopies.quietDay(today)) {
            LinearLayout w = sh.box(pal.error);
            w.addView(sh.line("⚠ היום שישי, שבת, ערב חג או חג. האפליקציה לא כותבת ל-Tuya בימים כאלה בעצמה. מומלץ להמתין ליום חול.", 14, pal.error, true));
            sh.add(w);
        }
        boolean any = false;
        for (HolidayCopies.Item it : p.items) {
            if (it.body != null) {
                any = true;
                LinearLayout b = sh.box(0);
                b.addView(sh.line(it.autoName + " · " + it.segName, 15, pal.text, true));
                for (String f : it.firings) b.addView(sh.line("• " + YomTov.firingLabel(f), 14, pal.sub, false));
                for (String w : it.warnings) b.addView(sh.line(w, 12, pal.sub, false));
                sh.add(b);
            } else {
                String why = it.skip;
                if (!it.warnings.isEmpty()) why += " (" + it.warnings.get(0) + ")";
                sh.note("„" + it.autoName + "“ · " + it.segName + ": " + why);
            }
        }
        if (p.toDelete > 0) sh.note("יימחקו " + p.toDelete + " עותקים של חגים שהסתיימו.");
        if (!any) {
            sh.text(p.existing > 0 ? "אין מה ליצור: כל העותקים לחגים הקרובים כבר קיימים (" + p.existing + ")."
                    : "אין מה ליצור: אין חג ב-" + HolidayCopies.HORIZON_DAYS + " הימים הקרובים, או שאין אוטומציה שצריכה עותק.");
        }
        if (any || p.toDelete > 0) {
            sh.primary(any ? "יצירה" : "מחיקה", () -> holidayRunSync(true));
            sh.secondary("ביטול", this::holidayMenu);
        } else {
            sh.primary("אישור", this::holidayMenu);
        }
        sh.show();
    }

    /** Creates the copies of the coming holidays and deletes finished ones, by hand (after the preview) or on the timer. */
    private void holidayRunSync(boolean manual) {
        if (!holidayReadyToRun(manual)) return;
        List<HolidayCopies.Auto> autos = HolidayCopies.parseAutos(store.holidayAutos);
        List<HolidayCopies.Copy> copies = HolidayCopies.parseCopies(store.holidayCopies);
        final String today = todayYmd();
        holidayLastSync = System.currentTimeMillis();
        if (manual) holidayPaused = false;
        holidayBusy = true;
        if (manual) holidayStatus("יוצר עותקים…", true);
        cmd.execute(() -> {
            HolidayCopies.Result r = HolidayCopies.sync(holidayCloud(), autos, copies, today, HolidayCopies.HORIZON_DAYS);
            ui.post(() -> {
                holidayApplyResult(r);
                if (!r.failed) holidayMarkReady(today);
                if (manual) {
                    holidayStatus(r.log.isEmpty() ? "הכול מעודכן: אין חג ב-" + HolidayCopies.HORIZON_DAYS + " הימים הקרובים, וכל העותקים קיימים." : holidayLog, false);
                } else {   // on the timer: no popup on the wall tablet, only a toast; the button shows a warning on failure
                    holidayBusy = false;
                    if (r.failed) holidayPaused = true;
                    if (r.failed) showToast("מצב חג: שגיאה ביצירת עותקים. הקישו על כפתור מצב חג לפרטים");
                    else if (!r.created.isEmpty() || !r.removed.isEmpty()) {
                        showToast("מצב חג: נוצרו " + r.created.size() + " עותקים, נמחקו " + r.removed.size());
                    }
                    if (!editMode) render();
                }
            });
        });
    }

    /** A run finished without a failure: every holiday in the window is covered, even when it needed no copy. */
    private void holidayMarkReady(String today) {
        store.holidayReady = HolidayCopies.readyKeys(today);
        store.save();
    }

    /** Called from the periodic tick: at most every three hours, never on Friday, Shabbat, erev chag or chag. */
    private void holidayAutoSync() {
        if (client == null || holidayBusy || holidayPaused || editMode) return;
        if (System.currentTimeMillis() - holidayLastSync < 3 * 3600_000L) return;
        if (HolidayCopies.parseAutos(store.holidayAutos).isEmpty()) return;
        if (HolidayCopies.quietDay(todayYmd())) return;
        holidaySyncNow(false);
    }

    private void holidayPickTest() {
        // Everything is offered here, disabled ones and ones with an offline device too ("ניסוי"): the safe way to test.
        holidayLoadAutomations(false, this::holidayShowTestPicker);
    }

    private void holidayShowTestPicker(List<AutoEntry> found) {
        {
            GlassSheet sh = holidayNewSheet("עותק בדיקה: מאיזו אוטומציה?");
            if (sh == null) return;
            sh.note("העותק ירוץ בעוד 5 דקות, חד-פעמי להיום, אלא אם המכשיר של האוטומציה לא מחובר. אחרי הבדיקה מוחקים אותו בכפתור \"מחיקת כל העותקים\".");
            for (AutoEntry e : found) sh.row(e.name, HolidayMode.summary(e.json) + (e.enabled ? "" : " · כבויה")
                    + (e.deviceOffline ? " · מכשיר לא מחובר" : ""), false, () -> holidayRunTest(e));
            sh.secondary("ביטול", this::holidayAdvanced);
            sh.show();
        }
    }

    private void holidayRunTest(AutoEntry e) {
        final HolidayCopies.Auto a = new HolidayCopies.Auto();
        a.homeId = e.homeId;
        a.id = e.id;
        a.name = e.name;
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        c.add(java.util.Calendar.MINUTE, 5);
        final String today = String.format(Locale.US, "%04d%02d%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.DAY_OF_MONTH));
        final String hhmm = String.format(Locale.US, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
        holidayStatus("יוצר עותק בדיקה…", true);
        cmd.execute(() -> {
            HolidayCopies.Result r = HolidayCopies.test(holidayCloud(), a, today, hhmm);
            ui.post(() -> {
                holidayApplyResult(r);
                holidayStatus(holidayLog, false);
            });
        });
    }

    private void holidayDeleteAll() {
        List<HolidayCopies.Copy> copies = HolidayCopies.parseCopies(store.holidayCopies);
        if (copies.isEmpty()) {
            holidayStatus("אין העתקים למחוק.", false);
            return;
        }
        GlassSheet sh = holidayNewSheet("למחוק את כל העותקים?");
        if (sh == null) return;
        sh.text(copies.size() + " עותקים זמניים יימחקו מ-Tuya. האוטומציות המקוריות לא ייפגעו.");
        sh.note("בתוך " + HolidayCopies.HORIZON_DAYS + " ימים לפני חג הם ייווצרו שוב אוטומטית. כדי למנוע את זה, מסירים את הסימון באוטומציות בתפריט מצב חג.");
        sh.danger("מחיקה", () -> {
            holidayStatus("מוחק…", true);
            cmd.execute(() -> {
                HolidayCopies.Result r = HolidayCopies.deleteAll(holidayCloud(), copies);
                ui.post(() -> {
                    store.holidayReady = "";
                    holidayApplyResult(r);
                    holidayStatus(holidayLog.isEmpty() ? "אין מה למחוק" : holidayLog, false);
                });
            });
        });
        sh.secondary("ביטול", this::holidayMenu);
        sh.show();
    }

    /**
     * Writes the automation (legacy restore of the earlier weekday experiment). Tuya requires a background; an empty
     * one is tried first, and if Tuya refuses it for that reason the documented sample image is used.
     */
    private void holidayPut(long homeId, String id, org.json.JSONObject body) throws Exception {
        try {
            client.updateAutomation(homeId, id, body);
        } catch (TuyaClient.ApiException e) {
            String msg = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
            if (!msg.contains("background") || !body.optString("background").isEmpty()) throw e;
            body.put("background", HolidayMode.SAMPLE_BACKGROUND);
            client.updateAutomation(homeId, id, body);
        }
    }

    /** True when the automation in the cloud already equals the saved original (nothing to restore). */
    private boolean holidayUnchanged(long homeId, String id, org.json.JSONObject original) {
        try {
            return HolidayMode.verify(HolidayMode.copyBody(original), client.getAutomation(homeId, id)) == null;
        } catch (Exception e) {
            return false;
        }
    }

    /** Reads the automation back; fixes the enabled flag if the write flipped it. Returns a problem text or null. */
    private String holidayCheck(long homeId, String id, org.json.JSONObject sent, org.json.JSONObject original) throws Exception {
        org.json.JSONObject after = client.getAutomation(homeId, id);
        String problem = HolidayMode.verify(sent, after);
        boolean was = original.optBoolean("enabled", true);
        if (after.has("enabled") && after.optBoolean("enabled") != was) {
            client.setAutomationEnabled(homeId, id, was);
            problem = problem == null ? ENABLED_FIXED : problem + "; מצב ההפעלה תוקן";
        }
        return problem;
    }

    private void holidayRestoreAsk() {
        GlassSheet sh = holidayNewSheet("להחזיר למצב הרגיל?");
        if (sh == null) return;
        sh.text("„" + holidayName() + "“ תחזור להגדרות המקוריות שלה.");
        sh.primary("החזר", this::holidayRestore);
        sh.secondary("ביטול", this::holidayAdvanced);
        sh.show();
    }

    private void holidayRestore() {
        final org.json.JSONObject saved;
        try {
            saved = new org.json.JSONObject(store.holiday);
        } catch (Exception e) {
            store.holiday = "";
            store.save();
            holidayStatus(null, false);
            return;
        }
        if (client == null) {
            holidayStatus("אין חיבור ל-Tuya Cloud.", false);
            return;
        }
        holidayStatus("מחזיר…", true);
        cmd.execute(() -> {
            try {
                long home = saved.getLong("homeId");
                String id = saved.getString("id");
                org.json.JSONObject original = saved.getJSONObject("original");
                org.json.JSONObject body = HolidayMode.copyBody(original);
                String problem;
                if (holidayUnchanged(home, id, original)) {
                    problem = NOTHING_TO_RESTORE;   // never changed (or already restored): no write needed
                } else {
                    holidayPut(home, id, body);
                    problem = holidayCheck(home, id, body, original);
                }
                final boolean ok = problem == null || problem.equals(ENABLED_FIXED) || problem.equals(NOTHING_TO_RESTORE);
                ui.post(() -> {
                    if (ok) {   // verified: drop the backup. Otherwise keep it so the user can try again.
                        store.holiday = "";
                        store.save();
                    }
                    holidayStatus(NOTHING_TO_RESTORE.equals(problem) ? "לא היה מה להחזיר: האוטומציה כבר זהה למקור."
                            : ok ? "הוחזר למצב המקורי." : "ההחזרה לא אומתה (" + problem + "). המקור עדיין שמור.", false);
                });
            } catch (Exception e) {
                final String m = holidayError(e);
                ui.post(() -> holidayStatus("ההחזרה נכשלה (" + m + "). המקור עדיין שמור, נסו שוב.", false));
            }
        });
    }

    // ---------------- IR air conditioner ----------------

    /** The AC remote Tuya lists for the account (category infrared_ac), or null. */
    private Device acRemoteDevice(List<Device> list) {
        for (Device d : list) if (!store.acRemote.isEmpty() && d.id.equals(store.acRemote)) return d;
        for (Device d : list) if (Model.isIrAc(d.category)) return d;   // first run, or the remote was re-paired
        return null;
    }

    /** Cold start: the AC card is saved to exist, its device list has not come yet. */
    private boolean acExpected() {
        return waitingForDevices() && !store.acRemote.isEmpty();
    }

    private boolean acAvailable() {
        return acRemoteDevice(devices) != null;
    }

    /**
     * Reads the AC state, finding the hub on the first run. Returns {power, mode, temp, wind} or null.
     * Runs on the background thread. Sets acIds when the ids were (re)discovered. Any API refusal
     * stops further tries for this launch and leaves a message on the card.
     */
    private int[] acPoll(List<Device> fresh, String[] acIds) {
        if (acFailed || client == null) return null;
        Device remote = acRemoteDevice(fresh);
        if (remote == null) return null;
        List<String> hubs = new ArrayList<>();
        if (!store.acHub.isEmpty() && remote.id.equals(store.acRemote)) hubs.add(store.acHub);   // else (re)discover
        else {
            if (!remote.irId.isEmpty()) hubs.add(remote.irId);
            for (Device d : fresh) {   // the hub is the Smart IR device itself; try the usual hub categories first
                if (d != remote && !hubs.contains(d.id) && ("wnykq".equals(d.category) || "hwktwkq".equals(d.category))) hubs.add(d.id);
            }
            for (Device d : fresh) {
                if (d != remote && !hubs.contains(d.id) && d.switches.isEmpty() && !d.isClimate() && hubs.size() < 4) hubs.add(d.id);
            }
        }
        Exception last = null;
        for (String hub : hubs) {
            try {
                org.json.JSONObject r = client.acStatus(hub, remote.id);
                acIds[0] = hub;
                acIds[1] = remote.id;
                return new int[]{
                        Model.acInt(r.opt("power"), acPower ? 1 : 0),
                        Model.acInt(r.opt("mode"), acMode),
                        Model.acInt(r.opt("temp"), acTemp),
                        Model.acInt(r.opt("wind"), acWind)};
            } catch (TuyaClient.ApiException e) {
                last = e;
            } catch (Exception e) {
                return null;   // network hiccup: try again on the next refresh
            }
        }
        acFailed = true;
        final String msg = "לא ניתן לשלוט במזגן. ודאו שבפרויקט ב-Tuya Cloud פעיל השירות \"IR Control Hub Open Service\""
                + (last == null ? "" : " (" + describe(last) + ")");
        ui.post(() -> {
            acError = msg;
            if (!editMode) render();
        });
        return null;
    }

    /** A tap: change the local state at once, send one IR command shortly after the last tap. */
    private void acChange(Runnable change, long delayMs) {
        if (acLoading()) return;   // the state is not known yet: a tap would send made-up defaults to the real AC
        change.run();
        acKnown = true;
        acError = null;
        acCmdAt = System.currentTimeMillis();
        ui.removeCallbacks(acFlush);
        ui.postDelayed(acFlush, delayMs);
        render();
    }

    private void acSend() {
        if (client == null || store.acHub.isEmpty() || store.acRemote.isEmpty()) {
            acError = "המזגן עדיין לא אותר, נסו שוב בעוד רגע";
            render();
            return;
        }
        final String hub = store.acHub, remote = store.acRemote;
        final boolean power = acPower;
        final int mode = acMode, temp = acTemp, wind = acWind;
        cmd.execute(() -> {
            try {
                client.acSend(hub, remote, power, mode, temp, wind);
                ui.post(() -> acCmdAt = System.currentTimeMillis());
            } catch (Exception e) {
                ui.post(() -> {
                    acCmdAt = 0;
                    acError = "הפקודה למזגן נכשלה: " + describe(e);
                    render();
                });
            }
        });
    }

    /** Highlight of the mode button per Tuya mode value (0 cool, 1 heat, 2 auto, 3 fan, 4 dry). */
    private static final int[] AC_MODE_COLORS = {0xFF3D8FD8, 0xFFDB8E2A, 0xFF7C6FD0, 0xFF7C8596, 0xFF3E9C8E};

    /**
     * Control bar, left to right: − (lower temperature), mode (tap for the next one), fan speed (tap for the next
     * one), + (raise temperature). The mode button is lit in the mode's colour.
     */
    private View acControlBar(boolean tight) {
        LinearLayout bar = new LinearLayout(this);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bar.setBaselineAligned(false);
        bar.setBackground(Glass.chip(pal, dp(18), density()));
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        int fg = pal.dark ? Color.WHITE : 0xFF2A2F38;
        int ic = tight ? 22 : 26;
        boolean live = acKnown && acPower;

        View minus = acBarCell(null, "−", null, fg, 0, tight);
        minus.setContentDescription("הורדת טמפרטורה, עכשיו " + acTemp + " מעלות");
        minus.setOnClickListener(v -> acStepTemp(-1));

        int mc = acMode >= 0 && acMode < AC_MODE_COLORS.length ? AC_MODE_COLORS[acMode] : AC_MODE_COLORS[0];
        ImageView mi = Views.icon(this, Model.acModeIcon(acMode), ic, live ? Color.WHITE : fg);
        View mode = acBarCell(mi, null, Model.acModeName(acMode), live ? Color.WHITE : fg, live ? mc : 0, tight);
        mode.setContentDescription("מצב: " + Model.acModeName(acMode) + ". לחיצה עוברת למצב הבא");
        mode.setOnClickListener(v -> {
            if (!editMode && acPower) acChange(() -> acMode = Model.acNextBarMode(acMode), AC_DEBOUNCE_MS);
        });

        ImageView wi = Views.icon(this, "wind", ic, fg);
        // Narrow screens: just the value ("אוטומטית"), the wind icon already says it is the speed.
        String sl = (wide() ? "מהירות " : "") + Model.acWindName(acWind);
        View speed = acBarCell(wi, null, sl, fg, 0, tight);
        speed.setContentDescription("מהירות: " + Model.acWindName(acWind) + ". לחיצה עוברת למהירות הבאה");
        speed.setOnClickListener(v -> {
            if (!editMode && acPower) acChange(() -> acWind = Model.acNextWind(acWind), AC_DEBOUNCE_MS);
        });

        View plus = acBarCell(null, "+", null, fg, 0, tight);
        plus.setContentDescription("העלאת טמפרטורה, עכשיו " + acTemp + " מעלות");
        plus.setOnClickListener(v -> acStepTemp(1));

        bar.addView(minus, new LinearLayout.LayoutParams(0, -1, 0.8f));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -1, 1.2f);
        mlp.setMargins(dp(4), 0, dp(4), 0);
        bar.addView(mode, mlp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -1, 1.2f);
        slp.setMarginEnd(dp(4));
        bar.addView(speed, slp);
        bar.addView(plus, new LinearLayout.LayoutParams(0, -1, 0.8f));
        if (acLoading()) {   // mode and speed are data, not controls: they blink until the state is read (−/+ stay)
            for (View cell : new View[]{mode, speed}) {
                ViewGroup g = (ViewGroup) cell;
                g.getChildAt(0).setVisibility(View.INVISIBLE);
                TextView lb = (TextView) g.getChildAt(1);
                Skeleton.blink(lb, pal, lb.getText().toString());
            }
        }
        return bar;
    }

    /** One cell of the control bar: an icon (or a big − / + glyph) over a label, on a lit background when `fill` != 0. */
    private View acBarCell(ImageView icon, String glyph, String label, int fg, int fill, boolean tight) {
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(4), dp(tight ? 5 : 7), dp(4), dp(tight ? 5 : 7));
        if (fill != 0) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{lighten(fill, 0.25f), fill});
            g.setCornerRadius(dp(14));
            g.setStroke(dp(1.5f), lighten(fill, 0.5f));
            cell.setBackground(g);
        } else {
            cell.setBackground(Views.shape(pal.dark ? 0x14FFFFFF : 0x0D000000, 0, 0, dp(14)));
        }
        if (icon != null) {
            int s = icon.getLayoutParams().width;
            cell.addView(icon, new LinearLayout.LayoutParams(s, s));
        }
        if (glyph != null) {
            TextView g = Views.text(this, glyph, tight ? 30 : 34, fg, false);
            g.setIncludeFontPadding(false);
            g.setTextDirection(View.TEXT_DIRECTION_LTR);
            g.setGravity(Gravity.CENTER);
            cell.addView(g, new LinearLayout.LayoutParams(-2, -2));
        }
        if (label != null) {
            TextView t = Views.text(this, label, 12, fg, true);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.topMargin = dp(2);
            cell.addView(t, tlp);
        }
        return cell;
    }

    private static int lighten(int c, float f) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r += Math.round((255 - r) * f);
        g += Math.round((255 - g) * f);
        b += Math.round((255 - b) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** −/+ in the bar: one degree, kept within the remote's range. */
    private void acStepTemp(int delta) {
        int t = Model.acClampTemp(acTemp + delta);
        if (!editMode && acPower && t != acTemp) acChange(() -> acTemp = t, AC_DEBOUNCE_MS);
    }


    /**
     * Air-conditioner card, laid out like the Smart Life panel: name, model and the big set temperature on the
     * left, the indoor unit with its state line in the middle, a round power button on the right, and the bar of
     * modes along the bottom (left to right: cool, heat, dry, fan). −/+ next to the temperature change it.
     */
    private View acWidget(boolean wide) {
        return acWidget(wide, -1);
    }

    /** @param tier -1 or large: the full card; medium / small: the compact card with an expand button (custom layout) */
    private View acWidget(boolean wide, int tier) {
        if (tier == DashLayout.TIER_MEDIUM || tier == DashLayout.TIER_SMALL) return acWrap(acCompactCard(tier));
        Device d = acRemoteDevice(devices);
        boolean tight = shortScreen();
        LinearLayout card = glassCard();
        card.setPadding(dp(16), dp(tight ? 10 : 14), dp(16), dp(tight ? 10 : 14));
        card.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        LinearLayout left = column();
        TextView title = Views.text(this, "מזגן", 18, pal.text, true);
        shadow(title);
        title.setSingleLine(true);
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        left.addView(title, new LinearLayout.LayoutParams(-1, -2));
        if (d == null && acExpected()) {   // the device list has not come: keep the line's place
            TextView sub = Views.text(this, "מזגן ראשי", 13, pal.text, true);
            sub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            Skeleton.blink(sub, pal, "מזגן ראשי");
            left.addView(sub, new LinearLayout.LayoutParams(-2, -2));
        }
        if (d != null && !d.name.isEmpty()) {
            TextView sub = Views.text(this, d.name, 13, pal.text, true);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            sub.setAlpha(0.85f);
            left.addView(sub, new LinearLayout.LayoutParams(-1, -2));
        }

        // Set temperature: "24" with a small degree sign at the top (−/+ are in the bar below).
        LinearLayout temps = new LinearLayout(this);
        temps.setGravity(Gravity.CENTER_VERTICAL);
        temps.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView temp = Views.text(this, String.valueOf(acTemp), wide ? (tight ? 52 : 60) : 50, pal.text, true);
        temp.setIncludeFontPadding(false);
        temp.setTextDirection(View.TEXT_DIRECTION_LTR);
        shadow(temp);
        TextView deg = Views.text(this, "°", 26, pal.text, true);
        deg.setIncludeFontPadding(false);
        deg.setTextDirection(View.TEXT_DIRECTION_LTR);
        shadow(deg);
        temps.addView(temp);
        boolean acBlink = acLoading();
        if (acBlink) {
            Skeleton.blink(temp, pal, "24");
            deg.setVisibility(View.INVISIBLE);
        }
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.gravity = Gravity.TOP;
        temps.addView(deg, dlp);
        LinearLayout.LayoutParams tmlp = new LinearLayout.LayoutParams(-2, -2);
        tmlp.topMargin = dp(tight ? 2 : 6);
        left.addView(temps, tmlp);
        // The AC never reports back: say when the last command went out (nothing until one was sent since launch).
        String sentAt = acCmdAt > 0 && acError == null
                ? " · נשלח " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date(acCmdAt)) : "";
        TextView cap = Views.text(this, "טמפרטורה מוגדרת" + sentAt, 12, pal.sub, false);
        cap.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        cap.setSingleLine(true);
        cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams caplp = new LinearLayout.LayoutParams(-2, -2);
        if (acBlink) caplp.topMargin = dp(6);   // two blinking bars need a gap, text has its own leading
        left.addView(cap, caplp);
        if (acBlink) Skeleton.blink(cap, pal, "טמפרטורה מוגדרת");

        // The indoor unit, big, with vapour coming out of it: colour = kind of air, amount = fan speed.
        LinearLayout mid = column();
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        mid.setPadding(dp(wide ? 8 : 4), 0, dp(wide ? 8 : 4), 0);
        ImageView unit = Views.icon3d(this, "ac_unit", 10);
        int unitH = wide ? (tight ? 70 : 88) : 52;
        mid.addView(unit, new LinearLayout.LayoutParams(-1, dp(unitH)));
        AirflowView air = new AirflowView(this);
        air.set(acKnown && acPower && acError == null, acMode, acWind, pal.dark);
        air.setContentDescription(!acKnown ? "טוען…" : !acPower ? "המזגן כבוי"
                : "מצב " + Model.acModeName(acMode) + ", מהירות " + Model.acWindName(acWind));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(unitH * 3 * 0.85f), dp(wide ? (tight ? 52 : 64) : 44));
        alp.gravity = Gravity.CENTER_HORIZONTAL;
        alp.topMargin = -dp(wide ? 16 : 10);   // the vapour starts right at the unit's outlet
        mid.addView(air, alp);

        FrameLayout power = new FrameLayout(this);
        int pw = wide ? 52 : 46;
        if (acPower && !acBlink) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFC99A3C, 0xFF8A6420});
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(dp(2.5f), 0xFFF3C35A);
            power.setBackground(g);
        } else {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(pal.dark ? 0x22FFFFFF : 0x14000000);
            g.setStroke(dp(1.5f), pal.dark ? 0x66FFFFFF : 0x40000000);
            power.setBackground(g);
        }
        power.addView(Views.icon(this, "power", 24, acPower && !acBlink || pal.dark ? Color.WHITE : 0xFF2A2F38),
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        power.setContentDescription(acPower ? "כיבוי המזגן" : "הפעלת המזגן");
        power.setOnClickListener(v -> { if (!editMode) acChange(() -> acPower = !acPower, 0); });

        LinearLayout top = new LinearLayout(this);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        top.setBaselineAligned(false);
        top.addView(left, new LinearLayout.LayoutParams(wide ? dp(200) : -2, -2));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, -2, 1);
        midLp.gravity = Gravity.CENTER_VERTICAL;
        top.addView(mid, midLp);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(dp(pw), dp(pw));
        pwLp.gravity = Gravity.TOP;
        pwLp.topMargin = dp(4);
        if (editMode) pwLp.rightMargin = dp(EDIT_CLEAR_DP - 12);   // clear of the hide button in the corner
        top.addView(power, pwLp);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        View bar = acControlBar(tight);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(shortScreen() ? 4 : 8);
        if (editMode) blp.leftMargin = dp(EDIT_BTN_DP + EDIT_INSET_DP + 2) - card.getPaddingLeft();   // clear of the size button (bottom left)
        card.addView(bar, blp);
        if (acError != null) {
            TextView err = Views.text(this, acError, 12, 0xFFE5534B, false);
            err.setPadding(0, dp(6), 0, 0);
            card.addView(err);
        }
        float dim = acPower || !acKnown ? 1f : 0.55f;
        for (View v : new View[]{left, bar}) v.setAlpha(dim);
        if (acBlink) {
            Skeleton.pulse(bar);
            Skeleton.pulse(power);
        }

        return acWrap(card);
    }

    /** The air conditioner card in its frame: long press and, in edit mode, the hide / size chips. */
    private FrameLayout acWrap(View card) {
        FrameLayout wrap = editFrame(DashLayout.ID_AC);
        wrap.addView(card, new FrameLayout.LayoutParams(-1, -2));
        card.setOnLongClickListener(v -> {
            if (!editMode) enterEdit();
            return true;
        });
        if (editMode) {
            wrap.setForeground(Views.shape(0, pal.dark ? 0x99FFFFFF : 0x80000000, dp(2), dp(20)));
            if (!store.flowOn) addEditButtons(wrap, DashLayout.ID_AC, true);
        }
        return wrap;
    }

    /**
     * The air conditioner in a small cell: the unit with its vapour, the power button and an expand button that opens the
     * full card; a medium cell adds the temperature and its − / + buttons.
     */
    private View acCompactCard(int tier) {
        boolean medium = tier == DashLayout.TIER_MEDIUM;
        LinearLayout card = glassCard();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        // edit mode: the − / + buttons keep clear of the size button (bottom left), the power button of the hide button
        card.setPadding(dp(editMode ? EDIT_CLEAR_DP : 12), dp(8), dp(editMode ? EDIT_CLEAR_DP : 10), dp(8));
        boolean blink = acLoading();
        int fg = pal.dark ? Color.WHITE : 0xFF2A2F38;
        if (medium) {
            LinearLayout temps = column();
            temps.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER);
            line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            TextView temp = Views.text(this, String.valueOf(acTemp), 34, pal.text, true);
            temp.setIncludeFontPadding(false);
            temp.setTextDirection(View.TEXT_DIRECTION_LTR);
            shadow(temp);
            TextView deg = Views.text(this, "°", 18, pal.text, true);
            deg.setIncludeFontPadding(false);
            line.addView(temp);
            line.addView(deg, new LinearLayout.LayoutParams(-2, -2));
            if (blink) {
                Skeleton.blink(temp, pal, "24");
                deg.setVisibility(View.INVISIBLE);
            }
            temps.addView(line, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout btns = new LinearLayout(this);
            View minus = acRoundButton("−", fg), plus = acRoundButton("+", fg);
            minus.setContentDescription("הורדת טמפרטורה, עכשיו " + acTemp + " מעלות");
            minus.setOnClickListener(v -> acStepTemp(-1));
            plus.setContentDescription("העלאת טמפרטורה, עכשיו " + acTemp + " מעלות");
            plus.setOnClickListener(v -> acStepTemp(1));
            btns.addView(minus, new LinearLayout.LayoutParams(dp(38), dp(34)));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(38), dp(34));
            pl.setMarginStart(dp(6));
            btns.addView(plus, pl);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
            bl.topMargin = dp(4);
            temps.addView(btns, bl);
            temps.setAlpha(acPower || !acKnown ? 1f : 0.55f);
            card.addView(temps, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout mid = column();
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        mid.setPadding(dp(4), 0, dp(4), 0);
        mid.addView(Views.icon3d(this, "ac_unit", 10), new LinearLayout.LayoutParams(-1, dp(medium ? 44 : 50)));
        AirflowView air = new AirflowView(this);
        air.set(acKnown && acPower && acError == null, acMode, acWind, pal.dark);
        air.setContentDescription(!acKnown ? "טוען…" : !acPower ? "המזגן כבוי"
                : "מצב " + Model.acModeName(acMode) + ", מהירות " + Model.acWindName(acWind));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(110), dp(34));
        alp.gravity = Gravity.CENTER_HORIZONTAL;
        alp.topMargin = -dp(10);
        mid.addView(air, alp);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, -2, 1);
        card.addView(mid, midLp);

        FrameLayout power = acPowerButton(blink);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        card.addView(power, pwLp);
        if (blink) Skeleton.pulse(power);
        return card;
    }

    private View acRoundButton(String glyph, int fg) {
        TextView g = Views.text(this, glyph, 24, fg, false);
        g.setGravity(Gravity.CENTER);
        g.setIncludeFontPadding(false);
        g.setTextDirection(View.TEXT_DIRECTION_LTR);
        g.setBackground(Views.shape(pal.dark ? 0x22FFFFFF : 0x14000000, 0, 0, dp(17)));
        return g;
    }

    private FrameLayout acPowerButton(boolean blink) {
        FrameLayout power = new FrameLayout(this);
        if (acPower && !blink) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFC99A3C, 0xFF8A6420});
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(dp(2.5f), 0xFFF3C35A);
            power.setBackground(g);
        } else {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(pal.dark ? 0x22FFFFFF : 0x14000000);
            g.setStroke(dp(1.5f), pal.dark ? 0x66FFFFFF : 0x40000000);
            power.setBackground(g);
        }
        power.addView(Views.icon(this, "power", 24, acPower && !blink || pal.dark ? Color.WHITE : 0xFF2A2F38),
                new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        power.setContentDescription(acPower ? "כיבוי המזגן" : "הפעלת המזגן");
        power.setOnClickListener(v -> { if (!editMode) acChange(() -> acPower = !acPower, 0); });
        return power;
    }

    /** The expand button of a compact device card: opens the full card as a popup above the dashboard. */
    private View expandButton(String id) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Views.shape(pal.dark ? 0x22FFFFFF : 0x14000000, pal.dark ? 0x55FFFFFF : 0x33000000, dp(1), dp(17)));
        b.addView(Views.icon(this, "expand", 18, pal.dark ? Color.WHITE : 0xFF2A2F38), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        b.setContentDescription("הרחבה, פתיחת הכרטיס המלא");
        b.setTag("expand:" + id);
        b.setOnClickListener(v -> { if (!editMode) openPopup(id, flowCells.get(id)); });
        b.setElevation(dp(2));
        return b;
    }

    private Device sensorDevice(String widgetId) {
        for (Device d : devices) if (d.isClimate() && UiStore.sensorWidget(d.id).equals(widgetId)) return d;
        return null;
    }

    /** Temperature / humidity / battery of one sensor. Offline sensors keep showing their last values. */
    private View sensorWidget(Device d) {
        LinearLayout c = glassCard();
        String room = d.room == null || NO_ROOM.equals(d.room) ? "" : d.room + " · ";
        TextView title = Views.text(this, room + d.name, 15, pal.text, true);
        shadow(title);
        c.addView(title);
        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.setPadding(0, dp(8), 0, dp(8));
        now.addView(Views.icon3d(this, "sensor", 56));
        TextView temp = Views.text(this, String.format(java.util.Locale.US, "%.1f°", d.temperature()), 42, pal.text, false);
        temp.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        temp.setIncludeFontPadding(false);
        temp.setPadding(dp(12), 0, 0, 0);
        shadow(temp);
        now.addView(temp, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(now);
        boolean scalesPending = !detailsLoaded;   // the decimal scale of the readings is looked up after the device list
        if (scalesPending) Skeleton.blink(temp, pal, "00.0°");
        LinearLayout facts = new LinearLayout(this);
        int n = 0;
        if (d.humidity() >= 0) {
            facts.addView(fact("לחות", d.humidity() + "%", pal.text), new LinearLayout.LayoutParams(0, -2, 1));
            n++;
        }
        if (d.battery() >= 0 || d.batteryLow) {
            if (n > 0) facts.addView(new View(this), new LinearLayout.LayoutParams(dp(8), 1));
            String b = d.battery() >= 0 ? d.battery() + "%" : "חלשה";
            facts.addView(fact(d.isBatteryLow() ? "סוללה חלשה" : "סוללה", b, d.isBatteryLow() ? 0xFFE5534B : pal.text),
                    new LinearLayout.LayoutParams(0, -2, 1));
            n++;
        }
        if (n > 0 && !sensorNoFacts) c.addView(facts);
        if (scalesPending) {   // the values may still use the wrong decimal scale: blink them, keep the labels
            for (int i = 0; i < facts.getChildCount(); i++) {
                View f = facts.getChildAt(i);
                if (f instanceof ViewGroup && ((ViewGroup) f).getChildCount() == 2) {
                    TextView val = (TextView) ((ViewGroup) f).getChildAt(1);
                    Skeleton.blink(val, pal, val.getText().toString());
                }
            }
        }
        if (!d.online) {
            TextView off = Views.text(this, "החיישן לא מחובר כרגע, מוצגת המדידה האחרונה", 12, pal.sub, false);
            off.setPadding(0, dp(6), 0, 0);
            c.addView(off);
        }
        return c;
    }

    private LinearLayout glassCard() {
        LinearLayout c = column();
        c.setBackground(Glass.card(pal, dp(20), density()));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        return c;
    }

    private View clockWidget() {
        return clockWidget(0, 0);
    }

    /** @param cellW cell of the custom layout in dp (0 = the automatic layout): the time grows with the cell */
    private View clockWidget(float cellW, float cellH) {
        LinearLayout c = glassCard();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(16), dp(shortScreen() ? 6 : 14), dp(16), dp(shortScreen() ? 6 : 14));
        RollClock time = new RollClock(this);
        float timeSp = shortScreen() ? 40 : 58;
        boolean showDate = true;
        if (cellW > 0 && cellH > 0) {
            // "19:02" is about 2.8 em wide and 1.2 em tall; in edit mode it stays between the two corner buttons
            float availW = cellW - 2 * (editMode ? EDIT_CLEAR_DP : 16), availH = cellH - 2 * 10;
            float scale = getResources().getConfiguration().fontScale;
            showDate = availH >= 64;
            float byH = (availH - (showDate ? 24 : 0)) / 1.2f, byW = availW / 2.8f;
            timeSp = Math.max(20, Math.min(110, Math.min(byH, byW))) / Math.max(1f, scale);
            c.setPadding(dp(8), dp(8), dp(8), dp(8));
        }
        time.setTextSp(timeSp);
        time.setColor(pal.text);
        time.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        if (pal.dark) time.setShadow(dp(2), dp(1), pal.shadow);
        time.autoRun();
        c.addView(time, new LinearLayout.LayoutParams(-1, -2));
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM");
        date.setFormat12Hour("EEEE, d MMMM");
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        date.setTextColor(pal.sub);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, dp(shortScreen() ? 0 : 4), 0, 0);
        date.setSingleLine(true);
        date.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(date);
        c.addView(date, new LinearLayout.LayoutParams(-1, -2));
        if (!showDate) date.setVisibility(View.GONE);
        if (cellW > 0 && editMode) date.setPadding(dp(EDIT_CLEAR_DP - 8), 0, dp(EDIT_CLEAR_DP - 8), 0);
        return c;
    }

    /**
     * @param fill the card fills the wide column's leftover height. Spare height then goes to the content
     *             (bigger current icon and temperature, taller forecast chips) instead of blank gaps.
     */
    private View weatherWidget(boolean fill) {
        return weatherWidget(fill, -1);
    }

    /** @param tier -1 or large: everything; medium: no humidity / air quality; small: the temperature only (custom layout) */
    private float wxCellW, wxCellH;

    private View weatherWidget(boolean fill, int tier) {
        final boolean custom = tier >= 0;
        final float cellW = custom ? wxCellW : 1000;
        // the automatic layout's edit mode on the short tablet: the header bar takes height, so the facts row goes
        final boolean showFacts = custom ? tier == DashLayout.TIER_LARGE : !(editMode && shortScreen());
        final boolean showStrip = !custom || tier >= DashLayout.TIER_MEDIUM;
        final boolean showTitle = !custom || tier >= DashLayout.TIER_MEDIUM || DashLayout.weatherTitleFits(cellW);
        LinearLayout c = glassCard();
        if (store.city.isEmpty() || store.lat == 0 && store.lon == 0) {
            TextView hint = Views.text(this, "הגדירו עיר בהגדרות כדי לראות מזג אוויר", 15, pal.sub, false);
            c.addView(hint);
            c.setOnClickListener(v -> { if (!editMode) openSettings(); });
            return c;
        }
        if (weather == null) {
            if (weatherError != null) {
                c.addView(Views.text(this, "מזג האוויר לא זמין כרגע", 15, pal.sub, false));
            } else {
                c.setBackground(null);   // the placeholder draws its own card
                c.setPadding(0, 0, 0, 0);
                c.addView(new Skeleton(this, pal, Skeleton.WEATHER), fill ? new LinearLayout.LayoutParams(-1, 0, 1) : new LinearLayout.LayoutParams(-1, dp(150)));
            }
            return c;
        }
        Weather.Report w = weather;
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Glass.card(pal, dp(20), density()));
        frame.setClipToOutline(true);
        c.setBackground(null);
        if (Weather.isRain(w.code)) frame.addView(new RainView(this, 11, 1f), new FrameLayout.LayoutParams(-1, -1));
        // Matches the frame's height: in the wide column the card takes the space left above "quick actions"
        // and the spacers below share it out, so the forecast chips keep their own (equal) height.
        frame.addView(c, new FrameLayout.LayoutParams(-1, -1));

        // How much of the spare height to spend on the content: 0 = the compact sizes, 1 = full size.
        // Measured from the last layout (see below); about 150dp of spare grows everything fully, the rest stays as gaps.
        int spare = custom ? 0 : fill && wxBaseH > 0 ? wxBuiltSpare : 0;
        boolean sh = shortScreen();
        // The compact sizes on a short screen are smaller, so full growth needs more spare height (about 185dp).
        float g = Math.max(0f, Math.min(1f, spare / (float) dp(sh ? 185 : 150)));
        if (custom && tier != DashLayout.TIER_SMALL && wxCellH > 0) {
            // A cell of the custom layout: grow the content with the cell's height, so no empty band is left in the middle.
            // Content heights in dp at the compact (g = 0) and full (g = 1) sizes, measured from the layout.
            float h0 = sh ? 150 : 180, h1 = 235;
            if (tier == DashLayout.TIER_LARGE) { h0 += sh ? 62 : 70; h1 += 85; }
            if (editMode) { h0 += 8; h1 += 8; }
            g = Math.max(0f, Math.min(1f, (wxCellH - h0) / (h1 - h0)));
        }

        // One header row: the title (and the condition under it) on the right, the icon and the temperature on the
        // left, level with the city name. That frees the height the "school menu" button needs under the clock.
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tcol = column();
        TextView title = Views.text(this, store.place.isEmpty() ? "מזג אוויר" : "מזג אוויר · " + store.place, 15, pal.text, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(title);
        tcol.addView(title, new LinearLayout.LayoutParams(-1, -2));
        String label = Weather.label(w.code);
        if (!label.isEmpty()) {
            TextView cond = Views.text(this, label, lerp(sh ? 13 : 14, 16, g), pal.sub, false);
            cond.setSingleLine(true);
            cond.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cond.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            shadow(cond);
            tcol.addView(cond, new LinearLayout.LayoutParams(-1, -2));
        }
        // the expand button (edit mode: the hide button) sits in the top right corner
        if (showTitle && (custom && tier != DashLayout.TIER_LARGE || editMode)) tcol.setPadding(dp(8), 0, dp(editMode ? EDIT_CLEAR_DP - 16 : 30), 0);
        if (showTitle) head.addView(tcol, new LinearLayout.LayoutParams(0, -2, 1));
        else head.setGravity(Gravity.CENTER);
        TextView temp = Views.text(this, Math.round(w.temp) + "°", lerp(sh ? 26 : 32, 40, g), pal.text, false);
        temp.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        temp.setIncludeFontPadding(false);
        shadow(temp);
        ImageView big = Views.icon3d(this, Weather.icon3d(w.code, Weather.isDayNow(w, System.currentTimeMillis(), java.util.TimeZone.getDefault())), lerp(sh ? 34 : 44, 56, g));
        head.addView(temp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(lerp(sh ? 34 : 44, 56, g)), dp(lerp(sh ? 34 : 44, 56, g)));
        blp.setMarginStart(dp(8));
        head.addView(big, blp);
        if (custom && tier == DashLayout.TIER_SMALL) c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));   // centre the short content
        c.addView(head);
        View gap1 = new View(this);
        c.addView(gap1, new LinearLayout.LayoutParams(1, 0, 1));

        LinearLayout facts = new LinearLayout(this);
        if (showFacts) facts.addView(fact("לחות", w.humidity >= 0 ? w.humidity + "%" : "—", pal.text, g, true), new LinearLayout.LayoutParams(0, -2, 1));
        View sp = new View(this);
        if (showFacts) facts.addView(sp, new LinearLayout.LayoutParams(dp(8), 1));
        if (showFacts) facts.addView(fact("איכות אוויר", Weather.aqiLabel(w.aqi), Weather.aqiColor(w.aqi), g, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (showFacts) c.addView(facts);
        View gap2 = new View(this);
        c.addView(gap2, new LinearLayout.LayoutParams(1, 0, 1));

        if (w.days.length > 0 && showStrip) {
            LinearLayout strip = new LinearLayout(this);
            strip.setBaselineAligned(false);
            strip.setPadding(0, dp(sh ? 4 : 8), 0, 0);
            // edit mode: the last day keeps clear of the size button in the bottom left corner (RTL: end = left)
            if (editMode) strip.setPadding(dp(EDIT_CLEAR_DP - 16), dp(sh ? 4 : 8), 0, 0);
            int nDays = custom ? Math.min(w.days.length, DashLayout.weatherDays(cellW)) : w.days.length;
            for (int i = 0; i < nDays; i++) {
                Weather.Day d = w.days[i];
                LinearLayout col = column();
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                int cpad = lerp(sh ? 2 : 6, 12, g);
                col.setPadding(dp(4), dp(cpad), dp(4), dp(cpad));
                FrameLayout chipFrame = new FrameLayout(this);
                chipFrame.setBackground(Glass.chip(pal, dp(14), density()));
                chipFrame.setClipToOutline(true);
                if (Weather.isRain(d.code)) chipFrame.addView(new RainView(this, 7, 0.55f), new FrameLayout.LayoutParams(-1, -1));
                chipFrame.addView(col, new FrameLayout.LayoutParams(-1, -2));
                TextView dl = centered(Views.text(this, i == 0 ? "היום" : dayLetter(d.date), lerp(sh ? 12 : 13, 15, g), pal.text, true));
                if (custom) {
                    // a narrow chip: "היום" shrinks to its width instead of being cut
                    float chipW = (cellW - 32 - (editMode ? EDIT_CLEAR_DP - 16 : 0) - 5 * (nDays - 1)) / nDays - 8;
                    float dsp = lerp(sh ? 12 : 13, 15, g);
                    android.graphics.Paint dp0 = new android.graphics.Paint(dl.getPaint());
                    for (; dsp > 10; dsp -= 0.5f) {
                        dp0.setTextSize(dsp * getResources().getDisplayMetrics().scaledDensity);
                        if (dp0.measureText("היום") <= dp(chipW)) break;
                    }
                    dl.setTextSize(TypedValue.COMPLEX_UNIT_SP, dsp);
                    dl.setSingleLine(true);
                }
                shadow(dl);
                col.addView(dl);
                int icSize = lerp(sh ? 22 : 30, 46, g);
                ImageView ic = Views.icon3d(this, Weather.icon3d(d.code), icSize);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(icSize), dp(icSize));
                ilp.topMargin = dp(lerp(sh ? 2 : 3, 6, g));
                ilp.bottomMargin = dp(lerp(sh ? 2 : 3, 6, g));
                col.addView(ic, ilp);
                col.addView(centered(Views.text(this, Math.round(d.max) + "°", lerp(sh ? 14 : 15, 18, g), pal.text, true)));
                col.addView(centered(Views.text(this, Math.round(d.min) + "°", lerp(sh ? 11 : 12, 14, g), pal.sub, false)));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1);
                if (i > 0) clp.setMarginStart(dp(5));
                strip.addView(chipFrame, clp);
            }
            c.addView(strip);
        }
        // Tap: the card slides (right to left) to the next 24 hours and back (left to right).
        final View hb = w.hours.length > 0 && !editMode ? hourlyBody(w, frame) : null;
        if (hb != null) {
            // Both stay in the card (the hidden one invisible): its height is the taller of the two and never jumps.
            frame.addView(hb, new FrameLayout.LayoutParams(-1, -1));
            (weatherHourly ? c : hb).setVisibility(View.INVISIBLE);
            frame.setOnClickListener(v -> toggleWeather(frame, c, hb));
        }
        if (fill && !custom) {
            // After layout: the two gaps show what is spare. Built at the compact sizes (g == 0) they give the card's
            // natural height; from then on the spare is the card's height minus that. Rebuild only when it really
            // changed, so the second layout settles and nothing loops.
            final boolean compact = g == 0f;
            frame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int h = b - t;
                if (h <= 0) return;
                if (compact) {
                    int base = h - gap1.getHeight() - gap2.getHeight();
                    if (wxBaseH < 0 || Math.abs(base - wxBaseH) > dp(4)) wxBaseH = base;
                }
                int want = Math.max(0, h - wxBaseH);
                if (want < dp(6)) want = 0;
                int built = compact ? 0 : wxBuiltSpare;
                wxBuiltSpare = want;
                if (Math.abs(want - built) > dp(6)) ui.post(this::render);
            });
        }
        return frame;
    }

    private void toggleWeather(FrameLayout frame, View daily, View hourly) {
        if (wxSlide != null) wxSlide.finish();
        boolean toHourly = daily.getVisibility() == View.VISIBLE;
        View from = toHourly ? daily : hourly, to = toHourly ? hourly : daily;
        weatherHourly = toHourly;
        if (toHourly) wxScrollX = 0;   // always opens at "now"
        PageSlide s = PageSlide.begin(frame, from, toHourly ? 1 : -1, true);
        from.setVisibility(View.INVISIBLE);
        to.setVisibility(View.VISIBLE);
        if (s == null) return;
        wxSlide = s;
        s.start(to, () -> { if (wxSlide == s) wxSlide = null; });
    }

    /** The next 24 hours: a title and a row of hour chips that scrolls sideways. A tap anywhere goes back to the days. */
    private View hourlyBody(Weather.Report w, FrameLayout frame) {
        LinearLayout c = glassCard();
        c.setBackground(null);
        boolean sh = shortScreen();
        TextView title = Views.text(this, store.place.isEmpty() ? "24 השעות הקרובות" : "24 השעות הקרובות · " + store.place, 15, pal.text, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(title);
        c.addView(title, new LinearLayout.LayoutParams(-1, -2));
        c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setOnScrollChangeListener((v, x, y, ox, oy) -> wxScrollX = x);
        if (wxScrollX > 0) hsv.post(() -> hsv.scrollTo(wxScrollX, 0));
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        for (int i = 0; i < w.hours.length; i++) {
            Weather.Hour h = w.hours[i];
            LinearLayout col = column();
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(4), dp(sh ? 4 : 10), dp(4), dp(sh ? 4 : 10));
            col.setBackground(Glass.chip(pal, dp(14), density()));
            TextView tl = centered(Views.text(this, i == 0 ? "עכשיו" : h.time.substring(11, 16), sh ? 12 : 14, pal.text, true));
            shadow(tl);
            col.addView(tl);
            int ic = sh ? 28 : 38;
            ImageView img = Views.icon3d(this, Weather.icon3d(h), ic);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ic), dp(ic));
            ilp.topMargin = dp(sh ? 2 : 6);
            ilp.bottomMargin = dp(sh ? 2 : 6);
            col.addView(img, ilp);
            col.addView(centered(Views.text(this, Math.round(h.temp) + "°", sh ? 16 : 19, pal.text, true)));
            TextView rain = centered(Views.text(this, h.rain >= 0 ? h.rain + "%" : " ", sh ? 11 : 13, 0xFF5AA9FF, false));
            col.addView(rain);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(sh ? 54 : 64), -2);
            if (i > 0) clp.setMarginStart(dp(6));
            row.addView(col, clp);
        }
        // The scroll view takes the touch, so the tap and the long press are on the row it holds.
        row.setOnClickListener(v -> frame.performClick());
        row.setOnLongClickListener(v -> frame.performLongClick());
        hsv.addView(row, new FrameLayout.LayoutParams(-2, -2));
        c.addView(hsv, new LinearLayout.LayoutParams(-1, -2));
        c.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        return c;
    }

    private static int lerp(int a, int b, float t) {
        return Math.round(a + (b - a) * t);
    }

    /** Full-width, centred text: stops digit-only strings drifting to one edge of a chip in an RTL layout. */
    private static TextView centered(TextView t) {
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        t.setSingleLine(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    private View fact(String label, String value, int valueColor) {
        return fact(label, value, valueColor, 0f, false);
    }

    /** @param g 0..1: how much bigger to draw it (the weather card in a tall column). */
    private View fact(String label, String value, int valueColor, float g, boolean compact) {
        LinearLayout f = column();
        boolean sh = compact && shortScreen();   // only the weather card is compacted, not the sensor cards
        f.setPadding(dp(12), dp(lerp(sh ? 4 : 6, 10, g)), dp(12), dp(lerp(sh ? 4 : 6, 10, g)));
        f.setBackground(Glass.chip(pal, dp(14), density()));
        TextView lb = Views.text(this, label, lerp(12, 14, g), pal.sub, false);
        lb.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        f.addView(lb, new LinearLayout.LayoutParams(-1, -2));
        TextView v = Views.text(this, value, lerp(sh ? 15 : 17, 20, g), valueColor, true);
        v.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        shadow(v);
        f.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return f;
    }

    /** "Quick actions": how many are on, and the red "turn everything off" pill. */
    private View exitCard() {
        return exitCard(false);
    }

    /** @param compact only the title and the night / saver buttons (a card one row high in the custom layout) */
    private View exitCard(boolean compact) {
        return exitCard(compact, 0, 0);
    }

    /** The quick actions in a cell of the custom layout (dp): the rows that fit, stretched to fill the card. */
    private View exitCard(float cellW, float cellH) {
        return exitCard(false, cellW, cellH);
    }

    private View exitCard(boolean compact, float cellW, float cellH) {
        LinearLayout c = glassCard();
        if (shortScreen()) c.setPadding(dp(16), dp(8), dp(16), dp(8));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Views.text(this, "פעולות מהירות", 15, pal.text, true);
        shadow(t);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chip = Views.text(this, "", 12, pal.text, false);
        onChip = chip;
        updateOnChip();
        chip.setPadding(dp(10), dp(2), dp(10), dp(2));
        chip.setBackground(Views.shape(0, pal.dark ? 0x73FFFFFF : 0x40000000, dp(1.5f), dp(12)));
        if (waitingForDevices()) Skeleton.blink(chip, pal, "הכול כבוי");   // the count of lights on is not known yet
        head.addView(chip);
        c.addView(head);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);

        LinearLayout row = new LinearLayout(this);
        int h = dp(shortScreen() ? 44 : 52);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, h);
        rowLp.topMargin = dp(shortScreen() ? 6 : 10);

        View night = quickPill("moon", "מצב לילה", 0xFFFFE6A0, Glass.nightPill(pal, dp(26), density()),
                "מצב לילה, משאיר את שולחן המטבח דולק, מכבה את השאר ומכבה את המסך");
        night.setOnClickListener(v -> { if (!editMode) nightMode(); });
        row.addView(night, new LinearLayout.LayoutParams(0, -1, 1));

        View saverBtn = quickPill("photo", "שומר מסך", Color.WHITE, Glass.accentPill(pal, dp(26), density()),
                "שומר מסך, מציג עכשיו את התמונות מ-Google Photos");
        saverBtn.setOnClickListener(v -> {
            if (editMode) return;
            if (PhotoFrame.count(this) == 0) showToast("אין עדיין תמונות לשומר המסך. מוסיפים אלבום בהגדרות");
            else showSaver();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -1, 1);
        slp.setMarginStart(dp(10));
        row.addView(saverBtn, slp);
        c.addView(row, rowLp);
        if (compact) return c;
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(shortScreen() ? 34 : 42));
        plp.topMargin = dp(shortScreen() ? 6 : 8);
        LinearLayout pills = new LinearLayout(this);
        pills.addView(appsPill(), new LinearLayout.LayoutParams(0, -1, 1));
        c.addView(pills, plp);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, dp(shortScreen() ? 34 : 42));
        hlp.topMargin = dp(shortScreen() ? 6 : 8);
        LinearLayout holiday = new LinearLayout(this);   // the school menu and calendar buttons
        LinearLayout.LayoutParams sp1 = new LinearLayout.LayoutParams(0, -1, 1), cp1 = new LinearLayout.LayoutParams(0, -1, 1);
        cp1.setMarginStart(dp(8));
        holiday.addView(schoolPill(), sp1);
        holiday.addView(calendarPill(), cp1);
        if (editMode && cellW == 0) hlp.leftMargin = dp(EDIT_BTN_DP + EDIT_INSET_DP + 2) - c.getPaddingLeft();   // clear of the size button (bottom left)
        c.addView(holiday, hlp);
        if (cellW > 0 && cellH > 0) fitQuick(c, head, chip, row, pills, holiday, cellW, cellH);
        return c;
    }

    /**
     * Fits the quick-actions card to its cell (dp): the main buttons always, then the apps button, the title
     * and the holiday row while they fit; the rows that stay share the height, so the card has no empty band. In edit
     * mode the bottom keeps room for the size button.
     */
    private void fitQuick(LinearLayout c, View head, View chip, LinearLayout row, View pills, View holiday, float w, float h) {
        int padH = 14, padTop = 10, padBottom = editMode ? EDIT_CLEAR_DP : 10, gap = 8;
        c.setPadding(dp(padH), dp(padTop), dp(padH), dp(padBottom));
        float avail = h - padTop - padBottom;
        final float mainMin = 36, headH = 22, pillMin = 30;
        float left = avail - mainMin;
        boolean showPills = left >= gap + pillMin;   // the apps button first: it is the way to settings
        if (showPills) left -= gap + pillMin;
        boolean showHead = left >= gap + headH;
        if (showHead) left -= gap + headH;
        boolean showHoliday = left >= gap + pillMin;
        if (showHoliday) left -= gap + pillMin;
        head.setVisibility(showHead ? View.VISIBLE : View.GONE);
        chip.setVisibility(w >= 230 ? View.VISIBLE : View.GONE);
        pills.setVisibility(showPills ? View.VISIBLE : View.GONE);
        holiday.setVisibility(showHoliday ? View.VISIBLE : View.GONE);
        // what is left grows the rows (the main buttons most), up to a comfortable height
        float mainH = Math.min(64, mainMin + left * 0.6f);
        int nSmall = (showPills ? 1 : 0) + (showHoliday ? 1 : 0);
        float smallH = nSmall == 0 ? 0 : Math.min(44, pillMin + (left - (mainH - mainMin)) / nSmall);
        LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) row.getLayoutParams();
        rl.height = dp(mainH);
        rl.topMargin = showHead ? dp(gap) : 0;
        if (showPills) { LinearLayout.LayoutParams pl = (LinearLayout.LayoutParams) pills.getLayoutParams(); pl.height = dp(smallH); pl.topMargin = dp(gap); }
        if (showHoliday) { LinearLayout.LayoutParams hl = (LinearLayout.LayoutParams) holiday.getLayoutParams(); hl.height = dp(smallH); hl.topMargin = dp(gap); }
        // labels of the main buttons: the largest size that fits beside the icon, else the icon alone
        float pillW = (w - 2 * padH - 10) / 2f;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof LinearLayout)) continue;
            LinearLayout p = (LinearLayout) row.getChildAt(i);
            if (p.getChildCount() < 2 || !(p.getChildAt(1) instanceof TextView)) continue;
            TextView label = (TextView) p.getChildAt(1);
            label.setSingleLine(true);
            float sp = 17;
            android.graphics.Paint pt = new android.graphics.Paint(label.getPaint());
            for (; sp >= 12; sp -= 0.5f) {
                pt.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
                if (pt.measureText(label.getText().toString()) <= dp(pillW - 22 - 8 - 16)) break;
            }
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(12, sp));
            label.setVisibility(sp >= 12 ? View.VISIBLE : View.GONE);
        }
        // the narrow school / calendar pills keep a short label
        if (showHoliday && holiday instanceof LinearLayout && (w - 2 * padH - 8) / 2f < 150) {
            View sp0 = ((LinearLayout) holiday).getChildAt(0);
            if (sp0 instanceof LinearLayout && ((LinearLayout) sp0).getChildAt(1) instanceof TextView) ((TextView) ((LinearLayout) sp0).getChildAt(1)).setText("תפריט");
        }
        c.setGravity(Gravity.CENTER_VERTICAL);
    }

    /** A quick-action pill: icon and label centred together. */
    private View quickPill(String icon, String text, int iconTint, android.graphics.drawable.Drawable bg, String desc) {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(bg);
        pill.setContentDescription(desc);
        pill.addView(Views.icon(this, icon, 22, iconTint));
        TextView label = Views.text(this, text, 17, Color.WHITE, true);
        label.setShadowLayer(dp(2), 0, dp(1), 0x66000000);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(8));
        pill.addView(label, lp);
        return pill;
    }

    private static String dayLetter(String date) {
        try {
            Calendar cal = Calendar.getInstance();
            cal.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(date));
            return DAY_LETTERS[cal.get(Calendar.DAY_OF_WEEK) - 1];
        } catch (Exception e) {
            return "";
        }
    }

    private void ensureWeather(boolean force) {
        if (store.city.isEmpty() || weatherLoading) return;
        boolean stale = weather == null || weather.hours.length == 0 || System.currentTimeMillis() - weather.fetchedAt > WEATHER_MS;
        if (!force && !stale) return;
        weatherLoading = true;
        bg.execute(() -> {
            try {
                double lat = store.lat, lon = store.lon;
                Weather.Place found = null;
                if (lat == 0 && lon == 0) {
                    found = Weather.geocode(store.city);
                    if (found == null) throw new Exception("העיר לא נמצאה");
                    lat = found.lat;
                    lon = found.lon;
                }
                final Weather.Place geo = found;
                Weather.Report r = Weather.fetch(lat, lon, store.weatherProvider);
                ui.post(() -> {
                    if (geo != null) {
                        store.lat = geo.lat;
                        store.lon = geo.lon;
                        store.place = geo.name;
                    }
                    weatherLoading = false;
                    weather = r;
                    wxBaseH = -1; // new data can change the card's natural height: measure again
                    weatherError = null;
                    try { store.weatherJson = Weather.toJson(r); } catch (Exception ignored) { }
                    store.weatherAt = r.fetchedAt;
                    store.save();
                    render();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    weatherLoading = false;
                    weatherError = String.valueOf(e.getMessage());
                    if (weather == null) render(); // keeps showing cached data when we have it
                });
            }
        });
    }

    // ---------------- refresh ----------------

    /** Devices whose Smart Life switch names were already fetched since this launch. */
    private final Set<String> gangSynced = java.util.Collections.synchronizedSet(new HashSet<>());

    private void refresh() {
        vac.poll();
        if (loading || client == null) return;
        loading = true;
        bg.execute(() -> {
            try {
                List<Device> fresh = client.listDevices();
                // Incremental loading: on a cold start (nothing shown yet) put the tiles on screen now, and let
                // the slower per-device lookups below (switch names, sensor scales, AC) fill in afterwards.
                if (!fresh.isEmpty()) {
                    for (Device d : fresh) {   // cached rooms: the real ones arrive below
                        String room = rooms.byDevice.get(d.id);
                        d.room = room == null ? NO_ROOM : room;
                    }
                    ui.post(() -> {
                        if (!devices.isEmpty() || editMode || !onMain) return;
                        devices = fresh;
                        devicesAnswered = true;
                        setStatus("טוען פרטים...", false);
                        render();
                    });
                }
                if (!roomsFresh) {
                    Set<String> uids = new HashSet<>();
                    for (Device d : fresh) uids.add(d.uid);
                    try {
                        TuyaClient.Rooms r = client.loadRooms(uids);
                        if (!r.byDevice.isEmpty()) {
                            rooms = r;
                            saveRoomCache();
                        }
                        roomsFresh = true;
                    } catch (Exception ignored) {
                        // Rooms are a nice-to-have.
                    }
                }
                for (Device d : fresh) {
                    String room = rooms.byDevice.get(d.id);
                    d.room = room == null ? NO_ROOM : room;
                }
                // Per-gang names the user gave in Smart Life; best effort, only for multi-gang devices.
                // Fetched once per app launch (so renames in Smart Life arrive on the next open); a name
                // typed in the app (override) still wins in nameOf(). Collected locally and applied on
                // the UI thread: the store is not thread-safe.
                final Map<String, Map<String, String>> fetched = new java.util.HashMap<>();
                for (Device d : fresh) {
                    if (d.switches.size() < 2 || gangSynced.contains(d.id)) continue;
                    try {
                        Map<String, String> names = new java.util.HashMap<>();
                        for (Map.Entry<String, String> e : client.gangNames(d.id).entrySet()) {
                            names.put(d.id + "/" + e.getKey(), e.getValue());
                        }
                        fetched.put(d.id, names);
                        gangSynced.add(d.id);
                    } catch (TuyaClient.ApiException e) {
                        gangSynced.add(d.id); // endpoint not available for this device: retry on next launch
                    } catch (Exception ignored) {
                        // network hiccup: try again on the next refresh
                    }
                }
                // Sensor decimal scales: once per launch per sensor, best effort (defaults otherwise).
                for (Device d : fresh) {
                    if (!d.isClimate()) continue;
                    int[] sc = sensorScales.get(d.id);
                    if (sc == null) {
                        try {
                            Map<String, Integer> m = client.statusScales(d.id);
                            sc = new int[]{
                                    m.containsKey(d.tempCode) ? m.get(d.tempCode) : d.tempScale,
                                    d.humidityCode != null && m.containsKey(d.humidityCode) ? m.get(d.humidityCode) : d.humidityScale,
                                    d.batteryCode != null && m.containsKey(d.batteryCode) ? m.get(d.batteryCode) : d.batteryScale,
                                    m.containsKey(d.tempCode) ? 1 : 0};
                        } catch (TuyaClient.ApiException e) {
                            sc = new int[]{d.tempScale, d.humidityScale, d.batteryScale, 0}; // not available: do not retry this launch
                        } catch (Exception e) {
                            continue; // network hiccup: try again on the next refresh
                        }
                        sensorScales.put(d.id, sc);
                    }
                    d.tempScale = sc[0];
                    d.humidityScale = sc[1];
                    d.batteryScale = sc[2];
                    d.tempScaleKnown = sc[3] == 1;
                }
                final String[] acIds = new String[2];
                final int[] acSt = acPoll(fresh, acIds);
                final boolean saveNames = !fetched.isEmpty();
                ui.post(() -> {
                    loading = false;
                    devicesAnswered = true;
                    detailsLoaded = true;
                    devices = fresh;
                    if (acIds[0] != null && (!acIds[0].equals(store.acHub) || !acIds[1].equals(store.acRemote))) {
                        store.acHub = acIds[0];
                        store.acRemote = acIds[1];
                        store.save();
                    }
                    if (acSt != null && System.currentTimeMillis() - acCmdAt > AC_SETTLE_MS) {
                        acPower = acSt[0] == 1;
                        acMode = acSt[1];
                        acTemp = Model.acClampTemp(acSt[2]);
                        acWind = acSt[3];
                        acKnown = true;
                        acError = null;
                    }
                    long now = System.currentTimeMillis();
                    for (Model.Tile t : Model.split(fresh)) {
                        Long at = cmdAt.get(t.id());
                        if (at != null && now - at < CMD_SETTLE_MS) t.sw.on = cmdTarget.get(t.id());
                    }
                    for (Map.Entry<String, Map<String, String>> f : fetched.entrySet()) {
                        // Replace this device's names so renames and cleared names both apply.
                        store.gangNames.keySet().removeIf(k -> k.startsWith(f.getKey() + "/"));
                        store.gangNames.putAll(f.getValue());
                    }
                    if (!fresh.isEmpty()) {
                        // Never wipe the saved order because of an empty answer.
                        List<String> merged = Model.mergeOrder(store.tileOrder, Model.knownIds(fresh, store.tileOrder));
                        if (!merged.equals(store.tileOrder) || saveNames) {
                            store.tileOrder.clear();
                            store.tileOrder.addAll(merged);
                            store.save();
                        }
                        setStatus("עודכן ב-" + new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date()), false);
                    } else {
                        if (saveNames) store.save();
                        setStatus("לא נמצאו מכשירים. ודאו שחשבון Smart Life מקושר לפרויקט ב-Tuya "
                                + "(Devices ← Link App Account) ושאזור הנתונים בהגדרות נכון.", true);
                    }
                    if (!editMode) render();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loading = false;
                    boolean changed = !devicesAnswered || !detailsLoaded;
                    devicesAnswered = true;
                    detailsLoaded = true;
                    if (changed && !editMode) render();   // the placeholders must not blink forever
                    setStatus(describe(e), true);
                });
            }
        });
    }

    private void setStatus(String msg, boolean error) {
        if (status == null) return;
        status.setText(msg);
        status.setTextColor(error ? pal.error : pal.sub);
    }

    // ---------------- settings ----------------

    /** Settings menu: a grid of categories, each opening its own page. */
    private static final String[][] SETTINGS_MENU = {
            {"look", "מראה", "moon"}, {"lock", "קוד מנהל ונעילה", "lock"}, {"integrations", "אינטגרציות וחיבורים", "plug"},
            {"backup", "גיבויים", "backup"},
            {"weather", "מזג אוויר", "w_cloud"}, {"saver", "שומר מסך", "photo"}, {"quiet", "שעות כיבוי מסך", "clock"},
            {"shabbat", "שבת וחג", "sun"},
            {"custom", "אייקונים ושמות", "bulb"}, {"devices", "ניהול מכשירים", "home"}, {"update", "עדכון גרסה", "power"},
            {"alerts", "צבע אדום", "alert"}, {"logs", "יומן תקלות", "list"}};

    private String settingsPage;   // null: the menu

    /** Pages under "אינטגרציות וחיבורים": they open from it and go back to it. */
    private static String settingsParent(String key) {
        return "tuya".equals(key) || "xiaomi".equals(key) || "google".equals(key) ? "integrations" : null;
    }

    private void settingsBack() {
        String parent = settingsParent(settingsPage);
        if (parent != null) showSettingsPage(parent, null);
        else showSettings(null);
    }

    private static String settingsTitle(String key) {
        if ("tuya".equals(key)) return "חיבור ל-Tuya";
        if ("xiaomi".equals(key)) return "חיבור ל-Xiaomi Home";
        if ("google".equals(key)) return "חיבור ל-Google";
        for (String[] m : SETTINGS_MENU) if (m[0].equals(key)) return m[1];
        return "הגדרות";
    }

    private void showSettings(Palette bgFrom) {
        final int fromDepth = pageDepth();
        hideSaver(false);
        inManage = false;
        onMain = false;
        editMode = false;
        settingsPage = null;
        content = null;
        status = null;
        ui.removeCallbacks(tick);
        stopWiggle();
        root = newRoot(bgFrom == null ? pal : bgFrom);

        ScrollView scroll = new ScrollView(this);
        LinearLayout c = column();
        c.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(c);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (client != null) {
            ImageView back = Views.icon(this, "back", 24, pal.text);
            back.setPadding(dp(12), dp(12), dp(12), dp(12));
            back.setContentDescription("חזרה");
            back.setScaleX(-1f); // arrow points to the start side in RTL
            back.setOnClickListener(v -> {
                showMain(false);
                refresh();
                ensureWeather(false);
            });
            top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        TextView title = Views.text(this, "הגדרות", 22, pal.text, true);
        title.setPadding(dp(8), 0, 0, 0);
        top.addView(title);
        c.addView(top);

        final int cols = wide() ? 4 : 3;   // 13 categories: four rows on the tablet, so all show without scrolling
        LinearLayout row = null;
        for (int i = 0; i < SETTINGS_MENU.length; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                c.addView(row, topLp(-1, -2, dp(12)));
            }
            final String[] m = SETTINGS_MENU[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(8), dp(10), dp(8), dp(10));
            tile.setBackground(Glass.card(pal, dp(22), density()));
            ImageView ic = Views.icon(this, m[2], 30, pal.text);
            tile.addView(ic);
            TextView nm = Views.text(this, m[1], 15, pal.text, true);
            nm.setGravity(Gravity.CENTER);
            nm.setPadding(0, dp(8), 0, 0);
            tile.addView(nm);
            tile.setContentDescription(m[1]);
            tile.setOnClickListener(v -> {
                if ("devices".equals(m[0])) showDevices(); else showSettingsPage(m[0], null);
            });
            tile.setMinimumHeight(dp(104));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % cols != 0) lp.setMarginStart(dp(12));
            row.addView(tile, lp);
        }
        for (int i = SETTINGS_MENU.length; i % cols != 0; i++) {   // keep the last row's tiles the same width
            LinearLayout.LayoutParams pad = new LinearLayout.LayoutParams(0, 1, 1);
            pad.setMarginStart(dp(12));
            row.addView(new View(this), pad);
        }
        setPage(fromDepth);
        applyImmersive();
    }

    /** One settings category, with a back arrow to the menu. */
    private void showSettingsPage(String key, Palette bgFrom) {
        final int fromDepth = pageDepth();
        hideSaver(false);
        inManage = false;
        onMain = false;
        settingsPage = key;
        editMode = false;
        content = null;
        status = null;
        ui.removeCallbacks(tick);
        stopWiggle();
        root = newRoot(bgFrom == null ? pal : bgFrom);

        ScrollView scroll = new ScrollView(this);
        LinearLayout c = column();
        c.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(c);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = Views.icon(this, "back", 24, pal.text);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("חזרה");
        back.setScaleX(-1f); // arrow points to the start side in RTL
        back.setOnClickListener(v -> settingsBack());
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = Views.text(this, settingsTitle(key), 22, pal.text, true);
        title.setPadding(dp(8), 0, 0, 0);
        top.addView(title);
        c.addView(top);

        if ("look".equals(key)) {
            // --- appearance ---
            LinearLayout look = section("מראה");
            LinearLayout seg = new LinearLayout(this);
            seg.addView(segment("כהה", store.theme.equals("dark"), () -> setTheme("dark")),
                    new LinearLayout.LayoutParams(0, dp(48), 1));
            seg.addView(segment("בהיר", store.theme.equals("light"), () -> setTheme("light")),
                    new LinearLayout.LayoutParams(0, dp(48), 1));
            look.addView(seg);
            c.addView(look, cardLp());

        }
        if ("lock".equals(key)) {
            // --- admin code / kiosk lock ---
            LinearLayout lock = section("קוד מנהל ונעילה");
            LinearLayout lockBody = column();
            lock.addView(lockBody);
            fillPinSection(lockBody);
            c.addView(lock, cardLp());

        }
        if ("tuya".equals(key)) {
            // --- Tuya ---
            LinearLayout tuya = section("חיבור ל-Tuya");
            TextView help = Views.text(this, "את הפרטים לוקחים מהפרויקט ב-iot.tuya.com ← Cloud ← Overview "
                    + "(Authorization Key). ההוראות המלאות ב-README של התיקייה smart-home.", 13, pal.sub, false);
            help.setPadding(0, 0, 0, dp(10));
            tuya.addView(help);
            tuya.addView(Views.text(this, "Access ID / Client ID", 13, pal.text, true));
            EditText id = input(prefs.getString("access_id", ""), false);
            tuya.addView(id);
            tuya.addView(Views.text(this, "Access Secret / Client Secret", 13, pal.text, true));
            // The saved secret is never shown again; leave the field empty to keep it.
            final boolean haveSecret = !SecretStore.load(prefs).isEmpty();
            EditText secret = input("", true);
            secret.setHint(haveSecret ? "שמור ומוצפן. השאירו ריק כדי לא לשנות" : "");
            tuya.addView(withRevealToggle(secret));
            tuya.addView(Views.text(this, "אזור הנתונים (Data Center)", 13, pal.text, true));
            Spinner region = new Spinner(this);
            String[] labels = new String[REGIONS.length];
            for (int i = 0; i < REGIONS.length; i++) labels[i] = REGIONS[i][0];
            region.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, labels) {
                @Override
                public View getView(int position, View convert, ViewGroup parent) {
                    View v = super.getView(position, convert, parent);
                    if (v instanceof TextView) ((TextView) v).setTextColor(pal.text);
                    return v;
                }
            });
            region.setSelection(regionIndex());
            tuya.addView(region, new LinearLayout.LayoutParams(-1, dp(52)));
            TextView result = Views.text(this, "", 13, pal.error, false);
            result.setPadding(0, dp(10), 0, 0);
            if (!haveSecret && !prefs.getString("access_id", "").isEmpty()) {
                result.setText("הסוד השמור לא זמין יותר (למשל אחרי שחזור או איפוס). יש להזין אותו שוב.");
            }
            Button save = primary("שמירה ובדיקת חיבור");
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(50));
            slp.topMargin = dp(14);
            tuya.addView(save, slp);
            tuya.addView(result);
            c.addView(tuya, cardLp());

            save.setOnClickListener(v -> {
                String idV = id.getText().toString().trim(), secretV = secret.getText().toString().trim();
                int r = region.getSelectedItemPosition();
                final boolean keepSecret = secretV.isEmpty() && haveSecret;
                if (keepSecret) secretV = SecretStore.load(prefs);
                if (idV.isEmpty() || secretV.isEmpty()) {
                    result.setTextColor(pal.error);
                    result.setText(haveSecret ? "צריך למלא Access ID." : "צריך למלא את שני השדות.");
                    return;
                }
                final String secretFinal = secretV;
                save.setEnabled(false);
                result.setTextColor(pal.sub);
                result.setText("בודק…");
                TuyaClient test = new TuyaClient(REGIONS[r][1], idV, secretFinal);
                bg.execute(() -> {
                    try {
                        test.token();
                        ui.post(() -> {
                            try {
                                SecretStore.save(prefs, secretFinal);
                            } catch (Exception e) {
                                // Never fall back to storing the secret in plaintext.
                                save.setEnabled(true);
                                result.setTextColor(pal.error);
                                result.setText("לא הצלחתי להצפין את הסוד במכשיר הזה, ולכן לא שמרתי אותו: " + e);
                                return;
                            }
                            prefs.edit().putString("access_id", idV).putInt("region", r).apply();
                            client = test;
                            roomsFresh = false;
                            showMain(false);
                            refresh();
                            ensureWeather(false);
                        });
                    } catch (Exception e) {
                        ui.post(() -> {
                            save.setEnabled(true);
                            result.setTextColor(pal.error);
                            result.setText(describe(e));
                        });
                    }
                });
            });

        }
        if ("xiaomi".equals(key)) addXiaomiPage(c);
        if ("integrations".equals(key)) addIntegrationsPage(c);
        if ("weather".equals(key)) {
            // --- weather ---
            LinearLayout wx = section("מזג אוויר");
            wx.addView(Views.text(this, "עיר", 13, pal.text, true));
            EditText city = input(store.city, false);
            city.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
            wx.addView(city);
            TextView wres = Views.text(this, store.place.isEmpty() ? "" : "נמצא: " + store.place, 13, pal.sub, false);
            Button wsave = primary("חיפוש ושמירה");
            wx.addView(wsave, new LinearLayout.LayoutParams(-1, dp(50)));
            wres.setPadding(0, dp(10), 0, 0);
            wx.addView(wres);
            addWeatherSource(wx);
            c.addView(wx, cardLp());
            wsave.setOnClickListener(v -> {
                String name = city.getText().toString().trim();
                if (name.isEmpty()) {
                    store.city = "";
                    store.lat = store.lon = 0;
                    store.place = "";
                    weather = null;
                    store.weatherJson = "";
                    store.save();
                    wres.setTextColor(pal.sub);
                    wres.setText("העיר נמחקה. הווידג'ט יציג הנחיה.");
                    return;
                }
                wsave.setEnabled(false);
                wres.setTextColor(pal.sub);
                wres.setText("מחפש…");
                bg.execute(() -> {
                    try {
                        Weather.Place p = Weather.geocode(name);
                        ui.post(() -> {
                            wsave.setEnabled(true);
                            if (p == null) {
                                wres.setTextColor(pal.error);
                                wres.setText("לא מצאתי עיר בשם הזה.");
                                return;
                            }
                            store.city = name;
                            store.lat = p.lat;
                            store.lon = p.lon;
                            store.place = p.name;
                            weather = null;
                            store.weatherJson = "";
                            store.save();
                            wres.setTextColor(pal.sub);
                            wres.setText("נשמר: " + p.name);
                        });
                    } catch (Exception e) {
                        ui.post(() -> {
                            wsave.setEnabled(true);
                            wres.setTextColor(pal.error);
                            wres.setText(describe(e));
                        });
                    }
                });
            });

        }
        if ("google".equals(key)) {
            LinearLayout g = section("חיבור ל-Google");
            LinearLayout gBody = column();
            g.addView(gBody);
            fillGoogleSection(gBody);
            c.addView(g, cardLp());

        }
        if ("backup".equals(key)) {
            LinearLayout bk = section("גיבוי יומי ל-Google Drive");
            bkCloudBox = column();
            bk.addView(bkCloudBox);
            LinearLayout bf = section("גיבוי לקובץ");
            bkFileBox = column();
            bf.addView(bkFileBox);
            if (getResources().getConfiguration().screenWidthDp >= 700) {   // tablet: side by side, so nothing scrolls
                LinearLayout both = new LinearLayout(this);
                both.addView(bk, new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1);
                flp.setMarginStart(dp(12));
                both.addView(bf, flp);
                c.addView(both, cardLp());
            } else {
                c.addView(bk, cardLp());
                c.addView(bf, cardLp());
            }
            
            fillBackupPage();
            
        }
        if ("saver".equals(key)) {
            // --- screen saver ---
            LinearLayout ss = section("שומר מסך (Google Photos)");
            LinearLayout ssBody = column();
            ss.addView(ssBody);
            fillSaverSection(ssBody);
            c.addView(ss, cardLp());

        }
        if ("alerts".equals(key)) {
            // --- red-alert banner ---
            LinearLayout al = section("באנר צבע אדום");
            LinearLayout alBody = column();
            al.addView(alBody);
            fillAlertSection(alBody);
            c.addView(al, cardLp());

        }
        if ("shabbat".equals(key)) {
            // --- Shabbat times and news ---
            LinearLayout hl = section("מצב חג");
            holidayBox = column();
            hl.addView(holidayBox);
            fillHolidaySection();
            c.addView(hl, cardLp());
            LinearLayout st = section("זמני שבת");
            LinearLayout stBody = column();
            st.addView(stBody);
            fillShabbatTimesSection(stBody);
            c.addView(st, cardLp());
            LinearLayout nw = section("מבזקי חדשות בשבת ובחג");
            LinearLayout nwBody = column();
            nw.addView(nwBody);
            fillNewsSection(nwBody);
            c.addView(nw, cardLp());

        }
        if ("quiet".equals(key)) {
            // --- quiet hours ---
            LinearLayout qh = section("שעות כיבוי מסך");
            LinearLayout qhBody = column();
            qh.addView(qhBody);
            fillQuietSection(qhBody);
            c.addView(qh, cardLp());

        }
        if ("custom".equals(key)) {
            // --- customisation ---
            LinearLayout cust = section("אייקונים ושמות");
            cust.addView(Views.text(this, "לחיצה ארוכה על אריח או ווידג'ט במסך הראשי פותחת מצב עריכה: "
                    + "שינוי סדר, שם ואייקון. ההתאמות נשמרות גם אחרי עדכון של האפליקציה.", 13, pal.sub, false));
            Button reset = primary("איפוס אייקונים ושמות");
            paintButton(reset, false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, dp(48));
            rlp.topMargin = dp(12);
            cust.addView(reset, rlp);
            reset.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("לאפס את כל האייקונים והשמות שהגדרתם? הסדר יישמר.")
                    .setPositiveButton("איפוס", (d, w) -> {
                        store.overrides.clear();
                        store.save();
                    })
                    .setNegativeButton("ביטול", null)
                    .show());
            c.addView(cust, cardLp());

        }
        if ("logs".equals(key)) buildLogsPage(c);
        if ("update".equals(key)) {
            // --- app update ---
            LinearLayout upd = section("עדכון גרסה");
            upd.addView(Views.text(this, "הגרסה המותקנת: " + installedVersion(), 14, pal.text, false));
            TextView uhelp = Views.text(this, "כשהאפליקציה פתוחה היא בודקת בעצמה כל דקה אם יש בנייה חדשה, "
                    + "ומתקינה אותה. הכפתור בודק ומעדכן מיד. בזמן ההתקנה האפליקציה נסגרת ונפתחת מחדש. "
                    + "כל ההגדרות, האייקונים והשמות נשמרים.",
                    13, pal.sub, false);
            uhelp.setPadding(0, dp(6), 0, 0);
            upd.addView(uhelp);
            Button download = primary("בדיקה ועדכון");
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(50));
            dlp.topMargin = dp(12);
            upd.addView(download, dlp);
            TextView ures = Views.text(this, "", 13, pal.sub, false);
            ures.setPadding(0, dp(10), 0, 0);
            upd.addView(ures);
            download.setOnClickListener(v -> {
                // A first update can show the system's install dialog, which pinning blocks: behind the code.
                if (!pinSet() || deviceOwner()) startUpdate(download, ures);
                else leaveLock(() -> startUpdate(download, ures));
            });
            if (!canRelaunch()) {
                // One-time permission, so the app can reopen itself once an update is installed.
                TextView rhelp = Views.text(this, "כדי שהאפליקציה תיפתח מחדש לבד אחרי עדכון, צריך לאשר פעם אחת "
                        + "\"הצגה מעל אפליקציות אחרות\": לוחצים על הכפתור, מפעילים, וחוזרים.", 13, pal.sub, false);
                rhelp.setPadding(0, dp(12), 0, 0);
                upd.addView(rhelp);
                Button relaunch = primary("אישור פתיחה מחדש אחרי עדכון");
                LinearLayout.LayoutParams relp = new LinearLayout.LayoutParams(-1, dp(50));
                relp.topMargin = dp(10);
                upd.addView(relaunch, relp);
                relaunch.setOnClickListener(v -> openOverlayPermission());
            }
            c.addView(upd, cardLp());

        }
        // The page title already names the card, so its own heading goes.
        // (The backup page has two cards, both keep their headings.)
        if (!"backup".equals(key) && c.getChildCount() > 1 && c.getChildAt(1) instanceof LinearLayout) ((LinearLayout) c.getChildAt(1)).removeViewAt(0);
        setPage(fromDepth);
        applyImmersive();
    }

    private void quietChanged(LinearLayout box) {
        store.save();
        applyWakeFlags();
        applyQuiet();
        try {
            QuietWakeReceiver.schedule(this);
        } catch (RuntimeException ignored) {
        }
        fillQuietSection(box);
    }

    private void pickQuietTime(boolean from, LinearLayout box) {
        int cur = from ? store.quietFrom : store.quietTo;
        new android.app.TimePickerDialog(this, (v, h, m) -> {
            if (from) store.quietFrom = h * 60 + m;
            else store.quietTo = h * 60 + m;
            quietChanged(box);
        }, cur / 60, cur % 60, true).show();
    }

    /** Settings > quiet hours: a daily window in which the app lets the tablet's screen sleep, with a wake-up at its end. */
    private void fillQuietSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "בטווח השעות שנבחר המסך כבוי ושומר המסך לא מופיע: בתחילת הטווח המסך נכבה (מיד, עם אישור כיבוי מסך מיידי, "
                + "אחרת לפי זמן הכיבוי של המערכת). בסוף הטווח המסך נדלק מעצמו והדשבורד חוזר.", 13, pal.sub, false));
        box.addView(toggleRow("שעות כיבוי מסך", store.quietOn, on -> {
            store.quietOn = on;
            quietChanged(box);
        }), topLp(-1, dp(64), dp(10)));
        if (!store.quietOn) return;

        LinearLayout times = new LinearLayout(this);
        Button from = secondary("כיבוי ב-" + QuietHours.fmt(store.quietFrom));
        from.setOnClickListener(v -> pickQuietTime(true, box));
        Button to = secondary("הדלקה ב-" + QuietHours.fmt(store.quietTo));
        to.setOnClickListener(v -> pickQuietTime(false, box));
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(48), 1);
        l1.setMarginEnd(dp(8));
        times.addView(from, l1);
        times.addView(to, new LinearLayout.LayoutParams(0, dp(48), 1));
        box.addView(times, topLp(-1, -2, dp(10)));

        if (store.quietFrom == store.quietTo) {
            box.addView(Views.text(this, "שעת הכיבוי וההדלקה זהות, לכן אין טווח.", 13, pal.error, false), topLp(-2, -2, dp(8)));
            return;
        }
        TextView state = Views.text(this, (inQuietHours() ? "עכשיו בתוך הטווח. " : "")
                + "ההדלקה הבאה: " + new java.text.SimpleDateFormat("EEEE HH:mm", new java.util.Locale("he"))
                .format(new java.util.Date(QuietHours.next(store.quietTo, System.currentTimeMillis()))), 14, pal.text, false);
        state.setPadding(0, dp(10), 0, 0);
        box.addView(state);

        // The usual reasons for a screen that never sleeps on a wall tablet.
        StringBuilder warn = new StringBuilder();
        try {
            int stay = android.provider.Settings.Global.getInt(getContentResolver(), android.provider.Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0);
            if (stay != 0) warn.append("במכשיר מופעלת האפשרות \"השאר מסך דלוק בטעינה\" (אפשרויות מפתח), והמסך לא ייכבה כל עוד הוא בטעינה. ");
            int timeout = android.provider.Settings.System.getInt(getContentResolver(), android.provider.Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
            if (timeout < 0 || timeout > 30 * 60_000) warn.append("זמן כיבוי המסך של המערכת ארוך מדי (הגדרות, תצוגה, זמן קצוב למסך). ");
        } catch (RuntimeException ignored) {
        }
        try {
            // Android's own screensaver ("daydream") on charge replaces sleep: the screen never goes dark.
            android.content.ContentResolver cr = getContentResolver();
            if (Settings.Secure.getInt(cr, "screensaver_enabled", 0) != 0
                    && (Settings.Secure.getInt(cr, "screensaver_activate_on_sleep", 0) != 0
                    || Settings.Secure.getInt(cr, "screensaver_activate_on_dock", 0) != 0))
                warn.append("שומר המסך של המערכת מופעל (הגדרות, תצוגה, שומר מסך), ובטעינה הוא מוצג במקום שהמסך ייכבה. ");
        } catch (RuntimeException ignored) {
        }
        if (!QuietWakeReceiver.exactAllowed(this)) warn.append("אין הרשאה להתראות מדויקות (הגדרות, אפליקציות, גישה מיוחדת, התראות ותזכורות), ההדלקה עלולה להתעכב כמה דקות. ");
        // Bringing the dashboard back from the background is a background start: Android 10+ allows it only with this.
        if (!canRelaunch()) warn.append("חסרה ההרשאה \"הצגה מעל אפליקציות אחרות\", ובלעדיה הדשבורד לא יכול לחזור ולהדליק את המסך. ");
        if (warn.length() > 0) {
            TextView w = Views.text(this, warn.toString().trim(), 13, pal.error, false);
            w.setPadding(0, dp(8), 0, 0);
            box.addView(w);
        }
        if (!canForceLock()) {
            TextView fh = Views.text(this, "בלי אישור \"כיבוי מסך מיידי\" המסך נכבה רק אחרי זמן הכיבוי של המערכת מהנגיעה האחרונה. "
                    + "האישור הוא הרשאת מנהל מכשיר (כדי להסיר את האפליקציה צריך קודם לבטל אותה).", 13, pal.sub, false);
            fh.setPadding(0, dp(8), 0, 0);
            box.addView(fh);
            Button fl = primary("אישור כיבוי מסך מיידי");
            fl.setOnClickListener(v -> askForceLock());
            box.addView(fl, topLp(-1, dp(48), dp(10)));
        }
        if (!canRelaunch()) {
            Button ov = primary("אישור הצגה מעל אפליקציות אחרות");
            ov.setOnClickListener(v -> openOverlayPermission());
            box.addView(ov, topLp(-1, dp(48), dp(10)));
        }
        // What the system actually holds, so a failure can be told apart: no alarm, or an alarm that did not light the screen.
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("EEEE d.M HH:mm", new java.util.Locale("he"));
        StringBuilder diag = new StringBuilder();
        long last = prefs.getLong(QuietWakeReceiver.PREF_LAST, 0);
        diag.append("האלארם הופעל לאחרונה: ").append(last > 0 ? df.format(new java.util.Date(last)) : "עוד לא");
        long lastTest = prefs.getLong(QuietWakeReceiver.PREF_LAST_TEST, 0);
        if (lastTest > 0) diag.append("\nבדיקה אחרונה הופעלה: ").append(df.format(new java.util.Date(lastTest)));
        long wakeUi = prefs.getLong(QuietWakeReceiver.PREF_WAKE_UI, 0);
        if (wakeUi > 0) diag.append("\nהדשבורד קיבל את ההדלקה: ").append(df.format(new java.util.Date(wakeUi)));
        String startErr = prefs.getString(QuietWakeReceiver.PREF_START_ERR, "");
        if (!startErr.isEmpty()) diag.append("\nפתיחת הדשבורד נחסמה: ").append(startErr);
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            android.app.AlarmManager.AlarmClockInfo ac = am == null ? null : am.getNextAlarmClock();
            if (ac != null && ac.getShowIntent() != null && getPackageName().equals(ac.getShowIntent().getCreatorPackage()))
                diag.append("\nאלארם רשום במערכת ל: ").append(df.format(new java.util.Date(ac.getTriggerTime())));
        } catch (RuntimeException ignored) {
        }
        TextView dv = Views.text(this, diag.toString(), 13, pal.sub, false);
        dv.setPadding(0, dp(8), 0, 0);
        box.addView(dv);
        Button test = secondary("בדיקת התעוררות");
        test.setOnClickListener(v -> {
            long at = QuietWakeReceiver.scheduleTest(this);
            android.widget.Toast.makeText(this, "כבו את המסך (כפתור ההפעלה). הטאבלט יידלק בעוד כשתי דקות, בשעה "
                    + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date(at)),
                    android.widget.Toast.LENGTH_LONG).show();
        });
        box.addView(test, topLp(-1, dp(48), dp(12)));
    }

    /** Photo size to download (px): the screen's long side in both directions, so either orientation fills. */
    private int photoSide() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return Math.min(2048, Math.max(dm.widthPixels, dm.heightPixels));
    }

    /** While the dashboard is open: the next batch of album photos once the current one has all been shown. */
    private void maybeSyncAlbum() {
        if (onMain && PhotoFrame.albumSyncDue(this, prefs)) PhotoFrame.syncAlbum(getApplicationContext(), prefs, photoSide(), false, store.saverLandscape);
        if (onMain) DriveBackup.maybeRun(getApplicationContext(), prefs);
    }

    private Button secondary(String label) {
        Button b = primary(label);
        paintButton(b, false);
        return b;
    }

    /** A row of exclusive choices; {@code pick} gets the index of the one pressed. */
    private LinearLayout segRow(String[] labels, int selected, java.util.function.IntConsumer pick) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = segment(labels[i], i == selected, () -> pick.accept(idx));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1);
            lp.setMarginEnd(i + 1 < labels.length ? dp(6) : 0);
            row.addView(b, lp);
        }
        return row;
    }

    private static int indexOf(int[] values, int v, int def) {
        for (int i = 0; i < values.length; i++) if (values[i] == v) return i;
        return def;
    }

    private TextView note(String text, int topDp) {
        TextView t = Views.text(this, text, 13, pal.sub, false);
        t.setPadding(0, dp(topDp), 0, 0);
        return t;
    }

    private static String hhmm(long ms) {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        c.setTimeInMillis(ms + 30_000);
        return String.format(Locale.US, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }

    /** "הבא: כניסה HH:mm (שישי) · צאת HH:mm (שבת)" for the next window of Shabbat / yom tov, to check the city. */
    private static String nextWindowText(long now) {
        for (int d = 0; d < 10; d++) {
            java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
            c.setTimeInMillis(now + d * 86_400_000L);
            c.set(java.util.Calendar.HOUR_OF_DAY, 12);
            c.set(java.util.Calendar.MINUTE, 0);
            long[] w = Shabbat.restWindow(c.getTimeInMillis());
            if (w != null && w[1] > now) {
                return "הבא: כניסה \u2066" + hhmm(w[0]) + "\u2069 · צאת \u2066" + hhmm(w[1]) + "\u2069";
            }
        }
        return "";
    }

    /** Settings > Shabbat and holidays: the city for candle lighting and nightfall (default Tel Aviv). */
    private void fillShabbatTimesSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "כניסת שבת, צאת שבת וחג ושעות מבזקי החדשות מחושבות לפי העיר שנבחרה. ברירת המחדל תל אביב.", 13, pal.sub, false));
        Shabbat.City[] cs = Shabbat.CITIES;
        for (int r = 0; r < cs.length; r += 4) {
            int n = Math.min(4, cs.length - r), base = r;
            String[] labels = new String[4];
            for (int i = 0; i < 4; i++) labels[i] = base + i < cs.length ? cs[base + i].name : "";
            LinearLayout row = segRow(labels, -1, i -> { });
            for (int i = 0; i < 4; i++) {
                Button b = (Button) row.getChildAt(i);
                if (base + i >= cs.length) {
                    b.setVisibility(View.INVISIBLE);
                    continue;
                }
                final Shabbat.City city = cs[base + i];
                boolean sel = city.id.equals(store.shabbatCity);
                paintButton(b, sel);
                b.setOnClickListener(v -> {
                    store.shabbatCity = city.id;
                    store.save();
                    fillShabbatTimesSection(box);
                });
            }
            box.addView(row, topLp(-1, -2, dp(8)));
        }
        Shabbat.City cur = Shabbat.city(store.shabbatCity);
        box.addView(note("הדלקת נרות לפני השקיעה: מנהג " + cur.name + " הוא " + cur.candleMin + " דקות.", 12));
        int[] mins = {0, 18, 20, 30, 40};
        box.addView(segRow(new String[]{"לפי העיר", "18", "20", "30", "40"}, indexOf(mins, store.candleMin, 0), i -> {
            store.candleMin = mins[i];
            store.save();
            fillShabbatTimesSection(box);
        }), topLp(-1, -2, dp(8)));
        String next = nextWindowText(System.currentTimeMillis());
        if (!next.isEmpty()) {
            TextView t = Views.text(this, next, 15, pal.text, true);
            t.setPadding(0, dp(12), 0, 0);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
            box.addView(t);
        }
    }

    /** Settings > Shabbat and holidays: headlines on the screen saver, only on Shabbat and yom tov. */
    private void fillNewsSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "כותרות מתחלפות בתחתית שומר המסך, רק מהדלקת הנרות ועד צאת השבת או החג (חול המועד לא נכלל). "
                + "הן מופיעות רק כששומר המסך מוצג, לא מדליקות את המסך בשעות כיבוי, ולא יורדות מהרשת מחוץ לשבת ולחג.", 13, pal.sub, false));
        box.addView(toggleRow("מבזקי חדשות", store.newsOn, on -> {
            store.newsOn = on;
            store.save();
            fillNewsSection(box);
        }), topLp(-1, dp(64), dp(10)));
        if (!store.newsOn) return;

        box.addView(note("מקור", 12));
        boolean custom = NewsFeed.SRC_CUSTOM.equals(store.newsSource);
        box.addView(segRow(new String[]{"ynet מבזקים", "כתובת אחרת"}, custom ? 1 : 0, i -> {
            store.newsSource = i == 1 ? NewsFeed.SRC_CUSTOM : NewsFeed.SRC_YNET;
            store.save();
            fillNewsSection(box);
        }), topLp(-1, -2, dp(6)));
        EditText url = null;
        if (custom) {
            url = input(store.newsUrl, false);
            url.setHint("https://...");
            url.setTextDirection(View.TEXT_DIRECTION_LTR);
            LinearLayout.LayoutParams ulp = (LinearLayout.LayoutParams) url.getLayoutParams();
            ulp.topMargin = dp(8);
            url.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
                @Override public void afterTextChanged(android.text.Editable e) {
                    store.newsUrl = e.toString().trim();
                    store.save();
                }
            });
            box.addView(url);
            box.addView(note("כתובת של RSS שמתחילה ב-https://", 0));
        }

        int[] polls = {2, 5, 10, 15}, rot = {5, 8, 12, 20}, ages = {30, 60, 90, 180, 360};
        box.addView(note("רענון מהרשת (דקות)", 12));
        box.addView(segRow(new String[]{"2", "5", "10", "15"}, indexOf(polls, store.newsPollMin, 1), i -> {
            store.newsPollMin = polls[i];
            store.save();
            fillNewsSection(box);
        }), topLp(-1, -2, dp(6)));
        box.addView(note("החלפת כותרת (שניות)", 12));
        box.addView(segRow(new String[]{"5", "8", "12", "20"}, indexOf(rot, store.newsRotateSec, 1), i -> {
            store.newsRotateSec = rot[i];
            store.save();
            fillNewsSection(box);
        }), topLp(-1, -2, dp(6)));
        box.addView(note("כותרת ישנה יותר מ... (דקות) לא מוצגת", 12));
        box.addView(segRow(new String[]{"30", "60", "90", "180", "360"}, indexOf(ages, store.newsMaxAgeMin, 2), i -> {
            store.newsMaxAgeMin = ages[i];
            store.save();
            fillNewsSection(box);
        }), topLp(-1, -2, dp(6)));

        TextView res = Views.text(this, "", 13, pal.sub, false);
        res.setPadding(0, dp(10), 0, 0);
        Button test = secondary("בדיקת מקור");
        test.setOnClickListener(v -> {
            test.setEnabled(false);
            res.setTextColor(pal.sub);
            res.setText("בודק…");
            bg.execute(() -> {
                String msg = NewsTicker.test(store);
                ui.post(() -> {
                    test.setEnabled(true);
                    res.setText(msg);
                });
            });
        });
        box.addView(test, topLp(-1, dp(48), dp(12)));
        box.addView(res);
    }

    private static LinearLayout.LayoutParams topLp(int w, int h, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = top;
        return lp;
    }

    /** Settings > red alert: on/off, pre-alert, position, the connection status and test buttons. */
    private void fillAlertSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "פס התרעות בסגנון חדשות, עם רשימת היישובים שפיקוד העורף מתריע עליהם בכל הארץ. "
                + "מוצג מעל כל מסך, ללא צליל. הבדיקה רצה רק כשהאפליקציה פתוחה והמסך דלוק. "
                + "זה משלים ולא מחליף את אפליקציית פיקוד העורף והצופרים.", 13, pal.sub, false));
        box.addView(toggleRow("באנר התרעות", store.alertOn, on -> {
            store.alertOn = on;
            store.save();
            renderAlert();
        }), topLp(-1, dp(64), dp(10)));
        box.addView(toggleRow("התרעה מקדימה", store.alertPre, on -> {
            store.alertPre = on;
            store.save();
            renderAlert();
        }), topLp(-1, dp(64), dp(8)));
        TextView pos = Views.text(this, "מיקום הפס", 14, pal.text, true);
        pos.setPadding(0, dp(12), 0, 0);
        box.addView(pos);
        LinearLayout seg = new LinearLayout(this);
        seg.addView(segment("למעלה", store.alertTop, () -> {
            store.alertTop = true;
            store.save();
            renderAlert();
            fillAlertSection(box);
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        seg.addView(segment("למטה", !store.alertTop, () -> {
            store.alertTop = false;
            store.save();
            renderAlert();
            fillAlertSection(box);
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        box.addView(seg, topLp(-1, -2, dp(8)));

        final TextView conn = Views.text(this, "", 14, pal.sub, false);
        conn.setPadding(0, dp(14), 0, 0);
        box.addView(conn);
        final Runnable[] upd = new Runnable[1];
        upd[0] = () -> {
            if (!conn.isAttachedToWindow()) return;
            conn.setText(alertStatus());
            conn.setTextColor(!store.alertOn || alerts.connected(android.os.SystemClock.elapsedRealtime()) ? pal.sub : pal.error);
            ui.postDelayed(upd[0], 1000);
        };
        conn.setText(alertStatus());
        conn.setTextColor(!store.alertOn || alerts.connected(android.os.SystemClock.elapsedRealtime()) ? pal.sub : pal.error);
        conn.post(upd[0]);

        TextView test = Views.text(this, "בדיקה (נתוני דמה, נגיעה בפס מסתירה אותו)", 14, pal.text, true);
        test.setPadding(0, dp(14), 0, 0);
        box.addView(test);
        LinearLayout sim = new LinearLayout(this);
        String[] names = {"מקדימה", "צבע אדום", "שחרור", "ניקוי"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button bt = secondary(names[i]);
            bt.setOnClickListener(v -> {
                long now = android.os.SystemClock.elapsedRealtime();
                if (idx == 3) alerts.clear();
                else {
                    RedAlert.Kind k = idx == 0 ? RedAlert.Kind.PRE : idx == 1 ? RedAlert.Kind.ALERT : RedAlert.Kind.RELEASE;
                    alerts.setShowPre(store.alertPre);
                    alerts.feed(now, new RedAlert.Msg(k, "", RedAlert.sampleAreas()));
                }
                renderAlert();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (i > 0) lp.setMarginStart(dp(8));
            sim.addView(bt, lp);
        }
        box.addView(sim, topLp(-1, -2, dp(8)));
    }

    private String alertStatus() {
        if (!store.alertOn) return "הבאנר כבוי: לא מתקבלות התרעות.";
        long now = android.os.SystemClock.elapsedRealtime();
        if (alerts.lastOk() < 0) return "עדיין לא התקבל עדכון משירות ההתרעות. אם זה נמשך, בדקו חיבור לאינטרנט "
                + "(השירות חסום מחוץ לישראל).";
        long ago = (now - alerts.lastOk()) / 1000;
        if (alerts.connected(now)) return "מחובר לשירות ההתרעות. עדכון אחרון לפני " + ago + " שניות.";
        return "אין חיבור לשירות ההתרעות. עדכון אחרון לפני " + (ago < 120 ? ago + " שניות" : (ago / 60) + " דקות")
                + ". עד שהחיבור חוזר לא יוצגו התרעות.";
    }

    /**
     * Settings > screen saver: on/off, the shared album (main source), and picking by hand with a Google sign-in
     * (the fallback, hidden while an album is set). Rebuilt in place whenever a Google job ends, so the page
     * keeps its scroll position.
     */
    private void fillSaverSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "אחרי " + (IDLE_MS / 60_000) + " דקות בלי נגיעה במסך מוצגות התמונות מ-Google Photos, "
                + "עם השעה ואחוז הסוללה. נגיעה במסך חוזרת לדשבורד.", 13, pal.sub, false));
        box.addView(toggleRow("שומר מסך", store.saverOn, on -> {
            store.saverOn = on;
            store.save();
            fillSaverSection(box);
        }), topLp(-1, dp(64), dp(10)));
        box.addView(toggleRow("תאריך התמונה בפינה", store.saverDate, on -> {
            store.saverDate = on;
            store.save();
            fillSaverSection(box);
        }), topLp(-1, dp(64), dp(4)));
        box.addView(toggleRow("זום לפנים בתמונה", store.saverFaces, on -> {
            store.saverFaces = on;
            store.save();
            fillSaverSection(box);
        }), topLp(-1, dp(64), dp(4)));
        // Shared album only: photos picked by hand are always shown, whatever their shape.
        box.addView(toggleRow("רק תמונות לרוחב (מהאלבום)", store.saverLandscape, on -> {
            store.saverLandscape = on;
            store.save();
            // Turned on: replace the portrait photos of the current batch now, not after it has been shown.
            if (on && !PhotoFrame.albumLink(prefs).isEmpty()) {
                PhotoFrame.syncAlbum(getApplicationContext(), prefs, photoSide(), false, true);
            }
            fillSaverSection(box);
        }), topLp(-1, dp(64), dp(4)));

        TextView cl = Views.text(this, "בלי מטען: " + (store.chargeOnly
                ? "המסך לא נשאר דלוק והשומר לא מופיע, והמסך נכבה לפי הגדרות המערכת."
                : "המסך נשאר דלוק והשומר מופיע כרגיל."), 13, pal.sub, false);
        cl.setPadding(0, dp(12), 0, 0);
        box.addView(cl);
        LinearLayout seg2 = new LinearLayout(this);
        seg2.addView(segment("רק בטעינה", store.chargeOnly, () -> {
            store.chargeOnly = true;
            store.save();
            applyQuiet();
            fillSaverSection(box);
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        seg2.addView(segment("גם בלי מטען", !store.chargeOnly, () -> {
            store.chargeOnly = false;
            store.save();
            applyQuiet();
            fillSaverSection(box);
        }), new LinearLayout.LayoutParams(0, dp(48), 1));
        box.addView(seg2, topLp(-1, -2, dp(8)));
        TextView diag = Views.text(this, powerDiag(), 12, pal.sub, false);
        diag.setPadding(0, dp(8), 0, 0);
        box.addView(diag);

        int n = PhotoFrame.count(this);
        TextView count = Views.text(this, n == 0 ? "עדיין אין תמונות. בלי תמונות שומר המסך לא מופיע."
                : "שמורות במכשיר " + n + " תמונות.", 14, pal.text, false);
        count.setPadding(0, dp(12), 0, 0);
        box.addView(count);
        Button preview = secondary("הצגה עכשיו");
        preview.setEnabled(n > 0 && client != null);
        preview.setAlpha(preview.isEnabled() ? 1f : 0.5f);
        preview.setOnClickListener(v -> {
            showMain(false);
            refresh();
            showSaver();
        });
        box.addView(preview, topLp(-1, dp(48), dp(10)));

        TextView result = Views.text(this, PhotoFrame.lastMessage(), 13,
                PhotoFrame.lastWasError() ? pal.error : pal.sub, false);
        result.setPadding(0, dp(10), 0, 0);
        PhotoFrame.setListener((msg, error, done) -> ui.post(() -> {
            if (done && !onMain && !inManage && box.isAttachedToWindow()) {
                fillSaverSection(box);
                return;
            }
            result.setTextColor(error ? pal.error : pal.sub);
            result.setText(msg);
        }));

        // --- shared album ---
        TextView ah = Views.text(this, "אלבום משותף", 15, pal.text, true);
        ah.setPadding(0, dp(18), 0, dp(4));
        box.addView(ah);
        final String link = PhotoFrame.albumLink(prefs);
        if (link.isEmpty()) {
            box.addView(Views.text(this, "ב-Google Photos פותחים את האלבום ← שיתוף ← יצירת קישור, ומדביקים כאן את הקישור. "
                    + "בכל פעם יורדות " + PhotoFrame.ALBUM_BATCH + " תמונות אקראיות מהאלבום. אחרי שכולן הוצגו בשומר המסך "
                    + "יורדות " + PhotoFrame.ALBUM_BATCH + " אחרות שעוד לא הוצגו, וכשכל האלבום הוצג מתחיל סבב חדש. "
                    + "תמונות שתוסיפו לאלבום ייכנסו להגרלה לבד. בלי התחברות לחשבון.", 13, pal.sub, false));
        } else {
            String title = prefs.getString(PhotoFrame.PREF_ALBUM_TITLE, "");
            long at = prefs.getLong(PhotoFrame.PREF_ALBUM_SYNCED, 0);
            TextView st = Views.text(this, "מחובר לאלבום" + (title.isEmpty() ? "" : " \"" + title + "\"") + ". "
                    + (at == 0 ? "עוד לא סונכרן." : "סונכרן לאחרונה " + new SimpleDateFormat("d.M HH:mm", Locale.US).format(new Date(at)) + ".")
                    + " בכל פעם " + PhotoFrame.ALBUM_BATCH + " תמונות אקראיות. הקבוצה הבאה יורדת כשכולן הוצגו.", 13, pal.sub, false);
            box.addView(st);
        }
        EditText albumIn = input("", false);
        albumIn.setHint(link.isEmpty() ? "https://photos.app.goo.gl/..." : "להחלפת האלבום מדביקים קישור חדש");
        albumIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) albumIn.getLayoutParams();
        alp.topMargin = dp(8);
        box.addView(albumIn);
        Button albumSave = primary(link.isEmpty() ? "שמירה וסנכרון" : "קבוצה חדשה עכשיו");
        box.addView(albumSave, topLp(-1, dp(50), dp(4)));
        albumSave.setOnClickListener(v -> {
            if (PhotoFrame.busy()) {
                result.setTextColor(pal.sub);
                result.setText("פעולה קודמת עוד רצה…");
                return;
            }
            String typed = albumIn.getText().toString().trim();
            if (!typed.isEmpty()) {
                String l = SharedAlbum.extractLink(typed);
                if (l == null) {
                    result.setTextColor(pal.error);
                    result.setText("זה לא נראה כמו קישור לאלבום. צריך קישור שמתחיל ב-https://photos.app.goo.gl/ או https://photos.google.com/share/");
                    return;
                }
                try {
                    SecretStore.saveValue(prefs, PhotoFrame.PREF_ALBUM, l);
                } catch (Exception e) {
                    result.setTextColor(pal.error);
                    result.setText("לא הצלחתי להצפין את הקישור במכשיר הזה, ולכן לא שמרתי אותו: " + e);
                    return;
                }
                if (!l.equals(link)) {
                    // The history is kept (photo names are unique ids): it resets only once every photo was shown.
                    prefs.edit().remove(PhotoFrame.PREF_ALBUM_TITLE).remove(PhotoFrame.PREF_ALBUM_SYNCED)
                            .apply();
                }
            } else if (link.isEmpty()) {
                result.setTextColor(pal.error);
                result.setText("צריך להדביק קישור לאלבום.");
                return;
            }
            result.setTextColor(pal.sub);
            result.setText("קורא את האלבום…");
            PhotoFrame.syncAlbum(getApplicationContext(), prefs, photoSide(), true, store.saverLandscape); // by hand: read the album afresh
        });
        if (!link.isEmpty()) {
            Button remove = secondary("ניתוק מהאלבום");
            box.addView(remove, topLp(-1, dp(48), dp(10)));
            remove.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("להפסיק לסנכרן את האלבום? התמונות שכבר ירדו נשארות, ואפשר לבחור תמונות ידנית במקומן.")
                    .setPositiveButton("ניתוק", (d, w) -> {
                        try {
                            SecretStore.saveValue(prefs, PhotoFrame.PREF_ALBUM, "");
                        } catch (Exception ignored) {
                        }
                        prefs.edit().remove(PhotoFrame.PREF_ALBUM_TITLE).remove(PhotoFrame.PREF_ALBUM_SYNCED)
                                .remove(PhotoFrame.PREF_ALBUM_TRIED).apply();
                        PhotoFrame.clearAlbumCache(this);
                        fillSaverSection(box);
                    })
                    .setNegativeButton("ביטול", null)
                    .show());
            box.addView(result);
            return; // picking by hand would be undone by the next album sync
        }

        // --- picking by hand (Picker), the fallback; the Google connection itself is its own settings page ---
        TextView ph = Views.text(this, "או: בחירה ידנית של תמונות", 15, pal.text, true);
        ph.setPadding(0, dp(18), 0, dp(4));
        box.addView(ph);
        Runnable front = this::bringToFront;

        if (PhotoFrame.signedIn(prefs) && PhotoFrame.photosGranted(prefs)) {
            box.addView(Views.text(this, "מחובר לחשבון Google. בוחרים תמונות (אפשר לחפש אלבום, אדם או שנה בתיבת החיפוש) "
                    + "ולוחצים \"סיום\". התמונות יורדות למכשיר ומחליפות את הקודמות, עד " + PhotoFrame.MAX_PHOTOS
                    + ". תמונות שיתווספו אחר כך לא יגיעו לבד.", 13, pal.sub, false));
            Button pick = primary(n == 0 ? "בחירת תמונות" : "בחירת תמונות מחדש");
            box.addView(pick, topLp(-1, dp(50), dp(12)));
            pick.setOnClickListener(v -> {
                if (PhotoFrame.busy()) return;
                result.setTextColor(pal.sub);
                result.setText("פותח את Google Photos…");
                leaveLock(() -> PhotoFrame.pick(getApplicationContext(), prefs, photoSide(), photoSide(), front));
            });
            box.addView(result);
            return;
        }
        box.addView(Views.text(this, PhotoFrame.signedIn(prefs)
                ? "החיבור ל-Google לא כולל גישה ל-Photos. מתחברים מחדש בהגדרות Google ומאשרים גם את Photos."
                : "בחירה ידנית דורשת חיבור לחשבון Google. החיבור נעשה בהגדרות ← אינטגרציות וחיבורים ← חיבור ל-Google.", 13, pal.sub, false));
        Button toGoogle = secondary("פתיחת חיבור ל-Google");
        toGoogle.setOnClickListener(v -> showSettingsPage("google", null));
        box.addView(toGoogle, topLp(-1, dp(48), dp(10)));
        box.addView(result);
    }

    // ---------------- settings backup ----------------

    private static final int REQ_EXPORT = 7101, REQ_IMPORT = 7102, REQ_LOG = 7103;
    private LinearLayout bkCloudBox, bkFileBox;
    private TextView bkStatus;

    private void bkSay(String msg, boolean error) {
        if (bkStatus != null && bkStatus.isAttachedToWindow()) {
            bkStatus.setTextColor(error ? pal.error : pal.sub);
            bkStatus.setText(msg);
        }
    }

    private void fillBackupPage() {
        if (bkCloudBox == null || bkFileBox == null) return;
        fillBackupCloud(bkCloudBox);
        fillBackupFile(bkFileBox);
    }

    private void fillBackupCloud(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "ההגדרות (אייקונים, שמות, סדר, לוח שנה, אירועי משפחה ועוד) נשמרות פעם ביום בתיקייה נסתרת "
                + "של האפליקציה ב-Google Drive, 14 גיבויים אחרונים. הסוד של Tuya, קוד המנהל והחיבור ל-Google לא נכללים.", 13, pal.sub, false));
        bkStatus = Views.text(this, "", 13, pal.sub, false);
        bkStatus.setPadding(0, dp(10), 0, 0);
        DriveBackup.setListener((msg, error, done) -> ui.post(() -> {
            if (done && "backup".equals(settingsPage) && box.isAttachedToWindow()) {
                fillBackupPage();
                if (!msg.isEmpty()) bkSay(msg, error);
                return;
            }
            bkSay(msg, error);
        }));
        int conn = DriveBackup.connection(prefs);
        if (conn != SettingsBackup.READY) {
            String why = conn == SettingsBackup.NOT_CONNECTED ? "הגיבוי דורש חיבור לחשבון Google."
                    : conn == SettingsBackup.EXPIRED ? "החיבור ל-Google פג. צריך להתחבר מחדש."
                    : "החיבור הקיים ל-Google לא כולל אישור לגיבוי ב-Drive. צריך להתחבר מחדש ולסמן גם את Google Drive.";
            TextView w = Views.text(this, why, 14, conn == SettingsBackup.NOT_CONNECTED ? pal.text : pal.error, true);
            w.setPadding(0, dp(12), 0, 0);
            box.addView(w);
            Button go = primary("פתיחת חיבור ל-Google");
            go.setOnClickListener(v -> showSettingsPage("google", null));
            box.addView(go, topLp(-1, dp(50), dp(12)));
            box.addView(bkStatus);
            return;
        }
        box.addView(toggleRow("גיבוי יומי אוטומטי", DriveBackup.enabled(prefs),
                on -> prefs.edit().putBoolean(DriveBackup.PREF_ON, on).apply()), topLp(-1, dp(64), dp(10)));
        TextView last = Views.text(this, DriveBackup.statusLine(prefs), 13, prefs.getString(DriveBackup.PREF_ERROR, "").isEmpty() ? pal.sub : pal.error, false);
        last.setPadding(0, dp(10), 0, 0);
        box.addView(last);
        if (DriveBackup.waitingForChoice(prefs)) {
            TextView ask = Views.text(this, "נמצאו " + prefs.getInt(DriveBackup.PREF_CLOUD_N, 0)
                    + " גיבויים בענן והמכשיר הזה עוד לא גיבה. הגיבוי האוטומטי מחכה להחלטה, כדי שברירות המחדל לא ידחקו גיבוי אמיתי.",
                    14, pal.text, true);
            ask.setPadding(0, dp(12), 0, 0);
            box.addView(ask);
            Button restore = primary("שחזור מגיבוי בענן");
            restore.setOnClickListener(v -> restoreFromCloud());
            box.addView(restore, topLp(-1, dp(50), dp(10)));
            Button here = secondary("להתחיל לגבות מהמכשיר הזה");
            here.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("מהיום ההגדרות במכשיר הזה יגובו, ו-14 הגיבויים האחרונים בענן יישארו. הגיבויים הישנים יימחקו בהדרגה. להמשיך?")
                    .setPositiveButton("להתחיל לגבות", (d, w) -> {
                        bkSay("מגבה…", false);
                        DriveBackup.startFromHere(getApplicationContext(), prefs);
                    })
                    .setNegativeButton("ביטול", null)
                    .show());
            box.addView(here, topLp(-1, dp(48), dp(10)));
        } else {
            Button now = primary("גיבוי עכשיו");
            now.setOnClickListener(v -> {
                if (DriveBackup.busy()) return;
                bkSay("מגבה…", false);
                DriveBackup.runNow(getApplicationContext(), prefs);
            });
            box.addView(now, topLp(-1, dp(50), dp(12)));
            Button restore = secondary("שחזור מגיבוי בענן");
            restore.setOnClickListener(v -> restoreFromCloud());
            box.addView(restore, topLp(-1, dp(48), dp(10)));
        }
        box.addView(bkStatus);
    }

    private void fillBackupFile(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "עותק של ההגדרות בקובץ, למקרה שאין חיבור ל-Google או שרוצים להעביר למכשיר אחר. "
                + "הקובץ כולל אירועים אישיים של המשפחה, ולכן לא משתפים אותו.", 13, pal.sub, false));
        Button ex = primary("ייצוא הגדרות לקובץ");
        ex.setOnClickListener(v -> exportToFile());
        box.addView(ex, topLp(-1, dp(50), dp(12)));
        Button im = secondary("שחזור מקובץ");
        im.setOnClickListener(v -> importFromFile());
        box.addView(im, topLp(-1, dp(48), dp(10)));
        if (!getSharedPreferences("smarthome_ui", MODE_PRIVATE).getString("ui_before_restore", "").isEmpty()) {
            Button undo = secondary("ביטול השחזור האחרון");
            undo.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("להחזיר את ההגדרות כפי שהיו לפני השחזור האחרון?")
                    .setPositiveButton("החזרה", (d, w) -> undoRestore())
                    .setNegativeButton("ביטול", null)
                    .show());
            box.addView(undo, topLp(-1, dp(48), dp(10)));
        }
    }

    private void restoreFromCloud() {
        bkSay("טוען את רשימת הגיבויים…", false);
        DriveBackup.listAsync(prefs, (list, err) -> ui.post(() -> {
            if (err != null) {
                bkSay(err, true);
                return;
            }
            if (list.isEmpty()) {
                bkSay("אין גיבויים בענן.", false);
                return;
            }
            String[] labels = new String[list.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = SettingsBackup.label(list.get(i).name);
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("בחירת גיבוי לשחזור")
                    .setItems(labels, (d, which) -> {
                        bkSay("מוריד את הגיבוי…", false);
                        DriveBackup.fetchAsync(prefs, list.get(which).id, (text, e2) -> ui.post(() -> {
                            if (e2 != null) bkSay(e2, true); else confirmRestore(text);
                        }));
                    })
                    .setNegativeButton("ביטול", null)
                    .show();
            bkSay("", false);
        }));
    }

    private void exportToFile() {
        try {
            DriveBackup.payload(this);   // refuse early if there is nothing to back up
        } catch (SettingsBackup.Bad e) {
            bkSay(e.getMessage(), true);
            return;
        }
        String name = "smarthome-settings-" + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + ".json";
        leaveLock(() -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), REQ_EXPORT);
            } catch (ActivityNotFoundException e) {
                bkSay("אין במכשיר אפליקציה לבחירת קבצים.", true);
            }
        });
    }

    private void importFromFile() {
        leaveLock(() -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[]{"application/json", "text/plain", "application/octet-stream"}), REQ_IMPORT);
            } catch (ActivityNotFoundException e) {
                bkSay("אין במכשיר אפליקציה לבחירת קבצים.", true);
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req != REQ_EXPORT && req != REQ_IMPORT && req != REQ_LOG) || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (req == REQ_LOG) {
            bg.execute(() -> {
                try (java.io.OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                    if (o == null) throw new java.io.IOException("no stream");
                    o.write(logExport().getBytes("UTF-8"));
                    ui.post(() -> logSay("היומן נשמר לקובץ. אפשר לשלוח אותו.", false));
                } catch (Exception e) {
                    AppLog.e("logs", "saving the log failed", e);
                    ui.post(() -> logSay("השמירה נכשלה: " + e.getMessage(), true));
                }
            });
            return;
        }
        bg.execute(() -> {
            try {
                if (req == REQ_EXPORT) {
                    String payload = DriveBackup.payload(this);
                    try (java.io.OutputStream o = getContentResolver().openOutputStream(uri, "wt")) {
                        if (o == null) throw new java.io.IOException("no stream");
                        o.write(payload.getBytes("UTF-8"));
                    }
                    ui.post(() -> bkSay("ההגדרות נשמרו לקובץ.", false));
                } else {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new java.io.IOException("no stream");
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bo.write(buf, 0, n);
                            if (bo.size() > SettingsBackup.MAX_BYTES) break;
                        }
                    }
                    String text = new String(bo.toByteArray(), "UTF-8");
                    ui.post(() -> confirmRestore(text));
                }
            } catch (SettingsBackup.Bad e) {
                ui.post(() -> bkSay(e.getMessage(), true));
            } catch (Exception e) {
                ui.post(() -> bkSay("הפעולה נכשלה: " + describe(e), true));
            }
        });
    }

    /** Checks the backup and, before anything changes, shows what is in it. */
    private void confirmRestore(String text) {
        final SettingsBackup.Parsed p;
        try {
            p = SettingsBackup.validate(text, UiStore.SCHEMA);
        } catch (SettingsBackup.Bad e) {
            bkSay(e.getMessage(), true);
            return;
        }
        SettingsBackup.Summary s = SettingsBackup.summary(p);
        String when = s.at.isEmpty() ? "" : "גיבוי מתאריך " + s.at.replace('T', ' ') + "\n\n";
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("שחזור הגדרות")
                .setMessage(when + "אירועים בלוח השנה: " + s.calendarEvents + "\nאירועי משפחה: " + s.familyEvents
                        + "\nאריחים עם שם או אייקון מותאם: " + s.customTiles + "\nערכת נושא: " + s.theme
                        + (s.city.isEmpty() ? "" : "\nעיר: " + s.city)
                        + "\n\nההגדרות הנוכחיות יוחלפו, ואפשר יהיה לבטל. החיבור ל-Tuya, קוד המנהל והחיבור ל-Google לא ישתנו.")
                .setPositiveButton("שחזור", (d, w) -> doRestore(p))
                .setNegativeButton("ביטול", null)
                .show();
    }

    private void doRestore(SettingsBackup.Parsed p) {
        SharedPreferences up = getSharedPreferences("smarthome_ui", MODE_PRIVATE);
        String cur = up.getString("ui", "");
        String merged;
        try {
            merged = SettingsBackup.merge(cur, p, UiStore.SCHEMA);
        } catch (SettingsBackup.Bad e) {
            bkSay(e.getMessage(), true);
            return;
        }
        if (!up.edit().putString("ui_before_restore", cur).putString("ui", merged).commit()) {
            bkSay("לא הצלחתי לשמור את ההגדרות.", true);
            return;
        }
        prefs.edit().putBoolean(DriveBackup.PREF_DECIDED, true).putInt(DriveBackup.PREF_CLOUD_N, 0).apply();   // restoring settles the first-run choice
        reloadStore("השחזור בוצע.");
    }

    private void undoRestore() {
        SharedPreferences up = getSharedPreferences("smarthome_ui", MODE_PRIVATE);
        String before = up.getString("ui_before_restore", "");
        if (before.isEmpty()) return;
        up.edit().putString("ui", before).remove("ui_before_restore").commit();
        reloadStore("השחזור בוטל. ההגדרות חזרו כפי שהיו.");
    }

    /** After the stored settings changed under us: a fresh store (nothing else keeps a stale one) and the page again. */
    private void reloadStore(String msg) {
        store = new UiStore(this);
        pal = Palette.of(store.theme);
        weather = store.weatherJson.isEmpty() ? null : Weather.fromJson(store.weatherJson);
        applyWakeFlags();
        applyQuiet();
        showSettingsPage("backup", null);
        bkSay(msg, false);
    }

    /** Brings the dashboard back after the browser or another app (needs the overlay permission, otherwise by hand). */
    private void bringToFront() {
        if (!canRelaunch()) return;
        try {
            startActivity(new Intent(getApplicationContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (RuntimeException ignored) {
            // the user comes back by hand
        }
    }

    /** Settings > Google connection: the one sign-in used by the screen saver photos and by the backups. */
    private void fillGoogleSection(LinearLayout box) {
        box.removeAllViews();
        box.addView(Views.text(this, "חיבור אחד לחשבון Google משרת את בחירת התמונות ידנית (Google Photos) ואת הגיבוי היומי (Google Drive). "
                + "דורש OAuth client מסוג Desktop app בפרויקט ב-Google Cloud: מפעילים Photos Picker API ו-Google Drive API, "
                + "מוסיפים את ה-scopes ‏photospicker.mediaitems.readonly ו-drive.appdata, ולוחצים Publish app כדי שהחיבור לא יפוג אחרי 7 ימים. "
                + "ההוראות ב-README.", 13, pal.sub, false));
        TextView result = Views.text(this, PhotoFrame.lastMessage(), 13, PhotoFrame.lastWasError() ? pal.error : pal.sub, false);
        result.setPadding(0, dp(10), 0, 0);
        PhotoFrame.setListener((msg, error, done) -> ui.post(() -> {
            if (done && settingsPage != null && "google".equals(settingsPage) && box.isAttachedToWindow()) {
                fillGoogleSection(box);
                return;
            }
            result.setTextColor(error ? pal.error : pal.sub);
            result.setText(msg);
        }));
        Runnable front = this::bringToFront;
        int conn = DriveBackup.connection(prefs);

        if (PhotoFrame.signedIn(prefs)) {
            boolean photos = PhotoFrame.photosGranted(prefs), drive = PhotoFrame.driveGranted(prefs);
            TextView st = Views.text(this, "מחובר לחשבון Google", 15, pal.text, true);
            st.setPadding(0, dp(12), 0, dp(4));
            box.addView(st);
            box.addView(Views.text(this, (photos ? "✓ " : "✗ ") + "Google Photos: בחירת תמונות לשומר המסך", 13, photos ? pal.text : pal.error, false));
            box.addView(Views.text(this, (drive ? "✓ " : "✗ ") + "Google Drive: גיבוי ההגדרות", 13, drive ? pal.text : pal.error, false));
            if (!photos || !drive) {
                TextView hint = Views.text(this, "חסר אישור. לוחצים \"התחברות מחדש\" ומסמנים את כל ההרשאות במסך של Google.", 13, pal.sub, false);
                hint.setPadding(0, dp(6), 0, 0);
                box.addView(hint);
            }
            Button again = (photos && drive) ? secondary("התחברות מחדש") : primary("התחברות מחדש");
            again.setOnClickListener(v -> {
                if (PhotoFrame.busy()) return;
                result.setTextColor(pal.sub);
                result.setText("פותח דפדפן…");
                leaveLock(() -> PhotoFrame.signIn(getApplicationContext(), prefs, front));
            });
            box.addView(again, topLp(-1, dp(50), dp(12)));
            Button out = secondary("התנתקות מחשבון Google");
            out.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setMessage("להתנתק מחשבון Google? התמונות שכבר ירדו נשארות בשומר המסך, והגיבויים שכבר בענן נשארים שם. הגיבוי היומי יופסק.")
                    .setPositiveButton("התנתקות", (d, w) -> bg.execute(() -> {
                        PhotoFrame.signOut(prefs);
                        ui.post(() -> { if (box.isAttachedToWindow()) fillGoogleSection(box); });
                    }))
                    .setNegativeButton("ביטול", null)
                    .show());
            box.addView(out, topLp(-1, dp(48), dp(10)));
            box.addView(result);
            return;
        }

        if (conn == SettingsBackup.EXPIRED) {
            TextView ex = Views.text(this, "החיבור ל-Google פג. מתחברים מחדש (באפליקציה במצב Testing זה קורה אחרי 7 ימים).", 14, pal.error, true);
            ex.setPadding(0, dp(12), 0, 0);
            box.addView(ex);
        }
        TextView idl = Views.text(this, "Client ID", 13, pal.text, true);
        idl.setPadding(0, dp(10), 0, 0);
        box.addView(idl);
        EditText id = input(prefs.getString(PhotoFrame.PREF_CLIENT_ID, ""), false);
        box.addView(id);
        box.addView(Views.text(this, "Client Secret", 13, pal.text, true));
        final boolean haveSecret = !SecretStore.loadValue(prefs, PhotoFrame.PREF_SECRET).isEmpty();
        EditText secret = input("", true);
        secret.setHint(haveSecret ? "שמור ומוצפן. השאירו ריק כדי לא לשנות" : "");
        box.addView(withRevealToggle(secret));
        Button login = primary("התחברות לחשבון Google");
        box.addView(login, topLp(-1, dp(50), dp(12)));
        box.addView(result);
        login.setOnClickListener(v -> {
            if (PhotoFrame.busy()) return;
            String idV = id.getText().toString().trim(), secretV = secret.getText().toString().trim();
            if (idV.isEmpty() || (secretV.isEmpty() && !haveSecret)) {
                result.setTextColor(pal.error);
                result.setText("צריך למלא Client ID ו-Client Secret.");
                return;
            }
            try {
                if (!secretV.isEmpty()) SecretStore.saveValue(prefs, PhotoFrame.PREF_SECRET, secretV);
            } catch (Exception e) {
                result.setTextColor(pal.error);
                result.setText("לא הצלחתי להצפין את הסוד במכשיר הזה, ולכן לא שמרתי אותו: " + e);
                return;
            }
            prefs.edit().putString(PhotoFrame.PREF_CLIENT_ID, idV).apply();
            result.setTextColor(pal.sub);
            result.setText("פותח דפדפן…");
            leaveLock(() -> PhotoFrame.signIn(getApplicationContext(), prefs, front));
        });
    }

    /** Which provider the data on screen came from, for the settings page. */
    private String weatherSourceText() {
        if (weather == null) return "";
        String name = Weather.SRC_METNO.equals(weather.source) ? "MET Norway" : "Open-Meteo";
        if (!weather.note.isEmpty()) {
            String n = weather.note.length() > 200 ? weather.note.substring(0, 200) + "…" : weather.note;
            return "הספק שנבחר נכשל, ולכן מוצג " + name + ". הסיבה: " + n;
        }
        return "הנתונים מוצגים מ-" + name + ".";
    }

    /** Settings > weather: choose the forecast source (both free, no key); the other one is the fallback when it fails. */
    private void addWeatherSource(LinearLayout wx) {
        TextView head = Views.text(this, "מקור התחזית", 13, pal.text, true);
        head.setPadding(0, dp(20), 0, dp(6));
        wx.addView(head);
        final boolean[] metno = {Weather.SRC_METNO.equals(store.weatherProvider)};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView om = schoolChip("Open-Meteo", !metno[0]), mn = schoolChip("MET Norway", metno[0]);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, -2, 1);
        lp1.setMarginEnd(dp(8));
        row.addView(om, lp1);
        row.addView(mn, new LinearLayout.LayoutParams(0, -2, 1));
        wx.addView(row);
        TextView info = Views.text(this, "שני הספקים חינמיים ובלי מפתח. אם הספק שנבחר לא עונה, האפליקציה עוברת לשני ומציגה כאן את הסיבה. איכות האוויר תמיד מ-Open-Meteo. נתוני MET Norway ברישיון CC BY 4.0.", 12, pal.sub, false);
        info.setPadding(0, dp(12), 0, 0);
        wx.addView(info);
        Button probe = secondary("בדיקת הספק שנבחר");
        wx.addView(probe, topLp(-1, dp(46), dp(12)));
        final TextView status = Views.text(this, weatherSourceText(), 13, pal.sub, false);
        status.setPadding(0, dp(10), 0, 0);
        wx.addView(status);
        probe.setOnClickListener(v -> {
            if (store.lat == 0 && store.lon == 0) {
                status.setTextColor(pal.error);
                status.setText("קודם שמרו עיר (למעלה), כדי שאוכל לבדוק מול מיקום אמיתי.");
                return;
            }
            final String provider = store.weatherProvider;
            final String name = Weather.SRC_METNO.equals(provider) ? "MET Norway" : "Open-Meteo";
            final double lat = store.lat, lon = store.lon;
            probe.setEnabled(false);
            status.setTextColor(pal.sub);
            status.setText("בודק את " + name + "…");
            bg.execute(() -> {
                try {
                    Weather.Report t = Weather.fetchOne(lat, lon, provider);   // only this provider: no fallback
                    String first = t.hours[0].time.substring(11, 16);
                    String msg = name + " עובד. עכשיו " + Math.round(t.temp) + "°, לחות " + (t.humidity >= 0 ? t.humidity + "%" : "—")
                            + ", " + Weather.label(t.code) + ". " + t.hours.length + " שעות (מ-" + first + ") ו-" + t.days.length
                            + " ימים. היום: " + Math.round(t.days[0].max) + "° / " + Math.round(t.days[0].min) + "°.";
                    ui.post(() -> {
                        probe.setEnabled(true);
                        status.setTextColor(pal.sub);
                        status.setText(msg);
                    });
                } catch (Exception e) {
                    ui.post(() -> {
                        probe.setEnabled(true);
                        status.setTextColor(pal.error);
                        String m = String.valueOf(e.getMessage());
                        status.setText(name + " לא עובד: " + (m.length() > 200 ? m.substring(0, 200) + "…" : m));
                    });
                }
            });
        });
        View.OnClickListener pick = v -> {
            boolean toMetno = v == mn;
            if (toMetno == metno[0]) return;
            metno[0] = toMetno;
            store.weatherProvider = toMetno ? Weather.SRC_METNO : Weather.SRC_OPEN_METEO;
            om.setBackground(toMetno ? Glass.chip(pal, dp(20), density()) : Glass.accentPill(pal, dp(20), density()));
            om.setTextColor(toMetno ? pal.text : Color.WHITE);
            mn.setBackground(toMetno ? Glass.accentPill(pal, dp(20), density()) : Glass.chip(pal, dp(20), density()));
            mn.setTextColor(toMetno ? Color.WHITE : pal.text);
            status.setText("מרענן מ-" + (toMetno ? "MET Norway" : "Open-Meteo") + "…");
            weather = null;
            store.weatherJson = "";
            store.save();
            ensureWeather(true);
        };
        om.setOnClickListener(pick);
        mn.setOnClickListener(pick);
    }

    /** Settings > device management: every tile and widget with a show/hide switch. */
    private void showDevices() {
        final int fromDepth = pageDepth();
        hideSaver(false);
        inManage = true;
        onMain = false;
        editMode = false;
        root = newRoot(pal);
        ScrollView scroll = new ScrollView(this);
        LinearLayout c = column();
        c.setPadding(dp(16), dp(8), dp(16), dp(32));
        scroll.addView(c);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = Views.icon(this, "back", 24, pal.text);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("חזרה");
        back.setScaleX(-1f);
        back.setOnClickListener(v -> showSettings(null));
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = Views.text(this, "ניהול מכשירים", 22, pal.text, true);
        title.setPadding(dp(8), 0, 0, 0);
        top.addView(title);
        c.addView(top);

        // Clock and weather are widgets; the air conditioner, the vacuum and the sensors are devices.
        LinearLayout wsec = section("ווידג'טים");
        wsec.addView(manageRow(null, "שעון", "", store.hiddenWidgets, UiStore.W_CLOCK));
        wsec.addView(manageRow(null, "מזג אוויר", "", store.hiddenWidgets, UiStore.W_WEATHER));
        c.addView(wsec, cardLp());

        LinearLayout dsec = section("מכשירים");
        if (vac.shown()) dsec.addView(manageRow(vacIcon(), "שואב", vac.name.isEmpty() ? vac.model : vac.name, store.hiddenTiles, Model.VACUUM_TILE));
        if (acAvailable()) dsec.addView(manageRow("ac_unit", "מזגן", "", store.hiddenWidgets, UiStore.W_AC));
        for (String id : store.widgetOrder) {
            Device sd = id.startsWith(UiStore.SENSOR_PREFIX) ? sensorDevice(id) : null;
            if (sd != null) dsec.addView(manageRow("sensor", "חיישן · " + sd.name, "", store.hiddenWidgets, id));
        }
        List<Model.Tile> all = allTiles();
        if (all.isEmpty()) {
            dsec.addView(Views.text(this, client == null ? "אין חיבור ל-Tuya Cloud." : (loading ? "טוען…"
                    : "לא נמצאו מכשירים. חזרו למסך הראשי כדי לטעון אותם."), 14, pal.sub, false));
        }
        // Same order as the main screen; offline ones are included (they cannot be hidden by accident).
        List<Model.Tile> ordered = new ArrayList<>();
        java.util.Map<String, Model.Tile> byId = new java.util.HashMap<>();
        for (Model.Tile t : all) byId.put(t.id(), t);
        for (String id : store.tileOrder) {
            Model.Tile t = byId.remove(id);
            if (t != null) ordered.add(t);
        }
        for (Model.Tile t : all) if (byId.containsKey(t.id())) ordered.add(t);
        for (Model.Tile t : ordered) {
            dsec.addView(manageRow(iconOf(t), nameOf(t), t.device.online ? "" : "לא מחובר", store.hiddenTiles, t.id()));
        }
        c.addView(dsec, cardLp());

        // Night mode: which light stays on. Stored by tile id, so renaming a tile does not break it.
        LinearLayout nsec = section("מצב לילה: האור שנשאר דלוק");
        final List<TextView> marks = new ArrayList<>();
        final List<String> markIds = new ArrayList<>();
        final Runnable paintMarks = () -> {
            for (int i = 0; i < marks.size(); i++) marks.get(i).setText(markIds.get(i).equals(store.nightTile) ? "✓" : "");
        };
        List<Model.Tile> choices = new ArrayList<>();
        for (Model.Tile t : ordered) if (Model.nightSwitchable(iconOf(t))) choices.add(t);
        List<String[]> rows = new ArrayList<>();   // {id, label}
        rows.add(new String[]{"", "אוטומטי (אור \"שולחן מטבח\" לפי השם)"});
        for (Model.Tile t : choices) rows.add(new String[]{t.id(), nameOf(t)});
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(44));
            row.addView(Views.text(this, r[1], 15, pal.text, false), new LinearLayout.LayoutParams(0, -2, 1));
            TextView mark = Views.text(this, "", 18, pal.text, true);
            marks.add(mark);
            markIds.add(r[0]);
            row.addView(mark);
            row.setContentDescription(r[1]);
            row.setOnClickListener(v -> {
                store.nightTile = r[0];
                store.save();
                paintMarks.run();
            });
            nsec.addView(row);
        }
        paintMarks.run();
        c.addView(nsec, cardLp());
        setPage(fromDepth);
        applyImmersive();
    }

    /** One row: optional icon, name, and a button that toggles `id` in the hidden set. */
    private View manageRow(String icon, String name, String note, Set<String> hidden, String id) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        if (icon != null) {
            ImageView iv = Views.icon3d(this, icon, 32);
            iv.setPaddingRelative(0, 0, dp(10), 0);
            row.addView(iv);
        }
        LinearLayout names = column();
        names.addView(Views.text(this, name, 15, pal.text, true));
        if (!note.isEmpty()) {
            TextView nt = Views.text(this, note, 12, pal.sub, false);
            nt.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);   // an English model name stays under the name
            names.addView(nt, new LinearLayout.LayoutParams(-1, -2));
        }
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        View sw = makeSwitch(!hidden.contains(id));
        row.setOnClickListener(v -> {
            if (!hidden.remove(id)) hidden.add(id);
            store.save();
            paintSwitch(sw, !hidden.contains(id));
            row.setContentDescription(name + ": " + (hidden.contains(id) ? "מוסתר" : "מוצג"));
        });
        row.setContentDescription(name + ": " + (hidden.contains(id) ? "מוסתר" : "מוצג"));
        row.addView(sw);
        return row;
    }

    private void setTheme(String theme) {
        if (theme.equals(store.theme)) return;
        Palette old = pal;
        store.theme = theme;
        store.save();
        pal = Palette.of(theme);
        showSettingsPage("look", old);
    }

    private LinearLayout section(String title) {
        LinearLayout s = column();
        s.setBackground(Glass.card(pal, dp(22), density()));
        s.setPadding(dp(16), dp(14), dp(16), dp(16));
        TextView t = Views.text(this, title, 17, pal.text, true);
        t.setPadding(0, 0, 0, dp(10));
        s.addView(t);
        return s;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        return lp;
    }

    private Button segment(String label, boolean selected, Runnable onClick) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paintButton(b, selected);
        b.setStateListAnimator(null);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** The dashboard look for a button: the amber pill of "done" when selected, glass like a tile otherwise. */
    private void paintButton(Button b, boolean selected) {
        b.setTextColor(selected ? Color.WHITE : pal.text);
        b.setBackground(selected ? Glass.accentPill(pal, dp(26), density()) : Glass.card(pal, dp(26), density()));
    }

    /** A small on/off switch (track and thumb) in the dashboard's colours. */
    private View makeSwitch(boolean on) {
        FrameLayout f = new FrameLayout(this);
        View thumb = new View(this);
        thumb.setBackground(Views.shape(Color.WHITE, 0, 0, dp(13)));
        f.addView(thumb, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER_VERTICAL | Gravity.START));
        f.setTag(thumb);
        paintSwitch(f, on);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(54), dp(32)));
        return f;
    }

    private void paintSwitch(View sw, boolean on) {
        FrameLayout f = (FrameLayout) sw;
        f.setBackground(on ? Glass.accentPill(pal, dp(16), density()) : Glass.card(pal, dp(16), density()));
        View thumb = (View) f.getTag();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) thumb.getLayoutParams();
        lp.gravity = Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START);
        lp.setMarginStart(dp(3));
        lp.setMarginEnd(dp(3));
        thumb.setLayoutParams(lp);
        thumb.setAlpha(on ? 1f : 0.7f);
    }

    /** One row for an on/off setting: name and state on the start side, a single switch on the end side. */
    private View toggleRow(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setBackground(on ? Glass.onCard(pal, dp(22), density()) : Glass.card(pal, dp(22), density()));
        LinearLayout names = column();
        names.addView(Views.text(this, label, 15, pal.text, true));
        TextView state = Views.text(this, on ? "מופעל" : "כבוי", 12, on ? pal.text : pal.sub, false);
        names.addView(state);
        row.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        View sw = makeSwitch(on);
        row.addView(sw);
        row.setContentDescription(label + ": " + (on ? "מופעל" : "כבוי"));
        final boolean[] cur = {on};
        row.setOnClickListener(v -> {
            cur[0] = !cur[0];
            paintSwitch(sw, cur[0]);
            state.setText(cur[0] ? "מופעל" : "כבוי");
            row.setBackground(cur[0] ? Glass.onCard(pal, dp(22), density()) : Glass.card(pal, dp(22), density()));
            change.accept(cur[0]);
        });
        return row;
    }

    private Button primary(String label) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paintButton(b, true);
        b.setStateListAnimator(null);
        return b;
    }

    /** Wraps a password field with an eye icon that toggles showing the typed text. */
    private View withRevealToggle(EditText field) {
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setLayoutParams(field.getLayoutParams());
        field.setLayoutParams(new android.widget.FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        field.setPaddingRelative(field.getPaddingStart(), field.getPaddingTop(), dp(44), field.getPaddingBottom());
        box.addView(field);
        final ImageView eye = Views.icon(this, "eye", 22, pal.sub);
        eye.setPadding(dp(7), dp(7), dp(7), dp(7));
        eye.setContentDescription("הצגת הסיסמה");
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(dp(40), dp(40),
                android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        box.addView(eye, lp);
        eye.setOnClickListener(v -> {
            boolean show = field.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
            int sel = field.getSelectionEnd();
            field.setTransformationMethod(show
                    ? android.text.method.HideReturnsTransformationMethod.getInstance()
                    : android.text.method.PasswordTransformationMethod.getInstance());
            eye.setImageResource(Views.iconRes(this, show ? "eye_off" : "eye"));
            eye.setContentDescription(show ? "הסתרת הסיסמה" : "הצגת הסיסמה");
            if (sel >= 0) field.setSelection(Math.min(sel, field.length()));
        });
        return box;
    }

    private EditText input(String value, boolean password) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(pal.text);
        e.setHintTextColor(pal.sub);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        e.setLayoutParams(lp);
        return e;
    }

    // ---------------- calendar ----------------

    private boolean calendarOpen;
    private long calAnchor;
    /** A day was tapped: show the day view this once, without changing the remembered view. */
    private boolean calDayOnce;
    /** The upcoming-events list is shown in place of the calendar body (not saved). */
    private boolean calListOpen;

    /** Today's Rata Die in Tel Aviv (the fixed clock of the screenshot renders when set). */
    private long calToday() {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        if (ScreenSaver.fixedNow >= 0) c.setTimeInMillis(ScreenSaver.fixedNow);
        return HebrewDate.rata(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH));
    }

    private void openCalendar() {
        calendarOpen = true;
        calListOpen = false;
        calDayOnce = false;
        calAnchor = calToday();
        slide(1, this::render);
    }

    private void closeCalendar() {
        calListOpen = false;   // the list is a view like the others: back leaves the calendar
        if (schoolSheet != null) schoolSheet.dismiss();
        schoolSheet = null;
        calendarOpen = false;
        slide(-1, this::render);
    }

    private CalendarEvents calEv;
    private FamilyEvents famEv;

    private CalendarEvents calEvents() {
        if (calEv == null) calEv = CalendarEvents.fromJson(store.calendarEvents);
        return calEv;
    }

    private FamilyEvents family() {
        if (famEv == null) famEv = FamilyEvents.fromJson(store.familyEvents);
        return famEv;
    }

    private void calSave() {
        store.calendarEvents = calEvents().toJson();
        store.familyEvents = family().toJson();
        store.save();
        if (saver != null) saver.setFamily(family());
    }

    /** "15/03/1990" -> {y, m, d}, or null when it is not a real date. */
    private static int[] parseGregorian(String s) {
        String[] p = s.trim().split("[/.\\-]");
        if (p.length != 3) return null;
        try {
            int d = Integer.parseInt(p[0].trim()), m = Integer.parseInt(p[1].trim()), y = Integer.parseInt(p[2].trim());
            if (y < 100) y += y > 40 ? 1900 : 2000;
            if (y < 1 || y > 9999 || m < 1 || m > 12 || d < 1 || d > CalendarScreen.monthDays(y, m)) return null;
            return new int[]{y, m, d};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String gregorianText(int[] g) {
        return String.format(Locale.US, "%02d/%02d/%04d", g[2], g[1], g[0]);
    }

    /** "16:30" -> minutes since midnight, or -2 when it is not a time. */
    private static int parseTime(String s) {
        String[] p = s.trim().split("[:.]");
        if (p.length != 2) return -2;
        try {
            int h = Integer.parseInt(p[0].trim()), m = Integer.parseInt(p[1].trim());
            return h < 0 || h > 23 || m < 0 || m > 59 ? -2 : h * 60 + m;
        } catch (NumberFormatException e) {
            return -2;
        }
    }

    /** Makes the field a tap-to-pick date field: no keyboard, the text stays dd/MM/yyyy for parseGregorian. */
    private void datePickerField(final EditText e, final long fallbackRd) {
        e.setInputType(InputType.TYPE_NULL);
        e.setFocusable(false);
        e.setFocusableInTouchMode(false);
        e.setCursorVisible(false);
        e.setKeyListener(null);
        e.setOnClickListener(v -> {
            int[] g = parseGregorian(e.getText().toString());
            if (g == null) g = HebrewDate.gregorian(fallbackRd);
            new android.app.DatePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
                    (dp, y, m0, d) -> e.setText(gregorianText(new int[]{y, m0 + 1, d})),
                    g[0], g[1] - 1, g[2]).show();
        });
    }

    /** Same for a time field: a 24h clock picker writes HH:mm. */
    private void timePickerField(final EditText e) {
        e.setInputType(InputType.TYPE_NULL);
        e.setFocusable(false);
        e.setFocusableInTouchMode(false);
        e.setCursorVisible(false);
        e.setKeyListener(null);
        e.setOnClickListener(v -> {
            int t = parseTime(e.getText().toString());
            if (t < 0) t = 16 * 60;
            new android.app.TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert,
                    (tp, h, m) -> e.setText(String.format(Locale.US, "%02d:%02d", h, m)),
                    t / 60, t % 60, true).show();
        });
    }

    /** Draft of the event form, so that a wrong entry reopens the form with what was typed. */
    private static final class EventDraft {
        String title = "", date = "", time = "";
        boolean allDay = true;
    }

    /** Add (id == null) or edit an event of the user: a title, a day, a time or all day. No reminders. */
    private void eventDialog(String id, long rd, EventDraft draft) {
        final CalendarEvents ce = calEvents();
        final CalendarEvents.Event old = id == null ? null : ce.get(id);
        final EventDraft d = draft != null ? draft : new EventDraft();
        if (draft == null) {
            d.title = old == null ? "" : old.title;
            d.date = gregorianText(HebrewDate.gregorian(old == null ? rd : old.rd));
            d.allDay = old == null || old.minute < 0;
            d.time = old == null || old.minute < 0 ? "" : old.timeText();
        }
        GlassSheet sh = schoolNewSheet(old == null ? "אירוע חדש" : "עריכת אירוע");
        if (sh == null) return;
        final EditText title = schoolField("מה האירוע", d.title);
        sh.add(title);
        sh.section("תאריך");
        final EditText date = schoolField("לחיצה לבחירת תאריך", d.date);
        date.setTextDirection(View.TEXT_DIRECTION_LTR);
        datePickerField(date, rd);
        sh.add(date);
        final EditText time = schoolField("לחיצה לבחירת שעה", d.time);
        time.setTextDirection(View.TEXT_DIRECTION_LTR);
        timePickerField(time);
        time.setVisibility(d.allDay ? View.GONE : View.VISIBLE);
        sh.check("כל היום", null, null, d.allDay, v -> {
            d.allDay = v;
            time.setVisibility(v ? View.GONE : View.VISIBLE);
        });
        sh.add(time);
        final Runnable keep = () -> {
            d.title = title.getText().toString();
            d.date = date.getText().toString();
            d.time = time.getText().toString();
        };
        sh.primary("שמירה", () -> {
            keep.run();
            String t = d.title.trim();
            int[] g = parseGregorian(d.date);
            int minute = d.allDay ? CalendarEvents.ALL_DAY : parseTime(d.time);
            if (t.isEmpty()) showToast("חסר שם לאירוע");
            else if (g == null) showToast("התאריך לא תקין. בוחרים תאריך");
            else if (minute == -2) showToast("השעה לא תקינה. בוחרים שעה");
            else {
                long day = HebrewDate.rata(g[0], g[1], g[2]);
                if (old == null) ce.add(t, day, minute);
                else {
                    old.title = t;
                    old.rd = day;
                    old.minute = minute;
                }
                calSave();
                calAnchor = day;
                render();
                return;
            }
            eventDialog(id, rd, d);
        });
        if (old != null) sh.danger("מחיקה", () -> {
            ce.remove(old.id);
            calSave();
            render();
        });
        sh.secondary("ביטול", null);
        sh.show();
    }

    // ---- family events ----

    private static final String[] REPEATS = {"לועזי", "עברי", "שניהם"};   // index + 1 = FamilyEvents.GREGORIAN / HEBREW / BOTH
    private static final String[] SUNSET = {"לפני השקיעה", "אחרי השקיעה"};   // index 1 = FamilyEvents.Event.afterSunset

    private static final class FamilyDraft {
        String name = "";
        int type = FamilyEvents.BIRTHDAY;
        String greg = "";
        boolean afterSunset;
        int repeat = FamilyEvents.BOTH;
    }

    /** The family event sheet was opened from the calendar day: closing it returns to the calendar, not to the family list. */
    private boolean familyFromCal;

    private void familyList() {
        familyFromCal = false;
        final FamilyEvents f = family();
        GlassSheet sh = schoolNewSheet("אירועים משפחתיים");
        if (sh == null) return;
        if (f.events.isEmpty()) sh.note("עוד לא נוספו אירועים. למשל יום הולדת: בוחרים תאריך מלא, והאירוע יופיע בלוח כל שנה, בתאריך הלועזי ובתאריך העברי.");
        for (FamilyEvents.Event e : f.events) {
            final String id = e.id;
            int[] g = e.gregorianOrigin(), h = e.hebrewDate();
            String sub = FamilyEvents.TYPES[e.type] + " · " + gregorianText(new int[]{g[0], g[1], g[2]}) + " · " + HebrewDate.full(h) + " · " + REPEATS[e.repeat - 1];
            sh.row(FamilyEvents.ICONS[e.type] + " " + e.name, sub, false, () -> familyEdit(id, null));
        }
        sh.primary("הוספת אירוע", () -> familyEdit(null, null));
        sh.secondary("סגירה", null);
        sh.show();
    }

    /** A row of options, one selected; {@code on} gets the index. */
    private LinearLayout optionRow(String[] labels, int selected, java.util.function.IntConsumer on) {
        final LinearLayout row = new LinearLayout(this);
        // Four or more options on a narrow screen: two rows of two, so no label is squeezed or wrapped.
        final boolean grid = labels.length > 3 && !wide();
        final LinearLayout[] lines = new LinearLayout[grid ? 2 : 1];
        if (grid) {
            row.setOrientation(LinearLayout.VERTICAL);
            for (int k = 0; k < 2; k++) { lines[k] = new LinearLayout(this); row.addView(lines[k]); }
        } else lines[0] = row;
        final int perLine = grid ? (labels.length + 1) / 2 : labels.length;
        final TextView[] chips = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int ii = i;
            chips[i] = schoolChip(labels[i], i == selected);
            chips[i].setTextSize(TypedValue.COMPLEX_UNIT_SP, labels.length > 3 && !grid ? 14 : 16);
            chips[i].setPadding(dp(labels.length > 3 ? 6 : 14), dp(wide() ? 2 : 6), dp(labels.length > 3 ? 6 : 14), dp(wide() ? 2 : 6));
            chips[i].setMinHeight(dp(wide() ? 34 : 40));
            chips[i].setSingleLine(true);
            chips[i].setOnClickListener(v -> {
                for (int j = 0; j < chips.length; j++) {
                    boolean sel = j == ii;
                    chips[j].setTextColor(sel ? Color.WHITE : pal.text);
                    chips[j].setBackground(sel ? Glass.accentPill(pal, dp(20), density()) : Glass.chip(pal, dp(20), density()));
                }
                on.accept(ii);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % perLine > 0) lp.setMarginStart(dp(6));
            if (grid && i >= perLine) lp.topMargin = dp(6);
            lines[i / perLine].addView(chips[i], lp);
        }
        return row;
    }

    private void familyEdit(String id, FamilyDraft draft) {
        final FamilyEvents f = family();
        final FamilyEvents.Event old = id == null ? null : f.get(id);
        final FamilyDraft d = draft != null ? draft : new FamilyDraft();
        if (draft == null && old != null) {
            d.name = old.name;
            d.type = old.type;
            d.repeat = old.repeat;
            // An old event entered by a Hebrew date is shown (and saved) by its Gregorian date, before sunset: the same Hebrew date.
            int[] g = old.gregorianOrigin();
            d.greg = gregorianText(new int[]{g[0], g[1], g[2]});
            d.afterSunset = !old.hebrewOrigin && old.afterSunset;
        }
        final boolean fromCal = familyFromCal;
        GlassSheet sh = schoolNewSheet(old == null ? "אירוע משפחתי חדש" : "עריכת אירוע משפחתי");
        if (sh == null) return;
        final EditText name = schoolField("למשל: יום הולדת סבתא", d.name);
        sh.add(name);
        final java.util.List<EditText> fields = new java.util.ArrayList<>();
        fields.add(name);
        sh.section("סוג");
        sh.add(optionRow(FamilyEvents.TYPES, d.type, i -> d.type = i));
        sh.section("התאריך המקורי (לועזי)");
        final EditText greg = schoolField("לחיצה לבחירת תאריך", d.greg);
        greg.setTextDirection(View.TEXT_DIRECTION_LTR);
        datePickerField(greg, calToday());
        final TextView preview = Views.text(this, "", 13, pal.sub, false);
        // The Hebrew date follows the date and the sunset choice.
        final Runnable showHebrew = () -> {
            int[] g = parseGregorian(greg.getText().toString());
            preview.setText(g == null ? "" : "התאריך העברי: " + HebrewDate.full(HebrewDate.hebrew(HebrewDate.rata(g[0], g[1], g[2]) + (d.afterSunset ? 1 : 0))));
        };
        final LinearLayout gBox = new LinearLayout(this);
        gBox.setOrientation(LinearLayout.VERTICAL);
        if (wide()) {
            // Wide: the date and its Hebrew date side by side, so the whole form fits without scrolling.
            gBox.setOrientation(LinearLayout.HORIZONTAL);
            gBox.setGravity(Gravity.CENTER_VERTICAL);
            gBox.addView(greg, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, -2, 1);
            plp.setMarginStart(dp(12));
            gBox.addView(preview, plp);
        } else {
            gBox.addView(greg);
            gBox.addView(preview);
        }
        greg.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int n) { }
            @Override public void afterTextChanged(android.text.Editable e) { showHebrew.run(); }
        });
        fields.add(greg);
        // Wide screens are short: tighter fields, so that the whole form and its buttons are visible without scrolling.
        if (wide()) for (EditText fe : fields) fe.setPadding(dp(14), dp(4), dp(14), dp(4));
        sh.add(gBox);
        sh.section("מתי באותו יום (קובע את התאריך העברי)");
        sh.add(optionRow(SUNSET, d.afterSunset ? 1 : 0, i -> {
            d.afterSunset = i == 1;
            showHebrew.run();
        }));
        sh.section("חוזר בכל שנה לפי התאריך");
        sh.add(optionRow(REPEATS, d.repeat - 1, i -> d.repeat = i + 1));
        if (!wide()) sh.note("בחירה ב״שניהם״ מוסיפה את האירוע ללוח גם בתאריך הלועזי וגם בתאריך העברי, בעבר ובעתיד.");
        final Runnable keep = () -> {
            d.name = name.getText().toString();
            d.greg = greg.getText().toString();
        };
        sh.primary("שמירה", () -> {
            keep.run();
            String nm = d.name.trim();
            int y = 0, m = 0, dd = 0;
            String err = null;
            if (nm.isEmpty()) err = "חסר שם לאירוע";
            else {
                int[] g = parseGregorian(d.greg);
                if (g == null) err = "התאריך לא תקין. בוחרים תאריך";
                else { y = g[0]; m = g[1]; dd = g[2]; }
            }
            if (err != null) {
                showToast(err);
                familyEdit(id, d);
                return;
            }
            if (old == null) f.add(nm, d.type, false, y, m, dd, d.repeat).afterSunset = d.afterSunset;
            else {
                old.name = nm;
                old.type = d.type;
                old.hebrewOrigin = false;
                old.y = y;
                old.m = m;
                old.d = dd;
                old.repeat = d.repeat;
                old.afterSunset = d.afterSunset;
            }
            calSave();
            render();
            if (!fromCal) familyList();
        });
        if (old != null) sh.danger("מחיקה", () -> {
            f.remove(old.id);
            calSave();
            render();
            if (!fromCal) familyList();
        });
        sh.secondary(fromCal ? "ביטול" : "חזרה", () -> { if (!fromCal) familyList(); });
        sh.show();
        // the preview of the Hebrew date of a Gregorian one
        greg.setText(greg.getText());
    }

    /** One step in the units of the shown view (-1 / +1): the arrows and the swipe. */
    private void calMove(int step) {
        calAnchor = CalendarScreen.step(calDayOnce ? CalendarScreen.DAY : store.calendarView, calAnchor, step);
        slideWithin(Integer.compare(step, 0), this::render);
    }

    /** A swipe on the school menu (view or edit mode) moves a day: right is the later day, as in the tab row. The ends do not wrap. */
    private void schoolMove(int step) {
        int was = Math.max(0, Math.min(SchoolMenu.DAYS.length - 1, schoolDay));
        int to = was + step;
        if (to < 0 || to >= SchoolMenu.DAYS.length) return;
        schoolDay = to;
        slideWithin(step, this::render);
    }

    private float swipeX, swipeY;
    private boolean swipeTrack;

    /** A horizontal swipe on the calendar (and the school menu) pages it: a swipe to the right is the next day / week / month, to the left the previous. */
    private int calSwipe(android.view.MotionEvent e) {
        int a = e.getActionMasked();
        if (a == android.view.MotionEvent.ACTION_DOWN) {
            swipeTrack = (calendarOpen && !calListOpen || schoolOpen) && saver == null && (schoolSheet == null || !schoolSheet.isShowing());
            swipeX = e.getRawX();
            swipeY = e.getRawY();
        } else if (a == android.view.MotionEvent.ACTION_CANCEL || e.getPointerCount() > 1) {
            swipeTrack = false;
        } else if (a == android.view.MotionEvent.ACTION_UP && swipeTrack) {
            swipeTrack = false;
            float dx = e.getRawX() - swipeX, dy = e.getRawY() - swipeY;
            if (Math.abs(dx) > dp(90) && Math.abs(dx) > 2 * Math.abs(dy) && (calendarOpen && !calListOpen || schoolOpen)) return dx > 0 ? 1 : -1;
        }
        return 0;
    }

    private void buildCalendar() {
        CalendarScreen.build(this, pal, content, calDayOnce ? CalendarScreen.DAY : store.calendarView, calAnchor, calToday(), wide(), calListOpen, new CalendarScreen.Host() {
            @Override public void back() { closeCalendar(); }
            @Override public void setView(int view) {
                int from = calDayOnce ? CalendarScreen.DAY : store.calendarView;
                boolean wasList = calListOpen;
                calDayOnce = false;
                calListOpen = false;
                store.calendarView = view;
                store.save();
                slideWithin(wasList ? -1 : Integer.compare(view, from), MainActivity.this::render);   // day -> week -> month: left; back: right
            }
            @Override public void move(int step) { calMove(step); }
            @Override public void today() {
                long was = calAnchor;
                calAnchor = calToday();
                slideWithin(Long.compare(calAnchor, was), MainActivity.this::render);
            }
            @Override public void openDay(long rd) {
                int from = calDayOnce ? CalendarScreen.DAY : store.calendarView;   // the same move as the day button
                calListOpen = false;
                calAnchor = rd;
                calDayOnce = true;   // shown once, not saved as the chosen view
                slideWithin(Integer.compare(CalendarScreen.DAY, from), MainActivity.this::render);
            }
            @Override public List<CalendarEvents.Event> eventsOn(long rd) { return calEvents().on(rd); }
            @Override public List<FamilyEvents.Occurrence> familyOn(long rd) { return family().on(rd); }
            @Override public void addEvent(long rd) { eventDialog(null, rd, null); }
            @Override public void editEvent(String id) {
                CalendarEvents.Event e = calEvents().get(id);
                if (e != null) eventDialog(id, e.rd, null);
            }
            @Override public void editFamily(String id) {
                if (family().get(id) == null) return;
                familyFromCal = true;
                familyEdit(id, null);
            }
            @Override public void openFamily() { familyList(); }
            @Override public void toggleList() {
                slideWithin(calListOpen ? -1 : 1, () -> {
                    calListOpen = !calListOpen;
                    render();
                });
            }
            @Override public List<CalendarAgenda.Row> agenda() { return CalendarAgenda.build(calToday(), calEvents(), family()); }
        });
    }

    // ---------------- school menu ----------------

    private SchoolMenu menu;
    private boolean schoolOpen, schoolEdit;
    // ---------------- games tray and Falquarium ----------------
    private boolean trayOpen, gameOpen, alertActive;
    private AquaView aquaView;          // one view and one game for the whole run of the app
    private AquaSound aquaSound;
    private GameZoom gameFrame;         // the full-screen frame on the decor, while the game is open
    private View trayGameIcon;          // the game's icon in the tray now on screen (the zoom starts and ends there)

    private void openTray() {
        trayOpen = true;
        gameOpen = false;
        slide(1, this::render);
    }

    private void closeTray() {
        trayOpen = false;
        slide(-1, this::render);
    }

    /** The game opens over everything, full screen, growing out of its icon like an app on a phone. */
    void openGame() {
        if (gameOpen) return;
        gameOpen = true;
        if (aquaSound == null) aquaSound = new AquaSound();
        if (aquaView == null) aquaView = newGameView();
        aquaView.setSave(gameLoad());
        if (aquaView.getParent() instanceof ViewGroup) ((ViewGroup) aquaView.getParent()).removeView(aquaView);
        gameFrame = new GameZoom(this, new AquaView.Icon());
        gameFrame.addView(aquaView, new FrameLayout.LayoutParams(-1, -1));
        ((ViewGroup) getWindow().getDecorView()).addView(gameFrame, new FrameLayout.LayoutParams(-1, -1));
        alertToFront();
        gameFrame.open(trayIconRect());
        gameRun();
    }

    /** Back to the tray: the game shrinks into its icon (looked up again, the tray may have been rebuilt). */
    void closeGame() {
        if (!gameOpen) return;
        gameOpen = false;
        if (aquaView != null) {
            aquaView.pause();
            gameSave(aquaView.save());
        }
        if (aquaSound != null) aquaSound.release();
        final GameZoom f = gameFrame;
        gameFrame = null;
        if (f == null) return;
        f.close(trayIconRect(), () -> {
            if (f.getParent() instanceof ViewGroup) ((ViewGroup) f.getParent()).removeView(f);
            f.removeAllViews();
        });
        render();
    }

    /** At once, without the zoom (the saver, the dashboard rebuilt): the progress is saved first. */
    private void removeGame() {
        if (gameOpen && aquaView != null) {
            aquaView.pause();
            gameSave(aquaView.save());
        }
        gameOpen = false;
        if (aquaSound != null) aquaSound.release();
        if (gameFrame != null) {
            if (gameFrame.getParent() instanceof ViewGroup) ((ViewGroup) gameFrame.getParent()).removeView(gameFrame);
            gameFrame.removeAllViews();
            gameFrame = null;
        }
    }

    /** The icon's place on the screen, or null when it is not shown (the zoom then grows from the middle). */
    private android.graphics.RectF trayIconRect() {
        View v = trayGameIcon;
        if (v == null || !v.isAttachedToWindow() || v.getWidth() == 0) return null;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return new android.graphics.RectF(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight());
    }

    private AquaView newGameView() {
        return new AquaView(this, new AquaView.Host() {
            @Override public void sfx(int kind) {
                if (aquaSound != null) aquaSound.play(kind);
            }

            @Override public boolean dark() {
                return gameDark();
            }

            @Override public void exit() {
                closeGame();
            }

            @Override public void save(AquaSave sv) {
                gameSave(sv);
            }

            @Override public boolean soundOn() {
                return store.gameSound;
            }

            @Override public void setSound(boolean on) {
                store.gameSound = on;
                store.save();
                gameRun();
            }

            @Override public boolean musicOn() {
                return store.gameMusic;
            }

            @Override public void setMusic(boolean on) {
                store.gameMusic = on;
                store.save();
                gameRun();
            }
        });
    }

    /** The game's progress has its own prefs file: it is not part of the settings backup. */
    private AquaSave gameLoad() {
        return AquaSave.parse(getSharedPreferences(AquaSave.PREFS, MODE_PRIVATE).getString(AquaSave.KEY, null));
    }

    private void gameSave(AquaSave sv) {
        if (sv == null) return;
        getSharedPreferences(AquaSave.PREFS, MODE_PRIVATE).edit().putString(AquaSave.KEY, sv.toJson()).apply();
    }

    /** Runs or pauses the tank and the sound: paused off the game, when not resumed, in quiet hours and during an alert. */
    private void gameRun() {
        if (aquaSound != null) {
            aquaSound.muted = !store.gameSound || quiet || alertActive;
            aquaSound.music(store.gameMusic && gameOpen && resumed && !quiet && !alertActive);
        }
        if (aquaView == null) return;
        if (gameOpen && resumed && !quiet && !alertActive) aquaView.resume();
        else aquaView.pause();
    }

    /** A header like the school menu's: back on the right and the title. */
    private LinearLayout gameHeader(String titleText, String backDesc, Runnable back) {
        int bh = dp(wide() ? 52 : 46);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Glass.card(pal, dp(26), density()));
        ImageView bi = Views.icon(this, "back", 24, pal.text);
        bi.setScaleX(-1f);
        b.addView(bi, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        b.setContentDescription(backDesc);
        b.setOnClickListener(v -> back.run());
        head.addView(b, new LinearLayout.LayoutParams(bh, bh));
        TextView title = Views.text(this, titleText, wide() ? 26 : 21, pal.text, true);
        title.setPadding(dp(14), 0, dp(8), 0);
        shadow(title);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        return head;
    }

    /** The apps tray: like an app drawer, a grid of round-cornered icons with their names (settings, calendar, school menu, the game). */
    private void buildTray() {
        content.addView(gameHeader("אפליקציות", "חזרה לדשבורד", this::closeTray), new LinearLayout.LayoutParams(-1, -2));
        FrameLayout panel = new FrameLayout(this);
        panel.setBackground(Glass.card(pal, dp(26), density()));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, 0, 1);
        plp.topMargin = dp(12);
        content.addView(panel, plp);
        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(wide() ? 8 : 4);
        grid.setPadding(dp(18), dp(22), dp(18), dp(18));
        panel.addView(grid, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        grid.addView(trayApp("הגדרות", appIcon("gear", 0xFF8E9BAE, 0xFF4F5B6D), false, this::openSettings));
        grid.addView(trayApp("לוח שנה", appIcon("calendar", 0xFFFF8A65, 0xFFE0463A), false, this::openCalendar));
        grid.addView(trayApp("תפריט בית ספר", appIcon("dining", 0xFF7BD389, 0xFF2E9E5B), false, this::openSchool));
        grid.addView(trayApp("Falquarium", new AquaView.Icon(), true, this::openGame));
    }

    /** A tray icon: a rounded gradient square with a white glyph, like the game's. */
    private int trayIconPx() {
        return dp(wide() ? 70 : 60);
    }

    private android.graphics.drawable.Drawable appIcon(String glyph, int top, int bottom) {
        final android.graphics.drawable.Drawable g = getResources().getDrawable(Views.iconRes(this, glyph)).mutate();
        g.setTint(Color.WHITE);
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r = new android.graphics.RectF();
            @Override public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                r.set(b);
                float s = Math.min(b.width(), b.height());
                p.setShader(new android.graphics.LinearGradient(0, b.top, 0, b.bottom, top, bottom, android.graphics.Shader.TileMode.CLAMP));
                c.drawRoundRect(r, s * 0.24f, s * 0.24f, p);
                int in = Math.round(s * 0.15f);   // the glyph takes most of the tile
                g.setBounds(b.left + in, b.top + in, b.right - in, b.bottom - in);
                g.draw(c);
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    /** The "calendar" button, next to the school menu one. */
    private View calendarPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(10), 0, dp(10), 0);
        pill.setBackground(Glass.chip(pal, dp(22), density()));
        pill.setContentDescription("לוח שנה עברי ולועזי");
        pill.addView(Views.icon(this, "calendar", 18, pal.sub));
        TextView label = Views.text(this, "לוח שנה", 14, pal.text, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(6));
        pill.addView(label, lp);
        pill.setOnClickListener(v -> {
            if (!editMode) openCalendar();
        });
        return pill;
    }

    /** The "school menu" button in the quick-actions card. */
    private View schoolPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), 0, dp(12), 0);
        pill.setBackground(Glass.chip(pal, dp(22), density()));
        pill.setContentDescription("תפריט בית ספר, התפריט השבועי של הילדים");
        pill.addView(Views.icon(this, "dining", 18, pal.sub));
        TextView label = Views.text(this, "תפריט בית ספר", 14, pal.text, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(8));
        pill.addView(label, lp);
        pill.setOnClickListener(v -> {
            if (!editMode) openSchool();
        });
        return pill;
    }

    /** The apps button of the quick actions card. */
    private View appsPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), 0, dp(12), 0);
        pill.setBackground(Glass.chip(pal, dp(22), density()));
        pill.setContentDescription("אפליקציות: הגדרות, לוח שנה, תפריט בית ספר ומשחק");
        pill.addView(Views.icon(this, "apps", 18, pal.sub));
        TextView label = Views.text(this, "אפליקציות", 14, pal.text, true);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(8));
        pill.addView(label, lp);
        pill.setOnClickListener(v -> {
            if (!editMode) openTray();
        });
        return pill;
    }

    private View trayApp(String name, android.graphics.drawable.Drawable icon, boolean isGame, Runnable open) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(4), dp(8), dp(4), dp(8));
        int size = trayIconPx();
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon);
        iv.setElevation(dp(6));
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getWidth() * 0.24f);
            }
        });
        cell.addView(iv, new LinearLayout.LayoutParams(size, size));
        if (isGame) trayGameIcon = iv;
        TextView label = Views.text(this, name, 13, pal.text, true);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setMaxWidth(size + dp(16));   // a long name wraps under its icon instead of widening the column
        shadow(label);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.topMargin = dp(6);
        cell.addView(label, llp);
        cell.setContentDescription(name);
        cell.setOnClickListener(v -> {
            if (!gameOpen && !editMode) open.run();   // the zoom itself is the press feedback
        });
        return cell;
    }

    /** Dark water for the lantern fish: between sunset and sunrise by the tablet clock. */
    private boolean gameDark() {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        if (ScreenSaver.fixedNow >= 0) c.setTimeInMillis(ScreenSaver.fixedNow);
        int hr = c.get(java.util.Calendar.HOUR_OF_DAY);
        return hr >= 19 || hr < 6;
    }

    private int schoolDay;
    private GlassSheet schoolSheet;

    private SchoolMenu school() {
        if (menu == null) menu = SchoolMenu.fromJson(store.schoolMenu);
        return menu;
    }

    private void schoolSave() {
        store.schoolMenu = school().toJson();
        store.save();
    }

    /** The day tab to open on: today, or the next school day from the afternoon on. */
    private int schoolToday() {
        java.util.Calendar c = java.util.Calendar.getInstance(Shabbat.TZ, Locale.US);
        if (ScreenSaver.fixedNow >= 0) c.setTimeInMillis(ScreenSaver.fixedNow);   // fixed clock of the screenshot renders
        return SchoolMenu.defaultDay(c.get(java.util.Calendar.DAY_OF_WEEK), c.get(java.util.Calendar.HOUR_OF_DAY));
    }

    private void openSchool() {
        schoolOpen = true;
        schoolEdit = false;
        schoolDay = schoolToday();
        slide(1, this::render);
    }

    private void closeSchool() {
        if (schoolSheet != null) schoolSheet.dismiss();
        schoolSheet = null;
        schoolOpen = false;
        schoolEdit = false;
        slide(-1, this::render);
    }

    /** A new popup over the school screen (closing any open one); null when the main screen is not showing. */
    private GlassSheet schoolNewSheet(String title) {
        if (schoolSheet != null) schoolSheet.dismiss();
        schoolSheet = null;
        if (root == null || !onMain) return null;
        schoolSheet = new GlassSheet(this, pal, root, title);
        return schoolSheet;
    }

    /** A button in the header: kind 0 = glass, 1 = accent, 2 = glass with red text. */
    private TextView schoolBtn(String text, int kind, Runnable act) {
        TextView b = Views.text(this, text, wide() ? 16 : 15, kind == 1 ? Color.WHITE : kind == 2 ? pal.error : pal.text, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(wide() ? 20 : 14), 0, dp(wide() ? 20 : 14), 0);
        b.setBackground(kind == 1 ? Glass.accentPill(pal, dp(26), density()) : Glass.chip(pal, dp(26), density()));
        b.setOnClickListener(v -> act.run());
        return b;
    }

    private void buildSchool() {
        final SchoolMenu m = school();
        final boolean wide = wide();
        final int day = Math.max(0, Math.min(SchoolMenu.DAYS.length - 1, schoolDay));
        int bh = dp(wide ? 52 : 46);

        // Header: back, title, and on the left the edit switch (family and clear-week buttons in edit mode).
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(this);
        back.setBackground(Glass.card(pal, dp(26), density()));
        ImageView bi = Views.icon(this, "back", 24, pal.text);
        bi.setScaleX(-1f);
        back.addView(bi, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        back.setContentDescription("חזרה לדשבורד");
        back.setOnClickListener(v -> closeSchool());
        head.addView(back, new LinearLayout.LayoutParams(bh, bh));
        TextView title = Views.text(this, "תפריט בית ספר", wide ? 26 : 21, pal.text, true);
        title.setPadding(dp(14), 0, dp(8), 0);
        shadow(title);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout actions = head;
        if (schoolEdit && !wide) {
            actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
        }
        if (schoolEdit) {
            TextView fam = schoolBtn("ניהול משפחה", 0, this::schoolFamily);
            actions.addView(fam, new LinearLayout.LayoutParams(-2, bh));
            TextView cpy = schoolBtn(wide ? "העתק משבוע קודם" : "משבוע קודם", 0, this::schoolCopyPrev);
            LinearLayout.LayoutParams cplp = new LinearLayout.LayoutParams(-2, bh);
            cplp.setMarginStart(dp(8));
            actions.addView(cpy, cplp);
            TextView clr = schoolBtn("נקה שבוע", 2, this::schoolClearWeek);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, bh);
            clp.setMarginStart(dp(8));
            actions.addView(clr, clp);
        }
        TextView mode = schoolBtn(schoolEdit ? "סיום" : "עריכה", schoolEdit ? 1 : 0, () -> {
            schoolEdit = !schoolEdit;
            render();
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, bh);
        if (schoolEdit && (wide || actions != head)) mlp.setMarginStart(dp(8));
        View modeView = mode;
        if (!schoolEdit) {   // outside edit mode: a pencil icon instead of the word
            FrameLayout pen = new FrameLayout(this);
            pen.setBackground(Glass.chip(pal, dp(26), density()));
            ImageView pi = Views.icon(this, "pencil", 24, pal.text);
            pen.addView(pi, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            pen.setContentDescription("עריכה");
            pen.setOnClickListener(v -> {
                schoolEdit = true;
                render();
            });
            modeView = pen;
            mlp = new LinearLayout.LayoutParams(bh, bh);
        }
        if (schoolEdit && !wide) mlp = new LinearLayout.LayoutParams(-2, bh);   // narrow edit mode: no extra margin, as before
        head.addView(modeView, mlp);
        content.addView(head, new LinearLayout.LayoutParams(-1, -2));
        if (actions != head) {
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
            alp.topMargin = dp(8);
            content.addView(actions, alp);
        }

        // Day tabs, Sunday on the right.
        LinearLayout tabs = new LinearLayout(this);
        for (int d = 0; d < SchoolMenu.DAYS.length; d++) {
            final int dd = d;
            boolean sel = d == day;
            FrameLayout tab = new FrameLayout(this);
            tab.setBackground(sel ? Glass.accentPill(pal, dp(24), density()) : Glass.chip(pal, dp(24), density()));
            TextView t = Views.text(this, SchoolMenu.DAYS[d], wide ? 18 : 15, sel ? Color.WHITE : pal.text, true);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            tab.addView(t, new FrameLayout.LayoutParams(-1, -1));
            if (m.anyone(d) && m.missing(d) > 0) {
                View dot = new View(this);
                dot.setBackground(Views.shape(sel ? Color.WHITE : pal.error, 0, 0, dp(5)));
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(9), dp(9), Gravity.TOP | Gravity.END);
                dlp.setMargins(dp(8), dp(7), dp(10), 0);
                tab.addView(dot, dlp);
                tab.setContentDescription(SchoolMenu.DAYS[d] + ", יש ארוחות שלא מולאו");
            }
            tab.setOnClickListener(v -> {
                int was = schoolDay;
                schoolDay = dd;
                slideWithin(Integer.compare(dd, was), this::render);   // a later day is further to the left in the tab row
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(wide ? 46 : 42), 1);
            if (d > 0) tlp.setMarginStart(dp(wide ? 8 : 5));
            tabs.addView(tab, tlp);
        }
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(-1, -2);
        tabsLp.topMargin = dp(10);
        content.addView(tabs, tabsLp);

        // The children of the chosen day.
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, 0, 1);
        bodyLp.topMargin = dp(10);
        if (m.children.isEmpty()) {
            LinearLayout empty = glassCard();
            empty.setGravity(Gravity.CENTER);
            TextView t1 = Views.text(this, "עוד לא נוספו ילדים", 22, pal.text, true);
            shadow(t1);
            t1.setGravity(Gravity.CENTER);
            empty.addView(t1);
            TextView t2 = Views.text(this, schoolEdit ? "לחצו על ״ניהול משפחה״ כדי להוסיף את הילדים"
                    : "לחצו על ״עריכה״ ואז על ״ניהול משפחה״ כדי להוסיף את הילדים", 16, pal.sub, false);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, dp(6), 0, 0);
            empty.addView(t2);
            content.addView(empty, bodyLp);
            return;
        }
        final int sp = wide ? schoolFontSp(m, day) : 17;
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        box.setBaselineAligned(false);
        for (int i = 0; i < m.children.size(); i++) {
            LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) {
                if (wide) lp.setMarginStart(dp(12));
                else lp.topMargin = dp(10);
            }
            box.addView(schoolChildCard(m.children.get(i), day, wide, sp), lp);
        }
        sv.addView(box, new ViewGroup.LayoutParams(-1, -2));
        content.addView(sv, bodyLp);
    }

    /** One child on the chosen day: a card with his or her meals. */
    private View schoolChildCard(SchoolMenu.Child ch, int day, boolean wide, int sp) {
        LinearLayout card = glassCard();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView nm = Views.text(this, ch.name, wide ? 22 : 20, pal.text, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        shadow(nm);
        card.addView(nm, new LinearLayout.LayoutParams(-1, -2));
        if (!ch.attends(day)) {
            TextView none = Views.text(this, ch.days[day] ? "אין ארוחות ביום הזה" : "אין לימודים ביום הזה", 16, pal.sub, false);
            none.setGravity(Gravity.CENTER);
            card.addView(none, new LinearLayout.LayoutParams(-1, wide ? 0 : dp(56), wide ? 1 : 0));
            return card;
        }
        for (int mi = 0; mi < SchoolMenu.MEALS.length; mi++) {
            if (!ch.has(day, mi)) continue;
            // Tall meals get more of the card, so a long cell is not cut next to a short one.
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, wide ? 0 : -2, wide ? 1f + schoolLines(school().cell(ch.id, day, mi), sp) : 0);
            lp.topMargin = dp(8);
            card.addView(schoolMealBox(ch, day, mi, sp), lp);
        }
        return card;
    }

    /** Width of one child card (dp) on the wide screen, for estimating how many lines an item takes. */
    private int schoolCardWidthDp(int children) {
        int n = Math.max(1, children);
        return (getResources().getConfiguration().screenWidthDp - 28 - 12 * (n - 1)) / n - 52;
    }

    /** Lines a cell takes at this text size: one per item, more for an item that wraps; an empty or "no need" cell takes one. */
    private int schoolLines(SchoolMenu.Cell cell, int sp) {
        if (cell == null || cell.off || cell.items.isEmpty()) return 1;
        int perLine = Math.max(8, Math.round(schoolCardWidthDp(school().children.size()) / (sp * 0.5f)));
        int n = 0;
        for (String it : cell.items) n += Math.max(1, (it.length() + perLine - 1) / perLine);
        return n;
    }

    /** The biggest text size at which the fullest child of the day still fits in its card without scrolling (wide screen). */
    private int schoolFontSp(SchoolMenu m, int day) {
        int[] sizes = {19, 17, 15, 13};
        // Height the meal boxes share in a card: the area minus the header, tabs, card name and paddings (see the screenshots).
        float avail = getResources().getConfiguration().screenHeightDp - 30 - 52 - 46 - 20 - 24 - 30 - 16 - 2 * 36;
        for (int sp : sizes) {
            boolean fits = true;
            for (SchoolMenu.Child ch : m.children) {
                int lines = 0;
                for (int mi = 0; mi < SchoolMenu.MEALS.length; mi++) if (ch.has(day, mi)) lines += schoolLines(m.cell(ch.id, day, mi), sp);
                if (lines * sp * 1.55f > avail) fits = false;
            }
            if (fits) return sp;
        }
        return sizes[sizes.length - 1];
    }

    private View schoolMealBox(SchoolMenu.Child ch, int day, int mi, int sp) {
        LinearLayout box = column();
        box.setPadding(dp(12), dp(8), dp(12), dp(10));
        android.graphics.drawable.GradientDrawable bg = Glass.chip(pal, dp(14), density());
        if (schoolEdit) bg.setStroke(dp(1.5f), pal.accent);
        box.setBackground(bg);
        TextView lb = Views.text(this, SchoolMenu.MEALS[mi], 13, pal.sub, true);
        lb.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        box.addView(lb, new LinearLayout.LayoutParams(-1, -2));
        SchoolMenu.Cell cell = school().cell(ch.id, day, mi);
        if (cell == null) {
            TextView h = Views.text(this, schoolEdit ? "+ הוסיפו" : "לא מולא", 17, schoolEdit ? pal.accent : pal.sub, true);
            h.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            h.setPadding(0, dp(4), 0, 0);
            box.addView(h, new LinearLayout.LayoutParams(-1, -2));
        } else if (cell.off) {
            TextView h = Views.text(this, "אין צורך", 18, pal.sub, true);
            h.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            h.setPadding(0, dp(4), 0, 0);
            box.addView(h, new LinearLayout.LayoutParams(-1, -2));
        } else {
            for (String it : cell.items) {
                TextView t = Views.text(this, it, sp, pal.text, false);
                t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                t.setPadding(0, dp(3), 0, 0);
                shadow(t);
                box.addView(t, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        if (schoolEdit) {
            final String cid = ch.id;
            box.setOnClickListener(v -> schoolEditCell(cid, day, mi));
            box.setContentDescription(ch.name + ", " + SchoolMenu.MEALS[mi] + ", " + SchoolMenu.DAYS[day] + ". לחיצה לעריכה");
        }
        return box;
    }

    private EditText schoolField(String hint, String value) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        e.setTextColor(pal.text);
        e.setHintTextColor(pal.sub);
        e.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        e.setBackground(Glass.chip(pal, dp(14), density()));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        return e;
    }

    private TextView schoolChip(String text, boolean selected) {
        TextView c = Views.text(this, text, 16, selected ? Color.WHITE : pal.text, true);
        c.setGravity(Gravity.CENTER);
        c.setMinHeight(dp(40));
        c.setPadding(dp(14), dp(6), dp(14), dp(6));
        c.setBackground(selected ? Glass.accentPill(pal, dp(20), density()) : Glass.chip(pal, dp(20), density()));
        return c;
    }

    /** One meal of one child on one day: pick from the items used before, add a new one, or mark "nothing to prepare". */
    private void schoolEditCell(String childId, int day, int mi) {
        final SchoolMenu m = school();
        final SchoolMenu.Child ch = m.child(childId);
        if (ch == null) return;
        SchoolMenu.Cell src = m.cell(childId, day, mi);
        final SchoolMenu.Cell cell = src == null ? new SchoolMenu.Cell() : src.copy();
        for (String it : cell.items) m.know(it);   // an item that fell off the list stays visible while it is selected
        GlassSheet sh = schoolNewSheet(ch.name + " · " + SchoolMenu.MEALS[mi]);
        if (sh == null) return;
        sh.note("יום " + SchoolMenu.DAYS[day]);

        final EditText in = schoolField("פריט חדש, למשל: פיתה עם גבינה", "");
        final Flow chips = new Flow(this, dp(8));
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            chips.removeAllViews();
            for (String it : new ArrayList<>(m.recent)) {
                TextView c = schoolChip(it, cell.items.contains(it));
                c.setOnClickListener(v -> {
                    if (!cell.items.remove(it)) cell.items.add(it);
                    fill[0].run();
                });
                c.setOnLongClickListener(v -> {
                    if (cell.items.contains(it)) return true;   // a selected item cannot be deleted from the list
                    m.recent.remove(it);
                    fill[0].run();
                    return true;
                });
                chips.addView(c);
            }
        };
        final Runnable addTyped = () -> {
            String t = in.getText().toString().trim();
            if (t.isEmpty()) return;
            m.touch(t);
            if (!cell.items.contains(t)) cell.items.add(t);
            in.setText("");
            fill[0].run();
        };
        in.setOnEditorActionListener((v, a, e) -> {
            addTyped.run();
            return true;
        });
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(in, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = schoolChip("הוספה", true);
        add.setOnClickListener(v -> addTyped.run());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.setMarginStart(dp(8));
        row.addView(add, alp);
        sh.add(row);
        sh.section("פריטים מהרשימה (לחיצה בוחרת, לחיצה ארוכה מוחקת מהרשימה)");
        fill[0].run();
        sh.add(chips);
        sh.check("אין צורך", "לא מכינים ארוחה ביום הזה", null, cell.off, v -> cell.off = v);
        sh.primary("שמירה", () -> {
            String t = in.getText().toString().trim();
            if (!t.isEmpty()) {
                m.touch(t);
                if (!cell.items.contains(t)) cell.items.add(t);
            }
            if (cell.off) cell.items.clear();
            for (int i = cell.items.size() - 1; i >= 0; i--) m.touch(cell.items.get(i));   // the first one ends up first on the list
            m.put(childId, day, mi, cell);
            schoolSave();
            render();
        });
        sh.secondary("ביטול", null);
        sh.show();
    }

    /** Fills the week from the one that was cleared last (asks first when this week already has something). */
    private void schoolCopyPrev() {
        final SchoolMenu m = school();
        if (!m.hasPrev()) {
            showToast("אין עדיין שבוע קודם. הוא נשמר כשמנקים שבוע שיש בו תפריט");
            return;
        }
        Runnable copy = () -> {
            int n = m.copyFromPrev();
            schoolSave();
            render();
            showToast(n == 0 ? "אין מה להעתיק: הילדים והארוחות השתנו" : "הועתקו " + n + " ארוחות מהשבוע הקודם");
        };
        if (m.weekEmpty()) copy.run();
        else schoolConfirm("העתקה משבוע קודם", "התפריט של השבוע הנוכחי יוחלף בתפריט של השבוע הקודם.", "העתקה", copy, null);
    }

    private void schoolClearWeek() {
        schoolConfirm("ניקוי השבוע", "לנקות את התפריט של כל השבוע? הילדים ורשימת הפריטים נשארים, והתפריט נשמר כשבוע קודם.", "ניקוי", () -> {
            school().clearWeek();
            schoolSave();
            render();
        }, null);
    }

    private void schoolConfirm(String title, String text, String yes, Runnable act, Runnable cancel) {
        GlassSheet sh = schoolNewSheet(title);
        if (sh == null) return;
        sh.text(text);
        sh.danger(yes, act);
        sh.secondary("ביטול", cancel);
        sh.show();
    }

    /** The children: add, rename, reorder, remove; their meals and school days. */
    private void schoolFamily() {
        final SchoolMenu m = school();
        GlassSheet sh = schoolNewSheet("ניהול המשפחה");
        if (sh == null) return;
        if (m.children.isEmpty()) sh.note("עוד לא נוספו ילדים. הוסיפו את הילד הראשון.");
        for (SchoolMenu.Child c : m.children) {
            final String id = c.id;
            sh.row(c.name.isEmpty() ? "ללא שם" : c.name, SchoolMenu.mealsSummary(c.meals) + " · " + SchoolMenu.daysSummary(c.days),
                    false, () -> schoolChildEdit(id));
        }
        sh.primary("הוספת ילד", () -> schoolChildEdit(null));
        sh.secondary("סגירה", null);
        sh.show();
    }

    private void schoolChildEdit(String id) {
        final SchoolMenu m = school();
        final SchoolMenu.Child old = id == null ? null : m.child(id);
        final boolean isNew = old == null;
        final boolean[] meals = isNew ? new boolean[]{true, true} : old.meals.clone();
        final boolean[] days = isNew ? new boolean[]{true, true, true, true, true, false} : old.days.clone();
        GlassSheet sh = schoolNewSheet(isNew ? "ילד חדש" : "עריכת ילד");
        if (sh == null) return;
        final EditText name = schoolField("שם הילד", isNew ? "" : old.name);
        sh.add(name);
        sh.section("ארוחות");
        for (int mi = 0; mi < SchoolMenu.MEALS.length; mi++) {
            final int fm = mi;
            sh.check(SchoolMenu.MEALS[mi], null, null, meals[mi], v -> meals[fm] = v);
        }
        sh.section("ימי לימודים");
        LinearLayout strip = new LinearLayout(this);
        String[] letters = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳"};
        for (int d = 0; d < days.length; d++) {
            final int dd = d;
            final TextView t = schoolChip(letters[d], days[d]);
            t.setOnClickListener(v -> {
                days[dd] = !days[dd];
                t.setTextColor(days[dd] ? Color.WHITE : pal.text);
                t.setBackground(days[dd] ? Glass.accentPill(pal, dp(20), density()) : Glass.chip(pal, dp(20), density()));
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (d > 0) lp.setMarginStart(dp(6));
            strip.addView(t, lp);
        }
        sh.add(strip);

        // Applies the fields to the child (creating it when new); shared by save and the move buttons.
        final java.util.function.Supplier<SchoolMenu.Child> apply = () -> {
            SchoolMenu.Child c = old != null ? old : m.addChild("");
            String nm = name.getText().toString().trim();
            c.name = nm.isEmpty() ? "ילד" : nm;
            System.arraycopy(meals, 0, c.meals, 0, c.meals.length);
            System.arraycopy(days, 0, c.days, 0, c.days.length);
            return c;
        };
        if (!isNew && m.children.size() > 1) {
            sh.section("מקום במסך");
            LinearLayout mv = new LinearLayout(this);
            String[] lab = {"הזזה ימינה", "הזזה שמאלה"};
            int[] delta = {-1, 1};
            for (int k = 0; k < 2; k++) {
                final int dl = delta[k];
                TextView b = schoolChip(lab[k], false);
                b.setOnClickListener(v -> {
                    apply.get();
                    m.move(old.id, dl);
                    schoolSave();
                    render();
                    schoolChildEdit(old.id);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (k > 0) lp.setMarginStart(dp(8));
                mv.addView(b, lp);
            }
            sh.add(mv);
        }
        sh.primary("שמירה", () -> {
            apply.get();
            schoolSave();
            render();
            schoolFamily();
        });
        sh.secondary("ביטול", this::schoolFamily);
        if (!isNew) {
            sh.danger("מחיקה", () -> schoolConfirm("מחיקת ילד", "למחוק את " + old.name + " ואת כל התפריט שלו?", "מחיקה", () -> {
                m.removeChild(old.id);
                schoolSave();
                render();
                schoolFamily();
            }, this::schoolFamily));
        }
        sh.show();
    }

    // ---------------- rooms cache ----------------

    private void loadRoomCache() {
        try {
            JSONObject o = new JSONObject(prefs.getString("rooms", "{}"));
            JSONArray order = o.optJSONArray("order");
            JSONObject map = o.optJSONObject("map");
            if (order != null) for (int i = 0; i < order.length(); i++) rooms.order.add(order.getString(i));
            if (map != null) {
                JSONArray names = map.names();
                if (names != null) for (int i = 0; i < names.length(); i++) {
                    String k = names.getString(i);
                    rooms.byDevice.put(k, map.getString(k));
                }
            }
        } catch (Exception ignored) {
            rooms = new TuyaClient.Rooms();
        }
    }

    private void saveRoomCache() {
        try {
            JSONObject o = new JSONObject();
            o.put("order", new JSONArray(rooms.order));
            o.put("map", new JSONObject(rooms.byDevice));
            prefs.edit().putString("rooms", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ---------------- helpers ----------------

    /**
     * "Push" update without a server: while the dashboard is open it checks version.json every
     * {@link #UPDATE_CHECK_MS} and installs a newer build by itself. Skipped in edit mode and in settings,
     * and a build whose install failed or was cancelled is left alone for {@link #UPDATE_RETRY_MS}.
     */
    private void autoUpdate() {
        if (!onMain || editMode || schoolEdit || (trayOpen && !schoolOpen && !calendarOpen) || gameOpen || updating) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) return;
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("update_checked_at", 0) < UPDATE_CHECK_MS) return;
        prefs.edit().putLong("update_checked_at", now).apply();
        updating = true;
        // Own thread: a download must not hold up the device refreshes on bg.
        new Thread(() -> {
            try {
                JSONObject latest = Updater.latest();
                long code = latest.getLong("versionCode");
                if (code <= Updater.installedCode(this)) return;
                if (code == prefs.getLong("update_tried_code", 0)
                        && System.currentTimeMillis() - prefs.getLong("update_tried_at", 0) < UPDATE_RETRY_MS) return;
                prefs.edit().putLong("update_tried_code", code)
                        .putLong("update_tried_at", System.currentTimeMillis()).apply();
                String name = latest.optString("versionName", String.valueOf(code));
                ui.post(() -> { if (onMain && status != null) setStatus("מעדכן לגרסה " + name + "...", false); });
                Updater.downloadAndInstall(this, pct -> { });
            } catch (Exception ignored) {
                // Offline or no release yet: the next check tries again.
            } finally {
                ui.post(() -> updating = false);
            }
        }, "auto-update").start();
    }

    /** Checks version.json and, if a newer build exists, installs it (see {@link Updater}). */
    private void startUpdate(Button button, TextView status) {
        if (updating) {
            status.setTextColor(pal.sub);
            status.setText("עדכון כבר מתבצע ברקע...");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            status.setTextColor(pal.error);
            status.setText("פעם אחת צריך לאשר: במסך שנפתח מפעילים \"התרה מהמקור הזה\", חוזרים ולוחצים שוב.");
            leaveLock(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName())));
                } catch (ActivityNotFoundException ignored) {
                }
            });
            return;
        }
        button.setEnabled(false);
        updating = true;
        status.setTextColor(pal.sub);
        status.setText("בודק אם יש גרסה חדשה...");
        bg.execute(() -> {
            String msg;
            boolean error = false;
            try {
                JSONObject latest = Updater.latest();
                long code = latest.getLong("versionCode");
                if (code <= Updater.installedCode(this)) {
                    msg = "מותקנת הגרסה האחרונה.";
                } else {
                    String name = latest.optString("versionName", String.valueOf(code));
                    ui.post(() -> status.setText("מוריד את גרסה " + name + "..."));
                    Updater.downloadAndInstall(this, pct ->
                            ui.post(() -> status.setText("מוריד את גרסה " + name + "... " + pct + "%")));
                    msg = canRelaunch() ? "מתקין. האפליקציה תיסגר ותיפתח מחדש בעוד רגע."
                            : "מתקין. האפליקציה תיסגר בעוד רגע, ואז פותחים אותה מחדש.";
                }
            } catch (Exception e) {
                error = true;
                msg = "לא הצלחתי לעדכן כרגע. נסו שוב בעוד כמה דקות. (" + e.getMessage() + ")";
            }
            final String m = msg;
            final boolean err = error;
            ui.post(() -> {
                updating = false;
                button.setEnabled(true);
                status.setTextColor(err ? pal.error : pal.sub);
                status.setText(m);
            });
        });
    }

    /** The system screen for "display over other apps" (behind the admin code: it leaves the app). */
    private void openOverlayPermission() {
        leaveLock(() -> {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                android.widget.Toast.makeText(this, "לא ניתן לפתוח את מסך ההרשאה", android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Android lets the app reopen itself after an update only with "display over other apps". */
    private boolean canRelaunch() {
        return Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(this);
    }

    /** The log file and the crash handler, before anything else can fail; also used by the receivers. */
    static void startLog(android.content.Context ctx) {
        if (AppLog.ready()) return;
        AppLog.init(ctx.getFilesDir());
        AppLog.installCrashHandler();
        String v = "?";
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            v = pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception ignored) {
        }
        AppLog.i("app", "process start, version " + v + ", Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), "
                + Build.MANUFACTURER + " " + Build.MODEL);
    }

    private TextView logStatus;

    private void logSay(String msg, boolean error) {
        if (logStatus != null && logStatus.isAttachedToWindow()) {
            logStatus.setTextColor(error ? pal.error : pal.sub);
            logStatus.setText(msg);
            logStatus.setVisibility(View.VISIBLE);
        }
    }

    /** What is saved or shared: a short header (version, device, time) and the whole log. */
    private String logExport() {
        return "Smart Home log\nversion: " + installedVersion() + "\nAndroid " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), "
                + Build.MANUFACTURER + " " + Build.MODEL + "\nsaved: "
                + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n\n" + AppLog.read();
    }

    /** Settings → יומן תקלות: what the log holds, save it to a file, share it, clear it. */
    private void buildLogsPage(LinearLayout c) {
        LinearLayout box = section("יומן תקלות");
        String log = AppLog.read();
        String crash = AppLog.lastCrash(log);
        TextView help = Views.text(this, "האפליקציה רושמת כאן קריסות ותקלות (בלי סיסמאות ומפתחות). כשמשהו משתבש: "
                + "שומרים את היומן לקובץ או משתפים אותו, ושולחים.", 13, pal.sub, false);
        box.addView(help);
        long kb = (AppLog.size() + 1023) / 1024;
        TextView info = Views.text(this, (log.isEmpty() ? "היומן ריק." : "גודל היומן: " + kb + " ק״ב")
                + (crash == null ? " · לא נרשמו קריסות" : " · קריסה אחרונה: " + crash), 14, crash == null ? pal.text : pal.error, true);
        info.setPadding(0, dp(10), 0, 0);
        box.addView(info);

        Button save = primary("שמירת היומן לקובץ");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(50));
        slp.topMargin = dp(12);
        box.addView(save, slp);
        save.setOnClickListener(v -> {
            String name = "smarthome-log-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".txt";
            leaveLock(() -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, name), REQ_LOG);
                } catch (ActivityNotFoundException e) {
                    logSay("אין במכשיר אפליקציה לבחירת קבצים. אפשר לשתף במקום.", true);
                }
            });
        });

        LinearLayout row = new LinearLayout(this);
        Button share = secondary("שיתוף");
        Button clear = secondary("ניקוי היומן");
        row.addView(share, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(48), 1);
        clp.setMarginStart(dp(10));
        row.addView(clear, clp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(10);
        box.addView(row, rlp);
        share.setOnClickListener(v -> leaveLock(() -> {
            // as text (no file provider needed); the end of the log, so it stays under the system's size limit
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Smart Home log")
                    .putExtra(Intent.EXTRA_TEXT, AppLog.lastChars(logExport(), 80_000));
            try {
                startActivity(Intent.createChooser(send, "שיתוף היומן"));
            } catch (ActivityNotFoundException e) {
                logSay("אין במכשיר אפליקציה לשיתוף. אפשר לשמור לקובץ.", true);
            } catch (RuntimeException e) {   // e.g. too large for the system to pass on
                AppLog.e("logs", "sharing the log failed", e);
                logSay("השיתוף נכשל. אפשר לשמור לקובץ.", true);
            }
        }));
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("למחוק את כל היומן?")
                .setPositiveButton("מחיקה", (d, w) -> {
                    AppLog.clear();
                    AppLog.i("logs", "cleared by the user");
                    showSettingsPage("logs", null);
                })
                .setNegativeButton("ביטול", null)
                .show());

        logStatus = Views.text(this, "", 13, pal.sub, false);
        logStatus.setPadding(0, dp(10), 0, 0);
        logStatus.setVisibility(View.GONE);   // shown with the first message
        box.addView(logStatus);

        if (!log.isEmpty()) {
            // the last lines, left to right in a fixed-width font (stack traces are English)
            TextView tail = Views.text(this, AppLog.tail(log, 40).trim(), 11, pal.text, false);
            tail.setTypeface(android.graphics.Typeface.MONOSPACE);
            tail.setTextDirection(View.TEXT_DIRECTION_LTR);
            tail.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            tail.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            tail.setTextIsSelectable(true);
            tail.setPadding(dp(12), dp(10), dp(12), dp(10));
            tail.setBackground(Views.shape(pal.dark ? 0x33000000 : 0x14000000, 0, 0, dp(12)));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = dp(12);
            TextView cap = Views.text(this, "השורות האחרונות", 13, pal.sub, true);
            cap.setPadding(0, dp(14), 0, 0);
            box.addView(cap);
            box.addView(tail, tlp);
        }
        c.addView(box, cardLp());
    }

    private String shortVersion() {
        try {
            String n = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return n == null ? "" : "v" + n;
        } catch (Exception e) {
            return "";
        }
    }

    /** "0.1.8 (בנייה 8)": the build number is CI's run number, as in the release title. */
    private String installedVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (בנייה " + pi.versionCode + ")";
        } catch (Exception e) {
            return "לא ידועה";
        }
    }

    static String describe(Exception e) {
        if (e instanceof java.io.IOException) AppLog.w("error", String.valueOf(e));   // network: the message is enough
        else AppLog.e("error", "shown to the user", e);
        if (e instanceof TuyaClient.ApiException) {
            String code = ((TuyaClient.ApiException) e).code;
            String hint;
            switch (code) {
                case "1004": hint = "החתימה נדחתה. כנראה ה-Access Secret שגוי."; break;
                case "1005": case "2009": hint = "ה-Access ID לא מוכר. בדקו אותו ואת אזור הנתונים."; break;
                case "1106": hint = "אין הרשאה למכשיר. ודאו שחשבון Smart Life מקושר לפרויקט."; break;
                case "28841105": case "28841002": case "28841101":
                    hint = "הפרויקט לא מורשה ל-API הזה. ב-iot.tuya.com ← Service API הוסיפו את IoT Core (ואם צריך גם Authorization Token Management)."; break;
                default: hint = null;
            }
            String base = "שגיאה מ-Tuya (" + code + "): " + e.getMessage();
            return hint == null ? base : hint + "\n" + base;
        }
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.SocketTimeoutException
                || e instanceof java.net.ConnectException) {
            return "אין חיבור לאינטרנט או שהשרת לא עונה.";
        }
        return "שגיאה: " + e;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private int dp(float v) {
        return Views.dp(this, v);
    }
}
