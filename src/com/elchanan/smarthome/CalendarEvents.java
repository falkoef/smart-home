package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/** The user's own events on single days of the calendar (a title, a day, optionally a time). No reminders. Pure logic. */
final class CalendarEvents {
    static final int ALL_DAY = -1;

    static final class Event {
        String id = "";
        String title = "";
        /** The day, as a Rata Die (see {@link HebrewDate}). */
        long rd;
        /** Minutes since midnight, or {@link #ALL_DAY}. */
        int minute = ALL_DAY;

        String timeText() {
            return minute < 0 ? "" : String.format(java.util.Locale.US, "%02d:%02d", minute / 60, minute % 60);
        }
    }

    final List<Event> events = new ArrayList<>();
    private int nextId = 1;

    Event add(String title, long rd, int minute) {
        Event e = new Event();
        e.id = "e" + nextId++;
        e.title = title;
        e.rd = rd;
        e.minute = minute;
        events.add(e);
        return e;
    }

    Event get(String id) {
        for (Event e : events) if (e.id.equals(id)) return e;
        return null;
    }

    void remove(String id) {
        for (int i = 0; i < events.size(); i++) if (events.get(i).id.equals(id)) {
            events.remove(i);
            return;
        }
    }

    /** The events of a day: all-day ones first, then by time. */
    List<Event> on(long rd) {
        List<Event> out = new ArrayList<>();
        for (Event e : events) if (e.rd == rd) out.add(e);
        Collections.sort(out, new Comparator<Event>() {
            @Override
            public int compare(Event a, Event b) {
                return Integer.compare(a.minute, b.minute);
            }
        });
        return out;
    }

    String toJson() {
        try {
            JSONArray a = new JSONArray();
            for (Event e : events) a.put(new JSONObject().put("id", e.id).put("t", e.title).put("rd", e.rd).put("m", e.minute));
            return a.toString();
        } catch (Exception ex) {
            return "[]";
        }
    }

    static CalendarEvents fromJson(String s) {
        CalendarEvents c = new CalendarEvents();
        if (s == null || s.isEmpty()) return c;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Event e = new Event();
                e.id = o.optString("id", "");
                e.title = o.optString("t", "");
                e.rd = o.optLong("rd", 0);
                e.minute = o.optInt("m", ALL_DAY);
                if (e.id.isEmpty()) e.id = "e" + (c.nextId++);
                c.events.add(e);
                if (e.id.startsWith("e")) try {
                    c.nextId = Math.max(c.nextId, Integer.parseInt(e.id.substring(1)) + 1);
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return c;
    }
}
