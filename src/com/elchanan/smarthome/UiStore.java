package com.elchanan.smarthome;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Everything the user customises: tile order, icons, names, widget order, theme, city.
 * Lives in its own prefs file with a schema version, separate from the credentials in "smarthome",
 * so an app update (same package, same signing key) keeps it all. Unknown/newer or damaged data is
 * never overwritten silently: a damaged blob is copied to "ui_backup" first.
 */
final class UiStore {

    static final int SCHEMA = 1;
    static final String W_CLOCK = "clock", W_WEATHER = "weather";
    /** Widget id of the IR air conditioner: shown above the tiles, not in the side column. */
    static final String W_AC = "ac";
    /** Widget id of a temperature sensor: "sensor:" + Tuya device id (kept only in the private prefs). */
    static final String SENSOR_PREFIX = "sensor:";

    static String sensorWidget(String deviceId) {
        return SENSOR_PREFIX + deviceId;
    }

    static final class Override {
        String icon;   // null = default
        String name;   // null = default
    }

    private final SharedPreferences p;

    String theme = "dark";
    String city = "";
    double lat, lon;
    String place = "";
    final List<String> tileOrder = new ArrayList<>();
    final List<String> widgetOrder = new ArrayList<>(Arrays.asList(W_CLOCK, W_WEATHER));
    final java.util.Set<String> hiddenWidgets = new java.util.HashSet<>();   // widget ids the user hid
    final java.util.Set<String> hiddenTiles = new java.util.HashSet<>();     // tile ids the user hid
    /**
     * Custom dashboard layout (optional key "flow", no schema bump): off = the automatic layout. When on, one list holds
     * every item (see {@link DashLayout}) and {@link #sizes} the sizes the user picked ("s", "m", "l"; missing = default),
     * kept apart for the tablet ({@code wide}) and the phone.
     */
    boolean flowOn;
    final List<String> flowOrder = new ArrayList<>();
    final Map<String, String> sizesWide = new HashMap<>(), sizesPhone = new HashMap<>();
    final Map<String, Override> overrides = new HashMap<>();
    final Map<String, String> gangNames = new HashMap<>();   // "deviceId/code" -> name from Tuya
    final Map<String, Boolean> gangNamesTried = new HashMap<>();
    String acHub = "", acRemote = "";   // Tuya ids of the IR hub and the AC remote, found once and cached
    String weatherJson = "";
    long weatherAt;
    /** Forecast source (added in schema 1 as an optional key): Open-Meteo (default) or MET Norway. */
    String weatherProvider = Weather.SRC_OPEN_METEO;
    /** Screen saver with the Google Photos slideshow (added in schema 1 as an optional key: default on). */
    boolean saverOn = true;
    boolean gameSound = true;   // Falquarium sound effects (the games tray)
    boolean gameMusic = true;   // Falquarium background music
    /** The screen saver shows the date the photo was taken, small, bottom right. */
    boolean saverDate = true;
    /** Screen saver: only landscape photos from the shared album (optional key, default on). */
    boolean saverLandscape = true;
    /** Optional key (no schema bump, default on): the slow zoom of the screen saver goes toward the faces in the photo. */
    boolean saverFaces = true;
    /** Optional key (no schema bump): tile id kept on by night mode. Empty = guess by name, as before. */
    String nightTile = "";
    /** Optional key, default on: without a charger the screen stays on / shows the saver only if this is off. */
    boolean chargeOnly = true;
    /** Quiet hours (added in schema 1 as optional keys, default off): the screen is allowed to sleep and wakes at the end. Minutes since midnight. */
    boolean quietOn = false;
    int quietFrom = 23 * 60, quietTo = 6 * 60;
    /**
     * Holiday-mode spike (optional key, added in schema 1): JSON {homeId, id, name, original} of the automation whose
     * weekdays were extended, with its full original definition. Empty = nothing to restore.
     */
    String holiday = "";
    /**
     * Holiday copies (optional keys, added in schema 1): JSON arrays. holidayAutos = the Shabbat automations the user
     * picked [{homeId,id,name}]; holidayCopies = the temporary one-time copies created for a holiday and not yet deleted.
     */
    String holidayAutos = "[]", holidayCopies = "[]";
    /** First day of the holiday for which the last sync finished without a failure (optional key, "" = none). */
    String holidayReady = "";
    /** School menu (optional key, added in schema 1): the SchoolMenu JSON, "" = nothing entered yet. */
    String schoolMenu = "";
    /** Optional key (no schema bump, default week): the calendar view last chosen, 0 day / 1 week / 2 month. */
    int calendarView = 1;
    /** Optional keys (JSON, default empty): the user's calendar events and the yearly family events. */
    String calendarEvents = "", familyEvents = "";
    /** Red-alert banner (optional keys, added in schema 1): on by default, pre-alert shown by default, bar at the top. */
    boolean alertOn = true, alertPre = true, alertTop = true;

    /**
     * News headlines on the screen saver, only from candle lighting to nightfall on Shabbat and yom tov (optional keys,
     * added in schema 1, default off). Source: {@link NewsFeed#SRC_YNET} or {@link NewsFeed#SRC_CUSTOM} with an https url.
     */
    boolean newsOn = false;
    String newsSource = NewsFeed.SRC_YNET, newsUrl = "";
    int newsPollMin = 5, newsRotateSec = 8, newsMaxAgeMin = 90;
    /** Where Shabbat times are computed (optional keys, default Tel Aviv); candleMin 0 = the city's custom. */
    String shabbatCity = Shabbat.DEFAULT_CITY;
    int candleMin = 0;

    UiStore(Context c) {
        p = c.getSharedPreferences("smarthome_ui", Context.MODE_PRIVATE);
        load();
        Shabbat.configure(shabbatCity, candleMin);
    }

    private static int oneOf(int v, int def, int... allowed) {
        for (int a : allowed) if (a == v) return v;
        return def;
    }

    private void load() {
        String raw = p.getString("ui", null);
        if (raw == null) return;
        try {
            JSONObject o = new JSONObject(raw);
            theme = "light".equals(o.optString("theme")) ? "light" : "dark";
            city = o.optString("city", "");
            lat = o.optDouble("lat", 0);
            lon = o.optDouble("lon", 0);
            place = o.optString("place", "");
            weatherProvider = Weather.SRC_METNO.equals(o.optString("weatherProvider")) ? Weather.SRC_METNO : Weather.SRC_OPEN_METEO;
            strings(o.optJSONArray("tileOrder"), tileOrder);
            List<String> w = new ArrayList<>();
            strings(o.optJSONArray("widgetOrder"), w);
            if (!w.isEmpty()) {
                widgetOrder.clear();
                widgetOrder.addAll(w);
                for (String id : new String[]{W_CLOCK, W_WEATHER}) if (!widgetOrder.contains(id)) widgetOrder.add(id);
            }
            List<String> hw = new ArrayList<>();
            strings(o.optJSONArray("hiddenWidgets"), hw);
            hiddenWidgets.addAll(hw);
            List<String> ht = new ArrayList<>();
            strings(o.optJSONArray("hiddenTiles"), ht);
            hiddenTiles.addAll(ht);
            JSONObject fl = o.optJSONObject("flow");
            if (fl != null) {
                flowOn = fl.optBoolean("on", false);
                strings(fl.optJSONArray("order"), flowOrder);
                sizes(fl.optJSONObject("wide"), sizesWide);
                sizes(fl.optJSONObject("phone"), sizesPhone);
            }
            JSONObject t = o.optJSONObject("tiles");
            if (t != null) for (Iterator<String> it = t.keys(); it.hasNext(); ) {
                String id = it.next();
                JSONObject v = t.optJSONObject(id);
                if (v == null) continue;
                Override ov = new Override();
                ov.icon = v.isNull("icon") ? null : v.optString("icon", null);
                ov.name = v.isNull("name") ? null : v.optString("name", null);
                overrides.put(id, ov);
            }
            JSONObject g = o.optJSONObject("gangNames");
            if (g != null) for (Iterator<String> it = g.keys(); it.hasNext(); ) {
                String id = it.next();
                gangNames.put(id, g.optString(id));
            }
            JSONArray tried = o.optJSONArray("gangTried");
            if (tried != null) for (int i = 0; i < tried.length(); i++) gangNamesTried.put(tried.optString(i), true);
            acHub = o.optString("acHub", "");
            acRemote = o.optString("acRemote", "");
            weatherJson = o.optString("weather", "");
            weatherAt = o.optLong("weatherAt", 0);
            saverOn = o.optBoolean("saverOn", true);
            gameSound = o.optBoolean("gameSound", true);
            gameMusic = o.optBoolean("gameMusic", true);
            saverDate = o.optBoolean("saverDate", true);
            saverLandscape = o.optBoolean("saverLandscape", true);
            saverFaces = o.optBoolean("saverFaces", true);
            nightTile = o.optString("nightTile", "");
            chargeOnly = o.optBoolean("chargeOnly", true);
            quietOn = o.optBoolean("quietOn", false);
            quietFrom = clampMinute(o.optInt("quietFrom", 23 * 60));
            quietTo = clampMinute(o.optInt("quietTo", 6 * 60));
            holiday = o.optString("holiday", "");
            holidayAutos = o.optString("holidayAutos", "[]");
            holidayCopies = o.optString("holidayCopies", "[]");
            holidayReady = o.optString("holidayReady", "");
            schoolMenu = o.optString("schoolMenu", "");
            calendarView = Math.max(0, Math.min(2, o.optInt("calendarView", 1)));
            calendarEvents = o.optString("calendarEvents", "");
            familyEvents = o.optString("familyEvents", "");
            alertOn = o.optBoolean("alertOn", true);
            alertPre = o.optBoolean("alertPre", true);
            alertTop = o.optBoolean("alertTop", true);
            newsOn = o.optBoolean("newsOn", false);
            newsSource = NewsFeed.SRC_CUSTOM.equals(o.optString("newsSource")) ? NewsFeed.SRC_CUSTOM : NewsFeed.SRC_YNET;
            newsUrl = o.optString("newsUrl", "");
            newsPollMin = oneOf(o.optInt("newsPollMin", 5), 5, 2, 5, 10, 15);
            newsRotateSec = oneOf(o.optInt("newsRotateSec", 8), 8, 5, 8, 12, 20);
            newsMaxAgeMin = oneOf(o.optInt("newsMaxAgeMin", 90), 90, 30, 60, 90, 180, 360);
            shabbatCity = Shabbat.city(o.optString("shabbatCity", Shabbat.DEFAULT_CITY)).id;
            int cm = o.optInt("candleMin", 0);
            candleMin = cm >= 10 && cm <= 60 ? cm : 0;
        } catch (Exception e) {
            // Damaged: keep the raw text so nothing is lost, start from defaults.
            p.edit().putString("ui_backup", raw).apply();
            tileOrder.clear();
            overrides.clear();
        }
    }

    private static int clampMinute(int m) {
        return m < 0 || m >= 24 * 60 ? 0 : m;
    }

    private static void sizes(JSONObject o, Map<String, String> out) {
        if (o == null) return;
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String id = it.next();
            String v = o.optString(id, "");
            if (DashLayout.validSize(v)) out.put(id, v);
        }
    }

    /** Everything the edit mode can change in the layout, as text, for "cancel". */
    String layoutSnapshot() {
        try {
            JSONObject snap = new JSONObject();
            snap.put("flowOn", flowOn);
            snap.put("flowOrder", new JSONArray(flowOrder));
            snap.put("wide", new JSONObject(sizesWide));
            snap.put("phone", new JSONObject(sizesPhone));
            snap.put("hiddenTiles", new JSONArray(new ArrayList<>(hiddenTiles)));
            snap.put("hiddenWidgets", new JSONArray(new ArrayList<>(hiddenWidgets)));
            snap.put("tileOrder", new JSONArray(tileOrder));
            snap.put("widgetOrder", new JSONArray(widgetOrder));
            return snap.toString();
        } catch (Exception e) {
            return "";
        }
    }

    void restoreLayout(String raw) {
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(raw);
            flowOn = o.optBoolean("flowOn");
            flowOrder.clear();
            strings(o.optJSONArray("flowOrder"), flowOrder);
            sizesWide.clear();
            sizesPhone.clear();
            sizes(o.optJSONObject("wide"), sizesWide);
            sizes(o.optJSONObject("phone"), sizesPhone);
            hiddenTiles.clear();
            List<String> l = new ArrayList<>();
            strings(o.optJSONArray("hiddenTiles"), l);
            hiddenTiles.addAll(l);
            hiddenWidgets.clear();
            l = new ArrayList<>();
            strings(o.optJSONArray("hiddenWidgets"), l);
            hiddenWidgets.addAll(l);
            tileOrder.clear();
            strings(o.optJSONArray("tileOrder"), tileOrder);
            widgetOrder.clear();
            strings(o.optJSONArray("widgetOrder"), widgetOrder);
        } catch (Exception ignored) {
            // keep what is there
        }
    }

    /** Back to the automatic layout: the custom order and sizes are dropped. */
    void resetFlow() {
        flowOn = false;
        flowOrder.clear();
        sizesWide.clear();
        sizesPhone.clear();
    }

    private static void strings(JSONArray a, List<String> out) {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            String v = a.optString(i);
            if (!out.contains(v)) out.add(v);   // an id saved twice would show twice and break reordering
            else AppLog.w("store", "dropped a repeated saved id: " + v);
        }
    }

    void save() {
        Shabbat.configure(shabbatCity, candleMin);
        try {
            JSONObject o = new JSONObject();
            o.put("v", SCHEMA);
            o.put("theme", theme);
            o.put("city", city);
            o.put("lat", lat);
            o.put("lon", lon);
            o.put("place", place);
            o.put("weatherProvider", weatherProvider);
            if (flowOn) {
                JSONObject fl = new JSONObject();
                fl.put("on", true);
                fl.put("order", new JSONArray(flowOrder));
                fl.put("wide", new JSONObject(sizesWide));
                fl.put("phone", new JSONObject(sizesPhone));
                o.put("flow", fl);
            }
            o.put("tileOrder", new JSONArray(tileOrder));
            o.put("widgetOrder", new JSONArray(widgetOrder));
            o.put("hiddenTiles", new JSONArray(new ArrayList<>(hiddenTiles)));
            o.put("hiddenWidgets", new JSONArray(new ArrayList<>(hiddenWidgets)));
            JSONObject t = new JSONObject();
            for (Map.Entry<String, Override> e : overrides.entrySet()) {
                Override ov = e.getValue();
                if (ov.icon == null && ov.name == null) continue;
                t.put(e.getKey(), new JSONObject()
                        .put("icon", ov.icon == null ? JSONObject.NULL : ov.icon)
                        .put("name", ov.name == null ? JSONObject.NULL : ov.name));
            }
            o.put("tiles", t);
            o.put("gangNames", new JSONObject(gangNames));
            o.put("gangTried", new JSONArray(new ArrayList<>(gangNamesTried.keySet())));
            o.put("acHub", acHub);
            o.put("acRemote", acRemote);
            o.put("weather", weatherJson);
            o.put("weatherAt", weatherAt);
            o.put("saverOn", saverOn);
            o.put("gameSound", gameSound);
            o.put("gameMusic", gameMusic);
            o.put("saverDate", saverDate);
            o.put("saverLandscape", saverLandscape);
            o.put("saverFaces", saverFaces);
            o.put("nightTile", nightTile);
            o.put("chargeOnly", chargeOnly);
            o.put("quietOn", quietOn);
            o.put("quietFrom", quietFrom);
            o.put("quietTo", quietTo);
            o.put("holiday", holiday);
            o.put("holidayAutos", holidayAutos);
            o.put("holidayCopies", holidayCopies);
            o.put("holidayReady", holidayReady);
            o.put("schoolMenu", schoolMenu);
            o.put("calendarView", calendarView);
            o.put("calendarEvents", calendarEvents);
            o.put("familyEvents", familyEvents);
            o.put("alertOn", alertOn);
            o.put("alertPre", alertPre);
            o.put("alertTop", alertTop);
            o.put("newsOn", newsOn);
            o.put("newsSource", newsSource);
            o.put("newsUrl", newsUrl);
            o.put("newsPollMin", newsPollMin);
            o.put("newsRotateSec", newsRotateSec);
            o.put("newsMaxAgeMin", newsMaxAgeMin);
            o.put("shabbatCity", shabbatCity);
            o.put("candleMin", candleMin);
            p.edit().putString("ui", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    Override override(String id) {
        Override o = overrides.get(id);
        if (o == null) {
            o = new Override();
            overrides.put(id, o);
        }
        return o;
    }
}
