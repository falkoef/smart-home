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
 * Only the first page is read (Google puts a few hundred items on it). The photos are downloaded in small
 * random batches, see {@link #pickBatch}. Pure Java with org.json, so it is tested on the JVM (test/run.sh).
 */
final class SharedAlbum {
    private SharedAlbum() {}

    static final class Item {
        final String id, url;
        final int width, height;

        Item(String id, String url, int width, int height) {
            this.id = id;
            this.url = url;
            this.width = width;
            this.height = height;
        }
    }

    static final class Album {
        String title = "";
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
            if (!(v instanceof JSONArray)) return null;
            JSONArray root = (JSONArray) v;
            JSONArray items = root.optJSONArray(1);
            Album a = new Album();
            a.nextPage = root.optString(2, "");
            if ("null".equals(a.nextPage)) a.nextPage = "";
            JSONArray info = root.optJSONArray(3);
            if (info != null) {
                String t = info.optString(1, "");
                a.title = "null".equals(t) ? "" : t;
            }
            if (items == null) return a; // an empty album
            for (int i = 0; i < items.length(); i++) {
                JSONArray it = items.optJSONArray(i);
                if (it == null) continue;
                String id = it.optString(0, "");
                JSONArray media = it.optJSONArray(1);
                if (id.isEmpty() || media == null) continue;
                String url = media.optString(0, "");
                if (!url.startsWith("https://lh3.googleusercontent.com/")) continue;
                a.items.add(new Item(id, url, media.optInt(1), media.optInt(2)));
            }
            return a;
        } catch (Exception e) { // JSONException is checked on Android, unchecked in desktop org.json
            return null;
        }
    }

    static final class Batch {
        final List<String> chosen = new ArrayList<>();
        /** The history of shown photos must be cleared: this batch repeats photos that were already shown. */
        boolean reset;
    }

    /**
     * The next batch: up to {@code n} random names that are not in {@code shown}. When fewer than that are
     * left, the album has (almost) all been shown: those few are taken, the rest is filled at random from the
     * other photos, and the history starts over ({@link Batch#reset}).
     */
    static Batch pickBatch(List<String> all, java.util.Set<String> shown, int n, java.util.Random rnd) {
        List<String> unique = new ArrayList<>(new java.util.LinkedHashSet<>(all));
        List<String> fresh = new ArrayList<>(), seen = new ArrayList<>();
        for (String name : unique) (shown.contains(name) ? seen : fresh).add(name);
        java.util.Collections.shuffle(fresh, rnd);
        java.util.Collections.shuffle(seen, rnd);
        Batch b = new Batch();
        for (String name : fresh) {
            if (b.chosen.size() >= n) break;
            b.chosen.add(name);
        }
        for (String name : seen) {
            if (b.chosen.size() >= n) break;
            b.chosen.add(name);
            b.reset = true;
        }
        return b;
    }

    /** A file name for an item: its id, limited to safe characters. */
    static String fileName(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_") + ".jpg";
    }
}
