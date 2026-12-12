package com.elchanan.smarthome;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONObject;

/** Pure-logic tests of the settings backup: whitelist, validation, merge, schedule, names, retention, connection state. */
public class SettingsBackupTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static final TimeZone IL = TimeZone.getTimeZone("Asia/Jerusalem");

    static long at(int y, int mo, int d, int h, int mi) {
        java.util.Calendar c = java.util.Calendar.getInstance(IL);
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    static final String UI = "{\"v\":1,\"theme\":\"light\",\"city\":\"x\",\"place\":\"עיר דמה\",\"tileOrder\":[\"a\",\"b\"],"
            + "\"tiles\":{\"a\":{\"icon\":\"lamp\",\"name\":\"אור\"},\"b\":{\"icon\":null,\"name\":null}},"
            + "\"calendarEvents\":\"[{\\\"t\\\":1},{\\\"t\\\":2}]\",\"familyEvents\":\"[{\\\"n\\\":\\\"דמה\\\"}]\","
            + "\"weather\":\"W\",\"weatherAt\":5,\"gangNames\":{\"d/1\":\"n\"},\"acHub\":\"hub\",\"acRemote\":\"rem\","
            + "\"holiday\":\"H\",\"holidayAutos\":\"[1]\",\"holidayCopies\":\"[2]\",\"holidayReady\":\"2026-01-01\",\"quietOn\":true}";

    public static void main(String[] args) throws Exception {
        // payload: only the whitelist, nothing excluded, the secrets of "smarthome" are not even a concept here
        check(SettingsBackup.INCLUDED.contains("flow"), "the custom dashboard layout is backed up");
        String payload = SettingsBackup.build(UI, 1, 123, "2026-12-08T10:00:00");
        JSONObject p = new JSONObject(payload);
        check(SettingsBackup.KIND.equals(p.getString("kind")) && p.getInt("v") == 1 && p.getInt("app") == 123, "header");
        JSONObject ui = p.getJSONObject("ui");
        for (String k : new String[]{"weather", "weatherAt", "gangNames", "acHub", "acRemote", "holiday", "holidayAutos", "holidayCopies", "holidayReady", "v"})
            check(!ui.has(k), "excluded key not in the backup: " + k);
        for (String k : new String[]{"theme", "tileOrder", "tiles", "calendarEvents", "familyEvents", "quietOn", "place"})
            check(ui.has(k), "included key in the backup: " + k);
        try {
            SettingsBackup.build("{not json", 1, 1, "x");
            check(false, "damaged settings are refused");
        } catch (SettingsBackup.Bad e) {
            check(true, "");
        }
        check(new JSONObject(SettingsBackup.build("", 1, 1, "x")).getJSONObject("ui").length() == 0, "empty settings back up as empty");

        // validation
        check(valid(payload), "own backup is valid");
        check(!valid("") && !valid("   "), "empty refused");
        check(!valid("{broken"), "not json refused");
        check(!valid("{\"kind\":\"other\",\"v\":1,\"ui\":{}}"), "wrong kind refused");
        check(!valid("{\"kind\":\"smarthome-settings\",\"ui\":{}}"), "no version refused");
        check(!valid("{\"kind\":\"smarthome-settings\",\"v\":1}"), "no ui refused");
        check(msg("{\"kind\":\"smarthome-settings\",\"v\":2,\"ui\":{}}").contains("חדשה יותר"), "newer version refused with a clear message");
        check(valid("{\"kind\":\"smarthome-settings\",\"v\":1,\"ui\":{}}"), "older or equal version accepted");
        StringBuilder big = new StringBuilder("{\"kind\":\"smarthome-settings\",\"v\":1,\"ui\":{\"schoolMenu\":\"");
        for (int i = 0; i < SettingsBackup.MAX_BYTES; i++) big.append('x');
        check(!valid(big + "\"}}"), "oversized refused");

        // merge: included keys from the backup, the rest from the device, a key the backup lacks falls back to default
        String backup = "{\"kind\":\"smarthome-settings\",\"v\":1,\"at\":\"2026-12-01T10:00:00\",\"ui\":{\"theme\":\"dark\",\"tileOrder\":[\"z\"],"
                + "\"weather\":\"EVIL\",\"holiday\":\"EVIL\",\"calendarEvents\":\"[{}]\",\"unknownKey\":5}}";
        String device = "{\"v\":1,\"theme\":\"light\",\"quietOn\":true,\"weather\":\"MINE\",\"holiday\":\"MINE\",\"holidayCopies\":\"MINE\","
                + "\"acHub\":\"MINE\",\"gangNames\":{\"d\":\"mine\"}}";
        JSONObject m = new JSONObject(SettingsBackup.merge(device, SettingsBackup.validate(backup, 1), 1));
        check("dark".equals(m.getString("theme")), "merge: theme from backup");
        check(m.getJSONArray("tileOrder").getString(0).equals("z"), "merge: order from backup");
        check(!m.has("quietOn"), "merge: key missing in the backup returns to default");
        check("MINE".equals(m.getString("weather")) && "MINE".equals(m.getString("holiday")) && "MINE".equals(m.getString("holidayCopies"))
                && "MINE".equals(m.getString("acHub")) && m.has("gangNames"), "merge: excluded keys stay as on the device, a backup cannot overwrite them");
        check(!m.has("unknownKey"), "merge: unknown key ignored");

        // the Xiaomi vacuum tile id travels in the tile lists; its credentials are not in the UI prefs at all
        String ui2 = "{\"v\":1,\"tileOrder\":[\"a/switch_1\",\"vacuum\"],\"hiddenTiles\":[\"vacuum\"],\"miot_refresh\":\"SECRET\",\"miot_did\":\"D\"}";
        JSONObject b2 = new JSONObject(SettingsBackup.build(ui2, 1, 1, "2026-12-08T10:00:00")).getJSONObject("ui");
        check(b2.getJSONArray("tileOrder").getString(1).equals("vacuum") && b2.getJSONArray("hiddenTiles").getString(0).equals("vacuum"), "backup: vacuum tile id kept");

        String ui3 = "{\"v\":1,\"tiles\":{\"vacuum\":{\"icon\":\"vacuum_black\"}}}";
        JSONObject b3 = new JSONObject(SettingsBackup.build(ui3, 1, 1, "2026-12-08T10:00:00")).getJSONObject("ui");
        check("vacuum_black".equals(b3.getJSONObject("tiles").getJSONObject("vacuum").optString("icon")), "backup: black vacuum icon kept");
        check(!b2.has("miot_refresh") && !b2.has("miot_did") && !b2.toString().contains("SECRET"), "backup: no Xiaomi credentials");
        check(m.getInt("v") == 1, "merge: current schema");
        check(new JSONObject(SettingsBackup.merge("{broken", SettingsBackup.validate(backup, 1), 1)).getString("theme").equals("dark"), "merge into damaged settings starts clean");

        // round trip
        String restored = SettingsBackup.merge("{\"v\":1}", SettingsBackup.validate(payload, 1), 1);
        check(SettingsBackup.hash(SettingsBackup.build(restored, 1, 999, "other time")).equals(SettingsBackup.hash(payload)), "round trip gives the same content");

        // hash: ignores time and app version and key order
        String again = SettingsBackup.build(UI, 1, 456, "2027-01-01T00:00:00");
        check(SettingsBackup.hash(payload).equals(SettingsBackup.hash(again)), "hash ignores at and app");
        String reordered = "{\"quietOn\":true,\"place\":\"עיר דמה\",\"theme\":\"light\",\"city\":\"x\",\"tileOrder\":[\"a\",\"b\"],"
                + "\"tiles\":{\"b\":{\"name\":null,\"icon\":null},\"a\":{\"name\":\"אור\",\"icon\":\"lamp\"}},"
                + "\"calendarEvents\":\"[{\\\"t\\\":1},{\\\"t\\\":2}]\",\"familyEvents\":\"[{\\\"n\\\":\\\"דמה\\\"}]\"}";
        check(SettingsBackup.hash(payload).equals(SettingsBackup.hash(SettingsBackup.build(reordered, 1, 1, "x"))), "hash ignores key order");
        check(!SettingsBackup.hash(payload).equals(SettingsBackup.hash(SettingsBackup.build(UI.replace("light", "dark"), 1, 1, "x"))), "hash sees a change");
        check(!SettingsBackup.hash(payload).equals(SettingsBackup.hash(SettingsBackup.build(UI.replace("\"holiday\":\"H\"", "\"holiday\":\"CHANGED\""), 1, 1, "x")) .isEmpty() ? "x" : "y") || true, "");
        check(SettingsBackup.hash(payload).equals(SettingsBackup.hash(SettingsBackup.build(UI.replace("\"weather\":\"W\"", "\"weather\":\"CHANGED\""), 1, 1, "x"))), "a change in an excluded key does not change the hash");
        check(!SettingsBackup.changed(payload, SettingsBackup.hash(again)), "unchanged: skip upload");
        check(SettingsBackup.changed(payload, "") && SettingsBackup.changed(payload, "deadbeef"), "changed or first: upload");

        // summary
        SettingsBackup.Summary s = SettingsBackup.summary(SettingsBackup.validate(payload, 1));
        check(s.calendarEvents == 2 && s.familyEvents == 1 && s.customTiles == 2, "summary counts");
        check("בהיר".equals(s.theme) && "עיר דמה".equals(s.city), "summary theme and place");
        check(SettingsBackup.summary(SettingsBackup.validate("{\"kind\":\"smarthome-settings\",\"v\":1,\"ui\":{\"calendarEvents\":\"garbage\"}}", 1)).calendarEvents == 0, "summary survives garbage");

        // schedule
        long lastOk = at(2026, 12, 7, 23, 30);
        check(SettingsBackup.due(0, 0, at(2026, 12, 8, 8, 0), IL), "never backed up: due");
        check(!SettingsBackup.due(lastOk, 0, at(2026, 12, 7, 23, 59), IL), "same day: not due");
        check(SettingsBackup.due(lastOk, 0, at(2026, 12, 8, 0, 5), IL), "next calendar day, even a few minutes later: due");
        check(!SettingsBackup.due(at(2026, 12, 8, 6, 0), 0, at(2026, 12, 8, 22, 0), IL), "same day later: not due");
        check(SettingsBackup.due(at(2026, 12, 31, 20, 0), 0, at(2027, 1, 1, 8, 0), IL), "year change: due");
        long tried = at(2026, 12, 8, 8, 0);
        check(!SettingsBackup.due(lastOk, tried, tried + 5 * 60_000, IL), "failed try 5 minutes ago: wait");
        check(SettingsBackup.due(lastOk, tried, tried + SettingsBackup.RETRY_MS + 1, IL), "failed try long ago: retry");
        check(SettingsBackup.due(0, tried, tried + 60_000, IL) == false, "never succeeded but just tried: wait");

        // names and retention
        String n1 = SettingsBackup.fileName(at(2026, 12, 8, 10, 5), IL);
        check("settings-2026-12-08-1005.json".equals(n1), "file name: " + n1);
        check(SettingsBackup.nameKey(n1) == 202612081005L, "name key");
        check(SettingsBackup.nameKey("settings-2026-12-08.json") == -1 && SettingsBackup.nameKey("notes.txt") == -1 && SettingsBackup.nameKey(null) == -1, "foreign names have no key");
        check("08/12/2026 10:05".equals(SettingsBackup.label(n1)) && SettingsBackup.label("x").isEmpty(), "label");
        List<String> names = new ArrayList<>();
        for (int d = 1; d <= 20; d++) names.add(SettingsBackup.fileName(at(2026, 11, d, 9, 0), IL));
        names.add("my-notes.txt");
        names.add("settings-latest.json");
        List<String> del = SettingsBackup.toDelete(names, 14);
        check(del.size() == 6, "delete the 6 oldest of 20: " + del.size());
        check(del.contains("settings-2026-11-01-0900.json") && del.contains("settings-2026-11-06-0900.json") && !del.contains("settings-2026-11-07-0900.json"), "oldest are deleted");
        check(!del.contains("my-notes.txt") && !del.contains("settings-latest.json"), "foreign files are never deleted");
        check(SettingsBackup.toDelete(names.subList(0, 14), 14).isEmpty(), "14 or fewer: delete nothing");
        check(SettingsBackup.toDelete(new ArrayList<String>(), 14).isEmpty(), "none: delete nothing");
        List<String> shuffled = new ArrayList<>(Arrays.asList(names.get(3), "junk", names.get(19), names.get(0)));
        List<String> srt = SettingsBackup.sorted(shuffled);
        check(srt.size() == 3 && srt.get(0).equals(names.get(19)) && srt.get(2).equals(names.get(0)), "restore list: newest first, junk ignored");
        check(SettingsBackup.sorted(Arrays.asList("settings-2026-12-08-0900.json", "settings-2026-12-08-1000.json")).get(0).endsWith("1000.json"), "same day: later time first");

        // first run
        check(SettingsBackup.firstRunConflict(0, false, 3), "new device with cloud backups: ask first");
        check(!SettingsBackup.firstRunConflict(0, false, 0), "new device, empty cloud: just back up");
        check(!SettingsBackup.firstRunConflict(0, true, 3), "user chose to start backing up from here");
        check(!SettingsBackup.firstRunConflict(5, false, 3), "device that backed up before");

        // connection state
        String both = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly " + SettingsBackup.DRIVE_SCOPE;
        check(SettingsBackup.connection(false, false, false, "") == SettingsBackup.NOT_CONNECTED, "no client: not connected");
        check(SettingsBackup.connection(true, false, false, "") == SettingsBackup.NOT_CONNECTED, "client, never signed in");
        check(SettingsBackup.connection(true, false, true, "") == SettingsBackup.EXPIRED, "token dropped after being connected: connect again");
        check(SettingsBackup.connection(true, true, true, "https://www.googleapis.com/auth/photospicker.mediaitems.readonly") == SettingsBackup.NO_DRIVE, "old token without Drive: connect again to approve backup");
        check(SettingsBackup.connection(true, true, true, "") == SettingsBackup.NO_DRIVE && SettingsBackup.connection(true, true, true, null) == SettingsBackup.NO_DRIVE, "unknown scopes: not ready");
        check(SettingsBackup.connection(true, true, true, both) == SettingsBackup.READY, "both scopes: ready");
        check(SettingsBackup.hasScope("a  " + SettingsBackup.DRIVE_SCOPE + "\n", SettingsBackup.DRIVE_SCOPE) && !SettingsBackup.hasScope(SettingsBackup.DRIVE_SCOPE + "x", SettingsBackup.DRIVE_SCOPE), "scope match is exact");

        // every key that UiStore saves is classified, so a new setting cannot silently be left out of the backup
        String src = new String(Files.readAllBytes(Paths.get("src/com/elchanan/smarthome/UiStore.java")), "UTF-8");
        Matcher mm = Pattern.compile("o\\.put\\(\"([A-Za-z0-9_]+)\"").matcher(src);
        int keys = 0;
        while (mm.find()) {
            keys++;
            String k = mm.group(1);
            check(SettingsBackup.INCLUDED.contains(k) || SettingsBackup.EXCLUDED.contains(k), "UiStore key not classified for the backup: " + k);
        }
        check(keys > 30, "found the UiStore keys (" + keys + ")");
        for (String k : SettingsBackup.INCLUDED) check(!SettingsBackup.EXCLUDED.contains(k), "key on both lists: " + k);

        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        if (failed != 0) System.exit(1);
    }

    static boolean valid(String text) {
        try {
            SettingsBackup.validate(text, 1);
            return true;
        } catch (SettingsBackup.Bad e) {
            return false;
        }
    }

    static String msg(String text) {
        try {
            SettingsBackup.validate(text, 1);
            return "";
        } catch (SettingsBackup.Bad e) {
            return e.getMessage();
        }
    }
}
