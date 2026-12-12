package com.elchanan.smarthome;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Xiaomi Home (MIoT) cloud client for one robot vacuum: OAuth login, token refresh, device list, spec lookup,
 * property read and action call. It follows the open-source Xiaomi Home integration for Home Assistant
 * (github.com/XiaoMi/ha_xiaomi_home), with the OAuth client id that Xiaomi registered for it. This is NOT an app
 * registered by us, and it has not been verified against the real service from this repository.
 * All network methods block: call them off the main thread. Nothing secret is kept in the source.
 */
final class MiotClient {

    static final String CLIENT_ID = "2882303761520251711";
    static final String REDIRECT = "http://homeassistant.local:8123";
    static final String AUTH_URL = "https://account.xiaomi.com/oauth2/authorize";
    static final String SPEC_URL = "https://miot-spec.org/miot-spec-v2/instance";

    /** Region code, Hebrew label. */
    static final String[][] REGIONS = {
            {"de", "אירופה (גרמניה)"}, {"sg", "סינגפור"}, {"us", "ארה\"ב"}, {"i2", "הודו"}, {"ru", "רוסיה"}, {"cn", "סין"}};

    /** Login problems and API refusals. {@code needLogin} means the refresh token is no longer good. */
    static final class ApiException extends Exception {
        final String code;
        final boolean needLogin;

        ApiException(String code, String msg, boolean needLogin) {
            super(msg);
            this.code = code;
            this.needLogin = needLogin;
        }
    }

    /** Gets every new refresh token, so the caller can store it (encrypted). */
    interface TokenSink {
        void refreshToken(String token);
    }

    /** A vacuum in the account. */
    static final class Dev {
        String did = "", name = "", model = "", specType = "";
        boolean online;
    }

    /** What the last {@link #vacuums()} scan saw: homes, ids, devices and their models. For the check button. */
    volatile String lastScan = "";

    private final String region;
    private final String deviceId;
    private final TokenSink sink;
    private String refreshToken;
    private String accessToken = "";
    private long expiresAt;

    MiotClient(String region, String deviceId, String refreshToken, TokenSink sink) {
        this.region = validRegion(region);
        this.deviceId = deviceId;
        this.refreshToken = refreshToken == null ? "" : refreshToken;
        this.sink = sink;
    }

    // ---- login (pure helpers) ----

    static String validRegion(String r) {
        for (String[] x : REGIONS) if (x[0].equals(r)) return r;
        return "de";
    }

    /** The cloud host for a region: "ha.api.io.mi.com" for cn, "{region}.ha.api.io.mi.com" otherwise. */
    static String host(String region) {
        return "cn".equals(region) ? "ha.api.io.mi.com" : region + ".ha.api.io.mi.com";
    }

    /** A new random id for this install: "ha." and 32 hex characters. Kept in the credentials prefs, sent at login. */
    static String newDeviceId() {
        return "ha." + UUID.randomUUID().toString().replace("-", "");
    }

    /** The "state" value Xiaomi sends back: SHA-1 (hex) of "d=" + deviceId. */
    static String state(String deviceId) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(("d=" + deviceId).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String authUrl(String deviceId) {
        return AUTH_URL + "?redirect_uri=" + enc(REDIRECT) + "&client_id=" + CLIENT_ID + "&response_type=code"
                + "&device_id=" + enc(deviceId) + "&state=" + state(deviceId) + "&skip_confirm=false";
    }

    static boolean isRedirect(String url) {
        return url != null && url.startsWith(REDIRECT);
    }

    /**
     * The authorization code in the redirect URL. Returns null if {@code url} is not the redirect; throws if it is
     * but carries an error, no code or a wrong state (a login that this install did not start).
     */
    static String extractCode(String url, String deviceId) throws ApiException {
        if (!isRedirect(url)) return null;
        int q = url.indexOf('?');
        Map<String, String> p = new LinkedHashMap<>();
        if (q >= 0) {
            String qs = url.substring(q + 1);
            int hash = qs.indexOf('#');
            if (hash >= 0) qs = qs.substring(0, hash);
            for (String kv : qs.split("&")) {
                int e = kv.indexOf('=');
                if (e <= 0) continue;
                try {
                    p.put(URLDecoder.decode(kv.substring(0, e), "UTF-8"), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
                } catch (Exception ignored) { }
            }
        }
        if (p.containsKey("error")) throw new ApiException("login", "Xiaomi: " + p.get("error"), false);
        String code = p.get("code");
        if (code == null || code.isEmpty()) throw new ApiException("login", "לא התקבל קוד מ-Xiaomi", false);
        if (!state(deviceId).equals(p.get("state"))) throw new ApiException("login", "ההתחברות לא התחילה באפליקציה הזו (state)", false);
        return code;
    }

    // ---- tokens ----

    boolean signedIn() {
        return !refreshToken.isEmpty();
    }

    /** Exchanges the login code for tokens. */
    synchronized void exchange(String code) throws Exception {
        JSONObject d = new JSONObject().put("client_id", Long.parseLong(CLIENT_ID)).put("redirect_uri", REDIRECT)
                .put("code", code).put("device_id", deviceId);
        takeTokens(tokenCall(d));
    }

    private synchronized void refresh() throws Exception {
        if (refreshToken.isEmpty()) throw new ApiException("auth", "יש להתחבר מחדש", true);
        JSONObject d = new JSONObject().put("client_id", Long.parseLong(CLIENT_ID)).put("redirect_uri", REDIRECT)
                .put("refresh_token", refreshToken);
        try {
            takeTokens(tokenCall(d));
        } catch (ApiException e) {
            throw new ApiException(e.code, "יש להתחבר מחדש (" + e.getMessage() + ")", true);
        }
    }

    private JSONObject tokenCall(JSONObject data) throws Exception {
        String url = "https://" + host(region) + "/app/v2/ha/oauth/get_token?data=" + enc(data.toString());
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Content-Type", "application/x-www-form-urlencoded");
        return result(http("GET", url, h, null));
    }

    private void takeTokens(JSONObject r) throws Exception {
        String at = r.optString("access_token", ""), rt = r.optString("refresh_token", "");
        if (at.isEmpty() || rt.isEmpty()) throw new ApiException("token", "תשובת Xiaomi בלי token", false);
        accessToken = at;
        refreshToken = rt;
        // Same safety margin as the Home Assistant integration: renew at 70% of the lifetime.
        expiresAt = System.currentTimeMillis() + (long) (r.optLong("expires_in", 3600) * 1000L * 0.7);
        if (sink != null) sink.refreshToken(rt);
    }

    // ---- API ----

    /** The "result" object of a reply whose "code" is 0. */
    static JSONObject result(String body) throws ApiException {
        JSONObject o;
        try {
            o = new JSONObject(body);
        } catch (Exception e) {
            throw new ApiException("parse", "תשובה לא תקינה מ-Xiaomi", false);
        }
        int code = o.optInt("code", -1);
        if (code != 0) throw new ApiException(String.valueOf(code), o.optString("message", o.optString("desc", "שגיאה")), false);
        JSONObject r = o.optJSONObject("result");
        return r == null ? new JSONObject() : r;
    }

    private synchronized JSONObject call(String path, JSONObject body) throws Exception {
        if (accessToken.isEmpty() || System.currentTimeMillis() >= expiresAt) refresh();
        try {
            return result(http("POST", "https://" + host(region) + path, apiHeaders(), body.toString()));
        } catch (HttpStatus e) {
            if (e.status != 401) throw new ApiException("http" + e.status, "שגיאת רשת " + e.status, false);
            refresh();   // the token was refused: renew once and retry
            try {
                return result(http("POST", "https://" + host(region) + path, apiHeaders(), body.toString()));
            } catch (HttpStatus e2) {
                throw new ApiException("http" + e2.status, "שגיאת רשת " + e2.status, e2.status == 401);
            }
        }
    }

    private Map<String, String> apiHeaders() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("X-Client-BizId", "haapi");
        h.put("Content-Type", "application/json");
        h.put("Authorization", "Bearer" + accessToken);   // no space: as in the Home Assistant integration
        h.put("X-Client-AppId", CLIENT_ID);
        return h;
    }

    private static final JSONObject GETHOME = new JSONObject();
    static {
        try {
            GETHOME.put("limit", 150).put("fetch_share", true).put("fetch_share_dev", true).put("plat_form", 0).put("app_ver", 9);
        } catch (Exception ignored) {
        }
    }

    /**
     * For the check report only: the homes of the account on another region's server, with the current token. No
     * refresh against that server, and a refusal comes back as text (never a login error that stops the polling).
     */
    synchronized String probeRegion(String other) {
        try {
            if (accessToken.isEmpty() || System.currentTimeMillis() >= expiresAt) refresh();   // on the chosen region
            return homeSummary(result(http("POST", "https://" + host(other) + "/app/v2/homeroom/gethome", apiHeaders(), GETHOME.toString())));
        } catch (HttpStatus e) {
            return "נדחה (" + e.status + ")";
        } catch (ApiException e) {
            return "נדחה (" + e.code + ")";
        } catch (Exception e) {
            return "אין חיבור";
        }
    }

    /** Homes, rooms and device ids of a gethome answer, as one line (counts only: no ids). */
    static String homeSummary(JSONObject homes) {
        int h = 0, r = 0;
        for (String key : new String[]{"homelist", "share_home_list"}) {
            JSONArray hl = homes.optJSONArray(key);
            if (hl != null) for (int i = 0; i < hl.length(); i++) {
                h++;
                JSONObject o = hl.optJSONObject(i);
                JSONArray rl = o == null ? null : o.optJSONArray("roomlist");
                if (rl != null) r += rl.length();
            }
        }
        return h + " בתים, " + r + " חדרים, " + homeDids(homes).size() + " מזהי מכשירים";
    }

    /** The vacuums in every home of the account (own and shared). */
    List<Dev> vacuums() throws Exception {
        JSONObject homes = call("/app/v2/homeroom/gethome", new JSONObject(GETHOME.toString()));
        List<String> dids = homeDids(homes);
        int seen = 0;
        StringBuilder models = new StringBuilder();
        List<Dev> out = new ArrayList<>();
        for (int from = 0; from < Math.max(1, dids.size()); from += 150) {
            JSONObject body = new JSONObject().put("limit", 200).put("get_split_device", true).put("get_third_device", true);
            if (!dids.isEmpty()) body.put("dids", new JSONArray(dids.subList(from, Math.min(dids.size(), from + 150))));
            JSONObject r = call("/app/v2/home/device_list_page", body);
            JSONArray list = r.optJSONArray("list");
            if (list == null) continue;
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) continue;
                Dev d = new Dev();
                d.did = o.optString("did");
                d.name = o.optString("name");
                d.model = o.optString("model");
                d.specType = o.optString("spec_type");
                d.online = o.optBoolean("isOnline", true);
                seen++;
                if (models.length() < 400) models.append(models.length() == 0 ? "" : "; ").append(d.model.isEmpty() ? "?" : d.model);
                if (isVacuum(d)) out.add(d);
            }
        }
        lastScan = homeSummary(homes) + ", " + seen + " מכשירים בתשובה ["
                + models + "], " + out.size() + " שואבים";
        return out;
    }

    /**
     * The device ids of a gethome answer: each home's own list and the list of each of its rooms (a device that
     * sits in a room is listed only there), for the account's homes and the homes shared with it, without repeats.
     */
    static List<String> homeDids(JSONObject homes) {
        List<String> dids = new ArrayList<>();
        for (String key : new String[]{"homelist", "share_home_list"}) {
            JSONArray hl = homes.optJSONArray(key);
            if (hl == null) continue;
            for (int i = 0; i < hl.length(); i++) {
                JSONObject h = hl.optJSONObject(i);
                if (h == null) continue;
                addAll(dids, h.optJSONArray("dids"));
                JSONArray rl = h.optJSONArray("roomlist");
                if (rl != null) for (int r = 0; r < rl.length(); r++) {
                    JSONObject room = rl.optJSONObject(r);
                    if (room != null) addAll(dids, room.optJSONArray("dids"));
                }
            }
        }
        return dids;
    }

    private static void addAll(List<String> out, JSONArray a) {
        if (a == null) return;
        for (int j = 0; j < a.length(); j++) {
            String d = a.optString(j);
            if (!d.isEmpty() && !out.contains(d)) out.add(d);
        }
    }

    static boolean isVacuum(Dev d) {
        return d.specType.contains(":device:vacuum:") || d.model.contains(".vacuum.");
    }

    /** The spec of a device type (public Xiaomi spec service), resolved into the ids this app needs. */
    Spec spec(String specType) throws Exception {
        String body = http("GET", SPEC_URL + "?type=" + enc(specType), new LinkedHashMap<String, String>(), null);
        return Spec.parse(new JSONObject(body));
    }

    /** Reads one property of the device: its value, or null when the reply lacks it. */
    Object prop(String did, int siid, int piid) throws Exception {
        JSONObject p = new JSONObject().put("did", did).put("siid", siid).put("piid", piid);
        JSONObject body = new JSONObject().put("datasource", 1).put("params", new JSONArray().put(p));
        JSONObject r = callList("/app/v2/miotspec/prop/get", body);
        JSONArray a = r.optJSONArray("_list");
        if (a == null || a.length() == 0) return null;
        JSONObject o = a.optJSONObject(0);
        if (o == null) return null;
        int code = o.optInt("code", 0);
        if (code != 0) throw new ApiException(String.valueOf(code), "קריאת מאפיין נכשלה (" + code + ")", false);
        return o.opt("value");
    }

    /** Runs an action with no input. */
    void action(String did, int siid, int aiid) throws Exception {
        JSONObject params = new JSONObject().put("did", did).put("siid", siid).put("aiid", aiid).put("in", new JSONArray());
        call("/app/v2/miotspec/action", new JSONObject().put("params", params));
    }

    /** Like {@link #call}, for replies whose "result" is a list: it comes back wrapped as {"_list": [...]}. */
    private synchronized JSONObject callList(String path, JSONObject body) throws Exception {
        if (accessToken.isEmpty() || System.currentTimeMillis() >= expiresAt) refresh();
        String text;
        try {
            text = http("POST", "https://" + host(region) + path, apiHeaders(), body.toString());
        } catch (HttpStatus e) {
            if (e.status != 401) throw new ApiException("http" + e.status, "שגיאת רשת " + e.status, false);
            refresh();
            text = http("POST", "https://" + host(region) + path, apiHeaders(), body.toString());
        }
        JSONObject o = new JSONObject(text);
        if (o.optInt("code", -1) != 0) throw new ApiException(String.valueOf(o.optInt("code", -1)), o.optString("message", "שגיאה"), false);
        JSONObject w = new JSONObject();
        JSONArray a = o.optJSONArray("result");
        w.put("_list", a == null ? new JSONArray() : a);
        return w;
    }

    // ---- the MIoT spec of a vacuum ----

    /**
     * The service/property/action ids of one vacuum model, found by the NAME segment of each type URN
     * (urn:miot-spec-v2:property:battery-level:...), never by the free-text description and never hard-coded
     * per model. A control that the spec does not have stays at -1 and the widget says so.
     */
    static final class Spec {
        int statusS = -1, statusP = -1, batteryS = -1, batteryP = -1;
        int startS = -1, startA = -1, stopS = -1, stopA = -1, dockS = -1, dockA = -1, pauseS = -1, pauseA = -1;
        /** Status value -> the description in the spec (English), for the status line. */
        final Map<Integer, String> statusNames = new LinkedHashMap<>();
        String name = "";

        boolean hasBattery() { return batteryS >= 0 && batteryP >= 0; }
        boolean hasStatus() { return statusS >= 0 && statusP >= 0; }
        boolean canStart() { return startS >= 0 && startA >= 0; }
        boolean canStop() { return stopS >= 0 && stopA >= 0; }
        boolean canDock() { return dockS >= 0 && dockA >= 0; }
        boolean canPause() { return pauseS >= 0 && pauseA >= 0; }
        /** The red "stop" button: pause when the model has it, else stop-sweeping. */
        boolean canHalt() { return canPause() || canStop(); }

        /** The two controls the widget has: start, and "stop and return to the dock" (start-charge, else stop-sweeping). */
        boolean usable() { return canStart() && (canDock() || canStop()); }

        /** Names (Hebrew) of what the spec lacks, for the check button. Empty = all found. */
        List<String> missing() {
            List<String> m = new ArrayList<>();
            if (!hasBattery()) m.add("סוללה");
            if (!hasStatus()) m.add("מצב");
            if (!canStart()) m.add("התחלה");
            if (!canDock() && !canStop()) m.add("עצירה/חזרה לתחנה");
            return m;
        }

        static String seg(String type) {
            String[] s = type == null ? new String[0] : type.split(":");
            return s.length > 3 ? s[3] : "";
        }

        static Spec parse(JSONObject o) throws ApiException {
            JSONArray services = o.optJSONArray("services");
            if (services == null) throw new ApiException("spec", "המפרט של המכשיר לא כולל שירותים", false);
            Spec s = new Spec();
            s.name = o.optString("description");
            // First pass: preferred services; second pass: any service, for models that move a control elsewhere.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < services.length(); i++) {
                    JSONObject sv = services.optJSONObject(i);
                    if (sv == null) continue;
                    int siid = sv.optInt("iid", -1);
                    String sn = seg(sv.optString("type"));
                    JSONArray props = sv.optJSONArray("properties"), acts = sv.optJSONArray("actions");
                    if (props != null) for (int j = 0; j < props.length(); j++) {
                        JSONObject p = props.optJSONObject(j);
                        if (p == null) continue;
                        String pn = seg(p.optString("type"));
                        int piid = p.optInt("iid", -1);
                        if ("battery-level".equals(pn) && s.batteryS < 0 && (pass == 1 || "battery".equals(sn))) {
                            s.batteryS = siid; s.batteryP = piid;
                        }
                        if ("status".equals(pn) && s.statusS < 0 && (pass == 1 ? sn.contains("vacuum") || sn.contains("cleaner") : "robot-cleaner".equals(sn))) {
                            s.statusS = siid; s.statusP = piid;
                            JSONArray vl = p.optJSONArray("value-list");
                            if (vl != null) for (int k = 0; k < vl.length(); k++) {
                                JSONObject e = vl.optJSONObject(k);
                                if (e != null) s.statusNames.put(e.optInt("value"), e.optString("description"));
                            }
                        }
                    }
                    if (acts != null) for (int j = 0; j < acts.length(); j++) {
                        JSONObject a = acts.optJSONObject(j);
                        if (a == null) continue;
                        String an = seg(a.optString("type"));
                        int aiid = a.optInt("iid", -1);
                        boolean pref = pass == 1 || "robot-cleaner".equals(sn) || "battery".equals(sn);
                        if ("start-sweep".equals(an) && s.startS < 0 && pref) { s.startS = siid; s.startA = aiid; }
                        if ("stop-sweeping".equals(an) && s.stopS < 0 && pref) { s.stopS = siid; s.stopA = aiid; }
                        if ("pause-sweeping".equals(an) && s.pauseS < 0 && pref) { s.pauseS = siid; s.pauseA = aiid; }
                        if ("start-charge".equals(an) && s.dockS < 0 && pref) { s.dockS = siid; s.dockA = aiid; }
                    }
                }
            }
            return s;
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("sS", statusS).put("sP", statusP).put("bS", batteryS).put("bP", batteryP)
                    .put("aS", startS).put("aA", startA).put("tS", stopS).put("tA", stopA).put("dS", dockS).put("dA", dockA).put("pS", pauseS).put("pA", pauseA);
            JSONObject n = new JSONObject();
            for (Map.Entry<Integer, String> e : statusNames.entrySet()) n.put(String.valueOf(e.getKey()), e.getValue());
            o.put("names", n).put("name", name);
            return o;
        }

        /** Null for a spec cached before the pause action existed: the caller fetches it again. */
        static Spec fromJson(JSONObject o) {
            if (!o.has("pS")) return null;
            Spec s = new Spec();
            s.statusS = o.optInt("sS", -1); s.statusP = o.optInt("sP", -1);
            s.batteryS = o.optInt("bS", -1); s.batteryP = o.optInt("bP", -1);
            s.startS = o.optInt("aS", -1); s.startA = o.optInt("aA", -1);
            s.stopS = o.optInt("tS", -1); s.stopA = o.optInt("tA", -1);
            s.dockS = o.optInt("dS", -1); s.dockA = o.optInt("dA", -1);
            s.pauseS = o.optInt("pS", -1); s.pauseA = o.optInt("pA", -1);
            s.name = o.optString("name");
            JSONObject n = o.optJSONObject("names");
            if (n != null) for (java.util.Iterator<String> it = n.keys(); it.hasNext(); ) {
                String k = it.next();
                try { s.statusNames.put(Integer.parseInt(k), n.optString(k)); } catch (NumberFormatException ignored) { }
            }
            return s;
        }

        /** The status line: a Hebrew word for the usual states, else the spec's own description, else the number. */
        String statusText(int value) {
            String d = statusNames.get(value);
            if (d == null) return "מצב " + value;
            return hebrewStatus(d);
        }
    }

    /** Hebrew for the common vacuum state names; anything else is shown as the spec words it. */
    static String hebrewStatus(String d) {
        String s = d.toLowerCase(Locale.ROOT).replace('-', ' ').replace('_', ' ');
        if (s.contains("go") && s.contains("charg") || s.contains("return") || s.contains("back")) return "חוזר לתחנה";
        if (s.contains("complete") || s.contains("full")) return "טעון";
        if (s.contains("charg")) return "בטעינה";
        if (s.contains("pause")) return "מושהה";
        if (s.contains("mop")) return "שוטף";
        if (s.contains("sweep") || s.contains("clean") || s.contains("vacuum")) return "מנקה";
        if (s.contains("idle") || s.contains("stand")) return "ממתין";
        if (s.contains("dock")) return "בתחנה";
        if (s.contains("error") || s.contains("fault")) return "תקלה";
        if (s.contains("sleep")) return "במצב שינה";
        return d;
    }

    /** What the main button does: 0 = start, 1 = cleaning (stop), 2 = paused (continue). From the Hebrew status line. */
    static int phase(String status) {
        if ("מנקה".equals(status) || "שוטף".equals(status)) return 1;
        if ("מושהה".equals(status)) return 2;
        return 0;
    }

    /**
     * The phase with what we just did: after "stop" the robot may report idle (a model without pause-sweeping), and after
     * "start" it may still report the old state for a few seconds. expected: -1 none, 1 cleaning (valid for 25 s), 2 paused
     * (kept while the status reads idle or paused).
     */
    static int phase(String status, int expected, long ageMs) {
        int base = phase(status);
        if (expected == 2 && base == 0 && "ממתין".equals(status)) return 2;
        if (expected == 1 && base == 0 && ageMs < 25000) return 1;
        return base;
    }

    // ---- HTTP ----

    private static final class HttpStatus extends Exception {
        final int status;

        HttpStatus(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }

    private static String http(String method, String url, Map<String, String> headers, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        if (body != null) {
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : readAll(in);
        if (status >= 400) {
            // Xiaomi often explains an error in the body; a 401 still has to reach the caller as such.
            if (status == 401) throw new HttpStatus(401);
            try {
                JSONObject o = new JSONObject(text);
                throw new ApiException(String.valueOf(o.optInt("code", status)), o.optString("message", "HTTP " + status), false);
            } catch (org.json.JSONException ignored) {
                throw new HttpStatus(status);
            }
        }
        return text;
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream is = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }
}
