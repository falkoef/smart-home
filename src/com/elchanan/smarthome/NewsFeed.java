package com.elchanan.smarthome;

import java.io.ByteArrayInputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** News headlines from an RSS feed for the screen saver on Shabbat and yom tov. Pure Java, no Android. */
final class NewsFeed {
    private NewsFeed() {}

    /** ynet "מבזקים" (flashes). Found through a third-party listing, not an official address: verify from the tablet. */
    static final String YNET_URL = "https://www.ynet.co.il/Integration/StoryRss1854.xml";
    static final String SRC_YNET = "ynet", SRC_CUSTOM = "custom";

    static final int MAX_ITEMS = 20, MAX_TITLE = 260;
    static final long MAX_BYTES = 512 * 1024;

    static final class Item {
        final String title;
        final long timeMs;
        /** False when the feed gave no date: timeMs is then the time it was read, and no time is shown for it. */
        final boolean dated;

        Item(String title, long timeMs) {
            this(title, timeMs, true);
        }

        Item(String title, long timeMs, boolean dated) {
            this.title = title;
            this.timeMs = timeMs;
            this.dated = dated;
        }
    }

    /** The feed address for the settings: the ynet flashes, or the custom one; null when it is not usable (https only). */
    static String url(String source, String custom) {
        if (SRC_CUSTOM.equals(source)) {
            String u = custom == null ? "" : custom.trim();
            return isHttps(u) ? u : null;
        }
        return YNET_URL;
    }

    static boolean isHttps(String u) {
        if (u == null || u.length() > 500 || !u.toLowerCase(Locale.ROOT).startsWith("https://") || u.length() < 12) return false;
        for (int i = 0; i < u.length(); i++) if (u.charAt(i) <= ' ') return false;
        return true;
    }

    /**
     * The items of an RSS 2.0 feed, as they come. Items without a title are dropped; an item without a date gets
     * {@code nowMs}. Throws when the document is not XML (a DOCTYPE or an external entity is refused).
     */
    static List<Item> parse(byte[] xml, long nowMs) throws Exception {
        // Refused up front, whatever the parser on the device supports: no DTD, no entity declarations.
        String head = new String(xml, 0, Math.min(xml.length, 4096), "ISO-8859-1").toUpperCase(Locale.ROOT);
        if (head.contains("<!DOCTYPE") || head.contains("<!ENTITY")) throw new Exception("DOCTYPE");
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        // Android's parser throws UnsupportedOperationException ("This parser does not support specification
        // "Unknown" version "0.0"") from setXIncludeAware; it has no XInclude anyway.
        try {
            f.setXIncludeAware(false);
        } catch (UnsupportedOperationException ignored) {
            // not supported, and not needed
        }
        try {
            f.setExpandEntityReferences(false);
        } catch (UnsupportedOperationException ignored) {
            // harmless if a parser refuses it
        }
        // No DTD at all: nothing from the network or the disk can be pulled in by a feed.
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
            // The parser on Android does not know it; it has no DTD loading either way.
        }
        DocumentBuilder b = f.newDocumentBuilder();
        b.setErrorHandler(null);   // no output to stderr for a bad feed: the caller gets the exception
        org.w3c.dom.Document d = b.parse(new ByteArrayInputStream(xml));
        NodeList items = d.getElementsByTagName("item");
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < items.getLength() && i < 200; i++) {
            Element e = (Element) items.item(i);
            String title = clean(text(e, "title"));
            if (title.isEmpty()) continue;
            long t = date(text(e, "pubDate"), -1);
            out.add(new Item(title, t < 0 ? nowMs : t, t >= 0));
        }
        return out;
    }

    private static String text(Element e, String tag) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? "" : n.item(0).getTextContent();
    }

    /** Plain one-line text: tags and entities that survive the XML parse removed, spaces collapsed, cut to {@link #MAX_TITLE}. */
    static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?s)<[^>]*>", " ")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&amp;", "&");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            // Control characters and direction overrides from the network never reach the screen.
            if (c < ' ' || c == 0x7f || (c >= 0x200e && c <= 0x200f) || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069)) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String t = sb.toString().replaceAll("\\s+", " ").trim();
        if (t.length() > MAX_TITLE) t = t.substring(0, MAX_TITLE - 1).trim() + "…";
        return t;
    }

    private static final String[] DATE_FORMATS = {
            "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "dd MMM yyyy HH:mm:ss Z",
            "EEE, d MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'"};

    /** RFC 822 (RSS) or ISO 8601 date to epoch ms; {@code fallback} when it is missing or not understood. */
    static long date(String s, long fallback) {
        if (s == null || s.trim().isEmpty()) return fallback;
        for (String fmt : DATE_FORMATS) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(fmt, Locale.US);
                f.setLenient(false);
                if (fmt.endsWith("'Z'")) f.setTimeZone(TimeZone.getTimeZone("UTC"));
                return f.parse(s.trim()).getTime();
            } catch (Exception ignored) {
                // next format
            }
        }
        return fallback;
    }

    /**
     * What to show: newest first, no duplicates (same text), nothing older than {@code maxAgeMs}, a date in the
     * future (a wrong clock) counts as now, at most {@link #MAX_ITEMS}.
     */
    static List<Item> fresh(List<Item> in, long nowMs, long maxAgeMs) {
        List<Item> sorted = new ArrayList<>();
        for (Item i : in) sorted.add(new Item(i.title, Math.min(i.timeMs, nowMs), i.dated));
        Collections.sort(sorted, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Long.compare(b.timeMs, a.timeMs); }
        });
        Set<String> seen = new HashSet<>();
        List<Item> out = new ArrayList<>();
        for (Item i : sorted) {
            if (nowMs - i.timeMs > maxAgeMs) continue;
            if (!seen.add(i.title)) continue;
            out.add(i);
            if (out.size() >= MAX_ITEMS) break;
        }
        return out;
    }

    /**
     * Whether to fetch now: {@code lastAttempt} is the time of the last try (0 = never), {@code failures} how many
     * tries in a row failed. After a failure it retries after 1, 2, 4 minutes ... but never later than the normal
     * interval and never later than 10 minutes.
     */
    static boolean shouldFetch(long nowMs, long lastAttempt, int failures, int pollMin) {
        if (lastAttempt <= 0 || nowMs < lastAttempt) return true;
        long min = failures <= 0 ? pollMin : Math.min(Math.min(pollMin, 10), 1L << Math.min(failures - 1, 10));
        return nowMs - lastAttempt >= min * 60_000L;
    }

    /** The item at {@code index} (wrapping round), or null when there is none. */
    static Item item(List<Item> items, int index) {
        if (items == null || items.isEmpty()) return null;
        return items.get(Math.floorMod(index, items.size()));
    }

    /** The headline to show at {@code index} (wrapping round), or null when there is none. */
    static String pick(List<Item> items, int index) {
        if (items == null || items.isEmpty()) return null;
        return items.get(Math.floorMod(index, items.size())).title;
    }
}
