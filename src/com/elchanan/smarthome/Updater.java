package com.elchanan.smarthome;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import org.json.JSONObject;

/**
 * Self-update without a browser: reads version.json from the public release repo, streams the APK
 * straight into a PackageInstaller session and commits it. On Android 12+ the update is requested
 * without a confirmation dialog (the app is updating itself); if the system still wants the user,
 * {@link UpdateReceiver} shows its dialog.
 */
final class Updater {
    /** Fixed links: "latest" moves to a new build only once that release is complete. */
    static final String BASE = "https://github.com/FalkowitzE/smart-home/releases/latest/download/";
    static final String APK_URL = BASE + "SmartHome.apk";
    static final String VERSION_URL = BASE + "version.json";

    interface Progress {
        void onProgress(int percent);
    }

    private Updater() {
    }

    static long installedCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Latest published build: {versionCode, versionName}. Throws on network errors or a missing file. */
    static JSONObject latest() throws Exception {
        HttpURLConnection c = open(VERSION_URL);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[4096];
                for (int n; (n = in.read(b)) > 0; ) buf.write(b, 0, n);
                return new JSONObject(buf.toString("UTF-8"));
            }
        } finally {
            c.disconnect();
        }
    }

    /** Downloads the APK into an install session and commits it. Runs on a background thread. */
    static void downloadAndInstall(Context ctx, Progress progress) throws Exception {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = pi.createSession(params);
        PackageInstaller.Session session = pi.openSession(id);
        boolean committed = false;
        try {
            HttpURLConnection c = open(APK_URL);
            try {
                int code = c.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream();
                     OutputStream out = session.openWrite("SmartHome.apk", 0, total > 0 ? total : -1)) {
                    byte[] b = new byte[64 * 1024];
                    long done = 0;
                    int last = -1;
                    for (int n; (n = in.read(b)) > 0; ) {
                        out.write(b, 0, n);
                        done += n;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            if (pct != last) {
                                last = pct;
                                progress.onProgress(pct);
                            }
                        }
                    }
                    session.fsync(out);
                }
            } finally {
                c.disconnect();
            }
            Intent status = new Intent(ctx, UpdateReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pending = PendingIntent.getBroadcast(ctx, id, status, flags);
            session.commit(pending.getIntentSender());
            committed = true;
        } finally {
            if (!committed) session.abandon();
            session.close();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setInstanceFollowRedirects(true);
        c.setUseCaches(false);
        return c;
    }
}
