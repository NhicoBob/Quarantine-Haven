package com.example.game;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Player settings (volumes), shared by the title menu and the pause menu and remembered between runs. */
public final class Settings {
    public static volatile float music = 0.6f;     // 0..1
    public static volatile float sfx = 0.8f;       // 0..1
    public static volatile boolean muted = false;  // the M key
    private static long lastBeepMillis = 0L;

    private Settings() { }

    static {
        load();
    }

    private static Path file() {
        return Path.of(System.getProperty("user.home"), ".quarantine_haven", "settings.properties");
    }

    public static void load() {
        try (InputStream in = Files.newInputStream(file())) {
            Properties p = new Properties();
            p.load(in);
            music = clamp(Float.parseFloat(p.getProperty("music", "0.6")));
            sfx = clamp(Float.parseFloat(p.getProperty("sfx", "0.8")));
            muted = Boolean.parseBoolean(p.getProperty("muted", "false"));
        } catch (Exception ignored) {
            // first run or unreadable file: keep the defaults
        }
    }

    public static void save() {
        try {
            Files.createDirectories(file().getParent());
            Properties p = new Properties();
            p.setProperty("music", String.valueOf(music));
            p.setProperty("sfx", String.valueOf(sfx));
            p.setProperty("muted", String.valueOf(muted));
            try (OutputStream out = Files.newOutputStream(file())) {
                p.store(out, "Quarantine Haven settings");
            }
        } catch (IOException ignored) {
            // not fatal
        }
    }

    public static float clamp(float v) {
        return Math.max(0f, Math.min(1f, Math.round(v * 100f) / 100f));
    }

    /** Volume (0..1) to decibels; 0 is silent. */
    public static float db(float volume) {
        return volume <= 0.01f ? -80f : (float) (20.0 * Math.log10(volume));
    }

    /** A short blip at the current effects volume, so the slider can be judged by ear. */
    public static void beep() {
        long now = System.currentTimeMillis();
        if (now - lastBeepMillis < 160L || sfx <= 0.01f || muted) return;
        lastBeepMillis = now;
        try {
            float rate = 22050f;
            int n = (int) (rate * 0.12);
            byte[] data = new byte[n * 2];
            for (int i = 0; i < n; i++) {
                double env = Math.min(1.0, i / (rate * 0.005)) * Math.min(1.0, (n - i) / (rate * 0.04));
                int v = (int) (Math.sin(2 * Math.PI * 880 * i / rate) * env * 0.28 * 32767);
                data[2 * i] = (byte) (v & 0xFF);
                data[2 * i + 1] = (byte) ((v >> 8) & 0xFF);
            }
            javax.sound.sampled.Clip clip = javax.sound.sampled.AudioSystem.getClip();
            clip.open(new javax.sound.sampled.AudioFormat(rate, 16, 1, true, false), data, 0, data.length);
            try {
                javax.sound.sampled.FloatControl c = (javax.sound.sampled.FloatControl) clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN);
                c.setValue(Math.max(c.getMinimum(), Math.min(c.getMaximum(), db(sfx))));
            } catch (Throwable ignored) { }
            clip.addLineListener(ev -> { if (ev.getType() == javax.sound.sampled.LineEvent.Type.STOP) clip.close(); });
            clip.start();
        } catch (Throwable ignored) {
            // no audio device
        }
    }
}

