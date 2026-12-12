package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The weekly school menu: which children there are, which meals each has and on which days, and what to prepare
 * for every child, day and meal. One rolling week (cleared or edited by hand), plus the list of items used before
 * so that filling the week is a few taps. Pure logic, no Android: stored as one JSON string in the UI prefs.
 */
final class SchoolMenu {
    /** Sunday to Friday (index 0..5). There is no Saturday. */
    static final String[] DAYS = {"ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי"};
    static final String[] MEALS = {"ארוחת בוקר", "ארוחת צהריים"};
    static final int RECENT_MAX = 40;

    static final class Child {
        String id = "";
        String name = "";
        final boolean[] meals = {true, true};
        final boolean[] days = {true, true, true, true, true, false};

        /** The child gets this meal on this day (the meal is on and he or she is in school that day). */
        boolean has(int day, int meal) {
            return day >= 0 && day < days.length && meal >= 0 && meal < meals.length && days[day] && meals[meal];
        }

        boolean attends(int day) {
            return has(day, 0) || has(day, 1);
        }
    }

    static final class Cell {
        final List<String> items = new ArrayList<>();
        /** "Nothing to prepare": different from a cell nobody filled in yet. */
        boolean off;

        boolean empty() {
            return items.isEmpty() && !off;
        }

        Cell copy() {
            Cell c = new Cell();
            c.items.addAll(items);
            c.off = off;
            return c;
        }
    }

    final List<Child> children = new ArrayList<>();
    /** Most recently used first. */
    final List<String> recent = new ArrayList<>();
    private final Map<String, Cell> cells = new HashMap<>();
    /** The week as it was when "clear week" last ran: what "copy from last week" brings back. */
    private final Map<String, Cell> prev = new HashMap<>();
    private int nextId = 1;

    private static String key(String childId, int day, int meal) {
        return childId + "|" + day + "|" + meal;
    }

    Cell cell(String childId, int day, int meal) {
        return cells.get(key(childId, day, meal));
    }

    /** Stores the cell; an empty one is dropped. */
    void put(String childId, int day, int meal, Cell c) {
        if (c == null || c.empty()) cells.remove(key(childId, day, meal));
        else cells.put(key(childId, day, meal), c);
    }

    /** Clears the week. A week that had something in it is kept as the previous week (an empty one does not overwrite it). */
    void clearWeek() {
        if (!cells.isEmpty()) {
            prev.clear();
            for (Map.Entry<String, Cell> e : cells.entrySet()) prev.put(e.getKey(), e.getValue().copy());
        }
        cells.clear();
    }

    boolean hasPrev() {
        return !prev.isEmpty();
    }

    /**
     * Replaces the week with the previous one. Cells of a child who is gone, or of a meal or day the child no longer
     * has, are skipped. The previous week stays, so the copy can be repeated. Returns how many cells were filled.
     */
    int copyFromPrev() {
        cells.clear();
        int n = 0;
        for (Map.Entry<String, Cell> e : prev.entrySet()) {
            String[] k = e.getKey().split("\\|");
            if (k.length != 3) continue;
            Child c = child(k[0]);
            int day, meal;
            try {
                day = Integer.parseInt(k[1]);
                meal = Integer.parseInt(k[2]);
            } catch (NumberFormatException ex) {
                continue;
            }
            if (c == null || !c.has(day, meal)) continue;
            cells.put(e.getKey(), e.getValue().copy());
            n++;
        }
        return n;
    }

    boolean weekEmpty() {
        return cells.isEmpty();
    }

    Child child(String id) {
        for (Child c : children) if (c.id.equals(id)) return c;
        return null;
    }

    Child addChild(String name) {
        Child c = new Child();
        c.id = "c" + nextId++;
        c.name = name;
        children.add(c);
        return c;
    }

    void removeChild(String id) {
        for (int i = children.size() - 1; i >= 0; i--) if (children.get(i).id.equals(id)) children.remove(i);
        List<String> gone = new ArrayList<>();
        for (String k : cells.keySet()) if (k.startsWith(id + "|")) gone.add(k);
        for (String k : gone) cells.remove(k);
        gone.clear();
        for (String k : prev.keySet()) if (k.startsWith(id + "|")) gone.add(k);
        for (String k : gone) prev.remove(k);
    }

    /** Moves a child by {@code delta} places in the list (first = rightmost on screen). */
    void move(String id, int delta) {
        for (int i = 0; i < children.size(); i++) {
            if (!children.get(i).id.equals(id)) continue;
            int j = i + delta;
            if (j < 0 || j >= children.size()) return;
            Child c = children.remove(i);
            children.add(j, c);
            return;
        }
    }

    /** Puts an item at the front of the list of items used before (adds it if new). */
    void touch(String item) {
        String t = item.trim();
        if (t.isEmpty()) return;
        recent.remove(t);
        recent.add(0, t);
        while (recent.size() > RECENT_MAX) recent.remove(recent.size() - 1);
    }

    /** Adds an item to the list only if it is not there yet, keeping the order of the others. */
    void know(String item) {
        String t = item.trim();
        if (t.isEmpty() || recent.contains(t)) return;
        recent.add(t);
    }

    /** How many meals of this day are neither filled in nor marked "nothing to prepare". */
    int missing(int day) {
        int n = 0;
        for (Child c : children) {
            for (int m = 0; m < MEALS.length; m++) {
                if (!c.has(day, m)) continue;
                Cell cl = cell(c.id, day, m);
                if (cl == null || cl.empty()) n++;
            }
        }
        return n;
    }

    /** True when somebody has school on this day. */
    boolean anyone(int day) {
        for (Child c : children) if (c.attends(day)) return true;
        return false;
    }

    /**
     * The tab to open on. {@code calDow} is java.util.Calendar's day of week (Sunday = 1). From the afternoon on the
     * next school day is shown, because that is when the lunch box for tomorrow is prepared.
     */
    static int defaultDay(int calDow, int hour) {
        int d = calDow - 1;                 // Sunday = 0 ... Saturday = 6
        if (d == 6) return 0;               // Saturday: the week starts tomorrow
        if (d == 5) return hour >= 14 ? 0 : 5;
        return hour >= 16 ? d + 1 : d;      // Thursday evening shows Friday
    }

    /** "א׳, ב׳, ..." for the days a child is in school, or "כל הימים" style summary. */
    static String daysSummary(boolean[] days) {
        String[] letters = {"א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳"};
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (int i = 0; i < days.length; i++) {
            if (!days[i]) continue;
            if (n++ > 0) sb.append(", ");
            sb.append(letters[i]);
        }
        return n == 0 ? "בלי ימים" : "ימים " + sb;
    }

    static String mealsSummary(boolean[] meals) {
        if (meals[0] && meals[1]) return "בוקר וצהריים";
        if (meals[0]) return "ארוחת בוקר";
        if (meals[1]) return "ארוחת צהריים";
        return "בלי ארוחות";
    }

    // ---- storage ----

    String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("next", nextId);
            JSONArray ch = new JSONArray();
            for (Child c : children) {
                JSONObject j = new JSONObject();
                j.put("id", c.id);
                j.put("name", c.name);
                JSONArray m = new JSONArray();
                for (boolean b : c.meals) m.put(b);
                JSONArray d = new JSONArray();
                for (boolean b : c.days) d.put(b);
                j.put("meals", m);
                j.put("days", d);
                ch.put(j);
            }
            o.put("children", ch);
            o.put("cells", cellsJson(cells));
            if (!prev.isEmpty()) o.put("prev", cellsJson(prev));
            o.put("recent", new JSONArray(recent));
            return o.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONObject cellsJson(Map<String, Cell> map) throws org.json.JSONException {
        JSONObject cl = new JSONObject();
        for (Map.Entry<String, Cell> e : map.entrySet()) {
            JSONObject j = new JSONObject();
            j.put("items", new JSONArray(e.getValue().items));
            j.put("off", e.getValue().off);
            cl.put(e.getKey(), j);
        }
        return cl;
    }

    private static void readCells(JSONObject cl, Map<String, Cell> out) {
        if (cl == null) return;
        for (java.util.Iterator<String> it = cl.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject j = cl.optJSONObject(k);
            if (j == null) continue;
            Cell c = new Cell();
            JSONArray items = j.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                String s = items.optString(i).trim();
                if (!s.isEmpty()) c.items.add(s);
            }
            c.off = j.optBoolean("off", false);
            if (!c.empty()) out.put(k, c);
        }
    }

    /** Tolerant: empty, damaged or unknown data gives an empty menu, and unknown keys are ignored. */
    static SchoolMenu fromJson(String raw) {
        SchoolMenu m = new SchoolMenu();
        if (raw == null || raw.isEmpty()) return m;
        try {
            JSONObject o = new JSONObject(raw);
            m.nextId = Math.max(1, o.optInt("next", 1));
            JSONArray ch = o.optJSONArray("children");
            if (ch != null) for (int i = 0; i < ch.length(); i++) {
                JSONObject j = ch.optJSONObject(i);
                if (j == null || j.optString("id").isEmpty()) continue;
                Child c = new Child();
                c.id = j.optString("id");
                c.name = j.optString("name");
                JSONArray ma = j.optJSONArray("meals");
                if (ma != null) for (int k = 0; k < c.meals.length && k < ma.length(); k++) c.meals[k] = ma.optBoolean(k, true);
                JSONArray da = j.optJSONArray("days");
                if (da != null) for (int k = 0; k < c.days.length && k < da.length(); k++) c.days[k] = da.optBoolean(k, false);
                m.children.add(c);
            }
            readCells(o.optJSONObject("cells"), m.cells);
            readCells(o.optJSONObject("prev"), m.prev);
            JSONArray rc = o.optJSONArray("recent");
            if (rc != null) for (int i = 0; i < rc.length(); i++) m.know(rc.optString(i));
        } catch (Exception e) {
            return new SchoolMenu();
        }
        return m;
    }
}
