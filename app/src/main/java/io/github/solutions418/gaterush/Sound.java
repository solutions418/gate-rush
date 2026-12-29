package io.github.solutions418.gaterush;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Sounds made in code (no sound files): a soft tick for the squad's fire, a rising
 * ding through a good gate, a low buzz through a bad one, a squelch when zombies
 * fall, a thud when soldiers are lost, and chords to win or lose. Quick repeats are
 * thinned out so a big fight doesn't turn into noise.
 */
final class Sound {

    private static final int RATE = 44100;

    private final SoundPool pool;
    private final int[] ding = new int[3];
    private int pop, buzz, splat, thud, win, lose, click;
    private boolean muted;
    private long lastDing, lastBuzz, lastSplat, lastThud;

    Sound(Context c) {
        pool = new SoundPool.Builder()
                .setMaxStreams(10)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .build();
        File dir = new File(c.getCacheDir(), "sounds");
        dir.mkdirs();
        try {
            double[] notes = {783.99, 1046.50, 1318.51};
            for (int i = 0; i < 3; i++) ding[i] = load(dir, "ding" + i, bell(notes[i], 0.35, 0.22));
            pop = load(dir, "pop", knock(420, 0.06));
            buzz = load(dir, "buzz", buzz());
            splat = load(dir, "splat", whoosh(0.09, 120));
            thud = load(dir, "thud", knock(110, 0.2));
            win = load(dir, "win", chord(new double[]{523.25, 659.25, 783.99, 1046.50}, 0.09, 1.4, 0.20));
            lose = load(dir, "lose", drop());
            click = load(dir, "click", knock(900, 0.05));
        } catch (IOException e) {
            muted = true; // no sound is better than a crash
        }
    }

    void setMuted(boolean m) {
        muted = m;
    }

    void release() {
        pool.release();
    }

    void shot() {
        play(pop, 0.14f);
    }

    /** Through a good gate: 0 = +N, 1 = fire rate or gun, 2 = ×N. */
    void gate(int size) {
        long t = SystemClock.uptimeMillis();
        if (t - lastDing < 90) return;
        lastDing = t;
        play(ding[Math.max(0, Math.min(2, size))], 0.35f);
    }

    void bad() {
        long t = SystemClock.uptimeMillis();
        if (t - lastBuzz < 140) return;
        lastBuzz = t;
        play(buzz, 0.3f);
    }

    void splat() {
        long t = SystemClock.uptimeMillis();
        if (t - lastSplat < 70) return;
        lastSplat = t;
        play(splat, 0.35f);
    }

    void thud() {
        long t = SystemClock.uptimeMillis();
        if (t - lastThud < 120) return;
        lastThud = t;
        play(thud, 0.6f);
    }

    void win() {
        play(win, 0.8f);
    }

    void lose() {
        play(lose, 0.7f);
    }

    void click() {
        play(click, 0.4f);
    }

    private void play(int id, float vol) {
        if (muted || id == 0) return;
        pool.play(id, vol, vol, 1, 0, 1f);
    }

    // ------------------------------------------------------------ synthesis

    private int load(File dir, String name, short[] pcm) throws IOException {
        File f = new File(dir, name + ".wav");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(wav(pcm));
        }
        return pool.load(f.getPath(), 1);
    }

    /** A soft bell: fundamental plus a quickly fading overtone. */
    static short[] bell(double f, double seconds, double amp) {
        int n = (int) (RATE * seconds);
        short[] s = new short[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double env = Math.min(1, t / 0.004) * Math.exp(-t * 6.0);
            double v = Math.sin(2 * Math.PI * f * t)
                    + 0.35 * Math.exp(-t * 14) * Math.sin(2 * Math.PI * 2 * f * t)
                    + 0.12 * Math.exp(-t * 20) * Math.sin(2 * Math.PI * 3.01 * f * t);
            s[i] = clip(v * env * amp);
        }
        return s;
    }

    /** Notes started one after another (gap seconds apart) and left to ring. */
    static short[] chord(double[] fs, double gap, double seconds, double amp) {
        int n = (int) (RATE * (seconds + gap * fs.length));
        double[] mix = new double[n];
        for (int k = 0; k < fs.length; k++) {
            short[] b = bell(fs[k], seconds, amp);
            int off = (int) (RATE * gap * k);
            for (int i = 0; i < b.length && off + i < n; i++) mix[off + i] += b[i] / 32767.0;
        }
        short[] s = new short[n];
        for (int i = 0; i < n; i++) s[i] = clip(mix[i]);
        return s;
    }

    /** A short airy swell. */
    static short[] whoosh(double seconds, double f0) {
        int n = (int) (RATE * seconds);
        short[] s = new short[n];
        double phase = 0, noise = 0;
        long seed = 7; // fixed pseudo-random noise so the sound is the same every time
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double f = f0 + 240 * (t / seconds);
            phase += 2 * Math.PI * f / RATE;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            double r = ((seed >>> 33) & 0xFFFF) / 65535.0 - 0.5;
            noise = noise * 0.9 + r * 0.1;
            double env = Math.min(1, t / 0.015) * Math.exp(-t * 9);
            s[i] = clip((Math.sin(phase) * 0.5 + noise * 2.6) * env * 0.4);
        }
        return s;
    }

    /** A wooden knock: a low tone that falls quickly. */
    static short[] knock(double f, double seconds) {
        int n = (int) (RATE * seconds);
        short[] s = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            phase += 2 * Math.PI * f * (1 - 0.3 * t / seconds) / RATE;
            double env = Math.min(1, t / 0.002) * Math.exp(-t * 40);
            s[i] = clip((Math.sin(phase) + 0.3 * Math.sin(2.7 * phase)) * env * 0.45);
        }
        return s;
    }

    /** A falling tone for a fall. */
    static short[] drop() {
        int n = (int) (RATE * 0.5);
        short[] s = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            double f = 520 * Math.exp(-t * 3.2);
            phase += 2 * Math.PI * f / RATE;
            double env = Math.min(1, t / 0.01) * Math.exp(-t * 5);
            s[i] = clip(Math.sin(phase) * env * 0.4);
        }
        return s;
    }

    /** A low, rough buzz for a bad gate. */
    static short[] buzz() {
        int n = (int) (RATE * 0.16);
        short[] s = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / RATE;
            phase += 2 * Math.PI * (150 - 40 * t / 0.16) / RATE;
            double env = Math.min(1, t / 0.005) * (1 - t / 0.16);
            double v = Math.signum(Math.sin(phase)) * 0.35 + Math.sin(phase * 2) * 0.2;
            s[i] = clip(v * env * 0.3);
        }
        return s;
    }

    private static short clip(double v) {
        return (short) Math.max(-32767, Math.min(32767, Math.round(v * 32767)));
    }

    static byte[] wav(short[] pcm) {
        int data = pcm.length * 2;
        byte[] b = new byte[44 + data];
        putStr(b, 0, "RIFF");
        putInt(b, 4, 36 + data);
        putStr(b, 8, "WAVE");
        putStr(b, 12, "fmt ");
        putInt(b, 16, 16);
        putShort(b, 20, 1);          // PCM
        putShort(b, 22, 1);          // mono
        putInt(b, 24, RATE);
        putInt(b, 28, RATE * 2);
        putShort(b, 32, 2);
        putShort(b, 34, 16);
        putStr(b, 36, "data");
        putInt(b, 40, data);
        for (int i = 0; i < pcm.length; i++) putShort(b, 44 + i * 2, pcm[i]);
        return b;
    }

    private static void putStr(byte[] b, int at, String s) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) s.charAt(i);
    }

    private static void putInt(byte[] b, int at, int v) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) (v >> (8 * i));
    }

    private static void putShort(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
    }
}
