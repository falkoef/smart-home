package com.elchanan.smarthome;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Minimal client for the Tuya Cloud (IoT Platform) OpenAPI.
 * Signing: https://developer.tuya.com/en/docs/iot/new-singnature
 * All methods block: call them off the main thread.
 */
public class TuyaClient {

    public static class ApiException extends Exception {
        public final String code;
        public ApiException(String code, String msg) {
            super(msg);
            this.code = code;
        }
    }

    /** Device id -> room name, plus the rooms in the order the Tuya app has them. */
    public static class Rooms {
        public final Map<String, String> byDevice = new LinkedHashMap<>();
        public final List<String> order = new ArrayList<>();
    }

    private static final String EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    private final String base;
    private final String clientId;
    private final String secret;
    private String token;
    private long tokenExpiresAt;

    public TuyaClient(String base, String clientId, String secret) {
        this.base = base;
        this.clientId = clientId.trim();
        this.secret = secret.trim();
    }

    // ---- API ----

    /** Gets (or reuses) an access token. Also a cheap way to check the credentials. */
    public synchronized String token() throws Exception {
        if (token != null && System.currentTimeMillis() < tokenExpiresAt) return token;
        JSONObject r = (JSONObject) request("GET", "/v1.0/token?grant_type=1", null, null);
        token = r.getString("access_token");
        long ttl = r.optLong("expire_time", 7200);
        tokenExpiresAt = System.currentTimeMillis() + Math.max(60, ttl - 120) * 1000L;
        return token;
    }

    /** Every device of the Smart Life accounts linked to the cloud project. */
    public List<Device> listDevices() throws Exception {
        List<Device> out = new ArrayList<>();
        String lastRowKey = null;
        for (int page = 0; page < 20; page++) {
            String path = "/v1.0/iot-01/associated-users/devices?size=100";
            if (lastRowKey != null) path += "&last_row_key=" + lastRowKey;
            JSONObject r = (JSONObject) call("GET", path, null);
            JSONArray a = r.optJSONArray("devices");
            if (a != null) for (int i = 0; i < a.length(); i++) out.add(Device.parse(a.getJSONObject(i)));
            lastRowKey = r.optString("last_row_key", "");
            if (!r.optBoolean("has_more") || lastRowKey.isEmpty()) break;
        }
        return out;
    }

    public Device getDevice(String id) throws Exception {
        return Device.parse((JSONObject) call("GET", "/v1.0/devices/" + id, null));
    }

    public void sendCommand(String deviceId, String code, Object value) throws Exception {
        JSONObject cmd = new JSONObject().put("code", code).put("value", value);
        JSONObject body = new JSONObject().put("commands", new JSONArray().put(cmd));
        call("POST", "/v1.0/devices/" + deviceId + "/commands", body.toString());
    }

    /** Last state Tuya has for an IR air conditioner (power/mode/temp/wind; the unit itself cannot report back). */
    public JSONObject acStatus(String hubId, String remoteId) throws Exception {
        return (JSONObject) call("GET", "/v2.0/infrareds/" + hubId + "/remotes/" + remoteId + "/ac/status", null);
    }

    /** Sends the whole AC state as one IR command; when switching off only the power is sent. */
    public void acSend(String hubId, String remoteId, boolean power, int mode, int temp, int wind) throws Exception {
        JSONObject body = new JSONObject().put("power", power ? 1 : 0);
        if (power) body.put("mode", mode).put("temp", temp).put("wind", wind);
        call("POST", "/v2.0/infrareds/" + hubId + "/air-conditioners/" + remoteId + "/scenes/command", body.toString());
    }

    /**
     * Per-gang names the user set in Smart Life (code -> name), best effort. The endpoint/field is
     * not confirmed for every device type, so callers must treat any failure or empty result as "unknown".
     */
    public Map<String, String> gangNames(String deviceId) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        JSONArray props = asArray(call("GET", "/v2.0/cloud/thing/" + deviceId + "/shadow/properties", null), "properties");
        for (int i = 0; i < props.length(); i++) {
            JSONObject o = props.optJSONObject(i);
            if (o == null) continue;
            String code = o.optString("code"), name = o.optString("custom_name");
            if (code.startsWith("switch") && !name.trim().isEmpty()) out.put(code, name.trim());
        }
        return out;
    }

    /**
     * Decimal scale per status code (e.g. temperature 1 = tenths of a degree), from the device
     * specification. Best effort: callers fall back to defaults when this fails.
     */
    public Map<String, Integer> statusScales(String deviceId) throws Exception {
        Map<String, Integer> out = new LinkedHashMap<>();
        Object r = call("GET", "/v1.0/devices/" + deviceId + "/specifications", null);
        JSONArray st = ((JSONObject) r).optJSONArray("status");
        if (st == null) return out;
        for (int i = 0; i < st.length(); i++) {
            JSONObject o = st.optJSONObject(i);
            if (o == null) continue;
            try {
                JSONObject v = new JSONObject(o.optString("values", "{}"));
                if (v.has("scale")) out.put(o.optString("code"), v.getInt("scale"));
            } catch (Exception ignored) {
                // values is not JSON for enums/bools
            }
        }
        return out;
    }

    // ---- automations (spike; Tuya "Scene Automation" API, v1.x paths) ----

    /** Home ids of the given app-account uids. */
    public List<Long> homeIds(Set<String> uids) throws Exception {
        List<Long> out = new ArrayList<>();
        for (String uid : uids) {
            if (uid == null || uid.isEmpty()) continue;
            JSONArray homes = asArray(call("GET", "/v1.0/users/" + uid + "/homes", null), "homes");
            for (int h = 0; h < homes.length(); h++) {
                long id = homes.getJSONObject(h).optLong("home_id");
                if (id != 0 && !out.contains(id)) out.add(id);
            }
        }
        return out;
    }

    /** The home's automations (id, name, enabled, ...). Tap-to-run scenes are a separate list. */
    public JSONArray listAutomations(long homeId) throws Exception {
        return asArray(call("GET", "/v1.1/homes/" + homeId + "/automations", null), "automations");
    }

    public JSONObject getAutomation(long homeId, String id) throws Exception {
        return (JSONObject) call("GET", "/v1.0/homes/" + homeId + "/automations/" + id, null);
    }

    /** Replaces the automation with the given body (name, background, conditions, actions, match_type, ...). */
    public void updateAutomation(long homeId, String id, JSONObject body) throws Exception {
        call("PUT", "/v1.0/homes/" + homeId + "/automations/" + id, body.toString());
    }

    /** Creates an automation; returns its id ("" if Tuya answered with something that is not an id). */
    public String createAutomation(long homeId, JSONObject body) throws Exception {
        Object r = call("POST", "/v1.0/homes/" + homeId + "/automations", body.toString());
        if (r instanceof JSONObject) {
            JSONObject o = (JSONObject) r;
            return o.optString("automation_id", o.optString("id", ""));
        }
        String id = r == null ? "" : String.valueOf(r);
        return "true".equals(id) || "false".equals(id) || "null".equals(id) ? "" : id;
    }

    public void deleteAutomation(long homeId, String id) throws Exception {
        call("DELETE", "/v1.0/homes/" + homeId + "/automations/" + id, null);
    }

    public void setAutomationEnabled(long homeId, String id, boolean enabled) throws Exception {
        call("PUT", "/v1.0/homes/" + homeId + "/automations/" + id + "/actions/" + (enabled ? "enable" : "disable"), null);
    }

    /** Homes -> rooms -> devices, for the given app-account uids. */
    public Rooms loadRooms(Set<String> uids) throws Exception {
        Rooms rooms = new Rooms();
        for (String uid : uids) {
            if (uid == null || uid.isEmpty()) continue;
            JSONArray homes = asArray(call("GET", "/v1.0/users/" + uid + "/homes", null), "homes");
            for (int h = 0; h < homes.length(); h++) {
                long homeId = homes.getJSONObject(h).optLong("home_id");
                JSONArray rs = asArray(call("GET", "/v1.0/homes/" + homeId + "/rooms", null), "rooms");
                for (int i = 0; i < rs.length(); i++) {
                    JSONObject room = rs.getJSONObject(i);
                    String name = room.optString("name");
                    if (!rooms.order.contains(name)) rooms.order.add(name);
                    JSONArray ds = asArray(call("GET", "/v1.0/homes/" + homeId + "/rooms/"
                            + room.optLong("room_id") + "/devices", null), "devices");
                    for (int j = 0; j < ds.length(); j++) {
                        String id = ds.getJSONObject(j).optString("id");
                        if (!id.isEmpty()) rooms.byDevice.put(id, name);
                    }
                }
            }
        }
        return rooms;
    }

    // ---- transport ----

    /** Authenticated call; renews the token once if Tuya says it expired. */
    private Object call(String method, String path, String body) throws Exception {
        try {
            return request(method, path, body, token());
        } catch (ApiException e) {
            if (!"1010".equals(e.code) && !"1011".equals(e.code) && !"1012".equals(e.code)) throw e;
            synchronized (this) { token = null; }
            return request(method, path, body, token());
        }
    }

    private Object request(String method, String path, String body, String accessToken) throws Exception {
        String url = canonical(path);
        String t = String.valueOf(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString();
        String contentHash = body == null ? EMPTY_SHA256 : sha256(body);
        String stringToSign = method + "\n" + contentHash + "\n" + "\n" + url;
        String sign = hmac(clientId + (accessToken == null ? "" : accessToken) + t + nonce + stringToSign);

        HttpURLConnection c = (HttpURLConnection) new URL(base + url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestMethod(method);
            c.setRequestProperty("client_id", clientId);
            c.setRequestProperty("t", t);
            c.setRequestProperty("nonce", nonce);
            c.setRequestProperty("sign_method", "HMAC-SHA256");
            c.setRequestProperty("sign", sign);
            if (accessToken != null) c.setRequestProperty("access_token", accessToken);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
            }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            if (text.isEmpty()) throw new ApiException("http" + status, "HTTP " + status);
            JSONObject json = new JSONObject(text);
            if (!json.optBoolean("success")) {
                throw new ApiException(json.optString("code", "?"), json.optString("msg", "unknown error"));
            }
            return json.opt("result");
        } finally {
            c.disconnect();
        }
    }

    /** Tuya signs the path with its query parameters sorted by name. */
    static String canonical(String path) {
        int q = path.indexOf('?');
        if (q < 0) return path;
        String[] params = path.substring(q + 1).split("&");
        Arrays.sort(params, (a, b) -> key(a).compareTo(key(b)));
        return path.substring(0, q) + "?" + String.join("&", params);
    }

    private static String key(String param) {
        int eq = param.indexOf('=');
        return eq < 0 ? param : param.substring(0, eq);
    }

    private static JSONArray asArray(Object result, String field) {
        if (result instanceof JSONArray) return (JSONArray) result;
        if (result instanceof JSONObject) {
            JSONArray a = ((JSONObject) result).optJSONArray(field);
            if (a != null) return a;
        }
        return new JSONArray();
    }

    private String hmac(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return hex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8))).toUpperCase(Locale.ROOT);
    }

    private static String sha256(String data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
    }
}
