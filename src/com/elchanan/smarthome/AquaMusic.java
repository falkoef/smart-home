package com.elchanan.smarthome;

import java.util.Random;

/**
 * Falquarium background music: an original, gentle loop composed in code (no recordings). Soft pad chords
 * and a slow plucked melody that wanders over a pentatonic scale from a fixed seed, so it is the same every
 * time. Mono 16-bit PCM at AquaSfx.RATE; the end joins the start without a click (tails wrap around).
 * Quiet on purpose: it sits well under the effects. Plain Java, so the video test can mix it.
 */
final class AquaMusic {
    static final float BPM = 76f;
    static final int BARS = 8;
    /** Peak level of the loop (full scale is 1). */
    static final float PEAK = 0.16f;

    private AquaMusic() {}

    /** Seconds in one loop. */
    static float seconds() {
        return BARS * 4 * 60f / BPM;
    }

    // chord roots and colours, one per bar (semitones above A2 = 110 Hz); a calm, open progression
    private static final int[][] CHORDS = {
            {3, 7, 10, 14},    // C major 7 shape
            {0, 3, 7, 12},     // A minor
            {8, 12, 15, 19},   // F major 7 shape
            {10, 14, 17, 22},  // G
            {3, 7, 10, 14},
            {0, 3, 7, 10},     // A minor 7
            {8, 12, 15, 20},
            {10, 14, 17, 21},  // G sus-ish, back to the start
    };
    // the melody's notes: C D E G A over two octaves (semitones above A2)
    private static final int[] SCALE = {15, 17, 19, 22, 24, 27, 29, 31, 34, 36};

    static short[] pcm() {
        int rate = AquaSfx.RATE;
        int n = (int) (seconds() * rate);
        float[] mix = new float[n];
        float beat = 60f / BPM;
        // pads: each bar's chord, slow swell, overlapping into the next bar (wrapping at the end)
        for (int b = 0; b < BARS; b++) {
            float start = b * 4 * beat, len = 4 * beat * 1.35f;
            for (int k = 0; k < CHORDS[b].length; k++) {
                float f = hz(CHORDS[b][k]);
                float amp = k == 0 ? 0.20f : 0.13f;
                addPad(mix, rate, start, len, f, amp);
            }
            addPad(mix, rate, start, len, hz(CHORDS[b][0] - 12), 0.16f);   // a low root under it
        }
        // melody: a slow random walk over the scale, some eighths left empty, never jumping far
        Random rnd = new Random(20261210L);
        int idx = 4;
        for (int e = 0; e < BARS * 8; e++) {
            boolean strong = e % 4 == 0;
            if (!strong && rnd.nextFloat() < 0.55f) continue;
            int step = rnd.nextInt(5) - 2;
            idx = Math.max(0, Math.min(SCALE.length - 1, idx + step));
            if (e % 8 == 0) idx = nearestChordTone(idx, CHORDS[e / 8]);
            float at = e * beat / 2f;
            addPluck(mix, rate, at, hz(SCALE[idx]), strong ? 0.30f : 0.22f);
            if (strong && rnd.nextFloat() < 0.35f) addPluck(mix, rate, at + beat * 0.02f, hz(SCALE[idx] + 12), 0.07f);   // a soft sparkle
        }
        // a very light "bubble" tick now and then, for the water
        for (int e = 0; e < BARS * 2; e++) {
            float at = (e + 0.37f + rnd.nextFloat() * 0.3f) * 2 * beat;
            addBubble(mix, rate, at, 900f + rnd.nextFloat() * 700f);
        }
        float peak = 1e-6f;
        for (float v : mix) peak = Math.max(peak, Math.abs(v));
        short[] out = new short[n];
        float g = PEAK / peak;
        for (int i = 0; i < n; i++) out[i] = (short) Math.round(Math.max(-1f, Math.min(1f, mix[i] * g)) * 32767f);
        return out;
    }

    private static float hz(int semisAboveA2) {
        return 110f * (float) Math.pow(2, semisAboveA2 / 12.0);
    }

    private static int nearestChordTone(int idx, int[] chord) {
        int best = idx, bd = Integer.MAX_VALUE;
        for (int i = 0; i < SCALE.length; i++) {
            for (int c : chord) {
                int pc = ((SCALE[i] - c) % 12 + 12) % 12;
                if (pc == 0 && Math.abs(i - idx) < bd) {
                    bd = Math.abs(i - idx);
                    best = i;
                }
            }
        }
        return best;
    }

    /** A warm pad: two slightly detuned sines and a soft octave, slow in and slow out. */
    private static void addPad(float[] mix, int rate, float start, float len, float f, float amp) {
        int s0 = (int) (start * rate), cnt = (int) (len * rate), n = mix.length;
        double w1 = 2 * Math.PI * f / rate, w2 = 2 * Math.PI * f * 1.004 / rate, w3 = 2 * Math.PI * f * 2 / rate;
        for (int i = 0; i < cnt; i++) {
            float t = i / (float) cnt;
            float env = (float) Math.pow(Math.sin(Math.PI * t), 1.6);
            float v = (float) (Math.sin(w1 * i) + Math.sin(w2 * i) * 0.8 + Math.sin(w3 * i) * 0.12);
            mix[(s0 + i) % n] += v * env * amp * 0.5f;
        }
    }

    /** A soft plucked note (like a kalimba): a quick touch, then a long gentle fade. */
    private static void addPluck(float[] mix, int rate, float at, float f, float amp) {
        int s0 = (int) (at * rate), cnt = (int) (1.6f * rate), n = mix.length;
        double w = 2 * Math.PI * f / rate;
        for (int i = 0; i < cnt; i++) {
            float t = i / (float) rate;
            float env = Math.min(1f, t / 0.006f) * (float) Math.exp(-t * 2.6f);
            float v = (float) (Math.sin(w * i) + Math.sin(w * 3 * i) * 0.08 * Math.exp(-t * 9f));
            mix[(s0 + i) % n] += v * env * amp;
        }
    }

    private static void addBubble(float[] mix, int rate, float at, float f) {
        int s0 = (int) (at * rate), cnt = (int) (0.09f * rate), n = mix.length;
        double ph = 0;
        for (int i = 0; i < cnt; i++) {
            float t = i / (float) cnt;
            ph += 2 * Math.PI * f * (1f + t * 0.9f) / rate;
            mix[(s0 + i) % n] += (float) Math.sin(ph) * (1f - t) * (1f - t) * 0.05f;
        }
    }
}
