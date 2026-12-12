package com.elchanan.smarthome;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Backup of the user's settings (the "ui" blob of {@link UiStore}). Pure logic, no Android: the payload and its
 * whitelist, validation, merge into the current settings, the daily schedule, file names and retention, the state of
 * the Google connection. docs/settings-backup-spec.md explains every decision.
 *
 * The payload is built from an INCLUDED whitelist, and the merge ignores every other key: a key added to UiStore later
 * is never backed up or restored until someone puts it on a list (SettingsBackupTest checks that none is unclassified).
 * Nothing from the "smarthome" prefs (Tuya secret, PIN, Google tokens) is ever read here.
 */
final class SettingsBackup {
    private SettingsBackup() {}

    static final String KIND = "smarthome-settings";
    static final int MAX_BYTES = 2 * 1024 * 1024;
    /** Backups kept in the cloud (versions, not calendar days: a day with no change adds none). */
    static final int KEEP = 14;
    /** After a failed try, wait this long before the next automatic one. */
    static final long RETRY_MS = 30 * 60_000L;
    static final String DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata";

    /** What is backed up and restored: user data that cannot be recreated. */
    static final Set<String> INCLUDED = new HashSet<>(Arrays.asList(
            "theme", "city", "lat", "lon", "place", "weatherProvider",
            "tileOrder", "widgetOrder", "hiddenTiles", "hiddenWidgets", "tiles", "flow",
            "saverOn", "gameSound", "gameMusic", "saverDate", "saverLandscape", "saverFaces", "nightTile", "chargeOnly", "quietOn", "quietFrom", "quietTo",
            "schoolMenu", "calendarView", "calendarEvents", "familyEvents",
            "alertOn", "alertPre", "alertTop",
            "newsOn", "newsSource", "newsUrl", "newsPollMin", "newsRotateSec", "newsMaxAgeMin",
            "shabbatCity", "candleMin"));

    /**
     * What is left out, and stays as it is on the device: caches (weather, names from Tuya, hub ids) and the
     * holiday state (live state of Tuya automations the app changed, and ids of one account), "v" is rewritten.
     */
    static final Set<String> EXCLUDED = new HashSet<>(Arrays.asList(
            "v", "weather", "weatherAt", "gangNames", "gangTried", "acHub", "acRemote",
            "holiday", "holidayAutos", "holidayCopies", "holidayReady"));

    /** A backup that cannot be used; the message is shown to the user as it is. */
    static final class Bad extends Exception {
        Bad(String msg) {
            super(msg);
        }
    }

    // ---------------- payload ----------------

    /** The payload for a settings blob ("" or damaged = nothing to back up, throws). {@code at} is e.g. 2026-12-08T10:00:00. */
    static String build(String uiJson, int schema, int appVersion, String at) throws Bad {
        JSONObject ui;
        try {
            ui = new JSONObject(uiJson == null || uiJson.isEmpty() ? "{}" : uiJson);
        } catch (Exception e) {
            throw new Bad("ההגדרות במכשיר פגומות, אין מה לגבות.");
        }
        try {
            JSONObject out = new JSONObject();
            for (Iterator<String> it = ui.keys(); it.hasNext(); ) {
                String k = it.next();
                if (INCLUDED.contains(k)) out.put(k, ui.get(k));
            }
            return new JSONObject().put("kind", KIND).put("v", schema).put("app", appVersion)
                    .put("at", at).put("ui", out).toString();
        } catch (Exception e) {
            throw new Bad("לא הצלחתי לבנות את הגיבוי.");
        }
    }

    /** A backup that passed {@link #validate}. */
    static final class Parsed {
        JSONObject ui;
        int version;
        String at = "";
    }

    static Parsed validate(String text, int currentSchema) throws Bad {
        if (text == null || text.trim().isEmpty()) throw new Bad("הקובץ ריק.");
        if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new Bad("הקובץ גדול מדי.");
        JSONObject o;
        try {
            o = new JSONObject(text);
        } catch (Exception e) {
            throw new Bad("הקובץ לא תקין.");
        }
        if (!KIND.equals(o.optString("kind"))) throw new Bad("זה לא קובץ גיבוי של הבית החכם.");
        int v = o.optInt("v", 0);
        if (v < 1) throw new Bad("הקובץ לא תקין.");
        if (v > currentSchema) throw new Bad("הקובץ מגרסה חדשה יותר של האפליקציה. עדכנו את האפליקציה ונסו שוב.");
        JSONObject ui = o.optJSONObject("ui");
        if (ui == null) throw new Bad("הקובץ לא תקין.");
        Parsed p = new Parsed();
        p.ui = ui;
        p.version = v;
        p.at = o.optString("at", "");
        return p;
    }

    /**
     * The settings after a restore: the whitelisted keys from the backup (a key the backup lacks is removed, so the
     * default applies), everything else from the current settings. "v" is the current schema.
     */
    static String merge(String currentUi, Parsed p, int currentSchema) throws Bad {
        JSONObject cur;
        try {
            cur = new JSONObject(currentUi == null || currentUi.isEmpty() ? "{}" : currentUi);
        } catch (Exception e) {
            cur = new JSONObject();   // damaged: UiStore keeps a copy in ui_backup, the restore starts clean
        }
        try {
            for (String k : INCLUDED) cur.remove(k);
            for (Iterator<String> it = p.ui.keys(); it.hasNext(); ) {
                String k = it.next();
                if (INCLUDED.contains(k)) cur.put(k, p.ui.get(k));
            }
            cur.put("v", currentSchema);
            return cur.toString();
        } catch (Exception e) {
            throw new Bad("לא הצלחתי לשחזר את ההגדרות.");
        }
    }

    /** Hash of the backed-up content only (not the time or the app version), key order does not matter. */
    static String hash(String payload) {
        try {
            JSONObject ui = new JSONObject(payload).optJSONObject("ui");
            StringBuilder sb = new StringBuilder();
            canonical(ui == null ? new JSONObject() : ui, sb);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder h = new StringBuilder();
            for (byte b : d) h.append(String.format(Locale.US, "%02x", b));
            return h.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static void canonical(Object v, StringBuilder sb) throws Exception {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            List<String> keys = new ArrayList<>();
            for (Iterator<String> it = o.keys(); it.hasNext(); ) keys.add(it.next());
            Collections.sort(keys);
            sb.append('{');
            for (String k : keys) {
                sb.append(JSONObject.quote(k)).append(':');
                canonical(o.get(k), sb);
                sb.append(',');
            }
            sb.append('}');
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            sb.append('[');
            for (int i = 0; i < a.length(); i++) {
                canonical(a.get(i), sb);
                sb.append(',');
            }
            sb.append(']');
        } else if (v instanceof String) {
            sb.append(JSONObject.quote((String) v));
        } else {
            sb.append(String.valueOf(v));
        }
    }

    // ---------------- summary for the confirm screen ----------------

    static final class Summary {
        int calendarEvents, familyEvents, customTiles;
        String theme = "", city = "", at = "";
    }

    static Summary summary(Parsed p) {
        Summary s = new Summary();
        s.calendarEvents = arrayLength(p.ui.optString("calendarEvents", ""));
        s.familyEvents = arrayLength(p.ui.optString("familyEvents", ""));
        JSONObject t = p.ui.optJSONObject("tiles");
        s.customTiles = t == null ? 0 : t.length();
        s.theme = "light".equals(p.ui.optString("theme")) ? "בהיר" : "כהה";
        s.city = p.ui.optString("place", p.ui.optString("city", ""));
        s.at = p.at;
        return s;
    }

    private static int arrayLength(String json) {
        if (json == null || json.isEmpty()) return 0;
        try {
            return new JSONArray(json).length();
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- schedule ----------------

    /**
     * Time for the automatic backup: never done, or the last good one was on another calendar day; after a failed try
     * wait {@link #RETRY_MS}. Times are epoch millis, 0 = never.
     */
    static boolean due(long lastOkAt, long lastTryAt, long now, TimeZone tz) {
        if (lastTryAt > lastOkAt && now - lastTryAt < RETRY_MS && now >= lastTryAt) return false;
        if (lastOkAt == 0) return true;
        return dayNumber(now, tz) != dayNumber(lastOkAt, tz);
    }

    private static long dayNumber(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        return c.get(Calendar.YEAR) * 400L + c.get(Calendar.DAY_OF_YEAR);
    }

    /** Upload only when the content changed since the last good backup. */
    static boolean changed(String payload, String lastHash) {
        String h = hash(payload);
        return !h.isEmpty() && !h.equals(lastHash);
    }

    // ---------------- names and retention ----------------

    private static final Pattern NAME = Pattern.compile("^settings-(\\d{4})-(\\d{2})-(\\d{2})-(\\d{2})(\\d{2})\\.json$");

    /** settings-YYYY-MM-DD-HHmm.json (never updated in place: a new device cannot overwrite a good file of the same day). */
    static String fileName(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        return String.format(Locale.US, "settings-%04d-%02d-%02d-%02d%02d.json", c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    /** Sort key of a backup name (yyyymmddhhmm), -1 for a name that is not one of ours. */
    static long nameKey(String name) {
        if (name == null) return -1;
        Matcher m = NAME.matcher(name);
        if (!m.matches()) return -1;
        return Long.parseLong(m.group(1) + m.group(2) + m.group(3) + m.group(4) + m.group(5));
    }

    /** "08/12/2026 10:00" for a name, "" for a name that is not ours. */
    static String label(String name) {
        Matcher m = name == null ? null : NAME.matcher(name);
        if (m == null || !m.matches()) return "";
        return m.group(3) + "/" + m.group(2) + "/" + m.group(1) + " " + m.group(4) + ":" + m.group(5);
    }

    /** Our backups, newest first. A file of another name is ignored. */
    static List<String> sorted(List<String> names) {
        List<String> out = new ArrayList<>();
        for (String n : names) if (nameKey(n) >= 0) out.add(n);
        Collections.sort(out, (a, b) -> Long.compare(nameKey(b), nameKey(a)));
        return out;
    }

    /** Which names to delete so that {@code keep} remain. Only names of our pattern are ever returned. */
    static List<String> toDelete(List<String> names, int keep) {
        List<String> all = sorted(names);
        return all.size() <= keep ? new ArrayList<String>() : new ArrayList<>(all.subList(keep, all.size()));
    }

    // ---------------- first run on a device ----------------

    /**
     * A device that never backed up, with backups already in the cloud (a new tablet, a reinstall): do not back up
     * automatically, or its default settings would slowly push the real backups out. Ask first.
     */
    static boolean firstRunConflict(long lastOkAt, boolean decided, int cloudBackups) {
        return lastOkAt == 0 && !decided && cloudBackups > 0;
    }

    // ---------------- the Google connection ----------------

    static final int NOT_CONNECTED = 0, EXPIRED = 1, NO_DRIVE = 2, READY = 3;

    /**
     * State of the connection as the Backup page shows it. {@code wasConnected}: the device was signed in once and did not
     * sign out (a refresh token that Google rejected is dropped but this stays), so "connect again" and "never connected"
     * read differently. {@code scopes}: the scope string Google returned with the token.
     */
    static int connection(boolean hasClient, boolean signedIn, boolean wasConnected, String scopes) {
        if (!signedIn) return wasConnected && hasClient ? EXPIRED : NOT_CONNECTED;
        return scopes != null && hasScope(scopes, DRIVE_SCOPE) ? READY : NO_DRIVE;
    }

    static boolean hasScope(String scopes, String scope) {
        if (scopes == null) return false;
        for (String s : scopes.trim().split("[\\s,]+")) if (s.equals(scope)) return true;
        return false;
    }
}
