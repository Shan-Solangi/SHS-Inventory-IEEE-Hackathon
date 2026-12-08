package com.inventory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.prefs.Preferences;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/**
 * UI sound effects, synthesised in code (no audio files): clicks, success chimes,
 * error buzz, the barcode "beep" and a start-up chime. Can be switched off in the sidebar.
 */
final class Sound {
    private static final float RATE = 44100f;
    private static final Preferences PREFS = Preferences.userNodeForPackage(Sound.class);
    private static final ExecutorService PLAYER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sound");
        t.setDaemon(true);
        return t;
    });

    private Sound() {}

    static boolean enabled() {
        if (java.awt.GraphicsEnvironment.isHeadless() || "off".equals(System.getProperty("inventory.sound"))) return false;
        return PREFS.getBoolean("sounds", true);
    }

    static void toggle() {
        PREFS.putBoolean("sounds", !PREFS.getBoolean("sounds", true));
        if (enabled()) success();
    }

    static void click() {
        play(0.18, new double[][] {{1500, 18}});
    }

    static void success() {
        play(0.22, new double[][] {{880, 70}, {1320, 110}});
    }

    static void error() {
        play(0.25, new double[][] {{330, 110}, {220, 170}});
    }

    /** Classic retail scanner beep. */
    static void scan() {
        play(0.25, new double[][] {{1850, 120}});
    }

    static void notifySoft() {
        play(0.16, new double[][] {{660, 70}, {990, 120}});
    }

    static void startup() {
        play(0.2, new double[][] {{523, 110}, {659, 110}, {784, 200}});
    }

    /** Plays a sequence of {frequency Hz, duration ms} notes with soft attack/decay. */
    static byte[] synth(double volume, double[][] notes) {
        int total = 0;
        for (double[] n : notes) total += (int) (RATE * n[1] / 1000);
        byte[] buf = new byte[total * 2];
        int pos = 0;
        for (double[] n : notes) {
            int len = (int) (RATE * n[1] / 1000);
            for (int i = 0; i < len; i++) {
                double t = i / RATE;
                double env = Math.min(1, i / (RATE * 0.004)) * Math.min(1, (len - i) / (RATE * 0.02));
                double wave = Math.sin(2 * Math.PI * n[0] * t) + 0.25 * Math.sin(4 * Math.PI * n[0] * t);
                short v = (short) (wave / 1.25 * env * volume * Short.MAX_VALUE);
                buf[pos++] = (byte) v;
                buf[pos++] = (byte) (v >> 8);
            }
        }
        return buf;
    }

    private static void play(double volume, double[][] notes) {
        if (!enabled()) return;
        PLAYER.submit(() -> {
            try {
                AudioFormat fmt = new AudioFormat(RATE, 16, 1, true, false);
                byte[] data = synth(volume, notes);
                try (SourceDataLine line = AudioSystem.getSourceDataLine(fmt)) {
                    line.open(fmt, 8192);
                    line.start();
                    line.write(data, 0, data.length);
                    line.drain();
                }
            } catch (Exception | LinkageError ignored) {
                // no audio device: stay silent
            }
        });
    }
}
