package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Spike: "holiday mode" edits a Tuya automation so that it also runs on one more weekday
 * (e.g. Tuesday for a holiday), and puts the original back afterwards. Pure logic (org.json only).
 *
 * Tuya's weekday string ("loops") has 7 digits, index 0 = Sunday ... 6 = Saturday.
 * The automation is round-tripped as raw JSON: only the loops change, nothing else is rebuilt.
 */
public final class HolidayMode {
    public static final int TUESDAY = 2;
    /** The background image from Tuya's own sample request for "Modify an automation" (the docs define no other value). */
    public static final String SAMPLE_BACKGROUND = "https://images.tuyacn.com/smart/rule/cover/bedroom.png";
    private static final String[] DAYS = {"א", "ב", "ג", "ד", "ה", "ו", "ש"};

    private HolidayMode() {}

    /** Result of planning the edit of one automation. */
    public static final class Plan {
        /** Body to PUT, or null when nothing needs to change. */
        public JSONObject body;
        /** Human-readable lines: what changes, what is skipped and why. */
        public final List<String> notes = new ArrayList<>();
        public int changed;
    }

    /** "ו, ש" style summary of a loops string, "חד-פעמי" for all zeros, "?" if malformed. */
    public static String daysLabel(String loops) {
        if (!valid(loops)) return "?";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if (loops.charAt(i) == '1') {
                if (sb.length() > 0) sb.append(", ");
                sb.append(DAYS[i]);
            }
        }
        return sb.length() == 0 ? "חד-פעמי" : sb.toString();
    }

    public static boolean valid(String loops) {
        if (loops == null || loops.length() != 7) return false;
        for (int i = 0; i < 7; i++) if (loops.charAt(i) != '0' && loops.charAt(i) != '1') return false;
        return true;
    }

    /** loops with the given day switched on. Callers check valid() first. */
    public static String withDay(String loops, int day) {
        char[] c = loops.toCharArray();
        c[day] = '1';
        return new String(c);
    }

    /** All the loops strings of the automation (timer conditions and timeCheck preconditions), for display. */
    public static List<String> loopsOf(JSONObject detail) {
        List<String> out = new ArrayList<>();
        collect(detail.optJSONArray("conditions"), false, out, null, -1, null);
        collect(detail.optJSONArray("preconditions"), true, out, null, -1, null);
        return out;
    }

    /** "ו, ש" for the first timer, with "+" if there are several different ones. */
    public static String summary(JSONObject detail) {
        List<String> l = loopsOf(detail);
        if (l.isEmpty()) return "ללא טיימר";
        StringBuilder sb = new StringBuilder();
        List<String> seen = new ArrayList<>();
        for (String s : l) {
            if (seen.contains(s)) continue;
            seen.add(s);
            if (sb.length() > 0) sb.append(" | ");
            sb.append(daysLabel(s));
        }
        return sb.toString();
    }

    /**
     * Plans adding {@code day} to every timer condition and every timeCheck precondition. A timer with no weekdays
     * (one-time date) is skipped. The body is a deep copy of the documented fields only.
     */
    public static Plan plan(JSONObject detail, int day) throws Exception {
        Plan p = new Plan();
        JSONObject body = copyBody(detail);
        collect(body.optJSONArray("conditions"), false, null, p, day, "טיימר");
        collect(body.optJSONArray("preconditions"), true, null, p, day, "תקופת פעילות");
        if (p.changed > 0) p.body = body;
        else if (p.notes.isEmpty()) p.notes.add("לא נמצא טיימר באוטומציה");
        return p;
    }

    /**
     * True for a missing, JSON-null or empty value. Android's org.json turns an explicit null into the text "null",
     * the desktop jar does not, so both are treated as blank.
     */
    public static boolean isBlank(Object v) {
        return v == null || v == JSONObject.NULL || v.toString().isEmpty() || "null".equals(v.toString());
    }

    /**
     * The fields Tuya's modify call takes, copied verbatim from a detail response. Never sends
     * automation_id, enabled or status.
     */
    public static JSONObject copyBody(JSONObject detail) throws Exception {
        JSONObject b = new JSONObject();
        for (String k : new String[]{"name", "conditions", "actions", "match_type"}) {
            if (detail.has(k)) b.put(k, deepCopy(detail.get(k)));
        }
        // Tuya's modify call rejects a missing/null background (code 1102), but the detail of an automation made in
        // the app may carry none: send an empty string then.
        Object bg = detail.opt("background");
        b.put("background", isBlank(bg) ? "" : bg);
        if (detail.has("preconditions")) b.put("preconditions", deepCopy(detail.get("preconditions")));
        if (detail.optInt("match_type", 0) == 3 && detail.has("condition_rule")) {
            b.put("condition_rule", deepCopy(detail.get("condition_rule")));
        }
        return b;
    }

    /**
     * Visits the loops of timer conditions (entity_type 6) or timeCheck preconditions. With {@code out} it only
     * lists them; with a plan it edits in place.
     */
    private static void collect(JSONArray arr, boolean pre, List<String> out, Plan plan, int day, String what) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            boolean isTimer = pre ? "timeCheck".equals(o.optString("cond_type")) : o.optInt("entity_type", -1) == 6;
            if (!isTimer) continue;
            JSONObject disp = o.optJSONObject("display");
            if (disp == null) continue;
            String loops = disp.optString("loops", "");
            if (out != null) {
                out.add(loops);
                continue;
            }
            String time = disp.optString("time", disp.optString("start", ""));
            String label = what + (time.isEmpty() ? "" : " " + time);
            if (!valid(loops)) {
                plan.notes.add(label + ": ערך ימים לא מוכר (" + loops + "), דילוג");
            } else if (loops.equals("0000000")) {
                plan.notes.add(label + ": חד-פעמי, דילוג");
            } else if (loops.charAt(day) == '1') {
                plan.notes.add(label + ": " + daysLabel(loops) + " (היום כבר כלול)");
            } else {
                String now = withDay(loops, day);
                try {
                    disp.put("loops", now);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                plan.changed++;
                plan.notes.add(label + ": " + daysLabel(loops) + " ← " + daysLabel(now));
            }
        }
    }


    // ---- one-time copies for a holiday (the real automations are never touched) ----

    /** What a holiday needs from one source automation. */
    public static final class CopyPlan {
        /** Body of the temporary automation to create, or null when nothing is needed or it is not supported. */
        public JSONObject body;
        /** One line per firing: "yyyyMMdd HH:mm". */
        public final List<String> firings = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    /**
     * Plans a temporary one-time copy of a Shabbat automation for one holiday: a timer that runs on Friday fires
     * on the evening before the holiday (erev), a timer that runs on Saturday fires on each holiday day. A date
     * whose weekday the original timer already covers is left to the original, and past dates are dropped.
     * Only automations whose conditions are all timers are supported.
     */
    public static CopyPlan planCopy(JSONObject detail, YomTov.Segment seg, String todayYmd) throws Exception {
        CopyPlan p = new CopyPlan();
        JSONArray conds = detail.optJSONArray("conditions");
        if (conds == null || conds.length() == 0) {
            p.warnings.add("אין תנאים באוטומציה");
            return p;
        }
        for (int i = 0; i < conds.length(); i++) {
            JSONObject c = conds.optJSONObject(i);
            if (c == null || c.optInt("entity_type", -1) != 6) {
                p.warnings.add("יש תנאי שאינו טיימר: האוטומציה לא נתמכת");
                return p;
            }
        }
        JSONArray timers = new JSONArray();
        for (int i = 0; i < conds.length(); i++) {
            JSONObject t = conds.getJSONObject(i);
            JSONObject disp = t.optJSONObject("display");
            String loops = disp == null ? "" : disp.optString("loops", "");
            if (!valid(loops) || loops.equals("0000000")) {
                p.warnings.add("טיימר חד-פעמי או לא מוכר: לא מועתק");
                continue;
            }
            boolean fri = loops.charAt(5) == '1', sat = loops.charAt(6) == '1';
            if (!fri && !sat) {
                p.warnings.add("טיימר שלא בשישי או בשבת (" + daysLabel(loops) + "): לא מועתק");
                continue;
            }
            List<String> dates = new ArrayList<>();
            if (fri) dates.add(seg.erev);
            if (sat) dates.addAll(seg.days);
            for (String d : dates) {
                if (d.compareTo(todayYmd) < 0) continue;
                if (loops.charAt(YomTov.weekday(d) - 1) == '1') continue;   // the original timer already runs that day
                String time = disp.optString("time", "");
                String key = d + " " + time;
                if (p.firings.contains(key)) continue;
                p.firings.add(key);
                JSONObject copy = new JSONObject(t.toString());
                JSONObject cd = copy.getJSONObject("display");
                cd.put("date", d);
                cd.put("loops", "0000000");
                copy.put("order_num", timers.length() + 1);
                timers.put(copy);
            }
        }
        for (String d : seg.days) {
            int wd = YomTov.weekday(d);
            if (wd == java.util.Calendar.FRIDAY || wd == java.util.Calendar.SATURDAY) {
                p.warnings.add("החג צמוד לשבת: טיימרים של שבת רגילה ממשיכים לרוץ כרגיל");
                break;
            }
        }
        if (timers.length() == 0) return p;
        JSONObject body = copyBody(detail);
        body.put("name", detail.optString("name") + " (חג " + seg.name + ")");
        body.put("conditions", timers);
        body.put("match_type", 1);
        body.remove("condition_rule");
        JSONArray pre = body.optJSONArray("preconditions");
        if (pre != null) {
            for (int i = 0; i < pre.length(); i++) {
                JSONObject o = pre.optJSONObject(i);
                if (o != null && "timeCheck".equals(o.optString("cond_type")) && o.optJSONObject("display") != null) {
                    o.getJSONObject("display").put("loops", "1111111");   // the one-time dates must not be blocked by the weekday window
                }
            }
        }
        p.body = body;
        return p;
    }

    /**
     * Why {@link #planCopy} can make nothing from this automation, or null when it can (or when the item carries no
     * conditions at all, as a list entry may not: then it is only known after the detail is read). Same rules as
     * planCopy: every condition a timer, and at least one timer on Friday or Saturday.
     */
    public static String supportReason(JSONObject auto) {
        JSONArray conds = auto.optJSONArray("conditions");
        if (conds == null) return null;
        if (conds.length() == 0) return "אין תנאים";
        boolean any = false;
        for (int i = 0; i < conds.length(); i++) {
            JSONObject c = conds.optJSONObject(i);
            if (c == null || c.optInt("entity_type", -1) != 6) return "יש תנאי שאינו טיימר";
            JSONObject disp = c.optJSONObject("display");
            String loops = disp == null ? "" : disp.optString("loops", "");
            if (valid(loops) && (loops.charAt(5) == '1' || loops.charAt(6) == '1')) any = true;
        }
        return any ? null : "אין טיימר בשישי או בשבת";
    }

    /**
     * Ids of the devices an automation uses: the entity_id of its actions and of its device conditions. Timers and
     * delays have no device, so they add nothing. Works on a list item as well as on a detail.
     */
    public static List<String> deviceIds(JSONObject auto) {
        List<String> out = new ArrayList<>();
        addIds(auto.optJSONArray("actions"), false, out);
        addIds(auto.optJSONArray("conditions"), true, out);
        return out;
    }

    private static void addIds(JSONArray arr, boolean conditions, List<String> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (conditions && o.optInt("entity_type", -1) != 1) continue;   // only device-status conditions
            String id = o.optString("entity_id", "");
            if (!id.isEmpty() && !"timer".equals(id) && !out.contains(id)) out.add(id);
        }
    }

    /**
     * A one-time copy of the automation's first timer on the given date and time ("yyyyMMdd", "HH:mm"), with the
     * same actions: to check live that creating, expiring and deleting copies works. Null if it has no timer.
     */
    public static JSONObject testCopy(JSONObject detail, String ymd, String hhmm) throws Exception {
        JSONArray conds = detail.optJSONArray("conditions");
        JSONObject timer = null;
        for (int i = 0; conds != null && i < conds.length(); i++) {
            JSONObject c = conds.optJSONObject(i);
            if (c != null && c.optInt("entity_type", -1) == 6 && c.optJSONObject("display") != null) {
                timer = new JSONObject(c.toString());
                break;
            }
        }
        if (timer == null) return null;
        JSONObject d = timer.getJSONObject("display");
        d.put("date", ymd).put("loops", "0000000").put("time", hhmm);
        timer.put("order_num", 1);
        JSONObject body = copyBody(detail);
        body.put("name", detail.optString("name") + " (בדיקת חג)");
        body.put("conditions", new JSONArray().put(timer));
        body.put("match_type", 1);
        body.remove("condition_rule");
        JSONArray pre = body.optJSONArray("preconditions");
        for (int i = 0; pre != null && i < pre.length(); i++) {
            JSONObject o = pre.optJSONObject(i);
            if (o != null && "timeCheck".equals(o.optString("cond_type")) && o.optJSONObject("display") != null) {
                o.getJSONObject("display").put("loops", "1111111");
            }
        }
        return body;
    }

    /**
     * Checks the automation after a write against what was sent. Returns a problem text, or null when all is
     * well: same number of actions, same name, same loops as {@code expected}.
     */
    public static String verify(JSONObject expected, JSONObject after) {
        if (after == null) return "לא התקבלה תשובה בקריאה החוזרת";
        int a = len(expected.optJSONArray("actions")), b = len(after.optJSONArray("actions"));
        if (a != b) return "מספר הפעולות השתנה (" + a + " ← " + b + ")";
        int c = len(expected.optJSONArray("conditions")), d = len(after.optJSONArray("conditions"));
        if (c != d) return "מספר התנאים השתנה (" + c + " ← " + d + ")";
        if (!expected.optString("name").equals(after.optString("name"))) return "השם השתנה";
        List<String> want = loopsOf(expected), got = loopsOf(after);
        if (!want.equals(got)) return "ימי הטיימר לא תואמים למה שנשלח (" + got + ")";
        return null;
    }

    private static int len(JSONArray a) {
        return a == null ? 0 : a.length();
    }

    private static Object deepCopy(Object v) throws Exception {
        if (v instanceof JSONObject) return new JSONObject(v.toString());
        if (v instanceof JSONArray) return new JSONArray(v.toString());
        return v;
    }
}
