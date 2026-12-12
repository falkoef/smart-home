package com.elchanan.smarthome;

import android.content.SharedPreferences;
import android.os.Handler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.json.JSONObject;

/**
 * The robot vacuum behind the Xiaomi Home cloud: login state, the device and its spec (cached), the last battery
 * and status, and the commands. Everything runs on its own thread, so a slow Xiaomi call never holds up the Tuya
 * refresh. The credentials live in the "smarthome" prefs (the refresh token encrypted), never in the UI prefs, so a
 * settings backup cannot carry them. Not verified against the real service from the repository.
 */
final class Vacuum {

    private static final String P_DEVICE = "miot_device_id", P_REGION = "miot_region", P_REFRESH = "miot_refresh",
            P_DID = "miot_did", P_NAME = "miot_name", P_MODEL = "miot_model", P_TYPE = "miot_spec_type", P_SPEC = "miot_spec";

    private final SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui;
    private final Runnable changed;
    private MiotClient client;

    String did = "", name = "", model = "", specType = "";
    MiotClient.Spec spec;
    /** Last read battery (percent) or -1; the status in Hebrew or "". */
    volatile int battery = -1;
    volatile String status = "";
    /** Why the last call failed, or null. "יש להתחבר מחדש" stops further tries until the user signs in again. */
    volatile String error;
    /** A command (start / dock) is in flight: the buttons dim. A background poll never sets this. */
    volatile boolean busy;
    /** The first read (or command) finished, so a missing battery or status means "unknown", not "still loading". */
    volatile boolean polled;
    /** What the last successful command should lead to (see MiotClient.phase) and when it was sent. */
    private volatile int expected = -1;
    private volatile long expectedAt;
    private volatile boolean polling;
    private volatile boolean authFailed;

    Vacuum(SharedPreferences prefs, Handler ui, Runnable changed) {
        this.prefs = prefs;
        this.ui = ui;
        this.changed = changed;
        did = prefs.getString(P_DID, "");
        name = prefs.getString(P_NAME, "");
        model = prefs.getString(P_MODEL, "");
        specType = prefs.getString(P_TYPE, "");
        String cached = prefs.getString(P_SPEC, "");
        if (!cached.isEmpty() && !specType.isEmpty()) {
            try {
                spec = MiotClient.Spec.fromJson(new JSONObject(cached));
            } catch (Exception ignored) {
                spec = null;
            }
        }
        String rt = SecretStore.loadValue(prefs, P_REFRESH);
        if (!rt.isEmpty()) client = newClient(rt);
    }

    // ---- state the UI asks about ----

    /** 0 start, 1 cleaning (stop button), 2 paused (continue button). */
    int phase() {
        return MiotClient.phase(status, expected, System.currentTimeMillis() - expectedAt);
    }

    /** Battery and status are not known yet (the first read is on its way): the tile blinks. */
    boolean loading() {
        return !polled && error == null && battery < 0 && status.isEmpty();
    }

    boolean signedIn() {
        return client != null && client.signedIn();
    }

    /** The widget shows once the account is linked and a vacuum is known. */
    boolean shown() {
        return !did.isEmpty();
    }

    String region() {
        return MiotClient.validRegion(prefs.getString(P_REGION, "de"));
    }

    void setRegion(String r) {
        prefs.edit().putString(P_REGION, MiotClient.validRegion(r)).apply();
    }

    private String deviceId() {
        String id = prefs.getString(P_DEVICE, "");
        if (id.isEmpty()) {
            id = MiotClient.newDeviceId();
            prefs.edit().putString(P_DEVICE, id).apply();
        }
        return id;
    }

    private MiotClient newClient(String refresh) {
        return new MiotClient(region(), deviceId(), refresh, token -> {
            try {
                SecretStore.saveValue(prefs, P_REFRESH, token);
            } catch (Exception ignored) {
                // Keystore failed: the session works until the next start, then asks to sign in again.
            }
        });
    }

    // ---- login ----

    /** The Xiaomi login page address for the chosen region (also stores the region). */
    String beginLogin(String region) {
        setRegion(region);
        return MiotClient.authUrl(deviceId());
    }

    /** Called with the redirect address caught in the login page. {@code done} gets a message and whether it worked. */
    void finishLogin(String redirectUrl, java.util.function.BiConsumer<String, Boolean> done) {
        io.execute(() -> {
            String msg;
            boolean ok = false;
            try {
                String code = MiotClient.extractCode(redirectUrl, deviceId());
                if (code == null) throw new MiotClient.ApiException("login", "לא התקבל קוד", false);
                MiotClient c = newClient("");
                c.exchange(code);
                client = c;
                authFailed = false;
                did = ""; name = ""; model = ""; specType = ""; spec = null;
                ensureDevice();
                ensureSpec(false);
                readState();
                error = null;
                ok = true;
                msg = "מחובר. נמצא שואב: " + (name.isEmpty() ? model : name) + ".";
            } catch (MiotClient.ApiException e) {
                msg = describe(e);
            } catch (Exception e) {
                msg = "אין חיבור ל-Xiaomi: " + e.getMessage();
            }
            final String m = msg;
            final boolean good = ok;
            ui.post(() -> {
                done.accept(m, good);
                changed.run();
            });
        });
    }

    void logout() {
        client = null;
        authFailed = false;
        did = ""; name = ""; model = ""; specType = ""; spec = null;
        battery = -1;
        status = "";
        error = null;
        prefs.edit().remove(P_REFRESH).remove(P_DID).remove(P_NAME).remove(P_MODEL).remove(P_TYPE).remove(P_SPEC).apply();
    }

    // ---- polling and commands ----

    /** Reads battery and status. Quiet when not signed in, busy, or after a login failure. */
    void poll() {
        if (client == null && !polled) {   // not signed in: nothing will arrive, so stop showing the placeholders
            polled = true;
            ui.post(changed);
        }
        if (client == null || polling || busy || authFailed) return;
        run(false, () -> {
            ensureDevice();
            ensureSpec(false);
            readState();
        });
    }

    /** Start cleaning, or continue after a pause (start-sweep does both). */
    void start() {
        command(0);
    }

    /** Stop the cleaning where it is (pause-sweeping, else stop-sweeping). */
    void halt() {
        command(2);
    }

    /** Go back to the dock (start-charge, else stop-sweeping). */
    void dock() {
        command(1);
    }

    /** 0 = start / continue, 1 = back to the dock, 2 = stop in place. */
    private void command(int kind) {
        if (client == null || busy) return;
        run(true, () -> {
            ensureDevice();
            ensureSpec(false);
            MiotClient.Spec s = spec;
            if (kind == 2) {
                if (s.canPause()) client.action(did, s.pauseS, s.pauseA);
                else if (s.canStop()) client.action(did, s.stopS, s.stopA);
                else throw new MiotClient.ApiException("spec", "המודל לא מדווח על פעולת עצירה", false);
            } else if (kind == 0) {
                if (!s.canStart()) throw new MiotClient.ApiException("spec", "המודל לא מדווח על פעולת התחלה", false);
                client.action(did, s.startS, s.startA);
            } else if (s.canDock()) client.action(did, s.dockS, s.dockA);
            else if (s.canStop()) client.action(did, s.stopS, s.stopA);
            else throw new MiotClient.ApiException("spec", "המודל לא מדווח על פעולת עצירה או חזרה לתחנה", false);
            expected = kind == 0 ? 1 : kind == 2 ? 2 : -1;
            expectedAt = System.currentTimeMillis();
            Thread.sleep(2500);   // the cleaner takes a moment to change state
            readState();
        });
    }

    private interface Job {
        void go() throws Exception;
    }

    private String sig() {
        return battery + "|" + status + "|" + error + "|" + did;
    }

    /** {@code visible}: a command, so the card shows the busy state at once; a poll redraws only if something changed. */
    private void run(boolean visible, Job job) {
        if (visible) busy = true;
        else polling = true;
        final String before = sig();
        if (visible) ui.post(changed);
        io.execute(() -> {
            String err = null;
            try {
                job.go();
            } catch (MiotClient.ApiException e) {
                err = describe(e);
            } catch (Exception e) {
                err = "אין חיבור ל-Xiaomi";
            }
            final String fe = err;
            ui.post(() -> {
                if (visible) busy = false;
                else polling = false;
                error = fe;
                boolean first = !polled;
                polled = true;
                if (visible || first || !before.equals(sig())) changed.run();
            });
        });
    }

    private String describe(MiotClient.ApiException e) {
        if (e.needLogin) {
            authFailed = true;
            return "יש להתחבר מחדש";
        }
        return "Xiaomi " + e.code + ": " + e.getMessage();
    }

    private void ensureDevice() throws Exception {
        if (!did.isEmpty()) return;
        List<MiotClient.Dev> list = client.vacuums();
        if (list.isEmpty()) throw new MiotClient.ApiException("none", "לא נמצא שואב בחשבון. בדקו שהאזור נכון.", false);
        MiotClient.Dev pick = list.get(0);
        for (MiotClient.Dev d : list) if (d.online) { pick = d; break; }
        did = pick.did;
        name = pick.name;
        model = pick.model;
        specType = pick.specType;
        prefs.edit().putString(P_DID, did).putString(P_NAME, name).putString(P_MODEL, model).putString(P_TYPE, specType)
                .remove(P_SPEC).apply();
        spec = null;
    }

    /** The spec of the model: from the prefs cache, else fetched once and cached ({@code fresh} skips the cache). */
    private void ensureSpec(boolean fresh) throws Exception {
        if (spec != null && !fresh) return;
        if (specType.isEmpty()) throw new MiotClient.ApiException("spec", "חסר סוג המכשיר", false);
        MiotClient.Spec s = client.spec(specType);
        spec = s;
        prefs.edit().putString(P_SPEC, s.toJson().toString()).apply();
    }

    private void readState() throws Exception {
        MiotClient.Spec s = spec;
        if (s == null) return;
        if (s.hasBattery()) {
            Object b = client.prop(did, s.batteryS, s.batteryP);
            battery = b instanceof Number ? Math.max(0, Math.min(100, ((Number) b).intValue())) : -1;
        }
        if (s.hasStatus()) {
            Object v = client.prop(did, s.statusS, s.statusP);
            status = v instanceof Number ? s.statusText(((Number) v).intValue()) : "";
            int base = MiotClient.phase(status);
            if (expected == 2 && base != 2 && !"ממתין".equals(status)) expected = -1;   // it moved on (cleaning, docked)
            if (expected == 1 && base == 1) expected = -1;                              // confirmed
        }
        if (!s.usable()) throw new MiotClient.ApiException("spec", "לא נמצאו בקרות במפרט: " + join(", ", s.missing()), false);
    }

    // ---- the "בדיקת שואב" report ----

    /** Fetches the spec fresh and reads the state once; the report goes to {@code out} on the main thread. */
    void diagnose(Consumer<String> out) {
        io.execute(() -> {
            List<String> l = new ArrayList<>();
            l.add("אזור: " + region() + ", מחובר: " + (signedIn() ? "כן" : "לא"));
            try {
                if (client == null) throw new MiotClient.ApiException("auth", "יש להתחבר", true);
                client.vacuums();   // a fresh scan, to report its stages
                l.add("סריקה: " + client.lastScan);
                for (String[] r : MiotClient.REGIONS)   // the same account on the other servers: counts only
                    if (!r[0].equals(region())) l.add("אזור " + r[0] + ": " + client.probeRegion(r[0]));
                ensureDevice();
                l.add("דגם: " + (model.isEmpty() ? "?" : model));
                l.add("סוג: " + specType);
                ensureSpec(true);
                MiotClient.Spec s = spec;
                l.add("סוללה: " + ids(s.batteryS, s.batteryP));
                l.add("מצב: " + ids(s.statusS, s.statusP));
                l.add("התחלה: " + ids(s.startS, s.startA));
                l.add("חזרה לתחנה: " + ids(s.dockS, s.dockA));
                l.add("עצירה: " + ids(s.stopS, s.stopA));
                l.add("השהיה: " + ids(s.pauseS, s.pauseA));
                if (!s.statusNames.isEmpty()) l.add("מצבים: " + s.statusNames.values());
                if (s.hasBattery()) {
                    Object b = client.prop(did, s.batteryS, s.batteryP);
                    l.add("קריאת סוללה: " + b);
                }
                l.add("תקין");
            } catch (MiotClient.ApiException e) {
                l.add("שגיאה " + e.code + ": " + e.getMessage());
            } catch (Exception e) {
                l.add("שגיאה: " + e.getMessage());
            }
            final String text = join("\n", l);
            ui.post(() -> out.accept(text));
        });
    }

    /** String.join needs API 26; the app supports 24. */
    private static String join(String sep, List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String x : l) sb.append(sb.length() == 0 ? "" : sep).append(x);
        return sb.toString();
    }

    private static String ids(int a, int b) {
        return a >= 0 && b >= 0 ? a + "/" + b : "לא נמצא";
    }
}
