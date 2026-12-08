package com.elchanan.smarthome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;

import java.util.function.Consumer;

/**
 * The Xiaomi login page in a full-screen WebView. When the page navigates to the registered redirect address
 * (http://homeassistant.local:8123/?code=...), the navigation is cancelled and the address is handed back; no server
 * exists at that address. The redirect is caught in three places, because Xiaomi may answer with a 302 that skips one.
 */
final class MiotLogin {

    private MiotLogin() {}

    /** Destroys the WebView after the current callback has returned: never inside its own navigation callback. */
    private static void release(WebView w) {
        w.post(() -> {
            w.stopLoading();
            if (w.getParent() instanceof ViewGroup) ((ViewGroup) w.getParent()).removeView(w);
            w.destroy();
        });
    }

    static void show(Activity a, String url, String closeLabel, Consumer<String> onRedirect) {
        final Dialog d = new Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar);
        FrameLayout box = new FrameLayout(a);
        final WebView w = new WebView(a);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);   // the Xiaomi login page needs it
        s.setDomStorageEnabled(true);
        final boolean[] done = {false};
        final Consumer<String> hit = u -> {
            if (done[0]) return;
            done[0] = true;
            d.dismiss();
            release(w);
            onRedirect.accept(u);
        };
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (MiotClient.isRedirect(u)) {
                    hit.accept(u);
                    return true;
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView v, String u, Bitmap icon) {
                if (MiotClient.isRedirect(u)) hit.accept(u);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                // The load of homeassistant.local fails (nothing answers there), but the failing address has the code.
                String u = r.getUrl().toString();
                if (MiotClient.isRedirect(u)) hit.accept(u);
            }
        });
        box.addView(w, new FrameLayout.LayoutParams(-1, -1));
        Button close = new Button(a);
        close.setText(closeLabel);
        close.setAllCaps(false);
        close.setOnClickListener(v -> {
            done[0] = true;
            d.dismiss();
            release(w);
        });
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        cl.bottomMargin = 24;
        box.addView(close, cl);
        d.setContentView(box);
        d.setCancelable(true);
        d.setOnCancelListener(x -> {
            done[0] = true;
            release(w);
        });
        d.show();
        w.loadUrl(url);
    }
}
