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
    public String irId;       // hub of an IR remote (Tuya "ir_id"), empty when not reported
    public String room;
    public boolean online;
    public final List<Switch> switches = new ArrayList<>();

    // Temperature/humidity sensor readings. Tuya sends raw integers; the scale (digits after the
    // decimal point) comes from the device specification and defaults to the common values.
    public Integer rawTemp, rawHumidity, rawBattery;
    public boolean batteryLow;           // from the enum "battery_state" when there is no percentage
    public int tempScale = 1, humidityScale = 0, batteryScale = 0;
    public String tempCode, humidityCode, batteryCode;

    private static final java.util.List<String> TEMP_CODES = java.util.Arrays.asList("va_temperature", "temp_current");
    private static final java.util.List<String> HUMIDITY_CODES = java.util.Arrays.asList("va_humidity", "humidity_value");

    /** True for a device that reports a temperature (and usually humidity), e.g. a Tuya TH sensor. */
    public boolean isClimate() {
        return rawTemp != null;
    }

    /** True once the scale came from the device specification, so no guessing is needed. */
    public boolean tempScaleKnown;

    public double temperature() {
        double t = rawTemp / Math.pow(10, tempScale);
        // Without the spec, guess: a room sensor never reads outside about -50..90, so try two decimals.
        if (!tempScaleKnown && (t < -50 || t > 90)) {
            double t2 = rawTemp / 100.0;
            if (t2 >= -50 && t2 <= 90) return t2;
        }
        return t;
    }

    public int humidity() {
        return rawHumidity == null ? -1 : (int) Math.round(rawHumidity / Math.pow(10, humidityScale));
    }

    /** Battery percentage, or -1 when unknown. */
    public int battery() {
        return rawBattery == null ? -1 : (int) Math.round(rawBattery / Math.pow(10, batteryScale));
    }

    public boolean isBatteryLow() {
        int b = battery();
        return b >= 0 ? b <= 20 : batteryLow;
    }

    static Device parse(JSONObject o) {
        Device d = new Device();
        d.id = o.optString("id");
        d.name = o.optString("name", d.id);
        d.category = o.optString("category");
        d.uid = o.optString("uid");
        d.irId = o.optString("ir_id", "");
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
                } else if (v instanceof Number && TEMP_CODES.contains(code) && d.rawTemp == null) {
                    d.rawTemp = ((Number) v).intValue();
                    d.tempCode = code;
                } else if (v instanceof Number && HUMIDITY_CODES.contains(code) && d.rawHumidity == null) {
                    d.rawHumidity = ((Number) v).intValue();
                    d.humidityCode = code;
                } else if (v instanceof Number && "battery_percentage".equals(code)) {
                    d.rawBattery = ((Number) v).intValue();
                    d.batteryCode = code;
                } else if (v instanceof String && "battery_state".equals(code)) {
                    d.batteryLow = "low".equals(v);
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
