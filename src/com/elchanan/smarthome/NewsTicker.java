package com.elchanan.smarthome;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The headlines for the screen saver. App-level state (not in the saver view, which is thrown away each time it
 * closes), so a saver that opens again shows what is already there. Fetches only from candle lighting to nightfall
 * on Shabbat and yom tov, and only while the saver asks for headlines.
 */
final class NewsTicker {
    private NewsTicker() {}

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static volatile List<NewsFeed.Item> items = Collections.emptyList();
    private static long lastAttempt;
    private static int failures;
    private static boolean fetching;

    /** True while news may be on screen: switched on, and inside the window of a Shabbat / yom tov. */
    static boolean active(UiStore s, long now) {
        return s.newsOn && Shabbat.restWindow(now) != null;
    }

    /**
     * The headlines to show now (newest first), empty outside the window or when nothing fresh came yet. Called by
     * the saver every second: starts a background fetch when it is time.
     */
    static List<NewsFeed.Item> headlines(UiStore s, long now) {
        if (!active(s, now)) {
            synchronized (NewsTicker.class) {
                items = Collections.emptyList();
                lastAttempt = 0;
                failures = 0;
            }
            return items;
        }
        String url = NewsFeed.url(s.newsSource, s.newsUrl);
        boolean go;
        synchronized (NewsTicker.class) {
            go = url != null && !fetching && NewsFeed.shouldFetch(now, lastAttempt, failures, s.newsPollMin);
            if (go) {
                fetching = true;
                lastAttempt = now;
            }
        }
        if (go) {
            io.execute(() -> {
                try {
                    List<NewsFeed.Item> got = NewsFeed.parse(download(url), System.currentTimeMillis());
                    synchronized (NewsTicker.class) {
                        items = got;
                        failures = 0;
                    }
                } catch (Exception e) {
                    synchronized (NewsTicker.class) {
                        failures++;
                    }
                } finally {
                    synchronized (NewsTicker.class) {
                        fetching = false;
                    }
                }
            });
        }
        return NewsFeed.fresh(items, now, s.newsMaxAgeMin * 60_000L);
    }

    /** For the settings button: fetches now, in the caller's (background) thread, and describes the result. */
    static String test(UiStore s) {
        String url = NewsFeed.url(s.newsSource, s.newsUrl);
        if (url == null) return "הכתובת חייבת להתחיל ב-https://";
        try {
            long now = System.currentTimeMillis();
            List<NewsFeed.Item> all = NewsFeed.parse(download(url), now);
            List<NewsFeed.Item> fresh = NewsFeed.fresh(all, now, s.newsMaxAgeMin * 60_000L);
            if (all.isEmpty()) return "ההזנה נקראה אבל אין בה כותרות.";
            String last = all.get(0).title;
            for (NewsFeed.Item i : all) if (i.timeMs > all.get(0).timeMs) last = i.title;
            return "נמצאו " + all.size() + " כותרות, " + fresh.size() + " מהן טריות מספיק להצגה. אחרונה: " + last;
        } catch (Exception e) {
            return "הקריאה נכשלה: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setInstanceFollowRedirects(true);   // the platform never follows https to http
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > NewsFeed.MAX_BYTES) throw new Exception("הקובץ גדול מדי");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
