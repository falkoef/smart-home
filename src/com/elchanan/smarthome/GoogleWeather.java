package com.elchanan.smarthome;

import java.net.URLEncoder;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The Google Maps Platform Weather API as a forecast source (the user's own API key, entered in Settings).
 * Three calls: current conditions, 5 daily and 24 hourly forecasts, converted to the same {@link Weather.Report}
 * the Open-Meteo path produces, so the widget does not care where the numbers came from.
 *
 * Pure logic (no Android): the parser is tolerant, every field is optional and a missing one gives a default,
 * because the JSON omits zero values (hour 0, 0 %). Condition types are mapped to the WMO codes the app's icons
 * and Hebrew labels are keyed on. No languageCode is sent: the app does its own labels.
 */
final class GoogleWeather {

    static final String BASE = "https://weather.googleapis.com/v1/";

    private GoogleWeather() {}

    /** Blocking. Throws with Google's own error message (wrong key, API not enabled, billing, region...). */
    static Weather.Report fetch(double lat, double lon, String key) throws Exception {
        String q = "key=" + URLEncoder.encode(key, "UTF-8") + "&unitsSystem=METRIC"
                + String.format(Locale.ROOT, "&location.latitude=%.4f&location.longitude=%.4f", lat, lon);
        String cur = Weather.get(BASE + "currentConditions:lookup?" + q);
        String days = Weather.get(BASE + "forecast/days:lookup?" + q + "&days=5&pageSize=5");
        String hours = Weather.get(BASE + "forecast/hours:lookup?" + q + "&hours=24&pageSize=24");
        return parse(cur, days, hours);
    }

    /** Builds the report from the three response bodies. {@code days} / {@code hours} may be empty or damaged: that part is then empty. */
    static Weather.Report parse(String current, String days, String hours) throws Exception {
        JSONObject c = new JSONObject(current);
        failOnError(c);
        JSONObject t = c.optJSONObject("temperature");
        if (t == null || !t.has("degrees")) throw new Exception("Google: no temperature in the answer");
        Weather.Report r = new Weather.Report();
        r.source = Weather.SRC_GOOGLE;
        r.temp = t.optDouble("degrees");
        r.humidity = c.has("relativeHumidity") ? (int) Math.round(c.optDouble("relativeHumidity", -1)) : -1;
        r.code = wmo(conditionType(c));
        r.days = parseDays(days);
        r.hours = parseHours(hours);
        return r;
    }

    private static void failOnError(JSONObject o) throws Exception {
        JSONObject e = o.optJSONObject("error");
        if (e != null) throw new Exception(e.optString("message", "Google weather error"));
    }

    private static String conditionType(JSONObject o) {
        JSONObject w = o == null ? null : o.optJSONObject("weatherCondition");
        return w == null ? "" : w.optString("type", "");
    }

    private static Weather.Day[] parseDays(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray a = o.optJSONArray("forecastDays");
            if (a == null) return new Weather.Day[0];
            int n = Math.min(5, a.length());
            Weather.Day[] out = new Weather.Day[n];
            for (int i = 0; i < n; i++) {
                JSONObject d = a.getJSONObject(i);
                JSONObject dd = d.optJSONObject("displayDate");
                if (dd == null) return new Weather.Day[0];
                Weather.Day day = new Weather.Day();
                day.date = String.format(Locale.ROOT, "%04d-%02d-%02d", dd.optInt("year"), dd.optInt("month"), dd.optInt("day"));
                String type = conditionType(d.optJSONObject("daytimeForecast"));
                if (type.isEmpty()) type = conditionType(d.optJSONObject("fullDayForecast"));
                if (type.isEmpty()) type = conditionType(d.optJSONObject("nighttimeForecast"));
                day.code = wmo(type);
                day.max = degrees(d.optJSONObject("maxTemperature"));
                day.min = degrees(d.optJSONObject("minTemperature"));
                out[i] = day;
            }
            return out;
        } catch (Exception e) {
            return new Weather.Day[0];
        }
    }

    /** The first 24 hours as returned: Google starts at the current hour, and displayDateTime is local to the place. */
    private static Weather.Hour[] parseHours(String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONArray a = o.optJSONArray("forecastHours");
            if (a == null) return new Weather.Hour[0];
            int n = Math.min(24, a.length());
            Weather.Hour[] out = new Weather.Hour[n];
            for (int i = 0; i < n; i++) {
                JSONObject h = a.getJSONObject(i);
                JSONObject dt = h.optJSONObject("displayDateTime");
                if (dt == null) return new Weather.Hour[0];
                Weather.Hour x = new Weather.Hour();
                int hh = dt.optInt("hours");   // 0 is omitted by the API
                x.time = String.format(Locale.ROOT, "%04d-%02d-%02dT%02d:00", dt.optInt("year"), dt.optInt("month"), dt.optInt("day"), hh);
                x.code = wmo(conditionType(h));
                x.temp = degrees(h.optJSONObject("temperature"));
                x.day = h.has("isDaytime") ? h.optBoolean("isDaytime", true) : hh >= 6 && hh < 19;
                JSONObject pr = h.optJSONObject("precipitation");
                JSONObject pp = pr == null ? null : pr.optJSONObject("probability");
                x.rain = pr == null ? -1 : pp == null ? 0 : pp.optInt("percent", 0);
                out[i] = x;
            }
            return out;
        } catch (Exception e) {
            return new Weather.Hour[0];
        }
    }

    private static double degrees(JSONObject o) {
        return o == null ? Double.NaN : o.optDouble("degrees", Double.NaN);
    }

    /** Google condition type (CLEAR, LIGHT_RAIN_SHOWERS, HEAVY_SNOW, THUNDERSTORM...) to the closest WMO weather code. */
    static int wmo(String type) {
        String t = type == null ? "" : type.toUpperCase(Locale.ROOT);
        if (t.contains("THUNDER")) return 95;
        if (t.contains("SNOW") || t.contains("SLEET") || t.contains("HAIL") || t.contains("FLURR") || t.contains("WINTRY")) return 73;
        if (t.contains("DRIZZLE")) return 51;
        if (t.contains("RAIN") || t.contains("SHOWER")) return t.contains("HEAVY") ? 65 : 61;
        if (t.contains("FOG") || t.contains("MIST") || t.contains("HAZE") || t.contains("SMOKE")) return 45;
        if (t.contains("MOSTLY_CLEAR")) return 1;
        if (t.contains("CLEAR") || t.contains("SUNNY")) return 0;
        if (t.contains("PARTLY")) return 2;
        if (t.contains("CLOUD")) return 3;
        return 2;   // WINDY, TYPE_UNSPECIFIED, anything new: a neutral "partly cloudy"
    }
}
