package com.elchanan.smarthome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, manifest = Config.NONE)
/**
 * Draws the main screen with fixed sample data (no network, no secrets) and saves a PNG.
 * Sample data mirrors the owner's dashboard: five tiles, the sofa and kitchen table on, an AC on at 24 in heat mode,
 * rainy weather in Petah Tikva. See tools/screenshot/README.md.
 */
public class ShotTest {
    static void set(Object o, String f, Object v) throws Exception {
        Field fl = o.getClass().getDeclaredField(f); fl.setAccessible(true); fl.set(o, v);
    }
    static Object get(Object o, String f) throws Exception {
        Field fl = o.getClass().getDeclaredField(f); fl.setAccessible(true); return fl.get(o);
    }
    Device dev(String id, String name, String cat, boolean on) {
        Device d = new Device(); d.id = id; d.name = name; d.category = cat; d.online = true; d.room = "";
        d.switches.add(new Device.Switch("switch_1", on)); return d;
    }
    /** 8" tablet, landscape: 1920x1040 px at 320 dpi = 960x520 dp (usable area, without the system bars). */
    @Test public void tablet8() throws Exception { run("iw-w960dp-h520dp-land-xhdpi", 1920, 1040, "tablet8"); }
    /** A phone in portrait, to check that the narrow layout (shared code) still works. */
    @Test public void phone() throws Exception { run("iw-w392dp-h850dp-port-xxhdpi", 1176, 2550, "phone"); }

    void run(String q, int w, int h, String name) throws Exception {
        java.util.Locale.setDefault(new java.util.Locale("he","IL"));
        RuntimeEnvironment.setQualifiers(q);
        RuntimeEnvironment.setFontScale(1f);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().get();
        Object store = get(a, "store");
        List<Device> ds = new ArrayList<>();
        String[][] t = {{"1","שולחן מטבח","dining"},{"2","מטבח","kitchen"},{"3","תאורה מרפסת","plant"},{"4","פינת אוכל","dining"},{"5","סלון","sofa"}};
        Device air = new Device(); air.id="ac1"; air.name="מזגן ראשי"; air.category="infrared_ac"; air.online=true; air.room="";
        ds.add(air);
        String[] icons = {"ceiling","kitchen","plant","dining","sofa"};
        for (int i = 0; i < 5; i++) {
            Device d = dev(t[i][0], t[i][1], "dj", i == 4 || i == 0);
            ds.add(d);
            UiStore.Override ov = new UiStore.Override(); ov.name = t[i][1]; ov.icon = icons[i];
            ((UiStore) store).overrides.put(d.id + "/switch_1", ov);
            ((UiStore) store).tileOrder.add(d.id + "/switch_1");
        }
        ((UiStore) store).city = "פתח תקווה"; ((UiStore) store).lat = 32; ((UiStore) store).lon = 34; ((UiStore) store).place = "פתח תקווה";
        Weather.Report r = new Weather.Report(); r.temp = 15; r.humidity = 88; r.code = 61; r.aqi = 20; r.fetchedAt = System.currentTimeMillis();
        int[] codes = {61,61,61,61,3}; double[] mx = {16,17,15,14,16}, mn = {12,12,10,10,11};
        r.days = new Weather.Day[5];
        for (int i = 0; i < 5; i++) { Weather.Day d = new Weather.Day(); d.date = "2026-12-0" + (6 + i); d.code = codes[i]; d.max = mx[i]; d.min = mn[i]; r.days[i] = d; }
        set(a, "weather", r); set(a, "devices", ds);
        set(a, "acPower", true); set(a, "acMode", 1); set(a, "acTemp", 24); set(a, "acKnown", true); set(a, "acWind", 1);
        ((UiStore) store).acRemote = "ac1";
        java.lang.reflect.Method sm = MainActivity.class.getDeclaredMethod("showMain", boolean.class);
        sm.setAccessible(true); sm.invoke(a, false);
        View root = (View) get(a, "root");
        for (int pass = 0; pass < 5; pass++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            ShadowLooper.idleMainLooper();
            fixHs(root);
        }
        fixHs(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        try (FileOutputStream o = new FileOutputStream(System.getProperty("shot.dir", "target") + "/" + name + ".png")) { bm.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    /**
     * Robolectric's native text layout puts a single-line, centred TextView's text a million pixels to the right
     * (the "scrolling" layout is that wide), so it never shows. Real devices do not do that; this only fixes the render.
     */
    static void fixHs(View v) {
        if (v instanceof android.widget.TextView) ((android.widget.TextView) v).setHorizontallyScrolling(false);
        if (v instanceof android.view.ViewGroup) { android.view.ViewGroup g = (android.view.ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) fixHs(g.getChildAt(i)); }
    }
}
