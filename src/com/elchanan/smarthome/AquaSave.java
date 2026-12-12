package com.elchanan.smarthome;

import org.json.JSONObject;

/**
 * Falquarium progress, kept in its own prefs file (`smarthome_game`), apart from the dashboard settings:
 * the chosen mode, how many levels are open in each mode, and the level in progress. Plain Java.
 * A broken or unknown file gives a fresh start, never a crash.
 */
final class AquaSave {
    static final String PREFS = "smarthome_game";
    static final String KEY = "save";
    static final int V = 1;

    boolean challenge;
    final int[] unlocked = {1, 1};   // levels open, calm and challenge (at least the first)
    JSONObject game;                 // AquaSim.toJson() of the level in progress, or null

    int unlocked() { return unlocked[challenge ? 1 : 0]; }

    /** A level was won: the next one opens. */
    void won(int level) {
        int m = challenge ? 1 : 0;
        unlocked[m] = Math.max(unlocked[m], Math.min(AquaSim.LEVELS.length, level + 2));
    }

    String toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("v", V).put("challenge", challenge).put("calmOpen", unlocked[0]).put("hardOpen", unlocked[1]);
            if (game != null) o.put("game", game);
        } catch (org.json.JSONException ignored) {
        }
        return o.toString();
    }

    static AquaSave parse(String s) {
        AquaSave a = new AquaSave();
        if (s == null || s.isEmpty()) return a;
        try {
            JSONObject o = new JSONObject(s);
            if (o.optInt("v", 0) != V) return a;
            a.challenge = o.optBoolean("challenge", false);
            a.unlocked[0] = clampOpen(o.optInt("calmOpen", 1));
            a.unlocked[1] = clampOpen(o.optInt("hardOpen", 1));
            a.game = o.optJSONObject("game");
        } catch (Exception e) {
            return new AquaSave();
        }
        return a;
    }

    private static int clampOpen(int n) {
        return Math.max(1, Math.min(AquaSim.LEVELS.length, n));
    }
}
