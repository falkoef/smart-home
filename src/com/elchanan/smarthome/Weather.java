package com.elchanan.smarthome;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Open-Meteo (no API key): geocoding, forecast and air quality. The forecast can instead come from MET Norway
 * ({@link MetNo}, also free and keyless); whichever is chosen, the other is the fallback. Blocking: call off the main thread.
 */
final class Weather {

    static final class Day {
        String date;
        int code;
        double max, min;
    }

    /** One hour of the 24-hour forecast. */
    static final class Hour {
        String time;           // local "yyyy-MM-ddTHH:00"
        int code;
        double temp;
        int rain = -1;         // precipitation probability %, -1 = unknown
        boolean day = true;
    }

    static final class Place {
        String name;
        double lat, lon;
    }

    static final class Report {
        double temp;
        int humidity;
        int code;
        int aqi = -1;          // European AQI, -1 = unknown
        Day[] days = new Day[0];
        Hour[] hours = new Hour[0];   // the next 24 hours, starting with the current one
        long fetchedAt;
        String source = SRC_OPEN_METEO;   // which provider served the forecast
        String note = "";                 // why the chosen provider was not used (empty = nothing to report)
    }

    static final String SRC_OPEN_METEO = "open-meteo", SRC_METNO = "metno";

    private Weather() {}

    static Place geocode(String city) throws Exception {
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=he&name="
                + URLEncoder.encode(city, "UTF-8");
        JSONArray r = new JSONObject(get(url)).optJSONArray("results");
        if (r == null || r.length() == 0) return null;
        JSONObject o = r.getJSONObject(0);
        Place p = new Place();
        p.name = o.optString("name", city);
        p.lat = o.getDouble("latitude");
        p.lon = o.getDouble("longitude");
        return p;
    }

    /**
     * The forecast from {@code provider} ({@link #SRC_OPEN_METEO} or {@link #SRC_METNO}); when it fails, or answers without
     * hours or days (which would make every refresh fetch again), the other one is used and {@code note} says why.
     * Throws only when both fail.
     */
    static Report fetch(double lat, double lon, String provider) throws Exception {
        boolean metnoFirst = SRC_METNO.equals(provider);
        Report r = null;
        String note = "";
        for (int i = 0; i < 2 && r == null; i++) {
            boolean metno = (i == 0) == metnoFirst;
            try {
                r = fetchOne(lat, lon, metno ? SRC_METNO : SRC_OPEN_METEO);
            } catch (Exception e) {
                String n = (metno ? "MET Norway: " : "Open-Meteo: ") + e.getMessage();
                note = note.isEmpty() ? n : note + " | " + n;
            }
        }
        if (r == null) throw new Exception(note);
        r.note = note;   // empty when the first choice worked
        r.aqi = aqi(lat, lon);   // Open-Meteo for both providers: keyless
        r.fetchedAt = System.currentTimeMillis();
        return r;
    }

    /** One provider only, no fallback: a reply without hours or days is an error (it would make every refresh fetch again). Also used by the settings test. */
    static Report fetchOne(double lat, double lon, String provider) throws Exception {
        Report x = SRC_METNO.equals(provider) ? MetNo.fetch(lat, lon) : openMeteo(lat, lon);
        if (x.hours.length == 0 || x.days.length == 0) throw new Exception("תשובה בלי תחזית שעתית או יומית");
        return x;
    }

    private static Report openMeteo(double lat, double lon) throws Exception {
        return parseForecast(get("https://api.open-meteo.com/v1/forecast?" + location(lat, lon)
                + "&current=temperature_2m,relative_humidity_2m,weather_code"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                + "&hourly=temperature_2m,weather_code,precipitation_probability,is_day&timezone=auto&forecast_days=5"));
    }

    static String location(double lat, double lon) {
        return String.format(Locale.ROOT, "latitude=%.4f&longitude=%.4f", lat, lon);
    }

    /** European AQI, or -1 when unavailable (air quality is optional). */
    private static int aqi(double lat, double lon) {
        try {
            return parseAqi(get("https://air-quality-api.open-meteo.com/v1/air-quality?" + location(lat, lon)
                    + "&current=european_aqi,pm2_5&timezone=auto"));
        } catch (Exception ignored) {
            return -1;
        }
    }

    static Report parseForecast(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        if (o.optBoolean("error")) throw new Exception(o.optString("reason", "weather error"));
        JSONObject cur = o.getJSONObject("current");
        Report r = new Report();
        r.temp = cur.getDouble("temperature_2m");
        r.humidity = (int) Math.round(cur.optDouble("relative_humidity_2m", -1));
        r.code = cur.optInt("weather_code", 0);
        JSONObject d = o.optJSONObject("daily");
        if (d != null) {
            JSONArray t = d.getJSONArray("time"), c = d.getJSONArray("weather_code"),
                    hi = d.getJSONArray("temperature_2m_max"), lo = d.getJSONArray("temperature_2m_min");
            int n = Math.min(5, t.length());
            r.days = new Day[n];
            for (int i = 0; i < n; i++) {
                Day day = new Day();
                day.date = t.getString(i);
                day.code = c.optInt(i, 0);
                day.max = hi.optDouble(i);
                day.min = lo.optDouble(i);
                r.days[i] = day;
            }
        }
        r.hours = parseHours(o, cur.optString("time", ""));
        return r;
    }

    /** 24 hours from the current hour on (the API returns whole days, starting at midnight). Empty when absent. */
    private static Hour[] parseHours(JSONObject o, String now) {
        try {
            JSONObject h = o.optJSONObject("hourly");
            if (h == null) return new Hour[0];
            JSONArray t = h.getJSONArray("time"), c = h.getJSONArray("weather_code"), tp = h.getJSONArray("temperature_2m");
            JSONArray pr = h.optJSONArray("precipitation_probability"), dy = h.optJSONArray("is_day");
            String from = now.length() >= 13 ? now.substring(0, 13) : "";
            int start = 0;
            while (start < t.length() && t.getString(start).substring(0, Math.min(13, t.getString(start).length())).compareTo(from) < 0) start++;
            int n = Math.max(0, Math.min(24, t.length() - start));
            Hour[] out = new Hour[n];
            for (int i = 0; i < n; i++) {
                Hour x = new Hour();
                x.time = t.getString(start + i);
                x.code = c.optInt(start + i, 0);
                x.temp = tp.optDouble(start + i);
                x.rain = pr == null || pr.isNull(start + i) ? -1 : pr.optInt(start + i, -1);
                x.day = dy == null || dy.optInt(start + i, 1) != 0;
                out[i] = x;
            }
            return out;
        } catch (Exception e) {
            return new Hour[0];
        }
    }

    static String toJson(Report r) throws Exception {
        JSONArray days = new JSONArray();
        for (Day d : r.days) {
            days.put(new JSONObject().put("date", d.date).put("code", d.code).put("max", d.max).put("min", d.min));
        }
        JSONArray hours = new JSONArray();
        for (Hour h : r.hours) {
            hours.put(new JSONObject().put("t", h.time).put("c", h.code).put("v", h.temp).put("r", h.rain).put("d", h.day));
        }
        return new JSONObject().put("temp", r.temp).put("humidity", r.humidity).put("code", r.code)
                .put("aqi", r.aqi).put("at", r.fetchedAt).put("src", r.source).put("note", r.note).put("days", days).put("hours", hours).toString();
    }

    static Report fromJson(String json) {
        try {
            JSONObject o = new JSONObject(json);
            Report r = new Report();
            r.temp = o.getDouble("temp");
            r.humidity = o.optInt("humidity", -1);
            r.code = o.optInt("code", 0);
            r.aqi = o.optInt("aqi", -1);
            r.fetchedAt = o.optLong("at", 0);
            r.source = o.optString("src", SRC_OPEN_METEO);
            r.note = o.optString("note", "");
            JSONArray a = o.optJSONArray("days");
            int n = a == null ? 0 : a.length();
            r.days = new Day[n];
            for (int i = 0; i < n; i++) {
                JSONObject d = a.getJSONObject(i);
                Day day = new Day();
                day.date = d.getString("date");
                day.code = d.optInt("code", 0);
                day.max = d.optDouble("max");
                day.min = d.optDouble("min");
                r.days[i] = day;
            }
            JSONArray ha = o.optJSONArray("hours");   // absent in what older versions cached
            int hn = ha == null ? 0 : ha.length();
            r.hours = new Hour[hn];
            for (int i = 0; i < hn; i++) {
                JSONObject j = ha.getJSONObject(i);
                Hour h = new Hour();
                h.time = j.getString("t");
                h.code = j.optInt("c", 0);
                h.temp = j.optDouble("v");
                h.rain = j.optInt("r", -1);
                h.day = j.optBoolean("d", true);
                r.hours[i] = h;
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    static int parseAqi(String json) throws Exception {
        JSONObject cur = new JSONObject(json).optJSONObject("current");
        if (cur == null || cur.isNull("european_aqi")) return -1;
        return (int) Math.round(cur.getDouble("european_aqi"));
    }

    /** Drawable name (without ic_) for a WMO weather code. */
    static String icon(int code) {
        if (code <= 1) return "sun";
        if (code <= 3) return "w_cloud";
        if (code == 45 || code == 48) return "w_fog";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "w_snow";
        if (code >= 95) return "w_bolt";
        return "w_rain"; // drizzle, rain, showers, freezing rain
    }

    /** Full-colour drawable name for a WMO weather code. */
    static String icon3d(int code) {
        if (code <= 1) return "ic3_sun";
        if (code == 2) return "ic3_w_partly";
        if (code == 3) return "ic3_w_cloud";
        if (code == 45 || code == 48) return "ic3_w_fog";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "ic3_w_snow";
        if (code >= 95) return "ic3_w_bolt";
        return "ic3_w_rain";
    }

    /** Full-colour drawable for an hour: a clear night shows the moon. */
    static String icon3d(Hour h) {
        return icon3d(h.code, h.day);
    }

    /** At night a clear sky is a moon and a partly cloudy one a moon behind a cloud; the other conditions look the same. */
    static String icon3d(int code, boolean day) {
        if (!day && code <= 1) return "ic3_moon";
        if (!day && code == 2) return "ic3_w_partly_night";
        return icon3d(code);
    }

    /** Is it day now at the place of the report: the day flag of the hour that matches {@code now} (in {@code tz}, the device zone in the app), else of the first hour, else day. */
    static boolean isDayNow(Report r, long now, java.util.TimeZone tz) {
        if (r.hours.length == 0) return true;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.ROOT);
        f.setTimeZone(tz);
        String key = f.format(new java.util.Date(now));
        for (Hour h : r.hours) if (h.time != null && h.time.startsWith(key)) return h.day;
        return r.hours[0].day;
    }

    /** Drizzle, rain, freezing rain, showers and thunderstorms: the codes that get the rain animation. */
    static boolean isRain(int code) {
        return (code >= 51 && code <= 67) || (code >= 80 && code <= 82) || code >= 95;
    }

    static String label(int code) {
        if (code == 0) return "בהיר";
        if (code == 1) return "בהיר ברובו";
        if (code == 2) return "מעונן חלקית";
        if (code == 3) return "מעונן";
        if (code == 45 || code == 48) return "ערפל";
        if (code >= 51 && code <= 57) return "טפטוף";
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return "גשם";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "שלג";
        if (code >= 95) return "סופת רעמים";
        return "";
    }

    /** European AQI bands. */
    static String aqiLabel(int aqi) {
        if (aqi < 0) return "—";
        if (aqi <= 20) return "טוב מאוד";
        if (aqi <= 40) return "טוב";
        if (aqi <= 60) return "בינוני";
        if (aqi <= 80) return "גרוע";
        if (aqi <= 100) return "גרוע מאוד";
        return "מסוכן";
    }

    static int aqiColor(int aqi) {
        if (aqi < 0) return 0xFF9AA5B8;
        if (aqi <= 20) return 0xFF3DDC97;
        if (aqi <= 40) return 0xFF8BDC5A;
        if (aqi <= 60) return 0xFFFFC857;
        if (aqi <= 80) return 0xFFFF9A4D;
        return 0xFFFF5D5D;
    }

    /** Names the app and where it lives (the public repo), as MET Norway's terms ask; no personal details. */
    private static final String USER_AGENT = "SmartHome-Android github.com/falkoef/smart-home";

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", USER_AGENT);   // MET Norway rejects anonymous clients
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (in != null && (n = in.read(buf)) > 0) bos.write(buf, 0, n);
            String text = bos.toString("UTF-8");
            if (status >= 400) {
                String reason = "HTTP " + status;   // MET Norway answers 403/429 with HTML or plain text: not worth showing
                try { reason = new JSONObject(text).optString("reason", reason); } catch (Exception ignored) { }
                throw new Exception(reason);
            }
            return text;
        } finally {
            c.disconnect();
        }
    }
}
