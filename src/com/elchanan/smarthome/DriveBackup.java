package com.elchanan.smarthome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The cloud side of the settings backup: files in the hidden "appDataFolder" of the user's Google Drive (scope
 * drive.appdata: this app only, invisible in the Drive UI). The logic (what is saved, names, schedule, retention) is in
 * {@link SettingsBackup}. A backup is never updated in place: every one is a new file with the time in its name, and
 * the oldest are deleted only after a successful upload and a successful listing. State lives in the "smarthome" prefs
 * so it is never part of a backup. Nothing runs in the background: the daily check is called while the dashboard is open.
 */
final class DriveBackup {
    private DriveBackup() {}

    static final String PREF_ON = "bk_on";               // automatic daily backup (default on)
    static final String PREF_OK_AT = "bk_ok_at";         // last good backup (epoch ms)
    static final String PREF_TRY_AT = "bk_try_at";       // last try, good or not
    static final String PREF_HASH = "bk_hash";           // content hash of the last good backup
    static final String PREF_ERROR = "bk_error";         // message of the last failure, "" = none
    static final String PREF_DECIDED = "bk_decided";     // the user chose to back up from this device
    static final String PREF_CLOUD_N = "bk_cloud_n";     // backups found at the first run, > 0 = waiting for a choice

    private static final String FILES = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files";

    /** One backup in the cloud. */
    static final class Entry {
        String id, name;
    }

    interface Listener {
        void onStatus(String msg, boolean error, boolean done);
    }

    private static volatile boolean busy;
    private static volatile Listener listener;

    static void setListener(Listener l) {
        listener = l;
    }

    static boolean busy() {
        return busy;
    }

    private static void report(String msg, boolean error, boolean done) {
        Listener l = listener;
        if (l != null) l.onStatus(msg, error, done);
    }

    // ---------------- state ----------------

    static boolean enabled(SharedPreferences prefs) {
        return prefs.getBoolean(PREF_ON, true);
    }

    static int connection(SharedPreferences prefs) {
        return SettingsBackup.connection(PhotoFrame.hasClient(prefs), PhotoFrame.signedIn(prefs),
                prefs.getLong(PhotoFrame.PREF_ACCOUNT_AT, 0) > 0, PhotoFrame.scopes(prefs));
    }

    static boolean waitingForChoice(SharedPreferences prefs) {
        return prefs.getInt(PREF_CLOUD_N, 0) > 0 && !prefs.getBoolean(PREF_DECIDED, false);
    }

    /** "גיבוי אחרון: 8.12 10:00", or the last failure, for the status line. */
    static String statusLine(SharedPreferences prefs) {
        String err = prefs.getString(PREF_ERROR, "");
        long ok = prefs.getLong(PREF_OK_AT, 0);
        String last = ok == 0 ? "עוד לא בוצע גיבוי מהמכשיר הזה."
                : "גיבוי אחרון: " + new SimpleDateFormat("d.M HH:mm", Locale.US).format(new Date(ok)) + ".";
        return err.isEmpty() ? last : last + " הניסיון האחרון נכשל: " + err;
    }

    /** Another account is a new start: its backups must not be pushed out by this device's settings. */
    static void forgetState(SharedPreferences prefs) {
        prefs.edit().remove(PREF_OK_AT).remove(PREF_TRY_AT).remove(PREF_HASH).remove(PREF_ERROR)
                .remove(PREF_DECIDED).remove(PREF_CLOUD_N).apply();
    }

    // ---------------- Drive calls ----------------

    static List<Entry> list(String token) throws Exception {
        List<Entry> out = new ArrayList<>();
        String page = null;
        do {
            String url = FILES + "?spaces=appDataFolder&pageSize=100&fields=" + enc("nextPageToken,files(id,name)")
                    + (page == null ? "" : "&pageToken=" + enc(page));
            JSONObject o = new JSONObject(new String(call("GET", url, token, null, null), "UTF-8"));
            JSONArray fs = o.optJSONArray("files");
            if (fs != null) for (int i = 0; i < fs.length(); i++) {
                Entry e = new Entry();
                e.id = fs.getJSONObject(i).getString("id");
                e.name = fs.getJSONObject(i).optString("name", "");
                out.add(e);
            }
            page = o.optString("nextPageToken", "");
            if (page.isEmpty()) page = null;
        } while (page != null);
        return out;
    }

    static void upload(String token, String name, String content) throws Exception {
        String b = "smarthome" + Long.toHexString(System.nanoTime());
        String meta = new JSONObject().put("name", name).put("mimeType", "application/json")
                .put("parents", new JSONArray().put("appDataFolder")).toString();
        String body = "--" + b + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + meta
                + "\r\n--" + b + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + content + "\r\n--" + b + "--";
        call("POST", UPLOAD + "?uploadType=multipart&fields=id", token, body.getBytes("UTF-8"), "multipart/related; boundary=" + b);
    }

    static String download(String token, String id) throws Exception {
        return new String(call("GET", FILES + "/" + enc(id) + "?alt=media", token, null, null), "UTF-8");
    }

    static void delete(String token, String id) throws Exception {
        call("DELETE", FILES + "/" + enc(id), token, null, null);
    }

    private static byte[] call(String method, String url, String token, byte[] body, String type) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20_000);
        c.setReadTimeout(60_000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", type);
            c.getOutputStream().write(body);
        }
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
            }
            if (code >= 400) throw new PhotoFrame.Http(code, new String(bo.toByteArray(), "UTF-8"));
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    static String describe(Exception e) {
        if (e instanceof PhotoFrame.Http) {
            PhotoFrame.Http h = (PhotoFrame.Http) e;
            if (h.code == 403 && (h.body.contains("accessNotConfigured") || h.body.contains("SERVICE_DISABLED")))
                return "צריך להפעיל Google Drive API בפרויקט ב-Google Cloud.";
            if (h.code == 403 || h.code == 401) return "אין הרשאה לגיבוי ב-Drive. התחברו מחדש בהגדרות Google.";
            if (h.code == 429 || h.code >= 500) return "Google Drive לא זמין כרגע. ננסה שוב בהמשך.";
        }
        return PhotoFrame.describe(e);
    }

    // ---------------- the backup itself ----------------

    /** The settings as stored now (the "ui" blob), as the payload to back up. */
    static String payload(Context c) throws SettingsBackup.Bad {
        String ui = c.getSharedPreferences("smarthome_ui", Context.MODE_PRIVATE).getString("ui", "");
        int app = 0;
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            app = (int) pi.versionCode;
        } catch (Exception ignored) {
        }
        String at = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date());
        return SettingsBackup.build(ui, UiStore.SCHEMA, app, at);
    }

    /**
     * Called while the dashboard is open: starts the daily backup if it is due. No-op when switched off, not connected
     * with the Drive scope, or already running; never touches the network otherwise.
     */
    static void maybeRun(Context app, SharedPreferences prefs) {
        // plain pref reads first: this is called on every tick, and connection() decrypts with the Keystore
        if (busy || !enabled(prefs) || waitingForChoice(prefs)) return;
        long now = System.currentTimeMillis();
        if (!SettingsBackup.due(prefs.getLong(PREF_OK_AT, 0), prefs.getLong(PREF_TRY_AT, 0), now, TimeZone.getDefault())) return;
        if (connection(prefs) != SettingsBackup.READY) return;
        run(app, prefs, false);
    }

    /** By hand ("back up now"): also from a device that was waiting for the first-run choice (then it already chose). */
    static void runNow(Context app, SharedPreferences prefs) {
        if (busy) return;
        run(app, prefs, true);
    }

    private static void run(Context app, SharedPreferences prefs, boolean manual) {
        busy = true;
        prefs.edit().putLong(PREF_TRY_AT, System.currentTimeMillis()).apply();
        new Thread(() -> {
            try {
                report("מגבה ל-Google Drive…", false, false);
                String token = PhotoFrame.accessToken(prefs);
                List<Entry> all = list(token);
                List<String> names = new ArrayList<>();
                for (Entry e : all) names.add(e.name);
                int mine = SettingsBackup.sorted(names).size();
                if (SettingsBackup.firstRunConflict(prefs.getLong(PREF_OK_AT, 0), prefs.getBoolean(PREF_DECIDED, false), mine)) {
                    prefs.edit().putInt(PREF_CLOUD_N, mine).apply();
                    report("נמצאו " + mine + " גיבויים בענן. בוחרים: לשחזר או להתחיל לגבות מהמכשיר הזה.", false, true);
                    return;
                }
                String payload = payload(app);
                String hash = SettingsBackup.hash(payload);
                if (!SettingsBackup.changed(payload, prefs.getString(PREF_HASH, "")) && mine > 0) {
                    prefs.edit().putLong(PREF_OK_AT, System.currentTimeMillis()).putString(PREF_ERROR, "").apply();
                    report(manual ? "אין שינוי מאז הגיבוי האחרון." : "", false, true);
                    return;
                }
                upload(token, SettingsBackup.fileName(System.currentTimeMillis(), TimeZone.getDefault()), payload);
                prefs.edit().putLong(PREF_OK_AT, System.currentTimeMillis()).putString(PREF_HASH, hash)
                        .putString(PREF_ERROR, "").putInt(PREF_CLOUD_N, 0).putBoolean(PREF_DECIDED, true).apply();
                // retention only after a good upload and a good listing (the listing above did not throw)
                List<String> old = SettingsBackup.toDelete(names, SettingsBackup.KEEP - 1);
                for (Entry e : all) if (old.contains(e.name)) {
                    try {
                        delete(token, e.id);
                    } catch (Exception ignored) {
                        // the next backup deletes it
                    }
                }
                report("הגיבוי נשמר.", false, true);
            } catch (Exception e) {
                String m = describe(e);
                prefs.edit().putString(PREF_ERROR, m).apply();
                report(m, true, true);
            } finally {
                busy = false;
            }
        }, "settings-backup").start();
    }

    /** The user chose to back up from this device although the cloud has backups: from now on it is automatic. */
    static void startFromHere(Context app, SharedPreferences prefs) {
        prefs.edit().putBoolean(PREF_DECIDED, true).putInt(PREF_CLOUD_N, 0).apply();
        runNow(app, prefs);
    }

    interface ListResult {
        void done(List<Entry> sortedNewestFirst, String error);
    }

    /** Lists the backups in the cloud (our names only, newest first), on its own thread. */
    static void listAsync(SharedPreferences prefs, ListResult out) {
        if (busy) {
            out.done(null, "פעולה אחרת עוד רצה.");
            return;
        }
        busy = true;
        new Thread(() -> {
            try {
                String token = PhotoFrame.accessToken(prefs);
                List<Entry> all = list(token);
                List<Entry> mine = new ArrayList<>();
                for (Entry e : all) if (SettingsBackup.nameKey(e.name) >= 0) mine.add(e);
                java.util.Collections.sort(mine, (a, b) -> Long.compare(SettingsBackup.nameKey(b.name), SettingsBackup.nameKey(a.name)));
                out.done(mine, null);
            } catch (Exception e) {
                out.done(null, describe(e));
            } finally {
                busy = false;
            }
        }, "settings-backup-list").start();
    }

    interface TextResult {
        void done(String text, String error);
    }

    /** Downloads one backup's text, on its own thread. */
    static void fetchAsync(SharedPreferences prefs, String id, TextResult out) {
        if (busy) {
            out.done(null, "פעולה אחרת עוד רצה.");
            return;
        }
        busy = true;
        new Thread(() -> {
            try {
                out.done(download(PhotoFrame.accessToken(prefs), id), null);
            } catch (Exception e) {
                out.done(null, describe(e));
            } finally {
                busy = false;
            }
        }, "settings-backup-get").start();
    }
}
