package com.elchanan.smarthome;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

    static final int BG = 0xFFE8F0FB, CARD = 0xFFFFFFFF, TEXT = 0xFF1A1A1A, SUB = 0xFF6B7280,
            ON = 0xFF22C79A, OFF = 0xFFC7CCD4, ACCENT = 0xFF1E66F5, ERROR = 0xFFD93025;

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private TuyaClient client;
    private List<Device> devices = new ArrayList<>();
    private TuyaClient.Rooms rooms = new TuyaClient.Rooms();
    private boolean roomsFresh;
    private boolean loading;
    private boolean onMain;

    private LinearLayout list;
    private TextView status;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("smarthome", MODE_PRIVATE);
        getWindow().setStatusBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        loadRoomCache();
        if (makeClient()) showMain();
        else showSettings();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (onMain) refresh();
    }

    @Override
    public void onBackPressed() {
        if (!onMain && client != null) {
            showMain();
            refresh();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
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

    // ---------------- main screen ----------------

    private void showMain() {
        onMain = true;
        LinearLayout root = column();
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(16), dp(12), dp(8));
        TextView title = text("הבית שלי", 26, TEXT, true);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(flatButton("רענן", v -> refresh()));
        bar.addView(flatButton("הגדרות", v -> showSettings()));
        root.addView(bar);

        status = text("", 13, SUB, false);
        status.setPadding(dp(20), 0, dp(20), dp(4));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        list = column();
        list.setPadding(dp(12), 0, dp(12), dp(24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
        render();
    }

    private void refresh() {
        if (loading || client == null) return;
        loading = true;
        setStatus("טוען…", SUB);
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
                        // Rooms are a nice-to-have; keep the cached ones.
                    }
                }
                for (Device d : fresh) {
                    String room = rooms.byDevice.get(d.id);
                    d.room = room == null ? NO_ROOM : room;
                }
                ui.post(() -> {
                    loading = false;
                    devices = fresh;
                    if (fresh.isEmpty()) {
                        setStatus("לא נמצאו מכשירים. ודאו שחשבון Smart Life מקושר לפרויקט ב-Tuya "
                                + "(Devices ← Link App Account) ושאזור הנתונים בהגדרות נכון.", ERROR);
                    } else {
                        setStatus("עודכן ב-" + new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date())
                                + " · " + fresh.size() + " מכשירים", SUB);
                    }
                    render();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    loading = false;
                    setStatus(describe(e), ERROR);
                });
            }
        });
    }

    private void render() {
        if (list == null || !onMain) return;
        list.removeAllViews();

        Map<String, List<Device>> groups = new LinkedHashMap<>();
        for (String r : rooms.order) groups.put(r, new ArrayList<>());
        for (Device d : devices) {
            String room = d.room == null ? NO_ROOM : d.room;
            if (!groups.containsKey(room)) groups.put(room, new ArrayList<>());
            groups.get(room).add(d);
        }
        List<Device> noRoom = groups.remove(NO_ROOM);
        if (noRoom != null) groups.put(NO_ROOM, noRoom);

        int widthDp = getResources().getConfiguration().screenWidthDp;
        int cols = Math.max(1, Math.min(4, widthDp / 300));

        for (Map.Entry<String, List<Device>> g : groups.entrySet()) {
            if (g.getValue().isEmpty()) continue;
            TextView header = text(g.getKey(), 18, TEXT, true);
            header.setPadding(dp(8), dp(16), dp(8), dp(6));
            list.addView(header);

            LinearLayout row = null;
            for (int i = 0; i < g.getValue().size(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    row.setBaselineAligned(false);
                    list.addView(row);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(dp(6), dp(6), dp(6), dp(6));
                row.addView(card(g.getValue().get(i)), lp);
            }
            // keep the last row's cards the same width as the rest
            int left = g.getValue().size() % cols;
            if (left != 0) {
                for (int i = left; i < cols; i++) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 0, 1);
                    lp.setMargins(dp(6), 0, dp(6), 0);
                    row.addView(new View(this), lp);
                }
            }
        }
    }

    private View card(Device d) {
        LinearLayout c = column();
        c.setBackground(rounded(CARD, dp(18)));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));

        c.addView(text(d.name, 18, TEXT, true));
        TextView sub = text(d.online ? "מחובר" : "לא מחובר", 13, d.online ? SUB : ERROR, false);
        sub.setPadding(0, dp(2), 0, dp(8));
        c.addView(sub);

        if (d.switches.isEmpty()) {
            c.addView(text("אין כאן מתג שהאפליקציה יודעת להפעיל (סוג: " + d.category + ")", 13, SUB, false));
        }
        for (Device.Switch s : d.switches) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            row.addView(text(d.label(s), 16, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));

            Button b = new Button(this);
            b.setAllCaps(false);
            b.setText(s.pending ? "…" : (s.on ? "פועל" : "כבוי"));
            b.setTextColor(s.on ? Color.WHITE : TEXT);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(rounded(s.on ? ON : OFF, dp(24)));
            b.setStateListAnimator(null);
            b.setEnabled(d.online && !s.pending);
            b.setOnClickListener(v -> toggle(d, s));
            row.addView(b, new LinearLayout.LayoutParams(dp(96), dp(48)));
            c.addView(row);
        }
        if (!d.online) c.setAlpha(0.55f);
        return c;
    }

    private void toggle(Device d, Device.Switch s) {
        final boolean target = !s.on;
        s.on = target;
        s.pending = true;
        render();
        bg.execute(() -> {
            try {
                client.sendCommand(d.id, s.code, target);
                ui.post(() -> {
                    s.pending = false;
                    render();
                });
                // Read the device back so the screen shows what actually happened.
                Thread.sleep(2000);
                Device fresh = client.getDevice(d.id);
                ui.post(() -> {
                    d.online = fresh.online;
                    for (Device.Switch f : fresh.switches) {
                        for (Device.Switch mine : d.switches) {
                            if (mine.code.equals(f.code) && !mine.pending) mine.on = f.on;
                        }
                    }
                    render();
                });
            } catch (InterruptedException ignored) {
                // activity closing
            } catch (Exception e) {
                ui.post(() -> {
                    if (s.pending) s.on = !target;
                    s.pending = false;
                    setStatus("הפקודה ל\"" + d.name + "\" נכשלה: " + describe(e), ERROR);
                    render();
                });
            }
        });
    }

    private void setStatus(String msg, int color) {
        if (status == null) return;
        status.setText(msg);
        status.setTextColor(color);
    }

    // ---------------- settings ----------------

    private void showSettings() {
        onMain = false;
        list = null;
        status = null;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout c = column();
        c.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(c);

        c.addView(text("חיבור ל-Tuya Cloud", 24, TEXT, true));
        TextView help = text("את הפרטים לוקחים מהפרויקט ב-iot.tuya.com ← Cloud ← Overview "
                + "(Authorization Key). ההוראות המלאות ב-README של התיקייה smart-home.", 14, SUB, false);
        help.setPadding(0, dp(6), 0, dp(16));
        c.addView(help);

        c.addView(text("Access ID / Client ID", 14, TEXT, true));
        EditText id = input(prefs.getString("access_id", ""), false);
        c.addView(id);

        c.addView(text("Access Secret / Client Secret", 14, TEXT, true));
        // The saved secret is never shown again; leave the field empty to keep it.
        final boolean haveSecret = !SecretStore.load(prefs).isEmpty();
        EditText secret = input("", true);
        secret.setHint(haveSecret ? "שמור ומוצפן. השאירו ריק כדי לא לשנות" : "");
        c.addView(secret);

        c.addView(text("אזור הנתונים (Data Center)", 14, TEXT, true));
        Spinner region = new Spinner(this);
        String[] labels = new String[REGIONS.length];
        for (int i = 0; i < REGIONS.length; i++) labels[i] = REGIONS[i][0];
        region.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        region.setSelection(regionIndex());
        c.addView(region, new LinearLayout.LayoutParams(-1, dp(56)));

        TextView result = text("", 14, ERROR, false);
        result.setPadding(0, dp(12), 0, dp(12));
        if (!haveSecret && !prefs.getString("access_id", "").isEmpty()) {
            result.setText("הסוד השמור לא זמין יותר (למשל אחרי שחזור או איפוס). יש להזין אותו שוב.");
        }

        Button save = new Button(this);
        save.setAllCaps(false);
        save.setText("שמירה ובדיקת חיבור");
        save.setTextColor(Color.WHITE);
        save.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        save.setBackground(rounded(ACCENT, dp(12)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.topMargin = dp(20);
        c.addView(save, lp);
        c.addView(result);

        save.setOnClickListener(v -> {
            String idV = id.getText().toString().trim(), secretV = secret.getText().toString().trim();
            int r = region.getSelectedItemPosition();
            final boolean keepSecret = secretV.isEmpty() && haveSecret;
            if (keepSecret) secretV = SecretStore.load(prefs);
            if (idV.isEmpty() || secretV.isEmpty()) {
                result.setText(haveSecret ? "צריך למלא Access ID." : "צריך למלא את שני השדות.");
                return;
            }
            final String secretFinal = secretV;
            save.setEnabled(false);
            result.setTextColor(SUB);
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
                            result.setTextColor(ERROR);
                            result.setText("לא הצלחתי להצפין את הסוד במכשיר הזה, ולכן לא שמרתי אותו: " + e);
                            return;
                        }
                        prefs.edit().putString("access_id", idV).putInt("region", r).apply();
                        client = test;
                        roomsFresh = false;
                        showMain();
                        refresh();
                    });
                } catch (Exception e) {
                    ui.post(() -> {
                        save.setEnabled(true);
                        result.setTextColor(ERROR);
                        result.setText(describe(e));
                    });
                }
            });
        });

        setContentView(scroll);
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
            return "אין חיבור לאינטרנט או ש-Tuya לא עונה.";
        }
        return "שגיאה: " + e;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTextDirection(View.TEXT_DIRECTION_ANY_RTL);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button flatButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextColor(ACCENT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setBackground(null);
        b.setOnClickListener(l);
        return b;
    }

    private EditText input(String value, boolean password) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        e.setLayoutParams(lp);
        return e;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
