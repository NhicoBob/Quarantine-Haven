package com.example.game;

import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Random;

/** Extras: sound, pop-up texts, screen flashes, photo mode, the day title card, dust, and the scripted Demo Mode. */
abstract class ShelterShowcase extends ShelterMenus {

    byte[] synthTones(double[][] notes) {     // {frequency (0 = rest), millis, wave (0 sine / 1 square / 2 noise), volume}
        int total = 0;
        for (double[] n : notes) total += (int) (SFX_RATE * n[1] / 1000.0);
        byte[] out = new byte[total * 2];
        int pos = 0;
        Random noise = new Random(11);
        double lp = 0;
        for (double[] n : notes) {
            int len = (int) (SFX_RATE * n[1] / 1000.0);
            for (int i = 0; i < len; i++) {
                double t = i / (double) SFX_RATE;
                double env = Math.min(1.0, i / (SFX_RATE * 0.006)) * Math.min(1.0, (len - i) / (SFX_RATE * 0.04));
                double wave;
                if (n[2] == 0) wave = Math.sin(2 * Math.PI * n[0] * t);
                else if (n[2] == 1) wave = Math.signum(Math.sin(2 * Math.PI * n[0] * t));
                else {                                         // soft noise burst = a footstep
                    lp += (noise.nextGaussian() * 0.6 - lp) * 0.25;
                    wave = lp * Math.exp(-t * 38);
                }
                int v = (int) (wave * env * n[3] * 32767);
                out[pos++] = (byte) (v & 0xFF);
                out[pos++] = (byte) ((v >> 8) & 0xFF);
            }
        }
        return out;
    }

    byte[] synth(String kind) {
        switch (kind) {
            case "step": return synthTones(new double[][]{{0, 70, 2, 0.5}});
            case "chime": return synthTones(new double[][]{{880, 110, 0, .26}, {1320, 220, 0, .26}});
            case "goal": return synthTones(new double[][]{{784, 90, 0, .26}, {988, 90, 0, .26}, {1319, 260, 0, .26}});
            case "alert": return synthTones(new double[][]{{660, 130, 1, .12}, {0, 60, 0, 0}, {660, 130, 1, .12}, {0, 60, 0, 0}, {520, 220, 1, .12}});
            case "death": return synthTones(new double[][]{{262, 260, 0, .30}, {220, 260, 0, .30}, {165, 520, 0, .30}});
            case "horn": return synthTones(new double[][]{{140, 320, 1, .14}, {0, 90, 0, 0}, {140, 460, 1, .14}});
            case "cheer": return synthTones(new double[][]{{523, 110, 0, .26}, {659, 110, 0, .26}, {784, 110, 0, .26}, {1047, 340, 0, .26}});
            default: return synthTones(new double[][]{{330, 180, 1, .12}, {262, 300, 1, .12}});    // "event"
        }
    }

    void playSound(String kind) {
        if (!soundOn || soundBroken || Settings.sfx <= 0.01f) return;
        try {
            javax.sound.sampled.Clip clip = sfxClips.get(kind);
            if (clip == null) {
                byte[] data = synth(kind);
                clip = javax.sound.sampled.AudioSystem.getClip();
                clip.open(new javax.sound.sampled.AudioFormat(SFX_RATE, 16, 1, true, false), data, 0, data.length);
                sfxClips.put(kind, clip);
            }
            if (clip.isRunning()) clip.stop();
            setClipGain(clip, Settings.db(Settings.sfx));
            clip.setFramePosition(0);
            clip.start();
        } catch (Throwable t) {
            soundBroken = true;            // no audio device: stay silent
        }
    }

    void setClipGain(javax.sound.sampled.Clip clip, float db) {
        try {
            javax.sound.sampled.FloatControl c = (javax.sound.sampled.FloatControl) clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN);
            c.setValue(Math.max(c.getMinimum(), Math.min(c.getMaximum(), db)));
        } catch (Throwable ignored) {
            // no volume control on this line
        }
    }

    javax.sound.sampled.Clip loopClip(boolean rain) throws Exception {
        int n = (int) SFX_RATE * 3;
        byte[] data = new byte[n * 2];
        Random r = new Random(rain ? 5 : 9);
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double v;
            if (rain) {                                       // low-passed noise = rain-like hiss
                lp += (r.nextGaussian() * 0.5 - lp) * 0.35;
                v = lp * 0.30;
            } else {                                          // crickets: quick 4.3 kHz chirps, three in a row, then a pause
                double t = (i / SFX_RATE) % 1.5;
                double chirp = 0;
                for (int k = 0; k < 3; k++) {
                    double local = t - 0.1 - k * 0.09;
                    if (local >= 0 && local < 0.05) chirp = Math.sin(2 * Math.PI * 4300 * local) * Math.sin(Math.PI * local / 0.05);
                }
                v = chirp * 0.07;
            }
            int sample = (int) (v * 32767);
            data[2 * i] = (byte) (sample & 0xFF);
            data[2 * i + 1] = (byte) ((sample >> 8) & 0xFF);
        }
        javax.sound.sampled.Clip clip = javax.sound.sampled.AudioSystem.getClip();
        clip.open(new javax.sound.sampled.AudioFormat(SFX_RATE, 16, 1, true, false), data, 0, data.length);
        setClipGain(clip, rain ? -6f : -2f);
        clip.loop(javax.sound.sampled.Clip.LOOP_CONTINUOUSLY);
        return clip;
    }

    /** Picks the background track: yard / interior, with the music ducked (or a dedicated track) for the pause menu and event cards. */
    void updateMusic() {
        if (Game.screens().current() != this) return;            // the title menu runs its own music
        Music.setMuted(!soundOn);
        if (pauseMenuOpen) {
            if (Music.has("pause")) { Music.play("pause"); Music.setDucked(false); }
            else { Music.play(insideBuilding != null ? "interior" : "yard"); Music.setDucked(true); }
        } else if (cardOpen() || endScreenOpen) {
            if (Music.has("event")) { Music.play("event"); Music.setDucked(false); }
            else { Music.play(insideBuilding != null ? "interior" : "yard"); Music.setDucked(true); }
        } else {
            Music.play(insideBuilding != null && Music.has("interior") ? "interior" : "yard");
            Music.setDucked(false);
        }
    }

    /** Rain hiss while it rains in the yard, crickets on calm nights; both stop indoors and while a menu is open. */
    void updateAmbient() {
        boolean outdoors = insideBuilding == null && !pauseMenuOpen && !endScreenOpen && !cardOpen() && soundOn && !soundBroken && Settings.sfx > 0.01f;
        boolean wantRain = outdoors && rainIntensity > 0.3f;
        boolean wantCrickets = outdoors && !wantRain && darkness() > 0.55;
        try {
            if (wantRain && rainClip == null) rainClip = loopClip(true);
            else if (!wantRain && rainClip != null) { rainClip.stop(); rainClip.close(); rainClip = null; }
            if (wantCrickets && cricketClip == null) cricketClip = loopClip(false);
            else if (!wantCrickets && cricketClip != null) { cricketClip.stop(); cricketClip.close(); cricketClip = null; }
            if (rainClip != null) setClipGain(rainClip, -6f + Settings.db(Settings.sfx));          // follow the effects slider
            if (cricketClip != null) setClipGain(cricketClip, -2f + Settings.db(Settings.sfx));
        } catch (Throwable t) {
            soundBroken = true;
            rainClip = null;
            cricketClip = null;
        }
    }

    void addPop(NavActor a, String text, Color color) {
        PopText t = new PopText();
        t.x = a.posX + PLAYER_WIDTH / 2f;
        t.y = a.currentY - 14f;
        t.text = text;
        t.color = color;
        t.born = System.currentTimeMillis();
        t.inside = a.isInside;
        t.ward = a.ward;
        t.floor = a.floor;
        popTexts.add(t);
    }

    void renderPopTexts(Graphics2D g) {
        long now = System.currentTimeMillis();
        boolean outdoors = insideBuilding == null;
        for (PopText t : popTexts) {
            long age = now - t.born;
            if (age > 1500L) {
                popTexts.remove(t);
                continue;
            }
            boolean here = outdoors ? !t.inside : (t.inside && !isStorageRoom() && t.floor == currentFloor && t.ward == currentWard());
            if (!here) continue;
            float k = age / 1500f;
            int alpha = Math.max(0, Math.min(255, Math.round(255 * (1f - k * k))));
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            int x = Math.round(t.x) - g.getFontMetrics().stringWidth(t.text) / 2, y = Math.round(t.y - k * 34);
            g.setColor(new Color(0, 0, 0, alpha / 2));
            g.drawString(t.text, x + 1, y + 1);
            g.setColor(new Color(t.color.getRed(), t.color.getGreen(), t.color.getBlue(), alpha));
            g.drawString(t.text, x, y);
        }
    }

    void triggerDawnEvent() {
        playSound("horn");
        finishDayStats();                // goals + figures of the day that just ended
        day++;
        priorityWard = -1;
        blackoutTonight = false;
        stormDay = false;
        lateTruckPending = false;
        runawayAtSeconds = -1;
        secondsRemaining = DAY_DURATION_SECONDS;
        supplyTruckActive = true;                       // a late-truck event switches this off again
        supplyTruckPosX = -getArrivalTruckWidth(supplyTruckSprite);
        garbageTruckActive = true;
        garbageTruckPosX = -getArrivalTruckWidth(garbageTruckSprite) - 220;
        // Patients who have survived their quarantine are discharged and walk out through the gate
        int discharged = 0;
        for (PatientData p : patients) {
            if (!p.leaving && !p.arriving && day - p.arrivalDay >= QUARANTINE_DAYS) {
                p.leaving = true;
                p.exiting = false;
                p.orderedToRoom = false;
                p.need = "HEALTHY";                 // sent home with a clean bill of health
                p.resting = false;
                p.lyingDown = false;
                if (p.playState != 0) endPlay(p, false);
                p.farewell = farewellLine(p);
                resetNav(p.nav);
                discharged++;
                addNotice(nameOf(p) + " finished " + QUARANTINE_DAYS + " days of quarantine - heading for the gate!",
                        new Color(245, 200, 112));
            }
        }
        // New patients walk in through the gate
        final int arrivals = newPatientsToday();
        for (int i = 0; i < arrivals; i++) {
            PatientData newcomer = new PatientData(nextPatientId++, GATE_MOUTH_X - 18 + (i % 2) * 30, GATE_OUTSIDE_Y - 4 + (i / 2) * 15, false, 1);   // a tight queue right outside the gate
            newcomer.arrivalDay = day;
            newcomer.arriving = true;
            patients.add(newcomer);
        }
        if (stackedTrashCount > 0) {
            score += stackedTrashCount * 30;
            stackedTrashCount = 0;
        }
        // the supply truck unloads into the STORAGE ROOM - move it to the supply line yourself (or switch on auto-restock)
        EventCard todaysEvent = rollDawnEvent();     // may hold back the truck (late-truck event) - see buildEvent
        if (!lateTruckPending) deliverSupplies(1.0f, "Supply truck");
        int maskDrop = 3 + day / 6;
        masks = Math.min(MASK_CAP, masks + maskDrop);
        if (day == 2) addNotice("Illness SPREADS now: sick residents infect neighbours. Press I next to a sick resident to isolate them. Masks (K) slow it.", new Color(160, 220, 110));
        currencyPoints += 100;           // daily budget (was 250): credits are tight now
        waste = Math.min(100, waste + 10);
        score += 70;
        currentEvent = "DAWN (Day " + day + "): " + arrivals + " new patients arrived at the gate"
                + (discharged > 0 ? ", " + discharged + " finished quarantine and are leaving." : ".");
        addNotice("DAY " + day + ": " + arrivals + " new patients are arriving.", new Color(132, 207, 228));
        if (day % 5 == 0 && day <= DIFFICULTY_DAYS + 5) {
            addNotice("The outbreak is getting worse: people fall ill more often and treatments use more supplies.", new Color(240, 140, 95));
        }
        if (day > 1 && arrivals > 2 && (day - 1) % 8 == 0) {
            addNotice("More people are being sent to the shelter now - make sure you have enough doctors and beds!", new Color(240, 140, 95));
        }
        rollDailyGoals();
        if (endlessMode || day <= WIN_DAYS) {
            pendingCard = todaysEvent;
            openSummary();
        }
    }

    // ---------- POLISH: photo mode, day title card, the overseer walking through doors, dust, soft shadows, screen flashes ----------
    /** A soft-edged shadow under a character: a few stacked, fading ellipses. */
    void drawSoftShadow(Graphics2D g, int x, int groundY) {
        for (int i = 0; i < 4; i++) {
            int grow = (3 - i) * 2;
            g.setColor(new Color(5, 10, 16, 24));
            g.fill(new Ellipse2D.Double(x + 1 - grow, groundY - 4 - grow / 2.0, PLAYER_WIDTH - 2 + grow * 2, 7 + grow));
        }
    }

    void screenFlash(Color c, long millis, boolean full) {
        flashColor = c;
        flashStartNanos = System.nanoTime();
        flashDurNanos = millis * 1_000_000L;
        flashFull = full;
    }

    void renderFlash(Graphics2D g) {
        if (flashStartNanos == 0L) return;
        double t = (System.nanoTime() - flashStartNanos) / (double) flashDurNanos;
        if (t >= 1.0) { flashStartNanos = 0L; return; }
        float k = (float) ((1.0 - t) * (1.0 - t));
        if (flashFull) {
            g.setColor(new Color(flashColor.getRed(), flashColor.getGreen(), flashColor.getBlue(), Math.min(255, (int) (210 * k))));
            g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            return;
        }
        int edge = Math.min(255, (int) (190 * k));
        java.awt.RadialGradientPaint rg = new java.awt.RadialGradientPaint(WORLD_WIDTH / 2f, WORLD_HEIGHT / 2f, WORLD_WIDTH * 0.62f,
                new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(flashColor.getRed(), flashColor.getGreen(), flashColor.getBlue(), 0),
                        new Color(flashColor.getRed(), flashColor.getGreen(), flashColor.getBlue(), (int) (edge * 0.12)),
                        new Color(flashColor.getRed(), flashColor.getGreen(), flashColor.getBlue(), edge)});
        g.setPaint(rg);
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
    }

    void spawnFootDust() {
        long now = System.currentTimeMillis();
        if (insideBuilding != null || now - lastDustMillis < 130L || dust.size() > 60) return;
        lastDustMillis = now;
        for (int i = 0; i < 2; i++) {
            Dust d = new Dust();
            d.x = overseerX + PLAYER_WIDTH / 2f + (float) (Math.random() - 0.5) * 8f;
            d.y = overseerY + PLAYER_HEIGHT - 2f;
            d.vx = (float) (Math.random() - 0.5) * 0.35f;
            d.vy = -0.12f - (float) Math.random() * 0.12f;
            d.size = 2.5f + (float) Math.random() * 2f;
            d.born = now;
            dust.add(d);
        }
    }

    void renderDust(Graphics2D g) {
        if (dust.isEmpty()) return;
        long now = System.currentTimeMillis();
        dust.removeIf(d -> now - d.born > 650L);
        boolean night = darkness() > 0.4;
        for (Dust d : dust) {
            double age = (now - d.born) / 650.0;
            float px = d.x + d.vx * (now - d.born) / 16f, py = d.y + d.vy * (now - d.born) / 16f;
            float r = d.size * (0.7f + (float) age * 1.3f);
            g.setColor(new Color(night ? 150 : 205, night ? 150 : 190, night ? 160 : 160, (int) (150 * (1 - age))));
            g.fill(new Ellipse2D.Double(px - r, py - r * 0.7, r * 2, r * 1.4));
        }
    }

    boolean overseerAtDoor() {
        return overseerDoorUntil == Long.MAX_VALUE || System.currentTimeMillis() < overseerDoorUntil || overseerEnterName != null;
    }

    /** Where a person stands on the pavement in front of door 0 / 1 (wards) or 2 (storage room). */
    float[] doorStand(int door) {
        if (door == 2) return new float[]{TRASH_DOOR_X, TRASH_DOOR_Y};
        return new float[]{door == 1 ? door2X : door1X, door1Y + 30};
    }

    void addOverseerDoorEvent(int door, boolean enter, float x, float y) {
        DoorEvent e = new DoorEvent();
        e.actor = null;
        e.overseer = true;
        e.ward = door;
        e.enter = enter;
        e.start = System.currentTimeMillis();
        e.x = x;
        e.y = y;
        e.tx = doorStand(door)[0];
        doorEvents.add(e);
    }

    void overseerWalkIntoDoor(int door) {
        overseerEnterName = buildingNames[door];
        overseerDoorUntil = System.currentTimeMillis() + (long) (WARD_DOOR_MILLIS * 0.72);
        addOverseerDoorEvent(door, true, overseerX, overseerY);
        overseerFacing = FACE_UP;                         // walk up the steps with the walking animation
        overseerWalkStartNanos = System.nanoTime();
        talkTarget = null;
        playSound("step");
    }

    void updateOverseerDoor() {
        if (overseerAtDoor()) overseerLastMoveNanos = System.nanoTime();     // keep the walk cycle running through the door
        if (overseerEnterName != null && System.currentTimeMillis() >= overseerDoorUntil) {
            String name = overseerEnterName;
            overseerEnterName = null;
            overseerDoorUntil = Long.MAX_VALUE;          // stays out of sight while the screen fades to the inside
            enterBuilding(name);
        } else if (overseerDoorUntil == Long.MAX_VALUE && exitAnimDoor < 0 && !transitionActive()) {
            overseerDoorUntil = 0L;                      // safety: never stay hidden
        }
    }

    /** Called while a transition runs: once the screen starts to clear after leaving a building, the overseer steps out of the door. */
    void updateExitAnim() {
        if (exitAnimDoor < 0) return;
        boolean reveal = !transitionActive()
                || System.nanoTime() - transitionStartNanos >= TRANSITION_FADE_NANOS + TRANSITION_HOLD_NANOS - 120_000_000L;
        if (!reveal) return;
        float[] st = doorStand(exitAnimDoor);
        addOverseerDoorEvent(exitAnimDoor, false, st[0], st[1]);
        overseerFacing = FACE_DOWN;                       // step out and walk down the steps
        overseerWalkStartNanos = System.nanoTime();
        overseerDoorUntil = System.currentTimeMillis() + WARD_DOOR_MILLIS;
        exitAnimDoor = -1;
    }

    void renderDayCard(Graphics2D g) {
        if (dayCardStartNanos == 0L) return;
        long el = System.nanoTime() - dayCardStartNanos;
        if (el >= DAY_CARD_NANOS) { dayCardStartNanos = 0L; return; }
        double t = el / (double) DAY_CARD_NANOS;
        double a = t < 0.14 ? t / 0.14 : t > 0.78 ? (1 - t) / 0.22 : 1.0;
        a = Math.max(0, Math.min(1, a));
        double slide = (1 - Math.min(1, t / 0.2)) * 40;                     // the text slides in from the left
        Graphics2D gg = (Graphics2D) g.create();
        int cy = 250;
        gg.setPaint(new GradientPaint(0, cy - 70, new Color(8, 14, 22, 0), 0, cy, new Color(8, 14, 22, (int) (190 * a))));
        gg.fillRect(0, cy - 70, WORLD_WIDTH, 70);
        gg.setPaint(new GradientPaint(0, cy, new Color(8, 14, 22, (int) (190 * a)), 0, cy + 90, new Color(8, 14, 22, 0)));
        gg.fillRect(0, cy, WORLD_WIDTH, 90);
        gg.setColor(new Color(245, 200, 112, (int) (230 * a)));
        gg.fillRect((int) (WORLD_WIDTH / 2 - 150 + slide), cy - 28, 300, 2);
        gg.fillRect((int) (WORLD_WIDTH / 2 - 150 - slide), cy + 38, 300, 2);
        gg.setFont(new Font("SansSerif", Font.BOLD, 60));
        String big = "DAY " + dayCardDay;
        int bw = gg.getFontMetrics().stringWidth(big);
        gg.setColor(new Color(0, 0, 0, (int) (150 * a)));
        gg.drawString(big, (int) (WORLD_WIDTH / 2 - bw / 2 + slide) + 3, cy + 23);
        gg.setColor(new Color(255, 244, 220, (int) (255 * a)));
        gg.drawString(big, (int) (WORLD_WIDTH / 2 - bw / 2 + slide), cy + 20);
        gg.setFont(new Font("SansSerif", Font.PLAIN, 15));
        String sub = (endlessMode ? "Endless mode" : "Day " + dayCardDay + " of " + WIN_DAYS)
                + "   -   saved " + dischargedCount + "/" + WIN_DISCHARGED + "   -   lost " + lostCount + "/" + LOSE_DEATHS;
        int sw2 = gg.getFontMetrics().stringWidth(sub);
        gg.setColor(new Color(190, 214, 226, (int) (230 * a)));
        gg.drawString(sub, (int) (WORLD_WIDTH / 2 - sw2 / 2 - slide), cy + 62);
        gg.dispose();
    }

    boolean photoModeBlocked() {
        return cardOpen() || endScreenOpen || pauseMenuOpen || talkTarget != null || callMenuOpen
                || hirePanelOpen || storagePanelOpen || transitionActive();
    }

    void togglePhotoMode() {
        if (photoMode) { photoMode = false; return; }
        if (photoModeBlocked()) return;
        photoMode = true;
        photoMsg = "";
    }

    void takePhoto() {
        if (!photoMode || photoSnapRequested) return;
        photoSnapRequested = true;
    }

    void savePhoto(int sw, int sh) {
        try {
            BufferedImage img = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
            Graphics2D ig = img.createGraphics();
            drawFrameFull(ig, sw, sh, true);
            ig.dispose();
            double scale = Math.min(sw / (double) WORLD_WIDTH, sh / (double) WORLD_HEIGHT);
            int w = (int) Math.round(WORLD_WIDTH * scale), h = (int) Math.round(WORLD_HEIGHT * scale);
            int ox = Math.max(0, (sw - w) / 2), oy = Math.max(0, (sh - h) / 2);
            BufferedImage crop = img.getSubimage(ox, oy, Math.min(w, sw - ox), Math.min(h, sh - oy));
            Path dir = Paths.get(System.getProperty("user.home"), ".quarantine_haven", "photos");
            Files.createDirectories(dir);
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date());
            Path file = dir.resolve("photo_" + stamp + ".png");
            ImageIO.write(crop, "png", file.toFile());
            photoMsg = "Saved  " + file.getFileName() + "   (in " + dir + ")";
            screenFlash(Color.WHITE, 280L, true);
            playSound("event");
        } catch (Exception ex) {
            photoMsg = "Could not save the photo.";
        }
        photoMsgUntil = System.currentTimeMillis() + 4500L;
    }

    void renderPhotoHint(Graphics2D g) {
        String text = System.currentTimeMillis() < photoMsgUntil ? photoMsg : "PHOTO MODE      C  take photo      P  exit";
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        int w = g.getFontMetrics().stringWidth(text) + 32;
        g.setColor(new Color(8, 14, 22, 190));
        g.fillRoundRect(WORLD_WIDTH / 2 - w / 2, 14, w, 28, 14, 14);
        g.setColor(new Color(255, 255, 255, 50));
        g.drawRoundRect(WORLD_WIDTH / 2 - w / 2, 14, w, 28, 14, 14);
        g.setColor(new Color(236, 241, 238));
        g.drawString(text, WORLD_WIDTH / 2 - w / 2 + 16, 33);
    }

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract void drawFrameFull(Graphics2D g, int screenWidth, int screenHeight, boolean snapshot);
}
