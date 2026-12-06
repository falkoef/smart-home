package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Holiday mode: before a holiday, a temporary one-time copy of each chosen Shabbat automation is created in Tuya
 * (see {@link HolidayMode#planCopy}); after the holiday it is deleted. The real automations are never touched.
 * Pure logic on top of a small {@link Cloud} interface, so it is tested with a fake. Blocking: call off the UI thread.
 */
public final class HolidayCopies {
    private HolidayCopies() {}

    /** The Tuya calls this needs. */
    public interface Cloud {
        JSONObject get(long homeId, String id) throws Exception;
        /** Returns the new automation's id, or "" if Tuya did not return one. */
        String create(long homeId, JSONObject body) throws Exception;
        void enable(long homeId, String id, boolean on) throws Exception;
        void delete(long homeId, String id) throws Exception;
        /** The id of the automation with exactly this name, or "" (used when create returned no id). */
        String findByName(long homeId, String name) throws Exception;
    }

    /** A Shabbat automation the user chose as the source of the copies. */
    public static final class Auto {
        public long homeId;
        public String id, name;
    }

    /** A temporary copy that exists in Tuya. */
    public static final class Copy {
        public long homeId;
        public String id, name;
        /** The source automation and the holiday (first day) it was made for; seg "test" for a live test copy. */
        public String sourceId, seg;
        /** Last date ("yyyyMMdd") the copy can fire; after it the copy is deleted. */
        public String lastDay;
    }

    public static final class Result {
        public final List<Copy> created = new ArrayList<>();
        public final List<Copy> removed = new ArrayList<>();
        public final List<String> log = new ArrayList<>();
        /** The last failure with the request that caused it, for the "copy details" button. */
        public String details;
        public boolean failed;
        /** A copy was created in Tuya but could not be tracked (no id): the caller must stop creating more. */
        public boolean unresolved;
    }

    // ---- persistence (JSON in the prefs) ----

    public static List<Auto> parseAutos(String json) {
        List<Auto> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Auto x = new Auto();
                x.homeId = o.getLong("homeId");
                x.id = o.getString("id");
                x.name = o.optString("name");
                out.add(x);
            }
        } catch (Exception ignored) {
            // damaged or empty: no automations chosen
        }
        return out;
    }

    public static String autosJson(List<Auto> list) {
        JSONArray a = new JSONArray();
        try {
            for (Auto x : list) a.put(new JSONObject().put("homeId", x.homeId).put("id", x.id).put("name", x.name));
        } catch (Exception ignored) {
        }
        return a.toString();
    }

    public static List<Copy> parseCopies(String json) {
        List<Copy> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Copy c = new Copy();
                c.homeId = o.getLong("homeId");
                c.id = o.getString("id");
                c.name = o.optString("name");
                c.sourceId = o.optString("sourceId");
                c.seg = o.optString("seg");
                c.lastDay = o.optString("lastDay");
                out.add(c);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static String copiesJson(List<Copy> list) {
        JSONArray a = new JSONArray();
        try {
            for (Copy c : list) {
                a.put(new JSONObject().put("homeId", c.homeId).put("id", c.id).put("name", c.name)
                        .put("sourceId", c.sourceId).put("seg", c.seg).put("lastDay", c.lastDay));
            }
        } catch (Exception ignored) {
        }
        return a.toString();
    }

    // ---- rules ----

    /**
     * Days on which the app must not write to Tuya by itself: Friday, Saturday, the evening before a holiday and the
     * holiday days. (The user may still run it by hand.)
     */
    public static boolean quietDay(String ymd) {
        int wd = YomTov.weekday(ymd);
        if (wd == java.util.Calendar.FRIDAY || wd == java.util.Calendar.SATURDAY) return true;
        for (YomTov.Segment s : YomTov.segments(ymd, YomTov.addDays(ymd, 1))) {
            if (ymd.equals(s.erev) || s.days.contains(ymd)) return true;
        }
        return false;
    }

    /** The next holiday starting within {@code days} days of {@code today}, or null. */
    public static YomTov.Segment nextHoliday(String today, int days) {
        for (YomTov.Segment s : YomTov.segments(today, YomTov.addDays(today, days))) {
            if (s.days.get(s.days.size() - 1).compareTo(today) >= 0) return s;
        }
        return null;
    }

    // ---- actions ----

    /**
     * Deletes the copies of finished holidays and creates the copies of the holidays in the next {@code horizonDays}
     * days that do not have one yet. {@code existing} are the copies known so far; the result lists what changed.
     */
    public static Result sync(Cloud cloud, List<Auto> autos, List<Copy> existing, String today, int horizonDays) {
        Result r = new Result();
        List<Copy> alive = new ArrayList<>(existing);
        for (Copy c : existing) {
            if (c.lastDay.isEmpty() || c.lastDay.compareTo(today) >= 0) continue;
            if (remove(cloud, c, r)) alive.remove(c);
        }
        List<YomTov.Segment> segs = YomTov.segments(today, YomTov.addDays(today, horizonDays));
        for (Auto a : autos) {
            for (YomTov.Segment seg : segs) {
                String key = seg.days.get(0);
                if (has(alive, a.id, key)) continue;
                if (seg.days.get(seg.days.size() - 1).compareTo(today) < 0) continue;
                createFor(cloud, a, seg, key, today, alive, r);
                if (r.unresolved) return r;   // never create more while one copy may be untracked
            }
        }
        return r;
    }

    private static boolean has(List<Copy> list, String sourceId, String seg) {
        for (Copy c : list) if (c.sourceId.equals(sourceId) && c.seg.equals(seg)) return true;
        return false;
    }

    private static void createFor(Cloud cloud, Auto a, YomTov.Segment seg, String key, String today, List<Copy> alive, Result r) {
        JSONObject body = null;
        try {
            JSONObject detail = cloud.get(a.homeId, a.id);
            if (detail.has("enabled") && !detail.optBoolean("enabled", true)) {
                r.log.add("„" + a.name + "“ כבויה: לא נוצר העתק ל" + seg.name);
                return;
            }
            HolidayMode.CopyPlan plan = HolidayMode.planCopy(detail, seg, today);
            for (String w : plan.warnings) r.log.add(a.name + ": " + w);
            if (plan.body == null) {
                r.log.add("„" + a.name + "“: אין מה ליצור ל" + seg.name);
                return;
            }
            body = plan.body;
            Copy c = new Copy();
            c.homeId = a.homeId;
            c.name = body.getString("name");
            c.sourceId = a.id;
            c.seg = key;
            c.lastDay = seg.days.get(seg.days.size() - 1);
            c.id = create(cloud, a.homeId, body);
            if (c.id.isEmpty()) {
                untracked(r, c.name, body);
                return;
            }
            alive.add(c);   // tracked from the moment it has an id, whatever happens next
            r.created.add(c);
            r.log.add("נוצר העתק: " + c.name + " (" + join(plan.firings) + ")");
            enableQuietly(cloud, c, r);
        } catch (Exception e) {
            fail(r, "יצירת העתק ל„" + a.name + "“ (" + seg.name + ") נכשלה", e, "POST /automations\n" + body);
        }
    }

    /**
     * Creates the automation and returns its id, or "" if Tuya returned none and none was found by name. An empty
     * background is tried first and, if Tuya refuses it for that reason, the documented sample image.
     */
    private static String create(Cloud cloud, long home, JSONObject body) throws Exception {
        String id;
        try {
            id = cloud.create(home, body);
        } catch (Exception e) {
            String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            if (!m.contains("background") || !body.optString("background").isEmpty()) throw e;
            body.put("background", HolidayMode.SAMPLE_BACKGROUND);
            id = cloud.create(home, body);
        }
        if (id == null || id.isEmpty()) id = cloud.findByName(home, body.getString("name"));
        return id == null ? "" : id;
    }

    /** A failed enable only means the copy might be off; it is already tracked, so it is just a warning. */
    private static void enableQuietly(Cloud cloud, Copy c, Result r) {
        try {
            cloud.enable(c.homeId, c.id, true);
        } catch (Exception e) {
            r.log.add("אזהרה: לא ניתן היה להפעיל את „" + c.name + "“ (" + e.getMessage() + "). בדקו שהיא פעילה ב-Smart Life.");
        }
    }

    private static void untracked(Result r, String name, JSONObject body) {
        r.failed = true;
        r.unresolved = true;
        r.log.add("ההעתק „" + name + "“ נוצר אבל Tuya לא החזירה מזהה ולא נמצא לפי שם. בדקו ב-Smart Life ומחקו אותו ידנית אם הוא שם.");
        r.details = "untracked copy\n" + body;
    }

    /** Creates a one-time copy of the automation's first timer a few minutes from now, to check the whole cycle live. */
    public static Result test(Cloud cloud, Auto a, String today, String hhmm) {
        Result r = new Result();
        JSONObject body = null;
        try {
            JSONObject detail = cloud.get(a.homeId, a.id);
            body = HolidayMode.testCopy(detail, today, hhmm);
            if (body == null) {
                r.log.add("„" + a.name + "“ לא כוללת טיימר");
                r.failed = true;
                return r;
            }
            Copy c = new Copy();
            c.homeId = a.homeId;
            c.name = body.getString("name");
            c.sourceId = a.id;
            c.seg = "test";
            c.lastDay = today;
            c.id = create(cloud, a.homeId, body);
            if (c.id.isEmpty()) {
                untracked(r, c.name, body);
                return r;
            }
            r.created.add(c);
            enableQuietly(cloud, c, r);
            r.log.add("נוצר העתק בדיקה: " + c.name + ", חד-פעמי ב-" + hhmm + ". בדקו ב-Smart Life שהוא מופיע כחד-פעמי להיום.");
        } catch (Exception e) {
            fail(r, "יצירת העתק הבדיקה נכשלה", e, "POST /automations\n" + body);
        }
        return r;
    }

    /** Deletes the given copies (all of them, whatever their date). Those that fail stay in the list the caller keeps. */
    public static Result deleteAll(Cloud cloud, List<Copy> copies) {
        Result r = new Result();
        for (Copy c : copies) remove(cloud, c, r);
        return r;
    }

    /**
     * Deletes one copy. If Tuya refuses because the copy is already gone (the user deleted it in Smart Life), it counts
     * as removed, so it does not stay in the list and fail on every run.
     */
    private static boolean remove(Cloud cloud, Copy c, Result r) {
        try {
            cloud.delete(c.homeId, c.id);
            r.removed.add(c);
            r.log.add("נמחק העתק: " + c.name);
            return true;
        } catch (Exception e) {
            boolean gone;
            try {
                gone = cloud.findByName(c.homeId, c.name).isEmpty();
            } catch (Exception ignored) {
                gone = false;
            }
            if (gone) {
                r.removed.add(c);
                r.log.add("ההעתק „" + c.name + "“ כבר נמחק");
                return true;
            }
            fail(r, "מחיקת העתק „" + c.name + "“ נכשלה", e, "DELETE " + c.id);
            return false;
        }
    }

    private static void fail(Result r, String what, Exception e, String request) {
        r.failed = true;
        String code = e instanceof TuyaClient.ApiException ? "Tuya " + ((TuyaClient.ApiException) e).code + ": " : "";
        r.log.add(what + " (" + code + e.getMessage() + ")");
        r.details = what + "\n" + code + e.getMessage() + "\n\n" + request;
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }
}
