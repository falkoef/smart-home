package com.elchanan.smarthome;

import java.io.File;
import java.nio.file.Files;

public class AppLogTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        if (!ok) { fails++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("applog").toFile();
        AppLog.init(dir);
        AppLog.clear();

        // scrubbing: tokens, signatures, keys, mail, long ids
        String s = AppLog.scrub("GET /v1.0/token?access_token=abc123&sign=DEADBEEF t=1700 Authorization: Bearer ya29.xyz mail me@example.com id 0123456789abcdef0123456789abcdef");
        check(!s.contains("abc123") && !s.contains("DEADBEEF") && !s.contains("ya29.xyz") && !s.contains("me@example.com")
                && !s.contains("0123456789abcdef0123456789abcdef"), "scrub: " + s);
        check(s.contains("t=1700"), "scrub keeps ordinary values: " + s);
        String plain = "count: 3, code: 1004, at com.elchanan.smarthome.Dragger.finish(Dragger.java:82)";
        check(AppLog.scrub(plain).equals(plain), "scrub keeps a stack line: " + AppLog.scrub(plain));
        check(AppLog.scrub("{\"refresh_token\":\"1//0gAbC\"}").contains("***"), "scrub json token");

        // lines and the tail
        AppLog.i("test", "hello");
        AppLog.e("test", "boom", new IllegalStateException("outer", new RuntimeException("inner")));
        String log = AppLog.read();
        check(log.contains("I [") && log.contains("test: hello"), "info line: " + log);
        check(log.contains("IllegalStateException: outer") && log.contains("Caused by: java.lang.RuntimeException: inner"), "stack with cause");
        check(AppLog.tail("a\nb\nc\n", 2).equals("b\nc\n"), "tail: " + AppLog.tail("a\nb\nc\n", 2));
        check(AppLog.tail("a\nb\n", 5).equals("a\nb\n"), "tail of short text");
        check(AppLog.lastChars("line1\nline2\nline3\n", 9).equals("line3\n"), "lastChars from a whole line");

        // rotation keeps the two files under the cap
        String big = new String(new char[500]).replace("\0", "ab ") + "#";   // words: long runs would be scrubbed
        for (int i = 0; i < 1200; i++) AppLog.i("fill", big + i);
        check(AppLog.size() <= 2L * (AppLog.MAX_BYTES + 2000), "size capped: " + AppLog.size());
        check(new File(dir, AppLog.OLD).exists(), "rotated to the old file");
        check(AppLog.read().contains(big + "1199"), "newest line kept");

        // the crash handler writes the stack, then hands over to the previous handler
        AppLog.clear();
        final boolean[] prevCalled = {false};
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> prevCalled[0] = true);
        AppLog.installCrashHandler();
        AppLog.installCrashHandler();   // idempotent
        Thread t = new Thread(() -> { throw new IllegalArgumentException("drag", new NullPointerException("view")); }, "worker");
        t.start();
        t.join();
        log = AppLog.read();
        check(log.contains(" CRASH [worker] crash") && log.contains("IllegalArgumentException: drag") && log.contains("Caused by: java.lang.NullPointerException: view"), "crash written: " + log);
        check(prevCalled[0], "previous handler called");
        check(AppLog.lastCrash(log) != null && AppLog.lastCrash(log).matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d"), "last crash time: " + AppLog.lastCrash(log));
        check(AppLog.lastCrash("no crash here\n") == null, "no crash");

        AppLog.clear();
        check(AppLog.read().isEmpty(), "cleared");

        System.out.println(fails == 0 ? "AppLogTest: ALL PASSED" : "AppLogTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
