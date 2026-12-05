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
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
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
    static final String[] DAY_LETTERS = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳"};

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;       // credentials: "smarthome"
    private UiStore store;                 // user customisation: "smarthome_ui"
    private Palette pal;
    private TuyaClient client;
    private List<Device> devices = new ArrayList<>();
    private TuyaClient.Rooms rooms = new TuyaClient.Rooms();
    private boolean roomsFresh, loading, onMain, resumed, editMode;
    private Weather.Report weather;
    private String weatherError;
    private boolean weatherLoading;

    private FrameLayout root;
    private LinearLayout content;           // swapped by render()
    private TextView status;
    private Button doneBtn;
    private TextView toast;
    private final List<ObjectAnimator> wiggles = new ArrayList<>();

    // ---------------- lifecycle ----------------

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("smarthome", MODE_PRIVATE);
        store = new UiStore(this);
        pal = Palette.of(store.theme);
        weather = store.weatherJson.isEmpty() ? null : Weather.fromJson(store.weatherJson);
        loadRoomCache();
        if (makeClient()) showMain(false);
        else showSettings(null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (onMain) {
            refresh();
            ensureWeather(false);
            scheduleTick();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        ui.removeCallbacks(tick);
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
        }
    };

    @Override
    public void onBackPressed() {
        if (editMode) {
            exitEdit();
        } else if (!onMain && client != null) {
            showMain(false);
            refresh();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        stopWiggle();
        bg.shutdownNow();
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
        FrameLayout r = new FrameLayout(this);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bgFrom.top, bgFrom.bottom});
        r.setBackground(g);
        if (bgFrom != pal) {
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(450);
            ArgbEvaluator ev = new ArgbEvaluator();
            a.addUpdateListener(v -> {
                float f = (Float) v.getAnimatedValue();
                g.setColors(new int[]{(Integer) ev.evaluate(f, bgFrom.top, pal.top),
                        (Integer) ev.evaluate(f, bgFrom.bottom, pal.bottom)});
            });
            a.start();
        }
        getWindow().setStatusBarColor(pal.top);
        getWindow().setNavigationBarColor(pal.bottom);
        getWindow().getDecorView().setSystemUiVisibility(
                pal.dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        return r;
    }

    // ---------------- main screen ----------------

    private void showMain(boolean fadeIn) {
        showMain(fadeIn, pal);
    }

    private void showMain(boolean fadeIn, Palette bgFrom) {
        onMain = true;
        editMode = false;
        root = newRoot(bgFrom);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(6), dp(8), dp(0));
        status = Views.text(this, "", 12, pal.sub, false);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));

        doneBtn = new Button(this);
        doneBtn.setAllCaps(false);
        doneBtn.setText("סיום");
        doneBtn.setTextColor(0xFF0B1B3A);
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        doneBtn.setBackground(Views.shape(pal.on, 0, 0, dp(24)));
        doneBtn.setVisibility(View.GONE);
        doneBtn.setOnClickListener(v -> exitEdit());
        bar.addView(doneBtn, new LinearLayout.LayoutParams(dp(88), dp(40)));

        ImageView gear = Views.icon(this, "gear", 26, pal.text);
        gear.setPadding(dp(11), dp(11), dp(11), dp(11));
        gear.setContentDescription("הגדרות");
        gear.setOnClickListener(v -> showSettings(null));
        bar.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        page.addView(bar);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        toast = Views.text(this, "", 16, pal.dark ? 0xFF0B1B3A : Color.WHITE, true);
        toast.setPadding(dp(22), dp(12), dp(22), dp(12));
        toast.setBackground(Views.shape(pal.dark ? 0xFFF2F6FF : 0xFF0F1E3D, 0, 0, dp(28)));
        toast.setAlpha(0f);
        toast.setVisibility(View.GONE);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tlp.bottomMargin = dp(36);
        root.addView(toast, tlp);

        setContentView(root);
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

    private void render() {
        if (content == null || !onMain) return;
        stopWiggle();
        content.removeAllViews();

        List<Model.Tile> tiles = visibleTiles();
        int widthDp = getResources().getConfiguration().screenWidthDp;

        if (wide()) {
            LinearLayout row = new LinearLayout(this);
            row.setBaselineAligned(false);
            content.addView(row, new LinearLayout.LayoutParams(-1, -1));

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            ScrollView ts = new ScrollView(this);
            LinearLayout tcol = column();
            tcol.setPadding(dp(12), dp(4), dp(6), dp(16));
            buildTiles(tcol, tiles, Math.max(2, Math.min(4, (int) (widthDp * 0.6f / 190))));
            ts.addView(tcol);
            left.addView(ts, new LinearLayout.LayoutParams(-1, 0, 1));
            row.addView(left, new LinearLayout.LayoutParams(0, -1, 3));

            ScrollView ws = new ScrollView(this);
            LinearLayout wcol = column();
            wcol.setPadding(dp(6), dp(4), dp(12), dp(16));
            buildWidgets(wcol);
            ws.addView(wcol);
            row.addView(ws, new LinearLayout.LayoutParams(0, -1, 2));
        } else {
            ScrollView s = new ScrollView(this);
            LinearLayout col = column();
            col.setPadding(dp(10), dp(4), dp(10), dp(24));
            buildWidgets(col);
            buildTiles(col, tiles, widthDp >= 480 ? 3 : 2);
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
        List<Model.Tile> all = allTiles();
        java.util.Map<String, Model.Tile> byId = new java.util.HashMap<>();
        for (Model.Tile t : all) byId.put(t.id(), t);
        List<Model.Tile> out = new ArrayList<>();
        for (String id : store.tileOrder) {
            Model.Tile t = byId.remove(id);
            if (t != null && t.device.online) out.add(t);
        }
        for (Model.Tile t : all) if (byId.containsKey(t.id()) && t.device.online) out.add(t);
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

    private void buildTiles(LinearLayout parent, List<Model.Tile> tiles, int cols) {
        if (tiles.isEmpty()) {
            TextView empty = Views.text(this, client == null ? "" : (loading ? "טוען…"
                    : "אין מכשירים מחוברים להצגה."), 15, pal.sub, false);
            empty.setPadding(dp(8), dp(24), dp(8), dp(8));
            parent.addView(empty);
        }
        LinearLayout row = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setBaselineAligned(false);
                parent.addView(row);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            row.addView(tileView(tiles, i), lp);
        }
        if (row != null) {
            for (int i = tiles.size() % cols; i != 0 && i < cols; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 0, 1);
                lp.setMargins(dp(5), 0, dp(5), 0);
                row.addView(new View(this), lp);
            }
        }

        if (!tiles.isEmpty()) {
            LinearLayout off = new LinearLayout(this);
            off.setGravity(Gravity.CENTER);
            off.setBackground(Views.shape(pal.glass, pal.stroke, 1, dp(22)));
            off.setPadding(dp(16), dp(14), dp(16), dp(14));
            off.addView(Views.icon(this, "power", 22, pal.text));
            TextView label = Views.text(this, "כבה הכול · יוצא מהבית", 16, pal.text, true);
            label.setPadding(dp(10), 0, 0, 0);
            off.addView(label);
            off.setOnClickListener(v -> { if (!editMode) allOff(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(5), dp(12), dp(5), 0);
            parent.addView(off, lp);
        }
    }

    private static final class TileView {
        LinearLayout card;
        ImageView icon;
        Rocker rocker;
        Model.Tile tile;
    }

    private View tileView(List<Model.Tile> visible, int index) {
        Model.Tile t = visible.get(index);
        TileView h = new TileView();
        h.tile = t;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setMinimumHeight(dp(112));
        h.card = card;

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        h.icon = Views.icon(this, iconOf(t), 34, pal.sub);
        top.addView(h.icon);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

        if (editMode) {
            top.addView(arrow("chev_r", v -> moveTile(visible, t, -1), index > 0));
            top.addView(arrow("chev_l", v -> moveTile(visible, t, 1), index < visible.size() - 1));
        } else {
            h.rocker = new Rocker(this);
            top.addView(h.rocker, new LinearLayout.LayoutParams(dp(30), dp(52)));
        }
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        card.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        TextView name = Views.text(this, nameOf(t), 16, pal.text, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setPadding(0, dp(8), 0, 0);
        card.addView(name);

        bindState(h, false);
        card.setTag(h);
        card.setOnClickListener(v -> {
            if (editMode) pick(t); else toggle(h);
        });
        card.setOnLongClickListener(v -> {
            if (!editMode) enterEdit();
            return true;
        });
        return card;
    }

    private View arrow(String icon, View.OnClickListener l, boolean enabled) {
        ImageView v = Views.icon(this, icon, 18, pal.text);
        v.setPadding(dp(7), dp(7), dp(7), dp(7));
        v.setBackground(Views.shape(pal.track, 0, 0, dp(20)));
        v.setAlpha(enabled ? 1f : 0.3f);
        v.setEnabled(enabled);
        v.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lp.setMarginStart(dp(6));
        v.setLayoutParams(lp);
        return v;
    }

    /** Paints a tile for its current on/off/pending state. */
    private void bindState(TileView h, boolean animate) {
        boolean on = h.tile.sw.on;
        h.card.setBackground(Views.shape(pal.glass, on ? pal.on : pal.stroke, on ? dp(2) : 1, dp(22)));
        h.icon.setColorFilter(on ? pal.on : pal.sub);
        h.card.setAlpha(h.tile.sw.pending ? 0.65f : 1f);
        if (h.rocker != null) {
            h.rocker.style(pal.track, pal.on, pal.offThumb);
            if (animate) h.rocker.animateTo(on); else h.rocker.set(on);
        }
    }

    private void moveTile(List<Model.Tile> visible, Model.Tile t, int dir) {
        List<String> ids = new ArrayList<>();
        for (Model.Tile v : visible) ids.add(v.id());
        List<String> order = new ArrayList<>(Model.mergeOrder(store.tileOrder, Model.knownIds(devices, store.tileOrder)));
        if (Model.move(order, ids, t.id(), dir)) {
            store.tileOrder.clear();
            store.tileOrder.addAll(order);
            store.save();
            render();
        }
    }

    // ---------------- toggling ----------------

    private void toggle(TileView h) {
        Model.Tile t = h.tile;
        if (t.sw.pending) return;
        setSwitch(t, !t.sw.on, h);
    }

    private void setSwitch(Model.Tile t, boolean target, TileView h) {
        Device d = t.device;
        Device.Switch s = t.sw;
        s.on = target;
        s.pending = true;
        if (h != null) bindState(h, true);
        bg.execute(() -> {
            try {
                client.sendCommand(d.id, s.code, target);
                ui.post(() -> {
                    s.pending = false;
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
                    if (s.pending) s.on = !target;
                    s.pending = false;
                    if (h != null && h.card.getTag() == h) bindState(h, true);
                    setStatus("הפקודה ל\"" + d.name + "\" נכשלה: " + describe(e), true);
                });
            }
        });
    }

    private void allOff() {
        List<Model.Tile> on = new ArrayList<>();
        for (Model.Tile t : visibleTiles()) if (t.sw.on && !t.sw.pending) on.add(t);
        if (on.isEmpty()) {
            showToast("הכול כבר כבוי");
            return;
        }
        // Staggered so the rockers flip one after another.
        for (int i = 0; i < on.size(); i++) {
            Model.Tile t = on.get(i);
            ui.postDelayed(() -> setSwitch(t, false, findHolder(content, t)), i * 170L);
        }
        ui.postDelayed(() -> showToast("הכול כבוי. להתראות!"), on.size() * 170L + 250);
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

    private void enterEdit() {
        editMode = true;
        doneBtn.setVisibility(View.VISIBLE);
        render();
    }

    private void exitEdit() {
        editMode = false;
        doneBtn.setVisibility(View.GONE);
        render();
        refresh();
    }

    private void startWiggle(View v) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) startWiggle(g.getChildAt(i));
        }
        if (v.getTag() instanceof TileView || "widget".equals(v.getTag())) {
            ObjectAnimator a = ObjectAnimator.ofFloat(v, View.ROTATION, -0.9f, 0.9f);
            a.setDuration(130 + (int) (Math.random() * 60));
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.setStartDelay((long) (Math.random() * 120));
            a.start();
            wiggles.add(a);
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
            ImageView c = Views.icon(this, id, 28, 0xFF334155);
            c.setPadding(dp(10), dp(10), dp(10), dp(10));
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

    // ---------------- widgets ----------------

    private void buildWidgets(LinearLayout parent) {
        for (int i = 0; i < store.widgetOrder.size(); i++) {
            String id = store.widgetOrder.get(i);
            View card = UiStore.W_CLOCK.equals(id) ? clockWidget() : weatherWidget();
            FrameLayout wrap = new FrameLayout(this);
            wrap.setTag("widget");
            wrap.addView(card, new FrameLayout.LayoutParams(-1, -2));
            if (editMode) {
                LinearLayout arrows = new LinearLayout(this);
                arrows.addView(arrow("chev_r", v -> moveWidget(id, -1), i > 0));
                arrows.addView(arrow("chev_l", v -> moveWidget(id, 1), i < store.widgetOrder.size() - 1));
                wrap.addView(arrows, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
            }
            wrap.setOnLongClickListener(v -> {
                if (!editMode) enterEdit();
                return true;
            });
            card.setOnLongClickListener(v -> {
                if (!editMode) enterEdit();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            parent.addView(wrap, lp);
        }
    }

    private void moveWidget(String id, int dir) {
        int i = store.widgetOrder.indexOf(id), j = i + dir;
        if (i < 0 || j < 0 || j >= store.widgetOrder.size()) return;
        store.widgetOrder.set(i, store.widgetOrder.get(j));
        store.widgetOrder.set(j, id);
        store.save();
        render();
    }

    private LinearLayout glassCard() {
        LinearLayout c = column();
        c.setBackground(Views.shape(pal.widgetGlass, pal.stroke, 1, dp(24)));
        c.setPadding(dp(18), dp(14), dp(18), dp(14));
        return c;
    }

    private View clockWidget() {
        LinearLayout c = glassCard();
        TextClock time = new TextClock(this);
        time.setFormat24Hour("HH:mm");
        time.setFormat12Hour("HH:mm");
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 54);
        time.setTextColor(pal.text);
        time.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        time.setIncludeFontPadding(false);
        c.addView(time);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM");
        date.setFormat12Hour("EEEE, d MMMM");
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        date.setTextColor(pal.sub);
        date.setPadding(0, dp(2), 0, 0);
        c.addView(date);
        return c;
    }

    private View weatherWidget() {
        LinearLayout c = glassCard();
        if (store.city.isEmpty() || store.lat == 0 && store.lon == 0) {
            TextView hint = Views.text(this, "הגדירו עיר בהגדרות כדי לראות מזג אוויר", 15, pal.sub, false);
            c.addView(hint);
            c.setOnClickListener(v -> { if (!editMode) showSettings(null); });
            return c;
        }
        if (weather == null) {
            c.addView(Views.text(this, weatherError != null ? "מזג האוויר לא זמין כרגע" : "טוען מזג אוויר…", 15, pal.sub, false));
            return c;
        }
        Weather.Report w = weather;
        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.addView(Views.icon(this, Weather.icon(w.code), 46, pal.on));
        TextView temp = Views.text(this, Math.round(w.temp) + "°", 48, pal.text, false);
        temp.setPadding(dp(10), 0, dp(14), 0);
        temp.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        now.addView(temp);
        LinearLayout facts = column();
        if (!store.place.isEmpty()) facts.addView(Views.text(this, store.place, 14, pal.text, true));
        if (w.humidity >= 0) facts.addView(Views.text(this, "לחות " + w.humidity + "%", 13, pal.sub, false));
        LinearLayout aq = new LinearLayout(this);
        aq.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(Views.shape(Weather.aqiColor(w.aqi), 0, 0, dp(6)));
        aq.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
        TextView aqt = Views.text(this, "איכות אוויר: " + Weather.aqiLabel(w.aqi), 13, pal.sub, false);
        aqt.setPadding(dp(6), 0, 0, 0);
        aq.addView(aqt);
        facts.addView(aq);
        now.addView(facts);
        c.addView(now);

        if (w.days.length > 0) {
            LinearLayout strip = new LinearLayout(this);
            strip.setPadding(0, dp(12), 0, 0);
            for (int i = 0; i < w.days.length; i++) {
                Weather.Day d = w.days[i];
                LinearLayout col = column();
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                col.addView(Views.text(this, i == 0 ? "היום" : dayLetter(d.date), 12, pal.sub, false));
                ImageView ic = Views.icon(this, Weather.icon(d.code), 22, pal.text);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
                ilp.topMargin = dp(4);
                ilp.bottomMargin = dp(4);
                col.addView(ic, ilp);
                col.addView(Views.text(this, Math.round(d.max) + "°", 13, pal.text, true));
                col.addView(Views.text(this, Math.round(d.min) + "°", 12, pal.sub, false));
                strip.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            }
            c.addView(strip);
        }
        return c;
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
        boolean stale = weather == null || System.currentTimeMillis() - weather.fetchedAt > WEATHER_MS;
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
                Weather.Report r = Weather.fetch(lat, lon);
                ui.post(() -> {
                    if (geo != null) {
                        store.lat = geo.lat;
                        store.lon = geo.lon;
                        store.place = geo.name;
                    }
                    weatherLoading = false;
                    weather = r;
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

    private void refresh() {
        if (loading || client == null) return;
        loading = true;
        bg.execute(() -> {
            try {
                List<Device> fresh = client.listDevices();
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
                // Collected locally and applied on the UI thread: the store is not thread-safe.
                final Map<String, String> newNames = new java.util.HashMap<>();
                final Set<String> newTried = new HashSet<>();
                for (Device d : fresh) {
                    if (d.switches.size() < 2 || store.gangNamesTried.containsKey(d.id)) continue;
                    try {
                        for (Map.Entry<String, String> e : client.gangNames(d.id).entrySet()) {
                            newNames.put(d.id + "/" + e.getKey(), e.getValue());
                        }
                        newTried.add(d.id);
                    } catch (TuyaClient.ApiException e) {
                        newTried.add(d.id); // endpoint not available for this device
                    } catch (Exception ignored) {
                        // network hiccup: try again next time
                    }
                }
                final boolean saveNames = !newTried.isEmpty();
                ui.post(() -> {
                    loading = false;
                    devices = fresh;
                    store.gangNames.putAll(newNames);
                    for (String id : newTried) store.gangNamesTried.put(id, true);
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

    private void showSettings(Palette bgFrom) {
        onMain = false;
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

        // --- appearance ---
        LinearLayout look = section("מראה");
        LinearLayout seg = new LinearLayout(this);
        seg.addView(segment("כהה", store.theme.equals("dark"), () -> setTheme("dark")),
                new LinearLayout.LayoutParams(0, dp(48), 1));
        seg.addView(segment("בהיר", store.theme.equals("light"), () -> setTheme("light")),
                new LinearLayout.LayoutParams(0, dp(48), 1));
        look.addView(seg);
        c.addView(look, cardLp());

        // --- Tuya ---
        LinearLayout tuya = section("חיבור ל-Tuya Cloud");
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

        // --- customisation ---
        LinearLayout cust = section("אייקונים ושמות");
        cust.addView(Views.text(this, "לחיצה ארוכה על אריח או ווידג'ט במסך הראשי פותחת מצב עריכה: "
                + "שינוי סדר, שם ואייקון. ההתאמות נשמרות גם אחרי עדכון של האפליקציה.", 13, pal.sub, false));
        Button reset = primary("איפוס אייקונים ושמות");
        reset.setBackground(Views.shape(pal.track, 0, 0, dp(14)));
        reset.setTextColor(pal.text);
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

        // --- app update ---
        LinearLayout upd = section("עדכון גרסה");
        upd.addView(Views.text(this, "הגרסה המותקנת: " + installedVersion(), 14, pal.text, false));
        TextView uhelp = Views.text(this, "הכפתור מוריד את הבנייה האחרונה דרך הדפדפן. כשההורדה מסתיימת "
                + "פותחים את הקובץ ומאשרים התקנה. הגרסה החדשה מותקנת מעל הנוכחית, וכל ההגדרות, האייקונים "
                + "והשמות נשמרים. ה-repo פרטי, ולכן הדפדפן צריך להיות מחובר ל-GitHub.", 13, pal.sub, false);
        uhelp.setPadding(0, dp(6), 0, 0);
        upd.addView(uhelp);
        Button download = primary("הורדת הגרסה האחרונה");
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(50));
        dlp.topMargin = dp(12);
        upd.addView(download, dlp);
        TextView ures = Views.text(this, "", 13, pal.error, false);
        ures.setPadding(0, dp(10), 0, 0);
        upd.addView(ures);
        download.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(UPDATE_URL)));
                ures.setText("");
            } catch (ActivityNotFoundException e) {
                ures.setText("לא נמצא דפדפן במכשיר. אפשר לפתוח ידנית: " + UPDATE_URL);
            }
        });
        c.addView(upd, cardLp());

        setContentView(root);
    }

    private void setTheme(String theme) {
        if (theme.equals(store.theme)) return;
        Palette old = pal;
        store.theme = theme;
        store.save();
        pal = Palette.of(theme);
        showSettings(old);
    }

    private LinearLayout section(String title) {
        LinearLayout s = column();
        s.setBackground(Views.shape(pal.glass, pal.stroke, 1, dp(22)));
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
        b.setTextColor(selected ? (pal.dark ? 0xFF0B1B3A : Color.WHITE) : pal.text);
        b.setBackground(Views.shape(selected ? (pal.dark ? pal.on : pal.accent) : pal.track, 0, 0, dp(14)));
        b.setStateListAnimator(null);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private Button primary(String label) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextColor(pal.dark ? 0xFF0B1B3A : Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setBackground(Views.shape(pal.dark ? pal.on : pal.accent, 0, 0, dp(14)));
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

    /** Rolling release that CI republishes on every push (see .github/workflows/smart-home.yml). */
    static final String UPDATE_URL =
            "https://github.com/FalkowitzE/tools/releases/download/smart-home-latest/SmartHome.apk";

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
