package com.elchanan.smarthome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Photos for the screen saver, from Google Photos, the same way as the google-photos-frame TV app:
 * the Picker API (the only sanctioned way to read a user's photos since April 2025).
 *
 * - Sign-in: OAuth "Desktop app" client with a loopback redirect. The app listens on 127.0.0.1 and opens the
 *   device browser at Google's consent page; the refresh token is kept encrypted (SecretStore).
 *   The client ID/secret are typed in by the user: the repo is public, so nothing is baked in.
 * - Picking: a Picker session whose pickerUri opens on this tablet; we poll until the user taps "Done".
 * - The picked photos are downloaded once, at screen size, into the app's files ("frame/"). The slideshow then
 *   works offline and does not care that Picker URLs expire after an hour. Picking again replaces the set.
 *
 * One job at a time, on its own thread, independent of the activity (the user is in the browser meanwhile).
 */
final class PhotoFrame {
    private PhotoFrame() {}

    static final String SCOPE = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly";
    private static final String AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String PICKER = "https://photospicker.googleapis.com/v1";
    static final String PREF_CLIENT_ID = "g_client_id";
    static final String PREF_SECRET = "g_client_secret_enc";
    static final String PREF_REFRESH = "g_refresh_enc";
    static final String PREF_ACCOUNT_AT = "g_signed_in_at";
    /** Scopes Google granted with the token (the user may uncheck one), as returned at sign-in and at every refresh. */
    static final String PREF_SCOPES = "g_scopes";
    /** Shared album link (a capability URL: anyone with it sees the album), kept encrypted. */
    static final String PREF_ALBUM = "g_album_enc";
    static final String PREF_ALBUM_TITLE = "g_album_title";
    static final String PREF_ALBUM_SYNCED = "g_album_synced_at";
    static final String PREF_ALBUM_TRIED = "g_album_tried_at";
    /** Legacy: names of shown album photos (now the file album_shown.txt), so the next batch has new ones. */
    static final String PREF_ALBUM_SHOWN = "g_album_shown";
    /** Photos downloaded from the album at a time. */
    static final int ALBUM_BATCH = 20;
    /** Pages of 300 read after the first one (an album of up to about 12,000 photos). */
    static final int MAX_PAGES = 40;
    /** After a try (failed or not), wait at least this long before the next automatic one. */
    static final long ALBUM_RETRY_MS = 10 * 60_000;
    /** More photos than this are not downloaded (about 300 KB each at tablet size). */
    static final int MAX_PHOTOS = 300;
    private static final String DIR = "frame";

    /** Progress of the running job, for the settings screen. Called on the job's thread. */
    interface Listener {
        void onStatus(String msg, boolean error, boolean done);
    }

    private static volatile Listener listener;
    private static volatile boolean busy;
    private static volatile String lastMsg = "";
    private static volatile boolean lastError;

    static void setListener(Listener l) {
        listener = l;
    }

    static boolean busy() {
        return busy;
    }

    static String lastMessage() {
        return lastMsg;
    }

    static boolean lastWasError() {
        return lastError;
    }

    private static void report(String msg, boolean error, boolean done) {
        lastMsg = msg;
        lastError = error;
        Listener l = listener;
        if (l != null) l.onStatus(msg, error, done);
    }

    // ---------------- local photos ----------------

    static File dir(Context c) {
        return new File(c.getFilesDir(), DIR);
    }

    /** The downloaded photos, in the order they were picked. */
    static List<File> photos(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".jpg"));
        List<File> out = new ArrayList<>();
        if (fs == null) return out;
        Arrays.sort(fs, (a, b) -> a.getName().compareTo(b.getName()));
        out.addAll(Arrays.asList(fs));
        return out;
    }

    static int count(Context c) {
        String[] fs = dir(c).list((d, n) -> n.endsWith(".jpg"));
        return fs == null ? 0 : fs.length;
    }

    static void deletePhotos(Context c) {
        deleteDir(dir(c));
    }

    private static void deleteDir(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
    }

    // ---------------- dates the photos were taken ----------------

    /** File name to taken-at millis, one "name=millis" per line; in filesDir (not frame/, which is wiped per batch). */
    private static final String DATES = "photo_dates.txt";
    private static java.util.Map<String, Long> dateCache;

    private static synchronized java.util.Map<String, Long> dates(Context c) {
        if (dateCache != null) return dateCache;
        java.util.Map<String, Long> m = new java.util.HashMap<>();
        File f = new File(c.getFilesDir(), DATES);
        try {
            if (f.isFile()) {
                for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").split("\n")) {
                    int e = line.lastIndexOf('=');
                    if (e > 0) m.put(line.substring(0, e), Long.parseLong(line.substring(e + 1).trim()));
                }
            }
        } catch (Exception ignored) {
            // damaged: carry on with what was read
        }
        dateCache = m;
        return m;
    }

    /** When the photo was taken (ms), 0 when not known. */
    static synchronized long takenAt(Context c, String name) {
        Long t = dates(c).get(name);
        return t == null ? 0 : t;
    }

    /** Remembers the dates ({@code name -> ms}, unknown = 0 is ignored) and forgets photos no longer in frame/. */
    static synchronized void saveDates(Context c, java.util.Map<String, Long> fresh) {
        java.util.Map<String, Long> m = dates(c);
        for (java.util.Map.Entry<String, Long> e : fresh.entrySet()) if (e.getValue() > 0) m.put(e.getKey(), e.getValue());
        String[] have = dir(c).list();
        if (have != null) m.keySet().retainAll(Arrays.asList(have));
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Long> e : m.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        try (FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), DATES))) {
            o.write(sb.toString().getBytes("UTF-8"));
        } catch (Exception ignored) {
            // no dates this time: the photos show without one
        }
    }

    // ---------------- account ----------------

    static boolean signedIn(SharedPreferences prefs) {
        return !SecretStore.loadValue(prefs, PREF_REFRESH).isEmpty();
    }

    /** Granted scopes as stored; "" for a token from before they were recorded (it holds the Photos scope only). */
    static String scopes(SharedPreferences prefs) {
        return prefs.getString(PREF_SCOPES, "");
    }

    /** Photos access: a token without a recorded scope list is an old one, which was granted for Photos only. */
    static boolean photosGranted(SharedPreferences prefs) {
        String sc = scopes(prefs);
        return sc.isEmpty() || SettingsBackup.hasScope(sc, SCOPE);
    }

    static boolean driveGranted(SharedPreferences prefs) {
        return SettingsBackup.hasScope(scopes(prefs), SettingsBackup.DRIVE_SCOPE);
    }

    static boolean hasClient(SharedPreferences prefs) {
        return !prefs.getString(PREF_CLIENT_ID, "").isEmpty() && !SecretStore.loadValue(prefs, PREF_SECRET).isEmpty();
    }

    /** Forgets the account here and revokes the token at Google (best effort). Runs on the caller's thread. */
    static void signOut(SharedPreferences prefs) {
        String rt = SecretStore.loadValue(prefs, PREF_REFRESH);
        try {
            SecretStore.saveValue(prefs, PREF_REFRESH, "");
        } catch (Exception ignored) {
        }
        prefs.edit().remove(PREF_ACCOUNT_AT).remove(PREF_SCOPES).apply();
        DriveBackup.forgetState(prefs);   // the backup guard is per account
        if (rt.isEmpty()) return;
        try {
            post("https://oauth2.googleapis.com/revoke", "token=" + enc(rt));
        } catch (Exception ignored) {
            // an already-invalid token is still signed out
        }
    }

    /**
     * Sign-in, then (if it worked) picking. Opens the browser for consent; the browser comes back to
     * http://127.0.0.1:port with ?code=..., which we exchange for a refresh token.
     */
    static void signIn(Context app, SharedPreferences prefs, Runnable bringToFront) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                String id = prefs.getString(PREF_CLIENT_ID, ""), secret = SecretStore.loadValue(prefs, PREF_SECRET);
                if (id.isEmpty() || secret.isEmpty()) throw new Msg("צריך קודם לשמור Client ID ו-Client Secret.");
                byte[] rnd = new byte[32];
                SecureRandom sr = new SecureRandom();
                sr.nextBytes(rnd);
                String verifier = b64(rnd);
                String challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")));
                sr.nextBytes(rnd);
                String state = b64(rnd);
                String code;
                try (ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
                    server.setSoTimeout(10 * 60_000);
                    String redirect = "http://127.0.0.1:" + server.getLocalPort();
                    String url = AUTH_URL + "?client_id=" + enc(id) + "&redirect_uri=" + enc(redirect)
                            + "&response_type=code&scope=" + enc(SCOPE + " " + SettingsBackup.DRIVE_SCOPE) + "&include_granted_scopes=true&access_type=offline"
                            + "&prompt=" + enc("consent select_account") + "&state=" + enc(state)
                            + "&code_challenge=" + enc(challenge) + "&code_challenge_method=S256";
                    report("נפתח דפדפן. בוחרים חשבון Google ומאשרים גישה…", false, false);
                    app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    code = awaitCode(server, state);
                    JSONObject tok = new JSONObject(post(TOKEN_URL, "code=" + enc(code) + "&client_id=" + enc(id)
                            + "&client_secret=" + enc(secret) + "&redirect_uri=" + enc(redirect)
                            + "&grant_type=authorization_code&code_verifier=" + enc(verifier)));
                    String rt = tok.optString("refresh_token", "");
                    if (rt.isEmpty()) throw new Msg("Google לא החזיר refresh token. נסו שוב.");
                    SecretStore.saveValue(prefs, PREF_REFRESH, rt);
                    prefs.edit().putLong(PREF_ACCOUNT_AT, System.currentTimeMillis())
                            .putString(PREF_SCOPES, tok.optString("scope", "")).apply();
                }
                bringToFront.run();
                report("מחובר ל-Google.", false, true);
            } catch (Exception e) {
                bringToFront.run();
                report(describe(e), true, true);
            } finally {
                busy = false;
            }
        }, "google-signin").start();
    }

    /** Serves the loopback redirect: answers every request, returns the first ?code= (or throws on ?error=). */
    private static String awaitCode(ServerSocket server, String state) throws Exception {
        while (true) {
            try (Socket s = server.accept()) {
                s.setSoTimeout(15_000);
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                String line = in.readLine();
                String path = line == null ? "" : line.split(" ").length > 1 ? line.split(" ")[1] : "";
                String code = param(path, "code"), err = param(path, "error"), st = param(path, "state");
                boolean ours = (code != null || err != null) && state.equals(st);
                String body = ours && code != null
                        ? "<h2>התחברת בהצלחה</h2><p>אפשר לסגור את הדפדפן ולחזור לאפליקציית הבית החכם.</p>"
                        : ours ? "<h2>הגישה לא אושרה</h2><p>אפשר לחזור לאפליקציה ולנסות שוב.</p>" : "";
                byte[] b = ("<!DOCTYPE html><html dir=rtl lang=he><meta charset=utf-8>"
                        + "<meta name=viewport content='width=device-width'>"
                        + "<body style='font-family:sans-serif;padding:24px'>" + body + "</body></html>").getBytes("UTF-8");
                OutputStream out = s.getOutputStream();
                out.write(("HTTP/1.1 " + (body.isEmpty() ? "404 Not Found" : "200 OK")
                        + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
                        + "\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                out.write(b);
                out.flush();
                if (!ours) continue;
                if (code != null) return code;
                throw new Msg("Google: " + err + (err.equals("access_denied")
                        ? ". אם החשבון לא ברשימת Test users בפרויקט, צריך להוסיף אותו." : ""));
            }
        }
    }

    private static String param(String path, String name) throws Exception {
        int q = path.indexOf('?');
        if (q < 0) return null;
        for (String kv : path.substring(q + 1).split("&")) {
            int e = kv.indexOf('=');
            if (e > 0 && kv.substring(0, e).equals(name)) return URLDecoder.decode(kv.substring(e + 1), "UTF-8");
        }
        return null;
    }

    // ---------------- shared album ----------------

    static String albumLink(SharedPreferences prefs) {
        return SecretStore.loadValue(prefs, PREF_ALBUM);
    }

    /**
     * The history files: one photo name per line, appended each time a photo goes on screen. Not in frame/.
     * The album's history decides which photos the next batch brings; the history of photos picked by hand
     * (a separate file, the names are different) only keeps the saver from starting over after every touch.
     */
    static final String ALBUM_LOG = "album_shown.txt", PICKED_LOG = "picked_shown.txt";

    /** In-memory copy of each history (it reaches thousands of names in a big album), loaded once. */
    private static final java.util.Map<String, java.util.Set<String>> logCache = new java.util.HashMap<>();

    /** The history that goes with the current source: the album when a link is set, else the picked photos. */
    static String logFor(SharedPreferences prefs) {
        return albumLink(prefs).isEmpty() ? PICKED_LOG : ALBUM_LOG;
    }

    /** The names of album photos already shown (since the last reset). The caller must not change it. */
    static synchronized java.util.Set<String> shown(Context c) {
        return shown(c, ALBUM_LOG);
    }

    private static synchronized java.util.Set<String> shown(Context c, String log) {
        java.util.Set<String> cache = logCache.get(log);
        if (cache != null) return cache;
        cache = new java.util.HashSet<>();
        logCache.put(log, cache);
        File f = new File(c.getFilesDir(), log);
        try {
            if (f.isFile()) {
                for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").split("\n")) {
                    if (!line.isEmpty()) cache.add(line);
                }
            } else if (log.equals(ALBUM_LOG)) {
                // History kept in the preferences by earlier versions: move it to the file.
                SharedPreferences prefs = c.getSharedPreferences("smarthome", Context.MODE_PRIVATE);
                JSONArray a = new JSONArray(prefs.getString(PREF_ALBUM_SHOWN, "[]"));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < a.length(); i++) {
                    if (cache.add(a.getString(i))) sb.append(a.getString(i)).append('\n');
                }
                if (sb.length() > 0) appendShown(f, sb.toString());
                prefs.edit().remove(PREF_ALBUM_SHOWN).apply();
            }
        } catch (Exception ignored) {
            // damaged: carry on with what was read
        }
        return cache;
    }

    private static void appendShown(File f, String text) throws java.io.IOException {
        try (FileOutputStream o = new FileOutputStream(f, true)) {
            o.write(text.getBytes("UTF-8"));
            o.getFD().sync(); // on disk now, so an update or power loss right after cannot lose it
        }
    }

    /** A copy of the album's history, safe to read on another thread. */
    static synchronized java.util.Set<String> shownCopy(Context c) {
        return shownCopy(c, ALBUM_LOG);
    }

    static synchronized java.util.Set<String> shownCopy(Context c, String log) {
        return new java.util.HashSet<>(shown(c, log));
    }

    /** A photo has been put on screen (or skipped for good): its name is written to the album's history at once. */
    static synchronized void markShown(Context c, String name) {
        markShown(c, ALBUM_LOG, name);
    }

    static synchronized void markShown(Context c, String log, String name) {
        if (shown(c, log).add(name)) {
            try {
                appendShown(new File(c.getFilesDir(), log), name + "\n");
            } catch (Exception ignored) {
                // still counted in memory for this run
            }
        }
    }

    /** Starts a new round: only {@code keep} counts as shown. */
    static synchronized void resetShown(Context c, String log, java.util.Set<String> keep) {
        logCache.put(log, new java.util.HashSet<>(keep));
        File f = new File(c.getFilesDir(), log);
        f.delete();
        if (keep.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (String n : keep) sb.append(n).append('\n');
        try {
            appendShown(f, sb.toString());
        } catch (Exception ignored) {
            // still counted in memory for this run
        }
    }

    /**
     * Saver, picked photos: once every photo has been shown a new round starts, and {@code current} (the photo
     * on screen) stays counted, so it comes last in the new round instead of again at once.
     */
    static synchronized void markPicked(Context c, String current) {
        markShown(c, PICKED_LOG, current);
        java.util.Set<String> seen = shown(c, PICKED_LOG);
        for (File f : photos(c)) if (!seen.contains(f.getName())) return;
        resetShown(c, PICKED_LOG, java.util.Collections.singleton(current));
    }

    /**
     * A photo the saver could not open (a damaged file): with an album it is deleted and counted as shown, or the
     * batch would never count as used up and no new batch would come. A picked photo is only counted as shown
     * (it cannot be downloaded again), so the round of picked photos still ends.
     */
    static synchronized void dropBroken(Context c, SharedPreferences prefs, File f) {
        if (albumLink(prefs).isEmpty()) {
            markShown(c, PICKED_LOG, f.getName());
            return;
        }
        f.delete();
        markShown(c, f.getName());
    }

    /** Download failures per photo name (this run): after {@link #MAX_FAILS} the photo is skipped for the round. */
    private static final java.util.Map<String, Integer> failures = new java.util.HashMap<>();
    static final int MAX_FAILS = 3;

    /** Counts a failure; true when the photo has failed often enough to be skipped. */
    private static synchronized boolean failedTooOften(String name) {
        Integer n = failures.get(name);
        n = n == null ? 1 : n + 1;
        failures.put(name, n);
        return n >= MAX_FAILS;
    }

    /** A photo that came down: its earlier failures no longer count. */
    private static synchronized void forgetFailures(String name) {
        failures.remove(name);
    }

    /**
     * A new round of the album: the history is cleared (as are the failure counts), but the photos of the new
     * batch the saver already showed while it was downloading stay counted. One step under the lock, so a photo
     * marked meanwhile is not lost.
     */
    static synchronized void startNewRound(Context c, java.util.Set<String> before, java.util.Set<String> batch) {
        resetShown(c, ALBUM_LOG, SharedAlbum.keptAfterReset(shown(c), before, batch));
        failures.clear();
    }

    /** True if the bytes are a whole picture that Android can open, so a cut-off download is never kept. */
    private static boolean opens(byte[] img) {
        if (!SharedAlbum.isComplete(img)) return false;
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(img, 0, img.length, o);
        return o.outWidth > 0 && o.outHeight > 0;
    }

    /**
     * Time for the next batch: an album is set, and either there are no photos here yet or the current batch is
     * (nearly) used up, see {@link SharedAlbum#syncDue}. After a failed try, not again before {@link #ALBUM_RETRY_MS}; after a
     * good one at once, or the same batch would go round again until the wait is over.
     */
    static boolean albumSyncDue(Context c, SharedPreferences prefs) {
        if (busy) return false;
        long tried = prefs.getLong(PREF_ALBUM_TRIED, 0);
        boolean failed = prefs.getLong(PREF_ALBUM_SYNCED, 0) < tried;
        if (failed && System.currentTimeMillis() - tried < ALBUM_RETRY_MS) return false;
        if (albumLink(prefs).isEmpty()) return false;
        if (!prefs.getBoolean(PREF_VIDEO_SWEEP, false)) return true; // once after the update, see syncAlbum
        if (!new File(c.getFilesDir(), DATES).isFile()) return true; // once after the update that added photo dates
        String[] names = dir(c).list((d, n) -> n.endsWith(".jpg"));
        List<String> onDisk = names == null ? new ArrayList<String>() : Arrays.asList(names);
        synchronized (PhotoFrame.class) {
            return SharedAlbum.syncDue(onDisk, shown(c));
        }
    }

    /**
     * Downloads the next batch of {@link #ALBUM_BATCH} random album photos that have not been shown yet (at
     * screen size) and then deletes the previous batch, so the screen saver always has photos. Photos already on
     * disk and not yet shown are kept, never downloaded twice. When the whole album has been shown, the history
     * starts over and photos are downloaded again (see {@link SharedAlbum#pickBatch}). Photos picked by hand
     * are replaced too. When the page cannot be read, or the album is empty, nothing is deleted.
     */
    static void syncAlbum(Context app, SharedPreferences prefs, int side, boolean force, boolean landscapeOnly) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                String link = albumLink(prefs);
                if (link.isEmpty()) throw new Msg("לא הוגדר קישור לאלבום.");
                prefs.edit().putLong(PREF_ALBUM_TRIED, System.currentTimeMillis()).apply();
                SharedAlbum.Album album = cachedAlbum(app, link, force);
                if (album == null) {
                    album = readAlbum(link);
                    saveAlbumCache(app, link, album);
                }
                final boolean partial = album.partial;

                java.util.Map<String, SharedAlbum.Item> byName = new java.util.LinkedHashMap<>();
                java.util.Set<String> inAlbum = new java.util.HashSet<>();
                for (SharedAlbum.Item it : album.items) {
                    inAlbum.add(it.id);
                    // "Landscape only": portrait and square photos never enter the draw, so they are never
                    // downloaded, and one already on disk is not wanted and goes with the old batch.
                    if (!landscapeOnly || SharedAlbum.landscape(it)) byName.put(SharedAlbum.fileName(it.id), it);
                }
                if (byName.isEmpty()) throw new Msg("באלבום אין תמונות לרוחב. אפשר לכבות את \"רק תמונות לרוחב\" בהגדרות. התמונות הקיימות נשארות.");
                java.util.Set<String> seenNow = shownCopy(app);
                File dir = dir(app);
                java.util.Set<String> onDisk = new java.util.HashSet<>();
                String[] have = dir.list((d, n) -> n.endsWith(".jpg"));
                if (have != null) onDisk.addAll(Arrays.asList(have));
                SharedAlbum.Batch batch = SharedAlbum.pickBatch(new ArrayList<>(byName.keySet()), seenNow, onDisk,
                        ALBUM_BATCH, new SecureRandom());

                if (!dir.isDirectory() && !dir.mkdirs()) throw new Msg("אין מקום לשמור את התמונות.");
                List<String> skipped = new ArrayList<>();
                // Second layer, independent of the page's JSON: ask Google whether the item has a video. A video's
                // thumbnail is a normal JPEG with a play button burned in, so the bytes cannot tell. Not sure
                // (network error): a photo already on disk stays, a new one waits for the next sync.
                List<String> chosen = new ArrayList<>();
                List<String> noAnswer = new ArrayList<>(); // new photos Google did not answer for: counted below
                boolean answered = false; // Google answered at least once: the network works
                boolean unsure = false; // a photo kept without an answer: the old-video cleanup is not finished
                for (String name : batch.chosen) {
                    boolean here = new File(dir, name).isFile();
                    try {
                        boolean video = isVideoUrl(byName.get(name).url);
                        answered = true;
                        if (video) {
                            new File(dir, name).delete();
                            skipped.add(name); // counted as shown below, or the round never ends
                            continue;
                        }
                    } catch (java.io.IOException e) {
                        if (!here) { // no answer: not sure
                            noAnswer.add(name);
                            continue;
                        }
                        unsure = true;
                    } catch (Exception e) {
                        // Google answered something unexpected (not a redirect or 404): trust the album page's own
                        // video marker, which already passed, so a changed answer never stops the photos coming.
                        answered = true;
                    }
                    chosen.add(name);
                }
                java.util.Set<String> wanted = new java.util.HashSet<>(chosen);
                List<SharedAlbum.Item> missing = new ArrayList<>();
                for (String name : chosen) if (!new File(dir, name).isFile()) missing.add(byName.get(name));
                int got = 0;
                for (int i = 0; i < missing.size(); i++) {
                    report("מוריד תמונות חדשות… " + (i + 1) + " מתוך " + missing.size(), false, false);
                    SharedAlbum.Item it = missing.get(i);
                    String name = SharedAlbum.fileName(it.id);
                    File part = new File(dir, name + ".part");
                    try {
                        byte[] img = get(it.url + "=w" + side + "-h" + side, null);
                        answered = true;
                        if (!SharedAlbum.isImage(img)) { // never keep anything but a picture (a video is not saved)
                            skipped.add(name); // counted as shown below, or the round never ends
                            continue;
                        }
                        if (!opens(img)) { // cut off on the way: try again next time, but not for ever
                            if (failedTooOften(name)) skipped.add(name);
                            continue;
                        }
                        try (FileOutputStream o = new FileOutputStream(part)) {
                            o.write(img);
                            o.getFD().sync(); // whole on disk before it gets its name, even if the power goes now
                        }
                        if (part.renameTo(new File(dir, name))) {
                            got++;
                            forgetFailures(name);
                        }
                    } catch (Exception e) {
                        part.delete(); // one photo failed: the next sync tries again, but not for ever
                        if (e instanceof Http) answered = true;
                        if (e instanceof Http && failedTooOften(name)) skipped.add(name);
                        else if (!(e instanceof Http)) noAnswer.add(name);
                    }
                }
                // A photo that keeps failing while Google answers for others is skipped for the round (counted as
                // shown), or a round whose last photos always fail would never end. When nothing answered (no
                // network) nothing is counted: those photos simply wait.
                if (answered) for (String name : noAnswer) if (failedTooOften(name)) skipped.add(name);
                boolean haveAny = false;
                for (String name : wanted) if (new File(dir, name).isFile()) haveAny = true;
                if (!haveAny) { // nothing usable in the new batch: keep the old photos (and their history)
                    for (String name : skipped) markShown(app, name);
                    throw new Msg("לא הצלחתי להוריד אף תמונה מהאלבום.");
                }
                int removed = 0;
                File[] fs = dir.listFiles();
                if (fs != null) for (File f : fs) {
                    if (!wanted.contains(f.getName()) && f.delete()) removed++;
                }
                java.util.Map<String, Long> taken = new java.util.HashMap<>();
                for (String name : wanted) taken.put(name, byName.get(name).takenAt);
                saveDates(app, taken);
                if (!unsure) prefs.edit().putBoolean(PREF_VIDEO_SWEEP, true).apply(); // old video thumbnails are gone now
                int now = count(app);
                if (now == 0) throw new Msg("לא הצלחתי להוריד אף תמונה מהאלבום.");
                // A new round: the history is cleared, but not the new photos the saver already showed meanwhile.
                if (batch.reset) startNewRound(app, seenNow, wanted);
                for (String name : skipped) markShown(app, name); // after a reset, so it is not wiped
                prefs.edit().putString(PREF_ALBUM_TITLE, album.title)
                        .putLong(PREF_ALBUM_SYNCED, System.currentTimeMillis()).apply();
                report("ירדו " + now + " תמונות אקראיות מתוך " + byName.size()
                        + (landscapeOnly ? " לרוחב (מתוך " + inAlbum.size() + " באלבום)." : " באלבום.")
                        + (partial && album.total > inAlbum.size()
                        ? " (Google החזירה רק " + inAlbum.size() + " מתוך " + album.total + ", השאר לא ייכנסו להגרלה.)" : "")
                        + (batch.reset ? " כל האלבום כבר הוצג, אז מתחיל סבב חדש." : "")
                        + (missing.size() > got ? " " + (missing.size() - got) + " לא ירדו." : ""), false, true);
            } catch (Exception e) {
                report(describe(e), true, true);
            } finally {
                busy = false;
            }
        }, "album-sync").start();
    }

    /**
     * True if the album item is a video. Asking for the item's video download ({@code =dv}) answers a redirect to
     * the video for a video and 404 for a photo, without downloading anything (HEAD). Any other answer throws:
     * the caller must not treat "unknown" as a photo or as a video.
     */
    static boolean isVideoUrl(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url + "=dv").openConnection();
        c.setRequestMethod("HEAD");
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(15_000);
        try {
            int code = c.getResponseCode();
            if (code == 404) return false;
            if (code == 200 || (code >= 300 && code < 400)) return true;
            throw new Http(code, "");
        } finally {
            c.disconnect();
        }
    }

    /** Set after the first sync that probed for videos: until then one sync is due, to drop old video thumbnails. */
    static final String PREF_VIDEO_SWEEP = "g_video_sweep_v1";

    /** The album's photo list is kept this long, so a new batch every few minutes does not re-read 18 pages. */
    static final long ALBUM_CACHE_MS = 60 * 60_000;

    private static File albumCacheFile(Context c) {
        return new File(c.getFilesDir(), "album_cache.json"); // not in frame/: that folder holds only the batch
    }

    /** The cached photo list of this album if it is fresh enough (and {@code force} is off), else null. */
    private static SharedAlbum.Album cachedAlbum(Context c, String link, boolean force) {
        if (force) return null;
        File f = albumCacheFile(c);
        if (!f.isFile() || System.currentTimeMillis() - f.lastModified() > ALBUM_CACHE_MS) return null;
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            if (!sha256(link).equals(o.optString("link"))) return null;
            SharedAlbum.Album a = new SharedAlbum.Album();
            a.title = o.optString("title", "");
            a.total = o.optInt("total", 0);
            a.partial = o.optBoolean("partial");
            JSONArray items = o.getJSONArray("items");
            for (int i = 0; i < items.length(); i++) {
                JSONArray it = items.getJSONArray(i);
                a.items.add(new SharedAlbum.Item(it.getString(0), it.getString(1), it.optInt(3, 0), it.optInt(4, 0),
                        it.optLong(2, 0)));
            }
            // A cache of an older version (no dates, or no sizes for "landscape only"): read the album again.
            if (items.length() > 0 && items.getJSONArray(0).length() < 5) return null;
            return a.items.isEmpty() ? null : a;
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveAlbumCache(Context c, String link, SharedAlbum.Album a) {
        try {
            JSONArray items = new JSONArray();
            for (SharedAlbum.Item it : a.items) items.put(new JSONArray().put(it.id).put(it.url).put(it.takenAt).put(it.width).put(it.height));
            JSONObject o = new JSONObject().put("link", sha256(link)).put("title", a.title).put("total", a.total)
                    .put("partial", a.partial).put("items", items);
            try (FileOutputStream out = new FileOutputStream(albumCacheFile(c))) {
                out.write(o.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) {
            // no cache: the next batch reads the album again
        }
    }

    static void clearAlbumCache(Context c) {
        albumCacheFile(c).delete();
    }

    private static String sha256(String s) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
        StringBuilder b = new StringBuilder();
        for (byte x : h) b.append(String.format(java.util.Locale.US, "%02x", x));
        return b.toString();
    }

    /** Reads the whole album: the page (first 300), then the rest page by page, as the web page does on scroll. */
    private static SharedAlbum.Album readAlbum(String link) throws Exception {
        report("קורא את האלבום…", false, false);
        String html;
        try {
            html = new String(page(link), "UTF-8");
        } catch (Http e) {
            if (e.code == 404) throw new Msg("האלבום לא נמצא. אולי שיתוף הקישור בוטל ב-Google Photos.");
            throw e;
        }
        SharedAlbum.Album album = SharedAlbum.parse(html);
        if (album == null) {
            throw new Msg("לא הצלחתי לקרוא את האלבום (ייתכן ש-Google שינתה את הדף). התמונות הקיימות נשארות.");
        }
        if (album.items.isEmpty()) throw new Msg("האלבום ריק. התמונות הקיימות נשארות.");
        String next = album.nextPage;
        for (int pg = 0; !next.isEmpty() && pg < MAX_PAGES; pg++) {
            report("קורא את האלבום… " + album.items.size() + (album.total > 0 ? " מתוך " + album.total : ""), false, false);
            SharedAlbum.Album more = null;
            try {
                more = SharedAlbum.parsePage(new String(rpc(SharedAlbum.RPC_URL + enc("/share/" + album.id),
                        SharedAlbum.pageRequest(album.id, next, album.key)), "UTF-8"));
            } catch (Exception ignored) {
                // keep what we have
            }
            if (more == null || more.items.isEmpty()) {
                album.partial = true;
                break;
            }
            album.items.addAll(more.items);
            next = more.nextPage;
        }
        return album;
    }

    /** POSTs a form the way the album page does (no sign-in: the album id and key are in the form). */
    private static byte[] rpc(String url, String form) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8");
        c.getOutputStream().write(form.getBytes("UTF-8"));
        return read(c);
    }

    /** The album page, as a desktop browser gets it (that version holds the album data). */
    private static byte[] page(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36");
        c.setRequestProperty("Accept-Language", "he,en;q=0.8");
        return read(c);
    }

    // ---------------- picking + download ----------------

    /**
     * Creates a Picker session, opens it in the browser, waits until the user taps "Done", downloads the
     * photos (at most {@link #MAX_PHOTOS}) and replaces the current set. Sizes are in pixels.
     */
    static void pick(Context app, SharedPreferences prefs, int width, int height, Runnable bringToFront) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            String session = null;
            String token = null;
            try {
                if (!photosGranted(prefs)) throw new Msg("לא אושרה גישה ל-Google Photos. התחברו מחדש בהגדרות Google ואשרו גם את Photos.");
                token = accessToken(prefs);
                JSONObject s = new JSONObject(api("POST", "/sessions", token, "{}"));
                session = s.getString("id");
                String uri = s.getString("pickerUri");
                report("נפתח Google Photos. בוחרים תמונות ולוחצים \"סיום\" (Done).", false, false);
                app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri + "/autoclose"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));

                long deadline = 0;
                while (true) {
                    JSONObject st = new JSONObject(api("GET", "/sessions/" + enc(session), token, null));
                    if (st.optBoolean("mediaItemsSet")) break;
                    JSONObject pc = st.optJSONObject("pollingConfig");
                    double interval = Math.max(seconds(pc == null ? null : pc.optString("pollInterval"), 5), 2);
                    if (deadline == 0) {
                        deadline = System.currentTimeMillis()
                                + (long) (seconds(pc == null ? null : pc.optString("timeoutIn"), 600) * 1000);
                    }
                    if (System.currentTimeMillis() > deadline) throw new Msg("עבר הזמן לבחירת התמונות. נסו שוב.");
                    Thread.sleep((long) (interval * 1000));
                }
                bringToFront.run();

                List<String> urls = new ArrayList<>();
                List<Long> times = new ArrayList<>();
                String pageToken = null;
                do {
                    String q = "/mediaItems?pageSize=100&sessionId=" + enc(session)
                            + (pageToken == null ? "" : "&pageToken=" + enc(pageToken));
                    JSONObject page = new JSONObject(api("GET", q, token, null));
                    JSONArray items = page.optJSONArray("mediaItems");
                    if (items != null) for (int i = 0; i < items.length(); i++) {
                        JSONObject it = items.getJSONObject(i);
                        JSONObject mf = it.optJSONObject("mediaFile");
                        if (!"PHOTO".equals(it.optString("type")) || mf == null || mf.optString("baseUrl").isEmpty()) continue;
                        urls.add(mf.getString("baseUrl"));
                        times.add(parseTime(it.optString("createTime", "")));
                    }
                    pageToken = page.optString("nextPageToken", "");
                    if (pageToken.isEmpty()) pageToken = null;
                } while (pageToken != null && urls.size() < MAX_PHOTOS);
                if (urls.isEmpty()) throw new Msg("לא נבחרו תמונות (סרטונים לא נכללים).");
                if (urls.size() > MAX_PHOTOS) {
                    urls = urls.subList(0, MAX_PHOTOS);
                    times = times.subList(0, MAX_PHOTOS);
                }
                java.util.Map<String, Long> taken = new java.util.HashMap<>();

                File tmp = new File(app.getFilesDir(), DIR + ".new");
                deleteDir(tmp);
                if (!tmp.mkdirs()) throw new Msg("אין מקום לשמור את התמונות.");
                int ok = 0;
                for (int i = 0; i < urls.size(); i++) {
                    report("מוריד תמונות… " + (i + 1) + " מתוך " + urls.size(), false, false);
                    try {
                        byte[] img = get(urls.get(i) + "=w" + width + "-h" + height, token);
                        try (FileOutputStream o = new FileOutputStream(new File(tmp, String.format(java.util.Locale.US, "%04d.jpg", i)))) {
                            o.write(img);
                        }
                        taken.put(String.format(java.util.Locale.US, "%04d.jpg", i), times.get(i));
                        ok++;
                    } catch (Exception e) {
                        if (e instanceof Http && ((Http) e).code == 401) token = accessToken(prefs);
                        // one photo failed: skip it
                    }
                }
                if (ok == 0) {
                    deleteDir(tmp);
                    throw new Msg("לא הצלחתי להוריד אף תמונה.");
                }
                deleteDir(dir(app));
                if (!tmp.renameTo(dir(app))) throw new Msg("לא הצלחתי לשמור את התמונות.");
                resetShown(app, PICKED_LOG, new java.util.HashSet<String>()); // new photos (same file names)
                synchronized (PhotoFrame.class) {
                    dates(app).clear(); // same file names, other photos
                }
                saveDates(app, taken);
                report("נשמרו " + ok + " תמונות לשומר המסך.", false, true);
            } catch (Exception e) {
                bringToFront.run();
                report(describe(e), true, true);
            } finally {
                if (session != null && token != null) {
                    try {
                        api("DELETE", "/sessions/" + enc(session), token, null);
                    } catch (Exception ignored) {
                    }
                }
                busy = false;
            }
        }, "google-pick").start();
    }

    /** "2024-05-01T10:20:30Z" (RFC 3339, fraction ignored) to ms; 0 when it cannot be read. */
    static long parseTime(String s) {
        if (s == null || s.length() < 19) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(s.substring(0, 19)).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static double seconds(String v, double fallback) {
        if (v == null || v.isEmpty()) return fallback;
        try {
            return Double.parseDouble(v.replace("s", ""));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static String accessToken(SharedPreferences prefs) throws Exception {
        String id = prefs.getString(PREF_CLIENT_ID, ""), secret = SecretStore.loadValue(prefs, PREF_SECRET);
        String rt = SecretStore.loadValue(prefs, PREF_REFRESH);
        if (rt.isEmpty()) throw new Msg("צריך קודם להתחבר לחשבון Google.");
        try {
            JSONObject t = new JSONObject(post(TOKEN_URL, "client_id=" + enc(id) + "&client_secret=" + enc(secret)
                    + "&refresh_token=" + enc(rt) + "&grant_type=refresh_token"));
            String granted = t.optString("scope", "");
            if (!granted.isEmpty() && !granted.equals(scopes(prefs))) prefs.edit().putString(PREF_SCOPES, granted).apply();
            return t.getString("access_token");
        } catch (Http e) {
            if (e.body.contains("invalid_grant")) {
                SecretStore.saveValue(prefs, PREF_REFRESH, "");
                throw new Msg("החיבור ל-Google פג (באפליקציה במצב Testing זה קורה אחרי 7 ימים). צריך להתחבר שוב בהגדרות Google.");
            }
            throw e;
        }
    }

    // ---------------- HTTP ----------------

    static final class Msg extends Exception {
        Msg(String m) {
            super(m);
        }
    }

    static final class Http extends Exception {
        final int code;
        final String body;

        Http(int code, String body) {
            super("HTTP " + code + ": " + body);
            this.code = code;
            this.body = body;
        }
    }

    private static String api(String method, String path, String token, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(PICKER + path).openConnection();
        c.setRequestMethod(method);
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write(json.getBytes("UTF-8"));
        }
        return new String(read(c), "UTF-8");
    }

    private static String post(String url, String form) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        c.getOutputStream().write(form.getBytes("UTF-8"));
        return new String(read(c), "UTF-8");
    }

    private static byte[] get(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        return read(c);
    }

    private static byte[] read(HttpURLConnection c) throws Exception {
        c.setConnectTimeout(20_000);
        c.setReadTimeout(60_000);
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
            if (code >= 400) throw new Http(code, new String(bo.toByteArray(), "UTF-8"));
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    static String describe(Exception e) {
        if (e instanceof Msg) return e.getMessage();
        if (e instanceof Http) {
            Http h = (Http) e;
            if (h.body.contains("invalid_client")) return "Google לא מכיר את ה-Client ID או שה-Client Secret שגוי.";
            if (h.code == 403 && h.body.contains("SERVICE_DISABLED"))
                return "צריך להפעיל את Photos Picker API בפרויקט ב-Google Cloud.";
            String b = h.body.length() > 200 ? h.body.substring(0, 200) : h.body;
            return "שגיאה מ-Google (" + h.code + "): " + b;
        }
        if (e instanceof java.net.SocketTimeoutException && e.getMessage() != null && e.getMessage().contains("Accept"))
            return "ההתחברות לא הושלמה בזמן. נסו שוב.";
        return MainActivity.describe(e);
    }
}
