package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/** A Tuya device and the on/off switches we know how to drive. */
public class Device {

    public static class Switch {
        public final String code;
        public boolean on;
        public boolean pending;

        Switch(String code, boolean on) {
            this.code = code;
            this.on = on;
        }
    }

    // switch, switch_1..switch_N, switch_led, switch_usb1..N. Not switch_backlight etc.
    private static final Pattern SWITCH = Pattern.compile("^switch(?:_(\\d+)|_led|_usb(\\d+))?$");

    public String id;
    public String name;
    public String category;
    public String uid;
    public String room;
    public boolean online;
    public final List<Switch> switches = new ArrayList<>();

    static Device parse(JSONObject o) {
        Device d = new Device();
        d.id = o.optString("id");
        d.name = o.optString("name", d.id);
        d.category = o.optString("category");
        d.uid = o.optString("uid");
        d.online = o.optBoolean("online");
        JSONArray status = o.optJSONArray("status");
        if (status != null) {
            for (int i = 0; i < status.length(); i++) {
                JSONObject s = status.optJSONObject(i);
                if (s == null) continue;
                String code = s.optString("code");
                Object v = s.opt("value");
                if (v instanceof Boolean && SWITCH.matcher(code).matches()) {
                    d.switches.add(new Switch(code, (Boolean) v));
                }
            }
        }
        return d;
    }

    /** Hebrew label for a switch, e.g. "מתג 2". */
    public String label(Switch s) {
        Matcher m = SWITCH.matcher(s.code);
        if (!m.matches()) return s.code;
        if (m.group(1) != null) return switches.size() == 1 ? "הפעלה" : "מתג " + m.group(1);
        if (m.group(2) != null) return "USB " + m.group(2);
        if (s.code.equals("switch_led")) return "תאורה";
        return "הפעלה";
    }
}
