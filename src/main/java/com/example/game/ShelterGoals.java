package com.example.game;

import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Daily goals, dawn summary, decision events, the end screen and the run report. */
abstract class ShelterGoals extends ShelterStorage {

    int readBestScore() {
        try (InputStream in = Files.newInputStream(bestPath())) {
            Properties pr = new Properties();
            pr.load(in);
            return getI(pr, "bestScore", 0);
        } catch (Exception e) {
            return 0;
        }
    }

    void writeBestScore(int value) {
        try {
            Path file = bestPath();
            Files.createDirectories(file.getParent());
            Properties pr = new Properties();
            put(pr, "bestScore", value);
            try (java.io.OutputStream out = Files.newOutputStream(file)) {
                pr.store(out, "Quarantine Haven best run");
            }
        } catch (Exception ignored) {
            // best score just isn't remembered
        }
    }

    String heOf(PatientData p) { return p.isFemale ? "she" : "he"; }
    String hisOf(PatientData p) { return p.isFemale ? "her" : "his"; }
    String himOf(PatientData p) { return p.isFemale ? "her" : "him"; }

    String causeOf(String need) {
        switch (need) {
            case "HUNGRY": return "hunger";
            case "THIRSTY": return "thirst";
            default: return "illness";
        }
    }

    /** A named resident died: remember them. */
    void recordDeath(PatientData p) {
        Memorial m = new Memorial();
        m.name = nameOf(p);
        m.day = day;
        m.cause = causeOf(p.need);
        memorial.add(m);
        lostCount++;
        for (PatientData fr : patients) {
            if (fr.friendId == p.id) {
                fr.friendId = 0;
                fr.hp = Math.max(5f, fr.hp - 15f);
                addNotice(nameOf(fr) + " is heartbroken over losing " + m.name + ".  (-15 HP)", new Color(230, 150, 170));
            }
        }
        addPop(p, "RIP", new Color(240, 110, 95));
        playSound("death");
        shakeUntilNanos = System.nanoTime() + 450_000_000L;
        screenFlash(new Color(215, 40, 40), 800L, false);
        if (p.vip) {
            score -= 300;
            addNotice("The VIP is gone... the shelter's reputation takes a hit (-300).", new Color(225, 112, 83));
        }
        String msg = "In memory: " + m.name + ", Day " + m.day + " (" + m.cause + ").  -100";
        currentEvent = "WARNING: " + m.name + " died of " + m.cause + "! (" + (lostCount - lostBaseline) + "/" + LOSE_DEATHS + " lost, -100)";
        addNotice(msg, new Color(225, 112, 83));
    }

    String memorialSummary() {
        if (memorial.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (int i = memorial.size() - 1; i >= 0 && shown < 6; i--, shown++) {
            if (sb.length() > 0) sb.append(",  ");
            sb.append(memorial.get(i).name).append(" (Day ").append(memorial.get(i).day).append(")");
        }
        if (memorial.size() > shown) sb.append("  +").append(memorial.size() - shown).append(" more");
        return sb.toString();
    }

    String gradeFor(boolean won, int days, int lost) {
        if (!won) return days >= 10 ? "D" : "F";
        if (lost == 0) return "S";
        if (lost <= 1) return "A";
        if (lost <= 2) return "B";
        if (lost <= 3) return "C";
        return "D";
    }

    void checkRunEnd() {
        if (endScreenOpen) return;
        if (lostCount - lostBaseline >= LOSE_DEATHS) {
            finishRun(false, LOSE_DEATHS + " residents died on your watch. The authorities have closed the shelter.");
        } else if (score < LOSE_SCORE) {
            finishRun(false, "Your score fell below zero - the shelter lost its funding and was shut down.");
        } else if (!endlessMode && day > WIN_DAYS) {
            finishRun(true, "You kept the shelter running for " + WIN_DAYS + " days. The outbreak is under control!");
        } else if (!endlessMode && dischargedCount >= WIN_DISCHARGED) {
            finishRun(true, "You sent " + WIN_DISCHARGED + " residents home safely. Mission accomplished!");
        }
    }

    void finishRun(boolean won, String reason) {
        if (endScreenOpen) return;
        if (won) score += 500;                               // completion bonus
        endReportOpen = false;
        if (day > historyLastDay && DAY_DURATION_SECONDS - secondsRemaining > 20) {     // the unfinished last day counts too
            history.add(new int[]{day, dischargedCount - dayStartDischarged, lostCount - dayStartLost, infectionsToday, score,
                    food + storedStock[0], water + storedStock[1], medicine + storedStock[2], masks});
            historyLastDay = day;
        }
        endDays = Math.max(0, day - 1);
        endSaved = dischargedCount;
        endLost = lostCount;
        endScore = score;
        endGrade = endlessMode && !won ? wonGrade : gradeFor(won, endDays, endLost);   // after a win the victory grade stays
        if (won) wonGrade = endGrade;
        if (endlessMode && !won) reason = "Your victory run lasted until Day " + day + ". " + reason;
        int best = readBestScore();
        endNewBest = endScore > best && !demoMode;
        bestScore = Math.max(best, endScore);
        if (endNewBest) writeBestScore(endScore);
        runWon = won;
        endReason = reason;
        endRow = 0;
        endShownMillis = System.currentTimeMillis();
        pauseMenuOpen = false;
        hirePanelOpen = false;
        storagePanelOpen = false;
        talkTarget = null;
        skipSaveOnExit = true;                                // a finished run is not saved
        if (!demoMode) {
            try {
                Files.deleteIfExists(savePath());
            } catch (Exception ignored) {
                // nothing to delete
            }
        }
        endScreenOpen = true;
        currentEvent = won ? "SHELTER SECURED!" : endlessMode ? "RUN ENDED." : "SHELTER CLOSED.";
    }

    /** The buttons on the end screen: a win also offers to keep playing. */
    String[] endItems() {
        if (demoMode) return new String[]{"RUN REPORT", "REPLAY DEMO", "MAIN MENU"};
        return runWon ? new String[]{"RUN REPORT", "CONTINUE PLAYING", "PLAY AGAIN", "MAIN MENU"} : new String[]{"RUN REPORT", "PLAY AGAIN", "MAIN MENU"};
    }

    /** After a win: carry on with the same shelter, no goal, a fresh set of lives. */
    void continueEndless() {
        long frozenFor = System.currentTimeMillis() - endShownMillis;
        endScreenOpen = false;
        endlessMode = true;
        lostBaseline = lostCount;
        skipSaveOnExit = false;
        endReportOpen = false;
        shiftTimers(frozenFor);                               // nothing "happened" while the end screen was up
        String msg = "Endless mode: keep the shelter going. You have " + LOSE_DEATHS + " lives again.";
        currentEvent = msg;
        addNotice(msg, new Color(132, 214, 165));
        saveGame();
    }

    void endScreenKey(int keyCode) {
        long now = System.currentTimeMillis();
        if (now - endShownMillis < 900L || now - endLastKeyMillis < 130L) return;
        endLastKeyMillis = now;
        if (endReportOpen) {                                  // any menu key leaves the report
            endReportOpen = false;
            return;
        }
        switch (keyCode) {
            case KeyEvent.VK_W:
            case KeyEvent.VK_UP:
                endRow = (endRow - 1 + endItems().length) % endItems().length;
                break;
            case KeyEvent.VK_S:
            case KeyEvent.VK_DOWN:
                endRow = (endRow + 1) % endItems().length;
                break;
            case KeyEvent.VK_E:
            case KeyEvent.VK_ENTER: {
                interactionKeyDown = true;                    // a held E must not fire in the new game
                String choice = endItems()[Math.min(endRow, endItems().length - 1)];
                if (choice.equals("RUN REPORT")) endReportOpen = true;
                else if (choice.equals("CONTINUE PLAYING")) continueEndless();
                else if (choice.equals("PLAY AGAIN")) startNewGame();
                else if (choice.equals("REPLAY DEMO")) startDemo();
                else goToMainMenu();
                break;
            }
            default:
                break;
        }
    }

    /** One line about the run's hardest day and one about its best day, for the end screen. */
    String[] bestMomentLines() {
        int lostThatDay = 0;
        for (int[] h : history) if (h[0] == peakSickDay) lostThatDay = h[2];
        String hard;
        if (peakSick >= 1) {
            hard = "Hardest day: Day " + peakSickDay + " - " + peakSick + " sick at once" + (lostThatDay > 0 ? ", " + lostThatDay + " lost" : "");
        } else {
            int worstDay = 0, worstLost = 0;
            for (int[] h : history) if (h[2] > worstLost) { worstLost = h[2]; worstDay = h[0]; }
            hard = worstLost > 0 ? "Hardest day: Day " + worstDay + " - " + worstLost + " lost" : "Hardest day: none - nobody even got sick";
        }
        int bestDay = 0, bestSaved = 0;
        for (int[] h : history) if (h[1] > bestSaved) { bestSaved = h[1]; bestDay = h[0]; }
        String best = bestSaved > 0 ? "Best day: Day " + bestDay + " - " + bestSaved + (bestSaved == 1 ? " resident" : " residents") + " went home" : "Best day: none yet";
        return new String[]{hard, best};
    }

    void renderEndScreen(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 205));
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
        if (endReportOpen) {
            renderRunReport(g);
            return;
        }
        Color accent = runWon ? new Color(109, 198, 146) : endlessMode ? new Color(236, 170, 60) : new Color(225, 112, 83);
        String[] items = endItems();
        int panelW = 780, panelH = 486 + items.length * 54;
        int px = (WORLD_WIDTH - panelW) / 2, py = (WORLD_HEIGHT - panelH) / 2;
        g.setPaint(new GradientPaint(px, py, new Color(15, 27, 40, 252), px, py + panelH, new Color(20, 36, 49, 250)));
        g.fillRoundRect(px, py, panelW, panelH, 18, 18);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(px, py, panelW, panelH, 18, 18);
        g.setColor(accent);
        g.fillRoundRect(px, py, panelW, 6, 8, 8);

        g.setFont(new Font("SansSerif", Font.BOLD, 32));
        g.setColor(accent);
        g.drawString(runWon ? "SHELTER SECURED" : endlessMode ? "RUN ENDED" : "SHELTER CLOSED", px + 30, py + 60);
        g.setFont(new Font("SansSerif", Font.PLAIN, 14));
        g.setColor(new Color(214, 226, 230));
        int ry = py + 86;
        int lineCount = 0;
        for (String line : wrapText(g, endReason, panelW - 60, new Font("SansSerif", Font.PLAIN, 14))) {
            if (lineCount++ >= 2) break;
            g.setFont(new Font("SansSerif", Font.PLAIN, 14));
            g.drawString(line, px + 30, ry);
            ry += 20;
        }

        // stat tiles
        String[] labels = {"DAYS SURVIVED", "PATIENTS SAVED", "PATIENTS LOST", "FINAL SCORE", "GRADE"};
        String[] values = endlessMode ? new String[]{String.valueOf(endDays), String.valueOf(endSaved), String.valueOf(endLost), String.format("%,d", endScore), endGrade}
                : new String[]{endDays + " / " + WIN_DAYS, endSaved + " / " + WIN_DISCHARGED, endLost + " / " + LOSE_DEATHS,
                String.format("%,d", endScore), endGrade};
        int tileW = 134, tileH = 92, tileGap = 12;
        int tx0 = px + 30, ty = py + 134;
        for (int i = 0; i < labels.length; i++) {
            int tx = tx0 + i * (tileW + tileGap);
            boolean grade = i == labels.length - 1;
            g.setColor(grade ? new Color(36, 58, 70, 240) : new Color(24, 40, 52, 220));
            g.fillRoundRect(tx, ty, tileW, tileH, 12, 12);
            g.setColor(grade ? accent : new Color(70, 96, 110, 170));
            g.drawRoundRect(tx, ty, tileW, tileH, 12, 12);
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(151, 177, 188));
            g.drawString(labels[i], tx + 14, ty + 24);
            g.setFont(new Font("SansSerif", Font.BOLD, grade ? 44 : 24));
            g.setColor(grade ? accent : i == 2 && endLost > 0 ? new Color(240, 150, 125) : new Color(236, 241, 238));
            g.drawString(values[i], tx + 14, ty + (grade ? 70 : 62));
        }

        // best score
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        g.setColor(new Color(244, 183, 127));
        g.drawString("BEST SCORE  " + String.format("%,d", bestScore), px + 30, py + 256);
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        String[] moments = bestMomentLines();
        for (int mi = 0; mi < moments.length; mi++) {
            g.setColor(mi == 0 ? new Color(240, 150, 125) : new Color(160, 235, 180));
            g.drawString(moments[mi], px + panelW - 30 - g.getFontMetrics().stringWidth(moments[mi]), py + 244 + mi * 18);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 13));
        if (endNewBest) {
            int a = 170 + (int) (85 * Math.sin(System.currentTimeMillis() / 220.0));
            g.setColor(new Color(255, 226, 120, Math.max(0, Math.min(255, a))));
            g.drawString("NEW BEST!", px + 190, py + 256);
        }

        // memorial
        g.setColor(new Color(92, 119, 132, 150));
        g.drawLine(px + 30, py + 274, px + panelW - 30, py + 274);
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(new Color(151, 177, 188));
        g.drawString("IN MEMORY", px + 30, py + 298);
        Font mf = new Font("SansSerif", Font.PLAIN, 13);
        String text = memorial.isEmpty() ? "Nobody was lost. Every resident who could be saved, was."
                : memorialSummary();
        int my = py + 320;
        int ml = 0;
        g.setColor(memorial.isEmpty() ? new Color(160, 235, 180) : new Color(228, 214, 200));
        for (String line : wrapText(g, text, panelW - 60, mf)) {
            if (ml++ >= 3) break;
            g.setFont(mf);
            g.drawString(line, px + 30, my);
            my += 19;
        }

        // buttons
        String[] hints = new String[items.length];
        for (int i = 0; i < items.length; i++) {
            hints[i] = items[i].equals("RUN REPORT") ? "Charts of residents saved and lost, supplies, score and infections."
                    : items[i].equals("CONTINUE PLAYING") ? "Keep going with the same shelter - no goal, " + LOSE_DEATHS + " fresh lives."
                    : items[i].equals("PLAY AGAIN") ? "Start a brand new run - can you beat your best?" : "Back to the title screen.";
        }
        int by0 = py + 392;
        for (int i = 0; i < items.length; i++) {
            int by = by0 + i * 54;
            boolean sel = i == endRow;
            g.setColor(sel ? new Color(36, 58, 70, 235) : new Color(24, 40, 52, 200));
            g.fillRoundRect(px + 30, by, panelW - 60, 46, 10, 10);
            g.setColor(sel ? new Color(244, 153, 75) : new Color(70, 96, 110, 160));
            g.drawRoundRect(px + 30, by, panelW - 60, 46, 10, 10);
            g.setFont(new Font("SansSerif", Font.BOLD, 16));
            g.setColor(new Color(236, 241, 238));
            g.drawString(items[i], px + 50, by + 21);
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(151, 177, 188));
            g.drawString(hints[i], px + 50, by + 37);
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(244, 183, 127));
        g.drawString("W / S  SELECT     E / ENTER  CONFIRM", px + 30, py + panelH - 14);
    }            // seconds left on the clock when a runaway event should fire (-1 = none today)

    boolean cardOpen() { return summaryOpen || decisionCard != null; }

    // ---- daily goals ----
    int goalProgress(DailyGoal g) {
        switch (g.type) {
            case 0: return dayTreated;
            case 2: return daySwept;
            case 3: return dayChats;
            case 4: return dayMopped;
            default: return 0;
        }
    }

    void rollDailyGoals() {
        dailyGoals.clear();
        dayTreated = daySwept = dayMopped = dayChats = daySupplies = 0;
        dayStartScore = score;
        dayStartLost = lostCount;
        dayStartDischarged = dischargedCount;
        infectionsToday = 0;
        List<Integer> pool = new ArrayList<>(Arrays.asList(0, 1, 2, 3));
        if (weather == WEATHER_RAIN || stormDay) pool.add(4);          // only ask for mopping when there is rain about
        if (day <= 1) pool.remove(Integer.valueOf(1));
        Collections.shuffle(pool, eventRandom);
        if (day <= 1) pool.remove(Integer.valueOf(0));                   // keep day 1 relaxed: chat and sweep
        for (int i = 0; i < Math.min(2, pool.size()); i++) {
            DailyGoal g = new DailyGoal();
            g.type = pool.get(i);
            switch (g.type) {
                case 0: g.target = 3 + day / 3; g.text = "Treat " + g.target + " patients"; g.reward = 45; break;
                case 1: g.target = 1; g.text = "Lose nobody today"; g.reward = 70; break;
                case 2: g.target = 2 + day / 8; g.text = "Sweep " + g.target + " leaf piles"; g.reward = 35; break;
                case 3: g.target = 3; g.text = "Chat with " + g.target + " residents"; g.reward = 30; break;
                default: g.target = 2; g.text = "Mop " + g.target + " puddles"; g.reward = 40; break;
            }
            dailyGoals.add(g);
        }
    }

    void checkDailyGoals() {
        for (DailyGoal g : dailyGoals) {
            if (g.done || g.type == 1) continue;           // "lose nobody" is decided at dawn
            if (goalProgress(g) >= g.target) completeGoal(g);
        }
    }

    void completeGoal(DailyGoal g) {
        g.done = true;
        currencyPoints += g.reward;
        score += g.reward;
        playSound("goal");
        addNotice("Goal complete: " + g.text + "   +" + g.reward + " pts", new Color(245, 200, 112));
    }

    /** First thing at dawn: settle the goals and freeze the figures of the day that just ended into the summary card. */
    void finishDayStats() {
        int lostToday = lostCount - dayStartLost;
        for (DailyGoal g : dailyGoals) {
            if (g.type == 1 && !g.done && lostToday == 0) completeGoal(g);
        }
        summaryDay = day;
        sumTreated = dayTreated;
        sumLost = lostToday;
        sumDischarged = dischargedCount - dayStartDischarged;
        sumSupplies = daySupplies;
        sumScore = score - dayStartScore;
        recordDayHistory();
        summaryLines.clear();
        for (DailyGoal g : dailyGoals) {
            summaryLines.add((g.done ? "[x] " : "[ ] ") + g.text + (g.done ? "   +" + g.reward + " pts"
                    : g.type == 1 ? "   (someone was lost)" : "   " + Math.min(goalProgress(g), g.target) + "/" + g.target));
        }
    }

    void openSummary() {
        summaryOpen = true;
        cardStartMillis = System.currentTimeMillis();
        talkTarget = null;
        storagePanelOpen = false;
        hirePanelOpen = false;
    }

    void closeSummary() {
        if (!summaryOpen) return;
        shiftTimers(System.currentTimeMillis() - cardStartMillis);
        summaryOpen = false;
        if (!tutorialActive) dayCardPending = true;
        if (pendingCard != null) {
            EventCard c = pendingCard;
            pendingCard = null;
            openDecision(c);
        }
    }

    void openDecision(EventCard card) {
        playSound("event");
        decisionCard = card;
        decisionRow = 0;
        cardStartMillis = System.currentTimeMillis();
        talkTarget = null;
        storagePanelOpen = false;
        hirePanelOpen = false;
    }

    void chooseDecision(int index) {
        if (decisionCard == null || index < 0 || index >= decisionCard.options.size()) return;
        if (System.currentTimeMillis() - cardStartMillis < 500L) return;          // no accidental key-mashing
        EventOption o = decisionCard.options.get(index);
        if (!o.enabled) {
            currentEvent = o.disabledReason;
            return;
        }
        shiftTimers(System.currentTimeMillis() - cardStartMillis);
        decisionCard = null;
        o.effect.run();
    }

    /** Keys while a summary / decision card is open. */
    void cardKey(int keyCode) {
        if (summaryOpen) {
            if (System.currentTimeMillis() - cardStartMillis < 400L) return;
            if (keyCode == KeyEvent.VK_E || keyCode == KeyEvent.VK_ENTER || keyCode == KeyEvent.VK_SPACE) closeSummary();
            return;
        }
        if (decisionCard == null) return;
        int n = decisionCard.options.size();
        switch (keyCode) {
            case KeyEvent.VK_W:
            case KeyEvent.VK_UP:
                decisionRow = (decisionRow + n - 1) % n;
                break;
            case KeyEvent.VK_S:
            case KeyEvent.VK_DOWN:
                decisionRow = (decisionRow + 1) % n;
                break;
            case KeyEvent.VK_1: chooseDecision(0); break;
            case KeyEvent.VK_2: chooseDecision(1); break;
            case KeyEvent.VK_3: chooseDecision(2); break;
            case KeyEvent.VK_E:
            case KeyEvent.VK_ENTER:
            case KeyEvent.VK_SPACE:
                chooseDecision(decisionRow);
                break;
            default:
                break;
        }
    }

    // ---- the events ----
    int healthyInWard(int ward) {
        int n = 0;
        for (PatientData p : patients) if (p.ward == ward && !p.arriving && !p.leaving && p.need.equals("HEALTHY")) n++;
        return n;
    }

    PatientData pickRunawayCandidate() {
        List<PatientData> c = new ArrayList<>();
        for (PatientData p : patients) {
            if (p.restless && p.need.equals("HEALTHY") && !p.arriving && !p.leaving && !p.escaping && !p.escorted
                    && p.hp >= 40f && p.canteenState == 0 && !p.resting) c.add(p);
        }
        return c.isEmpty() ? null : c.get(eventRandom.nextInt(c.size()));
    }

    EventOption option(String label, String detail, Runnable effect) {
        EventOption o = new EventOption();
        o.label = label;
        o.detail = detail;
        o.effect = effect;
        return o;
    }

    /** Chooses (or declines to choose) today's decision event. Returns null when it is a quiet day. */
    EventCard rollDawnEvent() {
        if (day < 4 || (!endlessMode && day > WIN_DAYS) || eventRandom.nextFloat() > 0.55f) return null;
        List<Integer> types = new ArrayList<>(Arrays.asList(0, 1, 2, 3, 4));
        types.remove(Integer.valueOf(lastEventType));
        Collections.shuffle(types, eventRandom);
        for (int type : types) {
            if (type == 4) {            // runaway: no card at dawn, it happens later in the day
                if (pickRunawayCandidate() == null) continue;
                runawayAtSeconds = 90 + eventRandom.nextInt(120);
                lastEventType = 4;
                return null;
            }
            EventCard card = buildEvent(type);
            if (card != null) {
                lastEventType = type;
                return card;
            }
        }
        return null;
    }

    EventCard buildEvent(int type) {
        EventCard c = new EventCard();
        switch (type) {
            case 0: {   // the supply truck is late
                c.title = "THE SUPPLY TRUCK IS LATE";
                c.text = "A road closure is holding up today's delivery. You have to decide how to bridge the gap.";
                c.color = new Color(240, 140, 95);
                lateTruckPending = true;
                supplyTruckActive = false;
                c.options.add(option("Ration and wait", "The full delivery arrives late in the day. Until then you only have what is already on hand.", () -> {
                    showEventResult("Rationing: the truck should arrive late in the day.");
                }));
                EventOption express = option("Pay for an express courier  (-150 pts)", "70% of the delivery reaches the storage room right now.", () -> {
                    currencyPoints -= 150;
                    lateTruckPending = false;
                    deliverSupplies(0.7f, "Express courier");
                    supplyTruckActive = true;
                    supplyTruckPosX = -getArrivalTruckWidth(supplyTruckSprite);
                });
                if (currencyPoints < 150) {
                    express.enabled = false;
                    express.disabledReason = "Not enough supply points for the courier.";
                }
                c.options.add(express);
                return c;
            }
            case 1: {   // outbreak in one ward
                int ward = healthyInWard(0) >= healthyInWard(1) ? 0 : 1;
                if (healthyInWard(ward) < 2) return null;
                String needs[] = {"HUNGRY", "THIRSTY", "SICK"};
                int n = 0;
                final List<PatientData> sick = new ArrayList<>();
                for (PatientData p : patients) {
                    if (n >= 3 + day / 10) break;
                    if (p.ward == ward && !p.arriving && !p.leaving && p.need.equals("HEALTHY")) {
                        p.need = "SICK";
                        p.needTimer = System.currentTimeMillis();
                        sick.add(p);
                        n++;
                    }
                }
                final int w = ward, other = 1 - ward;
                c.title = "OUTBREAK IN WARD " + (ward + 1);
                c.text = n + " residents in Ward " + (ward + 1) + " fell ill overnight. Your doctors cannot cover both wards at once.";
                c.color = new Color(226, 90, 80);
                c.options.add(option("Doctors to Ward " + (w + 1), "They treat the outbreak first. Residents in Ward " + (other + 1) + " get worse faster today.", () -> {
                    priorityWard = w;
                    showEventResult("Doctors are focusing on Ward " + (w + 1) + " until dawn.");
                }));
                c.options.add(option("Doctors to Ward " + (other + 1), "Ward " + (other + 1) + " stays safe, but the outbreak in Ward " + (w + 1) + " is left to run.", () -> {
                    priorityWard = other;
                    showEventResult("Doctors are focusing on Ward " + (other + 1) + " until dawn.");
                }));
                EventOption meds = option("Emergency medicine  (-40 medicine)", "Treats every sick resident right now, and the doctors stay free.", () -> {
                    medicine -= 40;
                    for (PatientData sp : sick) {
                        if (sp.need.equals("SICK")) {
                            sp.need = "HEALTHY";
                            sp.hp = Math.min(100f, sp.hp + 15f);
                            sp.needTimer = System.currentTimeMillis();
                        }
                    }
                    showEventResult("The outbreak was stopped with emergency medicine.");
                });
                if (medicine < 40) {
                    meds.enabled = false;
                    meds.disabledReason = "Not enough medicine on the supply line (need 40).";
                }
                c.options.add(meds);
                return c;
            }
            case 2: {   // storm: blackout tonight
                c.title = "STORM WARNING";
                c.text = "A storm is rolling in and the grid will fail tonight. Rain all day means puddles to mop.";
                c.color = new Color(105, 186, 225);
                stormDay = true;
                weather = WEATHER_RAIN;
                nextWeatherChangeMillis = System.currentTimeMillis() + 150_000L;
                nextPuddleMillis = System.currentTimeMillis() + 1000L;
                EventOption gen = option("Fuel the generator  (-60 materials)", "The lights stay on all night.", () -> {
                    materials -= 60;
                    blackoutTonight = false;
                    showEventResult("Generator fuelled - the lights will stay on tonight.");
                });
                if (materials < 60) {
                    gen.enabled = false;
                    gen.disabledReason = "Not enough materials for the generator (need 60).";
                }
                c.options.add(gen);
                c.options.add(option("Save the materials", "Tonight is pitch black and restless residents try to slip out much more often.", () -> {
                    blackoutTonight = true;
                    showEventResult("No generator: expect a dark, dangerous night.");
                }));
                return c;
            }
            case 3: {   // a VIP with demands
                c.title = "A VIP WANTS A BED";
                c.text = "A wealthy donor asks to be quarantined here. They will be demanding, but the reward is real.";
                c.color = new Color(245, 200, 112);
                c.options.add(option("Accept the VIP", "+400 pts and +200 score if they go home healthy. They fall ill twice as often, and -300 score if they die.", () -> {
                    PatientData vip = new PatientData(nextPatientId++, GATE_MOUTH_X, GATE_OUTSIDE_Y - 4, false, 1);
                    vip.arrivalDay = day;
                    vip.arriving = true;
                    vip.vip = true;
                    patients.add(vip);
                    ensurePatientTraits(vip);
                    vip.name = "VIP " + vip.name;
                    showEventResult(vip.name + " is arriving at the gate.");
                }));
                c.options.add(option("Politely decline", "No risk and no reward.", () -> showEventResult("You turned the VIP away.")));
                return c;
            }
            default:
                return null;      // (the runaway event is scheduled in rollDawnEvent and fires mid-day)
        }
    }

    void showEventResult(String text) {
        currentEvent = text;
        addNotice(text, new Color(245, 200, 112));
    }

    /** The mid-day event: somebody bolts for the gate with a bag of stolen supplies. */
    void fireRunawayEvent() {
        runawayAtSeconds = -1;
        final PatientData p = pickRunawayCandidate();
        if (p == null) return;
        final String name = nameOf(p);
        EventCard c = new EventCard();
        c.title = name.toUpperCase() + " IS MAKING A RUN FOR IT";
        c.text = cap(heOf(p)) + " grabbed a bag of medicine from the supply line. The guards cannot do both: chase, or hold the gate.";
        c.color = new Color(240, 150, 110);
        c.options.add(option("Send a guard after " + himOf(p), "Get the bag back (+25 medicine) - but with the gate unwatched, two more residents may try to slip out.", () -> {
            p.escaping = true;
            p.carryingLoot = true;
            p.nextEscapeMillis = System.currentTimeMillis();
            int extra = 0;
            for (PatientData o : patients) {
                if (extra >= 2) break;
                if (o != p && o.restless && o.need.equals("HEALTHY") && !o.arriving && !o.leaving) {
                    o.nextEscapeMillis = System.currentTimeMillis() + 15_000L + o.rand.nextInt(25_000);
                    extra++;
                }
            }
            showEventResult("A guard is chasing " + name + ".");
        }));
        c.options.add(option("Hold the gate", "Nobody else gets out, but " + name + " walks away with the medicine (-25 medicine, -60 score).", () -> {
            medicine = Math.max(0, medicine - 25);
            score -= 60;
            patients.remove(p);
            showEventResult(name + " slipped away with the medicine. The gate held.");
        }));
        openDecision(c);
    }

    boolean blackoutActive() { return blackoutTonight && darkness() >= 0.45; }

    /** Does the outbreak focus allow doctors to start on this patient right now? */
    boolean priorityAllows(PatientData p) {
        if (priorityWard < 0 || p.ward == priorityWard) return true;
        for (PatientData o : patients) {
            if (o.ward == priorityWard && !o.need.equals("HEALTHY") && !o.leaving && !o.arriving) return false;
        }
        return true;
    }

    void deliverSupplies(float factor, String who) {
        StringBuilder delivered = new StringBuilder();
        int residentsNow = 0;
        for (PatientData rp : patients) if (!rp.leaving) residentsNow++;
        for (int item = 0; item < 4; item++) {
            int room = STORAGE_CAPACITY - storedStock[item];
            int added = Math.max(0, Math.min(Math.round(dailyDelivery(item, residentsNow) * factor), room));
            storedStock[item] += added;
            delivered.append(added).append(' ').append(STORAGE_ITEM_NAMES[item].toLowerCase()).append(item < 3 ? ", " : "");
        }
        addNotice(who + " delivered to the storage room: " + delivered + ".", new Color(245, 200, 112));
    }

    // ---- drawing ----
    int goalsCardHeight() { return dailyGoals.isEmpty() ? 0 : 34 + dailyGoals.size() * 26; }

    static final String[] GOAL_ICONS = {"medicine", "heart", "broom", "chat", "mop"};

    /** Today's goals as little rows: picture, progress gauge, reward. */
    void renderGoalsCard(Graphics2D g) {
        if (dailyGoals.isEmpty() || insideBuilding != null) return;
        int x = 16, y = 66, w = 204, h = goalsCardHeight();
        HudDraw.pill(g, x, y, w, h, HudDraw.ORANGE);
        int done = 0;
        for (DailyGoal dg : dailyGoals) if (dg.done) done++;
        HudTips.add(x, y, w, 32, "Today's goals",
                "Finish these before the day ends to earn supply points. " + done + " of " + dailyGoals.size() + " done.");
        HudIcons.draw(g, "clip", x + 8, y + 2);
        g.setFont(HudDraw.NUM);
        g.setColor(done == dailyGoals.size() ? HudDraw.GOOD : HudDraw.TEXT);
        g.drawString(done + "/" + dailyGoals.size(), x + 40, y + 21);
        g.setColor(new Color(92, 119, 132, 140));
        g.fillRect(x + 8, y + 30, w - 16, 1);
        int ry = y + 34;
        for (DailyGoal dg : dailyGoals) {
            HudTips.add(x, ry, w, 26, dg.done ? "Goal complete" : "Daily goal",
                    dg.text + "\nReward: +" + dg.reward + " supply points" + (dg.done ? " (already collected)" : ""));
            HudIcons.draw(g, dg.done ? "check" : GOAL_ICONS[Math.max(0, Math.min(GOAL_ICONS.length - 1, dg.type))], x + 8, ry);
            if (dg.type == 1) {                                   // "lose nobody": shows how many were lost today (should stay 0)
                int lostToday = lostCount - dayStartLost;
                HudIcons.draw(g, "skull", x + 40, ry);
                g.setFont(HudDraw.NUM);
                g.setColor(lostToday == 0 ? HudDraw.GOOD : HudDraw.BAD);
                g.drawString(String.valueOf(lostToday), x + 70, ry + 19);
            } else {
                int prog = Math.min(goalProgress(dg), dg.target);
                HudDraw.bar(g, x + 40, ry + 8, 50, 10, prog / (float) dg.target, dg.done ? HudDraw.GOOD : new Color(132, 207, 228), false);
                g.setFont(HudDraw.SMALL);
                g.setColor(dg.done ? HudDraw.GOOD : HudDraw.TEXT);
                g.drawString(prog + "/" + dg.target, x + 96, ry + 18);
            }
            HudIcons.draw(g, "coin", x + w - 74, ry);
            g.setFont(HudDraw.SMALL);
            g.setColor(dg.done ? HudDraw.GOOD : HudDraw.GOLD);
            g.drawString("+" + dg.reward, x + w - 47, ry + 18);
            ry += 26;
        }
    }

    void renderCardFrame(Graphics2D g, int w, int h, Color accent) {
        g.setColor(new Color(0, 0, 0, 170));
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
        int x = (WORLD_WIDTH - w) / 2, y = (WORLD_HEIGHT - h) / 2;
        g.setPaint(new GradientPaint(x, y, new Color(15, 27, 40, 252), x, y + h, new Color(20, 36, 49, 250)));
        g.fillRoundRect(x, y, w, h, 16, 16);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(x, y, w, h, 16, 16);
        g.setColor(accent);
        g.fillRoundRect(x, y, w, 5, 8, 8);
    }

    void renderSummary(Graphics2D g) {
        int w = 560, h = 420, x = (WORLD_WIDTH - w) / 2, y = (WORLD_HEIGHT - h) / 2;
        renderCardFrame(g, w, h, new Color(244, 153, 75));
        g.setFont(new Font("SansSerif", Font.BOLD, 24));
        g.setColor(new Color(244, 244, 236));
        g.drawString("DAY " + summaryDay + " COMPLETE", x + 28, y + 46);
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.setColor(new Color(163, 188, 196));
        g.drawString(summaryDay == 1 ? "A calm first day - well done, Overseer. It gets busier from here."
                : endlessMode ? "Day " + day + " begins  -  " + (lostCount - lostBaseline) + " / " + LOSE_DEATHS + " residents lost this run"
                : "Day " + day + " of " + WIN_DAYS + " begins  -  " + lostCount + " / " + LOSE_DEATHS + " residents lost so far", x + 28, y + 68);
        String[] labels = {"TREATED", "LOST", "SENT HOME", "SUPPLIES USED", "SCORE"};
        String[] vals = {String.valueOf(sumTreated), String.valueOf(sumLost), String.valueOf(sumDischarged),
                String.valueOf(sumSupplies), (sumScore >= 0 ? "+" : "") + sumScore};
        Color[] cols = {new Color(132, 214, 165), sumLost > 0 ? new Color(240, 110, 95) : new Color(213, 231, 235),
                new Color(132, 207, 228), new Color(215, 184, 126), new Color(236, 224, 190)};
        for (int i = 0; i < labels.length; i++) {
            int cx = x + 28 + i * 104;
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.setColor(new Color(151, 177, 188));
            g.drawString(labels[i], cx, y + 104);
            g.setFont(new Font("SansSerif", Font.BOLD, 24));
            g.setColor(cols[i]);
            g.drawString(vals[i], cx, y + 134);
        }
        g.setColor(new Color(92, 119, 132, 150));
        g.drawLine(x + 28, y + 154, x + w - 28, y + 154);
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(new Color(244, 183, 127));
        g.drawString("YESTERDAY'S GOALS", x + 28, y + 178);
        int ly = y + 204;
        for (String line : summaryLines) {
            g.setFont(new Font("SansSerif", Font.PLAIN, 14));
            g.setColor(line.startsWith("[x]") ? new Color(132, 214, 165) : new Color(200, 208, 206));
            g.drawString(line, x + 28, ly);
            ly += 24;
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(new Color(244, 183, 127));
        g.drawString("Residents arriving today: " + newPatientsToday() + (pendingCard != null ? "     An event needs your decision." : ""), x + 28, y + h - 62);
        g.setColor(new Color(151, 177, 188));
        g.drawString("E / ENTER  CONTINUE", x + 28, y + h - 32);
    }

    void renderDecision(Graphics2D g) {
        EventCard c = decisionCard;
        int rowH = 74, w = 640, h = 150 + c.options.size() * (rowH + 8) + 36;
        int x = (WORLD_WIDTH - w) / 2, y = (WORLD_HEIGHT - h) / 2;
        renderCardFrame(g, w, h, c.color);
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(c.color);
        g.drawString("EVENT  -  DAY " + day, x + 28, y + 34);
        g.setFont(new Font("SansSerif", Font.BOLD, 24));
        g.setColor(new Color(244, 244, 236));
        drawFittedString(g, c.title, x + 28, y + 66, w - 56, new Font("SansSerif", Font.BOLD, 24));
        g.setFont(new Font("SansSerif", Font.PLAIN, 13));
        g.setColor(new Color(190, 205, 208));
        int ty = y + 94;
        for (String line : wrapText(g, c.text, w - 56)) {
            g.drawString(line, x + 28, ty);
            ty += 18;
        }
        int oy = y + 138;
        for (int i = 0; i < c.options.size(); i++) {
            EventOption o = c.options.get(i);
            boolean sel = i == decisionRow;
            g.setColor(sel ? new Color(40, 66, 84, 245) : new Color(24, 40, 54, 235));
            g.fillRoundRect(x + 24, oy, w - 48, rowH, 12, 12);
            g.setColor(sel ? c.color : new Color(86, 112, 126, 200));
            g.drawRoundRect(x + 24, oy, w - 48, rowH, 12, 12);
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            g.setColor(o.enabled ? c.color : new Color(110, 120, 126));
            g.drawString(String.valueOf(i + 1), x + 40, oy + 28);
            g.setColor(o.enabled ? new Color(244, 244, 236) : new Color(120, 130, 136));
            drawFittedString(g, o.label, x + 62, oy + 28, w - 120, new Font("SansSerif", Font.BOLD, 16));
            g.setColor(o.enabled ? new Color(163, 188, 196) : new Color(120, 130, 136));
            int dy = oy + 48;
            for (String line : wrapText(g, o.enabled ? o.detail : o.disabledReason, w - 120)) {
                g.setFont(new Font("SansSerif", Font.PLAIN, 12));
                g.drawString(line, x + 62, dy);
                dy += 15;
            }
            oy += rowH + 8;
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(new Color(151, 177, 188));
        g.drawString("W / S  SELECT        1 / 2 / 3  OR  E  CHOOSE", x + 28, y + h - 18);
    }

    List<String> wrapText(Graphics2D g, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        FontMetrics fm = g.getFontMetrics();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() > 0 && fm.stringWidth(line + " " + word) > maxWidth) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    Rectangle chartFrame(Graphics2D g, int x, int y, int w, int h, String title, String note) {
        g.setColor(new Color(24, 40, 52, 225));
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setColor(new Color(70, 96, 110, 170));
        g.drawRoundRect(x, y, w, h, 12, 12);
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.setColor(new Color(244, 183, 127));
        g.drawString(title, x + 16, y + 22);
        if (note != null) {
            g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            g.setColor(new Color(151, 177, 188));
            g.drawString(note, x + w - 16 - g.getFontMetrics().stringWidth(note), y + 22);
        }
        return new Rectangle(x + 46, y + 38, w - 46 - 18, h - 38 - 28);
    }

    void chartGrid(Graphics2D g, Rectangle pl, int yMax, int yMin) {
        g.setFont(new Font("SansSerif", Font.PLAIN, 9));
        for (int i = 0; i <= 4; i++) {
            int gy = pl.y + pl.height - (int) Math.round(pl.height * i / 4.0);
            g.setColor(new Color(92, 119, 132, i == 0 ? 190 : 80));
            g.drawLine(pl.x, gy, pl.x + pl.width, gy);
            g.setColor(new Color(151, 177, 188));
            String lab = String.valueOf(Math.round(yMin + (yMax - yMin) * i / 4.0));
            g.drawString(lab, pl.x - 6 - g.getFontMetrics().stringWidth(lab), gy + 3);
        }
    }

    void emptyChart(Graphics2D g, Rectangle pl) {
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g.setColor(new Color(151, 177, 188));
        String t = "Not enough data yet.";
        g.drawString(t, pl.x + (pl.width - g.getFontMetrics().stringWidth(t)) / 2, pl.y + pl.height / 2);
    }

    void barChart(Graphics2D g, int x, int y, int w, int h, String title, int[] colA, Color ca, int[] colB, Color cb, String note) {
        Rectangle pl = chartFrame(g, x, y, w, h, title, note);
        int n = colA.length;
        int top = 1;
        for (int v : colA) top = Math.max(top, v);
        if (colB != null) for (int v : colB) top = Math.max(top, v);
        int yMax = niceMax(top);
        chartGrid(g, pl, yMax, 0);
        if (n == 0) { emptyChart(g, pl); return; }
        double group = pl.width / (double) n;
        int bw = (int) Math.max(3, Math.min(22, group * (colB != null ? 0.36 : 0.6)));
        g.setFont(new Font("SansSerif", Font.PLAIN, 9));
        for (int i = 0; i < n; i++) {
            double gx = pl.x + group * i + group / 2;
            int hA = (int) Math.round(pl.height * colA[i] / (double) yMax);
            int off = colB != null ? bw : bw / 2;
            g.setColor(ca);
            g.fillRect((int) gx - off, pl.y + pl.height - hA, bw, hA);
            if (colB != null) {
                int hB = (int) Math.round(pl.height * colB[i] / (double) yMax);
                g.setColor(cb);
                g.fillRect((int) gx, pl.y + pl.height - hB, bw, hB);
            }
            if (n <= 12 || i % 2 == 0) {
                g.setColor(new Color(151, 177, 188));
                String lab = String.valueOf(history.get(i)[0]);
                g.drawString(lab, (int) gx - g.getFontMetrics().stringWidth(lab) / 2, pl.y + pl.height + 14);
            }
        }
    }

    void lineChart(Graphics2D g, int x, int y, int w, int h, String title, int[][] series, Color[] colors, String[] names, boolean fill) {
        Rectangle pl = chartFrame(g, x, y, w, h, title, null);
        int top = 1, bottom = 0, maxX = 1;
        for (int[] smp : samples) maxX = Math.max(maxX, smp[0]);
        for (int[] ser : series) for (int v : ser) { top = Math.max(top, v); bottom = Math.min(bottom, v); }
        int yMax = niceMax(top);
        int yMin = bottom < 0 ? -niceMax(-bottom) : 0;
        chartGrid(g, pl, yMax, yMin);
        if (samples.size() < 2) { emptyChart(g, pl); return; }
        int days = (maxX + DAY_DURATION_SECONDS - 1) / DAY_DURATION_SECONDS;
        g.setFont(new Font("SansSerif", Font.PLAIN, 9));
        int step = Math.max(1, days / 10);
        for (int d = 0; d < days; d += step) {
            int tx = pl.x + (int) Math.round(pl.width * (d * DAY_DURATION_SECONDS) / (double) maxX);
            g.setColor(new Color(92, 119, 132, 60));
            g.drawLine(tx, pl.y, tx, pl.y + pl.height);
            g.setColor(new Color(151, 177, 188));
            g.drawString("D" + (d + 1), tx + 2, pl.y + pl.height + 14);
        }
        java.awt.Stroke old = g.getStroke();
        for (int si = 0; si < series.length; si++) {
            int[] xs = new int[samples.size()], ys = new int[samples.size()];
            for (int i = 0; i < samples.size(); i++) {
                xs[i] = pl.x + (int) Math.round(pl.width * samples.get(i)[0] / (double) maxX);
                ys[i] = pl.y + pl.height - (int) Math.round(pl.height * (series[si][i] - yMin) / (double) (yMax - yMin));
            }
            if (fill) {
                int n = xs.length;
                int[] fx = new int[n + 2], fy = new int[n + 2];
                System.arraycopy(xs, 0, fx, 0, n);
                System.arraycopy(ys, 0, fy, 0, n);
                fx[n] = xs[n - 1]; fy[n] = pl.y + pl.height;
                fx[n + 1] = xs[0]; fy[n + 1] = pl.y + pl.height;
                g.setColor(new Color(colors[si].getRed(), colors[si].getGreen(), colors[si].getBlue(), 46));
                g.fillPolygon(fx, fy, n + 2);
            }
            g.setColor(colors[si]);
            g.setStroke(new BasicStroke(2f));
            g.drawPolyline(xs, ys, xs.length);
        }
        g.setStroke(old);
        int lx = x + w - 16;
        g.setFont(new Font("SansSerif", Font.BOLD, 9));
        for (int si = series.length - 1; si >= 0; si--) {
            int tw = g.getFontMetrics().stringWidth(names[si]);
            lx -= tw;
            g.setColor(colors[si]);
            g.drawString(names[si], lx, y + 22);
            g.fillRect(lx - 12, y + 14, 8, 8);
            lx -= 24;
        }
    }

    void renderRunReport(Graphics2D g) {
        g.setColor(new Color(0, 0, 0, 215));
        g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
        int panelW = 1100, panelH = 650;
        int px = (WORLD_WIDTH - panelW) / 2, py = (WORLD_HEIGHT - panelH) / 2;
        Color accent = new Color(244, 153, 75);
        g.setPaint(new GradientPaint(px, py, new Color(15, 27, 40, 252), px, py + panelH, new Color(20, 36, 49, 250)));
        g.fillRoundRect(px, py, panelW, panelH, 18, 18);
        g.setColor(new Color(104, 148, 159, 190));
        g.drawRoundRect(px, py, panelW, panelH, 18, 18);
        g.setColor(accent);
        g.fillRoundRect(px, py, panelW, 6, 8, 8);
        g.setFont(new Font("SansSerif", Font.BOLD, 28));
        g.drawString("RUN REPORT", px + 30, py + 50);
        g.setFont(new Font("SansSerif", Font.PLAIN, 13));
        g.setColor(new Color(214, 226, 230));
        g.drawString("Saved " + endSaved + "  ·  Lost " + endLost + "  ·  Infections " + infectionsTotal + "  ·  Score " + String.format("%,d", endScore)
                + "  ·  Grade " + endGrade, px + 30, py + 74);
        int gap = 22, cw = (panelW - 60 - gap) / 2, ch = 242;
        int x1 = px + 30, x2 = x1 + cw + gap, y1 = py + 92, y2 = y1 + ch + gap;

        int n = history.size();
        int[] saved = new int[n], lost = new int[n], inf = new int[n];
        for (int i = 0; i < n; i++) { saved[i] = history.get(i)[1]; lost[i] = history.get(i)[2]; inf[i] = history.get(i)[3]; }
        barChart(g, x1, y1, cw, ch, "RESIDENTS SAVED / LOST PER DAY", saved, new Color(109, 198, 146), lost, new Color(225, 112, 83), "green saved  ·  red lost");

        int m = samples.size();
        int[][] sup = new int[3][m];
        int[] sc = new int[m];
        for (int i = 0; i < m; i++) { for (int k = 0; k < 3; k++) sup[k][i] = samples.get(i)[1 + k]; sc[i] = samples.get(i)[4]; }
        lineChart(g, x2, y1, cw, ch, "SUPPLIES OVER TIME", sup,
                new Color[]{new Color(109, 198, 146), new Color(105, 186, 225), new Color(226, 138, 128)}, new String[]{"FOOD", "WATER", "MEDICINE"}, false);
        lineChart(g, x1, y2, cw, ch, "SCORE GROWTH", new int[][]{sc}, new Color[]{new Color(245, 200, 112)}, new String[]{"SCORE"}, true);
        barChart(g, x2, y2, cw, ch, "INFECTIONS PER DAY", inf, new Color(160, 220, 110), null, null, infectionsTotal + " in total");

        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.setColor(new Color(244, 183, 127));
        g.drawString("E / ENTER  BACK", px + 30, py + panelH - 18);
    }

    void renderOverlays(Graphics2D g) {
        renderContagionHud(g);
        renderGoalsCard(g);
        renderTutorial(g);
        renderNotices(g);
    }

    /** Draws the two gate leaves (art embedded in GateArt.java). They slide apart behind the pillars as gateOpen goes 0 -> 1. */
    void renderWallOverlay(Graphics2D g) {
        if (gateLeafLeft == null && gateLeafRight == null && !gateArtFailed) {
            try {
                BufferedImage art = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(
                        java.util.Base64.getDecoder().decode(GateArt.PNG_BASE64)));
                // shrink the art (vertically) so the gate is no taller than the pillars + a little arch
                java.awt.Image small = art.getScaledInstance(art.getWidth(), GATE_DRAW_HEIGHT, java.awt.Image.SCALE_AREA_AVERAGING);
                BufferedImage scaled = new BufferedImage(art.getWidth(), GATE_DRAW_HEIGHT, BufferedImage.TYPE_INT_ARGB);
                Graphics2D sg = scaled.createGraphics();
                sg.drawImage(small, 0, 0, null);
                sg.dispose();
                int half = scaled.getWidth() / 2;
                gateLeafLeft = scaled.getSubimage(0, 0, half, scaled.getHeight());
                gateLeafRight = scaled.getSubimage(half, 0, scaled.getWidth() - half, scaled.getHeight());
            } catch (Exception e) {
                gateArtFailed = true;
            }
        }
        if (gateLeafLeft == null) return;
        int leftW = gateLeafLeft.getWidth(), rightW = gateLeafRight.getWidth();
        int slide = Math.round((leftW + 2) * Math.max(0f, Math.min(1f, gateOpen)));
        java.awt.Shape oldClip = g.getClip();
        g.clipRect(GateArt.X, GATE_DRAW_Y, leftW, GATE_DRAW_HEIGHT);
        g.drawImage(gateLeafLeft, GateArt.X - slide, GATE_DRAW_Y, null);
        g.setClip(oldClip);
        g.clipRect(GateArt.X + leftW, GATE_DRAW_Y, rightW, GATE_DRAW_HEIGHT);
        g.drawImage(gateLeafRight, GateArt.X + leftW + slide, GATE_DRAW_Y, null);
        g.setClip(oldClip);
    }

    /** Finds the lit tip of the flashlight in a sprite frame (the one bright-cream pixel colour). Null if none. */
    double[] torchTipOf(BufferedImage frame) {
        if (frame == null) return null;
        synchronized (torchTipCache) {
            if (torchTipCache.containsKey(frame)) return torchTipCache.get(frame);
            double sx = 0, sy = 0; int n = 0;
            for (int yy = 0; yy < frame.getHeight(); yy++) {
                for (int xx = 0; xx < frame.getWidth(); xx++) {
                    int argb = frame.getRGB(xx, yy);
                    if ((argb >>> 24) > 200 && (argb & 0xFFFFFF) == 0xFFFACD) { sx += xx + 0.5; sy += yy + 0.5; n++; }
                }
            }
            double[] tip = n == 0 ? null : new double[]{sx / n, sy / n};
            torchTipCache.put(frame, tip);
            return tip;
        }
    }

    /** Where a guard's light beam starts: the flashlight in his hand (or his middle in the daytime sprite). */
    double[] guardBeamOrigin(GuardData guard) {
        double[] centre = {guard.posX + PLAYER_WIDTH / 2.0, guard.currentY + PLAYER_HEIGHT / 2.0};
        BufferedImage frame = currentGuardFrame(guard);
        double[] tip = torchTipOf(frame);
        if (tip == null) return centre;
        int height = 56;
        double width = Math.max(1, Math.round(height * frame.getWidth() / (double) frame.getHeight()));
        double scale = height / (double) frame.getHeight();
        int x = (int) guard.posX, y = (int) guard.currentY;
        double drawX = x + PLAYER_WIDTH / 2 - (int) width / 2;
        double drawY = (y + PLAYER_HEIGHT) - height;
        return new double[]{drawX + tip[0] * scale, drawY + tip[1] * scale};
    }

    boolean isOverseerInGuardLight() {
        double playerX = overseerX + PLAYER_WIDTH / 2.0;
        double playerY = overseerY + PLAYER_HEIGHT / 2.0;
        for (GuardData guard : guards) {
            if (guard.inStorage || guard.isInside) continue;
            double dx = Math.cos(guard.flashlightAngle);
            double dy = Math.sin(guard.flashlightAngle);
            double[] origin = guardBeamOrigin(guard);
            double originX = origin[0];
            double originY = origin[1];
            double toPlayerX = playerX - originX;
            double toPlayerY = playerY - originY;
            double alongBeam = toPlayerX * dx + toPlayerY * dy;
            double acrossBeam = Math.abs(toPlayerX * -dy + toPlayerY * dx);
            double beamHalfWidth = 7 + (42 - 7) * Math.max(0, Math.min(1, alongBeam / 150.0));
            if (alongBeam >= 0 && alongBeam <= 150 && acrossBeam <= beamHalfWidth
                    && lightReach(originX, originY, playerX, playerY) >= 1.0) return true;       // a wall in between blocks the light
        }
        return false;
    }

    void renderOverseerLightGlow(Graphics2D g) {
        Graphics2D glow = (Graphics2D) g.create();
        glow.setColor(new Color(255, 230, 145, 48));
        glow.fillOval(overseerX - 8, overseerY - 12, PLAYER_WIDTH + 16, PLAYER_HEIGHT + 24);
        glow.setColor(new Color(255, 239, 183, 36));
        glow.fillOval(overseerX - 3, overseerY - 6, PLAYER_WIDTH + 6, PLAYER_HEIGHT + 12);
        glow.dispose();
    }

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract double lightReach(double x0, double y0, double x1, double y1);
    abstract void renderContagionHud(Graphics2D g);
    abstract void addNotice(String text, Color color);
    abstract public void startDemo();
    abstract List<String> wrapText(Graphics2D g, String text, int maxWidth, Font font);
    abstract void renderTutorial(Graphics2D g);
    abstract void renderNotices(Graphics2D g);
    abstract public void startNewGame();
    abstract boolean saveGame();
    abstract void drawFittedString(Graphics2D g, String text, int x, int baseline, int maxWidth, Font font);
    abstract BufferedImage currentGuardFrame(GuardData guard);
    abstract int getArrivalTruckWidth(BufferedImage sprite);
    abstract void playSound(String kind);
    abstract void addPop(NavActor a, String text, Color color);
    abstract void screenFlash(Color c, long millis, boolean full);
}
