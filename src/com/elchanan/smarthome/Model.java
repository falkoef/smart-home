package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure logic (no Android classes) so it can be tested on a plain JVM. */
final class Model {

    private Model() {}

    /** One tile = one switch ("gang") of one device. */
    static final class Tile {
        final Device device;
        final Device.Switch sw;
        Tile(Device d, Device.Switch s) {
            device = d;
            sw = s;
        }
        /** Stable across restarts and renames. */
        String id() {
            return device.id + "/" + sw.code;
        }
    }

    static List<Tile> split(List<Device> devices) {
        List<Tile> out = new ArrayList<>();
        for (Device d : devices) for (Device.Switch s : d.switches) out.add(new Tile(d, s));
        return out;
    }

    /**
     * Name shown when the user has not renamed the tile: the gang's own name from Tuya if we got it,
     * otherwise the device name (plus the gang label when the device has several).
     */
    static String defaultName(Tile t, Map<String, String> gangNames) {
        String custom = gangNames == null ? null : gangNames.get(t.id());
        if (custom != null && !custom.trim().isEmpty()) return custom.trim();
        if (t.device.switches.size() <= 1) return t.device.name;
        return t.device.name + " · " + t.device.label(t.sw);
    }

    /**
     * Saved order merged with what exists now: ids that are gone from the account are dropped,
     * new ones are appended. Offline tiles stay in `known` so their place survives an outage.
     */
    static List<String> mergeOrder(List<String> saved, List<String> known) {
        Set<String> knownSet = new LinkedHashSet<>(known);
        List<String> out = new ArrayList<>();
        for (String id : saved) if (knownSet.remove(id)) out.add(id);
        out.addAll(knownSet);
        return out;
    }

    /**
     * Ids to keep in the order: every current tile, plus saved ids of devices that are still in the
     * account but report no switches right now (e.g. offline), so their place is not lost.
     */
    static List<String> knownIds(List<Device> devices, List<String> saved) {
        Set<String> deviceIds = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (Device d : devices) {
            deviceIds.add(d.id);
            for (Device.Switch s : d.switches) out.add(d.id + "/" + s.code);
        }
        for (String id : saved) {
            int slash = id.indexOf('/');
            if (slash > 0 && deviceIds.contains(id.substring(0, slash)) && !out.contains(id)) out.add(id);
        }
        return out;
    }

    /** Swaps `id` with the nearest visible neighbour (dir = -1 / +1) inside the full order. */
    static boolean move(List<String> order, List<String> visible, String id, int dir) {
        int v = visible.indexOf(id);
        int w = v + dir;
        if (v < 0 || w < 0 || w >= visible.size()) return false;
        int a = order.indexOf(id), b = order.indexOf(visible.get(w));
        if (a < 0 || b < 0) return false;
        order.set(a, visible.get(w));
        order.set(b, id);
        return true;
    }

    // ---------------- icons ----------------

    /** Icon ids (drawable ic_<id>) offered in the picker, in display order. */
    static final String[] PICKER_ICONS = {
            "bulb", "ceiling", "lamp", "switch", "bed", "sofa", "kitchen", "bath", "plant", "plug",
            "clock", "heater", "ac", "fan", "curtain", "tv", "door", "lock", "camera", "sensor",
            "water", "power", "sun", "moon", "generic"
    };

    private static final String[][] NAME_HINTS = {
            // keyword (Hebrew / English), icon
            {"שבת", "clock"}, {"טיימר", "clock"}, {"timer", "clock"},
            {"תנור", "heater"}, {"דוד", "heater"}, {"חימום", "heater"}, {"heater", "heater"},
            {"מזגן", "ac"}, {"מאוורר", "fan"}, {"וילון", "curtain"}, {"תריס", "curtain"},
            {"טלוויזיה", "tv"}, {"מצלמה", "camera"},
            {"אמבט", "bath"}, {"שירותים", "bath"}, {"מקלחת", "bath"},
            {"מטבח", "kitchen"},
            {"הורים", "bed"}, {"שינה", "bed"}, {"ילדים", "bed"}, {"חדר", "bed"},
            {"סלון", "sofa"}, {"מרפסת", "plant"}, {"גינה", "plant"},
            {"כניסה", "door"}, {"דלת", "door"}, {"מסדרון", "ceiling"},
    };

    /** Default icon: by Tuya category first, then by the Hebrew name, then generic. */
    static String defaultIcon(String category, String name) {
        String byCat = iconForCategory(category);
        if (byCat != null && !byCat.equals("switch") && !byCat.equals("plug")) return byCat;
        String n = name == null ? "" : name.toLowerCase();
        for (String[] h : NAME_HINTS) if (n.contains(h[0])) return h[1];
        return byCat != null ? byCat : "generic";
    }

    /** Tuya product category codes: https://developer.tuya.com/en/docs/iot/standarddescription */
    static String iconForCategory(String c) {
        if (c == null) return null;
        switch (c) {
            case "kg": case "tdq": case "cjkg": case "ckqdkg": return "switch";
            case "cz": case "pc": case "wxkg": return "plug";
            case "dj": case "dd": case "fwd": case "dc": case "tgq": case "tgkg": case "tyndj": return "bulb";
            case "xdd": case "ykq": return "ceiling";
            case "qn": case "rs": case "znrb": return "heater";
            case "kt": case "ktkzq": return "ac";
            case "fs": case "fsd": return "fan";
            case "cl": case "clkg": case "mc": return "curtain";
            case "wk": case "wkcz": case "wsdcg": case "pir": case "hjjcy": case "ywbj": case "rqbj":
            case "sgbj": case "mcs": return "sensor";
            case "sp": case "dghsxj": return "camera";
            case "ms": case "jtmspro": return "lock";
            case "sj": case "sd": return "water";
            default: return null;
        }
    }

    static boolean knownIcon(String id) {
        return id != null && Arrays.asList(PICKER_ICONS).contains(id);
    }
}
