package com.elchanan.smarthome;

import org.json.JSONObject;

/** Pure-logic tests of the Xiaomi (MIoT) client: login URL, state, redirect parsing, regions, spec lookup by name. */
public class MiotTest {
    static int failed;

    static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL: " + what);
        }
    }

    static final String SPEC = "{\"type\":\"urn:miot-spec-v2:device:vacuum:0000A006:demo-v1:1\",\"description\":\"Robot Cleaner\",\"services\":["
            + "{\"iid\":1,\"type\":\"urn:miot-spec-v2:service:device-information:00007801:demo-v1:1\",\"description\":\"Device Information\","
            + "\"properties\":[{\"iid\":3,\"type\":\"urn:miot-spec-v2:property:model:00000003:demo-v1:1\",\"description\":\"Model\"}]},"
            + "{\"iid\":2,\"type\":\"urn:miot-spec-v2:service:robot-cleaner:00007810:demo-v1:1\",\"description\":\"Robot Cleaner\","
            + "\"properties\":[{\"iid\":1,\"type\":\"urn:miot-spec-v2:property:status:00000007:demo-v1:1\",\"description\":\"Status\","
            + "\"value-list\":[{\"value\":1,\"description\":\"Sweeping\"},{\"value\":2,\"description\":\"Idle\"},{\"value\":3,\"description\":\"Paused\"},"
            + "{\"value\":5,\"description\":\"Go Charging\"},{\"value\":6,\"description\":\"Charging\"},{\"value\":9,\"description\":\"Mopping\"},{\"value\":12,\"description\":\"Dust Collecting\"}]}],"
            + "\"actions\":[{\"iid\":1,\"type\":\"urn:miot-spec-v2:action:start-sweep:00002804:demo-v1:1\",\"description\":\"Start Sweep\"},"
            + "{\"iid\":2,\"type\":\"urn:miot-spec-v2:action:stop-sweeping:00002805:demo-v1:1\",\"description\":\"Stop Sweeping\"}]},"
            + "{\"iid\":3,\"type\":\"urn:miot-spec-v2:service:battery:00007805:demo-v1:1\",\"description\":\"Battery\","
            + "\"properties\":[{\"iid\":1,\"type\":\"urn:miot-spec-v2:property:battery-level:00000014:demo-v1:1\",\"description\":\"Battery Level\"}],"
            + "\"actions\":[{\"iid\":1,\"type\":\"urn:miot-spec-v2:action:start-charge:00002802:demo-v1:1\",\"description\":\"Start Charge\"}]}]}";

    public static void main(String[] args) throws Exception {
        // regions and hosts
        check("ha.api.io.mi.com".equals(MiotClient.host("cn")), "cn host");
        check("de.ha.api.io.mi.com".equals(MiotClient.host("de")), "de host");
        check("sg.ha.api.io.mi.com".equals(MiotClient.host("sg")), "sg host");
        check("de".equals(MiotClient.validRegion("xx")) && "sg".equals(MiotClient.validRegion("sg")), "region fallback");

        // device id and state
        String id = MiotClient.newDeviceId();
        check(id.startsWith("ha.") && id.length() == 35, "device id shape " + id);
        check(!id.equals(MiotClient.newDeviceId()), "device ids differ");
        check(MiotClient.state("ha.abc").length() == 40 && MiotClient.state("ha.abc").equals(MiotClient.state("ha.abc")), "state is sha1 hex and stable");

        // login url
        String u = MiotClient.authUrl("ha.abc");
        check(u.startsWith("https://account.xiaomi.com/oauth2/authorize?"), "auth host");
        check(u.contains("client_id=2882303761520251711") && u.contains("response_type=code"), "auth client and type");
        check(u.contains("redirect_uri=http%3A%2F%2Fhomeassistant.local%3A8123"), "auth redirect encoded");
        check(u.contains("device_id=ha.abc") && u.contains("state=" + MiotClient.state("ha.abc")), "auth device and state");

        // redirect parsing
        String good = "http://homeassistant.local:8123/?code=CODE123&state=" + MiotClient.state("ha.abc");
        check("CODE123".equals(MiotClient.extractCode(good, "ha.abc")), "code from redirect");
        check(MiotClient.extractCode("https://account.xiaomi.com/pass/serviceLogin", "ha.abc") == null, "other urls are not the redirect");
        for (String bad : new String[]{
                "http://homeassistant.local:8123/?code=C&state=wrong",
                "http://homeassistant.local:8123/?code=C",
                "http://homeassistant.local:8123/?state=" + MiotClient.state("ha.abc"),
                "http://homeassistant.local:8123/?error=access_denied&state=" + MiotClient.state("ha.abc")}) {
            boolean threw = false;
            try {
                MiotClient.extractCode(bad, "ha.abc");
            } catch (MiotClient.ApiException e) {
                threw = true;
            }
            check(threw, "redirect rejected: " + bad);
        }

        // reply parsing
        check(MiotClient.result("{\"code\":0,\"result\":{\"a\":1}}").getInt("a") == 1, "result of code 0");
        try {
            MiotClient.result("{\"code\":-704,\"message\":\"no\"}");
            check(false, "nonzero code throws");
        } catch (MiotClient.ApiException e) {
            check("-704".equals(e.code), "nonzero code kept");
        }

        // spec lookup by name
        MiotClient.Spec s = MiotClient.Spec.parse(new JSONObject(SPEC));
        check(s.statusS == 2 && s.statusP == 1, "status ids");
        check(s.batteryS == 3 && s.batteryP == 1, "battery ids");
        check(s.startS == 2 && s.startA == 1, "start ids");
        check(s.stopS == 2 && s.stopA == 2, "stop ids");
        check(s.dockS == 3 && s.dockA == 1, "dock ids");
        check(s.usable() && s.missing().isEmpty(), "usable, nothing missing");
        check("מנקה".equals(s.statusText(1)) && "ממתין".equals(s.statusText(2)) && "מושהה".equals(s.statusText(3)), "status words 1");
        check("חוזר לתחנה".equals(s.statusText(5)) && "בטעינה".equals(s.statusText(6)) && "שוטף".equals(s.statusText(9)), "status words 2");
        check("Dust Collecting".equals(s.statusText(12)), "unknown description stays as the spec words it");
        check("מצב 77".equals(s.statusText(77)), "unknown value");
        check("טעון".equals(MiotClient.hebrewStatus("Charging Completed")), "charging completed");

        // a spec that lacks things, and a model that keeps battery elsewhere
        MiotClient.Spec none = MiotClient.Spec.parse(new JSONObject("{\"services\":[{\"iid\":2,\"type\":\"urn:miot-spec-v2:service:other:0:x:1\",\"properties\":[]}]}"));
        check(!none.usable() && none.missing().size() == 4, "empty spec lacks everything: " + none.missing());
        String moved = SPEC.replace("service:battery:", "service:power:");
        MiotClient.Spec m = MiotClient.Spec.parse(new JSONObject(moved));
        check(m.hasBattery() && m.canDock() && m.batteryS == 3, "battery found in another service by its name");
        String noDock = SPEC.replace("start-charge", "something-else");
        MiotClient.Spec nd = MiotClient.Spec.parse(new JSONObject(noDock));
        check(!nd.canDock() && nd.canStop() && nd.usable(), "stop-sweeping is the fallback for the second button");
        // description text is never used for matching
        String fake = SPEC.replace("\"description\":\"Start Sweep\"", "\"description\":\"start-charge\"").replace("start-sweep", "xxx");
        check(!MiotClient.Spec.parse(new JSONObject(fake)).canStart(), "matches the type name, not the description");

        // cache round trip
        MiotClient.Spec back = MiotClient.Spec.fromJson(s.toJson());
        check(back.batteryS == 3 && back.dockA == 1 && back.startA == 1 && back.statusNames.size() == 7, "spec json round trip");

        check(MiotClient.phase("מנקה") == 1 && MiotClient.phase("שוטף") == 1 && MiotClient.phase("מושהה") == 2
                && MiotClient.phase("בטעינה") == 0 && MiotClient.phase("") == 0, "phase from status");
        check(MiotClient.phase("ממתין", 2, 999999) == 2 && MiotClient.phase("ממתין", -1, 0) == 0
                && MiotClient.phase("בטעינה", 1, 5000) == 1 && MiotClient.phase("בטעינה", 1, 60000) == 0
                && MiotClient.phase("מנקה", 2, 0) == 1, "phase with the expected state");
        check("מושהה".equals(MiotClient.hebrewStatus("Mopping Paused")), "paused wins over mopping");
        check("מושהה".equals(MiotClient.hebrewStatus("Cleaning Paused")), "paused wins over cleaning");
        check(MiotClient.Spec.fromJson(new JSONObject("{\"sS\":2,\"sP\":1}")) == null, "old cache without pause keys is dropped");
        String withPause = SPEC.replace("stop-sweeping", "pause-sweeping");
        MiotClient.Spec wp = MiotClient.Spec.parse(new JSONObject(withPause));
        check(wp.canPause() && wp.canHalt() && !wp.canStop(), "pause-sweeping found");
        check(s.canHalt() && !s.canPause(), "stop-sweeping is the fallback for the red button");

        // vacuum filter
        MiotClient.Dev d = new MiotClient.Dev();
        d.specType = "urn:miot-spec-v2:device:vacuum:0000A006:xiaomi-x:1";
        check(MiotClient.isVacuum(d), "vacuum by spec type");
        d.specType = "urn:miot-spec-v2:device:light:0000A001:x:1";
        d.model = "xiaomi.vacuum.abc";
        check(MiotClient.isVacuum(d), "vacuum by model");
        d.model = "yeelink.light.x";
        check(!MiotClient.isVacuum(d), "a light is not a vacuum");

        // gethome: a device in a room is listed only in the room's dids
        JSONObject homes = new JSONObject("{\"homelist\":[{\"id\":\"1\",\"dids\":[\"a\"],\"roomlist\":["
                + "{\"id\":\"r1\",\"dids\":[\"vac\",\"b\"]},{\"id\":\"r2\",\"dids\":[]},{\"id\":\"r3\"}]}],"
                + "\"share_home_list\":[{\"id\":\"2\",\"roomlist\":[{\"dids\":[\"s\",\"a\"]}]}]}");
        java.util.List<String> ids = MiotClient.homeDids(homes);
        check(ids.equals(java.util.Arrays.asList("a", "vac", "b", "s")), "home and room dids, shared homes, no repeats: " + ids);
        check(MiotClient.homeDids(new JSONObject("{\"homelist\":[{\"id\":\"1\"}]}")).isEmpty(), "a home without devices");
        String sum = MiotClient.homeSummary(homes);
        check(sum.equals("2 בתים, 4 חדרים, 4 מזהי מכשירים"), "home summary counts only: " + sum);

        if (failed > 0) {
            System.out.println(failed + " failed");
            System.exit(1);
        }
        System.out.println("MiotTest ok");
    }
}
