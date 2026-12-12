package com.elchanan.smarthome;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The app's own log: a text file in the app's private folder that the user can save or share from Settings → יומן
 * (to send it when something went wrong). Pure Java, no Android, so test/AppLogTest checks it.
 *
 * Two files of at most {@link #MAX_BYTES} each (app.log, and app.log.1 with the older lines), so it never grows.
 * Every line is scrubbed of tokens, signatures, keys and e-mail addresses before it is written: the file is meant to be
 * sent to someone. Logging never throws.
 */
final class AppLog {
    private AppLog() {}

    static final int MAX_BYTES = 256 * 1024;
    static final String NAME = "app.log", OLD = "app.log.1";
    static final String CRASH = "CRASH";

    private static File dir;
    private static final Object LOCK = new Object();
    private static boolean handlerSet;

    /** Where the files go (the app's files folder). Safe to call again. */
    static void init(File folder) {
        synchronized (LOCK) {
            dir = folder;
        }
    }

    static boolean ready() {
        return dir != null;
    }

    static void i(String tag, String msg) {
        write("I", tag, msg, null);
    }

    static void w(String tag, String msg) {
        write("W", tag, msg, null);
    }

    static void e(String tag, String msg, Throwable t) {
        write("E", tag, msg, t);
    }

    private static final Pattern URL = Pattern.compile("(?i)(https?://[^/\\s\"'?#]+)[^\\s\"'<>]*");
    private static final Pattern[] SECRETS = {
            // key=value in URLs, JSON and headers: tokens, signatures, keys, secrets, codes, passwords
            Pattern.compile("(?i)(\\b(?:access_?token|refresh_?token|id_?token|token|sign|signature|secret|client_secret|api_?key|apikey|key|password|passwd|pin|lat|lon|lng|latitude|longitude|client_?id)\"?\\s*[=:]\\s*\"?)[^\\s&\"',;}]+"),
            Pattern.compile("(?i)(bearer\\s+)[^\\s\"',;]+"),
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"),   // e-mail
            Pattern.compile("\\b[0-9a-fA-F]{24,}\\b"),                            // long hex: ids, hashes, keys
            Pattern.compile("[A-Za-z0-9_\\-]{40,}"),                              // long base64 / url-safe tokens
    };

    /** The line without anything that looks like a credential or a personal address. */
    static String scrub(String s) {
        if (s == null) return "";
        // a link keeps only its scheme and host: queries carry places and keys, and a shared album link is the album
        s = URL.matcher(s).replaceAll("$1/…");
        s = SECRETS[0].matcher(s).replaceAll("$1***");
        s = SECRETS[1].matcher(s).replaceAll("$1***");
        s = SECRETS[2].matcher(s).replaceAll("***@***");
        s = SECRETS[3].matcher(s).replaceAll("***");
        s = SECRETS[4].matcher(s).replaceAll("***");
        return s;
    }

    static String stack(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private static final ThreadLocal<SimpleDateFormat> FMT = new ThreadLocal<SimpleDateFormat>() {   // API 24: no withInitial
        @Override protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
        }
    };

    static String line(long when, String level, String thread, String tag, String msg, Throwable t) {
        StringBuilder b = new StringBuilder();
        b.append(FMT.get().format(new Date(when))).append(' ').append(level).append(" [").append(thread).append("] ")
                .append(tag).append(": ").append(msg == null ? "" : msg);
        if (t != null) b.append('\n').append(stack(t).trim());
        return scrub(b.toString()) + "\n";
    }

    private static void write(String level, String tag, String msg, Throwable t) {
        try {
            String text = line(System.currentTimeMillis(), level, Thread.currentThread().getName(), tag, msg, t);
            synchronized (LOCK) {
                append(text);
            }
        } catch (Throwable ignored) {
            // the log must never be the reason for a crash
        }
    }

    /** Caller holds LOCK (or is the crash handler, which must not wait for it). */
    private static void append(String text) throws IOException {
        if (dir == null) return;
        File f = new File(dir, NAME);
        if (f.length() > MAX_BYTES) {
            File old = new File(dir, OLD);
            old.delete();
            if (!f.renameTo(old)) f.delete();
        }
        try (FileOutputStream o = new FileOutputStream(f, true)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
            // no sync: written bytes survive the process dying; only the crash line forces them out (power cut)
            if (text.contains(" " + CRASH + " [")) o.getFD().sync();
        }
    }

    /**
     * Writes uncaught exceptions to the log (with the whole stack and its causes), then lets the previous handler
     * do what it did before (Android's: the "app stopped" dialog and the end of the process). Installed once.
     */
    static void installCrashHandler() {
        synchronized (LOCK) {
            if (handlerSet) return;
            handlerSet = true;
        }
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, ex) -> {
            try {
                // not through LOCK: the crash may have happened inside a log call that holds it
                append(line(System.currentTimeMillis(), CRASH, th.getName(), "crash", "uncaught exception", ex));
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(th, ex);
        });
    }

    /** Old lines then new ones (the whole log), or "" if there is none. */
    static String read() {
        synchronized (LOCK) {
            if (dir == null) return "";
            return readFile(new File(dir, OLD)) + readFile(new File(dir, NAME));
        }
    }

    private static String readFile(File f) {
        try {
            if (!f.exists()) return "";
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** The last {@code n} lines of a text. */
    static String tail(String text, int n) {
        int i = text.length();
        if (i > 0 && text.charAt(i - 1) == '\n') i--;
        for (int k = 0; k < n && i > 0; k++) {
            i = text.lastIndexOf('\n', i - 1);
            if (i < 0) { i = 0; break; }
        }
        return text.substring(i == 0 ? 0 : i + 1);
    }

    /** The end of a text, at most {@code max} characters, starting at a whole line. */
    static String lastChars(String text, int max) {
        if (text.length() <= max) return text;
        int from = text.indexOf('\n', text.length() - max);
        return from < 0 ? text.substring(text.length() - max) : text.substring(from + 1);
    }

    /** The time stamp of the last crash line, or null. */
    static String lastCrash(String text) {
        int i = text.lastIndexOf(" " + CRASH + " [");
        if (i < 23) return null;
        int start = text.lastIndexOf('\n', i);
        return text.substring(start + 1, Math.min(text.length(), start + 1 + 19));
    }

    static long size() {
        synchronized (LOCK) {
            if (dir == null) return 0;
            return new File(dir, NAME).length() + new File(dir, OLD).length();
        }
    }

    static void clear() {
        synchronized (LOCK) {
            if (dir == null) return;
            new File(dir, NAME).delete();
            new File(dir, OLD).delete();
        }
    }
}
