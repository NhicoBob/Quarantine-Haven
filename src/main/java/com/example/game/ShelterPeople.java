package com.example.game;

import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Residents: arrivals and discharge, names and personalities, contagion, masks and isolation, the canteen, social games, critical condition, stories and farewells. */
abstract class ShelterPeople extends ShelterBase {

    /** The second half of every day (the countdown to the next truck) is night. */
    boolean isNight() {
        return darkness() >= 0.5;
    }

    /** Lamps, headlights and flashlights are on once it is properly dark. */
    boolean lightsOn() {
        return darkness() >= 0.4;
    }

    /** 0 = bright day, 1 = deepest night. Follows the day clock so it fades in and out smoothly. */
    double darkness() {
        double sub = Math.max(0.0, Math.min(1.0, (System.currentTimeMillis() - lastTickTime) / 1000.0));
        double e = Math.max(0.0, Math.min(DAY_DURATION_SECONDS, (DAY_DURATION_SECONDS - secondsRemaining) + sub));
        double d = 0.0;
        if (e >= DUSK_START_SECONDS) d = smooth((e - DUSK_START_SECONDS) / (FULL_NIGHT_SECONDS - DUSK_START_SECONDS));
        if (day > 1 && e < SUNRISE_SECONDS) d = Math.max(d, 1.0 - smooth(e / SUNRISE_SECONDS));   // sunrise
        return d;
    }
    /** 0 on day 1, 1 from day DIFFICULTY_DAYS+1 onwards. */
    float difficulty() { return Math.min(1f, Math.max(0f, (day - 1) / (float) DIFFICULTY_DAYS)); }
    float needDecay() { return lerpF(NEED_DECAY_EASY, NEED_DECAY_HARD, difficulty()); }
    int costFood() { return 3 + Math.round(5 * difficulty()); }                 // 3 -> 8
    int costWater() { return costFood(); }
    int costMedicine() { return 2 + Math.round(4 * difficulty()); }             // 2 -> 6
    int costIntensiveMedicine() { return 4 + Math.round(5 * difficulty()); }    // 4 -> 9
    int sicknessBaseMillis() {
        float grace = day <= 2 ? 1.25f : 1f;          // a gentle first two days
        return Math.round(lerpF(110000f, 55000f, difficulty()) * grace);
    }
    int newPatientsToday() { return Math.min(4, 2 + (day - 1) / 8); }           // 2, then 3 from day 9, 4 from day 17
    /** What the truck brings for one item: scaled to how many people there are and what they will use, with a surplus that shrinks. */
    int dailyDelivery(int item, int residents) {
        if (item == 3) return 25 + residents * 2;
        float d = difficulty();
        float cycleSeconds = sicknessBaseMillis() / 1000f + 15f + 30f + 15f;   // healthy time + the 0-30 s random + waiting + treatment
        float illnessesPerDay = DAY_DURATION_SECONDS / cycleSeconds;
        float share = item == 2 ? 0.43f : 0.333f;                            // medicine also covers intensive care
        int cost = item == 2 ? costMedicine() : costFood();
        float generosity = lerpF(2.3f, 1.1f, d);
        return Math.round(residents * illnessesPerDay * share * cost * generosity) + 20;
    }
    /** Does the supply line hold what this need uses up? Doctors will not start on someone they cannot supply. */
    boolean suppliesFor(String need) {
        switch (need) {
            case "HUNGRY": return food >= costFood();
            case "THIRSTY": return water >= costWater();
            case "SICK": return medicine >= costMedicine();
            default: return true;
        }
    }

    /** Every resident and staff member gets a unique name from the pool of 50 the first time it is needed. */
    synchronized String nameOf(NavActor a) {
        if (a.name == null || a.name.isEmpty()) {
            java.util.Set<String> used = new java.util.HashSet<>();
            for (PatientData x : patients) used.add(x.name);
            for (DoctorData x : doctors) used.add(x.name);
            for (GuardData x : guards) used.add(x.name);
            for (ReceptionistData x : receptionists) used.add(x.name);
            List<String> free = new ArrayList<>();
            for (String n : NPC_NAMES) if (!used.contains(n)) free.add(n);
            if (!free.isEmpty()) {
                a.name = free.get(npcRandom.nextInt(free.size()));
            } else {                                   // more than 50 people alive: reuse a name with a suffix
                String base = NPC_NAMES[npcRandom.nextInt(NPC_NAMES.length)];
                int k = 2;
                while (used.contains(base + " " + k)) k++;
                a.name = base + " " + k;
            }
        }
        return a.name;
    }

    synchronized String likesOf(NavActor a) {
        if (a.likes == null || a.likes.isEmpty()) a.likes = NPC_LIKES[npcRandom.nextInt(NPC_LIKES.length)];
        return a.likes;
    }

    void ensurePatientTraits(PatientData p) {
        if (p.traitsReady) return;
        p.traitsReady = true;
        nameOf(p);
        likesOf(p);
        p.restless = p.rand.nextDouble() < 0.30;
        if (traitOf(p) == TRAIT_TROUBLE) p.restless = true;
        assignFriend(p);
        if (p.waitingFor == null || p.waitingFor.isEmpty()) p.waitingFor = WAITING_FOR[npcRandom.nextInt(WAITING_FOR.length)];
        p.nextEscapeMillis = System.currentTimeMillis() + 45_000L + p.rand.nextInt(60_000);
    }

    int isolationBeds() { return day >= 8 ? 3 : 2; }

    int traitOf(PatientData p) { return (int) (((p.id * 2654435761L) >>> 11) & 3L); }

    float traitDecay(PatientData p) { return traitOf(p) == TRAIT_ANXIOUS ? 1.15f : 1f; }

    void assignFriend(PatientData p) {
        if (p.friendId != -1) return;
        p.friendId = 0;
        if (p.rand.nextInt(100) >= 65) return;
        for (PatientData q : patients) {
            if (q == p || q.friendId > 0 || q.leaving) continue;
            p.friendId = q.id;
            q.friendId = p.id;
            return;
        }
    }

    PatientData friendOf(PatientData p) {
        if (p.friendId <= 0) return null;
        for (PatientData q : patients) if (q.id == p.friendId) return q;
        for (PatientData q : isolationWard) if (q.id == p.friendId) return q;
        return null;
    }

    String friendNameOf(PatientData p) {
        PatientData f = friendOf(p);
        return f == null ? null : nameOf(f);
    }

    boolean contagious(PatientData p) {
        return p.need.equals("SICK") && !p.leaving && !p.arriving && !p.exiting;
    }

    boolean closeEnoughToSpread(PatientData a, PatientData b) {
        if (a.isInside != b.isInside) return false;
        if (a.isInside && (a.floor != b.floor || a.ward != b.ward)) return false;
        return Math.hypot(a.posX - b.posX, a.currentY - b.currentY) < (a.isInside ? 90 : 70);
    }

    /** Once a second: the sick spread illness to healthy neighbours, masks go on, kind residents comfort, the isolation ward treats. */
    void updateContagion() {
        long now = System.currentTimeMillis();
        if (now < nextContagionMillis) return;
        nextContagionMillis = now + 1000L;
        if (tutorialActive) return;
        updateIsolationCare(now);
        // masks go on the newly sick (a stubborn resident may refuse); a troublemaker pulls it off again
        for (PatientData p : patients) {
            if (!p.need.equals("SICK")) {
                p.masked = false;
                p.maskChecked = false;
                continue;
            }
            if (!p.maskChecked) {
                p.maskChecked = true;
                if (masks > 0) {
                    if (traitOf(p) == TRAIT_STUBBORN && p.rand.nextInt(100) < 50) {
                        addPop(p, "NO MASK!", new Color(240, 170, 110));
                    } else {
                        masks--;
                        p.masked = true;
                        addPop(p, "MASK ON", new Color(210, 236, 244));
                    }
                }
            } else if (p.masked && traitOf(p) == TRAIT_TROUBLE && p.rand.nextInt(100) < 5) {
                p.masked = false;
                addPop(p, "MASK OFF", new Color(240, 170, 110));
            }
        }
        if (day <= 1) return;                                   // day 1 is a calm start
        float base = Math.min(0.04f, 0.012f + 0.0012f * day);
        for (PatientData s : patients) {
            if (!contagious(s)) continue;
            float out = s.masked ? 0.2f : 1f;
            for (PatientData t : patients) {
                if (t == s || t.leaving || t.arriving || t.exiting || !t.need.equals("HEALTHY")) continue;
                if (!closeEnoughToSpread(s, t)) continue;
                float chance = base * out * (t.masked ? 0.5f : 1f) * (traitOf(t) == TRAIT_ANXIOUS ? 1.5f : 1f);
                if (t.rand.nextFloat() < chance) infect(t, s, now);
            }
        }
        // kind residents sit with the weak and lift their spirits
        for (PatientData k : patients) {
            if (traitOf(k) != TRAIT_KIND || !k.need.equals("HEALTHY") || k.leaving || k.arriving || k.exiting) continue;
            for (PatientData t : patients) {
                if (t == k || t.hp >= 70f || t.hp <= 0f || t.leaving || t.arriving || !closeEnoughToSpread(k, t)) continue;
                t.hp = Math.min(100f, t.hp + 1.5f);
            }
        }
    }

    void infect(PatientData t, PatientData from, long now) {
        t.need = "SICK";
        t.needTimer = now;
        t.maskChecked = false;
        infectionsToday++;
        infectionsTotal++;
        addPop(t, "CAUGHT IT", new Color(150, 225, 120));
        if (now - lastInfectNoticeMillis > 4000L) {
            lastInfectNoticeMillis = now;
            String m = nameOf(t) + " caught it from " + nameOf(from) + "!  Isolate (I) or mask the sick.";
            currentEvent = m;
            addNotice(m, new Color(160, 220, 110));
        }
    }

    /** The sick resident nearest to the overseer that could be moved to the isolation ward. */
    PatientData nearestIsolable() {
        PatientData best = null;
        double bd = 95;
        for (PatientData p : patients) {
            if (!contagious(p) || p.escaping || p.escorted) continue;
            if (p.isInside != (insideBuilding != null)) continue;
            if (p.isInside && (p.floor != currentFloor || p.ward != currentWard())) continue;
            double d = Math.hypot(p.posX - overseerX, p.currentY - overseerY);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    void isolateNearestSick() {
        if (hirePanelOpen || storagePanelOpen || endScreenOpen) return;
        PatientData p = nearestIsolable();
        if (p == null) {
            addNotice("Nobody sick within reach. Stand next to a sick resident and press I.", new Color(190, 205, 212));
            return;
        }
        isolatePatient(p);
    }

    boolean isolatePatient(PatientData p) {
        if (!patients.contains(p)) return false;
        if (isolationWard.size() >= isolationBeds()) {
            addNotice("The isolation ward is full (" + isolationBeds() + " beds).", new Color(240, 140, 95));
            return false;
        }
        long now = System.currentTimeMillis();
        if (p.playState != 0) {
            PatientData partner = p.playPartner;
            resetPlay(p, now);
            if (partner != null) resetPlay(partner, now);
        }
        p.canteenState = 0;
        p.resting = false;
        p.lyingDown = false;
        p.escaping = false;
        p.orderedToRoom = false;
        p.masked = false;
        p.maskChecked = true;
        p.isoSince = now;
        if (talkTarget == p) closeTalk();
        addPop(p, "ISOLATED", new Color(150, 225, 120));
        patients.remove(p);
        isolationWard.add(p);
        String m = nameOf(p) + " was moved to the isolation ward  (" + isolationWard.size() + "/" + isolationBeds() + ").";
        currentEvent = m;
        addNotice(m, new Color(150, 225, 120));
        playSound("goal");
        return true;
    }

    /** Isolation ward: no one catches anything from them, hp drains slowly, and after a while they are treated (uses medicine). */
    void updateIsolationCare(long now) {
        for (PatientData q : isolationWard) {
            if (now - q.isoSince < 45_000L || medicine < costMedicine()) continue;
            medicine = Math.max(0, medicine - costMedicine());
            q.need = "HEALTHY";
            q.hp = Math.min(100f, q.hp + 20f);
            q.needTimer = now;
            q.masked = false;
            q.maskChecked = false;
            q.posX = ISO_DOOR_X;
            q.currentY = ISO_DOOR_Y;
            q.isInside = false;
            q.floor = 1;
            q.destInside = false;
            q.targetX = q.posX;
            q.targetY = q.currentY;
            q.orderedToRoom = true;
            resetNav(q.nav);
            isolationWard.remove(q);
            patients.add(q);
            dayTreated++;
            checkDailyGoals();
            score += 20;
            addPop(q, "RECOVERED", new Color(132, 214, 165));
            String m = nameOf(q) + " recovered in isolation and is heading back to " + hisOf(q) + " room.";
            currentEvent = m;
            addNotice(m, new Color(132, 214, 165));
        }
    }

    void updateIsolationTick() {
        if (isolationWard.isEmpty() || tutorialActive) return;
        for (PatientData q : isolationWard) {
            q.hp -= needDecay() * 0.35f;
            if (day <= 2 && q.hp < 6f) q.hp = 6f;
            if (q.hp <= 0f) {
                isolationWard.remove(q);
                score -= 100;
                recordDeath(q);
            }
        }
    }

    void buyMasks() {
        tutMasksPressed = true;
        if (hirePanelOpen || storagePanelOpen || endScreenOpen) return;
        int cost = 30;
        if (masks >= MASK_CAP) {
            addNotice("The mask box is full.", new Color(190, 205, 212));
        } else if (currencyPoints < cost) {
            addNotice("Not enough supply points for masks (" + cost + ").", new Color(240, 140, 95));
        } else {
            currencyPoints -= cost;
            masks = Math.min(MASK_CAP, masks + 4);
            addNotice("Bought 4 masks  (-" + cost + " pts).  Masks: " + masks, new Color(210, 236, 244));
            playSound("goal");
        }
    }

    /** Keeps the run's numbers for the end-of-run report. */
    void sampleStats() {
        int sickNow = 0;
        for (PatientData p : patients) if (contagious(p)) sickNow++;
        if (sickNow > peakSick) { peakSick = sickNow; peakSickDay = day; }
        if (secondsRemaining % 10 != 0) return;
        int x = (day - 1) * DAY_DURATION_SECONDS + (DAY_DURATION_SECONDS - secondsRemaining);
        samples.add(new int[]{x, food + storedStock[0], water + storedStock[1], medicine + storedStock[2], score, masks});
        if (samples.size() > 1400) {                       // endless runs: keep it light, drop every other old sample
            for (int i = samples.size() - 2; i >= 0; i -= 2) samples.remove(i);
        }
    }

    void recordDayHistory() {
        history.add(new int[]{day, sumDischarged, sumLost, infectionsToday, score,
                food + storedStock[0], water + storedStock[1], medicine + storedStock[2], masks});
        historyLastDay = day;
    }

    // ---- personality text ----
    String traitStory(PatientData p) {
        String He = cap(heOf(p)), his = hisOf(p);
        int v = Math.floorMod(p.id, 3);
        switch (traitOf(p)) {
            case TRAIT_ANXIOUS:
                return v == 0 ? He + " counts the days on " + his + " fingers and checks " + his + " temperature twice an hour."
                        : v == 1 ? He + " hasn't slept properly since the news broke. Every cough in the hall makes " + himOf(p) + " flinch."
                        : He + " keeps a little notebook of every symptom " + heOf(p) + " has ever felt.";
            case TRAIT_STUBBORN:
                return v == 0 ? He + " never takes advice the first time. " + He + " says rules are for people with no plan."
                        : v == 1 ? He + " argued with three doctors before agreeing to come here, and still thinks " + heOf(p) + " didn't need to."
                        : He + " dug in " + his + " heels at the gate. Orders feel like insults to " + himOf(p) + ".";
            case TRAIT_KIND:
                return v == 0 ? He + " shares " + his + " bread with whoever looks hungry and sits with anyone who feels low."
                        : v == 1 ? He + " volunteered to come early so others could stay home. " + He + " hums to calm the room."
                        : He + " remembers everyone's name by the second day and asks after their families.";
            default:
                return v == 0 ? He + " has been caught climbing fences since school. " + He + " calls it exploring."
                        : v == 1 ? He + " thinks every rule has a loophole and loves finding it. The guards know " + himOf(p) + " well."
                        : He + " pulls pranks to pass the time. Masks, apparently, are \"itchy\".";
        }
    }

    String traitQuip(PatientData p) {
        switch (traitOf(p)) {
            case TRAIT_ANXIOUS: return pick(" Is it safe to stand this close to anyone?", " I keep washing my hands. Is that normal?");
            case TRAIT_STUBBORN: return pick(" And no, I still don't need a mask.", " I'd handle this better if people left me alone.");
            case TRAIT_KIND: return pick(" How is everyone else holding up?", " If anyone needs company, I'm free.");
            default: return pick(" The fence by the gate looks easy to climb, by the way.", " Bored. Is there anything fun to break?");
        }
    }

    String roleOf(NavActor a) {
        return a instanceof PatientData ? "Resident" : a instanceof DoctorData ? "Doctor" : a instanceof ReceptionistData ? "Receptionist" : "Guard";
    }

    String moodOf(PatientData p) {
        switch (p.need) {
            case "HUNGRY": return "Hungry";
            case "THIRSTY": return "Thirsty";
            case "SICK": return "Sick";
            default: break;
        }
        if (p.hp >= 80) return "Cheerful";
        if (p.hp >= 50) return "Okay";
        if (p.hp >= 25) return "Weak";
        return "Struggling";
    }

    String pick(String... lines) {
        return lines[npcRandom.nextInt(lines.length)];
    }

    boolean talkableNow(NavActor a) {
        if (a instanceof PatientData) {
            PatientData p = (PatientData) a;
            if (p.arriving || p.exiting) return false;
        }
        if (a instanceof GuardData && ((GuardData) a).inStorage) return false;
        if (insideBuilding == null) return !a.isInside;
        if (isStorageRoom()) return a instanceof ReceptionistData && ((ReceptionistData) a).storage;
        return a.isInside && a.floor == currentFloor && a.ward == currentWard();
    }

    /** The closest resident / staff member within talking distance of the overseer, or null. */
    NavActor findTalkTarget() {
        if (pauseMenuOpen) return null;
        double cx = overseerX + PLAYER_WIDTH / 2.0, cy = overseerY + PLAYER_HEIGHT / 2.0;
        NavActor best = null;
        double bestDist = Double.MAX_VALUE;
        List<NavActor> all = new ArrayList<>();
        all.addAll(patients);
        all.addAll(doctors);
        all.addAll(guards);
        all.addAll(receptionists);
        for (NavActor a : all) {
            if (!talkableNow(a)) continue;
            double d = Math.hypot(a.posX + PLAYER_WIDTH / 2.0 - cx, a.currentY + PLAYER_HEIGHT / 2.0 - cy);
            if (d < (a instanceof ReceptionistData ? 58.0 : 34.0) && d < bestDist) {
                bestDist = d;
                best = a;
            }
        }
        return best;
    }

    void openTalk(NavActor a) {
        talkTarget = a;
        talkRow = 0;
        if (a instanceof PatientData) { dayChats++; checkDailyGoals(); }
        if (a instanceof ReceptionistData && ((ReceptionistData) a).storage) tutMetJenny = true;
        if (a instanceof PatientData) ensurePatientTraits((PatientData) a);
        nameOf(a);
        likesOf(a);
        talkReply = a instanceof PatientData
                ? pick("\"Oh, hello, Overseer.\"", "\"Hi! Did you need something?\"", "\"Hey. Nice to see a friendly face.\"")
                : a instanceof DoctorData
                ? pick("\"Overseer. Everything alright?\"", "\"Good to see you. How can I help?\"")
                : a instanceof ReceptionistData && ((ReceptionistData) a).storage
                ? pick("\"Storeroom desk, Jenny speaking! Every crate is counted, Overseer.\"", "\"Hi, Overseer! Want the stock numbers?\"")
                : a instanceof ReceptionistData
                ? pick("\"Welcome, Overseer. Need anything from the front desk?\"", "\"Front desk here. How can I help?\"")
                : pick("\"Evening, Overseer. All quiet.\"", "\"Overseer. Anything you need?\"");
        talkLastKeyMillis = System.currentTimeMillis();
        talkKeysDown.clear();
        talkKeysDown.add(KeyEvent.VK_E);     // the E that opened this must be released before it can confirm anything
    }

    void closeTalk() {
        talkTarget = null;
        talkReply = "";
        talkKeysDown.clear();
    }

    List<String> talkOptions() {
        List<String> o = new ArrayList<>();
        o.add("How are you feeling?");
        o.add("What do you like?");
        o.add("Chat about " + likesOf(talkTarget));
        if (talkTarget instanceof PatientData && ((PatientData) talkTarget).escaping) o.add("Ask them to go back inside");
        if (talkTarget instanceof GuardData) {
            GuardData gd = (GuardData) talkTarget;
            o.add(gd.duty == 1 ? "Tell them to stop mopping" : "Ask them to mop the yard");
            o.add(gd.duty == 2 ? "Tell them to stop sweeping" : "Ask them to sweep the leaves");
        }
        if (talkTarget instanceof PatientData && contagious((PatientData) talkTarget) && !((PatientData) talkTarget).escaping) o.add("Move to isolation ward");
        if (talkTarget instanceof PatientData) {
            o.add("Ask about their story");
            if (((PatientData) talkTarget).chatCount > 0) o.add("Ask what they've noticed");
        }
        if (talkTarget instanceof ReceptionistData) o.add(((ReceptionistData) talkTarget).storage ? "Ask for a stock report" : "Ask for a floor report");
        o.add("Goodbye");
        return o;
    }

    void talkMenuKey(int keyCode) {
        if (talkTarget == null) return;
        if (keyCode == KeyEvent.VK_Q) {
            closeTalk();
            return;
        }
        if (!talkKeysDown.add(keyCode)) return;      // held key / auto-repeat: only the first press counts
        long now = System.currentTimeMillis();
        if (now - talkLastKeyMillis < 80) return;
        talkLastKeyMillis = now;
        int rows = talkOptions().size();
        switch (keyCode) {
            case KeyEvent.VK_W:
            case KeyEvent.VK_UP:
                talkRow = (talkRow - 1 + rows) % rows;
                break;
            case KeyEvent.VK_S:
            case KeyEvent.VK_DOWN:
                talkRow = (talkRow + 1) % rows;
                break;
            case KeyEvent.VK_E:
                // Mark E as held so the repeat after "Goodbye" can't re-open the dialogue until the key is released
                interactionKeyDown = true;
                talkSelect();
                break;
            case KeyEvent.VK_ENTER:
                talkSelect();
                break;
            default:
                break;
        }
    }

    void talkSelect() {
        NavActor t = talkTarget;
        List<String> opts = talkOptions();
        String choice = opts.get(Math.min(talkRow, opts.size() - 1));
        if (choice.equals("Goodbye")) {
            closeTalk();
        } else if (choice.equals("How are you feeling?")) {
            talkReply = feelingLine(t);
        } else if (choice.equals("What do you like?")) {
            talkReply = likesLine(t);
        } else if (choice.startsWith("Chat about")) {
            talkReply = chatLine(t);
        } else if ((choice.equals("Ask them to mop the yard") || choice.equals("Tell them to stop mopping")) && t instanceof GuardData) {
            talkReply = setGuardDuty((GuardData) t, choice.startsWith("Ask") ? 1 : 0);
        } else if ((choice.equals("Ask them to sweep the leaves") || choice.equals("Tell them to stop sweeping")) && t instanceof GuardData) {
            talkReply = setGuardDuty((GuardData) t, choice.startsWith("Ask") ? 2 : 0);
        } else if (choice.equals("Move to isolation ward") && t instanceof PatientData) {
            isolatePatient((PatientData) t);
        } else if (choice.equals("Ask about their story") && t instanceof PatientData) {
            talkReply = storyLine((PatientData) t);
        } else if (choice.equals("Ask what they've noticed") && t instanceof PatientData) {
            talkReply = hintLine((PatientData) t);
        } else if (choice.equals("Ask for a stock report")) {
            talkReply = "\"" + stockReportText() + "\"";
        } else if (choice.equals("Ask for a floor report")) {
            talkReply = "\"" + floorReportText() + "\"";
        } else if (choice.equals("Ask them to go back inside") && t instanceof PatientData) {
            PatientData p = (PatientData) t;
            p.escaping = false;
            p.orderedToRoom = true;
            p.nextEscapeMillis = System.currentTimeMillis() + 120_000L;
            for (GuardData g : guards) {
                if (g.escortTarget == p) {
                    g.escortTarget = null;
                    g.taskState = 0;
                    g.roamPicked = false;
                    resetNav(g.nav);
                }
            }
            talkReply = pick("\"...Fine. You're right. I'll go back to my room.\"",
                    "\"Okay, okay. I'll head back. Thanks for talking me down.\"");
            addNotice(nameOf(p) + " agreed to go back inside.", new Color(132, 214, 165));
        }
    }

    String feelingLine(NavActor a) {
        if (a instanceof ReceptionistData && ((ReceptionistData) a).storage) {
            return pick("\"Counting crates by lamplight. Somebody has to know where the last bandage went!\"", "\"Doing great. The shelves are in order and the forklifts are behaving.\"");
        }
        if (a instanceof ReceptionistData) {
            return pick("\"Busy at the desk, but I can't complain. Ask me for a floor report anytime.\"", "\"All calm up here. I keep an eye on everyone who walks past.\"");
        }
        if (a instanceof DoctorData) {
            int needCare = 0;
            for (PatientData p : patients) if (!p.need.equals("HEALTHY")) needCare++;
            return needCare == 0
                    ? pick("\"Quiet shift. Everyone looks stable right now.\"", "\"I'm good. Nobody needs me at the moment, which is the best kind of day.\"")
                    : "\"Busy, but I'm managing. " + needCare + " resident" + (needCare == 1 ? " needs" : "s need") + " care right now.\"";
        }
        if (a instanceof GuardData) {
            return lightsOn()
                    ? pick("\"Doing fine. It's dark, but my flashlight is working.\"", "\"Alert and awake. Nobody's getting past me tonight.\"")
                    : pick("\"All good. The grounds are secure.\"", "\"Fine, thanks. Just keeping watch on the gate.\"");
        }
        PatientData p = (PatientData) a;
        String line;
        switch (p.need) {
            case "HUNGRY": line = pick("My stomach is growling... I haven't eaten properly in hours.", "I'm really hungry. Could someone bring me some food?"); break;
            case "THIRSTY": line = pick("I'm so thirsty. Please, some water?", "My mouth is bone dry... water, please."); break;
            case "SICK": line = pick("I feel awful. Everything aches and I keep shivering.", "I think I'm getting worse. Can a doctor see me soon?"); break;
            default:
                if (p.hp >= 80) line = pick("I feel great today! The rest is really helping.", "Honestly? Much better. Thank you for looking after us.");
                else if (p.hp >= 50) line = pick("I'm doing okay. A bit tired, but okay.", "Not bad. I could use some fresh air, though.");
                else if (p.hp >= 25) line = pick("I'm not feeling good... I'm so weak.", "I've been better. My legs feel like jelly.");
                else line = pick("I... can barely stand. Please, help me.", "Everything's spinning. I need a doctor.");
                break;
        }
        if (p.need.equals("HEALTHY") && p.hp >= 50 && p.rand.nextInt(100) < 60) line += traitQuip(p);
        if (p.restless && p.need.equals("HEALTHY")) line += " Between us... I really miss home. I keep thinking about slipping out.";
        int dayNo = Math.max(1, Math.min(QUARANTINE_DAYS, day - p.arrivalDay + 1));
        return "\"" + line + "\"   (Quarantine day " + dayNo + " of " + QUARANTINE_DAYS + ")";
    }

    String likesLine(NavActor a) {
        String l = likesOf(a);
        if (a instanceof PatientData) {
            return pick("\"I love " + l + ". It makes the days here feel shorter.\"",
                    "\"" + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ". It reminds me of home.\"");
        }
        if (a instanceof ReceptionistData) return "\"Between calls? " + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ". It helps with the quiet hours.\"";
        if (a instanceof DoctorData) return "\"When I'm off shift? " + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ", definitely.\"";
        return "\"" + Character.toUpperCase(l.charAt(0)) + l.substring(1) + " keeps me sharp between rounds.\"";
    }

    String chatLine(NavActor a) {
        String l = likesOf(a);
        if (!(a instanceof PatientData)) {
            return "\"Ha, you remembered! Talking about " + l + " is a nice break. Thanks, Overseer.\"";
        }
        PatientData p = (PatientData) a;
        long now = System.currentTimeMillis();
        if (now < p.chatCooldownUntil) return "\"I'd love to keep chatting about " + l + ", but I'm a little tired right now.\"";
        p.chatCooldownUntil = now + 45_000L;
        p.chatCount++;
        String trust = p.chatCount == 1 ? "  They seem to trust you now - ask what they've noticed." : "";
        if (p.nextEscapeMillis < now + 60_000L) p.nextEscapeMillis = now + 60_000L + p.rand.nextInt(30_000);   // calmer for a while
        if (p.hp >= 100f) return "\"You talk about " + l + " for a while. " + nameOf(p) + " beams, in great spirits already!\"" + trust;
        p.hp = Math.min(100f, p.hp + 5f);
        score += 5;
        return "You talk about " + l + " for a while. " + nameOf(p) + " smiles and looks a little better.  (+5 HP)" + trust;
    }

    BufferedImage portraitFor(NavActor a) {
        BufferedImage[] frames = a instanceof DoctorData ? doctorIdleDown
                : a instanceof GuardData ? guardIdleDown
                : a instanceof ReceptionistData ? (((ReceptionistData) a).storage ? jennyFrames : receptionistFrames)
                : ((PatientData) a).isFemale ? femalePatientIdleDown : malePatientIdleDown;
        if (frames == null || frames.length == 0 || frames[0] == null) return null;
        BufferedImage frame = frames[0];
        synchronized (portraitCache) {
            BufferedImage cached = portraitCache.get(frame);
            if (cached != null) return cached;
            int minX = frame.getWidth(), minY = frame.getHeight(), maxX = -1, maxY = -1;
            for (int yy = 0; yy < frame.getHeight(); yy++) {
                for (int xx = 0; xx < frame.getWidth(); xx++) {
                    if ((frame.getRGB(xx, yy) >>> 24) > 40) {
                        minX = Math.min(minX, xx); maxX = Math.max(maxX, xx);
                        minY = Math.min(minY, yy); maxY = Math.max(maxY, yy);
                    }
                }
            }
            if (maxX < 0) return null;
            boolean bigHead = a instanceof ReceptionistData && ((ReceptionistData) a).storage && jennyFrames != receptionistFrames;
            int h = Math.max(8, (int) Math.round((maxY - minY + 1) * (bigHead ? 0.76 : 0.50)));   // head and shoulders (chibi art has a bigger head)
            int w = maxX - minX + 1;
            int side = Math.max(w, h);                                          // square crop, centred
            int cx = (minX + maxX) / 2;
            int x0 = Math.max(0, Math.min(frame.getWidth() - side, cx - side / 2));
            BufferedImage out = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
            Graphics2D og = out.createGraphics();
            int srcH = Math.min(side, frame.getHeight() - minY);          // 1:1, never stretched
            og.drawImage(frame, 0, 0, side, srcH, x0, minY, x0 + side, minY + srcH, null);
            og.dispose();
            portraitCache.put(frame, out);
            return out;
        }
    }

    /** Genshin-style dialogue: a slim see-through bar at the bottom with the speaker's head on the left. */
    void renderTalkPanel(Graphics2D g) {
        NavActor t = talkTarget;
        if (t == null) return;
        List<String> opts = talkOptions();
        int boxW = 600, boxH = 112;
        int bx = (WORLD_WIDTH - boxW) / 2 - 90, by = WORLD_HEIGHT - boxH - 22;

        // bar: dark glass, fading out toward the sides
        g.setPaint(new java.awt.LinearGradientPaint(bx, 0, bx + boxW, 0, new float[]{0f, 0.5f, 1f},
                new Color[]{new Color(10, 16, 26, 70), new Color(10, 16, 26, 160), new Color(10, 16, 26, 70)}));
        g.fillRoundRect(bx, by, boxW, boxH, 14, 14);
        g.setColor(new Color(236, 214, 160, 110));
        g.drawLine(bx + 16, by, bx + boxW - 16, by);
        g.drawLine(bx + 16, by + boxH, bx + boxW - 16, by + boxH);

        // portrait
        int pS = 84, pX = bx + 16, pY = by + (boxH - pS) / 2;
        g.setColor(new Color(10, 16, 26, 150));
        g.fillRoundRect(pX, pY, pS, pS, 12, 12);
        BufferedImage face = portraitFor(t);
        if (face != null) {
            java.awt.Shape oldClip = g.getClip();
            g.clip(new java.awt.geom.RoundRectangle2D.Float(pX, pY, pS, pS, 12, 12));
            Object oldHint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(face, pX + 2, pY + 2, pS - 4, pS - 4, null);
            if (oldHint != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldHint);
            g.setClip(oldClip);
        } else {
            g.setFont(new Font("SansSerif", Font.BOLD, 36));
            g.setColor(new Color(236, 214, 160));
            String initial = nameOf(t).substring(0, 1);
            g.drawString(initial, pX + (pS - g.getFontMetrics().stringWidth(initial)) / 2, pY + pS / 2 + 13);
        }
        g.setColor(new Color(236, 214, 160, 190));
        g.drawRoundRect(pX, pY, pS, pS, 12, 12);

        // name + mood
        int tx = pX + pS + 18;
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.setColor(new Color(255, 225, 150));
        String title = nameOf(t);
        g.drawString(title, tx, by + 26);
        int tw = g.getFontMetrics().stringWidth(title);
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        String sub = roleOf(t);
        Color moodColor = new Color(190, 205, 212);
        if (t instanceof PatientData) {
            PatientData p = (PatientData) t;
            sub += "  ·  " + TRAIT_NAMES[traitOf(p)] + "  ·  " + moodOf(p).toLowerCase() + "  ·  HP " + Math.round(Math.max(0, p.hp));
            moodColor = p.hp > 50 ? new Color(150, 225, 175) : p.hp > 25 ? new Color(250, 210, 125) : new Color(245, 140, 120);
        }
        g.setColor(moodColor);
        g.drawString(sub, tx + tw + 10, by + 26);

        // speech (at most 3 lines)
        Font bodyFont = new Font("SansSerif", Font.PLAIN, 13);
        int textW = boxW - (pS + 16 + 18) - 20;
        g.setFont(bodyFont);
        g.setColor(new Color(244, 244, 238));
        int ly = by + 34;
        int lines = 0;
        for (String line : wrapText(g, talkReply, textW, bodyFont)) {
            if (lines++ >= 3) break;
            g.setFont(bodyFont);
            g.drawString(line, tx, ly + 14);
            ly += 19;
        }

        // choices: small pills stacked on the right of the bar
        int pillW = 236, pillH = 28, gap = 6;
        int ox = bx + boxW + 18;
        int oy = by + boxH - (opts.size() * (pillH + gap) - gap);
        for (int i = 0; i < opts.size(); i++) {
            boolean sel = i == talkRow;
            int ry = oy + i * (pillH + gap);
            g.setColor(sel ? new Color(255, 240, 205, 215) : new Color(10, 16, 26, 135));
            g.fillRoundRect(ox, ry, pillW, pillH, 16, 16);
            g.setColor(sel ? new Color(255, 255, 255, 230) : new Color(236, 214, 160, 90));
            g.drawRoundRect(ox, ry, pillW, pillH, 16, 16);
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            g.setColor(sel ? new Color(40, 34, 24) : new Color(226, 232, 232));
            drawFittedString(g, opts.get(i), ox + 14, ry + 18, pillW - 28, new Font("SansSerif", Font.BOLD, 12));
        }
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        g.setColor(new Color(236, 214, 160, 210));
        g.drawString("W/S  SELECT    E  CONFIRM    Q  LEAVE", ox, oy - 8);
    }   // optional own art for ward 2 (interior_map_2.png / interior_map_upper_2.png)

    /** 0 = PATIENT WARD 1, 1 = PATIENT WARD 2 (whichever ward building the overseer is standing in). */
    int currentWard() {
        return insideBuilding != null && insideBuilding.equals(buildingNames[1]) ? 1 : 0;
    }

    boolean canteenSpotTaken(int ward, int floor, int spot, PatientData except) {
        for (PatientData o : patients) {
            if (o != except && o.canteenState != 0 && o.ward == ward && o.canteenFloor == floor && o.canteenSpot == spot) return true;
        }
        return false;
    }

    boolean startCanteen(PatientData p, boolean meal, long now) {
        int floor = p.isInside ? p.floor : 1;
        for (int i = 0; i < CANTEEN_SPOTS.length; i++) {
            if (canteenSpotTaken(p.ward, floor, i, p)) continue;
            p.canteenState = 1;
            p.canteenSpot = i;
            p.canteenFloor = floor;
            p.canteenX = CANTEEN_SPOTS[i][0];
            p.canteenY = CANTEEN_SPOTS[i][1];
            p.canteenMeal = meal;
            p.canteenStartMillis = now;
            return true;
        }
        return false;
    }

    void endCanteen(PatientData p, long now, long cooldownMillis) {
        p.canteenState = 0;
        p.canteenSpot = -1;
        p.roamTimer = now;
        p.nextCanteenMillis = now + cooldownMillis;
    }

    void addFloat(PatientData p, String text, Color color) {
        long now = System.currentTimeMillis();
        floatTexts.removeIf(ft -> now - ft.born > 1800L);
        FloatText ft = new FloatText();
        ft.text = text;
        ft.x = p.canteenX + PLAYER_WIDTH / 2f;
        ft.y = p.canteenY - 30f;
        ft.born = now;
        ft.ward = p.ward;
        ft.floor = p.canteenFloor;
        ft.color = color;
        floatTexts.add(ft);
    }

    void renderFloatTexts(Graphics2D g) {
        long now = System.currentTimeMillis();
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        for (FloatText ft : floatTexts) {
            long age = now - ft.born;
            if (age > 1800L) continue;
            if (ft.ward != currentWard() || ft.floor != currentFloor) continue;
            float k = age / 1800f;
            int x = Math.round(ft.x) - g.getFontMetrics().stringWidth(ft.text) / 2;
            int y = Math.round(ft.y - 22 * k);
            int alpha = Math.max(0, Math.min(255, Math.round(255 * (1 - k))));
            g.setColor(new Color(0, 0, 0, alpha / 2));
            g.drawString(ft.text, x + 1, y + 1);
            g.setColor(new Color(ft.color.getRed(), ft.color.getGreen(), ft.color.getBlue(), alpha));
            g.drawString(ft.text, x, y);
        }
    }

    /** A meal at the canteen uses up food AND water from the supply line. */
    void finishMeal(PatientData p, long now) {
        int f, w;
        if (p.canteenMeal) {                       // just a meal with friends
            f = MEAL_FOOD;
            w = MEAL_WATER;
            p.hp = Math.min(100f, p.hp + 2f);
        } else if (p.need.equals("HUNGRY")) {
            f = costFood();
            w = MEAL_WATER;
        } else {
            f = MEAL_FOOD;
            w = costWater();
        }
        f = Math.min(f, Math.max(0, food));
        w = Math.min(w, Math.max(0, water));
        food -= f;
        water -= w;
        addFloat(p, "-" + f + " FOOD   -" + w + " WATER", new Color(244, 200, 130));
        if (p.canteenMeal) {
            endCanteen(p, now, 60_000L + p.rand.nextInt(60_000));
            return;
        }
        String need = p.need;
        p.need = "HEALTHY";
        p.hp = Math.min(100f, p.hp + 25f);
        p.needTimer = now;
        score += 10;
        currentEvent = nameOf(p) + (need.equals("HUNGRY") ? " ate" : " had a drink") + " at the canteen.  (-" + f + " food, -" + w + " water, +10)";
        endCanteen(p, now, 5000L);
    }

    /** Hungry / thirsty residents walk to the canteen of their ward and help themselves; healthy ones sometimes drop by. */
    boolean updateCanteen(PatientData p, long nowMs) {
        if (p.canteenState == 0) {
            boolean hungry = p.need.equals("HUNGRY") || p.need.equals("THIRSTY");
            if (!hungry || p.orderedToRoom || p.hp < REST_HP_LOW || nowMs < p.nextCanteenMillis
                    || !suppliesFor(p.need) || isTargetedByOtherDoctor(p, null)) return false;
            return startCanteen(p, false, nowMs);
        }
        boolean needOk = p.need.equals("HUNGRY") || p.need.equals("THIRSTY");
        boolean bad = p.orderedToRoom || p.escaping || p.escorted || p.hp < REST_HP_LOW
                || (p.canteenMeal ? (!p.need.equals("HEALTHY") || food < 8 || water < 6) : (!needOk || !suppliesFor(p.need)))
                || (p.canteenState == 1 && nowMs - p.canteenStartMillis > 60_000L);
        if (bad) {
            endCanteen(p, nowMs, 15_000L);
            return false;
        }
        if (p.canteenState == 1) {
            if (travelTo(p, true, p.canteenFloor, p.canteenX, p.canteenY, 1.4f)) {
                p.canteenState = 2;
                p.eatUntilMillis = nowMs + CANTEEN_EAT_MILLIS;
            }
            return true;
        }
        p.facing = FACE_DOWN;
        if (nowMs >= p.eatUntilMillis) finishMeal(p, nowMs);
        return true;
    }

    /** A flat pixel-art box with a 1px dark outline, like the furniture in the ward art. */
    void pxBox(Graphics2D g, int x, int y, int w, int h, Color fill) {
        g.setColor(PX_OUTLINE);
        g.fillRect(x - 1, y - 1, w + 2, h + 2);
        g.setColor(fill);
        g.fillRect(x, y, w, h);
    }

    void renderCanteen(Graphics2D g) {
        int ward = currentWard();
        Color accent = ward == 0 ? new Color(236, 170, 60) : new Color(80, 190, 170);
        Rectangle c = CANTEEN_COUNTER;
        int serverCx = c.x + 120;

        // painted queue line on the floor, like the corridor markings
        g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 110));
        for (int x = c.x; x < c.x + c.width; x += 12) g.fillRect(x, c.y + c.height + 12, 7, 2);
        g.setColor(new Color(0, 0, 0, 55));
        g.fillRect(c.x + 2, c.y + c.height, c.width, 4);

        // wall sign: dark plate with a hazard strip, same look as the UP / DOWN signs
        int sx = c.x, sy = c.y - 62, sw = c.width;
        pxBox(g, sx, sy, sw, 20, new Color(22, 33, 45));
        for (int x = sx; x < sx + sw; x += 8) {
            g.setColor(((x - sx) / 8) % 2 == 0 ? new Color(232, 186, 50) : new Color(20, 24, 28));
            g.fillRect(x, sy, Math.min(8, sx + sw - x), 4);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 13));
        boolean stocked = food >= costFood() && water >= costWater();
        String sign = !stocked ? "NO SUPPLIES" : ward == 0 ? "CANTEEN  A" : "CANTEEN  B";
        g.setColor(new Color(150, 182, 206));
        g.drawString(sign, sx + (sw - g.getFontMetrics().stringWidth(sign)) / 2, sy + 17);
        g.setColor(stocked ? accent : new Color(225, 80, 70));
        g.fillRect(sx + sw - 14, sy + 9, 6, 6);                                   // status lamp

        // kitchen unit behind the server
        int bx = c.x, by = c.y - 40, bw = c.width;
        pxBox(g, bx, by, bw, 30, new Color(44, 60, 74));
        g.setColor(new Color(30, 42, 54));
        g.fillRect(bx, by + 18, bw, 12);
        for (int x = bx + 40; x < bx + bw; x += 40) g.fillRect(x, by + 18, 1, 12);
        g.setColor(new Color(110, 134, 150));
        g.fillRect(bx, by + 16, bw, 2);
        Color[] pots = {new Color(150, 92, 58), new Color(98, 138, 82), new Color(170, 140, 70), new Color(120, 150, 170)};
        long tNow = System.currentTimeMillis();
        for (int i = 0; i < 6; i++) {
            int px = bx + 14 + i * 32;
            if (Math.abs(px + 9 - serverCx) < 28) continue;                        // the server stands here
            Color pc = pots[i % pots.length];
            g.setColor(PX_OUTLINE);                                                // lid + knob
            g.fillRect(px + 1, by + 2, 16, 5);
            g.fillRect(px + 7, by, 4, 3);
            g.setColor(new Color(150, 168, 180));
            g.fillRect(px + 2, by + 3, 14, 3);
            g.setColor(new Color(214, 228, 236));
            g.fillRect(px + 2, by + 3, 14, 1);
            g.setColor(new Color(96, 114, 128));
            g.fillRect(px + 8, by + 1, 2, 1);
            pxBox(g, px, by + 7, 18, 10, pc);                                      // pot body, 3 flat tones
            g.setColor(pc.brighter());
            g.fillRect(px, by + 7, 3, 10);
            g.setColor(pc.darker());
            g.fillRect(px + 14, by + 7, 4, 10);
            g.fillRect(px, by + 14, 18, 3);
            g.setColor(new Color(255, 255, 255, 80));
            g.fillRect(px + 4, by + 8, 5, 1);
            g.setColor(PX_OUTLINE);                                                // side handles
            g.fillRect(px - 3, by + 10, 3, 3);
            g.fillRect(px + 18, by + 10, 3, 3);
            if (stocked) {                                                         // 2 pixels of steam drifting off the lid
                int st = (int) ((tNow / 260 + i) % 3);
                g.setColor(new Color(230, 240, 245, 120));
                g.fillRect(px + 6 + (st == 1 ? 1 : 0), by + 1 - (st == 2 ? 1 : 0), 1, 1);
                g.fillRect(px + 11 - (st == 0 ? 1 : 0), by + (st == 1 ? 0 : 1), 1, 1);
            }
        }

        // the server (a nurse in canteen colours), partly hidden by the counter
        BufferedImage[] sf = ward == 0 ? serverFramesA : serverFramesB;
        if (sf == null) sf = doctorIdleDown;
        if (sf != null && sf.length > 0) {
            BufferedImage frame = sf[(int) ((System.nanoTime() / 450_000_000L) % sf.length)];
            int h = 56;
            int w = Math.max(1, (int) Math.round(h * frame.getWidth() / (double) frame.getHeight()));
            g.drawImage(frame, serverCx - w / 2, c.y + 16 - h, w, h, null);
        }

        // serving counter
        pxBox(g, c.x, c.y, c.width, c.height, new Color(38, 52, 66));
        g.setColor(new Color(166, 188, 202));
        g.fillRect(c.x, c.y, c.width, 8);
        g.setColor(new Color(214, 230, 240));
        g.fillRect(c.x, c.y, c.width, 2);
        g.setColor(new Color(96, 118, 134));
        g.fillRect(c.x, c.y + 8, c.width, 2);
        g.setColor(new Color(24, 34, 44));
        for (int x = c.x + 50; x < c.x + c.width; x += 50) g.fillRect(x, c.y + 10, 1, c.height - 10);
        for (int x = c.x + 2; x < c.x + c.width - 2; x += 2) {                     // dithered shade under the counter top
            g.setColor(new Color(24, 34, 44));
            g.fillRect(x, c.y + 10 + (x / 2 % 2), 1, 1);
        }
        for (int x = c.x; x < c.x + c.width; x += 50) {                            // panel handles + rivets
            g.setColor(new Color(120, 144, 160));
            g.fillRect(x + 20, c.y + 14, 8, 2);
            g.setColor(new Color(20, 28, 36));
            g.fillRect(x + 20, c.y + 16, 8, 1);
            g.setColor(new Color(96, 118, 134));
            g.fillRect(x + 3, c.y + 12, 1, 1);
            g.fillRect(x + 46, c.y + 12, 1, 1);
        }
        g.setColor(new Color(accent.getRed() / 2, accent.getGreen() / 2, accent.getBlue() / 2));
        g.fillRect(c.x + 2, c.y + c.height - 5, c.width - 4, 2);
        for (int x = c.x + 2; x < c.x + c.width - 2; x += 8) {                     // hazard-style dashes on the accent strip
            g.setColor(accent);
            g.fillRect(x, c.y + c.height - 5, 4, 1);
        }
        Color[] food = {new Color(186, 104, 62), new Color(112, 154, 90), new Color(200, 164, 74), new Color(150, 110, 90)};
        for (int i = 0; i < 5; i++) {                                              // trays of food, piled up in pixel steps
            int tx = c.x + 12 + i * 38;
            Color fc = food[i % food.length];
            g.setColor(PX_OUTLINE);
            g.fillRect(tx - 1, c.y - 5, 28, 7);
            g.setColor(new Color(120, 140, 154));
            g.fillRect(tx, c.y - 4, 26, 5);
            g.setColor(new Color(186, 204, 216));
            g.fillRect(tx, c.y - 4, 26, 1);
            g.setColor(PX_OUTLINE);
            g.fillRect(tx + 4, c.y - 11, 18, 7);
            g.fillRect(tx + 6, c.y - 12, 14, 2);
            g.setColor(fc.darker());
            g.fillRect(tx + 5, c.y - 10, 16, 6);
            g.setColor(fc);
            g.fillRect(tx + 5, c.y - 10, 12, 5);
            g.fillRect(tx + 7, c.y - 11, 10, 1);
            g.setColor(fc.brighter());
            g.fillRect(tx + 7, c.y - 10, 4, 1);
            g.fillRect(tx + 13, c.y - 8, 1, 1);
            g.fillRect(tx + 9, c.y - 7, 1, 1);
        }
        g.setColor(new Color(170, 210, 230, 34));                                  // sneeze guard
        g.fillRect(c.x + 4, c.y - 24, c.width - 8, 16);
        g.setColor(new Color(200, 230, 245, 110));
        g.fillRect(c.x + 4, c.y - 24, c.width - 8, 1);
        g.setColor(new Color(230, 245, 255, 90));                                  // stepped glints on the glass
        for (int n = 0; n < 4; n++) {
            int gx = c.x + 24 + n * 46;
            g.fillRect(gx, c.y - 22, 3, 1);
            g.fillRect(gx - 2, c.y - 21, 3, 1);
            g.fillRect(gx - 4, c.y - 20, 3, 1);
        }

        // chairs: pre-baked pixel sprite (slatted back, stitched cushion in the ward colour, legs)
        BufferedImage chairImg = PixelArt.chair(accent);
        for (float[] spot : CANTEEN_SPOTS) {
            int cx = (int) spot[0] + PLAYER_WIDTH / 2;
            g.drawImage(chairImg, cx - 14, CANTEEN_TABLE_Y - 37, null);
        }
    }

    /** Tables, trays and the seated residents' name tags: drawn after the people so the tables hide their legs. */
    void renderCanteenFront(Graphics2D g) {
        int ward = currentWard();
        for (int tx : CANTEEN_TABLE_X) {
            int ty = CANTEEN_TABLE_Y;
            pxBox(g, tx, ty, 56, 20, new Color(88, 108, 124));
            g.setColor(new Color(150, 174, 190));                                  // lit top surface
            g.fillRect(tx, ty, 56, 4);
            g.setColor(new Color(190, 210, 222));
            g.fillRect(tx, ty, 56, 1);
            g.setColor(new Color(124, 146, 162));                                  // laminate speckle
            for (int k = 0; k < 7; k++) g.fillRect(tx + 4 + k * 8 + (k % 2) * 3, ty + 1 + (k % 3), 2, 1);
            g.setColor(new Color(60, 78, 92));
            g.fillRect(tx, ty + 16, 56, 4);
            g.setColor(new Color(72, 92, 106));
            g.fillRect(tx, ty + 12, 56, 1);
            g.setColor(new Color(46, 62, 76));
            for (int x = tx + 1; x < tx + 55; x += 2) g.fillRect(x, ty + 13, 1, 1);   // dithered edge shadow
            for (int lx : new int[]{tx + 4, tx + 48}) {                           // legs with a lit edge and a foot
                g.setColor(PX_OUTLINE);
                g.fillRect(lx, ty + 21, 4, 6);
                g.fillRect(lx - 1, ty + 26, 6, 2);
                g.setColor(new Color(66, 86, 100));
                g.fillRect(lx + 1, ty + 21, 2, 5);
            }
            g.setColor(PX_OUTLINE);                                                // napkin holder
            g.fillRect(tx + 26, ty - 3, 5, 5);
            g.setColor(new Color(210, 222, 230));
            g.fillRect(tx + 27, ty - 2, 3, 3);
            g.setColor(new Color(236, 170, 60));
            g.fillRect(tx + 27, ty - 2, 3, 1);
        }
        long now = System.currentTimeMillis();
        for (PatientData p : patients) {
            if (p.canteenState != 2 || !p.isInside || p.floor != currentFloor || p.ward != ward) continue;
            int cx = (int) p.canteenX + PLAYER_WIDTH / 2;
            g.setColor(new Color(214, 224, 230));                                  // tray in front of them
            g.fillRect(cx - 6, CANTEEN_TABLE_Y + 5, 12, 4);
            g.setColor(new Color(186, 104, 62));
            g.fillRect(cx - 3, CANTEEN_TABLE_Y + 6, 6, 2);
            g.setColor(new Color(230, 240, 245, 130));
            int steam = (int) ((now / 200) % 4);
            g.fillRect(cx - 2, CANTEEN_TABLE_Y + 2 - steam, 1, 2);
            g.fillRect(cx + 2, CANTEEN_TABLE_Y + 1 - steam, 1, 2);
            drawPatientTag(g, (int) p.posX, (int) p.currentY + 6, nameOf(p), p.need, p);
        }
    }

    // ---------- PATIENT STORIES, HINTS + FAREWELLS ----------
    String storyLine(PatientData p) {
        ensurePatientTraits(p);
        int dayNo = Math.max(1, Math.min(QUARANTINE_DAYS, day - p.arrivalDay + 1));
        String name = nameOf(p);
        int stage = p.storyStage++ % 3;
        if (stage == 0) return "\"" + name + " used to be " + JOBS[Math.floorMod(p.id * 5 + 2, JOBS.length)] + ". " + traitStory(p) + "\"";
        if (stage == 1) {
            String fn = friendNameOf(p);
            String fl = fn != null ? "Spending time with " + fn + " is what keeps " + himOf(p) + " going. "
                    : p.friendId > 0 ? "Hasn't been the same since losing a friend here. " : "Keeps to " + himOf(p) + "self mostly. ";
            return fl + cap(heOf(p)) + " can't wait to see " + hisOf(p) + " " + p.waitingFor + ".";
        }
        String status;
        if (dayNo <= 1) status = name + " only arrived today and is still finding " + hisOf(p) + " feet.";
        else if (dayNo >= QUARANTINE_DAYS) status = name + " has been here " + dayNo + " days - " + heOf(p) + " goes home at dawn!";
        else if (QUARANTINE_DAYS - dayNo == 1) status = name + " has been here " + dayNo + " days - " + heOf(p) + "'s almost home.";
        else status = name + " has been here " + dayNo + " days and is settling in.";
        return status + " " + cap(heOf(p)) + " can't wait to see " + hisOf(p) + " " + p.waitingFor + ".";
    }

    /** Something the resident noticed around the shelter - built from what is really going on. */
    String hintLine(PatientData p) {
        long now = System.currentTimeMillis();
        List<String> hints = new ArrayList<>();
        for (PatientData q : patients) {
            if (q == p || q.leaving || q.arriving) continue;
            if (q.restless && q.need.equals("HEALTHY") && q.nextEscapeMillis - now < 60_000L) {
                hints.add("I keep seeing " + nameOf(q) + " near the gate. I think " + heOf(q) + "'s planning to slip out.");
            }
            if (isCritical(q)) hints.add(nameOf(q) + " looked really pale earlier. Please get a doctor to " + himOf(q) + " fast.");
            else if (q.resting) hints.add(nameOf(q) + " went to bed looking exhausted. " + cap(heOf(q)) + " could use a visit.");
        }
        if (food < 25 || water < 25) hints.add("I overheard the kitchen is nearly out of " + (food < water ? "food" : "water") + ". Check the storage room.");
        if (medicine < 20) hints.add("The medicine shelf looked pretty bare when I walked past.");
        if (!puddles.isEmpty()) hints.add("Somebody is going to slip on those puddles out in the yard.");
        if (leafPiles.size() >= 4) hints.add("The yard is full of leaves. It makes the place feel neglected.");
        if (stackedTrashCount >= 3) hints.add("The trash pile by the wall is getting big. It's starting to smell.");
        if (!guards.isEmpty() && patients.size() > guards.size() * 5) {
            hints.add(nameOf(guards.get(p.rand.nextInt(guards.size()))) + ", the guard at the gate, looks exhausted. Maybe hire another one?");
        }
        if (!doctors.isEmpty() && patients.size() > doctors.size() * 4) {
            hints.add("Dr. " + nameOf(doctors.get(p.rand.nextInt(doctors.size()))) + " hasn't sat down all day. Another doctor would help.");
        }
        if (hints.isEmpty()) return "\"Honestly? Things feel calm today. Thank you for asking.\"";
        return "\"" + hints.get(p.rand.nextInt(hints.size())) + "\"";
    }

    String farewellLine(PatientData p) {
        ensurePatientTraits(p);
        String likes = likesOf(p);
        if (p.chatCount >= 2) return pick("Thanks for all our chats, Overseer!", "I'll miss our talks about " + likes + "!");
        return pick("Thank you for everything, Overseer!", "I'm going to see my " + p.waitingFor + "!", "Back home to " + likes + ". Bye!");
    }

    // ---------- PATIENTS ----------
    void updatePatientMovement(PatientData p) {
        if (p == talkTarget) return;      // stands and chats with the overseer
        float startX = p.posX, startY = p.currentY;
        boolean startInside = p.isInside;
        int startFloor = p.floor;
        updatePatientMovementLogic(p);
        if (!p.isInside && !puddles.isEmpty() && (p.posX != startX || p.currentY != startY)) checkPuddleSlip(p, System.currentTimeMillis());

        // Facing / animation state (ignore door and stairs hops, which move the patient instantly)
        if (p.isInside != startInside || p.floor != startFloor) return;
        float movedX = p.posX - startX, movedY = p.currentY - startY;
        if ((movedX != 0f || movedY != 0f) && Math.abs(movedX) < 12f && Math.abs(movedY) < 12f) {
            float ax = Math.abs(movedX), ay = Math.abs(movedY);
            if (ax > ay * 1.25f) p.facing = movedX < 0 ? FACE_LEFT : FACE_RIGHT;
            else if (ay > ax * 1.25f) p.facing = movedY < 0 ? FACE_UP : FACE_DOWN;
            long now = System.nanoTime();
            if (now - p.lastMoveNanos > PATIENT_WALK_HOLD_NANOS) p.walkStartNanos = now;
            p.lastMoveNanos = now;
        }
    }

    boolean isPatientBeingChased(PatientData p) {
        for (GuardData g : guards) {
            if (g.escortTarget == p && (g.taskState == 6 || g.taskState == 7)) return true;
        }
        return false;
    }

    /** Sends the nearest free guard after a resident who is heading for the gate. */
    boolean dispatchGuardToRunaway(PatientData p) {
        GuardData best = null;
        double bestDist = Double.MAX_VALUE;
        for (GuardData g : guards) {
            if ((g.taskState != 0 && g.taskState != 8 && g.taskState != 9 && g.taskState != 10) || g.inStorage || g.escortTarget != null) continue;
            double d = Math.hypot(g.posX - p.posX, g.currentY - p.currentY) + (g.isInside != p.isInside ? 250 : 0);
            if (d < bestDist) {
                bestDist = d;
                best = g;
            }
        }
        if (best == null) return false;
        best.escortTarget = p;
        best.cleanTarget = null;
        best.cleanStartMillis = 0L;
        best.taskState = 6;
        best.roamPicked = false;
        resetNav(best.nav);
        currentEvent = nameOf(best) + " is going after " + nameOf(p) + "!";
        return true;
    }

    boolean basketballBusy() {
        for (PatientData q : patients) if (q.playKind == 4 && q.playState != 0) return true;
        return false;
    }

    boolean isCritical(PatientData p) {
        return !p.leaving && !p.arriving && !p.exiting && p.hp < CRITICAL_HP && !p.need.equals("HEALTHY");
    }

    boolean freeToSocialise(PatientData p) {
        return p != talkTarget && !p.leaving && !p.arriving && !p.exiting && !p.escaping && !p.escorted
                && !p.orderedToRoom && !p.resting && p.need.equals("HEALTHY") && p.canteenState == 0 && !isPatientBeingTended(p);
    }

    /** Looks for a free partner and sends both off to play something together. */
    boolean tryStartPlay(PatientData p, long nowMs) {
        if (p.playState != 0 || nowMs < p.nextPlayMillis || !freeToSocialise(p)) return false;
        PatientData partner = null;
        double best = Double.MAX_VALUE;
        for (PatientData q : patients) {
            if (q == p || q.ward != p.ward || q.playState != 0 || nowMs < q.nextPlayMillis || !freeToSocialise(q)) continue;
            double d = Math.hypot(q.posX - p.posX, q.currentY - p.currentY)
                    + (q.isInside != p.isInside ? 400 : 0) + (q.floor != p.floor ? 200 : 0) - (q.id == p.friendId ? 350 : 0);
            if (d < best) {
                best = d;
                partner = q;
            }
        }
        if (partner == null) return false;
        boolean outdoors = weather != WEATHER_RAIN && p.rand.nextBoolean();
        boolean inside = !outdoors;
        int floor = inside ? (p.isInside ? p.floor : 1) : 1;
        boolean court = outdoors && !basketballBusy() && p.rand.nextInt(100) < 60;      // outdoor games are often basketball
        int kind = court ? 4 : p.rand.nextInt(GAME_NAMES.length - 1);
        float[] spot = court ? new float[]{790f + p.rand.nextInt(50), 150f + p.rand.nextInt(12)}
                : outdoors ? randomSpot(p.rand, false, 200, 700, 350, 100)
                : randomSpot(p.rand, true, INDOOR_ROAM_X, INDOOR_ROAM_W - 60, INDOOR_ROAM_Y, INDOOR_ROAM_H);
        if (collidesIn(inside, spot[0], spot[1])) return false;
        float gap = court ? 80f : 38f;
        float partnerX = spot[0] + gap;
        boolean partnerRight = true;
        if (collidesIn(inside, partnerX, spot[1])) {
            partnerX = spot[0] - gap;
            partnerRight = false;
            if (collidesIn(inside, partnerX, spot[1])) return false;
        }
        p.playPartner = partner;
        partner.playPartner = p;
        p.playHost = true;
        partner.playHost = false;
        p.playKind = kind;
        partner.playKind = kind;
        p.playInside = inside;
        partner.playInside = inside;
        p.playFloor = floor;
        partner.playFloor = floor;
        p.playX = spot[0];
        p.playY = spot[1];
        partner.playX = partnerX;
        partner.playY = spot[1];
        p.playFacing = partnerRight ? FACE_RIGHT : FACE_LEFT;
        partner.playFacing = partnerRight ? FACE_LEFT : FACE_RIGHT;
        p.playState = 1;
        partner.playState = 1;
        p.playReady = false;
        partner.playReady = false;
        p.playStartMillis = nowMs;
        partner.playStartMillis = nowMs;
        return true;
    }

    void resetPlay(PatientData x, long now) {
        x.playState = 0;
        x.playPartner = null;
        x.playReady = false;
        x.playHost = false;
        x.roamTimer = now;
    }

    void endPlay(PatientData p, boolean completed) {
        PatientData q = p.playPartner;
        int kind = p.playKind;
        long now = System.currentTimeMillis();
        String result = null;
        if (completed && q != null) {                                  // work out who won before the pair is reset
            PatientData host = p.playHost ? p : q, guest = host == p ? q : p;
            long t = now - host.playStartMillis;
            int pick = Math.floorMod(host.id * 31 + (int) (t / 1000L), 2);
            PatientData win = pick == 0 ? host : guest, lose = win == host ? guest : host;
            switch (kind) {
                case 0: result = nameOf(win) + " checkmated " + nameOf(lose) + " at chess!"; break;
                case 1: result = nameOf(win) + " took the card game off " + nameOf(lose) + "!"; break;
                case 2: result = nameOf(host) + " and " + nameOf(guest) + " kept the ball up for " + (6 + Math.floorMod(host.id + (int) (t / 1500L), 9)) + " throws!"; break;
                case 3: result = nameOf(p) + " and " + nameOf(q) + " had a nice chat."; break;
                default: {
                    int[] sc = basketScores(host, now);
                    int hi = Math.max(sc[0], sc[1]), lo = Math.min(sc[0], sc[1]);
                    if (hi == lo) result = nameOf(host) + " and " + nameOf(guest) + " drew " + hi + "-" + lo + " at basketball!";
                    else result = nameOf(sc[0] > sc[1] ? host : guest) + " beat " + nameOf(sc[0] > sc[1] ? guest : host) + " " + hi + "-" + lo + " at basketball!";
                }
            }
        }
        resetPlay(p, now);
        if (q != null && q.playPartner == p) resetPlay(q, now);
        p.nextPlayMillis = now + (completed ? 45_000L + p.rand.nextInt(40_000) : 15_000L);
        if (q != null) q.nextPlayMillis = p.nextPlayMillis;
        if (completed && q != null) {
            p.hp = Math.min(100f, p.hp + 4f);
            q.hp = Math.min(100f, q.hp + 4f);
            score += 4;
            addPop(p, "GG!", new Color(255, 232, 170));
            addPop(q, "GG!", new Color(255, 232, 170));
            addNotice(result + "  +4 HP each", new Color(132, 214, 165));
        }
    }

    /** Returns true while the patient is busy with a game (so the normal wandering is skipped). */
    boolean updatePlay(PatientData p, long nowMs) {
        PatientData q = p.playPartner;
        boolean broken = q == null || !patients.contains(q) || q.playPartner != p || !freeToSocialise(p)
                || !freeToSocialise(q) || (!p.playInside && weather == WEATHER_RAIN)
                || (p.playState == 1 && nowMs - p.playStartMillis > 50_000L);
        if (broken) {
            endPlay(p, false);
            return false;
        }
        if (p.playState == 1) {
            p.playReady = travelTo(p, p.playInside, p.playFloor, p.playX, p.playY, 0.9f);
            if (p.playReady && q.playReady) {
                p.playState = 2;
                q.playState = 2;
                PatientData host = p.playHost ? p : q;
                host.playUntilMillis = nowMs + 20_000L + p.rand.nextInt(15_000);
            }
            return true;
        }
        p.facing = p.playFacing;
        PatientData host = p.playHost ? p : q;
        if (p.playHost && nowMs >= host.playUntilMillis) {
            endPlay(p, true);
            return false;
        }
        return true;
    }

    void drawSpeechBubble(Graphics2D g, String text, int cx, int top) {
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        int w = g.getFontMetrics().stringWidth(text) + 14, h = 18;
        int x = Math.max(6, Math.min(WORLD_WIDTH - w - 6, cx - w / 2));
        g.setColor(new Color(250, 248, 240, 235));
        g.fillRoundRect(x, top, w, h, 10, 10);
        g.fillPolygon(new int[]{cx - 4, cx + 4, cx}, new int[]{top + h - 1, top + h - 1, top + h + 5}, 3);
        g.setColor(new Color(60, 70, 80));
        g.drawString(text, x + 7, top + 13);
    }

    void drawTinyTable(Graphics2D g, int cx, int by) {
        g.setColor(new Color(110, 78, 48));
        g.fillRect(cx - 12, by + 8, 24, 3);
        g.fillRect(cx - 10, by + 11, 3, 8);
        g.fillRect(cx + 7, by + 11, 3, 8);
    }

    // ---- little drawing helpers for the games ----
    void drawHeartIcon(Graphics2D g, int x, int y, int r, Color c) {
        g.setColor(c);
        g.fillOval(x - r, y - r, r + 1, r + 1);
        g.fillOval(x, y - r, r + 1, r + 1);
        g.fillPolygon(new int[]{x - r, x + r + 1, x}, new int[]{y - r / 2 + 1, y - r / 2 + 1, y + r + 1}, 3);
    }

    void drawNoteIcon(Graphics2D g, int x, int y, Color c) {
        g.setColor(c);
        g.fillOval(x - 2, y, 4, 3);
        g.drawLine(x + 1, y + 1, x + 1, y - 7);
        g.drawLine(x + 1, y - 7, x + 4, y - 5);
    }

    void drawSparkle(Graphics2D g, int x, int y, int r, Color c) {
        g.setColor(c);
        g.drawLine(x - r, y, x + r, y);
        g.drawLine(x, y - r, x, y + r);
        g.drawLine(x - r / 2, y - r / 2, x + r / 2, y + r / 2);
        g.drawLine(x - r / 2, y + r / 2, x + r / 2, y - r / 2);
    }

    void drawSpadeIcon(Graphics2D g, int x, int y, Color c) {
        g.setColor(c);
        g.fillOval(x - 3, y - 1, 3, 3);
        g.fillOval(x, y - 1, 3, 3);
        g.fillPolygon(new int[]{x - 3, x + 3, x}, new int[]{y, y, y - 4}, 3);
        g.fillRect(x - 1, y + 1, 2, 3);
    }

    void drawCardRect(Graphics2D g, double x, double y, double angle, boolean faceUp, int suit, boolean winner) {
        Graphics2D c = (Graphics2D) g.create();
        c.translate(x, y);
        c.rotate(angle);
        c.setColor(new Color(20, 20, 26));
        c.fillRect(-3, -5, 7, 10);
        if (faceUp) {
            c.setColor(new Color(252, 250, 244));
            c.fillRect(-2, -4, 5, 8);
            if (suit == 0) drawHeartIcon(c, 0, 1, 1, new Color(206, 48, 54));
            else drawSpadeIcon(c, 0, 1, new Color(34, 34, 44));
            if (winner) c.setColor(new Color(255, 214, 90));
        } else {
            c.setColor(new Color(58, 96, 156));
            c.fillRect(-2, -4, 5, 8);
            c.setColor(new Color(214, 226, 244));
            c.drawRect(-1, -3, 3, 6);
        }
        c.dispose();
    }

    /** Is shot number n of this basketball game good? (deterministic, so the scoreboard and the ball agree) */
    boolean basketMade(PatientData host, int n) {
        return Math.floorMod(n * 5 + host.id * 3, 7) < 4;
    }

    /** {host points, guest points} after the shots played so far (the host shoots on even turns, the guest on odd). */
    int[] basketScores(PatientData host, long now) {
        long t = now - host.playStartMillis;
        int n = (int) Math.max(0, t / 3600L);
        double ph = (t % 3600L) / 3600.0;
        int a = 0, b = 0;
        for (int k = 0; k < n; k++) if (basketMade(host, k)) { if (k % 2 == 0) a++; else b++; }
        if (ph > 0.82 && basketMade(host, n)) { if (n % 2 == 0) a++; else b++; }
        return new int[]{a, b};
    }

    void drawGameProp(Graphics2D g, PatientData p, PatientData q, double mx, double fy, long now) {
        int cx = (int) Math.round(mx), by = (int) Math.round(fy) - 22;
        long t = Math.max(0L, now - p.playStartMillis);
        double ax = p.posX + PLAYER_WIDTH / 2.0, bx2 = q.posX + PLAYER_WIDTH / 2.0;
        switch (p.playKind) {
            case 0: {       // chess: a real little board, pieces that slide, and a clock showing whose turn it is
                drawTinyTable(g, cx, by);
                int bx = cx - 12, bY = by;
                g.setColor(new Color(20, 16, 14));
                g.fillRect(bx - 1, bY - 1, 26, 10);
                for (int r = 0; r < 4; r++) {
                    for (int c = 0; c < 8; c++) {
                        g.setColor((r + c) % 2 == 0 ? new Color(236, 224, 196) : new Color(112, 78, 52));
                        g.fillRect(bx + c * 3, bY + r * 2, 3, 2);
                    }
                }
                int[] baseCols = {0, 2, 3, 5, 7};
                long move = t / 2400L;
                double slide = Math.min(1.0, (t % 2400L) / 400.0);
                for (int side = 0; side < 2; side++) {
                    for (int i = 0; i < 5; i++) {
                        long mv = move / 2 + (side == 0 ? 0 : 0);              // each side moves on its own turn
                        long myMoves = (mv - i + 4) / 5;
                        if (mv < i) myMoves = 0;
                        boolean mover = (move % 2 == side) && (mv % 5 == i);
                        int stage = (int) Math.min(2, myMoves);
                        int row = side == 0 ? 3 - stage : stage;
                        int rowPrev = side == 0 ? 3 - Math.max(0, stage - 1) : Math.max(0, stage - 1);
                        double rr = mover ? rowPrev + (row - rowPrev) * slide : row;
                        int col = (baseCols[i] + (int) (myMoves / 3)) % 8;
                        g.setColor(side == 0 ? new Color(250, 248, 238) : new Color(28, 24, 32));
                        g.fillRect(bx + col * 3, bY + (int) Math.round(rr * 2), 2, 2);
                        if (mover && slide >= 1.0) {
                            g.setColor(new Color(255, 214, 90, 150));
                            g.drawRect(bx + col * 3 - 1, bY + row * 2 - 1, 3, 2);
                        }
                    }
                }
                boolean leftTurn = move % 2 == 0;
                g.setColor(new Color(24, 26, 34));
                g.fillRect(cx + 14, by + 3, 9, 6);
                g.setColor(leftTurn ? new Color(110, 230, 130) : new Color(70, 80, 70));
                g.fillRect(cx + 15, by + 4, 3, 3);
                g.setColor(!leftTurn ? new Color(110, 230, 130) : new Color(70, 80, 70));
                g.fillRect(cx + 19, by + 4, 3, 3);
                break;
            }
            case 1: {       // cards: deal, hold a fan, play one each, flip and see who won
                drawTinyTable(g, cx, by);
                long ph = t % 6000L;
                int suitL = Math.floorMod(p.id, 2), suitR = Math.floorMod(p.id / 2 + (int) (t / 6000L), 2);
                boolean leftWins = Math.floorMod(p.id + (int) (t / 6000L), 2) == 0;
                double leftX = Math.min(ax, bx2) + 4, rightX = Math.max(ax, bx2) - 4, handY = fy - 27;
                if (ph < 1800) {                                    // deal: four cards fly out, alternating
                    g.setColor(new Color(20, 20, 26));
                    for (int i = 0; i < 3; i++) g.fillRect(cx - 3 + i, by + 1 - i, 7, 9);
                    int k = (int) (ph / 450L);
                    double f = (ph % 450L) / 450.0;
                    double tx = k % 2 == 0 ? leftX : rightX;
                    drawCardRect(g, cx + (tx - cx) * f, by + 4 + (handY - by - 4) * f - Math.sin(f * Math.PI) * 6, f * 5 * (k % 2 == 0 ? -1 : 1), false, 0, false);
                } else if (ph < 4000) {                             // hold a fan of three, deck waits on the table
                    g.setColor(new Color(20, 20, 26));
                    for (int i = 0; i < 3; i++) g.fillRect(cx - 3 + i, by + 1 - i, 7, 9);
                    for (int side = 0; side < 2; side++) {
                        double fx = side == 0 ? leftX : rightX;
                        double dir = side == 0 ? 1 : -1;
                        for (int i = -1; i <= 1; i++) {
                            drawCardRect(g, fx + dir * 2 + i * 3, handY - Math.abs(i), i * 0.35, false, 0, false);
                        }
                        g.setColor(new Color(236, 196, 160));
                        g.fillRect((int) (fx + dir * 2) - 1, (int) handY + 4, 3, 3);     // thumb on the fan
                    }
                } else {                                            // play one card each, then flip them
                    double f = Math.min(1.0, (ph - 4000) / 600.0);
                    boolean flipped = ph >= 5000;
                    double lx = leftX + (cx - 5 - leftX) * f, rx = rightX + (cx + 5 - rightX) * f;
                    double yy = handY + (by + 3 - handY) * f - Math.sin(f * Math.PI) * 5;
                    drawCardRect(g, lx, yy, 0, flipped, suitL, leftWins);
                    drawCardRect(g, rx, yy, 0, flipped, suitR, !leftWins);
                    if (flipped) {
                        double sx = leftWins ? cx - 5 : cx + 5;
                        double pulse = 0.5 + 0.5 * Math.sin(now / 90.0);
                        drawSparkle(g, (int) sx + 4, by - 6, 2 + (int) (pulse * 2), new Color(255, 226, 120));
                    }
                }
                break;
            }
            case 2: {       // ball toss: arcs, the odd bounce pass, a spin mark, a short trail and a catch sparkle
                long n = t / 1500L;
                double f = (t % 1500L) / 1500.0;
                boolean forward = n % 2 == 0;
                double fromX = forward ? ax : bx2, toX = forward ? bx2 : ax;
                boolean bounce = n % 3 == 2;
                Color[] colors = {new Color(236, 120, 60), new Color(240, 200, 60), new Color(80, 150, 230)};
                Color ball = colors[Math.floorMod(p.id, colors.length)];
                for (int trail = 3; trail >= 0; trail--) {
                    double ff = Math.max(0, f - trail * 0.045);
                    double bx = fromX + (toX - fromX) * ff;
                    double by3 = bounce ? (fy - 4) - (22) * Math.abs(Math.cos(Math.PI * ff)) : fy - 26 - Math.sin(ff * Math.PI) * 14;
                    if (trail > 0) { g.setColor(new Color(ball.getRed(), ball.getGreen(), ball.getBlue(), 60 - trail * 14)); g.fillOval((int) bx - 2, (int) by3 - 2, 5, 5); continue; }
                    double lift = bounce ? 0 : Math.sin(ff * Math.PI) * 14;
                    g.setColor(new Color(0, 0, 0, 50));
                    int sw = (int) (7 - lift / 4);
                    g.fillOval((int) bx - sw / 2, (int) fy - 3, sw, 3);
                    boolean squash = bounce && Math.abs(Math.cos(Math.PI * ff)) < 0.08;
                    g.setColor(ball);
                    if (squash) g.fillOval((int) bx - 4, (int) by3 - 2, 9, 5); else g.fillOval((int) bx - 3, (int) by3 - 3, 7, 7);
                    g.setColor(new Color(255, 255, 255, 170));
                    double ang = t / 70.0;
                    g.drawLine((int) (bx - Math.cos(ang) * 3), (int) (by3 - Math.sin(ang) * 3), (int) (bx + Math.cos(ang) * 3), (int) (by3 + Math.sin(ang) * 3));
                }
                if (f > 0.9 || f < 0.08) drawSparkle(g, (int) (f > 0.5 ? toX : fromX), (int) fy - 30, 3, new Color(255, 240, 180, 200));
                break;
            }
            case 3: {       // chat: a stool with two steaming cups, and little symbols floating up from whoever is talking
                drawTinyTable(g, cx, by);
                g.setColor(new Color(236, 232, 222));
                g.fillRect(cx - 7, by + 3, 4, 5);
                g.fillRect(cx + 3, by + 3, 4, 5);
                g.setColor(new Color(120, 74, 44));
                g.fillRect(cx - 6, by + 4, 2, 1);
                g.fillRect(cx + 4, by + 4, 2, 1);
                for (int c = 0; c < 2; c++) {                       // steam
                    int sx = cx - 5 + c * 10;
                    for (int i = 0; i < 3; i++) {
                        double ph = ((now + c * 400 + i * 330) % 1500L) / 1500.0;
                        g.setColor(new Color(235, 240, 245, (int) (110 * (1 - ph))));
                        g.fillRect(sx + (int) Math.round(Math.sin(ph * 6 + i) * 2), by + 1 - (int) (ph * 10), 1, 2);
                    }
                }
                for (int k = 0; k < 2; k++) {                       // floating symbols from each speaker in turn
                    long slot = (t + k * 1500L) / 3000L;
                    double ph = ((t + k * 1500L) % 3000L) / 3000.0;
                    if (ph > 0.75) continue;
                    double hx = (k == 0 ? ax : bx2) + Math.sin(ph * 7) * 3;
                    double hy = fy - 50 - ph * 26;
                    int icon = Math.floorMod((int) slot + p.id + k, 5);
                    Color c = new Color(255, 255, 255, (int) (230 * (1 - ph / 0.75)));
                    switch (icon) {
                        case 0: drawHeartIcon(g, (int) hx, (int) hy, 3, new Color(236, 98, 118, c.getAlpha())); break;
                        case 1: drawNoteIcon(g, (int) hx, (int) hy, new Color(160, 210, 255, c.getAlpha())); break;
                        case 2: drawSparkle(g, (int) hx, (int) hy, 3, new Color(255, 230, 130, c.getAlpha())); break;
                        case 3: g.setFont(new Font("SansSerif", Font.BOLD, 11)); g.setColor(new Color(255, 214, 120, c.getAlpha())); g.drawString("?", (int) hx - 2, (int) hy); break;
                        default: g.setFont(new Font("SansSerif", Font.BOLD, 10)); g.setColor(new Color(255, 240, 200, c.getAlpha())); g.drawString("ha", (int) hx - 5, (int) hy); break;
                    }
                }
                break;
            }
            case 4: {       // basketball: two passes, then one of them shoots (made = swish and a net flick, missed = clang off the rim); scoreboard on the court
                int n = (int) (t / 3600L);
                double ph = (t % 3600L) / 3600.0;
                boolean hostShoots = n % 2 == 0;
                PatientData shooter = hostShoots ? p : q, passer = hostShoots ? q : p;
                double sx = shooter.posX + PLAYER_WIDTH / 2.0, sy = fy - 30, px2 = passer.posX + PLAYER_WIDTH / 2.0;
                boolean made = basketMade(p, n);
                double hx = sx < (COURT_HOOP_LEFT_X + COURT_HOOP_RIGHT_X) / 2 ? COURT_HOOP_LEFT_X : COURT_HOOP_RIGHT_X;
                double x, y, f;
                boolean dribble = false;
                if (ph < 0.14) { f = ph / 0.14; x = sx; y = sy + 8 - Math.abs(Math.sin(f * Math.PI * 2)) * 14; dribble = true; }
                else if (ph < 0.38) { f = (ph - 0.14) / 0.24; x = sx + (px2 - sx) * f; y = sy + (sy - sy) * f - Math.sin(f * Math.PI) * 10; }
                else if (ph < 0.58) { f = (ph - 0.38) / 0.20; x = px2 + (sx - px2) * f; y = sy - Math.sin(f * Math.PI) * 10; }
                else if (ph < 0.82) { f = (ph - 0.58) / 0.24; x = sx + (hx - sx) * f; y = sy + (COURT_HOOP_Y - sy) * f - Math.sin(f * Math.PI) * 34; }
                else {
                    f = (ph - 0.82) / 0.18;
                    if (made) { x = hx + (sx - hx) * f; y = COURT_HOOP_Y + Math.min(f * 3, 1) * 8 + (sy - COURT_HOOP_Y - 8) * f - Math.abs(Math.sin(f * Math.PI * 3)) * 8 * f; }
                    else { double kick = (hx < 900 ? 1 : -1) * 12; x = hx + kick * Math.sin(Math.min(1, f * 2) * Math.PI / 2) + (sx - hx - kick) * f; y = COURT_HOOP_Y + (sy - COURT_HOOP_Y) * f - Math.abs(Math.sin(f * Math.PI * 3)) * 10; }
                }
                g.setColor(new Color(0, 0, 0, 50));
                g.fillOval((int) x - 4, (int) fy - 3, 8, 3);
                g.setColor(new Color(224, 112, 40));
                g.fillOval((int) x - 4, (int) y - 4, 9, 9);
                g.setColor(new Color(80, 40, 16));
                g.drawOval((int) x - 4, (int) y - 4, 9, 9);
                g.drawLine((int) x - 4, (int) y, (int) x + 4, (int) y);
                g.drawLine((int) x, (int) y - 4, (int) x, (int) y + 4);
                if (ph >= 0.76 && ph < 0.95) {
                    if (made) {                                      // net flick
                        double sway = Math.sin((ph - 0.76) * 70) * 2;
                        g.setColor(new Color(250, 250, 250, 190));
                        for (int i = -2; i <= 2; i++) g.drawLine((int) hx + i * 2, (int) COURT_HOOP_Y + 3, (int) hx + i + (int) sway, (int) COURT_HOOP_Y + 11);
                    }
                    if (ph >= 0.80) {
                        g.setFont(new Font("SansSerif", Font.BOLD, 11));
                        g.setColor(made ? new Color(255, 232, 170) : new Color(190, 196, 206));
                        g.drawString(made ? "SWISH!" : "CLANG!", (int) hx - 20, (int) COURT_HOOP_Y - 18 - (int) ((ph - 0.80) * 60));
                    }
                }
                int[] sc = basketScores(p, now);                    // scoreboard hanging over the court
                int sbx = 790, sby = 128;
                g.setColor(new Color(10, 14, 20, 225));
                g.fillRoundRect(sbx, sby, 74, 14, 5, 5);
                g.setColor(new Color(244, 153, 75));
                g.drawRoundRect(sbx, sby, 74, 14, 5, 5);
                g.setFont(new Font("SansSerif", Font.BOLD, 9));
                g.setColor(new Color(236, 241, 238));
                String l = nameOf(p).substring(0, 1) + " " + sc[0], r = sc[1] + " " + nameOf(q).substring(0, 1);
                g.drawString(l, sbx + 6, sby + 10);
                g.drawString(r, sbx + 68 - g.getFontMetrics().stringWidth(r), sby + 10);
                g.setColor(new Color(255, 214, 90));
                g.drawString("-", sbx + 35, sby + 10);
                break;
            }
            default:
                break;
        }
    }

    /** Props + speech bubbles for the pairs that are playing (drawn after the patients). */
    void renderPatientGames(Graphics2D g, boolean indoors) {
        long now = System.currentTimeMillis();
        for (PatientData p : patients) {
            if (!p.playHost || p.playState != 2 || p.playPartner == null) continue;
            PatientData q = p.playPartner;
            if (p.isInside != indoors || q.isInside != indoors) continue;
            if (indoors && (p.floor != currentFloor || q.floor != currentFloor || p.ward != currentWard())) continue;
            double mx = (p.posX + q.posX) / 2.0 + PLAYER_WIDTH / 2.0;
            double fy = Math.max(p.currentY, q.currentY) + PLAYER_HEIGHT;
            drawGameProp(g, p, q, mx, fy, now);
            String[] lines = GAME_LINES[p.playKind];
            long slot = now / 3200L;
            PatientData speaker = slot % 2 == 0 ? p : q;
            String line = lines[(int) ((slot / 2 + p.id) % lines.length)];
            int top = Math.max(indoors ? 104 : (p.playKind == 4 ? 134 : 205), (int) speaker.currentY - 66);
            drawSpeechBubble(g, line, (int) speaker.posX + PLAYER_WIDTH / 2, top);
        }
    }

    void drawLyingFrame(Graphics2D g, BufferedImage frame, int x, int y, PatientData p) {
        int height = 52;
        int width = Math.max(1, (int) Math.round(height * frame.getWidth() / (double) frame.getHeight()));
        Graphics2D t = (Graphics2D) g.create();
        t.translate(x + PLAYER_WIDTH / 2.0, y + 6);
        t.rotate(p.roomIndex >= 7 && p.roomIndex < 14 ? -Math.PI / 2 : Math.PI / 2);   // head on the pillow: right beds have it on the left
        t.drawImage(frame, -width / 2, -height / 2, width, height, null);
        t.setColor(new Color(132, 172, 216, 190));       // blanket over the legs
        t.fillRoundRect(-width / 2 - 1, 2, width + 2, height / 2 - 2, 8, 8);
        t.setColor(new Color(214, 232, 250, 160));
        t.drawLine(-width / 2 + 2, 7, width / 2 - 2, 7);
        t.dispose();
        int bob = (int) Math.round(Math.sin(System.currentTimeMillis() / 500.0) * 2);
        g.setColor(new Color(235, 240, 255, 210));
        g.setFont(new Font("SansSerif", Font.BOLD, 11));
        g.drawString("z", x + 26, y - 8 + bob);
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        g.drawString("Z", x + 33, y - 18 - bob);
    }

    boolean isRoomTaken(int ward, int floor, int room, PatientData except) {
        for (PatientData other : patients) {
            if (other != except && other.roomIndex == room && other.roomFloor == floor && other.ward == ward) return true;
        }
        return false;
    }

    /** Gives a patient their own bed in the emptier of the two wards: fills floor 1 first, then 2 and 3 (shares beds only if all are taken). */
    void assignRoom(PatientData p) {
        if (p.roomIndex >= 0) return;
        int[] count = new int[2];
        for (PatientData o : patients) if (o != p && o.roomIndex >= 0) count[o.ward]++;
        int first = count[1] < count[0] ? 1 : 0;
        for (int t = 0; t < 2; t++) {
            int ward = (first + t) % 2;
            for (int floor = 1; floor <= 3; floor++) {
                for (int room : WARD_ROOM_ORDER) {
                    if (!isRoomTaken(ward, floor, room, p)) {
                        p.ward = ward;
                        setPatientRoom(p, floor, room);
                        return;
                    }
                }
            }
        }
        int shared = (p.id - 1) % (3 * WARD_ROOM_ORDER.length);
        p.ward = p.id % 2;
        setPatientRoom(p, shared / WARD_ROOM_ORDER.length + 1, WARD_ROOM_ORDER[shared % WARD_ROOM_ORDER.length]);
    }

    void setPatientRoom(PatientData p, int floor, int room) {
        p.roomFloor = floor;
        p.roomIndex = room;
        float[] spot = roomStandSpot(room);
        p.roomX = spot[0];
        p.roomY = spot[1];
    }

    boolean isPatientBeingTended(PatientData patient) {
        for (DoctorData d : doctors) {
            if (d.state == 1 && d.targetPatient == patient && d.treatStartMillis != 0L) return true;
        }
        return false;
    }

    void sendPatientToDestination(PatientData p, boolean inside, int floor, float[] spot) {
        if (!inside && weather == WEATHER_RAIN) {
            inside = true;
            floor = 1;
            spot = randomSpot(p.rand, true, INDOOR_ROAM_X, INDOOR_ROAM_W, INDOOR_ROAM_Y, INDOOR_ROAM_H);
        }
        p.destInside = inside;
        p.destFloor = floor;
        p.targetX = spot[0];
        p.targetY = spot[1];
    }

    void updatePatientMovementLogic(PatientData p) {
        long nowMs = System.currentTimeMillis();
        assignRoom(p);
        p.lyingDown = false;

        // Just arrived: walks up from the pavement through the gate into the grounds
        if (p.arriving) {
            if (p.currentY > 574f && gateOpen < 0.85f) return;      // wait outside until the gate has slid open
            p.currentY -= GATE_WALK_SPEED;
            if (p.currentY <= GATE_MOUTH_Y) {
                p.currentY = GATE_MOUTH_Y;
                p.arriving = false;
                p.roamTimer = nowMs;
            }
            return;
        }
        // Quarantine finished: walks to the gate, waits for a taxi, the gate slides open, they walk out and get in
        if (p.leaving) {
            if (p.exiting) {
                RoadTrafficCar taxi = p.pickupCar;
                float doorX = taxi != null ? taxi.x + taxi.width / 2f - PLAYER_WIDTH / 2f : GATE_MOUTH_X;
                p.posX += (doorX - p.posX) * 0.08f;
                p.currentY += GATE_WALK_SPEED;
                if (p.currentY >= GATE_OUTSIDE_Y - 4f && !departedPatients.contains(p)) {
                    if (taxi != null) taxi.pickupState = 2;              // door shut, the taxi drives off
                    departedPatients.add(p);
                    dischargedCount++;
                    addPop(p, "HOME!", new Color(245, 200, 112));
                    playSound("cheer");
                    screenFlash(new Color(255, 205, 110), 700L, false);
                    score += 50;
                    if (p.vip) {
                        currencyPoints += 400;
                        score += 200;
                        addNotice(nameOf(p) + " is home safe and rewards the shelter: +400 pts, +200 score!", new Color(245, 200, 112));
                    }
                    String msg = nameOf(p) + " completed " + QUARANTINE_DAYS + " days of quarantine and has left the facility!";
                    currentEvent = msg + " (+50)";
                    addNotice(msg + "  +50", new Color(132, 214, 165));
                    if (p.farewell != null && !p.farewell.isEmpty()) addNotice(nameOf(p) + ": \"" + p.farewell + "\"", new Color(160, 235, 180));
                }
            } else {
                boolean atMouth = travelTo(p, false, 1, GATE_MOUTH_X, GATE_MOUTH_Y, 1.2f)
                        || (!p.isInside && Math.abs(p.posX - GATE_MOUTH_X) < 24f && Math.abs(p.currentY - GATE_MOUTH_Y) < 24f);
                if (atMouth) {
                    if (p.pickupWaitSince == 0L) p.pickupWaitSince = nowMs;
                    RoadTrafficCar taxi = p.pickupCar;
                    if (roadCarSprites != null && (taxi == null || !roadTraffic.contains(taxi) || taxi.pickupState == 2)) {
                        p.pickupCar = taxi = spawnPickupCar();           // null while the road is busy: keep waiting
                    }
                    boolean taxiReady = taxi != null && taxi.pickupState == 1;
                    boolean gaveUpWaiting = roadCarSprites == null || nowMs - p.pickupWaitSince > 25_000L;   // never leave someone stuck
                    if ((taxiReady || gaveUpWaiting) && gateOpen >= 0.9f) p.exiting = true;
                }
            }
            return;
        }
        ensurePatientTraits(p);

        // Caught trying to leave: a guard walks them back to their own room
        if (p.escorted) {
            boolean inRoom = travelTo(p, true, p.roomFloor, p.roomX, p.roomY, 1.2f);
            if (inRoom) {
                p.escorted = false;
                if (p.carryingLoot) {
                    p.carryingLoot = false;
                    medicine += 25;
                    addNotice("The guard got the bag back: +25 medicine.", new Color(245, 200, 112));
                }
                p.roamTimer = nowMs + 20000;
                p.nextEscapeMillis = nowMs + 120_000L + p.rand.nextInt(60_000);
                addNotice(nameOf(p) + " is back in their room.", new Color(132, 214, 165));
            }
            return;
        }
        // Trying to slip out through the gate
        if (p.escaping) {
            if (isPatientBeingTended(p) || !p.need.equals("HEALTHY") || p.hp < REST_HP_LOW) {
                p.escaping = false;
            } else {
                boolean atGate = travelTo(p, false, 1, GATE_MOUTH_X, GATE_MOUTH_Y, 0.9f);
                if (!p.isInside && !isPatientBeingChased(p) && nowMs - p.lastGuardCallMillis > 2500L) {
                    p.lastGuardCallMillis = nowMs;
                    dispatchGuardToRunaway(p);
                }
                if (atGate && !p.isInside) {        // no guard came: the locked gate stops them
                    p.escaping = false;
                    p.carryingLoot = false;
                    p.roamTimer = nowMs;
                    p.nextEscapeMillis = nowMs + 90_000L + p.rand.nextInt(60_000);
                    addNotice(nameOf(p) + " found the gate locked and gave up.", new Color(245, 200, 112));
                }
                return;
            }
        }
        if (isPatientBeingTended(p)) return;            // stands still while a doctor works on them

        // Very low health: go to your own bed and lie down until you've recovered
        if (p.hp < REST_HP_LOW) {
            if (!p.resting) {
                p.resting = true;
                p.orderedToRoom = false;
                if (p.playState != 0) endPlay(p, false);
                addNotice(nameOf(p) + " is very weak and is going to bed to rest.", new Color(245, 200, 112));
            }
        } else if (p.resting && p.hp >= REST_HP_DONE) {
            p.resting = false;
            p.roamTimer = nowMs;
            addNotice(nameOf(p) + " feels strong enough to get up again.", new Color(132, 214, 165));
        }
        if (p.resting) {
            boolean inBed = travelTo(p, true, p.roomFloor, p.roomX, p.roomY, 1.7f);
            sendPatientToDestination(p, true, p.roomFloor, new float[]{p.roomX, p.roomY});
            boolean atBed = inBed || (p.isInside && p.floor == p.roomFloor
                    && Math.hypot(p.posX - p.roomX, p.currentY - p.roomY) <= 3f);
            p.lyingDown = atBed;
            if (atBed) {
                p.facing = FACE_DOWN;
                if (p.need.equals("HEALTHY")) p.hp = Math.min(100f, p.hp + REST_HEAL_PER_TICK);
            }
            return;
        }
        if (p.playState != 0 && updatePlay(p, nowMs)) return;   // busy with a game / chat
        if (updateCanteen(p, nowMs)) return;                    // eating at the canteen

        // Restless residents try to leave every now and then (not during the tutorial)
        if (!tutorialActive && p.restless && p.need.equals("HEALTHY") && !p.orderedToRoom && p.hp >= 30f
                && nowMs >= p.nextEscapeMillis - (blackoutActive() ? 60_000L : 0L)) {
            p.escaping = true;
            p.nextEscapeMillis = nowMs + 120_000L;
            String msg = nameOf(p) + " is trying to sneak out through the gate!";
            currentEvent = msg;
            addNotice(msg, new Color(240, 150, 110));
            return;
        }

        // Patients who need care (or were recalled with [5]) go to their own bed and wait there for a doctor
        if (p.orderedToRoom || !p.need.equals("HEALTHY")) {
            boolean inRoom = travelTo(p, true, p.roomFloor, p.roomX, p.roomY, 1.8f); // hurry: sick patients lose health
            sendPatientToDestination(p, true, p.roomFloor, new float[]{p.roomX, p.roomY});
            if (inRoom && p.orderedToRoom) {
                p.orderedToRoom = false;
                p.roamTimer = nowMs + 14000;            // stay in the room for a while
            }
            return;
        }

        if (nowMs - p.roamTimer > 6000) {
            p.roamTimer = nowMs;
            if (p.rand.nextDouble() < 0.30 && tryStartPlay(p, nowMs)) return;
            if (p.rand.nextDouble() < 0.15 && p.canteenState == 0 && nowMs >= p.nextCanteenMillis && food >= 20 && water >= 20 && startCanteen(p, true, nowMs)) return;
            double r = p.rand.nextDouble();
            if (r < 0.40) {                              // rest in their own room
                sendPatientToDestination(p, true, p.roomFloor, new float[]{p.roomX, p.roomY});
            } else {
                double r2 = (r - 0.40) / 0.60;
                if (p.isInside) {
                    if (r2 < 0.15) {                     // head outside
                        sendPatientToDestination(p, false, 1, randomSpot(p.rand, false, 180, 780, 345, 110));
                    } else {                             // wander the lobby, sometimes on another floor
                        int floor = r2 < 0.30 ? 1 + p.rand.nextInt(3) : p.floor;
                        sendPatientToDestination(p, true, floor, randomSpot(p.rand, true, INDOOR_ROAM_X, INDOOR_ROAM_W, INDOOR_ROAM_Y, INDOOR_ROAM_H));
                    }
                } else if (r2 < 0.5) {                   // go into the ward
                    sendPatientToDestination(p, true, 1 + p.rand.nextInt(3), randomSpot(p.rand, true, INDOOR_ROAM_X, INDOOR_ROAM_W, INDOOR_ROAM_Y, INDOOR_ROAM_H));
                } else {                                 // wander the courtyard
                    sendPatientToDestination(p, false, 1, randomSpot(p.rand, false, 180, 780, 345, 110));
                }
            }
        }
        if (weather == WEATHER_RAIN && !p.destInside) sendPatientToDestination(p, false, 1, new float[]{0f, 0f});   // nobody strolls the yard in the rain
        travelTo(p, p.destInside, p.destFloor, p.targetX, p.targetY, 0.5f);
    }

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract String setGuardDuty(GuardData g, int duty);
    abstract boolean collidesIn(boolean inside, float x, float y);
    abstract float[] randomSpot(Random rand, boolean inside, int x0, int w, int y0, int h);
    abstract void resetNav(NavAgent nav);
    abstract boolean travelTo(NavActor a, boolean targetInside, int targetFloor, float tx, float ty, float speed);
    abstract boolean travelTo(NavActor a, boolean targetInside, int targetFloor, int targetWard, float tx, float ty, float speed);
    abstract boolean isTargetedByOtherDoctor(PatientData patient, DoctorData self);
    abstract String stockReportText();
    abstract String floorReportText();
    abstract RoadTrafficCar spawnPickupCar();
    abstract boolean isStorageRoom();
    abstract String heOf(PatientData p);
    abstract String hisOf(PatientData p);
    abstract String himOf(PatientData p);
    abstract void recordDeath(PatientData p);
    abstract void checkDailyGoals();
    abstract boolean blackoutActive();
    abstract List<String> wrapText(Graphics2D g, String text, int maxWidth);
    abstract void checkPuddleSlip(PatientData p, long nowMs);
    abstract void addNotice(String text, Color color);
    abstract List<String> wrapText(Graphics2D g, String text, int maxWidth, Font font);
    abstract void drawFittedString(Graphics2D g, String text, int x, int baseline, int maxWidth, Font font);
    abstract void drawPatientTag(Graphics2D g, int x, int y, String label, String need, PatientData patient);
    abstract void playSound(String kind);
    abstract void addPop(NavActor a, String text, Color color);
    abstract void screenFlash(Color c, long millis, boolean full);
}
