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
