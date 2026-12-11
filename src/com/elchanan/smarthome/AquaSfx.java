package com.elchanan.smarthome;

/**
 * Falquarium sound effects, synthesized in code (no recorded samples): mono 16-bit PCM.
 * Plain Java, so the video test mixes the same sounds the tablet plays.
 */
final class AquaSfx {
    static final int RATE = 22050;
    static final int DROP = 0, EAT = 1, GROW = 2, COIN = 3, PICK = 4, BUY = 5, ALARM = 6, HIT = 7, FLEE = 8, DIE = 9,
            LAND = 10, SPLASH = 11, DENY = 12, CHOMP = 13, START = 14, DEPOSIT = 15, WIN = 16, LOSE = 17, CORAL = 18,
            SWIRL = 19, CLICK = 20, SICK = 21;
    static final int COUNT = 22;

    private AquaSfx() {}

    /** The sound for an AquaSim event kind (the numbers match), or -1. */
    static int forEvent(int ev) {
        if (ev == AquaSim.EV_SICK) return SICK;
        if (ev == AquaSim.EV_GIFT || ev == AquaSim.EV_HELPER) return BUY;
        if (ev == AquaSim.EV_FEAST) return CHOMP;
        if (ev == AquaSim.EV_BIRTH || ev == AquaSim.EV_HEAL) return GROW;
        if (ev == AquaSim.EV_PUFF) return SPLASH;
        if (ev == AquaSim.EV_INTEREST) return PICK;
        if (ev == AquaSim.EV_INK) return HIT;
        return ev >= 0 && ev <= 19 && ev != 14 ? ev : -1;
    }

    static short[] pcm(int kind) {
        switch (kind) {
            case DROP: return render(0.16f, (t, d) -> sweep(t, 900, 300, d) * env(t, d, 0.004f, 0.10f) * 0.45f);
            case EAT: return render(0.12f, (t, d) -> (sq(t * 520) * 0.3f + sin(t * 1040)) * env(t, d, 0.002f, 0.06f) * 0.35f);
            case GROW: return arp(new float[]{523.25f, 659.25f, 783.99f, 1046.5f}, 0.07f, 0.28f, 0.4f);
            case COIN: return render(0.09f, (t, d) -> sin(t * 1800) * env(t, d, 0.001f, 0.05f) * 0.18f);
            case PICK: return render(0.32f, (t, d) -> {
                float a = t < 0.06f ? 1318.5f : 1975.5f;   // two-tone chime
                return (sin(t * a) + 0.35f * sin(t * a * 2.01f)) * env(t, d, 0.002f, 0.22f) * 0.38f;
            });
            case BUY: return arp(new float[]{392f, 523.25f, 659.25f, 783.99f, 1046.5f}, 0.055f, 0.35f, 0.4f);
            case ALARM: return render(0.9f, (t, d) -> {
                float f = (int) (t * 6) % 2 == 0 ? 440f : 330f;
                return (sq(t * f) * 0.5f + sin(t * f * 0.5f) * 0.5f) * env(t, d, 0.01f, 0.3f) * 0.3f;
            });
            case HIT: return render(0.18f, (t, d) -> (sweep(t, 180, 60, d) + noise(t) * 0.5f) * env(t, d, 0.001f, 0.12f) * 0.6f);
            case FLEE: return render(0.8f, (t, d) -> (noise(t) * 0.5f + sweep(t, 700, 90, d) * 0.6f) * env(t, d, 0.01f, 0.6f) * 0.45f);
            case DIE: return render(0.6f, (t, d) -> sweep(t, 500, 180, d) * env(t, d, 0.02f, 0.45f) * 0.3f);
            case LAND: return render(0.08f, (t, d) -> sin(t * 900) * env(t, d, 0.001f, 0.05f) * 0.12f);
            case SPLASH: return render(0.45f, (t, d) -> (noise(t) * 0.6f + sweep(t, 1200, 200, d) * 0.4f) * env(t, d, 0.005f, 0.35f) * 0.4f);
            case DENY: return render(0.16f, (t, d) -> sq(t * 160) * env(t, d, 0.002f, 0.1f) * 0.2f);
            case CHOMP: return render(0.3f, (t, d) -> (sweep(t, 260, 70, d) + noise(t) * 0.7f) * env(t, d, 0.002f, 0.22f) * 0.55f);
            case DEPOSIT: return render(0.4f, (t, d) -> {   // a little cascade of coins into wood
                float k = (int) (t * 22) % 2 == 0 ? 1f : 0.6f;
                return (sin(t * (1600 + 400 * (float) Math.sin(t * 40))) * 0.5f * k + noise(t) * 0.15f) * env(t, d, 0.002f, 0.3f) * 0.3f;
            });
            case WIN: return arp(new float[]{523.25f, 659.25f, 783.99f, 1046.5f, 783.99f, 1046.5f, 1318.5f}, 0.11f, 0.9f, 0.42f);
            case LOSE: return arp(new float[]{392f, 349.23f, 311.13f, 261.63f}, 0.22f, 0.8f, 0.35f);
            case CORAL: return render(0.5f, (t, d) -> (sweep(t, 300, 900, d) * 0.6f + sin(t * 1200) * 0.2f) * env(t, d, 0.02f, 0.4f) * 0.3f);
            case SWIRL: return render(0.3f, (t, d) -> (noise(t) * 0.4f + sweep(t, 1400, 500, d) * 0.4f) * env(t, d, 0.005f, 0.2f) * 0.3f);
            case SICK: return render(0.7f, (t, d) -> {   // two soft falling notes: "something is wrong"
                float f = t < 0.3f ? 440f : 370f;
                float e = t < 0.3f ? env(t, 0.3f, 0.01f, 0.25f) : env(t - 0.3f, 0.4f, 0.01f, 0.35f);
                return (sin(t * f) + sin(t * f * 2f) * 0.2f) * e * 0.22f;
            });
            case CLICK: return render(0.05f, (t, d) -> sin(t * 1400) * env(t, d, 0.001f, 0.03f) * 0.25f);
            case START: return arp(new float[]{261.63f, 392f, 523.25f, 659.25f, 783.99f}, 0.09f, 0.6f, 0.35f);
            default: return new short[0];
        }
    }

    private interface Wave { float at(float t, float dur); }

    private static short[] render(float dur, Wave w) {
        int n = (int) (dur * RATE);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) out[i] = clip(w.at(i / (float) RATE, dur));
        return out;
    }

    /** Notes one after the other, each ringing on (a soft bell). */
    private static short[] arp(float[] notes, float gap, float ring, float gain) {
        float dur = gap * notes.length + ring;
        int n = (int) (dur * RATE);
        float[] mix = new float[n];
        for (int k = 0; k < notes.length; k++) {
            int s0 = (int) (k * gap * RATE);
            for (int i = s0; i < n; i++) {
                float t = (i - s0) / (float) RATE;
                mix[i] += (sin(t * notes[k]) + 0.3f * sin(t * notes[k] * 2f)) * env(t, ring + gap, 0.003f, ring) * gain / 1.6f;
            }
        }
        short[] out = new short[n];
        for (int i = 0; i < n; i++) out[i] = clip(mix[i]);
        return out;
    }

    private static float sin(float cycles) { return (float) Math.sin(cycles * 2 * Math.PI); }
    private static float sq(float cycles) { return (cycles - (float) Math.floor(cycles)) < 0.5f ? 1f : -1f; }
    /** Frequency glide from f0 to f1 over the sound. */
    private static float sweep(float t, float f0, float f1, float dur) {
        float k = (f1 - f0) / dur;
        return sin(f0 * t + 0.5f * k * t * t);
    }
    /** Repeatable noise (a hash of the sample time), so every render is the same. */
    private static float noise(float t) {
        int x = (int) (t * RATE) * 374761393;
        x = (x ^ (x >>> 13)) * 1274126177;
        return ((x ^ (x >>> 16)) & 0xffff) / 32768f - 1f;
    }
    private static float env(float t, float dur, float attack, float decay) {
        float a = t < attack ? t / attack : 1f;
        float d = (float) Math.exp(-Math.max(0f, t - attack) / Math.max(0.001f, decay / 3f));
        float tail = t > dur - 0.01f ? Math.max(0f, (dur - t) / 0.01f) : 1f;
        return a * d * tail;
    }
    private static short clip(float v) {
        if (v > 1f) v = 1f;
        if (v < -1f) v = -1f;
        return (short) (v * 32000);
    }

    /** Mixes `kinds` at `atSec` into a mono buffer of `seconds` (the video soundtrack). */
    static short[] mix(int[] kinds, float[] atSec, float seconds) {
        int n = (int) (seconds * RATE);
        float[] m = new float[n];
        short[][] cache = new short[COUNT][];
        for (int k = 0; k < kinds.length; k++) {
            int kind = kinds[k];
            if (kind < 0 || kind >= COUNT) continue;
            if (cache[kind] == null) cache[kind] = pcm(kind);
            short[] s = cache[kind];
            int s0 = (int) (atSec[k] * RATE);
            for (int i = 0; i < s.length && s0 + i < n; i++) if (s0 + i >= 0) m[s0 + i] += s[i] / 32000f;
        }
        short[] out = new short[n];
        for (int i = 0; i < n; i++) out[i] = clip((float) Math.tanh(m[i]));
        return out;
    }

    /** A 16-bit mono WAV file. */
    static byte[] wav(short[] pcm) {
        int data = pcm.length * 2;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(44 + data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + data).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
                .putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2).putShort((short) 2).putShort((short) 16)
                .put(new byte[]{'d', 'a', 't', 'a'}).putInt(data);
        for (short s : pcm) b.putShort(s);
        return b.array();
    }
}
