import com.elchanan.smarthome.*;

import java.lang.reflect.*;
import java.util.*;

import org.json.*;

/** Plain-JVM checks of the pure logic. Run via test/run.sh. */
public class ModelTest {
    static int failed;

    static Object fld(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failed++;
    }

    static Object call(String cls, String name, Class<?>[] types, Object... args) throws Exception {
        Class<?> c = Class.forName("com.elchanan.smarthome." + cls);
        Method m = c.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(null, args);
    }

    static long atTa(int y, int m0, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jerusalem"));
        c.clear();
        c.set(y, m0, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static long at(int y, int m0, int d, int h, int mi) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m0, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static Device dev(String id, String name, String cat, boolean online, String... codes) throws Exception {
        JSONObject o = new JSONObject().put("id", id).put("name", name).put("category", cat).put("online", online);
        JSONArray st = new JSONArray();
        for (String c : codes) st.put(new JSONObject().put("code", c).put("value", false));
        o.put("status", st);
        Method m = Device.class.getDeclaredMethod("parse", JSONObject.class);
        m.setAccessible(true);
        return (Device) m.invoke(null, o);
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        // Quiet hours: window wrapping midnight, empty window, DST day (Israel: clocks forward 2027-03-26 at 02:00).
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"));
        long t2330 = at(2026, 11, 6, 23, 30), t0300 = at(2026, 11, 7, 3, 0), t1200 = at(2026, 11, 7, 12, 0);
        Class<?>[] qi = {int.class, int.class, long.class};
        check((Boolean) call("QuietHours", "isQuiet", qi, 23 * 60, 6 * 60, t2330), "quiet: 23:30 inside 23:00-06:00");
        check((Boolean) call("QuietHours", "isQuiet", qi, 23 * 60, 6 * 60, t0300), "quiet: 03:00 inside 23:00-06:00");
        check(!(Boolean) call("QuietHours", "isQuiet", qi, 23 * 60, 6 * 60, t1200), "quiet: 12:00 outside 23:00-06:00");
        check(!(Boolean) call("QuietHours", "isQuiet", qi, 6 * 60, 6 * 60, t0300), "quiet: from == to is never quiet");
        check((Boolean) call("QuietHours", "isQuiet", qi, 1 * 60, 5 * 60, t0300), "quiet: 03:00 inside 01:00-05:00");
        check((Long) call("QuietHours", "next", new Class[]{int.class, long.class}, 6 * 60, t1200) == at(2026, 11, 8, 6, 0), "next 06:00 from 12:00 is tomorrow");
        check((Long) call("QuietHours", "next", new Class[]{int.class, long.class}, 6 * 60, at(2026, 11, 7, 6, 0)) == at(2026, 11, 8, 6, 0), "next is strictly after now");
        check((Long) call("QuietHours", "nextChange", qi, 23 * 60, 6 * 60, t1200) == at(2026, 11, 7, 23, 0), "nextChange from noon is the window start");
        check((Long) call("QuietHours", "nextChange", qi, 23 * 60, 6 * 60, t2330) == at(2026, 11, 7, 6, 0), "nextChange inside is the window end");
        check((Long) call("QuietHours", "nextChange", qi, 5, 5, t1200) == -1L, "nextChange empty window is -1");
        check((Long) call("QuietHours", "next", new Class[]{int.class, long.class}, 6 * 60, at(2027, 2, 25, 12, 0)) == at(2027, 2, 26, 6, 0), "DST day: 06:00 stays 06:00 on the clock");
        check((Long) call("QuietHours", "next", new Class[]{int.class, long.class}, 2 * 60 + 30, at(2027, 2, 25, 12, 0)) > at(2027, 2, 25, 12, 0), "DST gap: 02:30 does not loop");
        check("06:05".equals(call("QuietHours", "fmt", new Class[]{int.class}, 365)), "fmt 06:05");
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // End of Shabbat in Tel Aviv vs. published Hebcal times (8.5 degrees), within a minute.
        String[][] sh = {{"2026-12-12", "17:17"}, {"2026-12-19", "17:19"}, {"2027-03-13", "18:23"}, {"2027-06-19", "20:32"}, {"2027-09-11", "19:29"}};
        for (String[] e : sh) {
            String[] p = e[0].split("-");
            long ms = (Long) call("Shabbat", "endMs", new Class[]{int.class, int.class, int.class},
                    Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]));
            String got = (String) call("Shabbat", "endLabel", new Class[]{long.class}, ms - 3600_000L);
            String[] g = got.split(":"), w = e[1].split(":");
            int diff = Math.abs(Integer.parseInt(g[0]) * 60 + Integer.parseInt(g[1]) - Integer.parseInt(w[0]) * 60 - Integer.parseInt(w[1]));
            check(diff <= 1, "Shabbat end " + e[0] + " " + got + " ~ " + e[1]);
        }
        Calendar fri = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jerusalem"));
        fri.clear(); fri.set(2026, 11, 11, 12, 0, 0);
        check(call("Shabbat", "endLabel", new Class[]{long.class}, fri.getTimeInMillis()) == null, "no label on Friday");
        long endSat = (Long) call("Shabbat", "endMs", new Class[]{int.class, int.class, int.class}, 2026, 11, 12);
        Class<?>[] lt = {long.class};
        fri.set(2026, 11, 12, 0, 0, 0);
        check(String.valueOf(call("Shabbat", "text", lt, fri.getTimeInMillis())).startsWith("צאת השבת"), "Saturday 00:00 shows end time");
        check("השבת יצאה".equals(call("Shabbat", "text", lt, endSat + 60_000L)), "just after the end: השבת יצאה");
        check(call("Shabbat", "text", lt, endSat + 31 * 60_000L) == null, "31 min after the end: nothing");
        check(call("Shabbat", "text", lt, endSat - 1000L) != null, "just before the end: still the end time");
        fri.set(2026, 11, 13, 12, 0, 0);
        check(call("Shabbat", "endLabel", new Class[]{long.class}, fri.getTimeInMillis()) == null, "no label on Sunday");

        // Candle lighting (20 min before sunset) vs Hebcal Tel Aviv; yom tov wording.
        TimeZone jlm = TimeZone.getTimeZone("Asia/Jerusalem");
        Object[][] cl = {{2026, 11, 11, "כניסת שבת", "16:16"}, {2027, 3, 21, "כניסת החג", "18:54"},
                {2027, 5, 10, "כניסת החג", "19:26"}, {2027, 5, 11, "כניסת שבת", "19:27"}};
        for (Object[] e : cl) {
            Calendar day = Calendar.getInstance(jlm);
            day.clear(); day.set((Integer) e[0], (Integer) e[1], (Integer) e[2], 9, 0, 0);
            String t = String.valueOf(call("Shabbat", "text", lt, day.getTimeInMillis()));
            check(t.startsWith((String) e[3]) && t.contains((String) e[4]) && t.contains("שקיעה"),
                    "erev text " + e[0] + "-" + e[1] + "-" + e[2] + ": " + t);
            day.set((Integer) e[0], (Integer) e[1], (Integer) e[2], 23, 0, 0);
            check(call("Shabbat", "text", lt, day.getTimeInMillis()) == null, "erev text gone long after sunset");
            long sun = (Long) call("Shabbat", "timeMs", new Class[]{int.class, int.class, int.class, double.class}, e[0], e[1], e[2], 90.833);
            check(call("Shabbat", "text", lt, sun + 20 * 60_000L) != null, "erev text still up 20 min after sunset");
            check(call("Shabbat", "text", lt, sun + 31 * 60_000L) == null, "erev text gone 31 min after sunset");
        }
        Calendar yt = Calendar.getInstance(jlm);
        yt.clear(); yt.set(2027, 3, 22, 9, 0, 0);   // Thu: first day of Pesach, last rest day of the run
        check(String.valueOf(call("Shabbat", "text", lt, yt.getTimeInMillis())).startsWith("צאת החג "), "chag end on Pesach day");
        yt.set(2027, 3, 24, 9, 0, 0);               // Sat
        check(String.valueOf(call("Shabbat", "text", lt, yt.getTimeInMillis())).startsWith("צאת השבת "), "Saturday end");
        yt.set(2027, 5, 11, 9, 0, 0);               // Fri yom tov: lighting for Shabbat, no end
        check(String.valueOf(call("Shabbat", "text", lt, yt.getTimeInMillis())).startsWith("כניסת שבת"), "yom tov on Friday: Shabbat entry");
        yt.set(2026, 8, 12, 9, 0, 0);               // Sat before Rosh Hashana Sunday: lit from existing flame
        check(call("Shabbat", "text", lt, yt.getTimeInMillis()) == null, "Shabbat into yom tov: nothing");
        yt.set(2026, 8, 13, 9, 0, 0);               // Rosh Hashana Sunday, next day Monday not rest
        check(String.valueOf(call("Shabbat", "text", lt, yt.getTimeInMillis())).startsWith("צאת החג "), "Rosh Hashana end");
        yt.set(2026, 11, 13, 9, 0, 0);
        check(call("Shabbat", "text", lt, yt.getTimeInMillis()) == null, "plain Sunday: nothing");

        Device kitchen = dev("k1", "מתגים מטבח", "kg", true, "switch_1", "switch_2", "countdown_1");
        Device plug = dev("p1", "שעון שבת", "cz", true, "switch_1");
        Device bath = dev("b1", "מתגים אמבטיה", "kg", false, "switch_1", "switch_2", "switch_3");
        List<Device> ds = Arrays.asList(kitchen, plug, bath);

        List<?> tiles = (List<?>) call("Model", "split", new Class[]{List.class}, ds);
        check(tiles.size() == 6, "split: 2+1+3 gangs = 6 tiles (countdown ignored), got " + tiles.size());
        Object t0 = tiles.get(0);
        Method id = t0.getClass().getDeclaredMethod("id");
        id.setAccessible(true);
        check("k1/switch_1".equals(id.invoke(t0)), "tile id = deviceId/code");

        Method dn = Class.forName("com.elchanan.smarthome.Model").getDeclaredMethod("defaultName",
                t0.getClass(), Map.class);
        dn.setAccessible(true);
        check("מתגים מטבח · מתג 1".equals(dn.invoke(null, t0, new HashMap<String, String>())), "multi-gang default name");
        check("שולחן מטבח".equals(dn.invoke(null, t0, Collections.singletonMap("k1/switch_1", "שולחן מטבח"))), "Tuya gang name wins");
        check("שעון שבת".equals(dn.invoke(null, tiles.get(2), new HashMap<String, String>())), "single-gang uses device name");

        // order merge
        List<String> merged = (List<String>) call("Model", "mergeOrder", new Class[]{List.class, List.class},
                new ArrayList<>(Arrays.asList("c", "a", "gone")), new ArrayList<>(Arrays.asList("a", "b", "c")));
        check(merged.equals(Arrays.asList("c", "a", "b")), "mergeOrder keeps saved, drops deleted, appends new: " + merged);

        Device offline = dev("o1", "כבוי", "kg", false);
        List<String> kn = (List<String>) call("Model", "knownIds", new Class[]{List.class, List.class},
                Arrays.asList(kitchen, offline), Arrays.asList("o1/switch_1", "deleted/switch_1", "k1/switch_2"));
        check(kn.contains("o1/switch_1") && !kn.contains("deleted/switch_1") && kn.contains("k1/switch_1"),
                "knownIds keeps switch-less devices still in account, drops deleted: " + kn);
        // move among visible, hidden (offline) stays put in the full order
        List<String> order = new ArrayList<>(Arrays.asList("a", "off", "b", "c"));
        List<String> vis = new ArrayList<>(Arrays.asList("a", "b", "c"));
        boolean moved = (Boolean) call("Model", "move", new Class[]{List.class, List.class, String.class, int.class}, order, vis, "b", -1);
        check(moved && order.equals(Arrays.asList("b", "off", "a", "c")), "move swaps with visible neighbour: " + order);
        check(!(Boolean) call("Model", "move", new Class[]{List.class, List.class, String.class, int.class}, order, vis, "a", -1), "move at edge is a no-op");

        // icons
        check("heater".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "תנור אמבטיה")), "heater by name");
        check("clock".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "cz", "שעון שבת")), "plug named שבת -> clock");
        check("bed".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "יחידת הורים")), "parents -> bed");
        check("dining".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "פינת אוכל")), "dining nook -> dining");
        check("dining".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "חדר אוכל")), "dining room -> dining, not bed");
        check("plant".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "תאורה מרפסת")), "balcony -> plant");
        check("plug".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "cz", "משהו")), "socket category -> plug");
        check("bulb".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "dj", "x")), "dj -> bulb");
        check("generic".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "zzz", "x")), "unknown -> generic");
        check("sofa".equals(call("Model", "defaultIcon", new Class[]{String.class, String.class}, "kg", "תאורה סלון")), "living -> sofa");

        // weather parsing (documented Open-Meteo shape)
        String f = "{\"current\":{\"temperature_2m\":14.2,\"relative_humidity_2m\":63,\"weather_code\":3},"
                + "\"daily\":{\"time\":[\"2026-12-05\",\"2026-12-06\",\"2026-12-07\",\"2026-12-08\",\"2026-12-09\",\"2026-12-10\"],"
                + "\"weather_code\":[3,61,0,95,71,45],\"temperature_2m_max\":[18,17,19,16,12,13],\"temperature_2m_min\":[9,10,8,7,3,4]}}";
        StringBuilder ht = new StringBuilder(), hcd = new StringBuilder(), htp = new StringBuilder();
        for (int i = 0; i < 48; i++) {
            String sep = i == 0 ? "" : ",";
            ht.append(sep).append("\"2026-12-").append(i < 24 ? "08" : "09").append(String.format("T%02d:00", i % 24)).append("\"");
            hcd.append(sep).append(i % 5); htp.append(sep).append(10 + i);
        }
        String fb = f.replace("\"current\":{", "\"current\":{\"time\":\"2026-12-08T14:15\",");
        String fh = fb.substring(0, fb.length() - 1)
                + ",\"hourly\":{\"time\":[" + ht + "],\"weather_code\":[" + hcd + "],\"temperature_2m\":[" + htp + "]}}";
        Object hrep = call("Weather", "parseForecast", new Class[]{String.class}, fh);
        Object[] hrs = (Object[]) fld(hrep, "hours");
        check(hrs.length == 24 && "2026-12-08T14:00".equals(fld(hrs[0], "time")), "24 hours start at the current hour");
        check(((Integer) fld(hrs[0], "rain")) == -1, "missing rain % -> -1");
        Object hrt = call("Weather", "fromJson", new Class[]{String.class}, call("Weather", "toJson",
                new Class[]{Class.forName("com.elchanan.smarthome.Weather$Report")}, hrep));
        check(((Object[]) fld(hrt, "hours")).length == 24, "hours survive toJson/fromJson");
        // MET Norway (compact answer: UTC steps, hourly then 6-hourly; local time zone Asia/Jerusalem = UTC+2 in December)
        {
            java.text.SimpleDateFormat utc = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT);
            utc.setTimeZone(TimeZone.getTimeZone("UTC"));
            long mT0 = atTa(2026, 11, 8, 12, 0);   // 10:00Z
            StringBuilder ts = new StringBuilder();
            long at = mT0;
            for (int i = 0; i < 80; i++) {
                int utcHour = (10 + (i < 60 ? i : 60 + (i - 60) * 6)) % 24;
                String sym = i == 2 ? "heavyrain_day" : i == 24 ? "lightsnow_day" : (utcHour + 2) % 24 >= 6 && (utcHour + 2) % 24 < 19 ? "clearsky_day" : "partlycloudy_night";
                ts.append(i == 0 ? "" : ",").append("{\"time\":\"").append(utc.format(new java.util.Date(at))).append("\",\"data\":{\"instant\":{\"details\":{")
                  .append("\"air_temperature\":").append(10 + i % 10).append(",\"relative_humidity\":").append(60 + i % 3).append("}}");
                if (i < 60) ts.append(",\"next_1_hours\":{\"summary\":{\"symbol_code\":\"").append(sym).append("\"},\"details\":{\"precipitation_amount\":0.0}}");
                ts.append(",\"next_6_hours\":{\"summary\":{\"symbol_code\":\"cloudy\"},\"details\":{");
                ts.append(i == 2 ? "\"air_temperature_max\":25.0" : i == 8 ? "\"air_temperature_min\":5.0" : "\"precipitation_amount\":0.0").append("}}}}");
                at += (i < 59 ? 1 : 6) * 3600_000L;
            }
            String mj = "{\"type\":\"Feature\",\"properties\":{\"meta\":{},\"timeseries\":[" + ts + "]}}";
            TimeZone il = TimeZone.getTimeZone("Asia/Jerusalem");
            long nowM = atTa(2026, 11, 8, 14, 20);
            Class<?>[] mt = {String.class, TimeZone.class, long.class};
            Object mr = call("MetNo", "parse", mt, mj, il, nowM);
            check("metno".equals(fld(mr, "source")), "metno: source");
            check(Math.abs((Double) fld(mr, "temp") - 12) < 1e-9 && (Integer) fld(mr, "humidity") == 62 && (Integer) fld(mr, "code") == 65, "metno: current = the step of the current hour (temp, humidity, code)");
            Object[] mh = (Object[]) fld(mr, "hours");
            check(mh.length == 24 && "2026-12-08T14:00".equals(fld(mh[0], "time")), "metno: 24 hours from the current local hour");
            check("2026-12-09T00:00".equals(fld(mh[10], "time")), "metno: UTC 22:00 is local midnight of the next day");
            check((Boolean) fld(mh[0], "day") && !(Boolean) fld(mh[6], "day"), "metno: day/night from the symbol suffix");
            check((Integer) fld(mh[0], "rain") == -1, "metno: no probability in the answer -> -1");
            Object[] md = (Object[]) fld(mr, "days");
            check(md.length == 5 && "2026-12-08".equals(fld(md[0], "date")) && "2026-12-09".equals(fld(md[1], "date")), "metno: 5 days by local date");
            check((Double) fld(md[0], "max") == 25.0 && (Double) fld(md[0], "min") == 5.0, "metno: today's high/low use the 6-hour summary");
            check((Integer) fld(md[0], "code") == 65 && (Integer) fld(md[1], "code") == 73, "metno: day code from the step nearest local noon");
            boolean empty = false;
            try { call("MetNo", "parse", mt, "{\"properties\":{\"timeseries\":[]}}", il, nowM); } catch (Exception e) { empty = true; }
            check(empty, "metno: an answer without steps is an error");
            String[][] sm = {{"clearsky_day", "0"}, {"fair_night", "1"}, {"partlycloudy_polartwilight", "2"}, {"cloudy", "3"}, {"fog", "45"},
                    {"lightrainshowers_day", "61"}, {"heavyrain", "65"}, {"sleet", "73"}, {"lightsnow", "73"}, {"heavyrainandthunder", "95"}, {"lightssleetshowersandthunder_day", "95"}, {"", "2"}};
            for (String[] m : sm) check(Integer.parseInt(m[1]) == (Integer) call("MetNo", "wmo", new Class[]{String.class}, m[0]), "metno symbol " + m[0] + " -> " + m[1]);
            Object mjson = call("Weather", "fromJson", new Class[]{String.class}, call("Weather", "toJson",
                    new Class[]{Class.forName("com.elchanan.smarthome.Weather$Report")}, mr));
            check("metno".equals(fld(mjson, "source")), "the source survives toJson/fromJson");
        }
        // night icons: moon for a clear sky, moon behind a cloud for partly cloudy, the rest unchanged
        Class<?>[] icn = {int.class, boolean.class};
        check("ic3_moon".equals(call("Weather", "icon3d", icn, 0, false)) && "ic3_moon".equals(call("Weather", "icon3d", icn, 1, false)), "night clear -> moon");
        check("ic3_w_partly_night".equals(call("Weather", "icon3d", icn, 2, false)) && "ic3_w_partly".equals(call("Weather", "icon3d", icn, 2, true)), "night partly cloudy -> moon + cloud, day unchanged");
        check("ic3_w_rain".equals(call("Weather", "icon3d", icn, 61, false)) && "ic3_sun".equals(call("Weather", "icon3d", icn, 0, true)), "night rain unchanged, day clear -> sun");
        {
            // the day flag comes from the hour that matches "now", not from the first hour of a stale cache
            Object hrep2 = call("Weather", "parseForecast", new Class[]{String.class}, fh);
            Object[] hours2 = (Object[]) fld(hrep2, "hours");
            java.lang.reflect.Field dayF = hours2[0].getClass().getDeclaredField("day");
            dayF.setAccessible(true);
            dayF.set(hours2[0], true);     // 14:00 day
            dayF.set(hours2[5], false);    // 19:00 night
            long at19 = atTa(2026, 11, 8, 19, 20), at14 = atTa(2026, 11, 8, 14, 30), late = atTa(2026, 11, 12, 3, 0);
            Class<?>[] dayArgs = {Class.forName("com.elchanan.smarthome.Weather$Report"), long.class, TimeZone.class};
            check(!(Boolean) call("Weather", "isDayNow", dayArgs, hrep2, at19, TimeZone.getTimeZone("Asia/Jerusalem")) && (Boolean) call("Weather", "isDayNow", dayArgs, hrep2, at14, TimeZone.getTimeZone("Asia/Jerusalem")), "day flag of the current hour");
            check((Boolean) call("Weather", "isDayNow", dayArgs, hrep2, late, TimeZone.getTimeZone("Asia/Jerusalem")), "no matching hour: first hour's flag");
        }
        Object rep = call("Weather", "parseForecast", new Class[]{String.class}, f);
        check(rep != null, "forecast parses");
        Object rt = call("Weather", "fromJson", new Class[]{String.class}, call("Weather", "toJson",
                new Class[]{Class.forName("com.elchanan.smarthome.Weather$Report")}, rep));
        check(rt != null, "weather report survives toJson/fromJson");
        check(((Object[]) fld(rt, "hours")).length == 0, "old cached weather (no hours) parses");

        check(((Integer) call("Weather", "parseAqi", new Class[]{String.class}, "{\"current\":{\"european_aqi\":42.4,\"pm2_5\":9}}")) == 42, "aqi parses");
        check(((Integer) call("Weather", "parseAqi", new Class[]{String.class}, "{\"current\":{\"european_aqi\":null}}")) == -1, "null aqi -> -1");
        boolean threw = false;
        try { call("Weather", "parseForecast", new Class[]{String.class}, "{\"error\":true,\"reason\":\"limit\"}"); }
        catch (InvocationTargetException e) { threw = e.getCause().getMessage().equals("limit"); }
        check(threw, "API error surfaces its reason");
        check("w_bolt".equals(call("Weather", "icon", new Class[]{int.class}, 96)) && "w_rain".equals(call("Weather", "icon", new Class[]{int.class}, 63)), "weather code icons");

        // rain animation only for wet codes
        boolean rainOk = true;
        for (int c : new int[]{51, 61, 63, 65, 66, 80, 82, 95, 99}) rainOk &= (Boolean) call("Weather", "isRain", new Class[]{int.class}, c);
        for (int c : new int[]{0, 1, 2, 3, 45, 71, 75, 85}) rainOk &= !(Boolean) call("Weather", "isRain", new Class[]{int.class}, c);
        check(rainOk, "isRain: drizzle/rain/showers/thunder yes, clear/cloud/fog/snow no");
        check("ic3_w_partly".equals(call("Weather", "icon3d", new Class[]{int.class}, 2))
                && "ic3_w_rain".equals(call("Weather", "icon3d", new Class[]{int.class}, 61)), "3D weather icons");

        // drag and drop: hidden ids keep their slots
        List<String> dOrder = new ArrayList<>(Arrays.asList("a", "off", "b", "c", "d"));
        List<String> dVis = Arrays.asList("a", "b", "c", "d");
        boolean dm = (Boolean) call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class}, dOrder, dVis, "d", "a");
        check(dm && dOrder.equals(Arrays.asList("d", "off", "a", "b", "c")), "moveTo to the front keeps hidden slot: " + dOrder);
        dOrder = new ArrayList<>(Arrays.asList("a", "off", "b", "c", "d"));
        List<String> dupOrder = new ArrayList<>(Arrays.asList("w:clock", "w:weather", "t:1", "w:weather", "q:quick"));
        boolean dupOk = (Boolean) call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class},
                dupOrder, Arrays.asList("w:clock", "w:weather", "t:1", "q:quick"), "w:clock", "t:1");
        check(dupOk && dupOrder.equals(Arrays.asList("w:weather", "t:1", "w:clock", "q:quick")), "moveTo with a repeated saved id: no crash, one copy: " + dupOrder);
        List<String> dupOrder2 = new ArrayList<>(Arrays.asList("a", "b", "c"));
        call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class}, dupOrder2, Arrays.asList("a", "b", "b", "c"), "c", "a");
        check(dupOrder2.equals(Arrays.asList("c", "a", "b")), "moveTo with a repeated visible id: " + dupOrder2);
        call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class}, dOrder, dVis, "a", "c");
        check(dOrder.equals(Arrays.asList("b", "off", "c", "a", "d")), "moveTo forward: " + dOrder);
        check(!(Boolean) call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class},
                new ArrayList<>(dOrder), dVis, "a", "zzz"), "moveTo unknown target is a no-op");

        // grid sizing
        int[] expect = {1, 1, 2, 2, 2, 3, 3, 4, 4, 5, 5, 5, 5};
        boolean colsOk = true;
        for (int n = 0; n < expect.length; n++) colsOk &= (Integer) call("Model", "gridCols", new Class[]{int.class}, n) == expect[n];
        check(colsOk, "gridCols grows tiles when there are few");
        Class<?>[] rh = {int.class, int.class, int.class, int.class, int.class};
        check((Integer) call("Model", "rowHeight", rh, 700, 1, 10, 118, 260) == 260, "rowHeight capped at max");
        check((Integer) call("Model", "rowHeight", rh, 700, 3, 10, 118, 260) == 226, "rowHeight fills the space");
        check((Integer) call("Model", "rowHeight", rh, 700, 8, 10, 118, 260) == 118, "rowHeight never below min");
        check((Integer) call("Model", "rowHeight", rh, 0, 2, 10, 118, 260) == 118, "rowHeight unknown space -> min");

        // night mode keeper
        Class<?>[] nk = {List.class};
        check((Integer) call("Model", "nightKeeper", nk, Arrays.asList("סלון", "שולחן סלון", "שולחן מטבח")) == 2, "nightKeeper prefers table+kitchen");
        check((Integer) call("Model", "nightKeeper", nk, Arrays.asList("סלון", "שולחן אוכל")) == 1, "nightKeeper single table");
        check((Integer) call("Model", "nightKeeper", nk, Arrays.asList("שולחן א", "שולחן ב")) == -1, "nightKeeper ambiguous -> none");
        check((Integer) call("Model", "nightKeeper", nk, Arrays.asList("סלון", "מטבח")) == -1, "nightKeeper no table -> none");
        Class<?>[] nk3 = {List.class, List.class, String.class};
        List<String> nn = Arrays.asList("סלון", "מטבח", "שולחן מטבח"), ni = Arrays.asList("a", "b", "c");
        check((Integer) call("Model", "nightKeeper", nk3, nn, ni, "a") == 0, "nightKeeper chosen id wins over name guess");
        check((Integer) call("Model", "nightKeeper", nk3, nn, ni, "") == 2, "nightKeeper empty choice -> name guess");
        check((Integer) call("Model", "nightKeeper", nk3, nn, ni, "gone") == 2, "nightKeeper missing id -> name guess");
        check((Integer) call("Model", "nightKeeper", nk3, Arrays.asList("סלון", "מטבח"), Arrays.asList("a", "b"), "gone") == -1, "nightKeeper missing id and no name -> none");

        check((Boolean) call("Model", "nightSwitchable", new Class[]{String.class}, "bulb")
                && !(Boolean) call("Model", "nightSwitchable", new Class[]{String.class}, "heater")
                && !(Boolean) call("Model", "nightSwitchable", new Class[]{String.class}, "ac"), "nightSwitchable skips heater/ac");

        // --- temperature / humidity sensor ---
        Method parse = Device.class.getDeclaredMethod("parse", JSONObject.class);
        parse.setAccessible(true);
        JSONObject so = new JSONObject().put("id", "s1").put("name", "מד טמפרטורה").put("category", "wsdcg").put("online", true)
                .put("status", new JSONArray()
                        .put(new JSONObject().put("code", "va_temperature").put("value", 199))
                        .put(new JSONObject().put("code", "va_humidity").put("value", 61))
                        .put(new JSONObject().put("code", "battery_percentage").put("value", 19)));
        Device sd = (Device) parse.invoke(null, so);
        check(sd.isClimate() && sd.switches.isEmpty(), "sensor parsed, no switches / tiles");
        check(Math.abs(sd.temperature() - 19.9) < 1e-9, "temperature default scale 1: " + sd.temperature());
        sd.tempScale = 2;
        check(Math.abs(sd.temperature() - 1.99) < 1e-9, "temperature scale 2 from spec");
        check(sd.humidity() == 61 && sd.battery() == 19 && sd.isBatteryLow(), "humidity 61, battery 19 is low");
        sd.tempScale = 1;
        sd.rawTemp = 1990;
        check(Math.abs(sd.temperature() - 19.9) < 1e-9, "raw 1990, no spec: implausible at scale 1, falls back to scale 2");
        sd.tempScaleKnown = true;
        check(Math.abs(sd.temperature() - 199.0) < 1e-9, "known spec scale is never second-guessed");
        JSONObject so2 = new JSONObject().put("id", "s2").put("name", "x").put("category", "wsdcg").put("online", false)
                .put("status", new JSONArray().put(new JSONObject().put("code", "temp_current").put("value", 215)));
        Device sd2 = (Device) parse.invoke(null, so2);
        check(sd2.isClimate() && sd2.humidity() == -1 && sd2.battery() == -1 && !sd2.isBatteryLow(), "alt codes, missing humidity/battery");
        JSONObject so3 = new JSONObject().put("id", "s3").put("name", "x").put("category", "wsdcg").put("online", true)
                .put("status", new JSONArray().put(new JSONObject().put("code", "battery_state").put("value", "low")));
        Device sd3 = (Device) parse.invoke(null, so3);
        check(!sd3.isClimate() && sd3.isBatteryLow(), "battery_state low without temperature is not a climate widget");
        check(!dev("p1", "x", "kg", true, "switch_1").isClimate(), "plain switch is not climate");

        // IR air conditioner
        Class<?>[] I = {int.class};
        check((Integer) call("Model", "acNextMode", I, 4) == 0 && (Integer) call("Model", "acNextMode", I, 0) == 1, "ac mode cycles cool>heat>...>dry>cool");
        check((Integer) call("Model", "acNextWind", I, 3) == 0 && (Integer) call("Model", "acNextWind", I, 1) == 2, "ac wind cycles");
        check((Integer) call("Model", "acNextMode", I, 9) == 0, "ac unknown mode restarts the cycle");
        check((Integer) call("Model", "acNextBarMode", I, 0) == 1 && (Integer) call("Model", "acNextBarMode", I, 1) == 4
                && (Integer) call("Model", "acNextBarMode", I, 4) == 3 && (Integer) call("Model", "acNextBarMode", I, 3) == 0,
                "ac mode button cycles cool>heat>dry>fan>cool");
        check((Integer) call("Model", "acNextBarMode", I, 2) == 0 && (Integer) call("Model", "acNextBarMode", I, -1) == 0,
                "ac mode button: auto or unknown goes to cool");
        check("snowflake".equals(call("Model", "acModeIcon", I, 0)) && "generic".equals(call("Model", "acModeIcon", I, 9)), "ac mode icons");
        check((Integer) call("Model", "acClampTemp", I, 10) == 16 && (Integer) call("Model", "acClampTemp", I, 40) == 30
                && (Integer) call("Model", "acClampTemp", I, 24) == 24, "ac temperature clamped to 16..30");
        check("חימום".equals(call("Model", "acModeName", I, 1)) && "?".equals(call("Model", "acModeName", I, 7)), "ac mode names");
        check("גבוהה".equals(call("Model", "acWindName", I, 3)), "ac wind names");
        Class<?>[] OI = {Object.class, int.class};
        check((Integer) call("Model", "acInt", OI, "26", 0) == 26 && (Integer) call("Model", "acInt", OI, 3, 0) == 3
                && (Integer) call("Model", "acInt", OI, null, 5) == 5 && (Integer) call("Model", "acInt", OI, "x", 5) == 5, "ac values accept numbers and numeric strings");
        check((Boolean) call("Model", "isIrAc", new Class[]{String.class}, "infrared_ac") && !(Boolean) call("Model", "isIrAc", new Class[]{String.class}, "kt"), "IR AC category");

        // Shared album page: a made-up page in the shape Google serves (no real album here).
        String page = "<script>AF_initDataCallback({key: 'ds:0', hash: '1', data:[1], sideChannel: {}});</script>"
                + "<script>AF_initDataCallback({key: 'ds:1', hash: '2', data:[null,["
                + "[\"AF1QipAAA_1\",[\"https://lh3.googleusercontent.com/pw/AAA\",4000,3000,null,[null,null,1]],1700000000000,\"x\"],"
                + "[\"AF1QipBBB-2\",[\"https://lh3.googleusercontent.com/pw/BBB\",1080,1920],1700000001000],"
                + "[\"AF1QipCCC\",[\"https://evil.example/x\",1,1]],"
                + "[\"AF1QipVID\",[\"https://lh3.googleusercontent.com/pw/VID\",1920,1080],1700000002000,null,null,null,null,null,null,{\"76647426\":[10000]}]"
                + "],\"\",[\"AF1QipALBUM\",\"טיול \\\"צפון\\\"\",[1,2]],null,3], sideChannel: {}});</script>";
        Class<?> sa = Class.forName("com.elchanan.smarthome.SharedAlbum");
        Method albumParse = sa.getDeclaredMethod("parse", String.class);
        albumParse.setAccessible(true);
        Object album = albumParse.invoke(null, page);
        Field fItems = album.getClass().getDeclaredField("items"), fTitle = album.getClass().getDeclaredField("title");
        fItems.setAccessible(true);
        fTitle.setAccessible(true);
        List<?> items = (List<?>) fItems.get(album);
        Field fUrl = items.get(0).getClass().getDeclaredField("url"), fId = items.get(0).getClass().getDeclaredField("id");
        fUrl.setAccessible(true);
        fId.setAccessible(true);
        check(items.size() == 2 && "AF1QipAAA_1".equals(fId.get(items.get(0))) && "https://lh3.googleusercontent.com/pw/BBB".equals(fUrl.get(items.get(1))),
                "shared album: photos parsed, foreign hosts dropped");
        check("טיול \"צפון\"".equals(fTitle.get(album)), "shared album: title");
        Field fTaken = items.get(0).getClass().getDeclaredField("takenAt");
        fTaken.setAccessible(true);
        check((Long) fTaken.get(items.get(0)) == 1700000000000L && (Long) fTaken.get(items.get(1)) == 1700000001000L,
                "shared album: the taken-at time of each photo");
        check(albumParse.invoke(null, "<html>Not found</html>") == null && albumParse.invoke(null, "key: 'ds:1', data:{bad") == null,
                "shared album: unreadable page gives null (keep the old photos)");
        Class<?>[] S = {String.class};
        byte[] jpg = new byte[16]; jpg[0] = (byte) 0xFF; jpg[1] = (byte) 0xD8;
        byte[] mp4 = new byte[16]; mp4[4] = 'f'; mp4[5] = 't'; mp4[6] = 'y'; mp4[7] = 'p';
        Method isImg = sa.getDeclaredMethod("isImage", byte[].class);
        isImg.setAccessible(true);
        check((Boolean) isImg.invoke(null, (Object) jpg) && !(Boolean) isImg.invoke(null, (Object) mp4) && !(Boolean) isImg.invoke(null, (Object) new byte[3]),
                "album download: only pictures are kept, a video is not");
        // The real shape of an item (made-up ids and urls): a video has 10 fields and the "76647426" extra key
        // in the last one; a photo has 12 media fields. Same on the first page and on a "next page" answer.
        String vidItem = "[\"AF1QipV1\",[\"https://lh3.googleusercontent.com/pw/V1\",888,1920,null,null,null,null,null,[null,null,1],[123]],1700000000000,\"h\",7200000,1700000001000,[\"AF1QipALB\"],[[2],[31,0,1]],2,"
                + "{\"15\":1,\"76647426\":[31950,null,888,1920,null,4,134,null,[[1,null,888,1920]],0,null,null,null,[\"https://lh3.googleusercontent.com/pw/V1x\"]],\"101428965\":[0,\"a\"],\"525000002\":[[\"AF1QipALB\"]]}]";
        String phoItem = "[\"AF1QipP1\",[\"https://lh3.googleusercontent.com/pw/P1\",1848,4000,null,null,null,null,null,[null,null,1],[456],2,[[1,1,null,1]]],1700000002000,\"h\",7200000,1700000001000,[\"AF1QipALB\"],[[2],[31,0,1]],2,"
                + "{\"15\":1,\"101428965\":[0,\"b\"],\"525000002\":[[\"AF1QipALB\"]]}]";
        String realPage = "<script>AF_initDataCallback({key: 'ds:1', hash: '2', data:[null,[" + vidItem + "," + phoItem + "],\"tok\",[\"AF1QipALB\",\"t\"],null], sideChannel: {}});</script>";
        List<?> realItems = (List<?>) fItems.get(albumParse.invoke(null, realPage));
        check(realItems.size() == 1 && "AF1QipP1".equals(fId.get(realItems.get(0))), "shared album: a video in the real page shape is skipped");
        String vInner = "[null,[" + vidItem + "," + phoItem + "],\"\",null]";
        String rpcBody = ")]}'\n\n99\n" + new org.json.JSONArray().put(new org.json.JSONArray().put("wrb.fr").put("snAcKc").put(vInner).put(org.json.JSONObject.NULL)) + "\n";
        Method parsePage = sa.getDeclaredMethod("parsePage", String.class);
        parsePage.setAccessible(true);
        Object vPg = parsePage.invoke(null, rpcBody);
        List<?> pgItems = vPg == null ? null : (List<?>) fItems.get(vPg);
        check(pgItems != null && pgItems.size() == 1 && "AF1QipP1".equals(fId.get(pgItems.get(0))), "shared album: a video in a next-page answer is skipped");
        check("https://photos.app.goo.gl/AbC123xyz".equals(call("SharedAlbum", "extractLink", S, "תראו את האלבום: https://photos.app.goo.gl/AbC123xyz שלי"))
                && "https://photos.google.com/share/AF1Qip_x-Y?key=k-1_2".equals(call("SharedAlbum", "extractLink", S, " https://photos.google.com/share/AF1Qip_x-Y?key=k-1_2 "))
                && call("SharedAlbum", "extractLink", S, "https://example.com/photos.app.goo.gl/x") == null,
                "shared album: link taken from pasted text, other sites refused");
        check("AF1Qip_a-b.jpg".equals(call("SharedAlbum", "fileName", S, "AF1Qip_a-b")) && "a_b.jpg".equals(call("SharedAlbum", "fileName", S, "a/b")),
                "shared album: safe file names");

        // Albums over 300: the first page gives the album id, key, total and a page token; the rest come by RPC.
        StringBuilder info = new StringBuilder("[\"AF1QipBIG\",\"גדול\"");
        for (int i = 2; i < 19; i++) info.append(",null");
        info.append(",\"KEY_1\",4,650]");
        Object big = albumParse.invoke(null, "<script>AF_initDataCallback({key: 'ds:1', hash: '2', data:[null,["
                + "[\"AF1QipX1\",[\"https://lh3.googleusercontent.com/pw/X1\",10,10]]],\"TOKEN_A\"," + info + ",null,3], sideChannel: {}});</script>");
        Field fNext = big.getClass().getDeclaredField("nextPage"), fAid = big.getClass().getDeclaredField("id"),
                fKey = big.getClass().getDeclaredField("key"), fTotal = big.getClass().getDeclaredField("total");
        for (Field fx : new Field[]{fNext, fAid, fKey, fTotal}) fx.setAccessible(true);
        check("TOKEN_A".equals(fNext.get(big)) && "AF1QipBIG".equals(fAid.get(big)) && "KEY_1".equals(fKey.get(big))
                && (Integer) fTotal.get(big) == 650, "shared album: page token, album id, key and total");
        String req = java.net.URLDecoder.decode(((String) call("SharedAlbum", "pageRequest", new Class[]{String.class, String.class, String.class},
                "AF1QipBIG", "TOKEN_A", "KEY_1")).substring(6), "UTF-8");
        check(req.equals("[[[\"snAcKc\",\"[\\\"AF1QipBIG\\\",\\\"TOKEN_A\\\",null,\\\"KEY_1\\\"]\",null,\"generic\"]]]"),
                "shared album: next-page request");
        String inner = "[null,[[\"AF1QipX2\",[\"https://lh3.googleusercontent.com/pw/X2\",10,10]],"
                + "[\"AF1QipX3\",[\"https://lh3.googleusercontent.com/pw/X3\",10,10]]],\"TOKEN_B\"]";
        String rpc = ")]}'\n\n123\n" + new JSONArray().put(new JSONArray().put("wrb.fr").put("snAcKc").put(inner).put(JSONObject.NULL)) + "\n25\n[[\"e\",4]]\n";
        Object pg = call("SharedAlbum", "parsePage", new Class[]{String.class}, rpc);
        check(pg != null && ((List<?>) fItems.get(pg)).size() == 2 && "TOKEN_B".equals(fNext.get(pg)), "shared album: next page parsed");
        check(call("SharedAlbum", "parsePage", new Class[]{String.class}, ")]}'\n[[\"er\",null]]") == null, "shared album: bad page answer gives null");

        // Album batches: 20 random, never one already shown, history starts over when the album is used up.
        // "Landscape only": wider than tall; square and portrait out; unknown size kept.
        Class<?> itemC = Class.forName("com.elchanan.smarthome.SharedAlbum$Item");
        Constructor<?> mk = itemC.getDeclaredConstructor(String.class, String.class, int.class, int.class);
        mk.setAccessible(true);
        Method land = sa.getDeclaredMethod("landscape", itemC);
        land.setAccessible(true);
        check((Boolean) land.invoke(null, mk.newInstance("a", "u", 4000, 3000))
                && !(Boolean) land.invoke(null, mk.newInstance("b", "u", 3000, 4000))
                && !(Boolean) land.invoke(null, mk.newInstance("c", "u", 2000, 2000))
                && (Boolean) land.invoke(null, mk.newInstance("d", "u", 0, 0)), "shared album: landscape only (square out, unknown size kept)");

        Method pick = sa.getDeclaredMethod("pickBatch", List.class, Set.class, Set.class, int.class, Random.class);
        pick.setAccessible(true);
        List<String> albumNames = new ArrayList<>();
        for (int i = 0; i < 50; i++) albumNames.add("p" + i + ".jpg");
        Set<String> seen = new HashSet<>();
        Object b1 = pick.invoke(null, albumNames, seen, new HashSet<String>(), 20, new Random(1));
        Field fChosen = b1.getClass().getDeclaredField("chosen"), fReset = b1.getClass().getDeclaredField("reset");
        fChosen.setAccessible(true);
        fReset.setAccessible(true);
        List<String> c1 = (List<String>) fChosen.get(b1);
        check(c1.size() == 20 && new HashSet<>(c1).size() == 20 && !(Boolean) fReset.get(b1), "album batch: 20 different photos");
        check(!c1.equals(albumNames.subList(0, 20)), "album batch: random, not the album order");
        seen.addAll(c1);
        List<String> c2 = (List<String>) fChosen.get(pick.invoke(null, albumNames, seen, new HashSet<String>(), 20, new Random(2)));
        check(c2.size() == 20 && Collections.disjoint(c1, c2), "album batch: next batch has only photos not shown yet");
        seen.addAll(c2);
        Object b3 = pick.invoke(null, albumNames, seen, new HashSet<String>(), 20, new Random(3));
        List<String> c3 = (List<String>) fChosen.get(b3);
        Set<String> left = new HashSet<>(albumNames);
        left.removeAll(seen);
        check(c3.size() == 10 && new HashSet<>(c3).equals(left) && !(Boolean) fReset.get(b3),
                "album batch: only the 10 unshown left, no shown photo is downloaded again, history is kept");
        Set<String> disk = new HashSet<>(albumNames.subList(0, 5));
        Object bd = pick.invoke(null, albumNames, new HashSet<String>(albumNames.subList(25, 50)), disk, 20, new Random(6));
        check(((List<?>) fChosen.get(bd)).size() == 20 && ((List<?>) fChosen.get(bd)).containsAll(disk),
                "album batch: unshown photos already on disk are kept, not downloaded again");
        seen.addAll(albumNames);
        Object b4 = pick.invoke(null, albumNames, seen, new HashSet<String>(), 20, new Random(4));
        check(((List<?>) fChosen.get(b4)).size() == 20 && (Boolean) fReset.get(b4), "album batch: all shown, a new round starts");
        Object b5 = pick.invoke(null, Arrays.asList("a.jpg", "b.jpg", "a.jpg"), new HashSet<String>(), new HashSet<String>(), 20, new Random(5));
        check(((List<?>) fChosen.get(b5)).size() == 2 && !(Boolean) fReset.get(b5), "album batch: small album, no duplicates");

        // A new round does not open with the batch that just ended (the photos still on disk).
        Set<String> lastBatch = new HashSet<>(albumNames.subList(0, 20));
        for (int r = 0; r < 10; r++) {
            Object br = pick.invoke(null, albumNames, new HashSet<>(albumNames), lastBatch, 20, new Random(r));
            List<String> cr = (List<String>) fChosen.get(br);
            check((Boolean) fReset.get(br) && cr.size() == 20 && Collections.disjoint(cr, lastBatch),
                    "album batch: new round without the batch just shown (seed " + r + ")");
        }
        Object bs = pick.invoke(null, albumNames.subList(0, 25), new HashSet<>(albumNames.subList(0, 25)), lastBatch, 20, new Random(1));
        List<String> cs = (List<String>) fChosen.get(bs);
        check(cs.size() == 20 && cs.containsAll(albumNames.subList(20, 25)),
                "album batch: small album, new round fills up with the last batch only after the others");

        // When the next batch is due: used up, or only a few waiting with shown ones to replace.
        Method due = sa.getDeclaredMethod("syncDue", Collection.class, Set.class);
        due.setAccessible(true);
        List<String> d20 = albumNames.subList(0, 20);
        check((Boolean) due.invoke(null, new ArrayList<String>(), new HashSet<String>()), "sync due: no photos");
        check(!(Boolean) due.invoke(null, d20, new HashSet<String>()), "sync not due: nothing shown yet");
        check(!(Boolean) due.invoke(null, d20, new HashSet<>(d20.subList(0, 15))), "sync not due: 5 still waiting");
        check((Boolean) due.invoke(null, d20, new HashSet<>(d20.subList(0, 16))), "sync due: only 4 waiting (prefetch)");
        check((Boolean) due.invoke(null, d20, new HashSet<>(d20)), "sync due: all shown");
        check(!(Boolean) due.invoke(null, d20.subList(0, 3), new HashSet<String>()),
                "sync not due: a few left at the album's end, none shown (no sync loop)");
        check((Boolean) due.invoke(null, d20.subList(0, 3), new HashSet<>(d20.subList(0, 1))),
                "sync due: album's end, a shown one to replace");

        // After a reset, the new photos shown during the download stay counted; the old batch does not.
        Method kept = sa.getDeclaredMethod("keptAfterReset", Set.class, Set.class, Set.class);
        kept.setAccessible(true);
        Set<String> shownBefore = new HashSet<>(Arrays.asList("old1", "old2"));
        Set<String> now = new HashSet<>(Arrays.asList("old1", "old2", "new1", "gone"));
        check(kept.invoke(null, now, shownBefore, new HashSet<>(Arrays.asList("new1", "new2"))).equals(new HashSet<>(Arrays.asList("new1"))),
                "reset: keeps only new-batch photos shown during the download");

        // A cut-off download is not a whole picture.
        Method whole = sa.getDeclaredMethod("isComplete", byte[].class);
        whole.setAccessible(true);
        byte[] wjpg = new byte[200];
        wjpg[0] = (byte) 0xFF; wjpg[1] = (byte) 0xD8; wjpg[198] = (byte) 0xFF; wjpg[199] = (byte) 0xD9;
        check((Boolean) whole.invoke(null, (Object) wjpg), "whole picture: JPEG with its end marker");
        check(!(Boolean) whole.invoke(null, (Object) Arrays.copyOf(wjpg, 150)), "whole picture: cut-off JPEG refused");
        byte[] webp = new byte[40];
        webp[0] = 'R'; webp[1] = 'I'; webp[2] = 'F'; webp[3] = 'F'; webp[4] = 32; webp[8] = 'W'; webp[9] = 'E'; webp[10] = 'B'; webp[11] = 'P';
        check((Boolean) whole.invoke(null, (Object) webp) && !(Boolean) whole.invoke(null, (Object) Arrays.copyOf(webp, 30)),
                "whole picture: WebP as long as its header says");

        Method po1 = sa.getDeclaredMethod("playOrder", List.class, Set.class, String.class, Random.class);
        po1.setAccessible(true);
        check(po1.invoke(null, Arrays.asList("a.jpg"), new HashSet<String>(), "a.jpg", new Random(1)).equals(Arrays.asList("a.jpg")),
                "saver order: a batch of one photo works");
        List<String> two = (List<String>) po1.invoke(null, Arrays.asList("a.jpg", "b.jpg"), new HashSet<String>(), "a.jpg", new Random(1));
        check(two.size() == 2 && two.get(0).equals("b.jpg"), "saver order: a batch of two, the photo on screen is not first");

        // Screen saver order: photos not shown yet come first, so a restart does not repeat the batch.
        Method playOrder = sa.getDeclaredMethod("playOrder", List.class, Set.class, String.class, Random.class);
        playOrder.setAccessible(true);
        List<String> batchNames = albumNames.subList(0, 20);
        Set<String> shownSome = new HashSet<>(batchNames.subList(0, 7));
        for (int r = 0; r < 20; r++) {
            List<String> o = (List<String>) playOrder.invoke(null, batchNames, shownSome, null, new Random(r));
            check(o.size() == 20 && new HashSet<>(o).size() == 20
                    && Collections.disjoint(o.subList(0, 13), shownSome) && shownSome.containsAll(o.subList(13, 20)),
                    "saver order: the 13 not shown first, then the 7 shown (seed " + r + ")");
        }
        for (int r = 0; r < 20; r++) {
            List<String> o = (List<String>) playOrder.invoke(null, batchNames, new HashSet<>(batchNames), "p3.jpg", new Random(r));
            check(o.size() == 20 && !"p3.jpg".equals(o.get(0)), "saver order: the photo on screen is not next (seed " + r + ")");
        }

        String h = (String) call("AdminPin", "hash", new Class[]{String.class}, "1234");
        check((Boolean) call("AdminPin", "verify", new Class[]{String.class, String.class}, "1234", h), "admin pin: right code accepted");
        check(!(Boolean) call("AdminPin", "verify", new Class[]{String.class, String.class}, "1235", h), "admin pin: wrong code refused");
        check(!(Boolean) call("AdminPin", "verify", new Class[]{String.class, String.class}, "12345", h), "admin pin: 5 digits refused");
        check(!(Boolean) call("AdminPin", "valid", new Class[]{String.class}, "12a4"), "admin pin: only digits");
        check(!h.contains("1234"), "admin pin: stored as a hash");


        // ---- HolidayMode (spike): add Tuesday to Tuya automation timers ----
        {
            JSONObject auto = new JSONObject("{\"automation_id\":\"a1\",\"enabled\":true,\"status\":\"1\",\"name\":\"הדלקת אורות שבת\","
                    + "\"background\":\"x.png\",\"match_type\":1,"
                    + "\"conditions\":[{\"entity_id\":\"timer\",\"entity_type\":6,\"order_num\":1,\"display\":{\"date\":\"20260101\",\"loops\":\"0000011\",\"time\":\"16:30\",\"timezone_id\":\"Asia/Jerusalem\"}},"
                    + "{\"entity_id\":\"d1\",\"entity_type\":1,\"display\":{\"code\":\"switch_1\",\"operator\":\"==\",\"value\":true}}],"
                    + "\"preconditions\":[{\"cond_type\":\"timeCheck\",\"display\":{\"start\":\"00:00\",\"end\":\"23:59\",\"loops\":\"0000011\",\"timezone_id\":\"Asia/Jerusalem\"}}],"
                    + "\"actions\":[{\"action_executor\":\"dpIssue\",\"entity_id\":\"d2\"},{\"action_executor\":\"delay\"}]}");
            HolidayMode.Plan p = HolidayMode.plan(auto, HolidayMode.TUESDAY);
            check(p.changed == 2 && p.body != null, "holiday: timer and timeCheck both get Tuesday");
            check("0010011".equals(p.body.getJSONArray("conditions").getJSONObject(0).getJSONObject("display").getString("loops")),
                    "holiday: timer loops 0000011 -> 0010011");
            check("0010011".equals(p.body.getJSONArray("preconditions").getJSONObject(0).getJSONObject("display").getString("loops")),
                    "holiday: precondition loops updated too");
            check("0000011".equals(auto.getJSONArray("conditions").getJSONObject(0).getJSONObject("display").getString("loops")),
                    "holiday: original detail is not mutated");
            check(!p.body.has("automation_id") && !p.body.has("enabled") && !p.body.has("status"), "holiday: body has no id/enabled/status");
            check(p.body.getJSONArray("actions").length() == 2 && p.body.getJSONArray("conditions").length() == 2
                    && "x.png".equals(p.body.getString("background")) && p.body.getInt("match_type") == 1, "holiday: other fields copied verbatim");
            check(!p.body.has("condition_rule"), "holiday: no condition_rule unless match_type 3");
            check(HolidayMode.verify(p.body, p.body) == null, "holiday: verify passes on identical");
            check(HolidayMode.verify(p.body, HolidayMode.copyBody(auto)) != null, "holiday: verify catches wrong loops");
            check("ו, ש".equals(HolidayMode.daysLabel("0000011")) && "חד-פעמי".equals(HolidayMode.daysLabel("0000000")), "holiday: days label");
            check("ו, ש".equals(HolidayMode.summary(auto)), "holiday: summary dedups equal loops");

            JSONObject again = HolidayMode.plan(new JSONObject(p.body.toString()), HolidayMode.TUESDAY).body == null ? p.body : null;
            check(again == p.body, "holiday: already has Tuesday -> no PUT");

            JSONObject noBg = new JSONObject("{\"name\":\"n\",\"match_type\":1,\"background\":null,\"conditions\":[{\"entity_type\":6,\"display\":{\"loops\":\"0000011\"}}],\"actions\":[]}");
            check("".equals(HolidayMode.copyBody(noBg).opt("background")), "holiday: null background is sent as empty string (Tuya 1102)");
            check("".equals(HolidayMode.copyBody(new JSONObject("{\"name\":\"n\"}")).opt("background")), "holiday: missing background is sent as empty string");
            check("x.png".equals(HolidayMode.copyBody(auto).opt("background")), "holiday: a real background is kept");

            JSONObject withDev = new JSONObject("{\"conditions\":[{\"entity_id\":\"timer\",\"entity_type\":6},{\"entity_id\":\"dc\",\"entity_type\":1},{\"entity_id\":\"w\",\"entity_type\":3}],"
                    + "\"actions\":[{\"action_executor\":\"dpIssue\",\"entity_id\":\"d1\"},{\"action_executor\":\"delay\"},{\"action_executor\":\"dpIssue\",\"entity_id\":\"d1\"},{\"action_executor\":\"irIssue\",\"entity_id\":\"d2\"}]}");
            check(HolidayMode.deviceIds(withDev).equals(java.util.Arrays.asList("d1", "d2", "dc")), "holiday: deviceIds = action devices + device conditions, no timer/weather");

            JSONObject once = new JSONObject("{\"name\":\"n\",\"match_type\":1,\"conditions\":[{\"entity_type\":6,\"display\":{\"loops\":\"0000000\",\"time\":\"10:00\"}}],\"actions\":[]}");
            check(HolidayMode.plan(once, HolidayMode.TUESDAY).body == null, "holiday: one-time timer is skipped");
            JSONObject rule3 = new JSONObject("{\"name\":\"n\",\"match_type\":3,\"condition_rule\":\"1&&2\",\"conditions\":[{\"entity_type\":6,\"display\":{\"loops\":\"0000010\"}}],\"actions\":[]}");
            check("1&&2".equals(HolidayMode.plan(rule3, 2).body.optString("condition_rule")), "holiday: condition_rule kept for match_type 3");
            JSONObject none = new JSONObject("{\"name\":\"n\",\"match_type\":1,\"conditions\":[{\"entity_type\":1,\"display\":{}}],\"actions\":[]}");
            check(HolidayMode.plan(none, 2).body == null && !HolidayMode.plan(none, 2).notes.isEmpty(), "holiday: no timer -> nothing to do, with a note");
        }


        // ---- YomTov table and one-time holiday copies ----
        {
            java.util.List<YomTov.Segment> yrh = YomTov.segments("20260901", "20260915");
            check(yrh.size() == 1 && yrh.get(0).days.size() == 2 && "20260911".equals(yrh.get(0).erev)
                    && "20260912".equals(yrh.get(0).days.get(0)), "yomtov: Rosh Hashana 2026 is Sat-Sun 12-13.9, erev Fri 11.9");
            check(YomTov.segments("20270101", "20271231").size() == 7, "yomtov: 2027 has 7 holiday segments in Israel");
            check(YomTov.weekday("20270422") == Calendar.THURSDAY && "20270421".equals(YomTov.addDays("20270422", -1)), "yomtov: weekday and addDays");
            check(YomTov.segments("20450101", "20451231").size() == 7, "yomtov: table reaches 2045");

            String src = "{\"name\":\"הדלקת\",\"background\":\"b\",\"match_type\":1,"
                    + "\"conditions\":[{\"entity_id\":\"timer\",\"entity_type\":6,\"order_num\":1,\"display\":{\"date\":\"20260101\",\"loops\":\"0000010\",\"time\":\"16:30\",\"timezone_id\":\"Asia/Jerusalem\"}},"
                    + "{\"entity_id\":\"timer\",\"entity_type\":6,\"order_num\":2,\"display\":{\"date\":\"20260101\",\"loops\":\"0000001\",\"time\":\"09:00\",\"timezone_id\":\"Asia/Jerusalem\"}}],"
                    + "\"preconditions\":[{\"cond_type\":\"timeCheck\",\"display\":{\"start\":\"00:00\",\"end\":\"23:59\",\"loops\":\"0000011\"}}],\"actions\":[{\"action_executor\":\"dpIssue\"}]}";
            JSONObject ya = new JSONObject(src);
            YomTov.Segment pesach = YomTov.segments("20270401", "20270425").get(0);   // Thu 22.4.2027, erev Wed
            HolidayMode.CopyPlan cp = HolidayMode.planCopy(ya, pesach, "20270301");
            check(cp.firings.size() == 2 && cp.firings.contains("20270421 16:30") && cp.firings.contains("20270422 09:00"),
                    "copy: Friday timer -> erev Wed, Saturday timer -> chag Thu");
            JSONArray cc = cp.body.getJSONArray("conditions");
            check(cc.length() == 2 && "0000000".equals(cc.getJSONObject(0).getJSONObject("display").getString("loops"))
                    && "20270421".equals(cc.getJSONObject(0).getJSONObject("display").getString("date")), "copy: one-time timers with dates");
            check(cp.body.getString("name").startsWith("הדלקת (חג") && cp.body.getInt("match_type") == 1, "copy: name marked, match any");
            check("1111111".equals(cp.body.getJSONArray("preconditions").getJSONObject(0).getJSONObject("display").getString("loops")),
                    "copy: weekday window opened");
            check("0000010".equals(ya.getJSONArray("conditions").getJSONObject(0).getJSONObject("display").getString("loops")), "copy: source not mutated");

            YomTov.Segment rh2 = YomTov.segments("20260901", "20260915").get(0);
            HolidayMode.CopyPlan yc2 = HolidayMode.planCopy(ya, rh2, "20260901");
            check(yc2.firings.size() == 1 && yc2.firings.contains("20260913 09:00") && !yc2.warnings.isEmpty(),
                    "copy: Sat-Sun holiday leaves Fri/Sat to the original, only Sunday needs a copy, with a warning");
            check(HolidayMode.planCopy(ya, pesach, "20270430").body == null, "copy: past dates are dropped");
            JSONObject dev = new JSONObject("{\"name\":\"n\",\"conditions\":[{\"entity_type\":1,\"display\":{}}],\"actions\":[]}");
            check(HolidayMode.planCopy(dev, pesach, "20270301").body == null, "copy: non-timer condition is not supported");
        }


        // ---- HolidayCopies with a fake Tuya ----
        {
            final java.util.Map<String, JSONObject> store = new java.util.LinkedHashMap<>();
            final String[] mode = {""};   // "bg": reject empty background, "noid": create returns no id, "fail": create fails
            final int[] seq = {0};
            JSONObject src = new JSONObject("{\"automation_id\":\"s1\",\"enabled\":true,\"name\":\"הדלקת אורות שבת\",\"background\":null,\"match_type\":1,"
                    + "\"conditions\":[{\"entity_id\":\"timer\",\"entity_type\":6,\"order_num\":1,\"display\":{\"date\":\"20260101\",\"loops\":\"0000010\",\"time\":\"16:30\"}}],"
                    + "\"actions\":[{\"action_executor\":\"dpIssue\"}]}");
            store.put("s1", src);
            final java.util.List<String> enabled = new java.util.ArrayList<>();
            HolidayCopies.Cloud cloud = new HolidayCopies.Cloud() {
                public JSONObject get(long h, String id) throws Exception { return store.get(id); }
                public String create(long h, JSONObject body) throws Exception {
                    if ("fail".equals(mode[0])) throw new TuyaClient.ApiException("1100", "param is empty");
                    if ("bg".equals(mode[0]) && body.optString("background").isEmpty()) throw new TuyaClient.ApiException("1102", "background param is null");
                    if ("lost".equals(mode[0])) return "";   // created, but no id and nothing to find by name
                    String id = "c" + (++seq[0]);
                    store.put(id, new JSONObject(body.toString()).put("name", body.getString("name")));
                    return "noid".equals(mode[0]) ? "" : id;
                }
                public void enable(long h, String id, boolean on) throws Exception {
                    if ("enablefail".equals(mode[0])) throw new TuyaClient.ApiException("1100", "cannot enable");
                    enabled.add(id);
                }
                public void delete(long h, String id) throws Exception { if (store.remove(id) == null) throw new TuyaClient.ApiException("1100", "gone"); }
                public String findByName(long h, String name) {
                    for (java.util.Map.Entry<String, JSONObject> e : store.entrySet()) if (name.equals(e.getValue().optString("name"))) return e.getKey();
                    return "";
                }
            };
            HolidayCopies.Auto au = new HolidayCopies.Auto();
            au.homeId = 1; au.id = "s1"; au.name = "הדלקת אורות שבת";
            java.util.List<HolidayCopies.Auto> autos = java.util.Arrays.asList(au);
            java.util.List<HolidayCopies.Copy> known = new java.util.ArrayList<>();

            HolidayCopies.Result r1 = HolidayCopies.sync(cloud, autos, known, "20270415", 14);
            known.addAll(r1.created);
            check(r1.created.size() == 2 && !r1.failed && store.size() == 3 && enabled.contains("c1"), "copies: creates and enables a copy for each of Pesach I and VII");
            check("20270422".equals(r1.created.get(0).lastDay) && "20270428".equals(r1.created.get(1).lastDay), "copies: lastDay is the last holiday day");
            HolidayCopies.Result r2 = HolidayCopies.sync(cloud, autos, known, "20270416", 14);
            check(r2.created.isEmpty() && store.size() == 3, "copies: a second run creates no duplicate");
            HolidayCopies.Result r3 = HolidayCopies.sync(cloud, autos, known, "20270423", 3);
            known.removeAll(r3.removed);
            check(r3.removed.size() == 1 && store.size() == 2 && known.size() == 1, "copies: only the finished holiday copy is deleted");

            mode[0] = "bg";
            HolidayCopies.Result r4 = HolidayCopies.sync(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(r4.created.size() == 2 && store.get(r4.created.get(0).id).optString("background").startsWith("https://"), "copies: background retried with the sample image");
            mode[0] = "noid";
            HolidayCopies.Result r5 = HolidayCopies.sync(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(r5.created.size() == 2 && !r5.created.get(0).id.isEmpty(), "copies: id found by name when Tuya returns none");
            mode[0] = "fail";
            HolidayCopies.Result r6 = HolidayCopies.sync(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(r6.failed && r6.created.isEmpty() && r6.details != null && r6.details.contains("1100"), "copies: failure is reported with details, nothing recorded");
            mode[0] = "enablefail";
            java.util.List<HolidayCopies.Copy> kn2 = new java.util.ArrayList<>();
            HolidayCopies.Result r6b = HolidayCopies.sync(cloud, autos, kn2, "20270415", 14);
            kn2.addAll(r6b.created);
            check(r6b.created.size() == 2 && !r6b.failed, "copies: a failed enable keeps the copy tracked (warning only)");
            check(HolidayCopies.sync(cloud, autos, kn2, "20270416", 14).created.isEmpty(), "copies: no duplicate after a failed enable");
            mode[0] = "lost";
            store.keySet().removeIf(k -> k.startsWith("c"));   // no earlier copy with the same name to be found
            int before = store.size();
            HolidayCopies.Result r6c = HolidayCopies.sync(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(r6c.failed && r6c.unresolved && r6c.created.isEmpty() && store.size() == before, "copies: an untracked copy stops the run and is reported");
            mode[0] = "";
            HolidayCopies.Copy ghost = new HolidayCopies.Copy();
            ghost.homeId = 1; ghost.id = "deleted-by-hand"; ghost.name = "no such copy"; ghost.sourceId = "s1"; ghost.seg = "x"; ghost.lastDay = "20270101";
            HolidayCopies.Result r6d = HolidayCopies.sync(cloud, new java.util.ArrayList<HolidayCopies.Auto>(), java.util.Arrays.asList(ghost), "20270415", 14);
            check(r6d.removed.size() == 1 && !r6d.failed, "copies: a copy already deleted in Smart Life leaves the list");
            HolidayCopies.Result r7 = HolidayCopies.test(cloud, au, "20261206", "00:30");
            check(r7.created.size() == 1 && "test".equals(r7.created.get(0).seg) && store.get(r7.created.get(0).id).getJSONArray("conditions").getJSONObject(0)
                    .getJSONObject("display").getString("date").equals("20261206"), "copies: test copy is one-time for today");
            HolidayCopies.Result r8 = HolidayCopies.deleteAll(cloud, r7.created);
            check(r8.removed.size() == 1 && !r8.failed, "copies: delete all");

            check(HolidayCopies.quietDay("20270423") && HolidayCopies.quietDay("20270421") && !HolidayCopies.quietDay("20270420"),
                    "copies: quiet on Friday, erev and chag, not before");
            check(HolidayCopies.parseCopies(HolidayCopies.copiesJson(r1.created)).size() == 2
                    && HolidayCopies.parseAutos(HolidayCopies.autosJson(autos)).get(0).id.equals("s1"), "copies: prefs JSON round-trips");
            check(HolidayCopies.nextHoliday("20270415", 14) != null && HolidayCopies.nextHoliday("20270501", 14) == null, "copies: next holiday within a window");

            // firings are stored with the copy; copies saved by an older version (no key) still load
            check(r1.created.get(0).firings.equals(java.util.Arrays.asList("20270421 16:30")) && !r1.created.get(1).firings.isEmpty(),
                    "copies: a created copy knows when it fires");
            check(HolidayCopies.parseCopies(HolidayCopies.copiesJson(r1.created)).get(0).firings.equals(r1.created.get(0).firings), "copies: firings round-trip in prefs");
            java.util.List<HolidayCopies.Copy> old = HolidayCopies.parseCopies("[{\"homeId\":1,\"id\":\"x\",\"name\":\"n\",\"sourceId\":\"s1\",\"seg\":\"20270422\",\"lastDay\":\"20270422\"}]");
            check(old.size() == 1 && old.get(0).firings.isEmpty() && "20270422".equals(old.get(0).lastDay), "copies: a copy saved before firings existed still loads");

            // dry run: same choices as the sync, writes nothing
            int storeBefore = store.size();
            HolidayCopies.Preview pv = HolidayCopies.preview(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(store.size() == storeBefore && pv.error == null && pv.items.size() == 2 && pv.firingCount() == 2 && pv.existing == 0, "preview: lists the copies, creates nothing");
            HolidayCopies.Result rs = HolidayCopies.sync(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            java.util.List<String> sf = new java.util.ArrayList<>(), pf = new java.util.ArrayList<>();
            for (HolidayCopies.Copy c : rs.created) sf.addAll(c.firings);
            for (HolidayCopies.Item i : pv.items) pf.addAll(i.firings);
            check(sf.equals(pf), "preview: shows exactly the firings the sync creates");
            HolidayCopies.Preview pv2 = HolidayCopies.preview(cloud, autos, rs.created, "20270416", 14);
            check(pv2.items.isEmpty() && pv2.existing == 2 && pv2.toDelete == 0, "preview: existing copies are not planned again");
            HolidayCopies.Preview pv3 = HolidayCopies.preview(cloud, autos, rs.created, "20270429", 14);
            check(pv3.toDelete == 2, "preview: finished copies are counted for deletion");
            mode[0] = "";
            store.get("s1").put("enabled", false);
            HolidayCopies.Preview pv4 = HolidayCopies.preview(cloud, autos, new java.util.ArrayList<HolidayCopies.Copy>(), "20270415", 14);
            check(pv4.firingCount() == 0 && "כבויה".equals(pv4.items.get(0).skip), "preview: a disabled automation creates nothing and says why");
            store.get("s1").put("enabled", true);

            // the button text
            java.util.List<HolidayCopies.Copy> none = new java.util.ArrayList<>();
            check(HolidayCopies.pill("20270301", false, false, "", none).text.contains("הגדרה"), "pill: not set up");
            check(HolidayCopies.pill("20270301", true, true, "", none).warn, "pill: a failed run is a warning");
            check(HolidayCopies.pill("20270301", true, false, "", none).text.contains("אין חג קרוב"), "pill: no holiday near");
            HolidayCopies.Pill far = HolidayCopies.pill("20270405", true, false, "", none);
            check(far.text.contains("בעוד 17 ימים") && far.text.contains("עותקים בעוד 3"), "pill: copies are made 14 days ahead");
            check(HolidayCopies.pill("20270415", true, false, "", none).text.contains("ממתין ליצירה"), "pill: in the window, not synced yet");
            check(HolidayCopies.pill("20270415", true, false, "20270422", none).text.contains("מוכן ✓"), "pill: ready with no copies (a holiday that needs none) is still ready");
            check(HolidayCopies.pill("20270415", true, false, "20270422", rs.created).text.contains("מוכן ✓"), "pill: ready with copies");
            check(HolidayCopies.pill("20270423", true, false, "20270422,20270428", none).text.contains("מוכן ✓"), "pill: Shabbat between two holidays, the second was covered by the same sync");
            check("20270422,20270428".equals(HolidayCopies.readyKeys("20270415")) && HolidayCopies.isReady("20270422,20270428", "20270428") && !HolidayCopies.isReady("", "20270428"), "pill: ready keys cover every holiday in the window");
            check(HolidayCopies.pill("20270415", true, false, "20260912", none).text.contains("ממתין"), "pill: an old ready mark for another holiday does not count");

            // dates and the picker's support check
            check("יום ב׳ 14.12".equals(YomTov.dateLabel("20261214")) && "יום ה׳ 22.4, 16:30".equals(YomTov.firingLabel("20270422 16:30")), "labels: weekday and date, firing with time");
            check(HolidayMode.supportReason(new JSONObject("{\"name\":\"x\"}")) == null, "support: a list entry without conditions is not judged");
            check(HolidayMode.supportReason(new JSONObject("{\"conditions\":[{\"entity_type\":6,\"display\":{\"loops\":\"0000010\"}}]}")) == null, "support: Friday/Saturday timers are supported");
            check(HolidayMode.supportReason(new JSONObject("{\"conditions\":[{\"entity_type\":6,\"display\":{\"loops\":\"1111100\"}}]}")) != null, "support: weekday-only timer is not");
            check(HolidayMode.supportReason(new JSONObject("{\"conditions\":[{\"entity_type\":1,\"display\":{}}]}")) != null, "support: a device condition is not");
        }

        // ---- holiday greeting for the screen saver ----
        {
            boolean all = true;
            java.lang.reflect.Field tf = YomTov.class.getDeclaredField("TABLE");
            tf.setAccessible(true);
            int rows = 0;
            for (String row : (String[]) tf.get(null)) {
                String d = row.substring(0, 8);
                if (HolidayGreeting.forDate(Integer.parseInt(d.substring(0, 4)), Integer.parseInt(d.substring(4, 6)), Integer.parseInt(d.substring(6))) == null) {
                    all = false;
                    System.out.println("  no greeting for yomtov " + row);
                }
                rows++;
            }
            check(all && rows > 100, "greeting: every yomtov day in the table is a holiday day (" + rows + " days, 2026-2045)");
            HolidayGreeting.Result h3 = HolidayGreeting.forDate(2026, 12, 7);
            check(h3 != null && "יום שלישי של חנוכה".equals(h3.title) && "חנוכה שמח".equals(h3.wish) && h3.candles == 3, "greeting: 7.12.2026 is the third day of Hanukkah");
            HolidayGreeting.Result s3 = HolidayGreeting.forDate(2026, 9, 28);
            check(s3 != null && "יום שלישי של סוכות".equals(s3.title) && "חג סוכות שמח".equals(s3.wish), "greeting: 28.9.2026 is the third day of Sukkot");
            check(HolidayGreeting.forDate(2026, 12, 4) == null && HolidayGreeting.forDate(2026, 12, 13) == null && HolidayGreeting.forDate(2026, 12, 5).candles == 1
                    && HolidayGreeting.forDate(2026, 12, 12).candles == 8, "greeting: Hanukkah 2026 runs 5-12 December");
            check("פורים שמח".equals(HolidayGreeting.forDate(2027, 3, 23).wish) && "פורים שמח".equals(HolidayGreeting.forDate(2026, 3, 3).wish)
                    && HolidayGreeting.forDate(2027, 2, 21) == null, "greeting: Purim in a leap year (2027, Adar II) and not (2026); not on Adar I");
            check("יום שביעי של פסח".equals(HolidayGreeting.forDate(2027, 4, 28).title) && "חג שבועות שמח".equals(HolidayGreeting.forDate(2027, 6, 11).wish),
                    "greeting: Pesach seventh day, Shavuot");
            check("יום שלישי של חנוכה, חנוכה שמח".equals(h3.text()) && h3.icon == HolidayGreeting.MENORAH && s3.icon == HolidayGreeting.SUKKAH
                    && HolidayGreeting.forDate(2027, 4, 24).icon == HolidayGreeting.MATZAH, "greeting: one-line text and the icon of each holiday");
            // Yom Haatzmaut: 5 Iyar, moved to Thursday when it falls on Fri/Sat, to Tuesday when on Monday.
            String indep = "";
            for (int y : new int[]{2026, 2027, 2028, 2029}) {
                Calendar c = Calendar.getInstance();
                c.clear();
                c.set(y, Calendar.APRIL, 1);
                for (int i = 0; i < 60; i++, c.add(Calendar.DAY_OF_MONTH, 1)) {
                    HolidayGreeting.Result r = HolidayGreeting.forTime(c.getTimeInMillis());
                    if (r != null && r.icon == HolidayGreeting.FLAG) indep += c.get(Calendar.DAY_OF_MONTH) + "." + (c.get(Calendar.MONTH) + 1) + " ";
                }
            }
            check("22.4 12.5 2.5 19.4 ".equals(indep), "greeting: Yom Haatzmaut 2026-2029 incl. the Monday and Friday moves (" + indep.trim() + ")");
            // Invariant 2026-2045: the flag day is Wed 5 Iyar, Tue 6 Iyar, or Thu 3/4 Iyar; exactly one day a year.
            boolean indepOk = true;
            for (int y = 2026; y <= 2045; y++) {
                Calendar c = Calendar.getInstance();
                c.clear();
                c.set(y, Calendar.APRIL, 1);
                int count = 0;
                for (int i = 0; i < 60; i++, c.add(Calendar.DAY_OF_MONTH, 1)) {
                    HolidayGreeting.Result r = HolidayGreeting.forTime(c.getTimeInMillis());
                    if (r == null || r.icon != HolidayGreeting.FLAG) continue;
                    count++;
                    int hd = HolidayGreeting.hebrew(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))[2];
                    int wd = c.get(Calendar.DAY_OF_WEEK);
                    boolean ok = hd == 5 && wd == Calendar.WEDNESDAY || hd == 6 && wd == Calendar.TUESDAY || (hd == 3 || hd == 4) && wd == Calendar.THURSDAY;
                    // 5 Iyar on Sunday or Thursday: the day stays 5 Iyar (Sun, Thu)
                    ok |= hd == 5 && (wd == Calendar.SUNDAY || wd == Calendar.THURSDAY);
                    if (!ok) indepOk = false;
                }
                if (count != 1) indepOk = false;
            }
            check(indepOk, "greeting: Yom Haatzmaut falls on an allowed weekday, once a year, 2026-2045");
            // The Jewish day starts at sunset: the candles (and the greeting) change then, not at midnight.
            HolidayGreeting.Result d3 = HolidayGreeting.forTime(atTa(2026, 11, 7, 10, 15)), d3e = HolidayGreeting.forTime(atTa(2026, 11, 7, 17, 30)),
                    eve1 = HolidayGreeting.forTime(atTa(2026, 11, 4, 17, 30)), d1 = HolidayGreeting.forTime(atTa(2026, 11, 5, 10, 0)),
                    d8e = HolidayGreeting.forTime(atTa(2026, 11, 12, 17, 30)), before = HolidayGreeting.forTime(atTa(2026, 11, 7, 15, 0));
            check(d3.candles == 3 && before.candles == 3 && d3e.candles == 4 && "יום רביעי של חנוכה".equals(d3e.title), "greeting: 3 candles by day, 4 after sunset");
            check(eve1 != null && eve1.candles == 1 && d1.candles == 1 && d8e == null, "greeting: first candle on the eve, none after the eighth evening");
            boolean eight = true, tevet3 = false;
            for (int y = 2026; y <= 2045; y++) {
                int n = 0, last = 0;
                Calendar c = Calendar.getInstance();
                c.clear();
                c.set(y, Calendar.NOVEMBER, 20);
                for (int i = 0; i < 50; i++, c.add(Calendar.DAY_OF_MONTH, 1)) {
                    HolidayGreeting.Result r = HolidayGreeting.forTime(c.getTimeInMillis());
                    if (r != null && r.candles > 0) {
                        n++;
                        eight &= r.candles == n;
                        last = n;
                    }
                }
                eight &= last == 8;
            }
            for (int y = 2026; y <= 2045; y++) {
                Calendar c = Calendar.getInstance();
                c.clear();
                c.set(y, Calendar.NOVEMBER, 20);
                for (int i = 0; i < 50; i++, c.add(Calendar.DAY_OF_MONTH, 1)) {
                    HolidayGreeting.Result r = HolidayGreeting.forTime(c.getTimeInMillis());
                    if (r != null && r.candles == 8 && HolidayGreeting.hebrew(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))[2] == 3) tevet3 = true;
                }
            }
            check(eight, "greeting: every year 2026-2045 has Hanukkah days 1..8 in a row");
            check(tevet3, "greeting: in a year with a short Kislev day 8 falls on 3 Tevet");
        }

        // the Xiaomi vacuum tile: kept in the order, placed among the switches, swappable with them
        {
            List<String> savedV = new ArrayList<>(Arrays.asList("x/switch_1", "vacuum", "y/switch_1"));
            List<String> knV = (List<String>) call("Model", "knownIds", new Class[]{List.class, List.class}, new ArrayList<Device>(), savedV);
            check(knV.contains("vacuum"), "knownIds keeps the vacuum tile with no devices: " + knV);
            List<String> mergedV = (List<String>) call("Model", "mergeOrder", new Class[]{List.class, List.class}, savedV, knV);
            check(mergedV.contains("vacuum"), "mergeOrder keeps the vacuum tile: " + mergedV);
            int slot = (Integer) call("Model", "vacuumSlot", new Class[]{List.class, List.class}, savedV, Arrays.asList("x/switch_1", "y/switch_1"));
            check(slot == 1, "vacuum slot between the switches: " + slot);
            check((Integer) call("Model", "vacuumSlot", new Class[]{List.class, List.class}, Arrays.asList("a"), Arrays.asList("a")) == -1, "no slot when not in the order");
            check((Integer) call("Model", "vacuumSlot", new Class[]{List.class, List.class}, Arrays.asList("a", "vacuum"), Arrays.asList("a", "new")) == 1, "new switch tiles count as after the vacuum");
            List<String> ord = new ArrayList<>(Arrays.asList("a", "b", "vacuum"));
            boolean mv = (Boolean) call("Model", "moveTo", new Class[]{List.class, List.class, String.class, String.class}, ord, Arrays.asList("a", "b", "vacuum"), "vacuum", "a");
            check(mv && ord.equals(Arrays.asList("vacuum", "a", "b")), "the vacuum tile moves before a switch: " + ord);
        }

        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
