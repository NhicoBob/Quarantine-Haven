package com.example.game;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.InputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;

/**
 * Background music. Drop WAV files named menu / yard / interior / pause / event into a "music" folder
 * (next to the game, or inside your resources so they end up on the classpath, e.g. src/main/resources/music/menu.wav).
 * A missing file is fine: that situation just stays quiet (or the music is ducked, see {@link #has}).
 * Call {@link #play(String)} as often as you like; it only does work when the track actually changes.
 */
public final class Music {
    public static final float NORMAL_DB = -8f, DUCKED_DB = -22f;   // music sits under the sound effects
    private static Clip clip;
    private static String current = null;
    private static boolean muted = Settings.muted, ducked = false, broken = false;

    private Music() { }

    private static final String[] DIRS = {"music", "resources/music", "resources", "src/main/resources/music", "src/main/resources", "src/resources/music", "src/resources", "."};
    private static final String[] EXTS = {".wav", ".WAV", ".ogg", ".mp3"};
    private static final java.util.Map<String, Object> FOUND = new java.util.concurrent.ConcurrentHashMap<>();   // track -> File / URL / Boolean.FALSE

    private static Object locate(String track) {
        return FOUND.computeIfAbsent(track, t -> {
            for (String ext : EXTS) {
                for (String d : DIRS) {
                    File f = new File(d, t + ext);
                    if (f.isFile()) { System.out.println("[Music] " + t + " -> " + f.getAbsolutePath()); return f; }
                }
                for (String cp : new String[]{"/music/", "/"}) {
                    java.net.URL u = Music.class.getResource(cp + t + ext);
                    if (u != null) { System.out.println("[Music] " + t + " -> " + u); return u; }
                }
            }
            System.out.println("[Music] no file for '" + t + "' (looked for " + t + ".wav in: " + String.join(", ", DIRS)
                    + " ; working dir = " + new File(".").getAbsolutePath() + ")");
            return Boolean.FALSE;
        });
    }

    /** True when a music file for this track exists. */
    public static boolean has(String track) {
        return locate(track) != Boolean.FALSE;
    }

    /** Start looping this track (null = stop). Does nothing if it is already playing. */
    public static synchronized void play(String track) {
        if (broken) return;
        if ((track == null && current == null) || (track != null && track.equals(current))) return;
        stopClip();
        current = track;
        if (track == null) return;
        try {
            AudioInputStream in = open(track);
            if (in == null) return;                               // no file: stay silent
            AudioFormat base = in.getFormat();
            AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, base.getSampleRate(), 16,
                    base.getChannels(), base.getChannels() * 2, base.getSampleRate(), false);
            AudioInputStream decoded = AudioSystem.getAudioInputStream(pcm, in);   // also converts mp3/ogg when a decoder library is on the classpath
            clip = AudioSystem.getClip();
            clip.open(decoded);
            applyGain();
            if (!muted && Settings.music > 0.01f) clip.loop(Clip.LOOP_CONTINUOUSLY);
        } catch (Throwable t) {
            System.out.println("[Music] cannot play " + track + ": " + t);
            clip = null;                                           // bad file / no audio device: keep the game running
        }
    }

    public static synchronized void setMuted(boolean m) {
        if (muted == m) return;
        muted = m;
        refreshVolume();
    }

    /** Make the music quiet (pause menu, event card) without changing the track. */
    public static synchronized void setDucked(boolean d) {
        if (ducked == d) return;
        ducked = d;
        applyGain();
    }

    private static void applyGain() {
        try {
            if (clip != null && clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl c = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                float db = (ducked ? DUCKED_DB : NORMAL_DB) + 6f + Settings.db(Settings.music);   // the music slider (1.0 = +6 dB over the base level)
                c.setValue(Math.max(c.getMinimum(), Math.min(c.getMaximum(), db)));
            }
        } catch (Throwable ignored) { }
    }

    /** Call after the music volume (or mute) changed so the running track follows it. */
    public static synchronized void refreshVolume() {
        applyGain();
        if (clip == null) return;
        boolean silent = muted || Settings.music <= 0.01f;
        if (silent && clip.isRunning()) clip.stop();
        else if (!silent && !clip.isRunning()) clip.loop(Clip.LOOP_CONTINUOUSLY);
    }

    private static void stopClip() {
        if (clip != null) {
            try { clip.stop(); clip.close(); } catch (Throwable ignored) { }
            clip = null;
        }
    }

    private static AudioInputStream open(String track) {
        Object o = locate(track);
        try {
            if (o instanceof File) return AudioSystem.getAudioInputStream(new File(o.toString()));
            if (o instanceof java.net.URL) return AudioSystem.getAudioInputStream(new BufferedInputStream(((java.net.URL) o).openStream()));
        } catch (Throwable t) {
            System.out.println("[Music] cannot read " + track + ": " + t + "  (use a normal PCM .wav, 16-bit, 44.1 kHz)");
        }
        return null;
    }
}
