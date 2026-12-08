package com.elchanan.smarthome;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * MET Norway locationforecast 2.0 (free, no key, CC BY 4.0: the widget credits it) as a forecast source.
 * The "compact" answer is one list of UTC time steps: hourly for the first days, then 6-hourly. It is converted to the
 * same {@link Weather.Report} the Open-Meteo path produces: 24 hours from the current local hour, and 5 days built
 * by grouping the steps by local date (there is no daily endpoint).
 *
 * Pure logic (no Android); the time zone and "now" are arguments so the parser is deterministic in tests. Tolerant:
 * every field is optional. Written from the public documentation, not run against the live service from the
 * development sandbox.
 */
final class MetNo {

    static final String URL = "https://api.met.no/weatherapi/locationforecast/2.0/compact?";

    private MetNo() {}

    /** Blocking. Throws on a network or HTTP error (MET Norway answers 403 to an anonymous User-Agent, 429 when asked too often). */
    static Weather.Report fetch(double lat, double lon) throws Exception {
        // lat/lon with at most 4 decimals: MET Norway rejects more.
        String body = Weather.get(URL + String.format(Locale.ROOT, "lat=%.4f&lon=%.4f", lat, lon));
        return parse(body, TimeZone.getDefault(), System.currentTimeMillis());
    }

    private static final class Step {
        long at;          // UTC millis
        String date;      // local yyyy-MM-dd
        int hour;         // local hour
        double temp = Double.NaN;
        double max = Double.NaN, min = Double.NaN;   // from the 6-hour summary when there is one
        int humidity = -1;
        String symbol1 = "", symbol6 = "", symbol12 = "";
        int rain = -1;    // probability %, only when the answer has one

        String symbol() {
            return !symbol1.isEmpty() ? symbol1 : !symbol6.isEmpty() ? symbol6 : symbol12;
        }
    }

    static Weather.Report parse(String json, TimeZone tz, long now) throws Exception {
        JSONObject o = new JSONObject(json);
        JSONObject props = o.optJSONObject("properties");
        JSONArray ts = props == null ? null : props.optJSONArray("timeseries");
        if (ts == null || ts.length() == 0) throw new Exception("תשובה בלי תחזית");

        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        in.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat dateF = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), hourF = new SimpleDateFormat("HH", Locale.ROOT);
        dateF.setTimeZone(tz);
        hourF.setTimeZone(tz);

        java.util.List<Step> steps = new java.util.ArrayList<>();
        for (int i = 0; i < ts.length(); i++) {
            JSONObject e = ts.optJSONObject(i);
            if (e == null) continue;
            Date d = in.parse(e.optString("time", ""), new java.text.ParsePosition(0));
            JSONObject data = e.optJSONObject("data");
            JSONObject inst = data == null ? null : data.optJSONObject("instant");
            JSONObject det = inst == null ? null : inst.optJSONObject("details");
            if (d == null || det == null || !det.has("air_temperature")) continue;
            if (d.getTime() + 3600_000L <= now) continue;   // the step that covers the current hour is the first one kept
            Step s = new Step();
            s.at = d.getTime();
            s.date = dateF.format(d);
            s.hour = Integer.parseInt(hourF.format(d));
            s.temp = det.optDouble("air_temperature");
            s.humidity = det.has("relative_humidity") ? (int) Math.round(det.optDouble("relative_humidity", -1)) : -1;
            JSONObject n1 = data.optJSONObject("next_1_hours"), n6 = data.optJSONObject("next_6_hours"), n12 = data.optJSONObject("next_12_hours");
            s.symbol1 = symbol(n1);
            s.symbol6 = symbol(n6);
            s.symbol12 = symbol(n12);
            JSONObject d6 = n6 == null ? null : n6.optJSONObject("details");
            if (d6 != null) {
                s.max = d6.optDouble("air_temperature_max", Double.NaN);
                s.min = d6.optDouble("air_temperature_min", Double.NaN);
            }
            JSONObject d1 = n1 == null ? null : n1.optJSONObject("details");
            if (d1 != null && d1.has("probability_of_precipitation")) s.rain = (int) Math.round(d1.optDouble("probability_of_precipitation", -1));
            steps.add(s);
        }
        if (steps.isEmpty()) throw new Exception("תשובה בלי נתונים לשעות הקרובות");

        Step first = steps.get(0);
        Weather.Report r = new Weather.Report();
        r.source = Weather.SRC_METNO;
        r.temp = first.temp;
        r.humidity = first.humidity;
        r.code = wmo(first.symbol());

        // 24 hours: the steps are hourly for the first days
        int hn = 0;
        while (hn < steps.size() && hn < 24 && !steps.get(hn).symbol1.isEmpty()) hn++;
        r.hours = new Weather.Hour[hn];
        SimpleDateFormat hourKey = new SimpleDateFormat("yyyy-MM-dd'T'HH':00'", Locale.ROOT);
        hourKey.setTimeZone(tz);
        for (int i = 0; i < hn; i++) {
            Step s = steps.get(i);
            Weather.Hour h = new Weather.Hour();
            h.time = hourKey.format(new Date(s.at));
            h.code = wmo(s.symbol1);
            h.temp = s.temp;
            h.rain = s.rain;
            h.day = !s.symbol1.endsWith("_night");
            r.hours[i] = h;
        }

        // 5 days by local date. Today covers only the hours still ahead, so its high/low are of the rest of the day.
        java.util.List<String> dates = new java.util.ArrayList<>();
        for (Step s : steps) if (!dates.contains(s.date)) dates.add(s.date);
        int dn = Math.min(5, dates.size());
        r.days = new Weather.Day[dn];
        for (int i = 0; i < dn; i++) {
            String date = dates.get(i);
            Weather.Day day = new Weather.Day();
            day.date = date;
            day.max = Double.NEGATIVE_INFINITY;
            day.min = Double.POSITIVE_INFINITY;
            int best = Integer.MAX_VALUE;
            String sym = "";
            for (Step s : steps) {
                if (!s.date.equals(date)) continue;
                day.max = Math.max(day.max, Double.isNaN(s.max) ? s.temp : Math.max(s.max, s.temp));
                day.min = Math.min(day.min, Double.isNaN(s.min) ? s.temp : Math.min(s.min, s.temp));
                String sy = s.symbol();
                int dist = Math.abs(s.hour - 12);
                if (!sy.isEmpty() && dist < best) {
                    best = dist;
                    sym = sy;
                }
            }
            day.code = wmo(sym);
            r.days[i] = day;
        }
        return r;
    }

    private static String symbol(JSONObject period) {
        JSONObject sum = period == null ? null : period.optJSONObject("summary");
        return sum == null ? "" : sum.optString("symbol_code", "");
    }

    /** MET Norway symbol code (clearsky_day, lightrainshowers_night, heavysnowandthunder...) to the closest WMO weather code. */
    static String base(String symbol) {
        String s = symbol == null ? "" : symbol.toLowerCase(Locale.ROOT);
        int u = s.lastIndexOf('_');
        if (u > 0 && (s.endsWith("_day") || s.endsWith("_night") || s.endsWith("_polartwilight"))) s = s.substring(0, u);
        return s;
    }

    static int wmo(String symbol) {
        String s = base(symbol);
        if (s.contains("thunder")) return 95;
        if (s.contains("snow") || s.contains("sleet")) return 73;
        if (s.contains("rain")) return s.contains("heavy") ? 65 : 61;
        if (s.contains("fog")) return 45;
        if (s.contains("partlycloudy")) return 2;
        if (s.contains("cloudy")) return 3;
        if (s.contains("fair")) return 1;
        if (s.contains("clearsky")) return 0;
        return 2;   // anything new: a neutral "partly cloudy"
    }
}
