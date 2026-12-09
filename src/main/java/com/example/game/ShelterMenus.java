package com.example.game;

import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.configuration.DisplayMode;
import de.gurkenlabs.litiengine.graphics.TextRenderer;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Menus and screens: tutorial, notices, pause menu and settings, hire menu, save and load. */
abstract class ShelterMenus extends ShelterWorld {

    void addNotice(String text, Color color) {
        Notice n = new Notice();
        n.text = text;
        n.color = color;
        n.expireMillis = System.currentTimeMillis() + 7000L;
        notices.add(n);
        while (notices.size() > 4) notices.remove(0);
    }

    public boolean isDemo() { return demoMode; }

    /** Starts the presentation run: day 6, a lively shelter, nothing is saved. */
    public synchronized void startDemo() {
        demoMode = false;
        resetToDayOne();
        demoMode = true;
        long now = System.currentTimeMillis();
        skipSaveOnExit = true;
        tutorialActive = false;
        day = 6;
        score = 1850;
        currencyPoints = 1800;
        food = 260; water = 250; medicine = 150; materials = 170; masks = 30; waste = 58;
        storedStock[0] = 300; storedStock[1] = 300; storedStock[2] = 200; storedStock[3] = 160;
        dischargedCount = 14;
        lostCount = 1;
        secondsRemaining = DAY_DURATION_SECONDS;
        lastTickTime = now;
        doctors.add(new DoctorData(260, 450, false, 1));
        guards.add(new GuardData(420, 440));
        for (GuardData gd : guards) gd.flashlightAngle = Math.PI / 2;
        Random r = new Random(7);
        for (int i = 0; i < 11; i++) {
            PatientData pd = new PatientData(nextPatientId++, 230 + r.nextInt(520), 400 + r.nextInt(90), false, 1);
            pd.arrivalDay = 2 + r.nextInt(5);
            pd.needTimer = now;
            patients.add(pd);
        }
        history.clear();
        samples.clear();
        int[][] hist = {{1, 0, 0, 0, 300, 320, 320, 160, 4}, {2, 2, 0, 1, 620, 300, 290, 150, 10}, {3, 3, 1, 2, 980, 280, 270, 120, 14},
                {4, 4, 0, 3, 1350, 290, 285, 135, 22}, {5, 5, 0, 1, 1700, 330, 300, 170, 28}};
        for (int[] h : hist) history.add(h);
        historyLastDay = 5;
        for (int d = 1; d <= 5; d++) {
            for (int t = 0; t < DAY_DURATION_SECONDS; t += 30) {
                int[] h = hist[d - 1];
                samples.add(new int[]{(d - 1) * DAY_DURATION_SECONDS + t, h[5] + t / 4 - 20, h[6] + t / 5 - 10, h[7] + t / 8 - 8, h[4] + t, h[8]});
            }
        }
        rollDailyGoals();
        currentEvent = "DEMO MODE - nothing here is saved. Press . for the next scene.";
        addNotice("Demo mode started. Press . to jump to the next scene.", new Color(244, 153, 75));
        demoScene = 0;
        demoElapsedMillis = 0L;
        demoLastMillis = now;
    }

    /** Back from the demo to the player's real game (or a fresh one when there is no save). */
    public synchronized void leaveDemo() {
        if (!demoMode) return;
        demoMode = false;
        demoScene = -1;
        resetToDayOne();
        skipSaveOnExit = false;
        if (loadGame()) addNotice("Progress loaded - Day " + day + ".", new Color(132, 214, 165));
        rollDailyGoals();
    }

    void updateDemo() {
        long now = System.currentTimeMillis();
        if (demoScene < 0) return;
        long dt = Math.min(250L, Math.max(0L, now - demoLastMillis));
        demoLastMillis = now;
        if (demoScene < DEMO_TITLES.length - 1) {
            for (PatientData p : patients) if (p.hp < 18f) p.hp = 18f;                 // nobody dies in the middle of a presentation
            int e = DAY_DURATION_SECONDS - secondsRemaining;
            int maxE = demoScene < 5 ? (int) DUSK_START_SECONDS - 25 : DAY_DURATION_SECONDS - 25;
            if (e > maxE) {
                secondsRemaining = DAY_DURATION_SECONDS - maxE;
                lastTickTime = now;
            }
            demoElapsedMillis += dt;
            if (demoElapsedMillis >= DEMO_SCENE_MILLIS) demoNextScene();
        }
    }

    PatientData demoPick(boolean healthyOnly) {
        List<PatientData> c = new ArrayList<>();
        for (PatientData p : patients) {
            if (p.leaving || p.arriving || p.escaping || p.escorted) continue;
            if (healthyOnly && !p.need.equals("HEALTHY")) continue;
            c.add(p);
        }
        return c.isEmpty() ? null : c.get(eventRandom.nextInt(c.size()));
    }

    void demoNextScene() {
        if (demoScene < 0 || demoScene >= DEMO_TITLES.length - 1 || endScreenOpen) return;
        demoScene++;
        demoElapsedMillis = 0L;
        long now = System.currentTimeMillis();
        switch (demoScene) {
            case 1: {
                PatientData a = demoPick(true), b = null;
                if (a != null) { a.need = "SICK"; a.hp = 55f; a.needTimer = now; a.orderedToRoom = false; }
                for (PatientData p : patients) if (p != a && p.need.equals("HEALTHY") && !p.leaving && !p.arriving) { b = p; break; }
                if (b != null) { b.need = "SICK"; b.hp = 24f; b.needTimer = now; }
                if (a != null) addNotice(nameOf(a) + " has fallen sick!", new Color(240, 150, 110));
                if (b != null) addNotice(nameOf(b) + " is in a bad way!", new Color(240, 110, 100));
                break;
            }
            case 2: {
                PatientData from = null;
                for (PatientData p : patients) if (!p.need.equals("HEALTHY")) { from = p; break; }
                int n = 0;
                for (PatientData p : patients) {
                    if (from == null || n >= 3) break;
                    if (p != from && p.need.equals("HEALTHY") && !p.leaving && !p.arriving) { infect(p, from, now); n++; }
                }
                currentEvent = "An infection is spreading through the ward!";
                break;
            }
            case 3: {
                PatientData p = demoPick(true);
                if (p != null) {
                    p.escaping = true;
                    p.nextEscapeMillis = now + 120_000L;
                    String msg = nameOf(p) + " is trying to sneak out through the gate!";
                    currentEvent = msg;
                    addNotice(msg, new Color(240, 150, 110));
                    dispatchGuardToRunaway(p);
                }
                break;
            }
            case 4:
                stackedTrashCount += 2;
                waste = Math.max(waste, 62);
                assignTaskToNearestStaff(3);
                break;
            case 5:
                skipDaylight();
                blackoutTonight = true;
                weather = WEATHER_RAIN;
                nextWeatherChangeMillis = now + 240_000L;
                nextPuddleMillis = now + 1000L;
                currentEvent = "Storm! The grid is down - only flashlights are lit.";
                break;
            case 6: {
                EventCard c = buildEvent(3);
                if (c != null) openDecision(c);
                else fireRunawayEvent();
                break;
            }
            default: {
                finishRun(true, "Demo complete - the shelter held for the whole run.");
                endReportOpen = true;
                break;
            }
        }
    }

    void renderDemoCard(Graphics2D g) {
        if (demoScene < 0 || endScreenOpen) return;
        int w = 400, h = 86, x = (WORLD_WIDTH - w) / 2, y = 206;
        g.setColor(new Color(10, 20, 28, 232));
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setColor(new Color(244, 153, 75));
        g.drawRoundRect(x, y, w, h, 12, 12);
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.drawString("DEMO MODE  -  SCENE " + (demoScene + 1) + " / " + DEMO_TITLES.length, x + 16, y + 20);
        g.setFont(new Font("SansSerif", Font.BOLD, 15));
        g.setColor(new Color(244, 244, 236));
        g.drawString(DEMO_TITLES[demoScene], x + 16, y + 40);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g.setColor(new Color(190, 206, 212));
        List<String> lines = wrapText(g, DEMO_HINTS[demoScene], w - 32, g.getFont());
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(lines.get(i), x + 16, y + 56 + i * 14);
        int left = demoScene < DEMO_TITLES.length - 1 ? (int) Math.max(0, (DEMO_SCENE_MILLIS - demoElapsedMillis) / 1000) : 0;
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(151, 177, 188));
        g.drawString(demoScene < DEMO_TITLES.length - 1 ? "NEXT IN " + left + "s   (PRESS . TO SKIP)" : "", x + w - 190, y + 20);
    }

    // ---------- TUTORIAL: logic ----------
    void updateTutorial() {
        if (!tutorialActive) return;
        if (day > 1) {                       // the tutorial only covers the first day
            endTutorial("");
            return;
        }
        long now = System.currentTimeMillis();
        boolean done;
        switch (tutorialStep) {
            case 0: done = tutMoveDist >= 80f; break;
            case 1: done = tutZoomPressed || now - tutorialStepStartMillis > 25000L; break;
            case 2: done = tutEnteredWard; break;
            case 3: done = tutEnteredWard && insideBuilding == null; break;
            case 4: done = tutDoctorPressed || tutPatient == null || !patients.contains(tutPatient)
                    || tutPatient.need.equals("HEALTHY"); break;
            case 5: done = tutGuardCalled || now - tutorialStepStartMillis > 40000L; break;
            case 6: done = tutTaskPressed[1] || tutTaskPressed[2]; break;
            case 7: done = tutTaskPressed[3] || overseerTool != TOOL_NONE; break;
            case 8: done = tutRecallPressed; break;
            case 9:
                if (hirePanelOpen) tutHireSeen = true;
                done = tutHireSeen && !hirePanelOpen;
                break;
            case 10: done = tutEnteredStorage; break;
            case 11: done = tutMetJenny || now - tutorialStepStartMillis > 45000L; break;
            case 12: done = tutMasksPressed || now - tutorialStepStartMillis > 25000L; break;
            case 13: case 14: case 15: case 16: case 17: done = now - tutorialStepStartMillis > 10000L; break;
            default: done = now - tutorialStepStartMillis > 12000L; break;
        }
        if (done) advanceTutorial();
    }

    void advanceTutorial() {
        tutorialStep++;
        tutorialStepStartMillis = System.currentTimeMillis();
        if (tutorialStep >= TUTORIAL_TITLES.length) {
            endTutorial("Tutorial complete! Good luck, Overseer.");
            return;
        }
        if (tutorialStep == 4) {             // guarantee someone needs help for this lesson
            tutPatient = null;
            for (PatientData p : patients) {
                if (!p.leaving && !p.arriving) {
                    tutPatient = p;
                    break;
                }
            }
            if (tutPatient != null) {
                tutPatient.need = "SICK";
                tutPatient.hp = 100f;
                currentEvent = nameOf(tutPatient) + " has fallen sick!";
            }
        }
    }

    void endTutorial(String message) {
        tutorialActive = false;
        long now = System.currentTimeMillis();
        for (PatientData p : patients) p.needTimer = now;   // normal sickness timers start fresh
        if (!message.isEmpty()) {
            currentEvent = message;
            addNotice(message, new Color(245, 200, 112));
        }
    }

    void skipTutorial() {
        if (tutorialActive) endTutorial("Tutorial skipped. Good luck, Overseer!");
    }

    // ---------- TUTORIAL + NOTICES: drawing ----------
    List<String> wrapText(Graphics2D g, String text, int maxWidth, Font font) {
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (metrics.stringWidth(candidate) > maxWidth && line.length() > 0) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    void renderTutorial(Graphics2D g) {
        if (!tutorialActive || tutorialStep >= TUTORIAL_TITLES.length) return;
        int total = TUTORIAL_TITLES.length;
        int w = 390;
        Font body = new Font("SansSerif", Font.PLAIN, 12);
        List<String> lines = wrapText(g, TUTORIAL_TEXT[tutorialStep], w - 40, body);
        int h = 66 + lines.size() * 17 + 26;
        boolean indoors = insideBuilding != null;
        int x = indoors ? 20 : WORLD_WIDTH - w - 24;
        int y = indoors ? WORLD_HEIGHT - h - 108 : 214;
        g.setColor(new Color(8, 15, 23, 238));
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(x, y, w, h, 12, 12);
        g.setColor(new Color(244, 153, 75));
        g.fillRoundRect(x, y + 6, 4, h - 12, 4, 4);

        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(244, 183, 127));
        g.drawString("TUTORIAL  " + (tutorialStep + 1) + " / " + total, x + 20, y + 22);
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.setColor(new Color(244, 244, 236));
        g.drawString(TUTORIAL_TITLES[tutorialStep], x + 20, y + 44);
        g.setFont(body);
        g.setColor(new Color(214, 226, 230));
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(lines.get(i), x + 20, y + 68 + i * 17);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 9));
        g.setColor(new Color(151, 177, 188));
        g.drawString("T  SKIP TUTORIAL", x + 20, y + h - 11);
        for (int i = 0; i < total; i++) {
            g.setColor(i <= tutorialStep ? new Color(244, 153, 75) : new Color(70, 96, 110));
            g.fillOval(x + w - 20 - (total - i) * 11, y + h - 18, 7, 7);
        }
    }

    void renderNotices(Graphics2D g) {
        long now = System.currentTimeMillis();
        Font font = new Font("SansSerif", Font.BOLD, 12);
        int y = WORLD_HEIGHT - 14;
        for (int i = notices.size() - 1; i >= 0; i--) {
            Notice n = notices.get(i);
            if (now > n.expireMillis) {
                notices.remove(n);
                continue;
            }
            g.setFont(font);
            int maxWidth = 470;
            int w = Math.min(maxWidth, g.getFontMetrics().stringWidth(n.text) + 44);
            int h = 30;
            int x = WORLD_WIDTH - 24 - w;
            y -= h + 6;
            g.setColor(new Color(8, 15, 23, 232));
            g.fillRoundRect(x, y, w, h, 10, 10);
            g.setColor(n.color);
            g.fillRoundRect(x, y, 4, h, 4, 4);
            g.drawRoundRect(x, y, w, h, 10, 10);
            g.setColor(new Color(236, 241, 238));
            drawFittedString(g, n.text, x + 16, y + 20, w - 28, font);
        }
    }

    // ---------- PAUSE MENU: settings page ----------
    void renderPauseSettings(Graphics2D g) {
        int panelW = 540, panelH = 380;
        int px = (WORLD_WIDTH - panelW) / 2, py = (WORLD_HEIGHT - panelH) / 2;
        g.setPaint(new GradientPaint(px, py, new Color(15, 27, 40, 252), px, py + panelH, new Color(20, 36, 49, 250)));
        g.fillRoundRect(px, py, panelW, panelH, 16, 16);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(px, py, panelW, panelH, 16, 16);
        g.setColor(new Color(244, 153, 75));
        g.fillRoundRect(px, py, panelW, 4, 8, 8);
        g.setFont(new Font("SansSerif", Font.BOLD, 22));
        g.setColor(new Color(244, 244, 236));
        g.drawString("SETTINGS", px + 26, py + 46);
        String[] names = {"MUSIC", "SOUND EFFECTS", "MUTE ALL SOUND", "BACK"};
        for (int i = 0; i < 4; i++) {
            int ry = py + 74 + i * 62;
            boolean selected = i == pauseSetRow;
            g.setColor(selected ? new Color(36, 58, 70, 235) : new Color(24, 40, 52, 200));
            g.fillRoundRect(px + 16, ry, panelW - 32, 54, 10, 10);
            g.setColor(selected ? new Color(244, 153, 75) : new Color(70, 96, 110, 160));
            g.drawRoundRect(px + 16, ry, panelW - 32, 54, 10, 10);
            g.setFont(new Font("SansSerif", Font.BOLD, 14));
            g.setColor(new Color(236, 241, 238));
            g.drawString(names[i], px + 34, ry + 22);
            if (i < 2) {
                float v = i == 0 ? Settings.music : Settings.sfx;
                int bx = px + 34, by = ry + 32, bw = panelW - 34 * 2 - 70;
                g.setColor(new Color(10, 20, 28));
                g.fillRoundRect(bx, by, bw, 10, 6, 6);
                g.setColor(selected ? new Color(244, 153, 75) : new Color(132, 207, 228));
                g.fillRoundRect(bx, by, Math.max(6, Math.round(bw * v)), 10, 6, 6);
                g.setColor(new Color(236, 241, 238));
                g.fillOval(bx + Math.round(bw * v) - 6, by - 3, 16, 16);
                g.setFont(new Font("SansSerif", Font.BOLD, 14));
                g.drawString(Math.round(v * 100) + "%", px + panelW - 34 - 50, by + 10);
            } else if (i == 2) {
                g.setFont(new Font("SansSerif", Font.BOLD, 13));
                g.setColor(soundOn ? new Color(132, 214, 165) : new Color(240, 140, 115));
                g.drawString(soundOn ? "SOUND ON  (M)" : "MUTED  (M)", px + 34, ry + 42);
            } else {
                g.setFont(new Font("SansSerif", Font.PLAIN, 11));
                g.setColor(new Color(151, 177, 188));
                g.drawString("Back to the pause menu (ESC).", px + 34, ry + 42);
            }
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(244, 183, 127));
        g.drawString("W / S  SELECT     A / D  ADJUST     E / ENTER  CONFIRM     ESC  BACK", px + 26, py + panelH - 18);
    }

    // ---------- PAUSE MENU: drawing ----------
    void renderPauseMenu(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 165));
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
        if (pauseSettingsOpen) {
            renderPauseSettings(g);
            return;
        }
        int rows = PAUSE_ITEMS.length, rowH = 54;
        int panelW = 540, panelH = 96 + rows * rowH + 104;
        int px = (WORLD_WIDTH - panelW) / 2, py = (WORLD_HEIGHT - panelH) / 2;
        g.setPaint(new GradientPaint(px, py, new Color(15, 27, 40, 252), px, py + panelH, new Color(20, 36, 49, 250)));
        g.fillRoundRect(px, py, panelW, panelH, 16, 16);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(px, py, panelW, panelH, 16, 16);
        g.setColor(new Color(244, 153, 75));
        g.fillRoundRect(px, py, panelW, 4, 8, 8);
        g.setFont(new Font("SansSerif", Font.BOLD, 22));
        g.setColor(new Color(244, 244, 236));
        g.drawString("PAUSED", px + 26, py + 46);
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.setColor(new Color(163, 188, 196));
        g.drawString((endlessMode ? "Day " + day + "  ·  endless  ·  saved " + dischargedCount + "  ·  lost " + (lostCount - lostBaseline) + "/" + LOSE_DEATHS
                : "Day " + day + "/" + WIN_DAYS + "  ·  saved " + dischargedCount + "/" + WIN_DISCHARGED + "  ·  lost " + lostCount + "/" + LOSE_DEATHS)
                + "  ·  score " + String.format("%,d", score), px + 26, py + 68);

        for (int i = 0; i < rows; i++) {
            int ry = py + 86 + i * rowH;
            boolean selected = i == pauseMenuRow;
            boolean danger = i == rows - 1;
            g.setColor(selected ? new Color(36, 58, 70, 235) : new Color(24, 40, 52, 200));
            g.fillRoundRect(px + 16, ry, panelW - 32, rowH - 8, 10, 10);
            g.setColor(selected ? (danger ? new Color(225, 112, 83) : new Color(244, 153, 75)) : new Color(70, 96, 110, 160));
            g.drawRoundRect(px + 16, ry, panelW - 32, rowH - 8, 10, 10);
            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            g.setColor(danger ? new Color(240, 150, 125) : new Color(236, 241, 238));
            g.drawString(PAUSE_ITEMS[i], px + 34, ry + 20);
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(151, 177, 188));
            g.drawString(PAUSE_HINTS[i], px + 34, ry + 36);
        }
        int fy = py + 86 + rows * rowH + 6;
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(244, 183, 127));
        g.drawString("W / S  SELECT     E / ENTER  CONFIRM     BACKSPACE  RESUME", px + 26, fy + 14);
        g.setColor(new Color(214, 190, 170));
        drawFittedString(g, "IN MEMORY:  " + (memorial.isEmpty() ? "nobody lost yet." : memorialSummary()), px + 26, fy + 66, panelW - 52, new Font("SansSerif", Font.PLAIN, 11));
        if (!pauseMessage.isEmpty()) {
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            g.setColor(new Color(245, 200, 112));
            g.drawString(pauseMessage, px + 26, fy + 38);
        }
    }

    /** Writes the whole shelter to ~/.quarantine_haven/savegame.properties. Returns false if that failed. */
    /**
     * Called by the main menu's "New Game" (after the player confirmed): wipes the save file and puts everything back
     * to day 1 - supplies, staff, patients, weather, tutorial and all.
     */
    public synchronized void startNewGame() {
        if (!demoMode) {                               // a demo run never touches the real save
            try {
                Files.deleteIfExists(savePath());
            } catch (Exception ignored) {
                // nothing to delete
            }
        }
        demoMode = false;
        demoScene = -1;
        resetToDayOne();
    }

    void resetToDayOne() {
        long now = System.currentTimeMillis();
        transitionStartNanos = 0L;
        transitionAction = null;
        pauseMenuOpen = false;
        pauseConfirmErase = false;
        hirePanelOpen = false;
        storagePanelOpen = false;
        talkTarget = null;
        skipSaveOnExit = false;

        day = 1;
        score = 300;
        currencyPoints = 350;
        power = 98;
        waste = 22;
        stackedTrashCount = 0;
        food = 120;
        water = 120;
        medicine = 60;
        materials = 40;
        masks = 4;
        isolationWard.clear();
        history.clear();
        samples.clear();
        historyLastDay = 0;
        infectionsToday = infectionsTotal = 0;
        peakSick = peakSickDay = 0;
        endReportOpen = false;
        secondsRemaining = DAY_DURATION_SECONDS;
        lastTickTime = now;
        lastAutosaveMillis = now;
        int[] startStored = {200, 200, 100, 60};
        int[] startRestock = {120, 120, 60, 40};
        for (int i = 0; i < 4; i++) {
            storedStock[i] = startStored[i];
            restockBelow[i] = startRestock[i];
            autoRestock[i] = false;
            lowSupplyWarned[i] = false;
        }
        storageLastAction = "";
        storagePanelRow = 0;

        nextPatientId = 1;
        dischargedCount = 0;
        lostCount = 0;
        endlessMode = false;
        lostBaseline = 0;
        wonGrade = "";
        memorial.clear();
        endScreenOpen = false;
        runWon = false;
        departedPatients.clear();
        patients.clear();
        doctors.clear();
        guards.clear();
        receptionists.clear();
        notices.clear();
        float[][] startSpots = {{360, 400}, {620, 392}, {820, 408}};
        for (int i = 0; i < START_PATIENTS; i++) {
            PatientData pd = new PatientData(nextPatientId++, startSpots[i][0], startSpots[i][1], false, 1);
            pd.needTimer = now;
            patients.add(pd);
        }
        doctors.add(new DoctorData(300, 430, false, 1));
        DoctorData wardTwoDoctor = new DoctorData(400, 450, true, 2);
        wardTwoDoctor.ward = 1;
        doctors.add(wardTwoDoctor);
        guards.add(new GuardData(208, 440));
        guards.add(new GuardData(600, 450));
        for (GuardData guard : guards) guard.flashlightAngle = Math.PI / 2;
        for (int w = 0; w < 2; w++) for (int f = 1; f <= 3; f++) receptionists.add(new ReceptionistData(RECEPTION_X, RECEPTION_Y, f, w));
        addJenny();

        // weather and yard
        puddles.clear();
        fallingLeaves.clear();
        leafPiles.clear();
        weather = WEATHER_CLEAR;
        rainIntensity = 0f;
        rainEndedMillis = 0L;
        nextWeatherChangeMillis = now + 75_000L;
        nextPuddleMillis = 0L;
        overseerTool = TOOL_NONE;

        // the overseer, trucks and hiring
        overseerX = 580;
        overseerY = 420;
        insideBuilding = null;
        currentFloor = 1;
        supplyTruckActive = false;
        garbageTruckActive = false;
        hireVehicleActive = false;
        hirePendingSpawn = false;
        hiredRoleName = "";
        hireDelivered = false;

        // the tutorial starts over
        tutorialActive = true;
        tutorialStep = 0;
        tutorialStepStartMillis = now;
        tutMoveDist = 0f;
        tutEnteredWard = false;
        tutEnteredStorage = false;
        tutHireSeen = false;
        tutDoctorPressed = false;
        tutRecallPressed = false;
        tutZoomPressed = tutGuardCalled = tutMetJenny = tutMasksPressed = false;
        java.util.Arrays.fill(tutTaskPressed, false);
        tutPatient = null;

        popTexts.clear();
        summaryOpen = false;
        decisionCard = null;
        pendingCard = null;
        priorityWard = -1;
        lateTruckPending = false;
        blackoutTonight = false;
        stormDay = false;
        runawayAtSeconds = -1;
        lastEventType = -1;
        rollDailyGoals();
        currentEvent = "Welcome to Quarantine Haven! Follow the tutorial card (press T to skip it).";
        addNotice("New game started. Goal: survive " + WIN_DAYS + " days or send " + WIN_DISCHARGED + " residents home.", new Color(132, 214, 165));
    }

    synchronized boolean saveGame() {
        if (demoMode) return true;                     // demo mode never writes a save
        try {
            Properties pr = new Properties();
            put(pr, "version", 1);
            put(pr, "day", day);
            put(pr, "score", score);
            put(pr, "currencyPoints", currencyPoints);
            put(pr, "power", power);
            put(pr, "waste", waste);
            put(pr, "food", food);
            put(pr, "water", water);
            put(pr, "medicine", medicine);
            put(pr, "materials", materials);
            put(pr, "secondsRemaining", secondsRemaining);
            put(pr, "overseerX", overseerX);
            put(pr, "overseerY", overseerY);
            put(pr, "overseerTool", overseerTool);
            put(pr, "insideBuilding", insideBuilding == null ? "" : insideBuilding);
            put(pr, "currentFloor", currentFloor);
            put(pr, "nextPatientId", nextPatientId);
            put(pr, "dischargedCount", dischargedCount);
            put(pr, "lateTruckPending", lateTruckPending);
            put(pr, "blackoutTonight", blackoutTonight);
            put(pr, "priorityWard", priorityWard);
            put(pr, "lostCount", lostCount);
            put(pr, "endless", endlessMode);
            put(pr, "lostBaseline", lostBaseline);
            put(pr, "wonGrade", wonGrade);
            put(pr, "memorialCount", memorial.size());
            for (int mi = 0; mi < memorial.size(); mi++) {
                put(pr, "memorial." + mi, memorial.get(mi).name + "|" + memorial.get(mi).day + "|" + memorial.get(mi).cause);
            }
            put(pr, "tutorialActive", tutorialActive);
            put(pr, "tutorialStep", tutorialStep);
            int pendingTrash = stackedTrashCount;
            for (GuardData gd : guards) if (gd.carrying || gd.inStorage) pendingTrash++;   // trash already bagged
            put(pr, "stackedTrashCount", pendingTrash);
            for (int i = 0; i < 4; i++) {
                put(pr, "stock." + i, storedStock[i]);
                put(pr, "autoRestock." + i, autoRestock[i]);
                put(pr, "restockBelow." + i, restockBelow[i]);
            }
            if (hireVehicleActive && !hireDelivered) put(pr, "hirePending", hiredRoleName);   // paid for, not yet arrived

            put(pr, "masks", masks);
            put(pr, "infectionsToday", infectionsToday);
            put(pr, "infectionsTotal", infectionsTotal);
            put(pr, "peakSick", peakSick);
            put(pr, "peakSickDay", peakSickDay);
            put(pr, "historyLastDay", historyLastDay);
            StringBuilder hb = new StringBuilder();
            for (int[] h : history) { if (hb.length() > 0) hb.append(';'); for (int hi = 0; hi < h.length; hi++) hb.append(hi > 0 ? "," : "").append(h[hi]); }
            put(pr, "history", hb.toString());
            StringBuilder sb2 = new StringBuilder();
            int skip = Math.max(1, samples.size() / 500);
            for (int si = 0; si < samples.size(); si += skip) { int[] h = samples.get(si); if (sb2.length() > 0) sb2.append(';'); for (int hi = 0; hi < h.length; hi++) sb2.append(hi > 0 ? "," : "").append(h[hi]); }
            put(pr, "samples", sb2.toString());
            int n = 0;
            List<PatientData> savedPatients = new ArrayList<>(patients);
            savedPatients.addAll(isolationWard);
            for (PatientData pd : savedPatients) {
                String k = "patient." + n + ".";
                put(pr, k + "iso", isolationWard.contains(pd));
                put(pr, k + "friend", pd.friendId);
                put(pr, k + "id", pd.id);
                put(pr, k + "x", pd.posX);
                put(pr, k + "y", pd.currentY);
                put(pr, k + "inside", pd.isInside);
                put(pr, k + "floor", pd.floor);
                put(pr, k + "ward", pd.ward);
                put(pr, k + "need", pd.need);
                put(pr, k + "hp", pd.hp);
                put(pr, k + "arrivalDay", pd.arrivalDay);
                put(pr, k + "arriving", pd.arriving);
                put(pr, k + "leaving", pd.leaving);
                put(pr, k + "exiting", pd.exiting);
                put(pr, k + "ordered", pd.orderedToRoom);
                put(pr, k + "roomIndex", pd.roomIndex);
                put(pr, k + "roomX", pd.roomX);
                put(pr, k + "roomY", pd.roomY);
                put(pr, k + "roomFloor", pd.roomFloor);
                put(pr, k + "destInside", pd.destInside);
                put(pr, k + "destFloor", pd.destFloor);
                put(pr, k + "tx", pd.targetX);
                put(pr, k + "ty", pd.targetY);
                ensurePatientTraits(pd);
                put(pr, k + "name", pd.name);
                put(pr, k + "likes", pd.likes);
                put(pr, k + "restless", pd.restless);
                put(pr, k + "waiting", pd.waitingFor);
                put(pr, k + "chats", pd.chatCount);
                n++;
            }
            put(pr, "patientCount", n);
            n = 0;
            for (DoctorData dd : doctors) {
                String k = "doctor." + n + ".";
                put(pr, k + "x", dd.posX);
                put(pr, k + "y", dd.currentY);
                put(pr, k + "inside", dd.isInside);
                put(pr, k + "floor", dd.floor);
                put(pr, k + "ward", dd.ward);
                put(pr, k + "name", nameOf(dd));
                put(pr, k + "likes", likesOf(dd));
                n++;
            }
            put(pr, "doctorCount", n);
            n = 0;
            for (GuardData gd : guards) {
                String k = "guard." + n + ".";
                put(pr, k + "x", (gd.inStorage || gd.carrying) ? TRASH_DOOR_X : gd.isInside ? (gd.ward == 1 ? door2X : door1X) : gd.posX);
                put(pr, k + "y", (gd.inStorage || gd.carrying) ? TRASH_DOOR_Y : gd.isInside ? door1Y + 30f : gd.currentY);
                put(pr, k + "angle", gd.flashlightAngle);
                put(pr, k + "duty", gd.duty);
                put(pr, k + "name", nameOf(gd));
                put(pr, k + "likes", likesOf(gd));
                n++;
            }
            put(pr, "guardCount", n);
            for (int ri = 0; ri < receptionists.size(); ri++) {
                ReceptionistData rd = receptionists.get(ri);
                put(pr, "receptionist." + ri + ".name", nameOf(rd));
                put(pr, "receptionist." + ri + ".likes", likesOf(rd));
            }

            Path file = savePath();
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("savegame.tmp");
            try (java.io.OutputStream out = Files.newOutputStream(tmp)) {
                pr.store(out, "Quarantine Haven save");
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicNotSupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception ex) {
            System.err.println("Could not save the game: " + ex);
            return false;
        }
    }

    /** Restores the saved shelter, if there is one. Returns true when a save was loaded. */
    synchronized boolean loadGame() {
        Path file = savePath();
        if (!Files.isRegularFile(file)) return false;
        try {
            Properties pr = new Properties();
            try (InputStream in = Files.newInputStream(file)) {
                pr.load(in);
            }
            if (getI(pr, "version", 0) != 1) return false;

            day = getI(pr, "day", day);
            score = getI(pr, "score", score);
            currencyPoints = getI(pr, "currencyPoints", currencyPoints);
            power = getI(pr, "power", power);
            waste = getI(pr, "waste", waste);
            food = getI(pr, "food", food);
            water = getI(pr, "water", water);
            medicine = getI(pr, "medicine", medicine);
            materials = getI(pr, "materials", materials);
            secondsRemaining = Math.max(1, Math.min(DAY_DURATION_SECONDS, getI(pr, "secondsRemaining", secondsRemaining)));
            stackedTrashCount = getI(pr, "stackedTrashCount", 0);
            nextPatientId = getI(pr, "nextPatientId", nextPatientId);
            dischargedCount = getI(pr, "dischargedCount", 0);
            lateTruckPending = getB(pr, "lateTruckPending", false);
            blackoutTonight = getB(pr, "blackoutTonight", false);
            priorityWard = getI(pr, "priorityWard", -1);
            lostCount = getI(pr, "lostCount", 0);
            endlessMode = getB(pr, "endless", false);
            lostBaseline = getI(pr, "lostBaseline", 0);
            wonGrade = pr.getProperty("wonGrade", "");
            memorial.clear();
            int memCount = getI(pr, "memorialCount", 0);
            for (int mi = 0; mi < memCount; mi++) {
                String[] parts = pr.getProperty("memorial." + mi, "").split("\\|");
                if (parts.length < 3) continue;
                Memorial mm = new Memorial();
                mm.name = parts[0];
                mm.day = Integer.parseInt(parts[1].trim());
                mm.cause = parts[2];
                memorial.add(mm);
            }
            endScreenOpen = false;
            for (int i = 0; i < 4; i++) {
                storedStock[i] = getI(pr, "stock." + i, storedStock[i]);
                autoRestock[i] = getB(pr, "autoRestock." + i, autoRestock[i]);
                restockBelow[i] = getI(pr, "restockBelow." + i, restockBelow[i]);
            }

            patients.clear();
            isolationWard.clear();
            masks = getI(pr, "masks", 4);
            infectionsToday = getI(pr, "infectionsToday", 0);
            infectionsTotal = getI(pr, "infectionsTotal", 0);
            peakSick = getI(pr, "peakSick", 0);
            peakSickDay = getI(pr, "peakSickDay", 0);
            historyLastDay = getI(pr, "historyLastDay", 0);
            history.clear();
            samples.clear();
            for (String row : pr.getProperty("history", "").split(";")) {
                try { String[] c = row.split(","); if (c.length < 9) continue; int[] h = new int[c.length]; for (int ci = 0; ci < c.length; ci++) h[ci] = Integer.parseInt(c[ci].trim()); history.add(h); } catch (Exception ignored) { }
            }
            for (String row : pr.getProperty("samples", "").split(";")) {
                try { String[] c = row.split(","); if (c.length < 6) continue; int[] h = new int[c.length]; for (int ci = 0; ci < c.length; ci++) h[ci] = Integer.parseInt(c[ci].trim()); samples.add(h); } catch (Exception ignored) { }
            }
            int count = getI(pr, "patientCount", 0);
            for (int i = 0; i < count; i++) {
                String k = "patient." + i + ".";
                PatientData pd = new PatientData(getI(pr, k + "id", i + 1), getF(pr, k + "x", 400f), getF(pr, k + "y", 400f),
                        getB(pr, k + "inside", false), getI(pr, k + "floor", 1));
                pd.need = pr.getProperty(k + "need", "HEALTHY");
                pd.hp = getF(pr, k + "hp", 100f);
                pd.arrivalDay = getI(pr, k + "arrivalDay", 1);
                pd.arriving = getB(pr, k + "arriving", false);
                pd.leaving = getB(pr, k + "leaving", false);
                pd.exiting = getB(pr, k + "exiting", false);
                pd.orderedToRoom = getB(pr, k + "ordered", false);
                pd.roomIndex = getI(pr, k + "roomIndex", -1);
                pd.roomX = getF(pr, k + "roomX", 0f);
                pd.roomY = getF(pr, k + "roomY", 0f);
                pd.roomFloor = getI(pr, k + "roomFloor", 1);
                pd.destInside = getB(pr, k + "destInside", pd.isInside);
                pd.destFloor = getI(pr, k + "destFloor", pd.floor);
                pd.targetX = getF(pr, k + "tx", pd.posX);
                pd.targetY = getF(pr, k + "ty", pd.currentY);
                pd.name = pr.getProperty(k + "name", "");
                pd.likes = pr.getProperty(k + "likes", "");
                pd.waitingFor = pr.getProperty(k + "waiting", "");
                pd.chatCount = getI(pr, k + "chats", 0);
                pd.ward = getI(pr, k + "ward", 0);
                pd.friendId = getI(pr, k + "friend", -1);
                if (getB(pr, k + "iso", false)) { pd.isoSince = System.currentTimeMillis(); isolationWard.add(pd); }
                else patients.add(pd);
                ensurePatientTraits(pd);                 // fills a missing name / likes, rolls restlessness
                if (pr.getProperty(k + "restless") != null) pd.restless = getB(pr, k + "restless", pd.restless);
            }
            doctors.clear();
            count = getI(pr, "doctorCount", 0);
            for (int i = 0; i < count; i++) {
                String k = "doctor." + i + ".";
                DoctorData dd = new DoctorData(getF(pr, k + "x", 300f), getF(pr, k + "y", 430f),
                        getB(pr, k + "inside", false), getI(pr, k + "floor", 1));
                dd.name = pr.getProperty(k + "name", "");
                dd.ward = getI(pr, k + "ward", 0);
                dd.likes = pr.getProperty(k + "likes", "");
                doctors.add(dd);
            }
            guards.clear();
            count = getI(pr, "guardCount", 0);
            for (int i = 0; i < count; i++) {
                String k = "guard." + i + ".";
                GuardData gd = new GuardData(getF(pr, k + "x", 600f), getF(pr, k + "y", 450f));
                gd.flashlightAngle = getF(pr, k + "angle", (float) (Math.PI / 2));
                gd.duty = getI(pr, k + "duty", 0);
                gd.name = pr.getProperty(k + "name", "");
                gd.likes = pr.getProperty(k + "likes", "");
                guards.add(gd);
            }

            for (int ri = 0; ri < receptionists.size(); ri++) {
                ReceptionistData rd = receptionists.get(ri);
                rd.name = pr.getProperty("receptionist." + ri + ".name", rd.name);
                rd.likes = pr.getProperty("receptionist." + ri + ".likes", rd.likes);
            }
            overseerTool = Math.max(0, Math.min(2, getI(pr, "overseerTool", 0)));
            String building = pr.getProperty("insideBuilding", "");
            insideBuilding = building.isEmpty() ? null : building;
            currentFloor = getI(pr, "currentFloor", 1);
            overseerX = getI(pr, "overseerX", overseerX);
            overseerY = getI(pr, "overseerY", overseerY);

            String pendingHire = pr.getProperty("hirePending", "");
            if (!pendingHire.isEmpty()) {          // a paid-for hire that hadn't arrived yet: send the van again
                hiredRoleName = pendingHire;
                hireDelivered = false;
                hireVehicleActive = true;
                hirePendingSpawn = true;
            }

            // tutorial: pick up where it was (or stay off)
            tutorialActive = getB(pr, "tutorialActive", false) && day == 1;
            tutorialStep = getI(pr, "tutorialStep", 0);
            tutPatient = null;
            if (tutorialActive) {
                tutEnteredWard = tutorialStep >= 3;
                tutMoveDist = tutorialStep >= 1 ? 200f : 0f;
                if (tutorialStep == 4) {
                    for (PatientData pd : patients) if (!pd.need.equals("HEALTHY")) tutPatient = pd;
                }
                tutorialStepStartMillis = System.currentTimeMillis();
            } else {
                long now = System.currentTimeMillis();
                for (PatientData pd : patients) pd.needTimer = now;
            }

            lastTickTime = System.currentTimeMillis();
            currentEvent = "Welcome back, Overseer. Day " + day + " - your progress was loaded.";
            return true;
        } catch (Exception ex) {
            System.err.println("Could not load the save game (starting fresh): " + ex);
            return false;
        }
    }

    // ---------- HIRE MENU: drawing ----------
    void renderHirePanel(Graphics2D g) {
        int rows = HIRE_ROLES.length;
        int rowH = 74;
        int panelW = 560;
        int panelH = 58 + rows * rowH + 78;
        int panelX = (WORLD_WIDTH - panelW) / 2;
        int panelY = (WORLD_HEIGHT - panelH) / 2;
        g.setColor(new Color(0, 0, 0, 140));
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
        g.setPaint(new GradientPaint(panelX, panelY, new Color(15, 27, 40, 252), panelX, panelY + panelH, new Color(20, 36, 49, 250)));
        g.fillRoundRect(panelX, panelY, panelW, panelH, 16, 16);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(panelX, panelY, panelW, panelH, 16, 16);
        g.setColor(new Color(244, 153, 75));
        g.fillRoundRect(panelX, panelY, panelW, 4, 8, 8);

        g.setFont(new Font("SansSerif", Font.BOLD, 18));
        g.setColor(new Color(244, 244, 236));
        g.drawString("HIRE STAFF", panelX + 22, panelY + 34);
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.setColor(new Color(245, 200, 112));
        String balance = "SUPPLY POINTS  " + String.format("%,d", currencyPoints);
        g.drawString(balance, panelX + panelW - 22 - g.getFontMetrics().stringWidth(balance), panelY + 33);

        for (int row = 0; row < rows; row++) {
            int ry = panelY + 50 + row * rowH;
            boolean selected = row == hirePanelRow;
            boolean affordable = currencyPoints >= HIRE_COSTS[row];
            g.setColor(selected ? new Color(36, 58, 70, 235) : new Color(24, 40, 52, 200));
            g.fillRoundRect(panelX + 14, ry, panelW - 28, rowH - 8, 10, 10);
            g.setColor(selected ? new Color(244, 153, 75) : new Color(70, 96, 110, 160));
            g.drawRoundRect(panelX + 14, ry, panelW - 28, rowH - 8, 10, 10);

            g.setColor(HIRE_COLORS[row]);
            g.fillOval(panelX + 32, ry + 16, 12, 12);
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            g.setColor(new Color(151, 177, 188));
            g.drawString("[" + (row + 1) + "]", panelX + 52, ry + 27);
            g.setFont(new Font("SansSerif", Font.BOLD, 17));
            g.setColor(new Color(236, 241, 238));
            g.drawString(HIRE_ROLES[row].toUpperCase(), panelX + 82, ry + 28);
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(163, 188, 196));
            drawFittedString(g, HIRE_DESCRIPTIONS[row], panelX + 52, ry + 49, panelW - 52 - 150,
                    new Font("SansSerif", Font.PLAIN, 11));

            g.setFont(new Font("SansSerif", Font.BOLD, 20));
            g.setColor(affordable ? new Color(245, 200, 112) : new Color(225, 112, 83));
            String cost = HIRE_COSTS[row] + " pts";
            g.drawString(cost, panelX + panelW - 34 - g.getFontMetrics().stringWidth(cost), ry + 36);
        }

        int fy = panelY + 50 + rows * rowH + 8;
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(244, 183, 127));
        g.drawString("W / S  SELECT     E / ENTER  HIRE     1 / 2  QUICK HIRE     ESC / H  CLOSE", panelX + 24, fy + 12);
        g.setColor(new Color(236, 241, 238));
        drawFittedString(g, currentEvent, panelX + 24, fy + 36, panelW - 48, new Font("SansSerif", Font.BOLD, 11));
    }

    void renderInteractionPrompt(Graphics2D g) {
        String prompt = null;
        Rectangle playerBounds = actorBoundsAt(overseerX, overseerY);
        if (insideBuilding == null) {
            int entrance = nearbyBuildingEntrance(playerBounds);
            if (entrance >= 0) prompt = "E  ENTER " + buildingNames[entrance];
            int standIdx = nearbyToolStand(playerBounds);
            if (prompt == null && standIdx >= 0) prompt = (overseerTool == standIdx + 1 ? "E  PUT BACK " : "E  TAKE ") + TOOL_NAMES[standIdx + 1];
            if (prompt == null && toolTargetNear()) prompt = overseerTool == TOOL_MOP ? "F  MOP THE PUDDLE" : "F  SWEEP THE LEAVES";
        } else if (isStorageRoom()) {
            if (!storagePanelOpen) prompt = storagePromptFor(playerBounds);
        } else if (playerBounds.intersects(indoorStairsUp)) {
            prompt = currentFloor < 3 ? "E  GO UP  ·  FLOOR " + (currentFloor + 1) : "E  TOP FLOOR";
        } else if (playerBounds.intersects(indoorStairsDown)) {
            prompt = currentFloor > 1 ? "E  GO DOWN  ·  FLOOR " + (currentFloor - 1) : "E  GROUND FLOOR";
        } else if (playerBounds.intersects(receptionZone)) {
            prompt = "E  TALK TO RECEPTIONIST";
        } else if (currentFloor == 1 && playerBounds.intersects(indoorExit)) {
            prompt = "E  EXIT SHELTER";
        }
        if (talkTarget != null) return;     // the conversation panel is open
        NavActor chatPartner = findTalkTarget();
        if (chatPartner != null) prompt = "E  TALK TO " + nameOf(chatPartner).toUpperCase();
        if (prompt == null) return;
        Font font = new Font("SansSerif", Font.BOLD, 15);
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        int width = metrics.stringWidth(prompt) + 24;
        int height = metrics.getHeight() + 12;
        BufferedImage promptFrame = currentOverseerFrame();
        BufferedImage widthSource = promptFrame != null ? promptFrame : overseerSheet;
        int spriteWidth = widthSource == null ? PLAYER_WIDTH
                : Math.max(1, (int) Math.round(OVERSEER_DRAW_HEIGHT * widthSource.getWidth() /
                (double) widthSource.getHeight()));
        int spriteLeft = overseerX + PLAYER_WIDTH / 2 - spriteWidth / 2;
        int spriteTop = overseerY + PLAYER_HEIGHT - OVERSEER_DRAW_HEIGHT;
        int minimumPromptY = 24;
        int boxX = overseerX + PLAYER_WIDTH / 2 - width / 2;
        int boxY = spriteTop - height - 12;
        if (boxY < minimumPromptY) {
            int rightX = spriteLeft + spriteWidth + 12;
            boxX = rightX + width <= WORLD_WIDTH - 10
                    ? rightX : spriteLeft - width - 12;
            boxY = spriteTop + (OVERSEER_DRAW_HEIGHT - height) / 2;
        }
        boxX = Math.max(10, Math.min(WORLD_WIDTH - width - 10, boxX));
        boxY = Math.max(minimumPromptY, Math.min(WORLD_HEIGHT - height - 8, boxY));
        g.setColor(new Color(10, 20, 28, 225));
        g.fillRoundRect(boxX, boxY, width, height, 12, 12);
        g.setColor(new Color(244, 153, 75));
        g.drawRoundRect(boxX, boxY, width, height, 12, 12);
        g.setColor(new Color(247, 245, 236));
        g.drawString(prompt, boxX + 12, boxY + 6 + metrics.getAscent());
    }

    // ---------- ICON HUD: icons + numbers instead of words (less clutter, everything still on screen) ----------
    static final class HudCell {
        String icon, text, sub;
        Color color = HudDraw.TEXT, textColor = HudDraw.TEXT;
        float frac = -1f;
        boolean warn, badge, divider;
        int w;
        String tipTitle, tipBody;       // shown when the mouse hovers over this cell
    }

    static final class HudPill {
        String icon, text;
        Color accent = new Color(107, 177, 196);
        boolean keyF;
        int w;
        String tipTitle, tipBody;       // shown when the mouse hovers over this pill
    }

    HudCell hudCell(String icon, String text, Color textColor) {
        HudCell c = new HudCell();
        c.icon = icon;
        c.text = text;
        c.textColor = textColor;
        return c;
    }

    /** Attaches the hover description to a cell and hands the cell back. */
    HudCell withTip(HudCell c, String title, String body) {
        c.tipTitle = title;
        c.tipBody = body;
        return c;
    }

    HudPill withTip(HudPill p, String title, String body) {
        p.tipTitle = title;
        p.tipBody = body;
        return p;
    }

    void renderHud(Graphics2D g) {
        boolean indoors = insideBuilding != null;
        int px = 16, py = 10, pw = WORLD_WIDTH - 32, ph = 46;
        HudDraw.panel(g, px, py, pw, ph);
        float elapsed = Math.max(0f, Math.min(1f, 1f - secondsRemaining / (float) DAY_DURATION_SECONDS));
        g.setColor(new Color(10, 20, 28));
        g.fillRect(px + 12, py + ph - 5, pw - 24, 2);
        g.setColor(HudDraw.ORANGE);
        g.fillRect(px + 12, py + ph - 5, Math.round((pw - 24) * elapsed), 2);          // how far through the day

        // ---- the cells of the top bar ----
        List<HudCell> cells = new ArrayList<>();
        HudCell dayC = new HudCell();
        dayC.badge = true;
        dayC.text = String.format("%02d", day);
        dayC.sub = endlessMode ? "∞" : "/" + WIN_DAYS;
        withTip(dayC, "Day " + day,
                "Each day lasts " + (DAY_DURATION_SECONDS / 60) + " minutes. "
                + (endlessMode ? "Endless mode: keep the shelter running for as long as you can."
                : "Keep the shelter running until day " + WIN_DAYS + ", or send " + WIN_DISCHARGED + " residents home healthy, to win."));
        cells.add(dayC);
        cells.add(withTip(hudCell("truck", String.format("%02d:%02d", secondsRemaining / 60, secondsRemaining % 60), new Color(132, 207, 228)),
                "Time left today",
                "When this reaches 00:00 a new day begins and the supply truck arrives. Residents who finished their "
                + QUARANTINE_DAYS + "-day stay go home."));

        String[] resIcons = {"food", "water", "medicine", "materials"};
        int[] stock = {food, water, medicine, materials};
        float[] cap = {200f, 200f, 120f, 120f};
        Color[] resColors = {new Color(109, 198, 146), new Color(105, 186, 225), new Color(226, 138, 128), new Color(215, 184, 126)};
        String[] resNames = {"Food", "Water", "Medicine", "Materials"};
        String[] resInfo = {
                "Feeds the residents. The supply truck refills it every day. Press 1 to hand out rations (uses 8 food + 8 water).",
                "Drinking water for the residents. The supply truck refills it every day. Press 1 to hand out rations (uses 8 food + 8 water).",
                "Used to treat sick residents. Press 2 to have staff give treatments (uses 6 medicine).",
                "Cleaning and repair supplies. Press 3 to send a guard to clear the trash (uses 5 materials)."};
        for (int i = 0; i < 4; i++) {
            boolean low = stock[i] <= LOW_SUPPLY_LEVEL[i];
            HudCell c = hudCell(resIcons[i], String.valueOf(stock[i]),
                    low ? HudDraw.BAD : stock[i] <= LOW_SUPPLY_LEVEL[i] * 2 ? HudDraw.WARN : HudDraw.TEXT);
            c.frac = stock[i] / cap[i];
            c.color = resColors[i];
            c.warn = low;
            c.divider = i == 0;
            withTip(c, resNames[i] + ": " + stock[i] + " / " + (int) cap[i],
                    resInfo[i] + (low ? "\nRunning low! Get more before it runs out." : ""));
            cells.add(c);
        }
        HudCell wasteC = hudCell("trash", waste + "%", waste >= 70 ? HudDraw.BAD : waste >= 45 ? HudDraw.WARN : HudDraw.TEXT);
        wasteC.frac = waste / 100f;
        wasteC.color = waste >= 70 ? new Color(226, 110, 90) : waste >= 45 ? new Color(230, 180, 90) : new Color(150, 170, 160);
        wasteC.warn = waste >= 85;
        if (stackedTrashCount > 0) wasteC.sub = "×" + stackedTrashCount;
        withTip(wasteC, "Waste yard: " + waste + "%",
                "Trash piling up outside. The number turns orange at 45% and red at 70%. Press 3 (uses 5 materials) to send a guard to clear it. A garbage truck also visits each day."
                + (stackedTrashCount > 0 ? "\nBags stacked in the yard: " + stackedTrashCount + "." : ""));
        cells.add(wasteC);

        int lostNow = lostCount - lostBaseline;
        HudCell pop = hudCell("person", String.valueOf(patients.size() + isolationWard.size()), new Color(213, 231, 235));
        pop.divider = true;
        withTip(pop, "Residents: " + (patients.size() + isolationWard.size()),
                "Everyone staying in the shelter right now, including anyone in isolation.");
        cells.add(pop);
        cells.add(withTip(hudCell("heart", endlessMode ? String.valueOf(dischargedCount) : dischargedCount + "/" + WIN_DISCHARGED, new Color(240, 214, 160)),
                "Sent home healthy: " + dischargedCount,
                "Residents who finish their " + QUARANTINE_DAYS + "-day stay walk out healthy."
                + (endlessMode ? "" : " Send " + WIN_DISCHARGED + " home to win.")));
        cells.add(withTip(hudCell("skull", lostNow + "/" + LOSE_DEATHS, lostNow >= LOSE_DEATHS - 1 && lostNow > 0 ? HudDraw.BAD : lostNow > 0 ? HudDraw.WARN : HudDraw.DIM),
                "Residents lost: " + lostNow + " / " + LOSE_DEATHS,
                "Residents who died. Lose " + LOSE_DEATHS + " and the shelter is shut down (game over)."));
        HudCell scoreC = hudCell("star", String.format("%,d", score), new Color(236, 224, 190));
        scoreC.divider = true;
        withTip(scoreC, "Score", "Points you earn for doing well, like handing out rations or giving treatments.");
        cells.add(scoreC);
        cells.add(withTip(hudCell("coin", String.format("%,d", currencyPoints), HudDraw.GOLD),
                "Supply points: " + String.format("%,d", currencyPoints),
                "Your spending money. You get some every new day and for finishing daily goals. Spend it on hiring staff (H) and masks (K)."));

        int total = 0;
        for (HudCell c : cells) {
            if (c.badge) {
                c.w = 38 + (c.sub != null ? 4 + HudDraw.textWidth(g, HudDraw.SMALL, c.sub) : 0);
            } else {
                c.w = 26 + 3 + (c.frac >= 0f ? 44 + 4 : 0) + HudDraw.textWidth(g, HudDraw.NUM, c.text)
                        + (c.sub != null ? 3 + HudDraw.textWidth(g, HudDraw.SMALL, c.sub) : 0);
            }
            total += c.w;
        }
        int avail = pw - 32;
        int gap = Math.max(6, (avail - total) / Math.max(1, cells.size() - 1));
        int x = px + 16;
        for (HudCell c : cells) {
            if (c.tipTitle != null) HudTips.add(x - gap / 2, py, c.w + gap, ph, c.tipTitle, c.tipBody);
            if (c.divider) {
                g.setColor(new Color(92, 119, 132, 140));
                g.fillRect(x - gap / 2, py + 11, 1, ph - 24);
            }
            if (c.badge) {
                HudDraw.dayBadge(g, x, py + 3, c.text);
                if (c.sub != null) {
                    g.setFont(HudDraw.SMALL);
                    g.setColor(HudDraw.DIM);
                    g.drawString(c.sub, x + 42, py + 28);
                }
            } else {
                HudIcons.draw(g, c.icon, x, py + 8);
                int tx = x + 29;
                if (c.frac >= 0f) {
                    HudDraw.bar(g, tx, py + 17, 44, 10, c.frac, c.color, c.warn);
                    tx += 48;
                }
                g.setFont(HudDraw.NUM);
                g.setColor(c.textColor);
                g.drawString(c.text, tx, py + 28);
                if (c.sub != null) {
                    g.setFont(HudDraw.SMALL);
                    g.setColor(HudDraw.DIM);
                    g.drawString(c.sub, tx + g.getFontMetrics(HudDraw.NUM).stringWidth(c.text) + 3, py + 28);
                }
            }
            x += c.w + gap;
        }

        // ---- second row (right): where / what's in hand / weather / contagion ----
        List<HudPill> pills = new ArrayList<>();
        if (indoors) {
            HudPill loc = new HudPill();
            loc.icon = "pin";
            loc.text = isStorageRoom() ? insideBuilding.toUpperCase() : insideBuilding.toUpperCase() + "  ·  F" + currentFloor;
            loc.accent = new Color(90, 181, 155);
            withTip(loc, "Where you are",
                    isStorageRoom() ? "You are in the " + insideBuilding + "." : "You are inside " + insideBuilding + ", floor " + currentFloor + ". Press ESC to step back out.");
            pills.add(loc);
        }
        if (overseerTool != TOOL_NONE) {
            HudPill tp = new HudPill();
            tp.icon = overseerTool == TOOL_MOP ? "mop" : "broom";
            tp.keyF = true;
            tp.accent = HudDraw.ORANGE;
            withTip(tp, overseerTool == TOOL_MOP ? "Holding: mop" : "Holding: broom",
                    (overseerTool == TOOL_MOP ? "Stand next to a puddle and press F to mop it up." : "Stand next to a leaf pile and press F to sweep it away.")
                    + "\nTools are kept on the stands in the yard.");
            pills.add(tp);
        }
        if (contagionVisible()) {
            int sick = 0;
            for (PatientData p : patients) if (contagious(p)) sick++;
            HudPill mk = new HudPill();
            mk.icon = "mask";
            mk.text = String.valueOf(masks);
            mk.accent = masks == 0 ? HudDraw.BAD : new Color(150, 225, 120);
            withTip(mk, "Masks: " + masks,
                    "Protective masks in stock (max " + MASK_CAP + "). Press K to buy 4 for 30 supply points.");
            pills.add(mk);
            HudPill bd = new HudPill();
            bd.icon = "bed";
            bd.text = isolationWard.size() + "/" + isolationBeds();
            bd.accent = isolationWard.size() >= isolationBeds() ? HudDraw.BAD : new Color(150, 225, 120);
            withTip(bd, "Isolation beds: " + isolationWard.size() + " / " + isolationBeds(),
                    "Sick residents who can spread infection can be moved to an isolation bed so they don't infect others. Stand next to one and press I."
                    + (isolationWard.size() >= isolationBeds() ? "\nAll beds are taken." : ""));
            pills.add(bd);
            HudPill th = new HudPill();
            th.icon = "therm";
            th.text = String.valueOf(sick);
            th.accent = sick > 0 ? new Color(255, 222, 149) : HudDraw.DIM;
            withTip(th, "Contagious residents: " + sick,
                    "How many residents are sick and could spread the infection right now.");
            pills.add(th);
        }
        HudPill sky = new HudPill();
        sky.icon = weather == WEATHER_RAIN ? "rain" : darkness() > 0.45 ? "moon" : "sun";
        sky.accent = weather == WEATHER_RAIN ? new Color(132, 170, 210) : darkness() > 0.45 ? new Color(150, 150, 220) : new Color(246, 206, 96);
        withTip(sky, weather == WEATHER_RAIN ? "Raining" : darkness() > 0.45 ? "Night time" : "Daytime",
                weather == WEATHER_RAIN ? "Rain leaves puddles in the yard. Grab the mop and press F next to one to clean it."
                : darkness() > 0.45 ? "It is dark outside. The lamps light the yard while the power is on."
                : "Clear weather.");
        pills.add(sky);
        if (!lampsPowered()) {
            HudPill off = new HudPill();
            off.icon = "boltoff";
            off.accent = HudDraw.BAD;
            withTip(off, "Power is out", "A storm knocked out the power, so the lamps are off tonight.");
            pills.add(off);
        }
        int pillY = py + ph + 6, pillH = 26, rx = WORLD_WIDTH - 16;
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        for (int i = pills.size() - 1; i >= 0; i--) {
            HudPill p = pills.get(i);
            int tw = p.text == null ? 0 : g.getFontMetrics().stringWidth(p.text) + 3;
            p.w = 5 + 26 + tw + (p.keyF ? 26 : 0) + 7;
            rx -= p.w;
            HudDraw.pill(g, rx, pillY, p.w, pillH, p.accent);
            if (p.tipTitle != null) HudTips.add(rx, pillY, p.w, pillH, p.tipTitle, p.tipBody);
            HudIcons.draw(g, p.icon, rx + 6, pillY);
            int cx = rx + 6 + 26 + 2;
            if (p.text != null) {
                g.setFont(new Font("SansSerif", Font.BOLD, 13));
                g.setColor(HudDraw.TEXT);
                g.drawString(p.text, cx, pillY + 18);
            }
            if (p.keyF) HudDraw.key(g, "F", rx + 6 + 26 + 2, pillY + 5);
            rx -= 6;
        }

        if (indoors) {
            if (isStorageRoom()) renderStoragePills(g);
            return;
        }
        renderBottomStrips(g);
    }

    /** Storage room only: what is sitting in the storage shelves, as icon + number. */
    void renderStoragePills(Graphics2D g) {
        String[] icons = {"food", "water", "medicine", "materials"};
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        int w = 12 + 26 + 8;
        for (int i = 0; i < 4; i++) w += 26 + 3 + g.getFontMetrics().stringWidth(String.valueOf(storedStock[i])) + 12;
        int x = 16, y = 62;
        HudDraw.pill(g, x, y, w, 26, new Color(215, 184, 126));
        HudIcons.draw(g, "shelf", x + 8, y);
        HudTips.add(x, y, 46, 26, "Storage shelves", "Supplies kept in the storage room, separate from the main stock shown in the top bar.");
        int cx = x + 8 + 26 + 8;
        for (int i = 0; i < 4; i++) {
            HudIcons.draw(g, icons[i], cx, y);
            String t = String.valueOf(storedStock[i]);
            HudTips.add(cx - 2, y, 26 + 3 + g.getFontMetrics().stringWidth(t) + 10, 26,
                    "Stored " + STORAGE_ITEM_NAMES[i].toLowerCase() + ": " + t, "How much " + STORAGE_ITEM_NAMES[i].toLowerCase() + " is on the storage shelves.");
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            g.setColor(HudDraw.TEXT);
            g.drawString(t, cx + 29, y + 18);
            cx += 26 + 3 + g.getFontMetrics().stringWidth(t) + 12;
        }
        int ly = 94;
        HudDraw.pill(g, 16, ly, 620, 28, HudDraw.ORANGE);
        HudTips.add(16, ly, 620, 28, "Latest message", "The most recent thing that happened in the shelter.");
        HudIcons.draw(g, "bell", 22, ly + 1);
        g.setColor(new Color(229, 237, 235));
        drawFittedString(g, currentEvent, 54, ly + 19, 570, new Font("SansSerif", Font.PLAIN, 11));
    }

    /** Bottom-left: the key reminders as key caps with a small picture, and the latest message. */
    void renderBottomStrips(Graphics2D g) {
        int stripY = WORLD_HEIGHT - 38;
        HudDraw.pill(g, 16, stripY, 600, 30, HudDraw.ORANGE);
        HudTips.add(16, stripY, 600, 30, "Latest message", "The most recent thing that happened in the shelter.");
        HudIcons.draw(g, "bell", 22, stripY + 2);
        g.setColor(new Color(229, 237, 235));
        drawFittedString(g, currentEvent, 54, stripY + 20, 550, new Font("SansSerif", Font.PLAIN, 11));

        int keyY = stripY - 36;
        HudDraw.pill(g, 16, keyY, 600, 30, new Color(107, 177, 196));
        // {key cap, icon, hover title, hover description}. The I and K reminders only appear once sickness is in play.
        List<String[]> keys = new ArrayList<>();
        keys.add(new String[]{"E", "hand", "E: Interact",
                "Talk to people, open doors, use stairs and pick up tools. A prompt appears above you when something is in reach."});
        keys.add(new String[]{"F", "mop", "F: Use your tool",
                "Use the mop or broom you are holding on a nearby puddle or leaf pile (in the yard only)."});
        keys.add(new String[]{"1-3", "clip", "1, 2, 3: Give orders",
                "1 = hand out rations (uses 8 food + 8 water)\n2 = give treatments (uses 6 medicine)\n3 = send a guard to clear the trash (uses 5 materials)"});
        keys.add(new String[]{"4", "mega", "4: Call someone",
                "Opens a menu to call a doctor to you."});
        keys.add(new String[]{"5", "undo", "5: Send residents to their rooms",
                "Tells every resident to walk back to their room."});
        keys.add(new String[]{"H", "hire", "H: Hire staff",
                "Opens the hiring panel. Hiring costs supply points."});
        if (contagionVisible()) {
            keys.add(new String[]{"I", "bed", "I: Isolate a sick resident",
                    "Stand next to a sick resident and press I to move them to an isolation bed."});
            keys.add(new String[]{"K", "mask", "K: Buy masks",
                    "Buys 4 masks for 30 supply points."});
        }
        keys.add(new String[]{"BKSP", "pause", "Backspace: Pause menu",
                "Pauses the game (press Backspace or Delete, or just click here). From there you can resume, save or log out."});
        int kx = 26;
        for (String[] k : keys) {
            int startX = kx;
            int kw = HudDraw.key(g, k[0], kx, keyY + 7);
            kx += kw + 2;
            HudIcons.draw(g, k[1], kx, keyY + 2);
            kx += 24 + 9;
            HudTips.add(startX - 4, keyY, kx - startX - 2, 30, k[2], k[3]);
            if (k[0].equals("BKSP")) HudTips.addClick(startX - 4, keyY, kx - startX - 2, 30, this::togglePauseFromInput);
        }
        g.setFont(HudDraw.SMALL);
        String hint = "hover for help";
        if (kx + HudDraw.textWidth(g, HudDraw.SMALL, hint) < 16 + 600 - 8) {
            g.setColor(HudDraw.DIM);
            g.drawString(hint, kx + 2, keyY + 20);
        }
    }

    /** Implemented by the finished screen: pauses, or resumes if already paused. */
    abstract void togglePauseFromInput();

    void renderInteriorHud(Graphics2D g) {
        renderHud(g);
    }

    void drawResourceCounter(Graphics2D g, int x, int baseline, String label, int value, Color color) {
        drawResourceCounter(g, x, baseline, label, value, color, 0, 0);
    }

    /** Like above, plus a small "+N stored" note (or just "+N" if the column is tight) when some of the item is in storage. */
    void drawResourceCounter(Graphics2D g, int x, int baseline, String label, int value, Color color,
                                     int stored, int columnWidth) {
        g.setColor(color);
        g.fillOval(x, baseline - 8, 7, 7);
        g.setFont(new Font("SansSerif", Font.BOLD, 9));
        g.setColor(new Color(151, 177, 188));
        g.drawString(label, x + 13, baseline - 2);
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.setColor(new Color(229, 237, 235));
        int valueX = x + 13 + g.getFontMetrics().stringWidth(label) + 7;
        g.drawString(String.valueOf(value), valueX, baseline - 2);
        if (stored > 0) {
            int valueWidth = g.getFontMetrics().stringWidth(String.valueOf(value));
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.setColor(new Color(244, 183, 127));
            int noteX = valueX + valueWidth + 6;
            String note = "+" + stored + " stored";
            if (noteX + g.getFontMetrics().stringWidth(note) > x + columnWidth - 6) note = "+" + stored;
            g.drawString(note, noteX, baseline - 2);
        }
    }

    void drawFittedString(Graphics2D g, String text, int x, int baseline, int maxWidth, Font font) {
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        if (metrics.stringWidth(text) <= maxWidth) {
            g.drawString(text, x, baseline);
            return;
        }
        String fitted = text;
        while (!fitted.isEmpty() && metrics.stringWidth(fitted + "…") > maxWidth) {
            fitted = fitted.substring(0, fitted.length() - 1);
        }
        g.drawString(fitted + "…", x, baseline);
    }

    BufferedImage currentDoctorFrame(DoctorData doctor) {
        long now = System.nanoTime();
        boolean walking = now - doctor.lastMoveNanos <= DOCTOR_WALK_HOLD_NANOS;
        BufferedImage[] frames;
        switch (doctor.facing) {
            case FACE_UP: frames = doctorWalkUp; break;
            case FACE_LEFT: frames = doctorWalkLeft; break;
            case FACE_RIGHT: frames = doctorWalkRight; break;
            default: frames = walking ? doctorWalkDown : doctorIdleDown; break;
        }
        if (frames == null || frames.length == 0) return null;
        if (walking) return frames[(int) (((now - doctor.walkStartNanos) / DOCTOR_FRAME_NANOS) % frames.length)];
        if (doctor.facing == FACE_DOWN) return frames[(int) ((now / 400_000_000L) % frames.length)];
        return frames[0];
    }

    void renderDoctor(Graphics2D g, int x, int y, String label, DoctorData doctor) {
        BufferedImage frame = doctor == null ? null : currentDoctorFrame(doctor);
        if (frame != null) {
            drawAnimatedFrame(g, frame, x, y, 56);
        } else if (doctorSheet != null) {
            drawCharacterSprite(g, doctorSheet, x, y, 56);
        } else {
            renderCharacterBadge(g, x, y, Color.GREEN, label, "DOC");
        }
        drawEntityLabel(g, doctor != null && doctor.state == 3 ? label + " [CALLED]" : label, x + PLAYER_WIDTH / 2, y + 42, new Color(225, 245, 241));
    }

    BufferedImage currentPatientFrame(PatientData patient) {
        boolean fem = patient.isFemale;
        long now = System.nanoTime();
        boolean walking = now - patient.lastMoveNanos <= PATIENT_WALK_HOLD_NANOS;
        BufferedImage[] frames;
        switch (patient.facing) {
            case FACE_UP: frames = fem ? femalePatientWalkUp : malePatientWalkUp; break;
            case FACE_LEFT: frames = fem ? femalePatientWalkLeft : malePatientWalkLeft; break;
            case FACE_RIGHT: frames = fem ? femalePatientWalkRight : malePatientWalkRight; break;
            default: frames = walking ? (fem ? femalePatientWalkDown : malePatientWalkDown)
                    : (fem ? femalePatientIdleDown : malePatientIdleDown); break;
        }
        if (frames == null || frames.length == 0) return null;
        if (walking) return frames[(int) (((now - patient.walkStartNanos) / PATIENT_FRAME_NANOS) % frames.length)];
        if (patient.facing == FACE_DOWN) return frames[(int) ((now / 400_000_000L) % frames.length)];
        return frames[0];
    }

    void renderPatientWithSpriteAndHealth(Graphics2D g, int x, int y, String label, String need, float hp,
                                                  boolean isFemale, PatientData patient) {
        boolean seated = patient != null && patient.canteenState == 2 && patient.isInside;
        if (seated) y += 6;                                  // sits down on the chair
        BufferedImage sheet = isFemale ? femalePatientSheet : malePatientSheet;
        BufferedImage frame = patient != null ? currentPatientFrame(patient) : null;
        boolean lying = patient != null && patient.lyingDown && frame != null;
        if (lying && patient.roomIndex >= 0) {                  // lie exactly on their bed, not beside it
            float[] bed = bedCenter(patient.roomIndex);
            x = Math.round(bed[0] - PLAYER_WIDTH / 2f);
            y = Math.round(bed[1] - 6f);
        }
        if (patient != null) drawContagionAura(g, patient, x, y);
        if (lying) {
            drawLyingFrame(g, frame, x, y, patient);
        } else if (frame != null) {
            drawAnimatedFrame(g, frame, x, y, 52);
        } else if (sheet != null) {
            drawCharacterSprite(g, sheet, x, y, 52);
        } else {
            Color badgeColor = need.equals("HEALTHY") ? Color.ORANGE : Color.RED;
            renderCharacterBadge(g, x, y, badgeColor, label, "PAT");
        }
        if (patient != null && !lying) drawMask(g, patient, x, y);
        g.setColor(new Color(9, 16, 24, 220));
        int barY = lying ? y - 14 : y - 40;
        g.fillRoundRect(x - 5, barY, 36, 6, 5, 5);
        g.setColor(hp > 50 ? Color.GREEN : (hp > 25 ? Color.YELLOW : Color.RED));
        g.fillRoundRect(x - 4, barY + 1, (int) (34 * (Math.max(0, hp) / 100.0f)), 4, 4, 4);
        if (!seated) drawPatientTag(g, x, y, label, need, patient);
    }

    /** The "[STATUS] day/5" label under a resident. */
    void drawPatientTag(Graphics2D g, int x, int y, String label, String need, PatientData patient) {
        boolean leaving = patient != null && patient.leaving;
        String status = leaving ? "DISCHARGED" : (patient != null && patient.escaping) ? "ESCAPING!" : (patient != null && patient.escorted) ? "ESCORTED" : (patient != null && isCritical(patient)) ? "CRITICAL!" : (patient != null && patient.resting) ? "RESTING" : need;
        String days = patient == null ? ""
                : "  " + Math.max(1, Math.min(QUARANTINE_DAYS, day - patient.arrivalDay + 1)) + "/" + QUARANTINE_DAYS;
        drawEntityLabel(g, label + " [" + status + "]" + days, x + PLAYER_WIDTH / 2, y + 42,
                leaving ? new Color(160, 235, 180)
                        : (patient != null && isCritical(patient)) ? new Color(255, 140, 120)
                        : need.equals("HEALTHY") ? new Color(229, 237, 226) : new Color(255, 222, 149));
    }

    BufferedImage currentGuardFrame(GuardData guard) {
        long now = System.nanoTime();
        boolean walking = now - guard.lastMoveNanos <= GUARD_WALK_HOLD_NANOS;
        BufferedImage[] frames;
        // flashlight sprites only at night (and only if the files exist)
        boolean torch = lightsOn() && guardFlashDown != null && guardFlashUp != null
                && guardFlashLeft != null && guardFlashRight != null && guardFlashIdleDown != null;
        switch (guard.facing) {
            case FACE_UP: frames = torch ? guardFlashUp : guardWalkUp; break;
            case FACE_LEFT: frames = torch ? guardFlashLeft : guardWalkLeft; break;
            case FACE_RIGHT: frames = torch ? guardFlashRight : guardWalkRight; break;
            default: frames = walking ? (torch ? guardFlashDown : guardWalkDown)
                    : (torch ? guardFlashIdleDown : guardIdleDown); break;
        }
        if (frames == null || frames.length == 0) return null;
        if (walking) return frames[(int) (((now - guard.walkStartNanos) / GUARD_FRAME_NANOS) % frames.length)];
        if (guard.facing == FACE_DOWN) return frames[(int) ((now / 400_000_000L) % frames.length)];
        return frames[0];
    }

    void renderGuardian(Graphics2D g, int x, int y, String label, GuardData guard) {
        BufferedImage frame = guard == null ? null : currentGuardFrame(guard);
        if (frame != null) {
            drawAnimatedFrame(g, frame, x, y, 56);
        } else if (guardianSheet != null) {
            drawCharacterSprite(g, guardianSheet, x, y, 56);
        } else {
            renderCharacterBadge(g, x, y, Color.BLUE, label, "GRD");
        }
        if (guard != null && guard.carrying) drawStackedTrash(g, x + 12, y - 8, 1);   // bag in his hands
        if (guard != null && (guard.taskState == 8 || guard.taskState == 9)) {         // mop / broom in his hands
            double swing = guard.cleanStartMillis != 0L ? Math.sin(System.currentTimeMillis() / 110.0) * 0.6 : 0;
            PixelArt.drawTool(g, guard.taskState == 8 ? TOOL_MOP : TOOL_BROOM, 0.35 + swing, x + 24, y + PLAYER_HEIGHT - 2);
            label = label + (guard.taskState == 8 ? " - mopping" : " - sweeping");
        }
        drawEntityLabel(g, label, x + PLAYER_WIDTH / 2, y + 42, new Color(231, 235, 249));
    }

    void renderOverseer(Graphics2D g, int x, int y) {
        BufferedImage frame = currentOverseerFrame();
        if (frame != null) {
            drawAnimatedFrame(g, frame, x, y, OVERSEER_DRAW_HEIGHT);
        } else if (overseerSheet != null) {
            drawCharacterSprite(g, overseerSheet, x, y, OVERSEER_DRAW_HEIGHT);
        } else {
            renderCharacterBadge(g, x, y, new Color(241, 196, 15), "OVERSEER", "OSE");
        }
        drawEntityLabel(g, "OVERSEER", x + PLAYER_WIDTH / 2, y + 42, new Color(255, 239, 198));
    }

    void drawAnimatedFrame(Graphics2D g, BufferedImage frame, int x, int y, int height) {
        int width = Math.max(1, (int) Math.round(height * frame.getWidth() / (double) frame.getHeight()));
        int groundY = y + PLAYER_HEIGHT;
        int drawX = x + PLAYER_WIDTH / 2 - width / 2;
        int drawY = groundY - height;
        drawSoftShadow(g, x, groundY);
        g.drawImage(frame, drawX, drawY, width, height, null);
    }

    void drawCharacterSprite(Graphics2D g, BufferedImage sprite, int x, int y, int height) {
        double aspect = sprite.getWidth() / (double) sprite.getHeight();
        int width = Math.max(1, (int) Math.round(height * aspect));
        double phase = x * 0.071 + y * 0.037;
        int bob = (int) Math.round(Math.sin(System.nanoTime() / 260_000_000.0 + phase) * 2.0);
        int groundY = y + PLAYER_HEIGHT;
        int drawX = x + PLAYER_WIDTH / 2 - width / 2;
        int drawY = groundY - height + bob;
        drawSoftShadow(g, x, groundY);
        g.drawImage(sprite, drawX, drawY, width, height, null);
    }

    void drawEntityLabel(Graphics2D g, String text, int centerX, int baseline, Color color) {
        g.setFont(new Font("SansSerif", Font.BOLD, 9));
        int textWidth = g.getFontMetrics().stringWidth(text);
        int labelWidth = textWidth + 10;
        int labelHeight = 15;
        int labelX = centerX - labelWidth / 2;
        int labelY = baseline - 10;
        g.setColor(new Color(8, 14, 21, 205));
        g.fillRoundRect(labelX, labelY, labelWidth, labelHeight, 7, 7);
        g.setColor(new Color(255, 255, 255, 42));
        g.drawRoundRect(labelX, labelY, labelWidth, labelHeight, 7, 7);
        g.setColor(color);
        TextRenderer.render(g, text, centerX - textWidth / 2, baseline);
    }

    void renderCharacterBadge(Graphics2D g, int x, int y, Color color, String label, String tag) {
        g.setColor(new Color(15, 20, 25, 220));
        g.fillOval(x - 2, y - 2, 28, 28);
        g.setColor(color);
        g.fillOval(x, y, 24, 24);
        g.setColor(Color.BLACK);
        g.drawRect(x, y, 24, 24);
        g.setFont(new Font("Monospaced", Font.BOLD, 9));
        g.setColor(Color.BLACK);
        TextRenderer.render(g, tag, x + 3, y + 16);
    }

    void drawRoadCar(Graphics2D g, RoadTrafficCar car) {
        long t = System.nanoTime() + car.animOffsetNanos;
        BufferedImage sprite = car.sprite;
        // 1px engine bounce, with a random per-car phase so the traffic doesn't bounce in sync
        int bounce = (int) Math.round(Math.sin(t / 1_000_000_000.0 * ROAD_CAR_BOUNCE_HZ * 2 * Math.PI));
        Graphics2D spriteGraphics = (Graphics2D) g.create();
        if (car.movingRight) {
            spriteGraphics.translate(Math.round(car.x), car.laneY + bounce);
            spriteGraphics.scale(car.width / (double) sprite.getWidth(),
                    ROAD_CAR_HEIGHT / (double) sprite.getHeight());
        } else {
            spriteGraphics.translate(Math.round(car.x) + car.width, car.laneY + bounce);
            spriteGraphics.scale(-car.width / (double) sprite.getWidth(),
                    ROAD_CAR_HEIGHT / (double) sprite.getHeight());
        }
        spriteGraphics.drawImage(sprite, 0, 0, null);
        spriteGraphics.dispose();
        if (car.label != null) {
            drawEntityLabel(g, car.label, Math.round(car.x) + car.width / 2, car.laneY - 4, new Color(255, 226, 170));
        }
    }

    int getArrivalTruckWidth(BufferedImage sprite) {
        if (sprite == null) return 0;
        return Math.max(1, (int) Math.round(ARRIVAL_TRUCK_HEIGHT *
                sprite.getWidth() / (double) sprite.getHeight()));
    }

    void drawArrivalTruck(Graphics2D g, BufferedImage sprite, float x, int y) {
        if (sprite == null) return;
        int width = getArrivalTruckWidth(sprite);
        Graphics2D truckGraphics = (Graphics2D) g.create();
        truckGraphics.translate(Math.round(x), y);
        truckGraphics.scale(width / (double) sprite.getWidth(),
                ARRIVAL_TRUCK_HEIGHT / (double) sprite.getHeight());
        truckGraphics.drawImage(sprite, 0, 0, null);
        truckGraphics.dispose();
    }

    void drawStackedTrash(Graphics2D g, int x, int y, int count) {
        int maxItems = Math.min(count, 8);
        if (trashSprite != null) {
            int drawHeight = 22;
            int drawWidth = Math.max(1, (int) Math.round(drawHeight *
                    trashSprite.getWidth() / (double) trashSprite.getHeight()));
            for (int i = 0; i < maxItems; i++) {
                int offsetX = (i % 3) * (drawWidth - 4);
                int offsetY = (i / 3) * (drawHeight - 8);
                g.drawImage(trashSprite, x + offsetX, y - offsetY, drawWidth, drawHeight, null);
            }
        } else {
            g.setColor(new Color(100, 100, 100));
            for (int i = 0; i < maxItems; i++) {
                int offsetX = (i % 3) * 12;
                int offsetY = (i / 3) * 10;
                g.fillOval(x + offsetX, y - offsetY, 14, 12);
            }
        }
    }

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract void drawSoftShadow(Graphics2D g, int x, int groundY);
}
