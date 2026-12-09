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
    /** Tile id of the Xiaomi robot vacuum in the tile order (a switch tile id is "deviceId/code"). */
    static final String VACUUM_TILE = "vacuum";
    /** The black vacuum icon, a choice stored as the vacuum tile's icon override (white is the default). */
    static final String VACUUM_BLACK = "vacuum_black";

    /**
     * Where the vacuum tile goes among the shown switch tiles: before the first tile that comes after it in the
     * saved order. Tiles not in the order count as after it. -1 if the vacuum has no place in the order.
     */
    static int vacuumSlot(List<String> order, List<String> shownIds) {
        int v = order.indexOf(VACUUM_TILE);
        if (v < 0) return -1;
        for (int i = 0; i < shownIds.size(); i++) {
            int k = order.indexOf(shownIds.get(i));
            if (k < 0 || k > v) return i;
        }
        return shownIds.size();
    }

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
            // The Xiaomi vacuum tile is not a Tuya device: its place is kept even while signed out.
            if (VACUUM_TILE.equals(id) && !out.contains(id)) {
                out.add(id);
                continue;
            }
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

    /**
     * Drag-and-drop: moves `id` to where `targetId` is among the visible tiles. Ids that are not
     * visible (offline, or in another room tab) keep their slots in the full order.
     */
    static boolean moveTo(List<String> order, List<String> visible, String id, String targetId) {
        // A repeated id (an old saved order, a device listed twice) would run past the end of the list: keep the first.
        List<String> vis = new ArrayList<>(new LinkedHashSet<>(visible));
        if (vis.size() != visible.size()) AppLog.w("order", "repeated id in the visible list: " + visible);
        int from = vis.indexOf(id), to = vis.indexOf(targetId);
        if (from < 0 || to < 0 || from == to) return false;
        for (String v : vis) if (!order.contains(v)) return false;
        Set<String> visSet = new LinkedHashSet<>(vis);
        Set<String> seen = new java.util.HashSet<>();
        for (java.util.Iterator<String> it = order.iterator(); it.hasNext(); ) {
            String o = it.next();
            if (visSet.contains(o) && !seen.add(o)) it.remove();
        }
        vis.remove(from);
        vis.add(to, id);
        int k = 0;
        for (int i = 0; i < order.size(); i++) {
            if (visSet.contains(order.get(i))) order.set(i, vis.get(k++));
        }
        return true;
    }

    /**
     * Night mode keeps one light on: the kitchen table. Index of the first name with both "שולחן" and
     * "מטבח", else the only name with "שולחן"; -1 when there is no clear match (then nothing is switched).
     */
    static int nightKeeper(List<String> names) {
        int onlyTable = -1, tables = 0;
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i) == null ? "" : names.get(i);
            if (!n.contains("שולחן")) continue;
            if (n.contains("מטבח")) return i;
            tables++;
            onlyTable = i;
        }
        return tables == 1 ? onlyTable : -1;
    }

    /** The tile the user picked for night mode when it is still there, else the name guess (-1: none). */
    static int nightKeeper(List<String> names, List<String> ids, String chosenId) {
        if (chosenId != null && !chosenId.isEmpty()) {
            int i = ids.indexOf(chosenId);
            if (i >= 0) return i;
        }
        return nightKeeper(names);
    }

    /** Night mode switches off lights and plain switches, but never heaters, AC, fans, curtains, locks, cameras, sensors or water. */
    static boolean nightSwitchable(String icon) {
        return !Arrays.asList("heater", "ac", "fan", "curtain", "tv", "lock", "camera", "sensor", "water").contains(icon);
    }

    // ---------------- IR air conditioner ----------------

    /** Tuya IR AC enums: mode 0 cool, 1 heat, 2 auto, 3 fan, 4 dry; wind 0 auto, 1 low, 2 mid, 3 high. */
    static final String[] AC_MODE_NAMES = {"קירור", "חימום", "אוטומטי", "מאוורר", "ייבוש"};
    static final String[] AC_WIND_NAMES = {"אוטומטית", "נמוכה", "בינונית", "גבוהה"};
    static final int AC_MIN_TEMP = 16, AC_MAX_TEMP = 30;

    static int acNextMode(int m) {
        return m < 0 || m >= AC_MODE_NAMES.length - 1 ? 0 : m + 1;
    }

    /** The mode button's cycle: cool > heat > dry > fan > cool. Auto (set from the physical remote) or unknown goes to cool. */
    static int acNextBarMode(int m) {
        switch (m) {
            case 0: return 1;
            case 1: return 4;
            case 4: return 3;
            default: return 0;
        }
    }

    static int acNextWind(int w) {
        return w < 0 || w >= AC_WIND_NAMES.length - 1 ? 0 : w + 1;
    }

    static int acClampTemp(int t) {
        return Math.max(AC_MIN_TEMP, Math.min(AC_MAX_TEMP, t));
    }

    static String acModeName(int m) {
        return m >= 0 && m < AC_MODE_NAMES.length ? AC_MODE_NAMES[m] : "?";
    }

    static String acWindName(int w) {
        return w >= 0 && w < AC_WIND_NAMES.length ? AC_WIND_NAMES[w] : "?";
    }

    /** Line icon (ic_*) drawn on the mode button. */
    static String acModeIcon(int m) {
        switch (m) {
            case 0: return "snowflake";
            case 1: return "sun";
            case 2: return "ac";
            case 3: return "fan";
            case 4: return "drop";
            default: return "generic";
        }
    }

    /** Tuya answers with numbers or numeric strings depending on the field: accept both. */
    static int acInt(Object v, int def) {
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException ignored) {
                return def;
            }
        }
        return def;
    }

    /** A remote that is an air conditioner behind an IR hub (Tuya category "infrared_ac"). */
    static boolean isIrAc(String category) {
        return "infrared_ac".equals(category);
    }

    // ---------------- grid sizing ----------------

    /** Columns for n tiles: few tiles get big ones (1-2 -> n, <=4 -> 2, <=6 -> 3, <=8 -> 4, else 5). */
    static int gridCols(int n) {
        if (n <= 1) return 1;
        if (n <= 2) return n;
        if (n <= 4) return 2;
        if (n <= 6) return 3;
        if (n <= 8) return 4;
        return 5;
    }

    /** Row height that fills `avail` (px) with `rows` rows, kept between min and max. */
    static int rowHeight(int avail, int rows, int gap, int min, int max) {
        if (rows <= 0 || avail <= 0) return min;
        int h = (avail - (rows - 1) * gap) / rows;
        return Math.max(min, Math.min(max, h));
    }

    // ---------------- icons ----------------

    /** Icon ids (drawable ic_<id>) offered in the picker, in display order. */
    static final String[] PICKER_ICONS = {
            "bulb", "ceiling", "lamp", "switch", "bed", "sofa", "kitchen", "dining", "bath", "plant", "plug",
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
            {"פינת אוכל", "dining"}, {"חדר אוכל", "dining"}, {"שולחן אוכל", "dining"}, {"אוכל", "dining"},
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
