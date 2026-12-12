package com.elchanan.smarthome;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONTokener;

/**
 * Reads a Google Photos shared album from its public page (the "create link" link of an album).
 *
 * This is not an official API: since April 2025 Google lets apps read only photos they uploaded themselves,
 * so an album the user keeps adding to can be followed only through its share link. The page embeds the
 * album as JSON in {@code AF_initDataCallback({key: 'ds:1', ... data: [...]})}:
 * {@code [null, items, nextPageToken, [albumId, title, ...], ...]}, and each item is
 * {@code [id, [url, width, height, ...], takenAtMillis, ...]}. If Google changes the page this returns no
 * items, and the caller keeps the photos it already has.
 *
 * The page holds the first 300 items; the rest come page by page from {@link #RPC_URL}, as when the page is
 * scrolled. The photos are downloaded in small
 * random batches, see {@link #pickBatch}. Pure Java with org.json, so it is tested on the JVM (test/run.sh).
 */
final class SharedAlbum {
    private SharedAlbum() {}

    /**
     * For the "landscape only" setting: wider than tall. Square and portrait photos are out; a photo whose size
     * Google did not give is kept, so a change in the page never empties the screen saver. Google gives the size
     * as the photo is shown (a phone photo taken upright is reported as portrait; checked on a real album).
     */
    static boolean landscape(Item it) {
        return it.width <= 0 || it.height <= 0 || it.width > it.height;
    }

    static final class Item {
        final String id, url;
        final int width, height;
        /** When the photo was taken (ms since 1970); 0 when unknown. */
        final long takenAt;

        Item(String id, String url, int width, int height) {
            this(id, url, width, height, 0);
        }

        Item(String id, String url, int width, int height, long takenAt) {
            this.id = id;
            this.url = url;
            this.width = width;
            this.height = height;
            this.takenAt = takenAt;
        }
    }

    static final class Album {
        String title = "", id = "", key = "";
        /** How many items the album says it has (0 when unknown). */
        int total;
        /** Asking for a later page failed: only part of the album was read. */
        boolean partial;
        final List<Item> items = new ArrayList<>();
        /** Not empty when the album has more items than the page holds. */
        String nextPage = "";
    }

    private static final Pattern LINK = Pattern.compile(
            "https://(?:photos\\.app\\.goo\\.gl/[A-Za-z0-9_-]+|photos\\.google\\.com/(?:u/\\d+/)?share/[A-Za-z0-9_-]+(?:\\?key=[A-Za-z0-9_-]+)?)");

    /**
     * The share link inside whatever was pasted (the share sheet often adds text around it), or null.
     * Accepts https://photos.app.goo.gl/... and https://photos.google.com/share/...?key=...
     */
    static String extractLink(String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text.trim());
        return m.find() ? m.group() : null;
    }

    /** Parses the album page. Returns null if the page does not hold album data in the expected form. */
    static Album parse(String html) {
        if (html == null) return null;
        int k = html.indexOf("key: 'ds:1'");
        if (k < 0) return null;
        int d = html.indexOf("data:", k);
        if (d < 0) return null;
        try {
            Object v = new JSONTokener(html.substring(d + 5)).nextValue();
            return v instanceof JSONArray ? parseData((JSONArray) v) : null;
        } catch (Exception e) { // JSONException is checked on Android, unchecked in desktop org.json
            return null;
        }
    }

    /**
     * The album data, the same shape on the page and in the "next page" answer:
     * {@code [null, items, nextPageToken, info, ...]}. Only the first page carries the info
     * ({@code [albumId, title, ..., 19: key, ..., 21: number of items]}).
     */
    private static Album parseData(JSONArray root) throws Exception {
        Album a = new Album();
        a.nextPage = root.optString(2, "");
        if ("null".equals(a.nextPage)) a.nextPage = "";
        JSONArray info = root.optJSONArray(3);
        if (info != null) {
            a.id = clean(info.optString(0, ""));
            a.title = clean(info.optString(1, ""));
            a.key = clean(info.optString(19, ""));
            a.total = info.optInt(21, 0);
        }
        JSONArray items = root.optJSONArray(1);
        if (items == null) return a; // an empty album
        for (int i = 0; i < items.length(); i++) {
            JSONArray it = items.optJSONArray(i);
            if (it == null) continue;
            String id = it.optString(0, "");
            JSONArray media = it.optJSONArray(1);
            if (id.isEmpty() || media == null) continue;
            String url = media.optString(0, "");
            if (!url.startsWith("https://lh3.googleusercontent.com/")) continue;
            if (isVideo(it)) continue; // photos only: a video would only give its still frame
            a.items.add(new Item(id, url, media.optInt(1), media.optInt(2), it.optLong(2, 0)));
        }
        return a;
    }

    /** Google marks a video item with the extra key "76647426" (its duration and streams) in the item's data. */
    private static boolean isVideo(JSONArray item) {
        return item.toString().contains("\"76647426\"");
    }

    /** True if the bytes start like a JPEG, PNG, GIF or WebP picture (not a video or an error page). */
    static boolean isImage(byte[] b) {
        if (b == null || b.length < 12) return false;
        boolean jpeg = (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8;
        boolean png = (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        boolean gif = b[0] == 'G' && b[1] == 'I' && b[2] == 'F';
        boolean webp = b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
        return jpeg || png || gif || webp;
    }

    private static String clean(String s) {
        return "null".equals(s) ? "" : s;
    }

    /** Where the album page asks Google for the next page (what the web page does when you scroll). */
    static final String RPC_URL = "https://photos.google.com/_/PhotosUi/data/batchexecute?rpcids=snAcKc&rt=c&source-path=";

    /** The form body of a "next page" request ({@code f.req=...}). */
    static String pageRequest(String albumId, String pageToken, String key) throws Exception {
        JSONArray inner = new JSONArray().put(albumId).put(pageToken).put(org.json.JSONObject.NULL).put(key);
        JSONArray call = new JSONArray().put("snAcKc").put(inner.toString()).put(org.json.JSONObject.NULL).put("generic");
        JSONArray req = new JSONArray().put(new JSONArray().put(call));
        return "f.req=" + java.net.URLEncoder.encode(req.toString(), "UTF-8");
    }

    /**
     * Parses the answer to {@link #pageRequest}: lines of JSON after a ")]}'" guard, one of them
     * {@code [["wrb.fr","snAcKc","<album data as a JSON string>",...]]}. Null if it is not there.
     */
    static Album parsePage(String body) {
        if (body == null) return null;
        for (String line : body.split("\n")) {
            if (!line.contains("\"wrb.fr\"")) continue;
            try {
                JSONArray outer = new JSONArray(line.trim());
                for (int i = 0; i < outer.length(); i++) {
                    JSONArray e = outer.optJSONArray(i);
                    if (e == null || !"wrb.fr".equals(e.optString(0)) || !"snAcKc".equals(e.optString(1))) continue;
                    String data = e.optString(2, "");
                    if (data.isEmpty() || "null".equals(data)) return null;
                    return parseData(new JSONArray(data));
                }
            } catch (Exception ignored) {
                // not this line
            }
        }
        return null;
    }

    static final class Batch {
        final List<String> chosen = new ArrayList<>();
        /** The history of shown photos must be cleared: every photo of the album was already shown: a new round starts. */
        boolean reset;
    }

    /**
     * The next batch: up to {@code n} random names that are not in {@code shown}, those already on disk
     * ({@code onDisk}) first, so nothing that was downloaded is downloaded again. When fewer than {@code n}
     * are left, the batch is just those: it is never topped up with shown photos (they would be downloaded a
     * second time). Only when every photo has been shown does a new round start ({@link Batch#reset}): then
     * the batch is random from the whole album.
     */
    static Batch pickBatch(List<String> all, java.util.Set<String> shown, java.util.Set<String> onDisk, int n,
                           java.util.Random rnd) {
        List<String> unique = new ArrayList<>(new java.util.LinkedHashSet<>(all));
        List<String> have = new ArrayList<>(), fresh = new ArrayList<>();
        for (String name : unique) if (!shown.contains(name)) (onDisk.contains(name) ? have : fresh).add(name);
        Batch b = new Batch();
        if (have.isEmpty() && fresh.isEmpty()) {
            b.reset = !unique.isEmpty();
            // The photos on disk are the batch that just ended: they come last, so a new round does not open
            // with them (only a small album needs them to fill the batch).
            List<String> other = new ArrayList<>(), last = new ArrayList<>();
            for (String name : unique) (onDisk.contains(name) ? last : other).add(name);
            java.util.Collections.shuffle(other, rnd);
            java.util.Collections.shuffle(last, rnd);
            other.addAll(last);
            for (String name : other) {
                if (b.chosen.size() >= n) break;
                b.chosen.add(name);
            }
            return b;
        }
        java.util.Collections.shuffle(have, rnd);
        java.util.Collections.shuffle(fresh, rnd);
        for (String name : have) if (b.chosen.size() < n) b.chosen.add(name);
        for (String name : fresh) if (b.chosen.size() < n) b.chosen.add(name);
        return b;
    }

    /** The next batch is fetched while this many photos (or fewer) are still waiting, so the saver never runs dry. */
    static final int PREFETCH_LEFT = 4;

    /**
     * Time for the next batch (given the photos on disk and the history): no photos, every photo shown, or only
     * {@link #PREFETCH_LEFT} waiting while some already shown can be replaced. The download then runs while the
     * last ones are on screen, instead of the shown ones coming round again until it ends. When nothing on disk
     * is shown yet there is nothing to replace, so a nearly used-up album does not sync over and over.
     */
    static boolean syncDue(java.util.Collection<String> onDisk, java.util.Set<String> shown) {
        if (onDisk.isEmpty()) return true;
        int waiting = 0;
        for (String n : onDisk) if (!shown.contains(n)) waiting++;
        return waiting == 0 || (waiting <= PREFETCH_LEFT && waiting < onDisk.size());
    }

    /**
     * After a new round starts ({@link Batch#reset}) the history is cleared, but the photos of the new batch that
     * the saver already showed while it was downloading ({@code now} minus {@code before}) stay in it.
     */
    static java.util.Set<String> keptAfterReset(java.util.Set<String> now, java.util.Set<String> before,
                                                java.util.Set<String> batch) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (String n : now) if (!before.contains(n) && batch.contains(n)) keep.add(n);
        return keep;
    }

    /**
     * True if the downloaded picture is whole: a JPEG ends with its end marker, a PNG with IEND, a GIF with ';',
     * and a WebP is as long as its header says. A download cut off on the way would otherwise stay on disk as a
     * photo the saver can never show.
     */
    static boolean isComplete(byte[] b) {
        if (b == null || b.length < 12) return false;
        int len = b.length;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8) {
            for (int i = len - 2; i >= Math.max(2, len - 512); i--) {
                if ((b[i] & 0xFF) == 0xFF && (b[i + 1] & 0xFF) == 0xD9) return true;
            }
            return false;
        }
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P') {
            for (int i = len - 4; i >= Math.max(8, len - 64); i--) {
                if (b[i] == 'I' && b[i + 1] == 'E' && b[i + 2] == 'N' && b[i + 3] == 'D') return true;
            }
            return false;
        }
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return b[len - 1] == 0x3B;
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F') {
            long size = (b[4] & 0xFFL) | (b[5] & 0xFFL) << 8 | (b[6] & 0xFFL) << 16 | (b[7] & 0xFFL) << 24;
            return size + 8 <= len;
        }
        return false;
    }

    /**
     * The order in which the screen saver shows the photos it has: those not shown yet first, then those
     * already shown, each part shuffled. So a screen saver that starts again (after every touch) goes on with
     * new photos instead of starting the whole batch over. {@code last}, the photo now on screen, never comes
     * first, so it is not shown twice in a row.
     */
    static List<String> playOrder(List<String> names, java.util.Set<String> shown, String last, java.util.Random rnd) {
        List<String> fresh = new ArrayList<>(), seen = new ArrayList<>();
        for (String name : names) (shown.contains(name) ? seen : fresh).add(name);
        java.util.Collections.shuffle(fresh, rnd);
        java.util.Collections.shuffle(seen, rnd);
        List<String> out = new ArrayList<>(fresh);
        out.addAll(seen);
        if (out.size() > 1 && out.get(0).equals(last)) java.util.Collections.swap(out, 0, 1);
        return out;
    }

    /** A file name for an item: its id, limited to safe characters. */
    static String fileName(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_") + ".jpg";
    }
}
