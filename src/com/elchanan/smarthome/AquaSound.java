package com.elchanan.smarthome;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Plays the Falquarium effects (AquaSfx) through short static AudioTracks, two voices per sound.
 * Any failure (no audio device, the test runtime) just leaves it silent.
 */
final class AquaSound {
    private final AudioTrack[][] tracks = new AudioTrack[AquaSfx.COUNT][];
    private final int[] next = new int[AquaSfx.COUNT];
    private long[] lastAt = new long[AquaSfx.COUNT];
    boolean muted;
    /** Tests: told about every sound that would play (the video soundtrack). */
    static java.util.function.IntConsumer recorder;

    void play(int kind) {
        if (muted || kind < 0 || kind >= AquaSfx.COUNT) return;
        if (recorder != null) recorder.accept(kind);
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastAt[kind] < 45) return;   // a burst of the same sound in one frame plays once
        lastAt[kind] = now;
        try {
            if (tracks[kind] == null) tracks[kind] = new AudioTrack[]{make(kind), make(kind)};
            AudioTrack t = tracks[kind][next[kind]];
            next[kind] = 1 - next[kind];
            if (t == null) return;
            if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) t.stop();
            t.reloadStaticData();
            t.play();
        } catch (RuntimeException ignored) {
        }
    }

    private static AudioTrack make(int kind) {
        short[] pcm = AquaSfx.pcm(kind);
        if (pcm.length == 0) return null;
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AquaSfx.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.length * 2)
                .build();
        t.write(pcm, 0, pcm.length);
        t.setVolume(0.7f);
        return t;
    }

    private AudioTrack music;
    private static volatile short[] musicPcm;
    private static boolean composing;
    private boolean wantMusic;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * The background loop (AquaMusic): plays while `on`, paused (kept, same place) otherwise.
     * The loop is composed once, on a background thread (about half a second of work): the game opens
     * at once and the music joins when it is ready, if it is still wanted then.
     */
    void music(boolean on) {
        wantMusic = on;
        try {
            if (!on) {
                if (music != null && music.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) music.pause();
                return;
            }
            if (musicPcm == null) {
                if (!composing) {
                    composing = true;
                    new Thread(() -> {
                        short[] pcm = AquaMusic.pcm();
                        main.post(() -> {
                            musicPcm = pcm;
                            composing = false;
                            if (wantMusic) music(true);
                        });
                    }, "aqua-music").start();
                }
                return;
            }
            if (music == null) {
                AudioTrack t = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(AquaSfx.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(musicPcm.length * 2)
                        .build();
                if (t.write(musicPcm, 0, musicPcm.length) != musicPcm.length || t.getState() != AudioTrack.STATE_INITIALIZED
                        || t.setLoopPoints(0, musicPcm.length, -1) != AudioTrack.SUCCESS) {
                    t.release();   // no room for the loop on this device: the game goes on without music
                    return;
                }
                t.setVolume(0.6f);
                music = t;
            }
            if (music.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) music.play();
        } catch (RuntimeException ignored) {
            music = null;
        }
    }

    void release() {
        wantMusic = false;
        try {
            if (music != null) music.release();
        } catch (RuntimeException ignored) {
        }
        music = null;
        for (AudioTrack[] pair : tracks) {
            if (pair == null) continue;
            for (AudioTrack t : pair) {
                try {
                    if (t != null) t.release();
                } catch (RuntimeException ignored) {
                }
            }
        }
        java.util.Arrays.fill(tracks, null);
    }
}
