package com.example.game;

import com.example.game.model.StaffUnit;
import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.configuration.DisplayMode;
import de.gurkenlabs.litiengine.graphics.TextRenderer;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import de.gurkenlabs.litiengine.input.Input;
import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

public class Program {
    private static final int WORLD_WIDTH = 1200;
    private static final int WORLD_HEIGHT = 720;
    private static final int ROAD_CAR_HEIGHT = 44;
    private static final double ROAD_CAR_BOUNCE_HZ = 3.7;               // bounces per second (all cars)
    private static final int ROAD_CAR_SPAWN_GAP = 100;
    private static final int ROAD_LANE_UPPER_Y = 614;   // top of a car driving right (upper lane)
    private static final int ROAD_LANE_LOWER_Y = 670;   // top of a car driving left (lower lane)
    private static final float ROAD_TRAFFIC_SPEED = 132.0f;
    private static final int ARRIVAL_TRUCK_HEIGHT = 56;
    private static final float ARRIVAL_TRUCK_SPEED = 132.0f;
    private static final int ARRIVAL_TRUCK_Y = ROAD_LANE_UPPER_Y + (ROAD_CAR_HEIGHT - ARRIVAL_TRUCK_HEIGHT) / 2;
    private static final float HIRE_DROP_OFF_X = 700f;   // the recruitment van drops the new hire when it passes the gate
    // Pedestrians stroll along the pavement between the wall and the road (much slower than the cars)
    private static final int PEDESTRIAN_HEIGHT = 58;
    private static final float PEDESTRIAN_SPEED = 26.0f;       // px per second (cars do 132)
    private static final int PEDESTRIAN_LANE_RIGHT_Y = 591;    // feet of someone walking right
    private static final int PEDESTRIAN_LANE_LEFT_Y = 603;     // feet of someone walking left (nearer the road)
    private static final int PEDESTRIAN_MAX = 5;
    private static final int PEDESTRIAN_EDGE_MARGIN = PEDESTRIAN_HEIGHT / 2 + 4;  // centre is this far past the edge = fully out of sight
    private static final long PEDESTRIAN_FRAME_MILLIS = 120L;
    private static final int PEDESTRIAN_VARIANTS = 6;      // 3 men + 3 women (pedestrian_1..6_walk_side.png)
    private static final float[] PEDESTRIAN_HUES = {0.00f, 0.33f, 0.08f, 0.78f, 0.50f, 0.92f};   // only used if the PNGs are missing

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        Game.info().setName("Quarantine Haven");
        Game.info().setVersion("1.7.0");
        Game.init(args);
        Game.screens().add(new MyGameScreen());
        Game.screens().add(new ShelterScreen());
        Game.start();
    }

    public static class ShelterScreen extends GameScreen {
        private int day = 1;
        private int score = 300;
        private int currencyPoints = 350;
        private int power = 98;
        private int waste = 22;
        private int stackedTrashCount = 0;
        private int food = 120;
        private int water = 120;
        private int medicine = 60;
        private int materials = 40;
        private static final int DAY_DURATION_SECONDS = 300;
        // Day cycle: full daylight until 2:00, slowly darkens until full night at 4:00, night until 5:00.
        // After the 5:00 mark the next day starts and the sun slowly rises over its first 45 seconds.
        private static final double DUSK_START_SECONDS = 120.0;
        private static final double FULL_NIGHT_SECONDS = 240.0;
        private static final double SUNRISE_SECONDS = 45.0;
        private int secondsRemaining = DAY_DURATION_SECONDS;
        private long lastTickTime = System.currentTimeMillis();
        private String currentEvent = "Welcome to Quarantine Haven! Follow the tutorial card (press T to skip it).";
        private int overseerX = 580;
        private int overseerY = 420;

        /** The second half of every day (the countdown to the next truck) is night. */
        private boolean isNight() {
            return darkness() >= 0.5;
        }

        /** Lamps, headlights and flashlights are on once it is properly dark. */
        private boolean lightsOn() {
            return darkness() >= 0.4;
        }

        private static double smooth(double t) {
            t = Math.max(0.0, Math.min(1.0, t));
            return t * t * (3 - 2 * t);
        }

        /** 0 = bright day, 1 = deepest night. Follows the day clock so it fades in and out smoothly. */
        private double darkness() {
            double sub = Math.max(0.0, Math.min(1.0, (System.currentTimeMillis() - lastTickTime) / 1000.0));
            double e = Math.max(0.0, Math.min(DAY_DURATION_SECONDS, (DAY_DURATION_SECONDS - secondsRemaining) + sub));
            double d = 0.0;
            if (e >= DUSK_START_SECONDS) d = smooth((e - DUSK_START_SECONDS) / (FULL_NIGHT_SECONDS - DUSK_START_SECONDS));
            if (day > 1 && e < SUNRISE_SECONDS) d = Math.max(d, 1.0 - smooth(e / SUNRISE_SECONDS));   // sunrise
            return d;
        }

        private static final int PLAYER_WIDTH = 26;
        private static final int PLAYER_HEIGHT = 26;
        private static final int PLAYER_COLLISION_WIDTH = 20;
        private static final int PLAYER_COLLISION_HEIGHT = 14;
        private static final int OVERSEER_DRAW_HEIGHT = 56;
        private static final float MOVE_SPEED = 2.5f; // pixels per step; fractions are carried over between steps
        private float moveRemainderX = 0f, moveRemainderY = 0f;

        // BUILDING & FLOOR MANAGEMENT
        private String insideBuilding = null;
        private int currentFloor = 1;

        private BufferedImage mapBgImage;
        private BufferedImage interiorBgImage;       // ground floor: has the exit door
        private BufferedImage interiorUpperBgImage;  // floors 2 and 3: same ward without the exit
        private BufferedImage overseerSheet;
        // Overseer animation frames (64x64 each): side view faces right, left is mirrored at load time
        private static final int OVERSEER_FRAME_SIZE = 64;
        private static final long OVERSEER_FRAME_NANOS = 130_000_000L;
        private static final long OVERSEER_WALK_HOLD_NANOS = 180_000_000L;
        private static final int FACE_DOWN = 0, FACE_UP = 1, FACE_LEFT = 2, FACE_RIGHT = 3;
        private BufferedImage[] overseerWalkDown, overseerWalkUp, overseerWalkLeft, overseerWalkRight, overseerIdleDown;
        private int overseerFacing = FACE_DOWN;
        private long overseerLastMoveNanos = 0L;
        private long overseerWalkStartNanos = 0L;
        private BufferedImage doctorSheet;
        // Doctor animation frames (64x64 each): side view faces right, left is mirrored at load time
        private static final long DOCTOR_FRAME_NANOS = 150_000_000L;
        private static final long DOCTOR_WALK_HOLD_NANOS = 120_000_000L;
        private BufferedImage[] doctorWalkDown, doctorWalkUp, doctorWalkLeft, doctorWalkRight, doctorIdleDown;
        private BufferedImage guardianSheet;
        // Guard animation frames (64x64 each): side view faces right, left is mirrored at load time
        private static final long GUARD_FRAME_NANOS = 150_000_000L;
        private static final long GUARD_WALK_HOLD_NANOS = 120_000_000L;
        private BufferedImage[] guardWalkDown, guardWalkUp, guardWalkLeft, guardWalkRight, guardIdleDown;
        // night version: the guard holds a flashlight (guard_flash_*.png); the day version has none
        private BufferedImage[] guardFlashDown, guardFlashUp, guardFlashLeft, guardFlashRight, guardFlashIdleDown;
        private BufferedImage femalePatientSheet;
        private BufferedImage[] femalePatientWalkDown, femalePatientWalkUp, femalePatientWalkLeft, femalePatientWalkRight, femalePatientIdleDown;
        private BufferedImage malePatientSheet;
        // Male patient animation frames (64x64 each): side view faces right, left is mirrored at load time
        private static final long PATIENT_FRAME_NANOS = 170_000_000L;
        private static final long PATIENT_WALK_HOLD_NANOS = 120_000_000L;
        private BufferedImage[] malePatientWalkDown, malePatientWalkUp, malePatientWalkLeft, malePatientWalkRight, malePatientIdleDown;
        private BufferedImage supplyTruckSprite;
        private BufferedImage garbageTruckSprite;
        private BufferedImage trashSprite;

        private float supplyTruckPosX = -150;
        private boolean supplyTruckActive = false;
        private float garbageTruckPosX = -150;
        private boolean garbageTruckActive = false;

        private boolean hireVehicleActive = false;   // an order is pending or the van is still on the road
        private boolean hirePendingSpawn = false;    // van is waiting for a gap in the traffic to join the road
        private RoadTrafficCar hireCar = null;
        private String hiredRoleName = "";
        private boolean hireDelivered = false; // the new hire spawns exactly once per vehicle
        private boolean interactionKeyDown;
        private boolean displayModeKeyDown;

        // ---------- QUARANTINE: arrivals and discharge ----------
        private static final int START_PATIENTS = 3;        // patients on day 1
        // difficulty: HP lost per tick while a need is unmet (a patient lasts a couple of minutes), supplies used per treatment,
        // and what the supply truck drops off in the storage room every dawn
        // The game starts gentle and ramps up over DIFFICULTY_DAYS days: people fall ill more often, lose HP faster while
        // unattended, treatments cost more, and the truck's surplus shrinks - while more patients arrive each week.
        private static final int DIFFICULTY_DAYS = 20;
        private static final float NEED_DECAY_EASY = 0.0065f, NEED_DECAY_HARD = 0.011f;   // HP lost per tick while a need is unmet
        private static final float LYING_DECAY_FACTOR = 0.6f;
        private static final int[] BUY_PRICE = {5, 5, 9, 7};      // supply points per unit when ordering at the terminal (B)
        private static final int BUY_AMOUNT = 20;

        private static float lerpF(float a, float b, float t) { return a + (b - a) * t; }
        /** 0 on day 1, 1 from day DIFFICULTY_DAYS+1 onwards. */
        private float difficulty() { return Math.min(1f, Math.max(0f, (day - 1) / (float) DIFFICULTY_DAYS)); }
        private float needDecay() { return lerpF(NEED_DECAY_EASY, NEED_DECAY_HARD, difficulty()); }
        private int costFood() { return 3 + Math.round(5 * difficulty()); }                 // 3 -> 8
        private int costWater() { return costFood(); }
        private int costMedicine() { return 2 + Math.round(4 * difficulty()); }             // 2 -> 6
        private int costIntensiveMedicine() { return 4 + Math.round(5 * difficulty()); }    // 4 -> 9
        private int sicknessBaseMillis() {
            float grace = day <= 2 ? 1.25f : 1f;          // a gentle first two days
            return Math.round(lerpF(110000f, 55000f, difficulty()) * grace);
        }
        private int newPatientsToday() { return Math.min(4, 2 + (day - 1) / 8); }           // 2, then 3 from day 9, 4 from day 17
        /** What the truck brings for one item: scaled to how many people there are and what they will use, with a surplus that shrinks. */
        private int dailyDelivery(int item, int residents) {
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
        private boolean suppliesFor(String need) {
            switch (need) {
                case "HUNGRY": return food >= costFood();
                case "THIRSTY": return water >= costWater();
                case "SICK": return medicine >= costMedicine();
                default: return true;
            }
        }
        private static final int[] LOW_SUPPLY_LEVEL = {30, 30, 20, 10};
        private final boolean[] lowSupplyWarned = new boolean[4];
        private static final int QUARANTINE_DAYS = 5;       // days a patient stays before going home
        private static final float GATE_MOUTH_X = 710f;     // where patients line up with the gate (top-left of 26px box)
        private static final float GATE_MOUTH_Y = 440f;     // just inside the grounds
        private static final float GATE_OUTSIDE_Y = 590f;   // on the pavement outside the wall
        private static final float GATE_WALK_SPEED = 1.1f;
        private int nextPatientId = 1;
        private int dischargedCount = 0;
        private final List<PatientData> departedPatients = new ArrayList<>();

        // ---------- NOTICES (pop-ups bottom right) ----------
        private static class Notice {
            String text;
            long expireMillis;
            Color color;
        }
        private final List<Notice> notices = new CopyOnWriteArrayList<>();

        private void addNotice(String text, Color color) {
            Notice n = new Notice();
            n.text = text;
            n.color = color;
            n.expireMillis = System.currentTimeMillis() + 7000L;
            notices.add(n);
            while (notices.size() > 4) notices.remove(0);
        }

        // ---------- TUTORIAL (first day) ----------
        private static final String[] TUTORIAL_TITLES = {
                "MOVE AROUND", "MINIMAP", "ENTER A WARD", "LEAVE THE WARD", "SICK PATIENT",
                "CALL A GUARD", "SUPPLIES", "CLEAN UP", "RECALL PATIENTS", "HIRING STAFF",
                "STORAGE ROOM", "MEET JENNY", "MASKS & ISOLATION", "DAILY GOALS", "DAWN DECISIONS",
                "THE GATE", "RESIDENTS & GAMES", "NIGHT & BLACKOUTS", "YOU'RE READY"};
        private static final String[] TUTORIAL_TEXT = {
                "Welcome, Overseer! Keep residents alive for 5 days and they go home. Survive 20 days or send 30 home to win - lose 5 and it is over. Move with W A S D.",
                "The camera stays close on you. The minimap on the left shows everyone, even off-screen: green residents are fine, yellow are sick, blinking red are critical or running away. Press N to hide or show it.",
                "Walk to the door of building 1 or 2 and press E.",
                "Stairs: UP on the left, DOWN on the right (E). Use the EXIT at the bottom of the ground floor to go back out.",
                "A patient fell sick! Doctors go by themselves. Press 4 then 1 to call one to where you stand (4, 1 again sends her back).",
                "Press 4 then 2 to call the nearest guard to you. He stays by your side and still chases runaways (4, 2 again sends him back). Guards also patrol inside the wards and walk escapees back to their room.",
                "Press 1 for rations, 2 for medicine. Trucks fill the STORAGE ROOM - carry stock to the supply line (A at the terminal).",
                "Trash piles up: press 3 to send a guard to building 3 - watch him go in and out of its door. Or take the mop or broom from the stands next to the trash yard (E), then press F on puddles and leaves.",
                "Press 5 to call every patient back to their room.",
                "Press H to hire a Doctor or Guard. It costs credits, and credits are tight! ESC closes the menu.",
                "Building 3 is the storage room. Walk to its door and press E.",
                "Meet Jenny, who runs the storage desk (top right). Stand just below her counter, press E and ask for a stock report. Rack and terminal prompts show up when you stand next to them.",
                "Sick residents can infect others. Press K to buy masks, and I next to a sick resident to move them to the isolation ward. The MASKS / ISOLATION / SICK counters at the top right keep score.",
                "The card at the top left lists today's goals. Finish them for bonus credits and score. A summary shows up every dawn.",
                "From day 4, dawn can bring a hard choice: late truck, outbreak, storm, VIP... Pick with W / S then E (or 1-3). When a run ends you get a report with graphs of the whole run.",
                "Restless residents try to sneak out through the gate. A guard chases them and walks them back, even into the ward. You can also talk them down with E. Residents who finish quarantine wait at the gate for a taxi.",
                "Everyone has a job, a past and friends. Press E next to someone to talk, ask for their story, or chat about what they like. They also play chess, cards and basketball together. M mutes, Backspace pauses. P is photo mode: it hides the HUD, and C saves a picture.",
                "At night the lamps and windows light up. During a blackout everything goes dark except the guards' flashlights - so keep them close. Rain sends pedestrians running with umbrellas.",
                "Trucks bring supplies at dawn. Press - to skip to night. Good luck, Overseer!"};
        private boolean tutorialActive = true;
        private int tutorialStep = 0;
        private long tutorialStepStartMillis = System.currentTimeMillis();
        private float tutMoveDist = 0f;
        private boolean tutEnteredWard = false, tutEnteredStorage = false, tutHireSeen = false;
        private boolean tutDoctorPressed = false, tutRecallPressed = false;
        private boolean tutZoomPressed = false, tutGuardCalled = false, tutMetJenny = false, tutMasksPressed = false;
        private final boolean[] tutTaskPressed = new boolean[6];
        private PatientData tutPatient = null;

        // ---------- NAMES, PERSONALITIES AND CONVERSATIONS ----------
        private static final String[] NPC_NAMES = {
                "Aiko", "Ben", "Carla", "Dmitri", "Elena", "Farid", "Grace", "Hugo", "Ines", "Jamal",
                "Kira", "Liam", "Maya", "Nico", "Olga", "Pedro", "Quinn", "Rosa", "Sam", "Tara",
                "Umar", "Vera", "Wes", "Ximena", "Yusuf", "Zoe", "Andre", "Bianca", "Callum", "Dalia",
                "Emil", "Fiona", "Gideon", "Hana", "Ivan", "Jade", "Kofi", "Lena", "Marco", "Nadia",
                "Oscar", "Priya", "Rafael", "Sofia", "Theo", "Uma", "Victor", "Wren", "Yara", "Zane"};
        private static final String[] NPC_LIKES = {
                "music", "reading old novels", "gardening", "board games", "fresh bread", "football", "drawing",
                "cooking shows", "stargazing", "cats", "puzzles", "knitting", "old movies", "fishing", "jazz",
                "hot tea", "chess", "dancing", "photography", "baking"};
        private final Random npcRandom = new Random();
        private NavActor talkTarget = null;
        private int talkRow = 0;
        private String talkReply = "";
        private long talkLastKeyMillis = 0L;
        private final java.util.Set<Integer> talkKeysDown = new java.util.HashSet<>();

        /** Every resident and staff member gets a unique name from the pool of 50 the first time it is needed. */
        private synchronized String nameOf(NavActor a) {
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

        private synchronized String likesOf(NavActor a) {
            if (a.likes == null || a.likes.isEmpty()) a.likes = NPC_LIKES[npcRandom.nextInt(NPC_LIKES.length)];
            return a.likes;
        }

        private void ensurePatientTraits(PatientData p) {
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

        // ======================= PERSONALITY, CONTAGION, MASKS, ISOLATION =======================
        private static final int TRAIT_ANXIOUS = 0, TRAIT_STUBBORN = 1, TRAIT_KIND = 2, TRAIT_TROUBLE = 3;
        private static final String[] TRAIT_NAMES = {"anxious", "stubborn", "kind", "troublemaker"};
        private static final String[] JOBS = {"a bus driver", "a schoolteacher", "a night-shift cook", "a university student",
                "a delivery rider", "a seamstress", "a barber", "a fisherman", "a nurse's aide", "a street musician",
                "a shop clerk", "a carpenter"};
        private static final int MASK_CAP = 30;
        private static final float ISO_DOOR_X = 335f, ISO_DOOR_Y = 430f;
        private int masks = 4;
        private final List<PatientData> isolationWard = new CopyOnWriteArrayList<>();   // sick residents kept apart (not in `patients`)
        private long nextContagionMillis = 0L, lastInfectNoticeMillis = 0L;
        private int infectionsToday = 0, infectionsTotal = 0;
        private int peakSick = 0, peakSickDay = 0;      // most residents sick at the same time, and the day it happened
        private final List<int[]> history = new ArrayList<>();   // per finished day: day, saved, lost, infections, score, food, water, medicine, masks
        private final List<int[]> samples = new ArrayList<>();   // every 10 s: elapsed seconds, food, water, medicine, score, masks
        private int historyLastDay = 0;
        private boolean endReportOpen = false;

        private int isolationBeds() { return day >= 8 ? 3 : 2; }

        private int traitOf(PatientData p) { return (int) (((p.id * 2654435761L) >>> 11) & 3L); }

        private float traitDecay(PatientData p) { return traitOf(p) == TRAIT_ANXIOUS ? 1.15f : 1f; }

        private void assignFriend(PatientData p) {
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

        private PatientData friendOf(PatientData p) {
            if (p.friendId <= 0) return null;
            for (PatientData q : patients) if (q.id == p.friendId) return q;
            for (PatientData q : isolationWard) if (q.id == p.friendId) return q;
            return null;
        }

        private String friendNameOf(PatientData p) {
            PatientData f = friendOf(p);
            return f == null ? null : nameOf(f);
        }

        private boolean contagious(PatientData p) {
            return p.need.equals("SICK") && !p.leaving && !p.arriving && !p.exiting;
        }

        private boolean closeEnoughToSpread(PatientData a, PatientData b) {
            if (a.isInside != b.isInside) return false;
            if (a.isInside && (a.floor != b.floor || a.ward != b.ward)) return false;
            return Math.hypot(a.posX - b.posX, a.currentY - b.currentY) < (a.isInside ? 90 : 70);
        }

        /** Once a second: the sick spread illness to healthy neighbours, masks go on, kind residents comfort, the isolation ward treats. */
        private void updateContagion() {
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

        private void infect(PatientData t, PatientData from, long now) {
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
        private PatientData nearestIsolable() {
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

        private void isolateNearestSick() {
            if (hirePanelOpen || storagePanelOpen || endScreenOpen) return;
            PatientData p = nearestIsolable();
            if (p == null) {
                addNotice("Nobody sick within reach. Stand next to a sick resident and press I.", new Color(190, 205, 212));
                return;
            }
            isolatePatient(p);
        }

        private boolean isolatePatient(PatientData p) {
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
        private void updateIsolationCare(long now) {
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

        private void updateIsolationTick() {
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

        private void buyMasks() {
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
        private void sampleStats() {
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

        private void recordDayHistory() {
            history.add(new int[]{day, sumDischarged, sumLost, infectionsToday, score,
                    food + storedStock[0], water + storedStock[1], medicine + storedStock[2], masks});
            historyLastDay = day;
        }

        // ---- personality text ----
        private String traitStory(PatientData p) {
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

        private String traitQuip(PatientData p) {
            switch (traitOf(p)) {
                case TRAIT_ANXIOUS: return pick(" Is it safe to stand this close to anyone?", " I keep washing my hands. Is that normal?");
                case TRAIT_STUBBORN: return pick(" And no, I still don't need a mask.", " I'd handle this better if people left me alone.");
                case TRAIT_KIND: return pick(" How is everyone else holding up?", " If anyone needs company, I'm free.");
                default: return pick(" The fence by the gate looks easy to climb, by the way.", " Bored. Is there anything fun to break?");
            }
        }

        private String roleOf(NavActor a) {
            return a instanceof PatientData ? "Resident" : a instanceof DoctorData ? "Doctor" : a instanceof ReceptionistData ? "Receptionist" : "Guard";
        }

        private String moodOf(PatientData p) {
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

        private String pick(String... lines) {
            return lines[npcRandom.nextInt(lines.length)];
        }

        private boolean talkableNow(NavActor a) {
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
        private NavActor findTalkTarget() {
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

        private void openTalk(NavActor a) {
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

        private void closeTalk() {
            talkTarget = null;
            talkReply = "";
            talkKeysDown.clear();
        }

        private List<String> talkOptions() {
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

        private void talkMenuKey(int keyCode) {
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

        private void talkSelect() {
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

        private String feelingLine(NavActor a) {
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

        private String likesLine(NavActor a) {
            String l = likesOf(a);
            if (a instanceof PatientData) {
                return pick("\"I love " + l + ". It makes the days here feel shorter.\"",
                        "\"" + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ". It reminds me of home.\"");
            }
            if (a instanceof ReceptionistData) return "\"Between calls? " + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ". It helps with the quiet hours.\"";
            if (a instanceof DoctorData) return "\"When I'm off shift? " + Character.toUpperCase(l.charAt(0)) + l.substring(1) + ", definitely.\"";
            return "\"" + Character.toUpperCase(l.charAt(0)) + l.substring(1) + " keeps me sharp between rounds.\"";
        }

        private String chatLine(NavActor a) {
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

        // Head portrait for the dialogue box: the top of the character's idle sprite, cropped once and cached
        private final java.util.Map<BufferedImage, BufferedImage> portraitCache = new java.util.IdentityHashMap<>();

        private BufferedImage portraitFor(NavActor a) {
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
        private void renderTalkPanel(Graphics2D g) {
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
        }

        // ---------- TWO SEPARATE WARDS ----------
        private BufferedImage interiorBg2Image, interiorUpperBg2Image;   // optional own art for ward 2 (interior_map_2.png / interior_map_upper_2.png)

        /** 0 = PATIENT WARD 1, 1 = PATIENT WARD 2 (whichever ward building the overseer is standing in). */
        private int currentWard() {
            return insideBuilding != null && insideBuilding.equals(buildingNames[1]) ? 1 : 0;
        }

        // ---------- CANTEEN (on every floor of both wards) ----------
        private static final Rectangle CANTEEN_COUNTER = new Rectangle(800, 576, 200, 30);
        private static final Rectangle CANTEEN_SOLID = new Rectangle(798, 512, 204, 94);    // sign + kitchen unit + counter: nobody walks onto it
        private static final float[][] CANTEEN_SPOTS = {{774f, 636f}, {800f, 636f}, {844f, 636f}, {870f, 636f},
                {914f, 636f}, {940f, 636f}, {984f, 636f}, {1010f, 636f}};   // two seats per table
        private static final int[] CANTEEN_TABLE_X = {772, 842, 912, 982};
        private static final int CANTEEN_TABLE_Y = 666;
        private static final int MEAL_FOOD = 3, MEAL_WATER = 2;        // what a meal at the canteen uses up
        private static final long CANTEEN_EAT_MILLIS = 5500L;

        private boolean canteenSpotTaken(int ward, int floor, int spot, PatientData except) {
            for (PatientData o : patients) {
                if (o != except && o.canteenState != 0 && o.ward == ward && o.canteenFloor == floor && o.canteenSpot == spot) return true;
            }
            return false;
        }

        private boolean startCanteen(PatientData p, boolean meal, long now) {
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

        private void endCanteen(PatientData p, long now, long cooldownMillis) {
            p.canteenState = 0;
            p.canteenSpot = -1;
            p.roamTimer = now;
            p.nextCanteenMillis = now + cooldownMillis;
        }

        private static class FloatText {
            String text;
            float x, y;
            long born;
            int ward, floor;
            Color color;
        }
        private final List<FloatText> floatTexts = new CopyOnWriteArrayList<>();

        private void addFloat(PatientData p, String text, Color color) {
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

        private void renderFloatTexts(Graphics2D g) {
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
        private void finishMeal(PatientData p, long now) {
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
        private boolean updateCanteen(PatientData p, long nowMs) {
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

        private static final Color PX_OUTLINE = new Color(9, 14, 20);

        /** A flat pixel-art box with a 1px dark outline, like the furniture in the ward art. */
        private void pxBox(Graphics2D g, int x, int y, int w, int h, Color fill) {
            g.setColor(PX_OUTLINE);
            g.fillRect(x - 1, y - 1, w + 2, h + 2);
            g.setColor(fill);
            g.fillRect(x, y, w, h);
        }

        private void renderCanteen(Graphics2D g) {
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
            for (int i = 0; i < 6; i++) {
                int px = bx + 14 + i * 32;
                if (Math.abs(px + 9 - serverCx) < 28) continue;                        // the server stands here
                g.setColor(PX_OUTLINE);
                g.fillRect(px - 1, by + 6, 20, 11);
                g.setColor(pots[i % pots.length]);
                g.fillRect(px, by + 7, 18, 9);
                g.setColor(new Color(255, 255, 255, 70));
                g.fillRect(px + 2, by + 8, 6, 2);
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
            g.setColor(new Color(accent.getRed() / 2, accent.getGreen() / 2, accent.getBlue() / 2));
            g.fillRect(c.x + 2, c.y + c.height - 5, c.width - 4, 2);
            Color[] food = {new Color(186, 104, 62), new Color(112, 154, 90), new Color(200, 164, 74), new Color(150, 110, 90)};
            for (int i = 0; i < 5; i++) {                                              // trays of food
                int tx = c.x + 12 + i * 38;
                g.setColor(new Color(120, 140, 154));
                g.fillRect(tx, c.y - 4, 26, 5);
                g.setColor(food[i % food.length]);
                g.fillRect(tx + 3, c.y - 8, 20, 5);
                g.setColor(new Color(255, 255, 255, 60));
                g.fillRect(tx + 3, c.y - 8, 20, 1);
            }
            g.setColor(new Color(170, 210, 230, 34));                                  // sneeze guard
            g.fillRect(c.x + 4, c.y - 24, c.width - 8, 16);
            g.setColor(new Color(200, 230, 245, 110));
            g.fillRect(c.x + 4, c.y - 24, c.width - 8, 1);

            // chairs: a backrest and a seat for each place at the tables
            for (float[] spot : CANTEEN_SPOTS) {
                int cx = (int) spot[0] + PLAYER_WIDTH / 2;
                int top = CANTEEN_TABLE_Y - 36;
                pxBox(g, cx - 12, top, 24, 22, new Color(52, 70, 86));
                g.setColor(new Color(110, 134, 150));
                g.fillRect(cx - 12, top, 24, 2);
                pxBox(g, cx - 10, CANTEEN_TABLE_Y - 14, 20, 9, new Color(70, 92, 108));
                g.setColor(new Color(120, 146, 162));
                g.fillRect(cx - 10, CANTEEN_TABLE_Y - 14, 20, 2);
            }
        }

        /** Tables, trays and the seated residents' name tags: drawn after the people so the tables hide their legs. */
        private void renderCanteenFront(Graphics2D g) {
            int ward = currentWard();
            for (int tx : CANTEEN_TABLE_X) {
                int ty = CANTEEN_TABLE_Y;
                pxBox(g, tx, ty, 56, 20, new Color(88, 108, 124));
                g.setColor(new Color(150, 174, 190));
                g.fillRect(tx, ty, 56, 4);
                g.setColor(new Color(60, 78, 92));
                g.fillRect(tx, ty + 16, 56, 4);
                g.setColor(PX_OUTLINE);
                g.fillRect(tx + 4, ty + 21, 4, 6);
                g.fillRect(tx + 48, ty + 21, 4, 6);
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

        // ---------- GUARD CLEANING DUTY (asked for in conversation) ----------
        private boolean targetedByOtherGuard(Object target, GuardData self) {
            for (GuardData o : guards) if (o != self && o.cleanTarget == target) return true;
            return false;
        }

        private void pickCleanJob(GuardData g) {
            Object best = null;
            double bestDist = Double.MAX_VALUE;
            if (g.duty == 1) {
                for (Puddle p : puddles) {
                    if (targetedByOtherGuard(p, g)) continue;
                    double d = Math.hypot(p.x - 13 - g.posX, p.y - 26 - g.currentY);
                    if (d < bestDist) {
                        bestDist = d;
                        best = p;
                    }
                }
            } else {
                for (LeafPile lp : leafPiles) {
                    if (targetedByOtherGuard(lp, g)) continue;
                    double d = Math.hypot(lp.x - 13 - g.posX, lp.y - 26 - g.currentY);
                    if (d < bestDist) {
                        bestDist = d;
                        best = lp;
                    }
                }
            }
            if (best == null) return;
            g.cleanTarget = best;
            g.cleanStartMillis = 0L;
            g.taskState = g.duty == 1 ? 8 : 9;
            g.roamPicked = false;
            resetNav(g.nav);
        }

        private String setGuardDuty(GuardData g, int duty) {
            g.duty = duty;
            if (g.taskState == 8 || g.taskState == 9) {
                if (duty == 0 || (g.taskState == 8) != (duty == 1)) {
                    g.taskState = 0;
                    g.cleanTarget = null;
                    g.cleanStartMillis = 0L;
                    g.roamPicked = false;
                    resetNav(g.nav);
                }
            }
            if (duty == 0) return "\"Alright, back to my usual patrol.\"";
            int n = duty == 1 ? puddles.size() : leafPiles.size();
            String left = n > 0 ? "  (" + n + (duty == 1 ? " puddle" : " leaf pile") + (n == 1 ? "" : "s") + " to do right now)"
                    : "  (nothing to " + (duty == 1 ? "mop" : "sweep") + " right now - I'll start as soon as there is)";
            addNotice(nameOf(g) + " is on " + (duty == 1 ? "mop" : "broom") + " duty.", new Color(132, 207, 228));
            return (duty == 1
                    ? pick("\"Understood. I'll keep the yard mopped.\"", "\"Mop duty, got it. Nothing stays wet on my watch.\"")
                    : pick("\"Understood. I'll keep the leaves swept up.\"", "\"Broom duty, got it. The yard will be spotless.\"")) + left;
        }

        /** If the overseer ends up inside furniture (e.g. an old save from before a wall was added), step out to the nearest free spot. */
        private void unstickOverseer() {
            if (canMoveTo(overseerX, overseerY)) return;          // (works in the yard too, e.g. a save made before a wall was fixed)
            for (int r = 4; r <= 260; r += 4) {
                for (int dx = -r; dx <= r; dx += 4) {
                    for (int dy = -r; dy <= r; dy += 4) {
                        if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                        if (canMoveTo(overseerX + dx, overseerY + dy)) {
                            overseerX += dx;
                            overseerY += dy;
                            return;
                        }
                    }
                }
            }
        }

        // ---------- RUN GOAL, MEMORIAL + END SCREEN ----------
        private static final int WIN_DAYS = 20;          // goal 1: keep the shelter running this many days...
        private static final int WIN_DISCHARGED = 30;    // goal 2: ...or send this many residents home healthy
        private static final int LOSE_DEATHS = 5;        // lose this many residents and the shelter is closed down
        private static final int LOSE_SCORE = 0;         // ...or let the score fall below this
        private static final String[] WAITING_FOR = {"daughter", "little brother", "dog", "grandmother", "partner",
                "best friend", "parents", "cat", "twin sister", "neighbours"};

        private static class Memorial {
            String name;
            int day;
            String cause;
        }
        private final List<Memorial> memorial = new ArrayList<>();
        private int lostCount = 0;
        private boolean endlessMode = false;      // chosen after a win: the run goes on with no goal, only the lose conditions
        private int lostBaseline = 0;             // residents lost before going endless (a fresh set of lives)
        private String wonGrade = "";
        private boolean endScreenOpen = false, runWon = false, endNewBest = false;
        private String endReason = "", endGrade = "";
        private int endRow = 0, endDays = 0, endSaved = 0, endLost = 0, endScore = 0, bestScore = 0;
        private long endShownMillis = 0L, endLastKeyMillis = 0L;

        private static Path bestPath() {
            return Paths.get(System.getProperty("user.home"), ".quarantine_haven", "best.properties");
        }

        private int readBestScore() {
            try (InputStream in = Files.newInputStream(bestPath())) {
                Properties pr = new Properties();
                pr.load(in);
                return getI(pr, "bestScore", 0);
            } catch (Exception e) {
                return 0;
            }
        }

        private void writeBestScore(int value) {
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

        private String heOf(PatientData p) { return p.isFemale ? "she" : "he"; }
        private String hisOf(PatientData p) { return p.isFemale ? "her" : "his"; }
        private String himOf(PatientData p) { return p.isFemale ? "her" : "him"; }
        private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

        private String causeOf(String need) {
            switch (need) {
                case "HUNGRY": return "hunger";
                case "THIRSTY": return "thirst";
                default: return "illness";
            }
        }

        /** A named resident died: remember them. */
        private void recordDeath(PatientData p) {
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

        private String memorialSummary() {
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

        private String gradeFor(boolean won, int days, int lost) {
            if (!won) return days >= 10 ? "D" : "F";
            if (lost == 0) return "S";
            if (lost <= 1) return "A";
            if (lost <= 2) return "B";
            if (lost <= 3) return "C";
            return "D";
        }

        private void checkRunEnd() {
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

        private void finishRun(boolean won, String reason) {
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
        private String[] endItems() {
            if (demoMode) return new String[]{"RUN REPORT", "REPLAY DEMO", "MAIN MENU"};
            return runWon ? new String[]{"RUN REPORT", "CONTINUE PLAYING", "PLAY AGAIN", "MAIN MENU"} : new String[]{"RUN REPORT", "PLAY AGAIN", "MAIN MENU"};
        }

        /** After a win: carry on with the same shelter, no goal, a fresh set of lives. */
        private void continueEndless() {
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

        private void endScreenKey(int keyCode) {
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
        private String[] bestMomentLines() {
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

        private void renderEndScreen(Graphics2D g) {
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
        }

        // ---------- PATIENT STORIES, HINTS + FAREWELLS ----------
        private String storyLine(PatientData p) {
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
        private String hintLine(PatientData p) {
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

        private String farewellLine(PatientData p) {
            ensurePatientTraits(p);
            String likes = likesOf(p);
            if (p.chatCount >= 2) return pick("Thanks for all our chats, Overseer!", "I'll miss our talks about " + likes + "!");
            return pick("Thank you for everything, Overseer!", "I'm going to see my " + p.waitingFor + "!", "Back home to " + likes + ". Bye!");
        }

        // ---------- PAUSE MENU (press BACKSPACE) ----------
        private static final String[] PAUSE_ITEMS = {"RESUME", "SAVE GAME", "SETTINGS", "SAVE & MAIN MENU"};
        private static final String[] PAUSE_HINTS = {
                "Back to the shelter.", "Write your progress to the save file.",
                "Music and sound volume.", "Save, then go back to the main menu.",
        };
        private boolean pauseMenuOpen = false;
        private boolean pauseSettingsOpen = false;      // the volume page inside the pause menu
        private int pauseSetRow = 0;                    // 0 music, 1 effects, 2 mute, 3 back
        private int pauseMenuRow = 0;
        private boolean pauseConfirmErase = false;
        private long pauseStartMillis = 0L;
        private long pauseLastKeyMillis = 0L;
        private String pauseMessage = "";
        private boolean skipSaveOnExit = false;
        private long lastAutosaveMillis = System.currentTimeMillis();

        // ---------- HIRE MENU (press H) ----------
        private static final String[] HIRE_ROLES = {"Doctor", "Guard"};
        private static final int[] HIRE_COSTS = {150, 100};
        private static final String[] HIRE_DESCRIPTIONS = {
                "Treats sick, hungry and thirsty patients in their rooms.",
                "Patrols the grounds and hauls trash away."};
        private static final Color[] HIRE_COLORS = {new Color(109, 198, 146), new Color(120, 160, 230)};
        private boolean hirePanelOpen = false;
        private boolean hKeyHeld = false;
        private int hirePanelRow = 0;
        private long hirePanelLastKeyMillis = 0L;

        private static class RoadTrafficCar {
            float x;
            int width;
            int laneY;
            boolean movingRight;
            BufferedImage sprite;
            long animOffsetNanos;        // random offset so cars don't bounce in sync
            boolean hire;                // the recruitment van (drives in the normal traffic flow)
            String label;                // small tag drawn above the van
            boolean pickup;              // a taxi collecting a discharged patient at the gate
            int pickupState;             // 0 = driving to the gate, 1 = waiting for the patient, 2 = driving off
            float stopX;                 // where it halts in front of the gate
            long waitSince;
        }
        private final List<RoadTrafficCar> roadTraffic = new CopyOnWriteArrayList<>();
        private final Random roadTrafficRandom = new Random();
        private BufferedImage[] roadCarSprites;
        private long nextRoadTrafficSpawn;
        private long lastRoadTrafficUpdateNanos = System.nanoTime();

        // ---------- PEDESTRIANS ----------
        private static class Pedestrian {
            float x;
            int groundY;
            boolean movingRight;
            int variant;
            long animOffsetMillis;
            int umbrella;          // 0..UMBRELLA_COLORS.length-1 = umbrella colour, -1 = holds a newspaper over the head instead
            float pace;            // personal walking speed factor
        }
        private static final Color[][] UMBRELLA_COLORS = {      // canopy, rib/shade
                {new Color(40, 62, 120), new Color(24, 38, 84)}, {new Color(176, 52, 56), new Color(120, 30, 36)},
                {new Color(222, 178, 60), new Color(158, 120, 34)}, {new Color(58, 128, 96), new Color(34, 84, 62)},
                {new Color(70, 74, 86), new Color(40, 42, 52)}, {new Color(150, 90, 170), new Color(98, 56, 118)}};
        private final List<Pedestrian> pedestrians = new CopyOnWriteArrayList<>();
        private final Random pedestrianRandom = new Random();
        private BufferedImage[][] pedestrianFramesRight = new BufferedImage[PEDESTRIAN_VARIANTS][];
        private BufferedImage[][] pedestrianFramesLeft = new BufferedImage[PEDESTRIAN_VARIANTS][];
        private long nextPedestrianSpawn = System.currentTimeMillis() + 2000L;
        private long lastPedestrianUpdateNanos = System.nanoTime();

        // Shared base for everything that walks around and uses the nav grids
        private static class NavActor {
            float posX, currentY;
            boolean isInside = false;
            int floor = 1;
            int ward = 0;                // which patient ward building (0 / 1) they are in or belong to
            NavAgent nav = new NavAgent();
            String name = "";            // see nameOf(): handed out lazily from NPC_NAMES
            String likes = "";           // see likesOf()
            long chatCooldownUntil = 0L; // patients enjoy a chat only now and then
            long doorHideUntil = 0L;     // stepping out of a ward door: the door animation draws them until then
        }

        private static class NavAgent {
            List<int[]> path = null;
            int pathIndex = 0;
            boolean hasGoal = false;
            boolean goalInside = false;
            float goalX, goalY;
            boolean unreachable = false;
            boolean placed = false;       // spawn point validated?
            long planNanos = 0L;
            long holdUntilMillis = 0L;    // brief pause after taking stairs
        }

        private static class NavGrid {
            int cols, rows;
            boolean[][] walkable;
        }

        private static class DoctorData extends NavActor {
            float targetX, targetY;
            int state = 0;
            boolean entering = false;     // a new hire walking in through the gate
            boolean sendInside = false;   // ...and then straight into the ward
            int facing = FACE_DOWN;
            long lastMoveNanos = 0L;
            long walkStartNanos = 0L;
            long treatStartMillis = 0L;   // != 0 while the doctor is standing with a patient, treating them
            long waitStartMillis = 0L;    // when the doctor started waiting in a room for the patient to arrive
            PatientData targetPatient = null;
            long treatLength = 2000L;        // normal treatment; critical patients get longer intensive care
            boolean treatIntensive = false;
            long calledStartMillis = 0L;     // state 3 = called to the overseer
            long calledUntilMillis = 0L;
            boolean calledReported = false;
            boolean trailing = false;        // currently walking after the overseer
            long roamTimer = System.currentTimeMillis();
            Random rand = new Random();

            public DoctorData(float startX, float startY, boolean isInside, int floor) {
                this.posX = startX;
                this.currentY = startY;
                this.targetX = startX;
                this.targetY = startY;
                this.isInside = isInside;
                this.floor = floor;
            }
        }
        private List<DoctorData> doctors = new CopyOnWriteArrayList<>();

        private static class PatientData extends NavActor {
            int id;
            boolean vip = false;            // a VIP: big reward if they get home, penalty if they die
            boolean carryingLoot = false;   // runaway event: running off with a bag of medicine
            float targetX, targetY;
            boolean destInside;
            int destFloor;
            int facing = FACE_DOWN;
            long lastMoveNanos = 0L;
            long walkStartNanos = 0L;
            float roomX, roomY;          // where this patient stands in their ward room
            int roomFloor = 1;
            int roomIndex = -1;          // -1 = no bed assigned yet (see assignRoom)
            boolean orderedToRoom = false;
            int arrivalDay = 1;          // quarantine day 1 = the day they arrive
            boolean arriving = false;    // walking in through the gate
            boolean leaving = false;     // quarantine finished: heading for the gate
            boolean exiting = false;     // walking out through the gate
            RoadTrafficCar pickupCar;    // the car sent to collect them (not saved)
            long pickupWaitSince = 0L;   // when they started waiting at the gate for a ride (not saved)
            boolean isFemale;
            String need = "HEALTHY";
            float hp = 100.0f;
            long roamTimer = System.currentTimeMillis();
            long needTimer = System.currentTimeMillis();
            boolean traitsReady = false;
            boolean restless = false;        // some residents keep trying to slip out through the gate
            long nextEscapeMillis = 0L;
            boolean escaping = false;        // heading for the gate
            boolean escorted = false;        // caught: a guard is walking them back to their room
            long lastGuardCallMillis = 0L;
            boolean resting = false;         // very weak: lies in their own bed until recovered
            boolean lyingDown = false;
            boolean criticalNotified = false;
            String waitingFor = "";          // who they can't wait to see again once they're home
            int chatCount = 0;               // how often the overseer has chatted with them
            String farewell = "";            // what they say on the way out of the gate
            int canteenState = 0;            // 0 none, 1 walking to the canteen, 2 eating
            int canteenSpot = -1, canteenFloor = 1;
            float canteenX, canteenY;
            boolean canteenMeal = false;     // a social meal (not a cure)
            long canteenStartMillis = 0L, eatUntilMillis = 0L, nextCanteenMillis = 0L;
            long slipCooldownMillis = 0L;
            // social activities (games / chat with another resident)
            int playState = 0;               // 0 none, 1 walking to the spot, 2 playing
            PatientData playPartner = null;
            boolean playHost = false, playReady = false, playInside = false;
            int playKind = 0, playFloor = 1, playFacing = FACE_DOWN;
            float playX, playY;
            long playStartMillis = 0L, playUntilMillis = 0L, nextPlayMillis = 0L;
            // contagion, personality
            boolean masked = false, maskChecked = false;
            int friendId = -1;               // -1 not decided yet, 0 no friend, else the id of their friend
            long isoSince = 0L;              // when they entered the isolation ward
            int storyStage = 0;
            Random rand = new Random();

            public PatientData(int id, float startX, float startY, boolean isInside, int floor) {
                this.id = id;
                this.posX = startX;
                this.currentY = startY;
                this.isInside = isInside;
                this.floor = floor;
                this.isFemale = (id % 2 == 0);
                this.targetX = startX;
                this.targetY = startY;
                this.destInside = isInside;
                this.destFloor = floor;
            }
        }
        private List<PatientData> patients = new CopyOnWriteArrayList<>();

        private static class GuardData extends NavActor {
            float targetX, targetY;
            int taskState = 0;
            boolean entering = false;     // a new hire walking in through the gate
            int facing = FACE_DOWN;
            double flashlightAngle;       // direction the guard's night-time flashlight points (radians)
            long lastMoveNanos = 0L;
            long walkStartNanos = 0L;
            boolean roamPicked = false;
            boolean inStorage = false;    // inside building 3 (the storage room), bagging the trash
            boolean carrying = false;     // walking the bagged trash out to the pile
            long storageStartMillis = 0L;
            float storageX, storageY;     // where he is inside the storage room while on a trash run
            int storageBags = 3;          // bags still waiting on the floor
            int doorPhase = 0;            // 1 = stepping into the storage room door, 2 = stepping back out with the bag
            long doorPhaseStart = 0L;
            PatientData escortTarget = null;   // runaway being chased (taskState 6) / escorted (taskState 7)
            int duty = 0;                      // 0 patrol, 1 mop duty, 2 broom duty (set by talking to the guard)
            Object cleanTarget = null;         // the puddle / leaf pile being cleaned (taskState 8 / 9)
            long cleanStartMillis = 0L;
            // indoor patrols: guards now walk into the wards (to chase / escort residents, or just to look around)
            boolean wantsIn = false;           // on the way to a ward door for a patrol
            int patrolWard = 0, patrolFloor = 1;
            long indoorUntilMillis = 0L;       // patrol inside until then, afterwards walk back out
            boolean exitPicked = false;
            long calledUntilMillis = 0L;       // taskState 10: called to the overseer, stands by until then
            long roamTimer = System.currentTimeMillis();
            Random rand = new Random();

            public GuardData(float startX, float startY) {
                this.posX = startX;
                this.currentY = startY;
                this.targetX = startX;
                this.targetY = startY;
            }
        }
        private List<GuardData> guards = new CopyOnWriteArrayList<>();

        private static class ReceptionistData extends NavActor {
            boolean storage = false;        // Jenny, at the storage room desk
            ReceptionistData(float x, float y, int floor, int ward) {
                this.posX = x;
                this.currentY = y;
                this.isInside = true;
                this.floor = floor;
                this.ward = ward;
            }
        }
        private final List<ReceptionistData> receptionists = new CopyOnWriteArrayList<>();
        private List<StaffUnit> staffList = new ArrayList<>();

        private final Rectangle[] buildingWalls = {
                new Rectangle(122, 42, 174, 238), new Rectangle(122, 280, 62, 22), new Rectangle(234, 280, 62, 22),
                new Rectangle(322, 42, 177, 238), new Rectangle(322, 280, 64, 22), new Rectangle(435, 280, 64, 22),
                new Rectangle(522, 42, 177, 238), new Rectangle(522, 280, 64, 22), new Rectangle(637, 280, 62, 22)
        };
        private final Rectangle[] buildingEntrances = {
                new Rectangle(181, 265, 54, 103),
                new Rectangle(383, 265, 52, 103),
                new Rectangle(584, 265, 53, 103)
        };
        private static final String STORAGE_ROOM_NAME = "STORAGE ROOM";
        private final String[] buildingNames = {"PATIENT WARD 1", "PATIENT WARD 2", STORAGE_ROOM_NAME}; // 3rd building = storage room
        // the small building at the lower left is solid all the way across (art spans x 137-288, y 380-462)
        private final Rectangle[] lowerBuildingWalls = {
                new Rectangle(134, 380, 154, 84)
        };
        private final Rectangle bottomWallLeft = new Rectangle(74, 470, 486, 100);
        private final Rectangle bottomWallRight = new Rectangle(886, 470, 234, 100);
        // The gate sits in the gap between the two wall pieces: it is solid, nobody walks through or onto it
        private final Rectangle gateWall = new Rectangle(560, 470, 326, 100);
        private final Rectangle leftWall = new Rectangle(74, 42, 48, 428);
        private final Rectangle rightFence = new Rectangle(1086, 42, 66, 428);
        // things standing in the yard next to the basketball court (map_bg2.png): two benches and two bushes
        private static final int WY_X = 940, WY_W = 106;       // waste yard: left edge and width (world px)
        private final Rectangle[] yardProps = {
                new Rectangle(922, 242, 52, 20), new Rectangle(986, 242, 52, 20),
                new Rectangle(886, 238, 36, 30), new Rectangle(1038, 238, 36, 30),
                // the waste yard (bottom right): brick walls solid over their whole drawn footprint; the gap is on the west side (y 406-446)
                new Rectangle(WY_X, 376, WY_W, 26), new Rectangle(WY_X + WY_W - 8, 376, 8, 100),
                new Rectangle(WY_X, 376, 8, 30), new Rectangle(WY_X, 446, 8, 30), new Rectangle(WY_X, 462, WY_W, 14)
        };
        // ---------- WARD INTERIOR (interior_map.png) ----------
        // The art has 7 small ward rooms down each side wall (each with a doorway on its inner edge), a 6-room medical
        // block in the middle, an UP staircase on the left and a DOWN staircase on the right. Rooms repeat every 101px.
        private static final int WARD_BAND_TOP = 8;
        private static final int WARD_BAND_PERIOD = 101;
        private static final int WARD_DOOR_START = 54;   // doorway = band top + 54 ... + 84 (30px tall)
        private static final int WARD_DOOR_END = 84;
        // room numbers: 0-6 left wall, 7-13 right wall, 14-16 centre block (west column), 17-19 centre block (east column).
        // Bed order: the top row (0, 7, 14, 17) sits behind the HUD panel, so those rooms are used last.
        private static final int[] WARD_ROOM_ORDER = {1, 8, 2, 9, 3, 10, 4, 11, 5, 12, 6, 13, 15, 18, 16, 19, 0, 7, 14, 17};
        private final Rectangle[] indoorSolids = buildIndoorSolids(true);          // ground floor (with exit console)
        private final Rectangle[] indoorSolidsUpper = buildIndoorSolids(false);    // floors 2-3 (no exit)
        private final Rectangle indoorStairsUp = new Rectangle(225, 112, 150, 44);
        private final Rectangle indoorStairsDown = new Rectangle(820, 112, 155, 44);
        private final Rectangle indoorExit = new Rectangle(550, 654, 100, 56);

        // ---------- RECEPTIONISTS (one at the front desk on every floor) ----------
        private static final float RECEPTION_X = 587f, RECEPTION_Y = 346f;   // stands in the gap of the medical desk
        private final Rectangle receptionZone = new Rectangle(520, 330, 162, 92);
        private BufferedImage[] receptionistFrames;
        private BufferedImage[] jennyFrames;

        // ---------- JENNY: the receptionist of the storage room ----------
        private static final Rectangle JENNY_DESK = new Rectangle(925, 176, 140, 30);
        private static final int JENNY_BACK_Y = 152;

        private void addJenny() {
            ReceptionistData jenny = new ReceptionistData(JENNY_DESK.x + JENNY_DESK.width / 2f - PLAYER_WIDTH / 2f, JENNY_DESK.y - 6f, 0, 9);
            jenny.storage = true;
            jenny.name = "Jenny";
            receptionists.add(jenny);
        }

        private ReceptionistData jenny() {
            for (ReceptionistData r : receptionists) if (r.storage) return r;
            return null;
        }

        /** Your own Jenny art (any of these names, a single sprite or a row of square frames) is used if present. */
        private BufferedImage[] loadJennyFrames() {
            String[] names = {"/jenny_idle_down.png", "/jenny.png", "/Jenny.png", "/receptionist_jenny.png", "/jenny_idle.png", "/jenny_down.png"};
            for (String n : names) {
                BufferedImage sheet = loadImage(n);
                if (sheet == null) continue;
                int fh = sheet.getHeight();
                int fw = sheet.getWidth() % fh == 0 && sheet.getWidth() >= fh ? fh : sheet.getWidth();
                int count = Math.max(1, sheet.getWidth() / fw);
                BufferedImage[] frames = new BufferedImage[count];
                for (int i = 0; i < count; i++) frames[i] = sheet.getSubimage(i * fw, 0, fw, fh);
                return frames;
            }
            return null;
        }

        private BufferedImage[] serverFramesA, serverFramesB;   // canteen servers (the nurse sprite in amber / teal)

        private static int wardBandTop(int band) {
            return WARD_BAND_TOP + WARD_BAND_PERIOD * band;
        }

        private static Rectangle[] buildIndoorSolids(boolean withExitConsole) {
            List<Rectangle> r = new ArrayList<>();
            r.add(new Rectangle(0, 0, WORLD_WIDTH, 10));                    // top wall
            r.add(new Rectangle(0, 708, WORLD_WIDTH, 12));                  // bottom wall
            r.add(new Rectangle(0, 0, 6, WORLD_HEIGHT));                    // left outer wall
            r.add(new Rectangle(WORLD_WIDTH - 6, 0, 6, WORLD_HEIGHT));      // right outer wall
            for (int k = 0; k < 7; k++) {
                int t = wardBandTop(k);
                // left ward rooms: divider below the room, inner wall with a doorway
                r.add(new Rectangle(0, t + 92, 118, 5));
                r.add(new Rectangle(112, t, 6, WARD_DOOR_START));
                r.add(new Rectangle(112, t + WARD_DOOR_END, 6, 13));
                // right ward rooms (mirror image)
                r.add(new Rectangle(WORLD_WIDTH - 118, t + 92, 118, 5));
                r.add(new Rectangle(WORLD_WIDTH - 118, t, 6, WARD_DOOR_START));
                r.add(new Rectangle(WORLD_WIDTH - 118, t + WARD_DOOR_END, 6, 13));
            }
            for (int k = 0; k < 3; k++) {                                   // centre medical block: doors face outward
                int t = wardBandTop(k);
                r.add(new Rectangle(483, t, 7, WARD_DOOR_START));
                r.add(new Rectangle(483, t + WARD_DOOR_END, 7, 13));
                r.add(new Rectangle(707, t, 7, WARD_DOOR_START));
                r.add(new Rectangle(707, t + WARD_DOOR_END, 7, 13));
                if (k < 2) r.add(new Rectangle(483, t + 92, 231, 5));
            }
            r.add(new Rectangle(483, wardBandTop(2) + 92, 231, 9));         // bottom wall of the block
            r.add(new Rectangle(597, 8, 5, 295));                           // divider between its two columns
            r.add(new Rectangle(225, 0, 150, 114));                         // UP staircase
            r.add(new Rectangle(820, 0, 155, 114));                         // DOWN staircase
            r.add(new Rectangle(530, 328, 140, 54));                        // reception desk + the unit behind it
            r.add(CANTEEN_SOLID);                                           // canteen: sign, kitchen unit and serving counter
            for (int tx : CANTEEN_TABLE_X) r.add(new Rectangle(tx, CANTEEN_TABLE_Y, 56, 20));   // canteen tables
            if (withExitConsole) r.add(new Rectangle(495, 652, 55, 36));    // exit console (ground floor only)
            r.add(new Rectangle(472, 324, 16, 24));                         // plants beside the medical block
            r.add(new Rectangle(718, 324, 16, 24));
            // (the corridor plants beside the ward doorways are decoration only: they must not block a door)
            return r.toArray(new Rectangle[0]);
        }

        /** Where a doctor stands while tending the patient in a room: beside them, further into the room. */
        private static float[] roomDoctorSpot(int room) {
            float[] spot = roomStandSpot(room);
            if (room < 7) return new float[]{spot[0] - 28f, spot[1]};
            if (room < 14) return new float[]{spot[0] + 28f, spot[1]};
            if (room < 17) return new float[]{spot[0] + 30f, spot[1]};
            return new float[]{spot[0] - 30f, spot[1]};
        }

        /** Where a patient stands inside a ward room (top-left of the 26x26 actor box), clear of the bed and the doorway. */
        private static float[] roomStandSpot(int room) {
            if (room < 7) return new float[]{60f, wardBandTop(room) + 52f};
            if (room < 14) return new float[]{WORLD_WIDTH - 60f - 26f, wardBandTop(room - 7) + 52f};
            if (room < 17) return new float[]{515f, wardBandTop(room - 14) + 52f};
            return new float[]{655f, wardBandTop(room - 17) + 52f};
        }
        private final float door1X = 194;
        private final float door1Y = 315;
        private final float door2X = 394;
        private final float door2Y = 315;

        // ---------- STORAGE ROOM (3rd building) ----------
        // Rectangles below are in the ORIGINAL 1411x736 artwork's pixel coordinates; storageRect() maps them onto the
        // 1200x720 world (the art is scaled to full width and sits below a 94px strip that the HUD covers).
        private static final double STORAGE_IMG_SCALE = 1200.0 / 1411.0;
        private static final int STORAGE_IMG_TOP = 94;
        private static final int STORAGE_CAPACITY = 500;                 // max stored per item
        private static final String[] STORAGE_ITEM_NAMES = {"FOOD", "WATER", "MEDICINE", "MATERIALS"};
        private static final String[] STORAGE_BAY_CODES = {"E01", "E18", "E15", "E16"}; // labels printed on the racks
        private static final Color[] STORAGE_ITEM_COLORS = {
                new Color(109, 198, 146), new Color(105, 186, 225), new Color(226, 138, 128), new Color(215, 184, 126)};
        private BufferedImage storageBgImage;

        // Wall + gate cut-out (transparent PNG, 1346x265) drawn OVER the characters so nobody walks on top of it.
        // It is scaled to the 1200px world width and placed so the wall lines up with the map's bottom wall.
        // If it looks shifted up/down on your map, change WALL_OVERLAY_Y.
        private static final int WALL_OVERLAY_Y = 364;
        private BufferedImage wallOverlayImage;
        private final int[] storedStock = {200, 200, 100, 60};                    // what is in the storage room
        private final boolean[] autoRestock = new boolean[4];            // issue stock to the supply line automatically
        private final int[] restockBelow = {120, 120, 60, 40};           // ...whenever on-hand falls below this
        private boolean storagePanelOpen = false;
        private boolean storagePanelManage = false;                      // true = inventory terminal, false = rack
        private int[] storagePanelItems = {0, 1, 2, 3};
        private int storagePanelRow = 0;
        private long storagePanelLastKeyMillis = 0L;
        private String storageLastAction = "";

        private Rectangle storageRect(int x, int y, int w, int h) {
            return new Rectangle((int) Math.round(x * STORAGE_IMG_SCALE), STORAGE_IMG_TOP + (int) Math.round(y * STORAGE_IMG_SCALE),
                    (int) Math.round(w * STORAGE_IMG_SCALE), (int) Math.round(h * STORAGE_IMG_SCALE));
        }

        private final Rectangle[] storageSolids = {
                new Rectangle(0, 0, 1200, STORAGE_IMG_TOP),                   // HUD strip
                storageRect(0, 0, 170, 736), storageRect(1285, 0, 126, 736),  // left / right walls (pipes, pillars, side racks)
                storageRect(170, 0, 1115, 85), storageRect(538, 75, 56, 62), storageRect(898, 80, 120, 20), // top shelves & pallets
                storageRect(250, 170, 150, 168),                              // pallet cluster
                storageRect(528, 150, 62, 160),                               // pallet stack
                storageRect(423, 272, 116, 90),                               // forklift 1
                storageRect(588, 0, 112, 335), storageRect(793, 0, 106, 335), // tall racks (E01/E18, E15/E16)
                storageRect(898, 160, 62, 175),                               // crates beside rack
                storageRect(1075, 178, 156, 162),                             // crates + small forklift (right)
                storageRect(248, 440, 182, 164),                              // crate cluster (lower left)
                storageRect(440, 515, 116, 86),                               // forklift 2
                storageRect(562, 436, 142, 166),                              // gas cylinder, pallets, shelf
                storageRect(797, 440, 206, 166),                              // shelving (lower middle)
                storageRect(1085, 440, 166, 166),                             // crates (lower right)
                storageRect(222, 668, 203, 70), storageRect(424, 648, 98, 90), // bottom-left pallets & shelf
                storageRect(612, 684, 94, 52),                                // control console
                storageRect(820, 668, 20, 62),                                // post
                storageRect(873, 656, 76, 80),                                // inventory terminals
                storageRect(1030, 662, 48, 76), storageRect(1083, 658, 60, 80), storageRect(1148, 646, 98, 92), // bottom-right
                new Rectangle(JENNY_DESK.x - 2, JENNY_BACK_Y, JENNY_DESK.width + 4, JENNY_DESK.y + JENNY_DESK.height - JENNY_BACK_Y)   // Jenny's desk
        };
        private final Rectangle[] storageRackZones = {storageRect(578, 332, 130, 70), storageRect(783, 332, 130, 70)};
        private final int[] storageRackCenterX = {(int) Math.round(643 * STORAGE_IMG_SCALE), (int) Math.round(846 * STORAGE_IMG_SCALE)};
        private final Rectangle storageTerminalZone = storageRect(850, 610, 125, 50);
        private final Rectangle storageExitZone = storageRect(700, 650, 95, 90);
        private final int storageSpawnX = (int) Math.round(745 * STORAGE_IMG_SCALE) - PLAYER_WIDTH / 2;
        private final int storageSpawnY = STORAGE_IMG_TOP + (int) Math.round(635 * STORAGE_IMG_SCALE) - PLAYER_HEIGHT;

        public ShelterScreen() {
            super("SHELTER_SCREEN");
            mapBgImage = loadImage("/map_bg2.png");                 // new yard art: basketball court, no gate (the gate is drawn by the game)
            if (mapBgImage == null) mapBgImage = loadImage("/map_bg.png");
            interiorBgImage = loadImage("/interior_map.png");
            interiorUpperBgImage = loadImage("/interior_map_upper.png");
            if (interiorUpperBgImage == null) {
                // Not on the classpath (missing file, or the build output is stale): make the no-exit version
                // from the normal ward art instead, so floors 2-3 never show the exit.
                System.err.println("interior_map_upper.png not found on the classpath - building the upper-floor art from interior_map.png");
                interiorUpperBgImage = buildUpperFloorBg(interiorBgImage);
            }
            interiorBg2Image = loadImage("/interior_map_2.png");
            interiorUpperBg2Image = loadImage("/interior_map_upper_2.png");
            storageBgImage = loadImage("/storage_room.png");
            // (the gate is now drawn from GateArt.java; wall_gate_overlay.png is no longer used)
            overseerSheet = trimTransparent(loadImage("/overseer_sprite.png"));
            overseerWalkDown = loadFrames("/overseer_walk_down.png", false);
            overseerWalkUp = loadFrames("/overseer_walk_up.png", false);
            overseerWalkRight = loadFrames("/overseer_walk_side.png", false);
            overseerWalkLeft = loadFrames("/overseer_walk_side.png", true);
            overseerIdleDown = loadFrames("/overseer_idle_down.png", false);
            doctorSheet = trimTransparent(loadImage("/doctor_sprite.png"));
            doctorWalkDown = loadFrames("/doctor_walk_down.png", false);
            doctorWalkUp = loadFrames("/doctor_walk_up.png", false);
            doctorWalkRight = loadFrames("/doctor_walk_side.png", false);
            doctorWalkLeft = loadFrames("/doctor_walk_side.png", true);
            doctorIdleDown = loadFrames("/doctor_idle_down.png", false);
            // Own receptionist art is used if you add it (64x64 frames in a row); otherwise the nurse is recoloured
            receptionistFrames = loadFrames("/receptionist_idle_down.png", false);
            if (receptionistFrames == null && doctorIdleDown != null) receptionistFrames = tintFrames(doctorIdleDown);
            jennyFrames = loadJennyFrames();
            if (jennyFrames == null) jennyFrames = receptionistFrames;
            if (doctorIdleDown != null) {
                serverFramesA = tintFrames(doctorIdleDown, 0.09f);
                serverFramesB = tintFrames(doctorIdleDown, 0.46f);
            }
            guardianSheet = trimTransparent(loadImage("/guardian_sprite.png"));
            guardWalkDown = loadFrames("/guard_walk_down.png", false);
            guardWalkUp = loadFrames("/guard_walk_up.png", false);
            guardWalkRight = loadFrames("/guard_walk_side.png", false);
            guardWalkLeft = loadFrames("/guard_walk_side.png", true);
            guardIdleDown = loadFrames("/guard_idle_down.png", false);
            guardFlashDown = loadFrames("/guard_flash_walk_down.png", false);
            guardFlashUp = loadFrames("/guard_flash_walk_up.png", false);
            guardFlashRight = loadFrames("/guard_flash_walk_side.png", false);
            guardFlashLeft = loadFrames("/guard_flash_walk_side.png", true);
            guardFlashIdleDown = loadFrames("/guard_flash_idle_down.png", false);
            femalePatientSheet = trimTransparent(loadImage("/female_patient.png"));
            malePatientSheet = trimTransparent(loadImage("/male_patient.png"));
            femalePatientWalkDown = loadFrames("/female_patient_walk_down.png", false);
            femalePatientWalkUp = loadFrames("/female_patient_walk_up.png", false);
            femalePatientWalkRight = loadFrames("/female_patient_walk_side.png", false);
            femalePatientWalkLeft = loadFrames("/female_patient_walk_side.png", true);
            femalePatientIdleDown = loadFrames("/female_patient_idle_down.png", false);
            malePatientWalkDown = loadFrames("/male_patient_walk_down.png", false);
            malePatientWalkUp = loadFrames("/male_patient_walk_up.png", false);
            malePatientWalkRight = loadFrames("/male_patient_walk_side.png", false);
            malePatientWalkLeft = loadFrames("/male_patient_walk_side.png", true);
            malePatientIdleDown = loadFrames("/male_patient_idle_down.png", false);
            loadPedestrianSprites();
            supplyTruckSprite = trimTransparent(loadImage("/supply_arrival_truck.png"));
            garbageTruckSprite = trimTransparent(loadImage("/waste_arrival_truck.png"));
            trashSprite = trimTransparent(loadImage("/trash_sprite.png"));
            roadCarSprites = new BufferedImage[] {
                    trimTransparent(loadImage("/road_car_white_suv.png")),
                    flipHorizontally(trimTransparent(loadImage("/road_car_blue.png"))),
                    trimTransparent(loadImage("/road_car_red.png")),
                    trimTransparent(loadImage("/road_car_green_van.png")),
                    flipHorizontally(trimTransparent(loadImage("/road_car_silver.png")))
            };
            nextRoadTrafficSpawn = System.currentTimeMillis() + 300 + roadTrafficRandom.nextInt(900);

            // Day 1 starts small: 3 patients out in the courtyard (2 more arrive through the gate every dawn)
            float[][] startSpots = {{360, 400}, {620, 392}, {820, 408}};
            for (int i = 0; i < START_PATIENTS; i++) {
                patients.add(new PatientData(nextPatientId++, startSpots[i][0], startSpots[i][1], false, 1));
            }

            doctors.add(new DoctorData(300, 430, false, 1)); // was inside a wall
            DoctorData wardTwoDoctor = new DoctorData(400, 450, true, 2); // lobby of ward 2
            wardTwoDoctor.ward = 1;
            doctors.add(wardTwoDoctor);

            // Moved left guard further down into open walkway area (Y=445)
            guards.add(new GuardData(208, 440)); // was inside the lower-building wall
            guards.add(new GuardData(600, 450));
            for (GuardData guard : guards) guard.flashlightAngle = Math.PI / 2; // start pointing down the walkway
            for (int w = 0; w < 2; w++) for (int f = 1; f <= 3; f++) receptionists.add(new ReceptionistData(RECEPTION_X, RECEPTION_Y, f, w));   // one at every front desk
            addJenny();

            // Continue from the last save (if any); closing the window also saves
            boolean continued = loadGame();
            rollDailyGoals();
            if (continued) addNotice("Progress loaded - Day " + day + ".", new Color(132, 214, 165));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (!skipSaveOnExit) saveGame();
            }));

            // While a menu (storage or hire) is open, the keys drive that menu instead of walking / giving orders
            bindKey(KeyEvent.VK_W, e -> {
                if (hirePanelOpen) hirePanelKey(KeyEvent.VK_W);
                else if (storagePanelOpen) storagePanelKey(KeyEvent.VK_W, e.isShiftDown());
                else moveOverseer(0, -1);
            });
            bindKey(KeyEvent.VK_S, e -> {
                if (hirePanelOpen) hirePanelKey(KeyEvent.VK_S);
                else if (storagePanelOpen) storagePanelKey(KeyEvent.VK_S, e.isShiftDown());
                else moveOverseer(0, 1);
            });
            bindKey(KeyEvent.VK_A, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_A, e.isShiftDown()); else moveOverseer(-1, 0); });
            bindKey(KeyEvent.VK_D, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_D, e.isShiftDown()); else moveOverseer(1, 0); });
            bindKey(KeyEvent.VK_UP, e -> {
                if (hirePanelOpen) hirePanelKey(KeyEvent.VK_UP);
                else if (storagePanelOpen) storagePanelKey(KeyEvent.VK_UP, e.isShiftDown());
            });
            bindKey(KeyEvent.VK_DOWN, e -> {
                if (hirePanelOpen) hirePanelKey(KeyEvent.VK_DOWN);
                else if (storagePanelOpen) storagePanelKey(KeyEvent.VK_DOWN, e.isShiftDown());
            });
            bindKey(KeyEvent.VK_LEFT, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_LEFT, e.isShiftDown()); });
            bindKey(KeyEvent.VK_RIGHT, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_RIGHT, e.isShiftDown()); });
            bindKey(KeyEvent.VK_R, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_R, e.isShiftDown()); });
            bindKey(KeyEvent.VK_B, e -> { if (storagePanelOpen) storagePanelKey(KeyEvent.VK_B, e.isShiftDown()); });
            bindKey(KeyEvent.VK_E, e -> {
                if (!interactionKeyDown) {
                    interactionKeyDown = true;
                    interactWithLocation();
                }
            });
            Input.keyboard().onKeyReleased(KeyEvent.VK_E, e -> interactionKeyDown = false);
            for (int k : new int[]{KeyEvent.VK_E, KeyEvent.VK_ENTER, KeyEvent.VK_W, KeyEvent.VK_S, KeyEvent.VK_UP, KeyEvent.VK_DOWN}) {
                Input.keyboard().onKeyReleased(k, e -> talkKeysDown.remove(k));
            }
            // Q = leave the conversation
            Input.keyboard().onKeyPressed(KeyEvent.VK_Q, e -> {
                if (!pauseMenuOpen && talkTarget != null) closeTalk();
            });
            bindKey(KeyEvent.VK_ENTER, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_ENTER); });
            // BACKSPACE = pause menu (resume / save / log out)
            Input.keyboard().onKeyPressed(KeyEvent.VK_BACK_SPACE, e -> {
                if (endScreenOpen || cardOpen()) return;
                if (pauseMenuOpen) closePauseMenu();
                else openPauseMenu();
            });
            // ESC = close a panel, otherwise step back out of the building
            Input.keyboard().onKeyPressed(KeyEvent.VK_M, e -> toggleMute());
            Input.keyboard().onKeyPressed(KeyEvent.VK_P, e -> togglePhotoMode());
            Input.keyboard().onKeyPressed(KeyEvent.VK_C, e -> takePhoto());
            Input.keyboard().onKeyPressed(KeyEvent.VK_SPACE, e -> { if (cardOpen() && !endScreenOpen && !pauseMenuOpen) cardKey(KeyEvent.VK_SPACE); });
            Input.keyboard().onKeyPressed(KeyEvent.VK_ESCAPE, e -> {
                if (endScreenOpen || cardOpen()) return;
                if (pauseMenuOpen) {
                    if (pauseSettingsOpen) pauseSettingsOpen = false;     // ESC steps back out of the volume page first
                    else closePauseMenu();
                }
                else if (talkTarget != null) closeTalk();
                else if (hirePanelOpen) hirePanelOpen = false;
                else if (storagePanelOpen) storagePanelOpen = false;
                else exitBuilding();
            });
            bindKey(KeyEvent.VK_1, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_1); else assignTaskToNearestStaff(1); });
            bindKey(KeyEvent.VK_2, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_2); else assignTaskToNearestStaff(2); });
            bindKey(KeyEvent.VK_3, e -> { if (!hirePanelOpen) assignTaskToNearestStaff(3); });
            bindKey(KeyEvent.VK_4, e -> { if (!hirePanelOpen) openCallMenu(); });
            bindKey(KeyEvent.VK_PERIOD, e -> { if (demoMode && !hirePanelOpen && !storagePanelOpen) demoNextScene(); });
            bindKey(KeyEvent.VK_N, e -> { minimapOn = !minimapOn; tutZoomPressed = true; });
            bindKey(KeyEvent.VK_F, e -> { if (!hirePanelOpen && !storagePanelOpen) useTool(); });
            bindKey(KeyEvent.VK_5, e -> { if (!hirePanelOpen) orderPatientsBackToRooms(); });
            // H toggles the hire panel once per physical press: OS key-repeat fires onKeyPressed over and over while held, which made the panel flicker.
            bindKey(KeyEvent.VK_H, e -> { if (!hKeyHeld) { hKeyHeld = true; toggleHirePanel(); } });
            Input.keyboard().onKeyReleased(KeyEvent.VK_H, e -> hKeyHeld = false);
            bindKey(KeyEvent.VK_T, e -> skipTutorial());
            bindKey(KeyEvent.VK_I, e -> isolateNearestSick());
            bindKey(KeyEvent.VK_K, e -> buyMasks());
            bindKey(KeyEvent.VK_MINUS, e -> { if (!hirePanelOpen && !storagePanelOpen) skipDaylight(); });
            Input.keyboard().onKeyPressed(KeyEvent.VK_F11, e -> {
                if (!displayModeKeyDown) {
                    displayModeKeyDown = true;
                    toggleDisplayMode();
                }
            });
            Input.keyboard().onKeyReleased(KeyEvent.VK_F11, e -> displayModeKeyDown = false);
            Game.loop().attach(this::updateGameLoop);
        }

        /** Binds a key; while the pause menu is open every key goes to the menu instead. */
        private void bindKey(int keyCode, java.util.function.Consumer<KeyEvent> action) {
            Input.keyboard().onKeyPressed(keyCode, e -> {
                if (endScreenOpen) endScreenKey(keyCode);
                else if (cardOpen()) cardKey(keyCode);
                else if (pauseMenuOpen) pauseMenuKey(keyCode);
                else if (callMenuOpen) callMenuKey(keyCode);
                else if (talkTarget != null) talkMenuKey(keyCode);
                else action.accept(e);
            });
        }

        private void openPauseMenu() {
            if (transitionActive() || cardOpen()) return;
            callMenuOpen = false;
            pauseMenuOpen = true;
            pauseSettingsOpen = false;
            pauseMenuRow = 0;
            pauseConfirmErase = false;
            pauseMessage = "";
            pauseStartMillis = System.currentTimeMillis();
        }

        private void closePauseMenu() {
            if (!pauseMenuOpen) return;
            shiftTimers(System.currentTimeMillis() - pauseStartMillis);   // the game was frozen: nothing "happened" meanwhile
            pauseMenuOpen = false;
            pauseSettingsOpen = false;
            pauseConfirmErase = false;
        }

        /** Pushes every running timer forward by the time spent paused. */
        private void shiftTimers(long ms) {
            if (ms <= 0) return;
            lastTickTime += ms;
            nextRoadTrafficSpawn += ms;
            nextPedestrianSpawn += ms;
            tutorialStepStartMillis += ms;
            demoLastMillis += ms;
            lastAutosaveMillis += ms;
            nextWeatherChangeMillis += ms;
            nextPuddleMillis += ms;
            nextLeafMillis += ms;
            if (rainEndedMillis > 0L) rainEndedMillis += ms;
            lastWeatherUpdateNanos = System.nanoTime();
            for (Puddle pd : puddles) pd.bornMillis += ms;
            for (PatientData p : patients) {
                p.nextEscapeMillis += ms;
                if (p.chatCooldownUntil != 0L) p.chatCooldownUntil += ms;
                p.lastGuardCallMillis += ms;
                p.playUntilMillis += ms;
                p.playStartMillis += ms;
                p.nextPlayMillis += ms;
                p.slipCooldownMillis += ms;
            }
            lastRoadTrafficUpdateNanos = System.nanoTime();
            lastPedestrianUpdateNanos = System.nanoTime();
            for (Notice n : notices) n.expireMillis += ms;
            for (PatientData p : patients) {
                p.needTimer += ms;
                p.roamTimer += ms;
                if (p.nav.holdUntilMillis > 0) p.nav.holdUntilMillis += ms;
            }
            for (DoctorData d : doctors) {
                d.roamTimer += ms;
                d.calledStartMillis += ms;
                d.calledUntilMillis += ms;
                if (d.treatStartMillis != 0L) d.treatStartMillis += ms;
                if (d.waitStartMillis != 0L) d.waitStartMillis += ms;
                if (d.nav.holdUntilMillis > 0) d.nav.holdUntilMillis += ms;
            }
            for (GuardData g : guards) {
                g.roamTimer += ms;
                g.indoorUntilMillis += ms;
                g.doorPhaseStart += ms;
                g.calledUntilMillis += ms;
                if (g.inStorage) g.storageStartMillis += ms;
                if (g.nav.holdUntilMillis > 0) g.nav.holdUntilMillis += ms;
            }
        }

        private void pauseMenuKey(int keyCode) {
            long now = System.currentTimeMillis();
            if (now - pauseLastKeyMillis < 110) return;
            pauseLastKeyMillis = now;
            if (pauseSettingsOpen) {
                pauseSettingsKey(keyCode);
                return;
            }
            int rows = PAUSE_ITEMS.length;
            switch (keyCode) {
                case KeyEvent.VK_W:
                case KeyEvent.VK_UP:
                    pauseMenuRow = (pauseMenuRow - 1 + rows) % rows;
                    pauseConfirmErase = false;
                    break;
                case KeyEvent.VK_S:
                case KeyEvent.VK_DOWN:
                    pauseMenuRow = (pauseMenuRow + 1) % rows;
                    pauseConfirmErase = false;
                    break;
                case KeyEvent.VK_E:
                case KeyEvent.VK_ENTER:
                    pauseMenuSelect();
                    break;
                default:
                    break;
            }
        }

        /** The volume page of the pause menu: W/S pick a row, A/D change it. */
        private void pauseSettingsKey(int keyCode) {
            switch (keyCode) {
                case KeyEvent.VK_W:
                case KeyEvent.VK_UP:
                    pauseSetRow = (pauseSetRow + 3) % 4;
                    break;
                case KeyEvent.VK_S:
                case KeyEvent.VK_DOWN:
                    pauseSetRow = (pauseSetRow + 1) % 4;
                    break;
                case KeyEvent.VK_A:
                case KeyEvent.VK_LEFT:
                    adjustSetting(-1);
                    break;
                case KeyEvent.VK_D:
                case KeyEvent.VK_RIGHT:
                    adjustSetting(1);
                    break;
                case KeyEvent.VK_E:
                case KeyEvent.VK_ENTER:
                    if (pauseSetRow == 2) toggleMute();
                    else if (pauseSetRow == 3) pauseSettingsOpen = false;
                    break;
                default:
                    break;
            }
        }

        private void adjustSetting(int dir) {
            if (pauseSetRow == 0) {
                Settings.music = Settings.clamp(Settings.music + dir * 0.05f);
                Music.refreshVolume();
                Settings.save();
            } else if (pauseSetRow == 1) {
                Settings.sfx = Settings.clamp(Settings.sfx + dir * 0.05f);
                Settings.save();
                Settings.beep();
            } else if (pauseSetRow == 2) {
                toggleMute();
            }
        }

        private void toggleMute() {
            soundOn = !soundOn;
            Settings.muted = !soundOn;
            Music.setMuted(!soundOn);
            Settings.save();
            currentEvent = soundOn ? "Sound on  (M to mute)." : "Sound muted  (M to unmute).";
        }

        private void pauseMenuSelect() {
            switch (pauseMenuRow) {
                case 0:
                    closePauseMenu();
                    break;
                case 1:
                    pauseMessage = saveGame() ? (demoMode ? "Demo mode - nothing is saved." : "Progress saved.") : "Could not write the save file!";
                    break;
                case 2:
                    pauseSettingsOpen = true;
                    pauseSetRow = 0;
                    break;
                case 3:
                    if (saveGame()) {
                        goToMainMenu();
                    } else {
                        pauseMessage = "Could not write the save file - not leaving.";
                    }
                    break;
                default:
                    break;
            }
        }

        /** Back to the title screen (MyGameScreen). The shelter stays frozen behind the pause menu until it is shown again. */
        private void goToMainMenu() {
            try {
                for (Object screen : Game.screens().getAll()) {
                    if (screen instanceof MyGameScreen) {
                        Game.screens().display(((MyGameScreen) screen).getName());
                        return;
                    }
                }
            } catch (Throwable t) {
                // fall through
            }
            pauseMessage = "Main menu screen not found.";
        }

        /** Coming back from the main menu: leave the pause menu so the shelter carries on where it stopped. */
        @Override
        public void prepare() {
            super.prepare();
            if (pauseMenuOpen) closePauseMenu();
        }

        private void exitGame() {
            try {
                Game.exit();
            } catch (Throwable t) {
                System.exit(0);
            }
        }

        private void skipDaylight() {
            if (!isNight()) {
                secondsRemaining = DAY_DURATION_SECONDS - (int) FULL_NIGHT_SECONDS;
                lastTickTime = System.currentTimeMillis();
                currentEvent = "Night has fallen. Guards and passing cars have switched on their lights.";
            }
        }

        private void toggleDisplayMode() {
            var graphics = Game.config().graphics();
            graphics.setDisplayMode(graphics.getDisplayMode() == DisplayMode.FULLSCREEN
                    ? DisplayMode.WINDOWED : DisplayMode.FULLSCREEN);
        }

        private BufferedImage loadImage(String path) {
            try (InputStream is = getClass().getResourceAsStream(path)) {
                if (is != null) {
                    BufferedImage image = ImageIO.read(is);
                    if (image != null) return image;
                }
            } catch (Exception ignored) {}
            return null;
        }

        private BufferedImage trimTransparent(BufferedImage image) {
            if (image == null) return null;
            int minX = image.getWidth(), minY = image.getHeight(), maxX = -1, maxY = -1;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if ((image.getRGB(x, y) >>> 24) > 16) {
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            if (maxX < minX || maxY < minY) return image;
            return image.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
        }

        private BufferedImage flipHorizontally(BufferedImage image) {
            if (image == null) return null;
            BufferedImage flipped = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = flipped.createGraphics();
            graphics.drawImage(image, image.getWidth(), 0, -image.getWidth(), image.getHeight(), null);
            graphics.dispose();
            return flipped;
        }

        /**
         * Paints the exit sign, console, door and the yellow path out of the ward art by copying clean floor
         * tiles over them. Rectangles are in the 1024x534 artwork's pixels and scale to whatever size the image is.
         */
        private BufferedImage buildUpperFloorBg(BufferedImage base) {
            if (base == null) return null;
            // {x0, y0, x1, y1, copy-from x offset, copy-from y offset}
            int[][] patches = {
                    {503, 267, 522, 286, -34, 0}, {503, 298, 522, 317, -189, 17}, {503, 326, 522, 345, 51, 17},
                    {503, 353, 522, 372, 34, 0}, {503, 380, 522, 399, 34, 0}, {503, 408, 522, 427, 34, 0},
                    {503, 435, 522, 454, -206, 0}, {418, 470, 592, 534, 206, 0}};
            double sx = base.getWidth() / 1024.0, sy = base.getHeight() / 534.0;
            BufferedImage out = new BufferedImage(base.getWidth(), base.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D og = out.createGraphics();
            og.drawImage(base, 0, 0, null);
            for (int[] pt : patches) {
                int x0 = (int) Math.round(pt[0] * sx), y0 = (int) Math.round(pt[1] * sy);
                int x1 = Math.min(base.getWidth(), (int) Math.round(pt[2] * sx));
                int y1 = Math.min(base.getHeight(), (int) Math.round(pt[3] * sy));
                int fromX = x0 + (int) Math.round(pt[4] * sx), fromY = y0 + (int) Math.round(pt[5] * sy);
                int w = x1 - x0, h = y1 - y0;
                if (w <= 0 || h <= 0 || fromX < 0 || fromY < 0 || fromX + w > base.getWidth() || fromY + h > base.getHeight()) continue;
                og.drawImage(base.getSubimage(fromX, fromY, w, h), x0, y0, null);
            }
            og.dispose();
            return out;
        }

        // ---------- WEATHER, PUDDLES, FALLING LEAVES + CLEANING TOOLS ----------
        private static final int WEATHER_CLEAR = 0, WEATHER_RAIN = 1;
        private static final int TOOL_NONE = 0, TOOL_MOP = 1, TOOL_BROOM = 2;
        private static final String[] TOOL_NAMES = {"", "MOP", "BROOM"};
        private static final int MAX_PUDDLES = 10, MAX_LEAF_PILES = 12, MAX_FALLING_LEAVES = 14;
        private static final float TOOL_REACH = 62f;
        private static final long TOOL_COOLDOWN_MILLIS = 380L;
        private static final long PUDDLE_DRY_MILLIS = 150_000L;
        // tool stands out in the yard, right next to the waste yard / trash place (feet position): walk up and press E to pick the tool up / put it back
        private static final float[][] TOOL_STANDS = {{894f, 458f}, {924f, 458f}};
        private static final int RAIN_DROPS = 150;
        private static final Color[] LEAF_COLORS = {new Color(214, 120, 40), new Color(190, 60, 40),
                new Color(222, 176, 52), new Color(150, 98, 46), new Color(120, 150, 52)};

        private static class Puddle { float x, y; int w, h; long bornMillis; float seed; }
        private static class FallingLeaf { float landX, landY, z, fallSpeed, phase, swayAmp; int color; }
        private static class LeafPile { float x, y; int count; long seed; }
        private final List<Puddle> puddles = new CopyOnWriteArrayList<>();
        private final List<FallingLeaf> fallingLeaves = new CopyOnWriteArrayList<>();
        private final List<LeafPile> leafPiles = new CopyOnWriteArrayList<>();
        private final Random weatherRandom = new Random();
        private int weather = WEATHER_CLEAR;
        private float rainIntensity = 0f;
        private long nextWeatherChangeMillis = System.currentTimeMillis() + 75_000L;
        private long rainEndedMillis = 0L;
        private long nextPuddleMillis = 0L;
        private long nextLeafMillis = System.currentTimeMillis() + 4000L;
        private long lastWeatherUpdateNanos = System.nanoTime();
        private boolean rainHintShown = false, leafHintShown = false;
        private int overseerTool = TOOL_NONE;
        private long toolSwingStartMillis = 0L, lastToolUseMillis = 0L;
        private final float[] rainX = new float[RAIN_DROPS], rainY = new float[RAIN_DROPS], rainSpeed = new float[RAIN_DROPS];
        private boolean rainSeeded = false;

        private void updateWeather() {
            long nowNanos = System.nanoTime();
            float dt = Math.max(0f, Math.min(0.25f, (nowNanos - lastWeatherUpdateNanos) / 1_000_000_000f));
            lastWeatherUpdateNanos = nowNanos;
            long now = System.currentTimeMillis();

            if (now >= nextWeatherChangeMillis) {
                if (weather == WEATHER_CLEAR) {
                    weather = WEATHER_RAIN;
                    nextWeatherChangeMillis = now + 50_000L + weatherRandom.nextInt(45_000);
                    nextPuddleMillis = now + 1500L;
                    String msg = rainHintShown ? "It's starting to rain - expect puddles in the yard."
                            : "It's starting to rain! Puddles will form in the yard - take the MOP from its stand (E), then press F to mop.";
                    rainHintShown = true;
                    currentEvent = msg;
                    addNotice(msg, new Color(105, 186, 225));
                } else {
                    weather = WEATHER_CLEAR;
                    rainEndedMillis = now;
                    nextWeatherChangeMillis = now + 100_000L + weatherRandom.nextInt(90_000);
                    String msg = puddles.isEmpty() ? "The rain has stopped."
                            : "The rain has stopped. Mop up the puddles before somebody slips!";
                    currentEvent = msg;
                    addNotice(msg, new Color(132, 207, 228));
                }
            }
            float target = weather == WEATHER_RAIN ? 1f : 0f;
            rainIntensity += (target - rainIntensity) * Math.min(1f, dt * 0.7f);
            if (target == 0f && rainIntensity < 0.01f) rainIntensity = 0f;
            if (rainIntensity > 0.02f) moveRain(dt);
            if (weather == WEATHER_RAIN && rainIntensity > 0.5f && now >= nextPuddleMillis) {
                nextPuddleMillis = now + 1600L + weatherRandom.nextInt(2400);
                spawnPuddle(now);
            }
            if (weather == WEATHER_CLEAR && rainEndedMillis > 0L && now - rainEndedMillis > PUDDLE_DRY_MILLIS) puddles.clear();

            if (weather == WEATHER_CLEAR && now >= nextLeafMillis && fallingLeaves.size() < MAX_FALLING_LEAVES) {
                nextLeafMillis = now + 2500L + weatherRandom.nextInt(4500);
                spawnLeaf();
            }
            for (FallingLeaf l : fallingLeaves) {
                l.z -= l.fallSpeed * dt;
                l.phase += dt * 2.6f;
                if (l.z <= 0f) {
                    fallingLeaves.remove(l);
                    landLeaf(l);
                }
            }
        }

        private void moveRain(float dt) {
            if (!rainSeeded) {
                for (int i = 0; i < RAIN_DROPS; i++) {
                    rainX[i] = weatherRandom.nextFloat() * (WORLD_WIDTH + 120);
                    rainY[i] = weatherRandom.nextFloat() * WORLD_HEIGHT;
                    rainSpeed[i] = 520f + weatherRandom.nextFloat() * 260f;
                }
                rainSeeded = true;
            }
            for (int i = 0; i < RAIN_DROPS; i++) {
                rainY[i] += rainSpeed[i] * dt;
                rainX[i] -= 60f * dt;
                if (rainY[i] > WORLD_HEIGHT + 12) {
                    rainY[i] = -weatherRandom.nextFloat() * 60f;
                    rainX[i] = weatherRandom.nextFloat() * (WORLD_WIDTH + 120);
                }
            }
        }

        /** True when a puddle / leaf pile centred here (feet position) would sit on open ground. */
        private boolean groundSpotFree(float px, float py) {
            if (outdoorCollides(px - 13, py - 26) || outdoorCollides(px - 25, py - 26) || outdoorCollides(px - 1, py - 26)) return false;
            for (float[] stand : TOOL_STANDS) {
                if (Math.abs(px - stand[0]) < 40 && Math.abs(py - stand[1]) < 30) return false;
            }
            return true;
        }

        private void spawnPuddle(long now) {
            if (puddles.size() >= MAX_PUDDLES) return;
            for (int tries = 0; tries < 20; tries++) {
                float px = 150 + weatherRandom.nextInt(930);
                float py = 340 + weatherRandom.nextInt(125);
                if (!groundSpotFree(px, py)) continue;
                boolean tooClose = false;
                for (Puddle o : puddles) if (Math.abs(o.x - px) < 50 && Math.abs(o.y - py) < 22) tooClose = true;
                if (tooClose) continue;
                Puddle p = new Puddle();
                p.x = px;
                p.y = py;
                p.w = 34 + weatherRandom.nextInt(22);
                p.h = 14 + weatherRandom.nextInt(8);
                p.bornMillis = now;
                p.seed = weatherRandom.nextFloat();
                puddles.add(p);
                return;
            }
        }

        private void spawnLeaf() {
            for (int tries = 0; tries < 20; tries++) {
                float lx = 140 + weatherRandom.nextInt(940);
                float ly = weatherRandom.nextFloat() < 0.65f ? 335 + weatherRandom.nextInt(130) : 100 + weatherRandom.nextInt(365);
                if (!groundSpotFree(lx, ly)) continue;
                FallingLeaf l = new FallingLeaf();
                l.landX = lx;
                l.landY = ly;
                l.z = 120f + weatherRandom.nextInt(70);
                l.fallSpeed = 24f + weatherRandom.nextInt(18);
                l.phase = weatherRandom.nextFloat() * 6.28f;
                l.swayAmp = 10f + weatherRandom.nextInt(12);
                l.color = weatherRandom.nextInt(LEAF_COLORS.length);
                fallingLeaves.add(l);
                return;
            }
        }

        private void landLeaf(FallingLeaf l) {
            for (LeafPile pile : leafPiles) {
                if (Math.hypot(pile.x - l.landX, (pile.y - l.landY) * 1.8) < 24) {
                    pile.count = Math.min(8, pile.count + 1);
                    return;
                }
            }
            if (leafPiles.size() >= MAX_LEAF_PILES) return;
            LeafPile pile = new LeafPile();
            pile.x = l.landX;
            pile.y = l.landY;
            pile.count = 1;
            pile.seed = weatherRandom.nextLong();
            leafPiles.add(pile);
            if (!leafHintShown && leafPiles.size() >= 2) {
                leafHintShown = true;
                String msg = "Leaves are piling up in the yard - take the BROOM from its stand (E), then press F to sweep.";
                currentEvent = msg;
                addNotice(msg, new Color(222, 176, 52));
            }
        }

        private int nearbyToolStand(Rectangle bounds) {
            int best = -1;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < TOOL_STANDS.length; i++) {
                Rectangle zone = new Rectangle((int) TOOL_STANDS[i][0] - 34, (int) TOOL_STANDS[i][1] - 40, 68, 54);
                if (!bounds.intersects(zone)) continue;
                double d = Math.abs(bounds.getCenterX() - TOOL_STANDS[i][0]);      // the stands are close together: pick the nearest one
                if (d < bestDist) { bestDist = d; best = i; }
            }
            return best;
        }

        private void toggleTool(int tool) {
            String name = TOOL_NAMES[tool].toLowerCase();
            if (overseerTool == tool) {
                overseerTool = TOOL_NONE;
                currentEvent = "Put the " + name + " back on its stand.";
            } else {
                overseerTool = tool;
                currentEvent = "Picked up the " + name + ". Press F next to "
                        + (tool == TOOL_MOP ? "a puddle to mop it up." : "a leaf pile to sweep it away.");
            }
        }

        /** True when the held tool has something to clean within reach. */
        private boolean toolTargetNear() {
            if (insideBuilding != null || overseerTool == TOOL_NONE) return false;
            double cx = overseerX + PLAYER_WIDTH / 2.0, cy = overseerY + PLAYER_HEIGHT;
            if (overseerTool == TOOL_MOP) {
                for (Puddle p : puddles) if (Math.hypot(p.x - cx, (p.y - cy) * 1.5) <= TOOL_REACH + p.w / 4.0) return true;
            } else {
                for (LeafPile lp : leafPiles) if (Math.hypot(lp.x - cx, (lp.y - cy) * 1.5) <= TOOL_REACH) return true;
            }
            return false;
        }

        /** F: swing the mop / broom at whatever is within reach. */
        private void useTool() {
            if (transitionActive() || cardOpen()) return;
            if (insideBuilding != null) {
                currentEvent = overseerTool == TOOL_NONE ? "Your hands are empty." : "Mops and brooms are for the yard - take it outside.";
                return;
            }
            if (overseerTool == TOOL_NONE) {
                int st = nearbyToolStand(actorBoundsAt(overseerX, overseerY));
                if (st >= 0) {                      // F next to a stand also picks the tool up
                    toggleTool(st + 1);
                    return;
                }
                currentEvent = "Your hands are empty. Take the mop or the broom from the stands in the yard (E).";
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastToolUseMillis < TOOL_COOLDOWN_MILLIS) return;
            lastToolUseMillis = now;
            toolSwingStartMillis = now;
            double cx = overseerX + PLAYER_WIDTH / 2.0, cy = overseerY + PLAYER_HEIGHT;
            int n = 0;
            if (overseerTool == TOOL_MOP) {
                for (Puddle p : puddles) {
                    if (Math.hypot(p.x - cx, (p.y - cy) * 1.5) <= TOOL_REACH + p.w / 4.0) {
                        puddles.remove(p);
                        n++;
                    }
                }
                if (n > 0) {
                    dayMopped += n;
                    checkDailyGoals();
                    score += 5 * n;
                    currentEvent = "Mopped up " + n + " puddle" + (n == 1 ? "" : "s") + "!  +" + (8 * n);
                } else {
                    currentEvent = "Nothing to mop here - walk up to a puddle first.";
                }
            } else {
                int leaves = 0;
                for (LeafPile lp : leafPiles) {
                    if (Math.hypot(lp.x - cx, (lp.y - cy) * 1.5) <= TOOL_REACH) {
                        leafPiles.remove(lp);
                        n++;
                        leaves += lp.count;
                    }
                }
                if (n > 0) {
                    daySwept += n;
                    checkDailyGoals();
                    score += 2 * leaves;
                    currentEvent = "Swept up " + leaves + " leaves!  +" + (3 * leaves);
                } else {
                    currentEvent = "Nothing to sweep here - walk up to a leaf pile first.";
                }
            }
        }

        private void checkPuddleSlip(PatientData p, long nowMs) {
            if (nowMs < p.slipCooldownMillis) return;
            double fx = p.posX + PLAYER_WIDTH / 2.0, fy = p.currentY + PLAYER_HEIGHT;
            for (Puddle pd : puddles) {
                if (Math.abs(pd.x - fx) <= pd.w / 2.0 && Math.abs(pd.y - fy) <= pd.h / 2.0 + 3) {
                    p.slipCooldownMillis = nowMs + 25_000L;
                    p.hp = Math.max(1f, p.hp - 4f);
                    addNotice(nameOf(p) + " slipped on a puddle!  -4 HP", new Color(240, 150, 110));
                    return;
                }
            }
        }

        // ----- drawing -----
        private void drawLeaf(Graphics2D g, double x, double y, double rot, Color c) {
            Graphics2D t = (Graphics2D) g.create();
            t.translate(x, y);
            t.rotate(rot);
            t.setColor(c);
            t.fill(new Ellipse2D.Double(-5, -2.5, 10, 5));
            t.setColor(c.darker());
            t.drawLine(-5, 0, 5, 0);
            t.dispose();
        }

        private void renderGroundMess(Graphics2D g) {
            long now = System.currentTimeMillis();
            float dry = (weather == WEATHER_CLEAR && rainEndedMillis > 0L)
                    ? Math.max(0f, 1f - (now - rainEndedMillis) / (float) PUDDLE_DRY_MILLIS) : 1f;
            for (Puddle p : puddles) {
                float grow = Math.min(1f, (now - p.bornMillis) / 6000f);
                float scale = (0.35f + 0.65f * grow) * (0.55f + 0.45f * dry);
                int w = Math.max(6, Math.round(p.w * scale)), h = Math.max(3, Math.round(p.h * scale));
                int x = Math.round(p.x - w / 2f), y = Math.round(p.y - h / 2f);
                g.setColor(new Color(40, 70, 105, 120));
                g.fillOval(x, y, w, h);
                g.setColor(new Color(110, 160, 205, 150));
                g.fillOval(x + 2, y + 1, Math.max(2, w - 4), Math.max(2, h - 3));
                g.setColor(new Color(220, 238, 255, 110));
                g.fillOval(x + w / 4, y + h / 5, Math.max(2, w / 3), Math.max(2, h / 4));
                if (overseerTool == TOOL_MOP) {
                    g.setColor(new Color(255, 240, 150, 120 + (int) (60 * Math.sin(now / 200.0))));
                    g.drawOval(x - 3, y - 3, w + 6, h + 6);
                }
                if (weather == WEATHER_RAIN) {
                    double ph = ((now + (long) (p.seed * 1000)) % 900L) / 900.0;
                    int rw = (int) (w * 0.6 * ph) + 3, rh = Math.max(2, (int) (h * 0.6 * ph) + 1);
                    g.setColor(new Color(235, 245, 255, (int) (150 * (1 - ph))));
                    g.drawOval(Math.round(p.x) - rw / 2, Math.round(p.y) - rh / 2, rw, rh);
                }
            }
            for (LeafPile lp : leafPiles) {
                Random r = new Random(lp.seed);
                if (overseerTool == TOOL_BROOM) {
                    g.setColor(new Color(255, 240, 150, 120 + (int) (60 * Math.sin(now / 200.0))));
                    g.drawOval(Math.round(lp.x) - 18, Math.round(lp.y) - 9, 36, 18);
                }
                for (int i = 0; i < lp.count; i++) {
                    double ox = (r.nextDouble() - 0.5) * 22, oy = (r.nextDouble() - 0.5) * 9;
                    double rot = r.nextDouble() * Math.PI;
                    drawLeaf(g, lp.x + ox, lp.y + oy, rot, LEAF_COLORS[r.nextInt(LEAF_COLORS.length)]);
                }
            }
        }

        private void renderFallingLeaves(Graphics2D g) {
            for (FallingLeaf l : fallingLeaves) {
                float k = Math.min(1f, l.z / 140f);
                double sx = l.landX + Math.sin(l.phase) * l.swayAmp * k;
                double sy = l.landY - l.z;
                drawLeaf(g, sx, sy, l.phase * 1.3, LEAF_COLORS[l.color]);
            }
        }

        private void renderRain(Graphics2D g) {
            if (rainIntensity <= 0.02f) return;
            g.setColor(new Color(35, 50, 75, Math.round(70 * rainIntensity)));
            g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            int n = (int) (RAIN_DROPS * rainIntensity);
            g.setColor(new Color(200, 220, 245, 120));
            for (int i = 0; i < n; i++) {
                int x = Math.round(rainX[i]), y = Math.round(rainY[i]);
                g.drawLine(x, y, x + 2, y - 11);
            }
        }

        /** Handle goes up from the origin; the head (mop strands / broom bristles) sits at the origin. Drawn pixel-style: dark outline, muted colours. */
        private void drawToolShape(Graphics2D t, int tool) {
            Color outline = new Color(24, 20, 18);
            // wooden handle: outline, body, highlight, worn tip
            t.setStroke(new BasicStroke(4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            t.setColor(outline);
            t.drawLine(0, -3, 0, -43);
            t.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            t.setColor(new Color(122, 92, 62));
            t.drawLine(0, -3, 0, -42);
            t.setStroke(new BasicStroke(1f));
            t.setColor(new Color(168, 136, 96));
            t.drawLine(-1, -6, -1, -40);
            t.setColor(new Color(86, 62, 42));
            t.drawLine(1, -6, 1, -40);
            if (tool == TOOL_MOP) {
                // metal clamp
                t.setColor(outline);
                t.fillRect(-6, -10, 12, 6);
                t.setColor(new Color(132, 140, 146));
                t.fillRect(-5, -9, 10, 4);
                t.setColor(new Color(176, 184, 188));
                t.fillRect(-5, -9, 10, 1);
                // string strands, uneven and slightly tangled
                int[] lens = {8, 10, 9, 12, 10, 13, 11, 12, 9, 11, 8, 10, 7};
                for (int i = 0; i < lens.length; i++) {
                    int sx = -6 + i;
                    int bend = (i % 3 == 0) ? 1 : (i % 3 == 1 ? 0 : -1);
                    t.setColor(i % 2 == 0 ? new Color(172, 174, 166) : new Color(208, 208, 198));
                    t.drawLine(sx, -4, sx + bend, -4 + lens[i]);
                }
                t.setColor(outline);
                t.drawLine(-7, -4, -7, 7);
                t.drawLine(7, -4, 7, 7);
                t.setColor(new Color(120, 126, 124, 150));
                t.fillRect(-6, 5, 12, 2);                              // damp, darker ends
            } else {
                // wire binding and ferrule
                t.setColor(outline);
                t.fillRect(-4, -12, 8, 6);
                t.setColor(new Color(112, 116, 120));
                t.fillRect(-3, -11, 6, 4);
                // straw bundle, wider at the bottom with a ragged cut
                t.setColor(outline);
                t.fillPolygon(new int[]{-4, 4, 10, 8, 5, 3, 0, -3, -6, -9, -10}, new int[]{-6, -6, 10, 14, 11, 15, 12, 15, 11, 14, 10}, 11);
                t.setColor(new Color(196, 160, 82));
                t.fillPolygon(new int[]{-3, 3, 8, 7, 4, 2, 0, -2, -5, -8, -9}, new int[]{-6, -6, 9, 12, 10, 13, 11, 13, 10, 12, 9}, 11);
                t.setColor(new Color(148, 112, 54));
                for (int i = -6; i <= 6; i += 3) t.drawLine(i / 2, -4, i, 11);
                t.setColor(new Color(226, 196, 120));
                t.drawLine(-2, -5, -6, 9);
                t.setColor(new Color(112, 116, 120));
                t.fillRect(-5, 1, 10, 1);                              // second wire
            }
        }

        // ---------- waste yard (brick enclosure round the rubbish pile) ----------
        private void brickFace(Graphics2D g, int x, int y, int w, int h) {
            g.setColor(new Color(20, 22, 30));
            g.fillRect(x - 1, y - 1, w + 2, h + 2);
            g.setColor(new Color(92, 96, 112));
            g.fillRect(x, y, w, h);
            g.setColor(new Color(66, 70, 86));
            for (int row = 0; row * 6 < h; row++) {
                g.drawLine(x, y + row * 6 + 5, x + w - 1, y + row * 6 + 5);
                for (int bx = x + (row % 2) * 6; bx < x + w; bx += 12) g.drawLine(bx, y + row * 6, bx, y + row * 6 + 5);
            }
            g.setColor(new Color(124, 130, 150));
            g.fillRect(x, y, w, 3);                                          // coping stones catch the light
        }

        /** Back wall, side walls, slab, hazard sign and dumpster: drawn behind the pile and the people. */
        private void renderWasteYardBack(Graphics2D g) {
            int x0 = WY_X, w = WY_W, x1 = x0 + w;
            g.setColor(new Color(54, 58, 66, 235));
            g.fillRect(x0 + 8, 402, w - 16, 74);                              // concrete slab
            g.setColor(new Color(36, 40, 34, 90));
            g.fillOval(x0 + 30, 440, 40, 18);                                 // old stain
            brickFace(g, x0, 376, w, 24);                                     // back wall
            brickFace(g, x0, 376, 8, 30);                                     // left wall, upper part (the gap is below it)
            brickFace(g, x1 - 8, 376, 8, 100);                                // right wall
            // biohazard plate
            int bx = x0 + 43;
            g.setColor(new Color(20, 18, 14));
            g.fillRoundRect(bx, 381, 20, 15, 4, 4);
            g.setColor(new Color(238, 196, 52));
            g.fillRoundRect(bx + 1, 382, 18, 13, 3, 3);
            g.setColor(new Color(30, 26, 14));
            g.fillOval(bx + 7, 386, 5, 5);
            for (int k = 0; k < 3; k++) {
                double ang = Math.toRadians(90 + k * 120);
                g.fillOval((int) (bx + 9 + Math.cos(ang) * 4) - 1, (int) (387 - Math.sin(ang) * 4) - 1, 4, 4);
            }
            // green dumpster in the back-right corner
            int dx = x1 - 38;
            g.setColor(new Color(16, 22, 18));
            g.fillRect(dx, 404, 30, 22);
            g.setColor(new Color(52, 96, 70));
            g.fillRect(dx + 1, 410, 28, 15);
            g.setColor(new Color(34, 64, 48));
            g.fillRect(dx + 1, 419, 28, 6);
            g.setColor(new Color(76, 130, 96));
            g.fillRect(dx, 404, 30, 7);                                        // lid
            g.setColor(new Color(24, 44, 32));
            g.fillRect(dx, 410, 30, 1);
            g.fillRect(dx + 5, 425, 4, 3);
            g.fillRect(dx + 21, 425, 4, 3);                                    // wheels
        }

        /** Front wall, the lower left wall, pillars and open gate leaves at the west gap, and flies over the pile. */
        private void renderWasteYardFront(Graphics2D g) {
            int x0 = WY_X, w = WY_W;
            brickFace(g, x0, 462, w, 14);                                     // front wall (against the compound wall)
            brickFace(g, x0, 446, 8, 30);                                     // left wall, lower part
            for (int py : new int[]{394, 446}) {                              // pillars either side of the gap
                g.setColor(new Color(20, 22, 30));
                g.fillRect(x0 - 3, py - 1, 14, 14);
                g.setColor(new Color(104, 108, 126));
                g.fillRect(x0 - 2, py, 12, 12);
                g.setColor(new Color(134, 140, 160));
                g.fillRect(x0 - 2, py, 12, 3);
            }
            for (int leaf = 0; leaf < 2; leaf++) {                            // gate leaves swung open outside (rusty green, hazard stripes)
                int ly = leaf == 0 ? 407 : 436;
                g.setColor(new Color(18, 22, 20));
                g.fillRect(x0 - 26, ly - 1, 22, 7);
                g.setColor(new Color(70, 104, 84));
                g.fillRect(x0 - 25, ly, 22, 5);
                g.setColor(new Color(224, 186, 56));
                for (int k = 0; k < 4; k++) g.fillRect(x0 - 23 + k * 5, ly, 2, 5);
            }
            if (stackedTrashCount > 0) {
                long now = System.currentTimeMillis();
                int flies = Math.min(6, 1 + stackedTrashCount / 2);
                g.setColor(new Color(16, 16, 18, 230));
                for (int i = 0; i < flies; i++) {
                    double a = now / (260.0 + i * 37) + i * 1.7;
                    int fx = (int) (WY_X + 62 + Math.cos(a) * (12 + i * 3) + Math.sin(a * 2.3) * 4);
                    int fy = (int) (418 + Math.sin(a * 1.3) * (7 + i));
                    g.fillRect(fx, fy, 2, 2);
                }
            }
        }

        private void renderToolStands(Graphics2D g) {
            for (int i = 0; i < TOOL_STANDS.length; i++) {
                int x = (int) TOOL_STANDS[i][0], y = (int) TOOL_STANDS[i][1];
                g.setColor(new Color(5, 10, 16, 80));
                g.fillOval(x - 14, y - 3, 28, 8);
                if (i == 0) {
                    Color ol = new Color(22, 26, 30);
                    g.setColor(ol);
                    g.fillPolygon(new int[]{x - 11, x + 11, x + 8, x - 8}, new int[]{y - 17, y - 17, y + 1, y + 1}, 4);
                    g.setColor(new Color(118, 128, 134));
                    g.fillPolygon(new int[]{x - 10, x + 10, x + 7, x - 7}, new int[]{y - 16, y - 16, y, y}, 4);
                    g.setColor(new Color(160, 170, 174));
                    g.fillRect(x - 8, y - 15, 3, 14);               // light edge
                    g.setColor(new Color(84, 92, 98));
                    g.fillRect(x - 8, y - 9, 16, 1);                // rolled band
                    g.fillRect(x + 4, y - 15, 3, 14);               // shade
                    g.setColor(ol);
                    g.fillOval(x - 11, y - 20, 22, 8);
                    g.setColor(new Color(176, 184, 188));
                    g.fillOval(x - 10, y - 19, 20, 6);
                    g.setColor(new Color(52, 72, 88));
                    g.fillOval(x - 8, y - 18, 16, 4);               // dark water
                } else {
                    g.setColor(new Color(120, 90, 60));
                    g.fillRect(x - 12, y - 4, 24, 4);
                    g.fillRect(x - 10, y - 14, 3, 12);
                    g.fillRect(x + 7, y - 14, 3, 12);
                }
                if (overseerTool != i + 1) {
                    Graphics2D t = (Graphics2D) g.create();
                    t.translate(x + (i == 0 ? 3 : 0), y - (i == 0 ? 6 : 2));
                    t.rotate(0.15);
                    drawToolShape(t, i + 1);
                    t.dispose();
                }
            }
        }

        private void renderHeldTool(Graphics2D g) {
            if (overseerTool == TOOL_NONE) return;
            long since = System.currentTimeMillis() - toolSwingStartMillis;
            double swing = since < 380 ? Math.sin(since / 380.0 * Math.PI * 2) * 0.8 : 0;
            Graphics2D t = (Graphics2D) g.create();
            t.translate(overseerX + 24 + swing * 10, overseerY + PLAYER_HEIGHT - 2);
            t.rotate(0.35 + swing * 0.5);
            drawToolShape(t, overseerTool);
            t.dispose();
        }

        // ---------- PEDESTRIANS: sprites ----------
        /** Uses /pedestrian_N_walk_side.png (64px frames, facing right); without them it falls back to recoloured guards. */
        private void loadPedestrianSprites() {
            for (int v = 0; v < PEDESTRIAN_VARIANTS; v++) {
                BufferedImage[] right = loadFrames("/pedestrian_" + (v + 1) + "_walk_side.png", false);
                if (right == null && guardWalkRight != null) right = recolorGuardFrames(guardWalkRight, PEDESTRIAN_HUES[v]);
                if (right == null) continue;
                pedestrianFramesRight[v] = right;
                BufferedImage[] left = new BufferedImage[right.length];
                for (int i = 0; i < right.length; i++) left[i] = flipHorizontally(right[i]);
                pedestrianFramesLeft[v] = left;
            }
        }

        /** Navy jacket + cap -> the given hue, gold trim -> pale. Trousers, hair and skin are left alone. */
        private BufferedImage[] recolorGuardFrames(BufferedImage[] source, float targetHue) {
            BufferedImage[] result = new BufferedImage[source.length];
            for (int i = 0; i < source.length; i++) {
                BufferedImage in = source[i];
                BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < in.getHeight(); y++) {
                    for (int x = 0; x < in.getWidth(); x++) {
                        int argb = in.getRGB(x, y);
                        if ((argb >>> 24) > 0) {
                            float[] hsb = Color.RGBtoHSB((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, null);
                            float h = hsb[0], sat = hsb[1], v = hsb[2];
                            boolean change = false;
                            if (h >= 0.09f && h <= 0.18f && sat > 0.45f && v > 0.4f) {          // gold trim
                                sat = 0.12f;
                                v = Math.min(1f, v * 1.1f);
                                change = true;
                            } else if (h >= 0.55f && h <= 0.72f && sat > 0.2f && (v > 0.36f || y < 24)) {   // jacket + cap
                                h = targetHue;
                                sat = Math.min(1f, sat * 1.5f);
                                v = Math.min(1f, v * 1.15f);
                                change = true;
                            }
                            if (change) argb = (argb & 0xFF000000) | (Color.HSBtoRGB(h, sat, v) & 0x00FFFFFF);
                        }
                        out.setRGB(x, y, argb);
                    }
                }
                result[i] = out;
            }
            return result;
        }

        // ---------- PEDESTRIANS: logic ----------
        private void updatePedestrians() {
            long nowNanos = System.nanoTime();
            float deltaSeconds = Math.max(0f, (nowNanos - lastPedestrianUpdateNanos) / 1_000_000_000f);
            lastPedestrianUpdateNanos = nowNanos;
            long nowMillis = System.currentTimeMillis();

            if (nowMillis >= nextPedestrianSpawn) {
                nextPedestrianSpawn = nowMillis + 3500 + pedestrianRandom.nextInt(6500);
                if (pedestrians.size() < PEDESTRIAN_MAX) spawnPedestrian();
            }
            float hurry = 1f + 1.6f * Math.min(1f, rainIntensity / 0.7f);     // in the rain everyone hurries
            for (Pedestrian ped : pedestrians) {
                ped.x += (ped.movingRight ? 1 : -1) * PEDESTRIAN_SPEED * ped.pace * hurry * deltaSeconds;
                // Remove only once fully past the far edge (the render clip hides them until then)
                if (ped.movingRight ? ped.x > WORLD_WIDTH + PEDESTRIAN_EDGE_MARGIN : ped.x < -PEDESTRIAN_EDGE_MARGIN) pedestrians.remove(ped);
            }
        }

        private void spawnPedestrian() {
            int variant = pedestrianRandom.nextInt(PEDESTRIAN_VARIANTS);
            if (pedestrianFramesRight[variant] == null) return;
            boolean movingRight = pedestrianRandom.nextBoolean();
            float startX = movingRight ? -PEDESTRIAN_EDGE_MARGIN : WORLD_WIDTH + PEDESTRIAN_EDGE_MARGIN;
            int groundY = movingRight ? PEDESTRIAN_LANE_RIGHT_Y : PEDESTRIAN_LANE_LEFT_Y;
            for (Pedestrian other : pedestrians) {              // keep walkers in the same direction apart
                if (other.movingRight == movingRight && Math.abs(other.x - startX) < 90) return;
            }
            Pedestrian ped = new Pedestrian();
            ped.x = startX;
            ped.groundY = groundY;
            ped.movingRight = movingRight;
            ped.variant = variant;
            ped.animOffsetMillis = pedestrianRandom.nextInt(720);
            ped.pace = 0.9f + pedestrianRandom.nextFloat() * 0.3f;
            int roll = pedestrianRandom.nextInt(100);
            ped.umbrella = roll < 60 ? pedestrianRandom.nextInt(UMBRELLA_COLORS.length) : roll < 75 ? -1 : -2;   // -2 = bare-headed, runs
            pedestrians.add(ped);
        }

        private void renderPedestrians(Graphics2D g) {
            long nowMillis = System.currentTimeMillis();
            Graphics2D clipped = (Graphics2D) g.create();       // keep walkers inside the map, never on the black border
            clipped.clipRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            try {
                for (int lane = 0; lane < 2; lane++) {              // farther lane first, so nearer walkers overlap it
                    int laneY = lane == 0 ? PEDESTRIAN_LANE_RIGHT_Y : PEDESTRIAN_LANE_LEFT_Y;
                    for (Pedestrian ped : pedestrians) {
                        if (ped.groundY != laneY) continue;
                        BufferedImage[] frames = ped.movingRight ? pedestrianFramesRight[ped.variant] : pedestrianFramesLeft[ped.variant];
                        if (frames == null || frames.length == 0) continue;
                        float hurry = 1f + 1.6f * Math.min(1f, rainIntensity / 0.7f);
                        long frameMs = Math.max(45L, (long) (PEDESTRIAN_FRAME_MILLIS / (hurry * ped.pace)));
                        BufferedImage frame = frames[(int) (((nowMillis + ped.animOffsetMillis) / frameMs) % frames.length)];
                        int width = Math.max(1, (int) Math.round(PEDESTRIAN_HEIGHT * frame.getWidth() / (double) frame.getHeight()));
                        int drawX = Math.round(ped.x) - width / 2;
                        int drawY = ped.groundY - PEDESTRIAN_HEIGHT;
                        clipped.setColor(new Color(5, 10, 16, 70));
                        clipped.fill(new Ellipse2D.Double(drawX + width * 0.2, ped.groundY - 3, width * 0.6, 6));
                        int bounce = rainIntensity > 0.25f ? (int) Math.round(Math.abs(Math.sin((nowMillis + ped.animOffsetMillis) / (double) frameMs * 1.1)) * 2) : 0;
                        clipped.drawImage(frame, drawX, drawY - bounce, width, PEDESTRIAN_HEIGHT, null);
                        if (rainIntensity > 0.25f) drawRainCover(clipped, ped, Math.round(ped.x), drawY - bounce);
                    }
                }
            } finally {
                clipped.dispose();
            }
        }

        /** Rain: most walkers open an umbrella (tilted into the wind as they hurry), some hold a newspaper over their head. */
        private void drawRainCover(Graphics2D g, Pedestrian ped, int cx, int top) {
            int dir = ped.movingRight ? 1 : -1;
            Graphics2D u = (Graphics2D) g.create();
            int hx = cx + dir * 10, hy = top + 38;                  // the gripping hand (side view: just in front of the torso)
            u.rotate(0.10 * dir, hx, hy);                           // the whole umbrella leans about the hand
            if (ped.umbrella >= 0) {
                Color[] c = UMBRELLA_COLORS[ped.umbrella];
                int baseY = top + 1;                                // canopy rim sits just above the head
                int ux = hx;                                        // the pole runs straight up from the hand through the canopy centre
                u.setStroke(new BasicStroke(3f));
                u.setColor(new Color(16, 14, 18));
                u.drawLine(ux, baseY - 15, ux, hy + 5);             // pole outline
                u.setStroke(new BasicStroke(1.5f));
                u.setColor(new Color(92, 88, 98));
                u.drawLine(ux, baseY - 14, ux, hy + 4);             // pole
                u.setStroke(new BasicStroke(1f));
                java.awt.geom.Arc2D canopy = new java.awt.geom.Arc2D.Double(ux - 22, baseY - 16, 44, 32, 0, 180, java.awt.geom.Arc2D.CHORD);
                u.setColor(new Color(16, 14, 18));
                u.fill(new java.awt.geom.Arc2D.Double(ux - 23, baseY - 17, 46, 34, 0, 180, java.awt.geom.Arc2D.CHORD));
                u.setColor(c[0]);
                u.fill(canopy);
                u.setColor(c[1]);
                for (int i = -2; i <= 2; i++) u.drawLine(ux + i * 8, baseY, ux + i * 4, baseY - 15 + Math.abs(i) * 3);   // ribs
                for (int i = -2; i < 2; i++) u.fillOval(ux - 22 + (i + 2) * 11, baseY - 2, 11, 5);                      // scalloped edge
                u.setColor(new Color(255, 255, 255, 60));
                u.fillArc(ux - 16, baseY - 13, 18, 14, 40, 90);
                // J-shaped handle below the hand, then the fist wrapped round the pole
                u.setStroke(new BasicStroke(2f));
                u.setColor(new Color(16, 14, 18));
                u.drawArc(ux - (dir > 0 ? 0 : 5), hy + 2, 5, 6, 180, 180);
                u.setStroke(new BasicStroke(1f));
                u.setColor(new Color(20, 16, 16));
                u.fillRect(ux - 3, hy - 3, 6, 6);
                u.setColor(new Color(236, 196, 160));
                u.fillRect(ux - 2, hy - 2, 4, 4);
            } else if (ped.umbrella == -1) {
                u.setColor(new Color(20, 20, 24));
                u.fillRect(cx - 12, top + 1, 26, 10);
                u.setColor(new Color(222, 218, 200));
                u.fillRect(cx - 11, top + 2, 24, 8);
                u.setColor(new Color(110, 108, 100));
                for (int i = 0; i < 3; i++) u.drawLine(cx - 9, top + 4 + i * 2, cx + 9, top + 4 + i * 2);
            }
            u.dispose();
        }

        /** Recolours the strongly red parts (cap cross etc.) of the nurse frames to blue so the receptionist looks different. */
        private BufferedImage[] tintFrames(BufferedImage[] source) {
            return tintFrames(source, 0.58f);
        }

        private BufferedImage[] tintFrames(BufferedImage[] source, float hue) {
            BufferedImage[] result = new BufferedImage[source.length];
            for (int i = 0; i < source.length; i++) {
                BufferedImage in = source[i];
                BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < in.getHeight(); y++) {
                    for (int x = 0; x < in.getWidth(); x++) {
                        int argb = in.getRGB(x, y);
                        if ((argb >>> 24) > 0) {
                            float[] hsb = Color.RGBtoHSB((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, null);
                            boolean red = (hsb[0] < 0.04f || hsb[0] > 0.95f) && hsb[1] > 0.4f && hsb[2] > 0.4f;
                            if (red) argb = (argb & 0xFF000000) | (Color.HSBtoRGB(hue, hsb[1], hsb[2]) & 0x00FFFFFF);
                        }
                        out.setRGB(x, y, argb);
                    }
                }
                result[i] = out;
            }
            return result;
        }

        private final java.util.Map<BufferedImage, BufferedImage> upperHalfCache = new java.util.IdentityHashMap<>();

        /** Same-size copy of a frame with only the top part of the character left: she sits behind the desk. */
        private BufferedImage upperHalf(BufferedImage frame) {
            synchronized (upperHalfCache) {
                BufferedImage cached = upperHalfCache.get(frame);
                if (cached != null) return cached;
                int minY = frame.getHeight(), maxY = -1;
                for (int yy = 0; yy < frame.getHeight(); yy++) {
                    for (int xx = 0; xx < frame.getWidth(); xx++) {
                        if ((frame.getRGB(xx, yy) >>> 24) > 40) {
                            minY = Math.min(minY, yy);
                            maxY = Math.max(maxY, yy);
                        }
                    }
                }
                if (maxY < 0) return frame;
                int cut = minY + (int) Math.round((maxY - minY + 1) * 0.56);
                BufferedImage out = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D og = out.createGraphics();
                og.drawImage(frame, 0, 0, frame.getWidth(), cut, 0, 0, frame.getWidth(), cut, null);
                og.dispose();
                upperHalfCache.put(frame, out);
                return out;
            }
        }

        private static final Rectangle RECEPTION_DESK = new Rectangle(530, 352, 140, 30);   // counter in front of the receptionist
        private static final int RECEPTION_BACK_Y = 328;                                     // top of the unit behind her

        private void renderReceptionist(Graphics2D g) {
            ReceptionistData rec = null;
            for (ReceptionistData r : receptionists) if (r.floor == currentFloor && r.ward == currentWard()) rec = r;
            if (rec == null) return;
            drawReceptionDesk(g, rec, RECEPTION_DESK, RECEPTION_BACK_Y, receptionistFrames, "RECEPTION");
        }

        /** The storage room's front desk, run by Jenny. */
        private void renderStorageReceptionist(Graphics2D g) {
            ReceptionistData rec = jenny();
            if (rec == null) return;
            drawReceptionDesk(g, rec, JENNY_DESK, JENNY_BACK_Y, jennyFrames, "STOREROOM");
        }

        private void drawReceptionDesk(Graphics2D g, ReceptionistData rec, Rectangle d, int backY, BufferedImage[] frames, String title) {
            Color accent = new Color(110, 170, 230);

            // unit behind her with two monitors (covers the old art desk so it all matches)
            int bx = d.x + 2, by = backY, bw = d.width - 4;
            pxBox(g, bx, by, bw, 28, new Color(44, 60, 74));
            g.setColor(new Color(30, 42, 54));
            g.fillRect(bx, by + 18, bw, 10);
            g.setColor(new Color(110, 134, 150));
            g.fillRect(bx, by + 16, bw, 2);
            for (int side = 0; side < 2; side++) {
                int mx = side == 0 ? bx + 10 : bx + bw - 34;
                pxBox(g, mx, by + 2, 24, 13, new Color(18, 28, 38));
                g.setColor(new Color(60, 190, 190, 200));
                g.fillRect(mx + 2, by + 4, 20, 9);
                g.setColor(new Color(160, 240, 235));
                g.fillRect(mx + 4, by + 6, 10, 1);
                g.fillRect(mx + 4, by + 9, 14, 1);
            }

            // the receptionist, partly hidden by the counter
            BufferedImage frame = null;
            if (frames != null && frames.length > 0) {
                frame = frames[(int) ((System.nanoTime() / 450_000_000L) % frames.length)];
            }
            int cx = (int) rec.posX + PLAYER_WIDTH / 2;
            if (frame != null) {
                int h = 56;
                int w = Math.max(1, (int) Math.round(h * frame.getWidth() / (double) frame.getHeight()));
                g.drawImage(frame, cx - w / 2, d.y + 16 - h, w, h, null);
            } else {
                renderCharacterBadge(g, (int) rec.posX, (int) rec.currentY, new Color(110, 170, 230), "Receptionist", "REC");
            }

            // counter
            pxBox(g, d.x, d.y, d.width, d.height, new Color(38, 52, 66));
            g.setColor(new Color(166, 188, 202));
            g.fillRect(d.x, d.y, d.width, 8);
            g.setColor(new Color(214, 230, 240));
            g.fillRect(d.x, d.y, d.width, 2);
            g.setColor(new Color(96, 118, 134));
            g.fillRect(d.x, d.y + 8, d.width, 2);
            g.setColor(new Color(24, 34, 44));
            for (int x = d.x + 46; x < d.x + d.width; x += 46) g.fillRect(x, d.y + 10, 1, d.height - 10);
            g.setColor(new Color(accent.getRed() / 2, accent.getGreen() / 2, accent.getBlue() / 2));
            g.fillRect(d.x + 2, d.y + d.height - 3, d.width - 4, 2);
            g.setColor(new Color(236, 214, 120));                                   // bell + paperwork on the counter
            g.fillRect(d.x + 14, d.y - 4, 8, 4);
            g.setColor(new Color(232, 236, 238));
            g.fillRect(d.x + d.width - 30, d.y - 4, 14, 4);
            g.setColor(new Color(186, 196, 204));
            g.fillRect(d.x + d.width - 30, d.y - 1, 14, 1);

            // name plate on the front of the counter
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 10));
            String plate = title + "  ·  " + nameOf(rec).toUpperCase();
            int pw = g.getFontMetrics().stringWidth(plate) + 12;
            int px = d.x + (d.width - pw) / 2;
            pxBox(g, px, d.y + 12, pw, 12, new Color(22, 33, 45));
            g.setColor(new Color(150, 182, 206));
            g.drawString(plate, px + 6, d.y + 22);
            g.setColor(accent);
            g.fillRect(px + pw - 5, d.y + 16, 3, 3);
        }

        private String stockReportText() {
            String[] names = {"food", "water", "medicine", "materials"};
            int[] onHand = {food, water, medicine, materials};
            StringBuilder sb = new StringBuilder("Stock check: ");
            int low = -1;
            for (int i = 0; i < 4; i++) {
                sb.append(onHand[i] + storedStock[i]).append(' ').append(names[i]).append(i < 3 ? ", " : ". ");
                if (low < 0 || onHand[i] + storedStock[i] < onHand[low] + storedStock[low]) low = i;
            }
            sb.append("We're lowest on ").append(names[low]).append(waste >= 60 ? ", and the waste yard needs emptying!" : ".");
            return sb.toString();
        }

        private String floorReportText() {
            int here = 0, needCare = 0, critical = 0;
            for (PatientData p : patients) {
                if (p.isInside && p.floor == currentFloor && p.ward == currentWard() && !p.arriving) {
                    here++;
                    if (!p.need.equals("HEALTHY")) needCare++;
                    if (isCritical(p)) critical++;
                }
            }
            return "Ward " + (currentWard() + 1) + ", floor " + currentFloor + " has " + here + " patient" + (here == 1 ? "" : "s")
                    + (needCare > 0 ? ", " + needCare + " need care" : ", all doing fine")
                    + (critical > 0 ? " (" + critical + " critical!)" : "")
                    + ".  " + patients.size() + " residents in total.";
        }

        /** Walking up to the desk without a dialogue target (out of chat range): a quick report in the log. */
        private void receptionistReport() {
            String msg = "Receptionist: " + floorReportText();
            currentEvent = msg;
            addNotice(msg, new Color(132, 207, 228));
        }

        private BufferedImage[] loadFrames(String path, boolean mirrored) {
            BufferedImage sheet = loadImage(path);
            if (sheet == null) return null;
            int count = Math.max(1, sheet.getWidth() / OVERSEER_FRAME_SIZE);
            BufferedImage[] frames = new BufferedImage[count];
            for (int i = 0; i < count; i++) {
                BufferedImage frame = sheet.getSubimage(i * OVERSEER_FRAME_SIZE, 0,
                        OVERSEER_FRAME_SIZE, Math.min(OVERSEER_FRAME_SIZE, sheet.getHeight()));
                frames[i] = mirrored ? flipHorizontally(frame) : frame;
            }
            return frames;
        }

        private boolean canMoveTo(int x, int y) {
            Rectangle player = actorBoundsAt(x, y);
            if (player.x < 0 || player.y < 0 || player.x + player.width > WORLD_WIDTH ||
                    player.y + player.height > WORLD_HEIGHT) {
                return false;
            }
            if (isStorageRoom()) {
                return !intersectsAny(player, storageSolids);
            }
            if (insideBuilding != null) {
                return !intersectsAny(player, currentFloor > 1 ? indoorSolidsUpper : indoorSolids);
            }
            if (player.y < 60 || player.y + player.height > 560) return false;
            if (player.intersects(bottomWallLeft) || player.intersects(bottomWallRight) || player.intersects(gateWall) ||
                    player.intersects(leftWall) || player.intersects(rightFence)) {
                return false;
            }
            for (Rectangle wall : lowerBuildingWalls) {
                if (player.intersects(wall)) return false;
            }
            for (Rectangle prop : yardProps) {
                if (player.intersects(prop)) return false;
            }
            for (Rectangle buildingWall : buildingWalls) {
                if (player.intersects(buildingWall)) return false;
            }
            return true;
        }

        private Rectangle actorBoundsAt(float x, float y) {
            return new Rectangle((int) Math.floor(x) + (PLAYER_WIDTH - PLAYER_COLLISION_WIDTH) / 2,
                    (int) Math.floor(y) + PLAYER_HEIGHT - PLAYER_COLLISION_HEIGHT,
                    PLAYER_COLLISION_WIDTH, PLAYER_COLLISION_HEIGHT);
        }

        private int nearbyBuildingEntrance(Rectangle actorBounds) {
            for (int i = 0; i < buildingEntrances.length; i++) {
                if (actorBounds.intersects(buildingEntrances[i])) return i;
            }
            return -1;
        }

        private void moveOverseer(int dirX, int dirY) {
            if (storagePanelOpen || hirePanelOpen || pauseMenuOpen || transitionActive() || cardOpen() || overseerAtDoor()) return;
            // Accumulate fractional speed (e.g. 2.5 px) and move by the whole pixels that have built up
            moveRemainderX += dirX * MOVE_SPEED;
            moveRemainderY += dirY * MOVE_SPEED;
            int dx = (int) moveRemainderX;
            int dy = (int) moveRemainderY;
            moveRemainderX -= dx;
            moveRemainderY -= dy;
            int nextX = overseerX + dx;
            int nextY = overseerY + dy;
            int startX = overseerX, startY = overseerY;
            if (canMoveTo(nextX, overseerY)) overseerX = nextX;
            if (canMoveTo(overseerX, nextY)) overseerY = nextY;

            // Turn to face the pressed direction (even if a wall blocks the step)
            if (dirX < 0) overseerFacing = FACE_LEFT;
            else if (dirX > 0) overseerFacing = FACE_RIGHT;
            else if (dirY < 0) overseerFacing = FACE_UP;
            else if (dirY > 0) overseerFacing = FACE_DOWN;

            if (overseerX != startX || overseerY != startY) {
                tutMoveDist += Math.abs(overseerX - startX) + Math.abs(overseerY - startY);
                spawnFootDust();
                long now = System.nanoTime();
                // Restart the walk cycle on the first step so it always begins on frame 0
                if (now - overseerLastMoveNanos > OVERSEER_WALK_HOLD_NANOS) overseerWalkStartNanos = now;
                overseerLastMoveNanos = now;
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastStepSoundMillis > 270L) {
                    lastStepSoundMillis = nowMs;
                    playSound("step");
                }
            }
        }

        private BufferedImage currentOverseerFrame() {
            long now = System.nanoTime();
            boolean walking = now - overseerLastMoveNanos <= OVERSEER_WALK_HOLD_NANOS;
            BufferedImage[] frames;
            switch (overseerFacing) {
                case FACE_UP: frames = overseerWalkUp; break;
                case FACE_LEFT: frames = overseerWalkLeft; break;
                case FACE_RIGHT: frames = overseerWalkRight; break;
                default: frames = walking ? overseerWalkDown : overseerIdleDown; break;
            }
            if (frames == null || frames.length == 0) return null;
            if (walking) {
                int index = (int) (((now - overseerWalkStartNanos) / OVERSEER_FRAME_NANOS) % frames.length);
                return frames[index];
            }
            if (overseerFacing == FACE_DOWN) {
                // Idle (front view): slow loop through the idle frames
                return frames[(int) ((now / 400_000_000L) % frames.length)];
            }
            return frames[0]; // standing still while facing side/back: first frame of that direction
        }

        private void interactWithLocation() {
            if (transitionActive() || cardOpen() || overseerAtDoor()) return;
            Rectangle playerBounds = actorBoundsAt(overseerX, overseerY);
            if (hirePanelOpen) {
                hirePanelKey(KeyEvent.VK_E);
                return;
            }
            if (storagePanelOpen) {
                storagePanelOpen = false;
                return;
            }
            NavActor chatPartner = findTalkTarget();
            if (chatPartner != null) {           // someone is right here: talk to them
                openTalk(chatPartner);
                return;
            }
            if (isStorageRoom()) {
                interactInStorageRoom(playerBounds);
                return;
            }
            if (insideBuilding != null) {
                if (playerBounds.intersects(indoorStairsUp)) {
                    if (currentFloor < 3) {
                        final int upTo = currentFloor + 1;
                        startTransition(insideBuilding, "GOING UP  -  FLOOR " + upTo, () -> {
                            currentFloor = upTo;
                            currentEvent = "Went UP to Floor " + currentFloor + " of " + insideBuilding + ".";
                        });
                    } else {
                        currentEvent = "You are already on the top floor. Use the DOWN stairs (right) to go back down.";
                    }
                    return;
                }
                if (playerBounds.intersects(indoorStairsDown)) {
                    if (currentFloor > 1) {
                        final int downTo = currentFloor - 1;
                        startTransition(insideBuilding, "GOING DOWN  -  FLOOR " + downTo, () -> {
                            currentFloor = downTo;
                            currentEvent = "Went DOWN to Floor " + currentFloor + " of " + insideBuilding + ".";
                        });
                    } else {
                        currentEvent = "You are on the ground floor. Use the UP stairs (left), or the exit door at the bottom.";
                    }
                    return;
                }
                if (playerBounds.intersects(receptionZone)) {
                    receptionistReport();
                } else if (currentFloor == 1 && playerBounds.intersects(indoorExit)) {
                    exitBuilding();
                } else if (currentFloor == 1) {
                    currentEvent = "UP stairs are on the left, DOWN stairs on the right; the exit door is at the bottom.";
                } else {
                    currentEvent = "UP stairs are on the left, DOWN stairs on the right. The exit is on the ground floor.";
                }
                return;
            }
            int entrance = nearbyBuildingEntrance(playerBounds);
            int stand = nearbyToolStand(playerBounds);
            if (entrance >= 0) {
                overseerWalkIntoDoor(entrance);
            } else if (stand >= 0) {
                toggleTool(stand + 1);
            } else {
                currentEvent = "Stand in front of a ward entrance and press [E].";
            }
        }

        private void enterBuilding(String buildingName) {
            startTransition(buildingName, "ENTERING " + buildingName, () -> enterBuildingNow(buildingName));
        }

        private void enterBuildingNow(String buildingName) {
            insideBuilding = buildingName;
            overseerDoorUntil = 0L;
            currentFloor = 1;
            storagePanelOpen = false;
            if (STORAGE_ROOM_NAME.equals(buildingName)) {
                tutEnteredStorage = true;
                overseerX = storageSpawnX;
                overseerY = storageSpawnY;
                currentEvent = "Entered the storage room. Use the racks to store/take stock and the terminal to manage it.";
                return;
            }
            tutEnteredWard = true;
            overseerX = 584;
            overseerY = 620;
            currentEvent = "Entered " + buildingName + " [Floor 1]. Walk to cyan stairs to climb floors!";
        }

        private void exitBuilding() {
            if (insideBuilding != null && !isStorageRoom() && currentFloor != 1) {
                currentEvent = "The exit is on the ground floor - take the DOWN stairs (right) first.";
                return;
            }
            if (insideBuilding != null) {
                final int door = isStorageRoom() ? 2 : (currentWard() == 1 ? 1 : 0);
                startTransition("COMPOUND GROUNDS", "LEAVING " + insideBuilding, () -> {
                    insideBuilding = null;
                    storagePanelOpen = false;
                    float[] st = doorStand(door);
                    overseerX = (int) st[0];
                    overseerY = (int) st[1];
                    overseerDoorUntil = Long.MAX_VALUE;          // hidden until the door animation steps him out
                    exitAnimDoor = door;
                    currentEvent = "Returned to compound grounds.";
                });
            }
        }

        // ---------- LOADING / TRANSITION SCREEN (falling viruses, like the main menu) ----------
        private static final long TRANSITION_FADE_NANOS = 380_000_000L;
        private static final long TRANSITION_HOLD_NANOS = 950_000_000L;
        private static final String[] LOADING_TIPS = {
                "Critical patients rest in bed - press 4 then 1 to bring a doctor to you.",
                "Rain makes puddles: mop them before somebody slips.",
                "Leaves pile up in the yard - sweep them with the broom.",
                "Check your stock in the storage room (3rd building).",
                "Guards stop runaways and escort them back to their ward.",
                "Patients who play games together recover a little health.",
                "Press Backspace to pause and save your progress."};
        private long transitionStartNanos = 0L;
        private boolean transitionActionDone = false;
        private Runnable transitionAction = null;
        private String transitionTitle = "", transitionSubtitle = "", transitionTip = "";
        private BufferedImage virusLoadingTile;
        private boolean virusLoadingTileTried = false;

        private boolean transitionActive() {
            return transitionStartNanos != 0L;
        }

        private void startTransition(String title, String subtitle, Runnable action) {
            if (transitionActive()) return;
            transitionTitle = title;
            transitionSubtitle = subtitle;
            transitionTip = LOADING_TIPS[(int) ((System.nanoTime() / 1_000_000L) % LOADING_TIPS.length)];
            transitionAction = action;
            transitionActionDone = false;
            transitionStartNanos = System.nanoTime();
            talkTarget = null;
            storagePanelOpen = false;
            hirePanelOpen = false;
        }

        /** Runs the queued change (enter / leave / stairs) once the screen is fully covered, then ends the transition. */
        private void updateTransition() {
            updateExitAnim();
            if (!transitionActive()) return;
            long elapsed = System.nanoTime() - transitionStartNanos;
            if (!transitionActionDone && elapsed >= TRANSITION_FADE_NANOS) {
                transitionActionDone = true;
                if (transitionAction != null) transitionAction.run();
            }
            if (elapsed >= TRANSITION_FADE_NANOS * 2 + TRANSITION_HOLD_NANOS) {
                transitionStartNanos = 0L;
                transitionAction = null;
            }
        }

        private void renderTransition(Graphics2D g, int sw, int sh) {
            if (!transitionActive()) return;
            long elapsed = System.nanoTime() - transitionStartNanos;
            long total = TRANSITION_FADE_NANOS * 2 + TRANSITION_HOLD_NANOS;
            double cover;
            if (elapsed < TRANSITION_FADE_NANOS) cover = elapsed / (double) TRANSITION_FADE_NANOS;
            else if (elapsed > total - TRANSITION_FADE_NANOS) cover = Math.max(0, (total - elapsed) / (double) TRANSITION_FADE_NANOS);
            else cover = 1.0;
            double seconds = elapsed / 1_000_000_000.0;
            double k = sh / 720.0;

            Graphics2D t = (Graphics2D) g.create();
            try {
                t.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                t.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                t.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) Math.max(0, Math.min(1, cover))));
                t.setColor(new Color(28, 8, 10));
                t.fillRect(0, 0, sw, sh);
                if (!virusLoadingTileTried) {
                    virusLoadingTileTried = true;
                    virusLoadingTile = loadImage("/menu_virus_bg.png");
                }
                if (virusLoadingTile != null) {
                    double sc = (double) sw / virusLoadingTile.getWidth();
                    int tw = (int) Math.ceil(virusLoadingTile.getWidth() * sc), th = (int) Math.ceil(virusLoadingTile.getHeight() * sc);
                    double fall = (System.nanoTime() / 1e9 * 0.07 * sh) % th;
                    for (double y = fall - th; y < sh; y += th) {
                        t.drawImage(virusLoadingTile, 0, (int) Math.floor(y), tw + 1, th + 1, null);
                    }
                }
                t.setPaint(new java.awt.RadialGradientPaint(sw / 2f, sh / 2f, Math.max(sw, sh) * 0.62f,
                        new float[]{0f, 1f}, new Color[]{new Color(10, 3, 5, 120), new Color(6, 2, 3, 225)}));
                t.fillRect(0, 0, sw, sh);

                // animated title
                int size = (int) (58 * k);
                t.setFont(new Font(Font.MONOSPACED, Font.BOLD, size));
                FontMetrics fm = t.getFontMetrics();
                String[] words = {"QUARANTINE", "HAVEN"};
                for (int w = 0; w < words.length; w++) {
                    int wordW = fm.stringWidth(words[w]);
                    int cx = (sw - wordW) / 2;
                    int baseY = (int) (sh * 0.36) + (int) (w * size * 1.0);
                    for (int i = 0; i < words[w].length(); i++) {
                        String letter = String.valueOf(words[w].charAt(i));
                        int bob = (int) Math.round(Math.sin(seconds * 3.0 + i * 0.55 + w * 1.4) * size * 0.05);
                        double pulse = 0.5 + 0.5 * Math.sin(seconds * 2.2 - i * 0.45 - w * 2);
                        t.setColor(new Color(10, 3, 4, 200));
                        t.drawString(letter, cx + 3, baseY + bob + 4);
                        t.setColor(new Color(214, 48, 52, (int) (30 + 60 * pulse)));
                        t.drawString(letter, cx - 2, baseY + bob);
                        t.drawString(letter, cx + 2, baseY + bob);
                        t.setColor(new Color(244, (int) (237 - 70 * pulse), (int) (217 - 90 * pulse)));
                        t.drawString(letter, cx, baseY + bob);
                        cx += fm.stringWidth(letter);
                    }
                }

                // "ENTERING ..." + animated dots
                int dots = (int) (seconds * 3.0) % 4;
                String sub = transitionSubtitle + ".".repeat(dots);
                t.setFont(new Font("SansSerif", Font.BOLD, (int) (22 * k)));
                FontMetrics sf = t.getFontMetrics();
                int subY = (int) (sh * 0.36) + (int) (size * 1.0) + (int) (58 * k);
                t.setColor(new Color(255, 186, 99));
                t.drawString(transitionSubtitle, (sw - sf.stringWidth(transitionSubtitle + "...")) / 2, subY);
                t.setColor(new Color(255, 186, 99));
                t.drawString(".".repeat(dots), (sw - sf.stringWidth(transitionSubtitle + "...")) / 2 + sf.stringWidth(transitionSubtitle), subY);

                // loading bar
                double progress = Math.min(1.0, Math.max(0.0, (elapsed - TRANSITION_FADE_NANOS * 0.5) / (double) (TRANSITION_HOLD_NANOS + TRANSITION_FADE_NANOS)));
                int barW = (int) (360 * k), barH = (int) (10 * k);
                int barX = (sw - barW) / 2, barY = subY + (int) (26 * k);
                t.setColor(new Color(10, 3, 5, 220));
                t.fillRoundRect(barX, barY, barW, barH, barH, barH);
                t.setPaint(new GradientPaint(barX, barY, new Color(214, 48, 52), barX + barW, barY, new Color(244, 153, 75)));
                t.fillRoundRect(barX, barY, (int) (barW * progress), barH, barH, barH);
                t.setColor(new Color(120, 44, 48));
                t.drawRoundRect(barX, barY, barW, barH, barH, barH);

                // tip
                t.setFont(new Font("SansSerif", Font.PLAIN, (int) (14 * k)));
                FontMetrics tf = t.getFontMetrics();
                String tip = "TIP  -  " + transitionTip;
                t.setColor(new Color(228, 218, 200));
                t.drawString(tip, (sw - tf.stringWidth(tip)) / 2, (int) (sh * 0.9));
            } finally {
                t.dispose();
            }
        }

        private void assignTaskToNearestStaff(int taskType) {
            if (taskType >= 0 && taskType < tutTaskPressed.length) tutTaskPressed[taskType] = true;
            if (taskType == 1) {
                if (food >= 8 && water >= 8) {
                    food -= 8;
                    water -= 8;
                    score += 15;
                    currentEvent = "Rations distributed!";
                } else {
                    currentEvent = "Action Failed: Low reserves.";
                }
            } else if (taskType == 2) {
                if (medicine >= 6) {
                    medicine -= 6;
                    score += 18;
                    currentEvent = "Medical treatments applied!";
                } else {
                    currentEvent = "Action Failed: No medicine left.";
                }
            } else if (taskType == 3) {
                if (materials >= 5 && waste > 0) {
                    GuardData nearestGuard = null;
                    double minDst = Double.MAX_VALUE;
                    for (GuardData g : guards) {
                        if (g.taskState != 0 || g.inStorage) continue;   // only guards that are free
                        double dst = Math.hypot(g.posX - overseerX, g.currentY - overseerY);
                        if (dst < minDst) {
                            minDst = dst;
                            nearestGuard = g;
                        }
                    }
                    if (nearestGuard == null) {
                        currentEvent = "Action Failed: No free guard right now.";
                        return;
                    }
                    materials -= 5;
                    waste = Math.max(0, waste - 15);
                    score += 12;
                    nearestGuard.taskState = 2;
                    resetNav(nearestGuard.nav);
                    currentEvent = "Guard sent to the storage building to collect the trash!";
                } else {
                    currentEvent = "Action Failed: Requires 5 Materials or 0 Waste.";
                }
            }
        }

        private void orderPatientsBackToRooms() {
            tutRecallPressed = true;
            for (PatientData p : patients) {
                p.orderedToRoom = true;
            }
            currentEvent = "Order [5]: Patients walking back to their visible rooms!";
        }

        private void toggleHirePanel() {
            if (hirePanelOpen) {
                hirePanelOpen = false;
            } else if (!storagePanelOpen) {
                hirePanelOpen = true;
                hirePanelRow = 0;
            }
        }

        /** Keys while the hire menu is open: W/S (or arrows) select, E/Enter hire, 1/2 hire directly, ESC/H close. */
        private void hirePanelKey(int keyCode) {
            long now = System.currentTimeMillis();
            if (now - hirePanelLastKeyMillis < 110) return; // tame OS key-repeat
            hirePanelLastKeyMillis = now;
            int rows = HIRE_ROLES.length;
            switch (keyCode) {
                case KeyEvent.VK_W:
                case KeyEvent.VK_UP:
                    hirePanelRow = (hirePanelRow - 1 + rows) % rows;
                    break;
                case KeyEvent.VK_S:
                case KeyEvent.VK_DOWN:
                    hirePanelRow = (hirePanelRow + 1) % rows;
                    break;
                case KeyEvent.VK_1:
                    hirePanelRow = 0;
                    confirmHire();
                    break;
                case KeyEvent.VK_2:
                    hirePanelRow = 1;
                    confirmHire();
                    break;
                case KeyEvent.VK_E:
                case KeyEvent.VK_ENTER:
                    confirmHire();
                    break;
                default:
                    break;
            }
        }

        private void confirmHire() {
            int row = hirePanelRow;
            boolean wasActive = hireVehicleActive;
            hireStaffMember(HIRE_ROLES[row], HIRE_COSTS[row]);
            // Close once the order went through; stay open (showing the reason) if it was refused
            if (!wasActive && hireVehicleActive) hirePanelOpen = false;
        }

        private void hireStaffMember(String role, int cost) {
            if (hireVehicleActive) {
                currentEvent = "A recruitment vehicle is already on its way!";
                return;
            }
            if (currencyPoints >= cost) {
                currencyPoints -= cost;
                hiredRoleName = role;
                hireDelivered = false;
                hireVehicleActive = true;
                hirePendingSpawn = true;
                currentEvent = "Hiring initiated! Recruitment van is joining the traffic...";
            } else {
                currentEvent = "Hiring Failed: Insufficient points!";
            }
        }

        private boolean indoorCollides(float x, float y) {
            Rectangle rect = actorBoundsAt(x, y);
            return rect.x < 0 || rect.y < 0 || rect.x + rect.width > WORLD_WIDTH ||
                    rect.y + rect.height > WORLD_HEIGHT || intersectsAny(rect, indoorSolids);
        }

        private boolean intersectsAny(Rectangle actor, Rectangle[] obstacles) {
            for (Rectangle obstacle : obstacles) {
                if (actor.intersects(obstacle)) return true;
            }
            return false;
        }

        private boolean outdoorCollides(float x, float y) {
            Rectangle rect = actorBoundsAt(x, y);
            if (rect.x < 0 || rect.y < 60 || rect.x + rect.width > WORLD_WIDTH || rect.y + rect.height > 560) {
                return true;
            }
            for (Rectangle buildingWall : buildingWalls) {
                if (rect.intersects(buildingWall)) return true;
            }
            for (Rectangle wall : lowerBuildingWalls) {
                if (rect.intersects(wall)) return true;
            }
            for (Rectangle prop : yardProps) {
                if (rect.intersects(prop)) return true;
            }
            return rect.intersects(bottomWallLeft) || rect.intersects(bottomWallRight) || rect.intersects(gateWall) ||
                    rect.intersects(leftWall) || rect.intersects(rightFence);
        }

        private void updateRoadTraffic() {
            long nowMillis = System.currentTimeMillis();
            long nowNanos = System.nanoTime();
            float deltaSeconds = Math.max(0f, (nowNanos - lastRoadTrafficUpdateNanos) / 1_000_000_000f);
            lastRoadTrafficUpdateNanos = nowNanos;

            if (nowMillis >= nextRoadTrafficSpawn) {
                if (spawnRoadTrafficCar()) {
                    nextRoadTrafficSpawn = nowMillis + 1100 + roadTrafficRandom.nextInt(1700);
                } else {
                    nextRoadTrafficSpawn = nowMillis + 350;
                }
            }

            for (int i = roadTraffic.size() - 1; i >= 0; i--) {
                RoadTrafficCar car = roadTraffic.get(i);

                if (!car.hire && (supplyTruckActive || garbageTruckActive) && car.laneY == ROAD_LANE_UPPER_Y) {
                    roadTraffic.remove(i);
                    continue;
                }

                float nextX = car.x + (car.movingRight ? 1 : -1) * ROAD_TRAFFIC_SPEED * deltaSeconds;
                if (car.pickup) {
                    if (car.pickupState == 1) nextX = car.x;                                  // parked at the gate
                    else if (car.pickupState == 0 && nextX >= car.stopX) nextX = car.stopX;   // never overshoots the stop
                }
                if (roadTrafficPositionIsClear(car, nextX)) car.x = nextX;
                if (car.pickup && car.pickupState == 0 && car.x >= car.stopX - 0.5f) {
                    car.pickupState = 1;
                    car.waitSince = nowMillis;
                }
                if (car.pickup && car.pickupState == 1 && nowMillis - car.waitSince > 25_000L) car.pickupState = 2;   // nobody came: drive on

                if (car.hire && car.pickup && car.pickupState == 1) {          // parked at the gate: the new hire steps out and walks in
                    if (!hireDelivered) deliverHire();
                    if (hireStaffClear()) car.pickupState = 2;   // then the van drives on
                }
                if (car.x < 0 || car.x + car.width > WORLD_WIDTH) {
                    roadTraffic.remove(i);
                    if (car.hire) {
                        if (!hireDelivered) deliverHire();   // safety: never lose a paid hire
                        hireCar = null;
                        hireVehicleActive = false;
                    }
                }
            }

            if (hirePendingSpawn) trySpawnHireVan();

            if (supplyTruckActive) {
                supplyTruckPosX += ARRIVAL_TRUCK_SPEED * deltaSeconds;
                if (supplyTruckPosX > WORLD_WIDTH) supplyTruckActive = false;
            }
            if (garbageTruckActive) {
                garbageTruckPosX += ARRIVAL_TRUCK_SPEED * deltaSeconds;
                if (garbageTruckPosX > WORLD_WIDTH) garbageTruckActive = false;
            }
        }

        private boolean roadTrafficPositionIsClear(RoadTrafficCar movingCar, float nextX) {
            for (RoadTrafficCar other : roadTraffic) {
                if (other == movingCar || other.laneY != movingCar.laneY) continue;
                if (nextX < other.x + other.width && nextX + movingCar.width > other.x) return false;
            }
            return true;
        }

        /** A taxi joins the upper lane at the left edge and parks in front of the gate. Null if the road is not free right now. */
        private RoadTrafficCar spawnPickupCar() {
            if (supplyTruckActive || garbageTruckActive || roadCarSprites == null) return null;
            for (RoadTrafficCar r : roadTraffic) if (r.pickup && r.pickupState < 2) return null;     // one taxi at a time
            BufferedImage sprite = null;
            int n = Math.max(1, roadCarSprites.length - 1);                                          // the last sprite is the recruitment van
            for (int tries = 0; sprite == null && tries < 8; tries++) sprite = roadCarSprites[roadTrafficRandom.nextInt(n)];
            if (sprite == null) return null;
            int carWidth = Math.max(1, (int) Math.round(ROAD_CAR_HEIGHT * sprite.getWidth() / (double) sprite.getHeight()));
            for (RoadTrafficCar existing : roadTraffic) {
                if (existing.laneY == ROAD_LANE_UPPER_Y && existing.movingRight && existing.x < carWidth + ROAD_CAR_SPAWN_GAP) return null;
            }
            RoadTrafficCar car = new RoadTrafficCar();
            car.x = 0;
            car.width = carWidth;
            car.laneY = ROAD_LANE_UPPER_Y;
            car.movingRight = true;
            car.sprite = sprite;
            car.pickup = true;
            car.pickupState = 0;
            car.stopX = GATE_MOUTH_X + PLAYER_WIDTH / 2f - carWidth / 2f;     // the door lines up with the gate opening
            car.animOffsetNanos = (long) roadTrafficRandom.nextInt(1000) * 1_000_000L;
            roadTraffic.add(car);
            return car;
        }

        // ---------- GATE (slides open for people going in or out) ----------
        private float gateOpen = 0f;                 // 0 = shut, 1 = fully open
        private long lastGateNanos = System.nanoTime();
        private static final int GATE_LEAF_FROM = 588, GATE_LEAF_TO = 868, GATE_SLIDE = 132;
        private BufferedImage gateLeafLeft, gateLeafRight;

        private void updateGate() {
            long now = System.nanoTime();
            float dt = Math.min(0.1f, Math.max(0f, (now - lastGateNanos) / 1_000_000_000f));
            lastGateNanos = now;
            boolean want = false;
            for (PatientData p : patients) if (p.arriving || p.exiting) { want = true; break; }
            if (!want) for (DoctorData d : doctors) if (d.entering) { want = true; break; }
            if (!want) for (GuardData gd : guards) if (gd.entering) { want = true; break; }
            if (!want) for (RoadTrafficCar c : roadTraffic) if (c.pickup && c.pickupState == 1) { want = true; break; }
            if (!want) {                                  // someone is waiting at the gate and the wait is over (taxi there, or gave up waiting)
                long nowMs = System.currentTimeMillis();
                for (PatientData p : patients) {
                    if (p.leaving && p.pickupWaitSince > 0L && nowMs - p.pickupWaitSince > 25_000L) { want = true; break; }
                }
            }
            gateOpen = want ? Math.min(1f, gateOpen + dt * 1.8f) : Math.max(0f, gateOpen - dt * 1.8f);
        }

        /** The recruitment van joins the upper lane at the left edge as soon as there is a gap in the traffic. */
        private void trySpawnHireVan() {
            if (supplyTruckActive || garbageTruckActive) return;   // wait for the arrival trucks to clear the road
            BufferedImage sprite = null;
            if (roadCarSprites != null) {
                sprite = roadCarSprites[roadCarSprites.length - 1];   // the green van
                for (int i = 0; sprite == null && i < roadCarSprites.length; i++) sprite = roadCarSprites[i];
            }
            if (sprite == null) {                                     // no art loaded: just hand over the hire
                hirePendingSpawn = false;
                deliverHire();
                hireVehicleActive = false;
                return;
            }
            int carWidth = Math.max(1, (int) Math.round(ROAD_CAR_HEIGHT *
                    sprite.getWidth() / (double) sprite.getHeight()));
            for (RoadTrafficCar existing : roadTraffic) {
                if (existing.laneY == ROAD_LANE_UPPER_Y && existing.movingRight &&
                        existing.x < carWidth + ROAD_CAR_SPAWN_GAP) {
                    return;                                           // not clear yet, try again next tick
                }
            }
            for (RoadTrafficCar r : roadTraffic) if (r.pickup && r.pickupState < 2) return;     // a taxi is at the gate: wait for it
            RoadTrafficCar van = new RoadTrafficCar();
            van.x = 0;
            van.width = carWidth;
            van.pickup = true;                                        // parks at the gate like the patients' taxi
            van.pickupState = 0;
            van.stopX = GATE_MOUTH_X + PLAYER_WIDTH / 2f - carWidth / 2f;
            van.laneY = ROAD_LANE_UPPER_Y;
            van.movingRight = true;
            van.sprite = sprite;
            van.hire = true;
            van.label = "HIRE: " + hiredRoleName;
            van.animOffsetNanos = (long) roadTrafficRandom.nextInt(1000) * 1_000_000L;
            roadTraffic.add(van);
            hireCar = van;
            hirePendingSpawn = false;
            currentEvent = "Recruitment van is on the road, heading for the gate...";
        }

        private DoctorData hireDoc;
        private GuardData hireGuard;

        private boolean hireStaffClear() {                 // the new hire has walked away from the van door
            if (hireDoc != null && hireDoc.entering && hireDoc.currentY > 556f) return false;
            return hireGuard == null || !hireGuard.entering || hireGuard.currentY <= 556f;
        }
        private void deliverHire() {
            if (hireDelivered) return;
            hireDelivered = true;
            float doorX = hireCar != null ? hireCar.x + hireCar.width / 2f - PLAYER_WIDTH / 2f : GATE_MOUTH_X;
            if (hiredRoleName.equals("Doctor")) {
                DoctorData newDoc = new DoctorData(doorX, GATE_OUTSIDE_Y - 4f, false, 1);
                int inWard0 = 0, inWard1 = 0;
                for (DoctorData od : doctors) { if (od.ward == 1) inWard1++; else inWard0++; }
                newDoc.ward = inWard1 < inWard0 ? 1 : 0;      // new hires go to the ward with fewer doctors
                newDoc.entering = true;
                newDoc.sendInside = true;
                newDoc.facing = FACE_UP;
                doctors.add(newDoc);
                hireDoc = newDoc;
                hireGuard = null;
            } else {
                GuardData newGuard = new GuardData(doorX, GATE_OUTSIDE_Y - 4f);
                newGuard.flashlightAngle = Math.PI / 2;
                newGuard.entering = true;
                newGuard.facing = FACE_UP;
                guards.add(newGuard);
                hireGuard = newGuard;
                hireDoc = null;
            }
            currentEvent = "New " + hiredRoleName + " arrived at the gate and is heading in!";
        }

        /** Hired staff wait for the gate to open, then walk in. Returns true while they are still on the way. */
        private boolean walkInThroughGate(NavActor a) {
            if (a.currentY > 574f && gateOpen < 0.85f) return true;
            a.currentY -= GATE_WALK_SPEED;
            if (a.currentY <= GATE_MOUTH_Y) {
                a.currentY = GATE_MOUTH_Y;
                return false;
            }
            return true;
        }

        private boolean spawnRoadTrafficCar() {
            boolean movingRight = roadTrafficRandom.nextBoolean();
            int laneY = movingRight ? ROAD_LANE_UPPER_Y : ROAD_LANE_LOWER_Y;
            if ((supplyTruckActive || garbageTruckActive) && laneY == ROAD_LANE_UPPER_Y) {
                return false;
            }

            BufferedImage sprite = roadCarSprites[roadTrafficRandom.nextInt(roadCarSprites.length)];
            if (sprite == null) return false;
            int carWidth = Math.max(1, (int) Math.round(ROAD_CAR_HEIGHT *
                    sprite.getWidth() / (double) sprite.getHeight()));
            float startX = movingRight ? 0 : WORLD_WIDTH - carWidth;
            for (RoadTrafficCar existing : roadTraffic) {
                if (existing.laneY == laneY && existing.movingRight == movingRight &&
                        Math.abs(existing.x - startX) < Math.max(existing.width, carWidth) + ROAD_CAR_SPAWN_GAP) {
                    return false;
                }
            }
            RoadTrafficCar car = new RoadTrafficCar();
            car.x = startX;
            car.width = carWidth;
            car.laneY = laneY;
            car.movingRight = movingRight;
            car.sprite = sprite;
            car.animOffsetNanos = (long) roadTrafficRandom.nextInt(1000) * 1_000_000L;
            roadTraffic.add(car);
            return true;
        }

        private void updateGameLoop() {
            updateTransition();
            updateAmbient();
            updateMusic();
            if (photoMode && photoModeBlocked()) photoMode = false;     // a card or menu opened: leave photo mode
            updateOverseerDoor();
            if (pauseMenuOpen || endScreenOpen || cardOpen()) return;      // paused / run over / reading a card: the whole shelter is frozen
            if (dayCardPending) { dayCardPending = false; dayCardDay = day; dayCardStartNanos = System.nanoTime(); }
            unstickOverseer();
            if (demoMode) updateDemo();
            if (talkTarget != null && (!talkableNow(talkTarget)
                    || !(patients.contains(talkTarget) || doctors.contains(talkTarget) || guards.contains(talkTarget) || receptionists.contains(talkTarget)))) {
                closeTalk();                // they left, or the overseer walked away / changed floor
            }
            if (System.currentTimeMillis() - lastAutosaveMillis > 45_000L) {
                lastAutosaveMillis = System.currentTimeMillis();
                saveGame();
            }
            updateRoadTraffic();
            updateGate();
            updatePedestrians();
            updateWeather();
            updateTutorial();
            updateContagion();
            dispatchEmergencies();

            List<PatientData> deadPatients = new ArrayList<>();
            for (PatientData p : patients) {
                if (p.leaving || p.arriving) {
                    // arriving / discharged patients stay out of the sickness cycle
                } else if (p.need.equals("HEALTHY")) {
                    if (!tutorialActive) {   // the tutorial controls when someone gets sick
                        int sicknessThreshold = p.vip ? sicknessBaseMillis() / 2 : sicknessBaseMillis();   // ~110-140 s between illnesses on day 1, ~55-85 s by day 20
                        if (System.currentTimeMillis() - p.needTimer > sicknessThreshold + p.rand.nextInt(30000)) {
                            p.needTimer = System.currentTimeMillis();
                            String[] needsList = {"HUNGRY", "THIRSTY", "SICK"};
                            p.need = needsList[p.rand.nextInt(needsList.length)];
                        }
                    }
                } else if (!tutorialActive) {   // no one gets worse while you are still learning
                    float decay = p.lyingDown ? needDecay() * LYING_DECAY_FACTOR : needDecay();
                    decay *= traitDecay(p);
                    if (priorityWard >= 0 && p.ward != priorityWard) decay *= 1.4f;      // outbreak: the other ward is neglected today
                    p.hp -= decay;
                    if (day <= 2 && p.hp < 6f) p.hp = 6f;                                 // nobody dies in the first two days
                    if (p.hp <= 0) {
                        deadPatients.add(p);
                        score -= 100;
                    }
                }
                if (isCritical(p)) {
                    if (!p.criticalNotified) {
                        p.criticalNotified = true;
                        String cm = nameOf(p) + " is in CRITICAL condition! Press 4, then 1 to call a doctor.";
                        currentEvent = cm;
                        addNotice(cm, new Color(240, 110, 95));
                        playSound("alert");
                    }
                } else {
                    p.criticalNotified = false;
                }
                updatePatientMovement(p);
            }
            if (!departedPatients.isEmpty()) {
                patients.removeAll(departedPatients);
                departedPatients.clear();
            }

            if (!deadPatients.isEmpty()) {
                for (PatientData dp : deadPatients) recordDeath(dp);
                patients.removeAll(deadPatients);
            }
            updateIsolationTick();

            for (DoctorData d : doctors) {
                updateDoctor(d);
            }

            for (GuardData g : guards) {
                updateGuard(g);
            }

            checkRunEnd();
            long currentTime = System.currentTimeMillis();
            if (currentTime - lastTickTime >= 1000) {
                lastTickTime = currentTime;
                runStorageAutoRestock();
                checkLowSupplies();
                sampleStats();
                if (lateTruckPending && secondsRemaining <= 110) {            // the delayed truck finally arrives
                    lateTruckPending = false;
                    deliverSupplies(1.0f, "The late supply truck");
                    supplyTruckActive = true;
                    supplyTruckPosX = -getArrivalTruckWidth(supplyTruckSprite);
                }
                if (runawayAtSeconds >= 0 && secondsRemaining <= runawayAtSeconds && !tutorialActive) fireRunawayEvent();
                if (secondsRemaining > 0) {
                    secondsRemaining--;
                } else {
                    triggerDawnEvent();
                }
            }
        }

        // ---------- NPC PATHFINDING (grid A*, shared by guards, doctors and patients) ----------
        private static final int NAV_CELL = 8;
        private static final float NAV_REPLAN_DISTANCE = 16f;
        private static final long NAV_RETRY_NANOS = 500_000_000L;
        private static final int PORTAL_NONE = 0, PORTAL_DOOR_IN = 1, PORTAL_STAIRS_UP = 2, PORTAL_EXIT = 3, PORTAL_STAIRS_DOWN = 4;
        // spots just below each staircase (top-left of the actor box) that fall inside the stairs' interaction zone
        private static final float STAIRS_UP_GOAL_X = 272f, STAIRS_DOWN_GOAL_X = 884f, STAIRS_GOAL_Y = 114f;
        private static final float EXIT_GOAL_X = 584f, EXIT_GOAL_Y = 655f;
        private final Random navRandom = new Random();
        private static final long TREAT_MILLIS = 2000L;   // how long a doctor tends a patient before they are cured
        private static final int INDOOR_ROAM_X = 170, INDOOR_ROAM_W = 860, INDOOR_ROAM_Y = 330, INDOOR_ROAM_H = 300; // open lobby
        private NavGrid outdoorNav, indoorNav;

        private boolean collidesIn(boolean inside, float x, float y) {
            return inside ? indoorCollides(x, y) : outdoorCollides(x, y);
        }

        private NavGrid buildNavGrid(boolean inside) {
            NavGrid grid = new NavGrid();
            grid.cols = WORLD_WIDTH / NAV_CELL + 1;
            grid.rows = WORLD_HEIGHT / NAV_CELL + 1;
            grid.walkable = new boolean[grid.cols][grid.rows];
            for (int cx = 0; cx < grid.cols; cx++) {
                for (int cy = 0; cy < grid.rows; cy++) {
                    grid.walkable[cx][cy] = !collidesIn(inside, cx * NAV_CELL, cy * NAV_CELL);
                }
            }
            return grid;
        }

        private void ensureNavGrids() {
            if (outdoorNav != null) return;
            outdoorNav = buildNavGrid(false);
            indoorNav = buildNavGrid(true);
        }

        private NavGrid navGrid(boolean inside) {
            ensureNavGrids();
            return inside ? indoorNav : outdoorNav;
        }

        private boolean navFree(NavGrid grid, int cx, int cy) {
            return cx >= 0 && cy >= 0 && cx < grid.cols && cy < grid.rows && grid.walkable[cx][cy];
        }

        /** Closest walkable cell to (cx, cy), or null if none is nearby. */
        private int[] nearestWalkableCell(NavGrid grid, int cx, int cy) {
            if (navFree(grid, cx, cy)) return new int[]{cx, cy};
            int[] best = null;
            int bestDist = Integer.MAX_VALUE;
            for (int r = 1; r <= 40; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dy = -r; dy <= r; dy++) {
                        if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                        if (!navFree(grid, cx + dx, cy + dy)) continue;
                        int d = dx * dx + dy * dy;
                        if (d < bestDist) {
                            bestDist = d;
                            best = new int[]{cx + dx, cy + dy};
                        }
                    }
                }
                if (best != null) return best;
            }
            return null;
        }

        private int navHeuristic(int ax, int ay, int bx, int by) {
            int dx = Math.abs(ax - bx), dy = Math.abs(ay - by);
            return 10 * (dx + dy) - 6 * Math.min(dx, dy); // octile distance
        }

        /** A* over a walkable grid. Returns waypoint cells (start..goal) or null if unreachable. */
        private List<int[]> findNavPath(NavGrid grid, float fromX, float fromY, float toX, float toY) {
            int[] start = nearestWalkableCell(grid, Math.round(fromX / NAV_CELL), Math.round(fromY / NAV_CELL));
            int[] goal = nearestWalkableCell(grid, Math.round(toX / NAV_CELL), Math.round(toY / NAV_CELL));
            if (start == null || goal == null) return null;

            int rows = grid.rows;
            int total = grid.cols * rows;
            int[] gCost = new int[total];
            int[] parent = new int[total];
            boolean[] closed = new boolean[total];
            Arrays.fill(gCost, Integer.MAX_VALUE);
            Arrays.fill(parent, -1);
            int startIdx = start[0] * rows + start[1];
            int goalIdx = goal[0] * rows + goal[1];

            PriorityQueue<int[]> open = new PriorityQueue<>((a, b) -> Integer.compare(a[1], b[1]));
            gCost[startIdx] = 0;
            open.add(new int[]{startIdx, navHeuristic(start[0], start[1], goal[0], goal[1])});

            while (!open.isEmpty()) {
                int idx = open.poll()[0];
                if (closed[idx]) continue;
                closed[idx] = true;
                if (idx == goalIdx) break;
                int cx = idx / rows, cy = idx % rows;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = cx + dx, ny = cy + dy;
                        if (!navFree(grid, nx, ny)) continue;
                        boolean diagonal = dx != 0 && dy != 0;
                        // No cutting corners around walls
                        if (diagonal && (!navFree(grid, cx + dx, cy) || !navFree(grid, cx, cy + dy))) continue;
                        int nIdx = nx * rows + ny;
                        if (closed[nIdx]) continue;
                        int ng = gCost[idx] + (diagonal ? 14 : 10);
                        if (ng < gCost[nIdx]) {
                            gCost[nIdx] = ng;
                            parent[nIdx] = idx;
                            open.add(new int[]{nIdx, ng + navHeuristic(nx, ny, goal[0], goal[1])});
                        }
                    }
                }
            }
            if (goalIdx != startIdx && parent[goalIdx] == -1) return null;

            List<int[]> path = new ArrayList<>();
            for (int idx = goalIdx; idx != -1; idx = parent[idx]) {
                path.add(new int[]{idx / rows, idx % rows});
                if (idx == startIdx) break;
            }
            Collections.reverse(path);
            return path;
        }

        /** Random point in the given box that is actually walkable (falls back to the last try). */
        private float[] randomSpot(Random rand, boolean inside, int x0, int w, int y0, int h) {
            NavGrid grid = navGrid(inside);
            float tx = x0, ty = y0;
            for (int i = 0; i < 25; i++) {
                tx = x0 + rand.nextInt(w);
                ty = y0 + rand.nextInt(h);
                if (navFree(grid, Math.round(tx / NAV_CELL), Math.round(ty / NAV_CELL))) break;
            }
            return new float[]{tx, ty};
        }

        /** Moves an actor that spawned inside a wall onto the nearest walkable cell (once). */
        private void placeActor(NavActor a) {
            if (a.nav.placed) return;
            a.nav.placed = true;
            if (collidesIn(a.isInside, a.posX, a.currentY)) {
                int[] c = nearestWalkableCell(navGrid(a.isInside), Math.round(a.posX / NAV_CELL),
                        Math.round(a.currentY / NAV_CELL));
                if (c != null) {
                    a.posX = c[0] * NAV_CELL;
                    a.currentY = c[1] * NAV_CELL;
                }
            }
        }

        private void resetNav(NavAgent nav) {
            nav.path = null;
            nav.pathIndex = 0;
            nav.hasGoal = false;
            nav.unreachable = false;
        }

        /**
         * One tick of walking toward (gx, gy) in the given space. Plans a path when the goal is new or has
         * moved, then follows it at constant speed, snapping exactly onto each waypoint (no overshoot wobble).
         * pos = {x, y} is updated in place. Returns true once the end of the path has been reached.
         */
        private boolean walkToward(NavAgent nav, float[] pos, boolean inside, float gx, float gy, float speed) {
            NavGrid grid = navGrid(inside);
            long now = System.nanoTime();
            boolean goalChanged = !nav.hasGoal || nav.goalInside != inside
                    || Math.abs(nav.goalX - gx) > NAV_REPLAN_DISTANCE
                    || Math.abs(nav.goalY - gy) > NAV_REPLAN_DISTANCE;
            if (goalChanged || (nav.path == null && now - nav.planNanos > NAV_RETRY_NANOS)) {
                nav.hasGoal = true;
                nav.goalInside = inside;
                nav.goalX = gx;
                nav.goalY = gy;
                nav.planNanos = now;
                nav.path = findNavPath(grid, pos[0], pos[1], gx, gy);
                nav.pathIndex = 0;
                nav.unreachable = nav.path == null;
                if (nav.path != null && nav.path.size() > 1) {
                    // Skip the first cell if we are already past it, so a re-plan never causes a back-step
                    int[] c0 = nav.path.get(0), c1 = nav.path.get(1);
                    double cellGap = Math.hypot((c0[0] - c1[0]) * NAV_CELL, (c0[1] - c1[1]) * NAV_CELL);
                    double posGap = Math.hypot(pos[0] - c1[0] * NAV_CELL, pos[1] - c1[1] * NAV_CELL);
                    if (posGap <= cellGap) nav.pathIndex = 1;
                }
            }
            if (nav.path == null) return false;

            float startX = pos[0], startY = pos[1];
            boolean startedBlocked = collidesIn(inside, startX, startY);
            float left = speed;
            while (nav.pathIndex < nav.path.size() && left > 0f) {
                int[] cell = nav.path.get(nav.pathIndex);
                float tx = cell[0] * NAV_CELL, ty = cell[1] * NAV_CELL;
                float dx = tx - pos[0], dy = ty - pos[1];
                float dist = (float) Math.hypot(dx, dy);
                if (dist <= left) {
                    pos[0] = tx;
                    pos[1] = ty;
                    left -= dist;
                    nav.pathIndex++;
                } else {
                    pos[0] += dx / dist * left;
                    pos[1] += dy / dist * left;
                    left = 0f;
                }
            }
            // Safety: never end a step inside a wall
            if (!startedBlocked && collidesIn(inside, pos[0], pos[1])) {
                pos[0] = startX;
                pos[1] = startY;
                nav.path = null;
                nav.planNanos = now;
                return false;
            }
            return nav.pathIndex >= nav.path.size();
        }

        private float nearestDoorX(float x) {
            float[] doors = {door1X, door2X}; // the 3rd building is the storage room: NPCs never enter it
            float best = doors[0];
            for (float d : doors) {
                if (Math.abs(x - d) < Math.abs(x - best)) best = d;
            }
            return best;
        }

        private float randomDoorX() {
            float[] doors = {door1X, door2X};
            return doors[navRandom.nextInt(doors.length)];
        }

        /**
         * Walks an actor toward a destination that may be in another space or on another floor: it heads for
         * the nearest ward door, the stairs, or the exit as needed, and passes through them.
         * Returns true only when the actor has reached the final destination.
         */
        private boolean travelTo(NavActor a, boolean targetInside, int targetFloor, float tx, float ty, float speed) {
            return travelTo(a, targetInside, targetFloor, a.ward, tx, ty, speed);
        }

        /** Same, but the destination is inside a particular ward building (0 or 1). */
        private boolean travelTo(NavActor a, boolean targetInside, int targetFloor, int targetWard, float tx, float ty, float speed) {
            ensureNavGrids();
            placeActor(a);
            NavAgent nav = a.nav;
            if (System.currentTimeMillis() < nav.holdUntilMillis) return false;

            float gx = tx, gy = ty;
            int portal = PORTAL_NONE;
            boolean wrongWard = a.isInside && targetInside && a.ward != targetWard;
            if (a.isInside == targetInside && !wrongWard) {
                if (a.isInside && a.floor != targetFloor) {
                    boolean up = targetFloor > a.floor;
                    gx = up ? STAIRS_UP_GOAL_X : STAIRS_DOWN_GOAL_X;
                    gy = STAIRS_GOAL_Y;
                    portal = up ? PORTAL_STAIRS_UP : PORTAL_STAIRS_DOWN;
                }
            } else if (!a.isInside) {
                gx = targetWard == 1 ? door2X : door1X;
                gy = door1Y;
                portal = PORTAL_DOOR_IN;
            } else if (a.floor != 1) {
                gx = STAIRS_DOWN_GOAL_X;
                gy = STAIRS_GOAL_Y;
                portal = PORTAL_STAIRS_DOWN;
            } else {
                gx = EXIT_GOAL_X;
                gy = EXIT_GOAL_Y;
                portal = PORTAL_EXIT;
            }

            float[] pos = {a.posX, a.currentY};
            boolean arrived = walkToward(nav, pos, a.isInside, gx, gy, speed);
            a.posX = pos[0];
            a.currentY = pos[1];
            if (!arrived) return false;

            switch (portal) {
                case PORTAL_DOOR_IN:
                    addDoorEvent(a, targetWard, true, a.posX, a.currentY);
                    a.isInside = true;
                    a.ward = targetWard;
                    a.floor = 1;
                    a.posX = 584;
                    a.currentY = 620;
                    resetNav(nav);
                    return false;
                case PORTAL_STAIRS_UP:
                    a.floor = Math.min(3, a.floor + 1);
                    nav.holdUntilMillis = System.currentTimeMillis() + 700;
                    resetNav(nav);
                    return false;
                case PORTAL_STAIRS_DOWN:
                    a.floor = Math.max(1, a.floor - 1);
                    nav.holdUntilMillis = System.currentTimeMillis() + 700;
                    resetNav(nav);
                    return false;
                case PORTAL_EXIT:
                    a.isInside = false;
                    a.posX = a.ward == 1 ? door2X : door1X;
                    a.currentY = door1Y + 30;
                    resetNav(nav);
                    addDoorEvent(a, a.ward == 1 ? 1 : 0, false, a.posX, a.currentY);
                    a.doorHideUntil = System.currentTimeMillis() + WARD_DOOR_MILLIS;
                    nav.holdUntilMillis = a.doorHideUntil;
                    return false;
                default:
                    return true;
            }
        }

        // ---------- GUARDS ----------
        // Trash run: walk to the door of building 3, go in and bag the trash, carry it out to the pile
        private static final float TRASH_DOOR_X = 598f, TRASH_DOOR_Y = 348f;
        private static final float TRASH_PILE_X = 964f, TRASH_PILE_Y = 428f;   // inside the walled waste yard at the bottom right
        private static final long STORAGE_COLLECT_MILLIS = 4500L;
        private static final long DOOR_ANIM_MILLIS = 1500L;
        private static final Rectangle STORAGE_DOOR = new Rectangle(599, 266, 25, 26);     // the doorway of building 3 in the map art (the guard waits on the steps below it)

        /** Door leaf swinging back to show a warm lit doorway, with light spilling onto the steps. open: 0 = shut, 1 = wide open. */
        private void drawDoorOpening(Graphics2D g, Rectangle d, double open) {
            if (open <= 0.01) return;
            g.setColor(new Color(40, 30, 24));                                       // dark opening with warm light inside
            g.fillRect(d.x, d.y, d.width, d.height);
            g.setPaint(new GradientPaint(0, d.y, new Color(255, 214, 120, 230), 0, d.y + d.height, new Color(255, 170, 70, 200)));
            g.fillRect(d.x + 2, d.y + 2, d.width - 4, (int) ((d.height - 2) * open));
            g.setColor(new Color(255, 214, 120, (int) (70 * open)));                 // light spilling out onto the steps
            g.fillPolygon(new int[]{d.x + 2, d.x + d.width - 2, d.x + d.width + 16, d.x - 14},
                    new int[]{d.y + d.height, d.y + d.height, d.y + d.height + 26, d.y + d.height + 26}, 4);
            int leaf = 3 + (int) Math.round((1 - open) * (d.width - 5));            // the door leaf swings back on its hinge
            g.setColor(new Color(176, 184, 198));
            g.fillRect(d.x, d.y, leaf, d.height);
            g.setColor(new Color(36, 44, 58));
            g.fillRect(d.x + leaf - 1, d.y, 1, d.height);
        }

        // ---------- ward doors: everyone who walks into / out of building 1 or 2 now uses the door visibly ----------
        private static final long WARD_DOOR_MILLIS = 1200L;
        private static final Rectangle[] WARD_DOORS = {new Rectangle(195, 266, 25, 26), new Rectangle(396, 266, 25, 26), STORAGE_DOOR};

        private static class DoorEvent {
            NavActor actor;
            int ward;
            boolean enter;
            long start;
            float x, y;           // where he stands on the pavement in front of the door
            boolean overseer;     // the player's own walk through the door (actor is null)
            float tx;             // the pavement spot right under the door
        }
        private final List<DoorEvent> doorEvents = new CopyOnWriteArrayList<>();

        private void addDoorEvent(NavActor a, int ward, boolean enter, float x, float y) {
            DoorEvent e = new DoorEvent();
            e.actor = a;
            e.ward = ward;
            e.enter = enter;
            e.start = System.currentTimeMillis();
            e.x = x;
            e.y = y;
            doorEvents.add(e);
            if (doorEvents.size() > 24) doorEvents.remove(0);
        }

        private double doorEventOpen(DoorEvent e) {
            double p = Math.min(1.0, (System.currentTimeMillis() - e.start) / (double) WARD_DOOR_MILLIS);
            return e.enter
                    ? (p < 0.45 ? 0.0 : p < 0.65 ? (p - 0.45) / 0.2 : p > 0.88 ? (1 - p) / 0.12 : 1.0)
                    : (p < 0.1 ? p / 0.1 : p < 0.5 ? 1.0 : p < 0.72 ? (0.72 - p) / 0.22 : 0.0);
        }

        private void renderWardDoors(Graphics2D g) {
            long now = System.currentTimeMillis();
            doorEvents.removeIf(e -> now - e.start > WARD_DOOR_MILLIS + 50);
            double[] open = new double[3];
            for (DoorEvent e : doorEvents) open[e.ward] = Math.max(open[e.ward], doorEventOpen(e));
            for (int w = 0; w < 3; w++) drawDoorOpening(g, WARD_DOORS[w], open[w]);
        }

        /** The people on the steps: walking up into the door (fading into it) or coming out of it and down to the pavement. */
        private void renderDoorGhosts(Graphics2D g) {
            long now = System.currentTimeMillis();
            for (DoorEvent e : doorEvents) {
                double p = Math.min(1.0, (now - e.start) / (double) WARD_DOOR_MILLIS);
                double walk = e.enter ? Math.min(1.0, p / 0.65) : 1.0 - Math.max(0.0, Math.min(1.0, (p - 0.2) / 0.8));
                double alpha = e.enter ? 1.0 - Math.max(0.0, Math.min(1.0, (p - 0.5) / 0.2)) : Math.max(0.0, Math.min(1.0, (p - 0.08) / 0.2));
                double rise = (e.y + PLAYER_HEIGHT) - (WARD_DOORS[e.ward].y + WARD_DOORS[e.ward].height);
                Graphics2D gg = (Graphics2D) g.create();
                gg.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) Math.max(0.0, Math.min(1.0, alpha))));
                gg.translate(e.overseer ? (e.tx - e.x) * walk : 0, -walk * rise);
                int x = (int) e.x, y = (int) e.y;
                NavActor a = e.actor;
                if (e.overseer) {
                    renderOverseer(gg, x, y);
                } else if (a instanceof PatientData) {
                    PatientData pd = (PatientData) a;
                    renderPatientWithSpriteAndHealth(gg, x, y, nameOf(pd), pd.need, pd.hp, pd.isFemale, pd);
                } else if (a instanceof DoctorData) {
                    renderDoctor(gg, x, y, "Dr. " + nameOf(a), (DoctorData) a);
                } else if (a instanceof GuardData) {
                    renderGuardian(gg, x, y, nameOf(a), (GuardData) a);
                }
                gg.dispose();
            }
        }

        private boolean hiddenAtDoor(NavActor a) {
            return a.doorHideUntil != 0L && System.currentTimeMillis() < a.doorHideUntil;
        }

        /** The storage room door: swings open for a guard going in or out, spills warm light, and shows a bagging progress bar while he is inside. */
        private void renderStorageDoor(Graphics2D g) {
            long now = System.currentTimeMillis();
            double open = 0;
            boolean inside = false;
            double progress = 0;
            for (GuardData gd : guards) {
                if (gd.doorPhase != 0) {
                    double p = Math.min(1.0, (now - gd.doorPhaseStart) / (double) DOOR_ANIM_MILLIS);
                    double o = gd.doorPhase == 1
                            ? (p < 0.5 ? 0.0 : p < 0.68 ? (p - 0.5) / 0.18 : p > 0.9 ? (1 - p) / 0.1 : 1.0)      // opens as he reaches it, closes behind him
                            : (p < 0.1 ? p / 0.1 : p < 0.5 ? 1.0 : p < 0.72 ? (0.72 - p) / 0.22 : 0.0);          // opens for him, closes once he is out
                    open = Math.max(open, o);
                } else if (gd.inStorage) {
                    inside = true;
                    progress = Math.min(1.0, (now - gd.storageStartMillis) / (double) storageTotalMillis());
                }
            }
            Rectangle d = STORAGE_DOOR;
            drawDoorOpening(g, d, open);
            if (inside) {                                                                // door shut, light under it, bagging bar above
                boolean flick = (now / 140) % 5 != 0;
                if (flick) {
                    g.setColor(new Color(255, 200, 100, 200));
                    g.fillRect(d.x + 2, d.y + d.height - 2, d.width - 4, 2);
                }
                int bw = 40, bh = 9, bx = d.x + d.width / 2 - bw / 2, by = d.y - 14;
                g.setColor(new Color(10, 20, 28, 225));
                g.fillRoundRect(bx, by, bw, bh, 5, 5);
                g.setColor(new Color(244, 153, 75));
                g.fillRoundRect(bx + 1, by + 1, (int) Math.round((bw - 2) * progress), bh - 2, 4, 4);
                g.setFont(new Font("SansSerif", Font.BOLD, 8));
                g.setColor(new Color(247, 245, 236));
                g.drawString("BAGGING", bx + 6, by - 2);
                for (int i = 0; i < 3; i++) {                                            // little dust puffs drifting from the door
                    double ph = ((now / 900.0) + i / 3.0) % 1.0;
                    g.setColor(new Color(220, 220, 215, (int) (140 * (1 - ph))));
                    int r = 2 + (int) (ph * 3);
                    g.fillOval((int) (d.x + 4 + i * 8 + Math.sin(ph * 6 + i) * 3) - r, (int) (d.y + d.height - 4 - ph * 14) - r, r * 2, r * 2);
                }
            }
        }

        /** A guard on the steps: walks up to the door and vanishes into it, or comes out of it and walks down to the pavement carrying the bag. */
        private void renderGuardDoorway(Graphics2D g, GuardData gd) {
            double p = Math.min(1.0, (System.currentTimeMillis() - gd.doorPhaseStart) / (double) DOOR_ANIM_MILLIS);
            double walk = gd.doorPhase == 1 ? Math.min(1.0, p / 0.75)                                     // 0 = at the pavement, 1 = at the door
                    : 1.0 - Math.max(0.0, Math.min(1.0, (p - 0.2) / 0.8));
            double alpha = gd.doorPhase == 1 ? 1.0 - Math.max(0.0, Math.min(1.0, (p - 0.62) / 0.2))      // fades into the doorway
                    : Math.max(0.0, Math.min(1.0, (p - 0.08) / 0.2));                                     // fades out of it
            double rise = (gd.currentY + PLAYER_HEIGHT) - (STORAGE_DOOR.y + STORAGE_DOOR.height);           // from the pavement up to the door sill
            Graphics2D gg = (Graphics2D) g.create();
            gg.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) Math.max(0.0, Math.min(1.0, alpha))));
            gg.translate(0, -walk * rise);
            renderGuardian(gg, (int) gd.posX, (int) gd.currentY, nameOf(gd), gd);
            gg.dispose();
        }


        // ---------- a guard's trash run INSIDE the storage room: walks in from the exit door, bags the trash, walks back out ----------
        private List<float[]> storageRoute = null;       // waypoints from the exit door to the bagging spot
        private float[] storageRouteCum = null;
        private float storageRouteLen = 0f, storageBagX = 520f, storageBagY = 468f;
        private static final float STORAGE_GUARD_SPEED = 95f;      // pixels per second

        private boolean storageFree(int x, int y) {
            Rectangle b = actorBoundsAt(x, y);
            return b.x >= 0 && b.y >= 0 && b.x + b.width <= WORLD_WIDTH && b.y + b.height <= WORLD_HEIGHT && !intersectsAny(b, storageSolids);
        }

        private boolean storageLineFree(float x0, float y0, float x1, float y1) {
            float d = (float) Math.hypot(x1 - x0, y1 - y0);
            int n = Math.max(1, (int) (d / 3f));
            for (int i = 0; i <= n; i++) {
                if (!storageFree(Math.round(x0 + (x1 - x0) * i / n), Math.round(y0 + (y1 - y0) * i / n))) return false;
            }
            return true;
        }

        /** Works out (once) a clear walking route round the racks from the exit door to the spot nearest the trash. */
        private void ensureStorageRoute() {
            if (storageRoute != null) return;
            final int S = 6;
            int cols = WORLD_WIDTH / S + 1, rows = WORLD_HEIGHT / S + 1;
            int sx = storageSpawnX / S, sy = storageSpawnY / S;
            int[] parent = new int[cols * rows];
            java.util.Arrays.fill(parent, -2);
            java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
            parent[sy * cols + sx] = -1;
            queue.add(sy * cols + sx);
            int best = sy * cols + sx;
            double bestD = Double.MAX_VALUE;
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
            while (!queue.isEmpty()) {
                int cur = queue.poll();
                int cx = cur % cols, cy = cur / cols;
                double d = Math.hypot(cx * S - storageBagX, cy * S - storageBagY);
                if (d < bestD) { bestD = d; best = cur; }
                for (int[] dd : dirs) {
                    int nx = cx + dd[0], ny = cy + dd[1];
                    if (nx < 0 || ny < 0 || nx >= cols || ny >= rows || parent[ny * cols + nx] != -2) continue;
                    if (!storageFree(nx * S, ny * S)) continue;
                    if (dd[0] != 0 && dd[1] != 0 && (!storageFree((cx + dd[0]) * S, cy * S) || !storageFree(cx * S, (cy + dd[1]) * S))) continue;   // no cutting corners
                    parent[ny * cols + nx] = cur;
                    queue.add(ny * cols + nx);
                }
            }
            List<float[]> raw = new ArrayList<>();
            for (int cur = best; cur != -1; cur = parent[cur]) raw.add(0, new float[]{(cur % cols) * S, (cur / cols) * S});
            raw.set(0, new float[]{storageSpawnX, storageSpawnY});
            List<float[]> route = new ArrayList<>();                    // string-pull: skip waypoints that have a clear straight line
            route.add(raw.get(0));
            int i = 0;
            while (i < raw.size() - 1) {
                int j = raw.size() - 1;
                while (j > i + 1 && !storageLineFree(raw.get(i)[0], raw.get(i)[1], raw.get(j)[0], raw.get(j)[1])) j--;
                route.add(raw.get(j));
                i = j;
            }
            storageRouteCum = new float[route.size()];
            for (int k = 1; k < route.size(); k++) {
                storageRouteCum[k] = storageRouteCum[k - 1] + (float) Math.hypot(route.get(k)[0] - route.get(k - 1)[0], route.get(k)[1] - route.get(k - 1)[1]);
            }
            storageRouteLen = storageRouteCum[route.size() - 1];
            float[] end = route.get(route.size() - 1);
            storageBagX = end[0];
            storageBagY = end[1];
            storageRoute = route;
        }

        private long storageWalkMillis() {
            ensureStorageRoute();
            return Math.max(700L, (long) (storageRouteLen / STORAGE_GUARD_SPEED * 1000f));
        }

        private long storageTotalMillis() {
            return 2 * storageWalkMillis() + STORAGE_COLLECT_MILLIS;
        }

        /** Where the route is after walking dist pixels, and which way he is heading. */
        private float[] storageRoutePoint(float dist) {
            dist = Math.max(0f, Math.min(storageRouteLen, dist));
            for (int k = 1; k < storageRoute.size(); k++) {
                if (dist <= storageRouteCum[k] || k == storageRoute.size() - 1) {
                    float[] a = storageRoute.get(k - 1), b = storageRoute.get(k);
                    float seg = Math.max(0.001f, storageRouteCum[k] - storageRouteCum[k - 1]);
                    float t = Math.max(0f, Math.min(1f, (dist - storageRouteCum[k - 1]) / seg));
                    return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, b[0] - a[0], b[1] - a[1]};
                }
            }
            float[] e = storageRoute.get(storageRoute.size() - 1);
            return new float[]{e[0], e[1], 0f, 1f};
        }

        /** Moves the guard through his trash run inside the storage room. Returns false when the run is over and he should leave. */
        private boolean updateStorageGuard(GuardData g) {
            ensureStorageRoute();
            long el = System.currentTimeMillis() - g.storageStartMillis;
            long walk = storageWalkMillis(), bag = STORAGE_COLLECT_MILLIS;
            if (el >= 2 * walk + bag) return false;
            boolean walking;
            float[] pt;
            boolean back = false;
            if (el < walk) {
                pt = storageRoutePoint(storageRouteLen * el / walk);
                walking = true;
                g.carrying = false;
                g.storageBags = 3;
            } else if (el < walk + bag) {
                pt = storageRoutePoint(storageRouteLen);
                walking = false;
                g.carrying = false;
                g.storageBags = 3 - Math.min(3, (int) (3 * (el - walk) / bag));        // he bags them one by one
                g.facing = FACE_RIGHT;
            } else {
                pt = storageRoutePoint(storageRouteLen * (1f - (float) (el - walk - bag) / walk));
                walking = true;
                back = true;
                g.carrying = true;                                                     // the full bag in his hands
                g.storageBags = 0;
            }
            g.storageX = pt[0];
            g.storageY = pt[1];
            if (walking) {
                float dx = back ? -pt[2] : pt[2], dy = back ? -pt[3] : pt[3];
                g.facing = Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? FACE_LEFT : FACE_RIGHT) : (dy < 0 ? FACE_UP : FACE_DOWN);
                long nn = System.nanoTime();
                if (nn - g.lastMoveNanos > GUARD_WALK_HOLD_NANOS) g.walkStartNanos = nn;
                g.lastMoveNanos = nn;
            }
            return true;
        }

        private void updateGuard(GuardData g) {
            if (g == talkTarget) return;
            if (g.entering) {
                g.entering = walkInThroughGate(g);
                g.facing = FACE_UP;
                long nn = System.nanoTime();
                if (nn - g.lastMoveNanos > GUARD_WALK_HOLD_NANOS) g.walkStartNanos = nn;
                g.lastMoveNanos = nn;
                return;
            }
            if (g.doorPhase != 0) {   // stepping through the storage room door (see renderStorageDoor)
                long nowMs = System.currentTimeMillis();
                g.facing = g.doorPhase == 1 ? FACE_UP : FACE_DOWN;
                long nn = System.nanoTime();
                if (nn - g.lastMoveNanos > GUARD_WALK_HOLD_NANOS) g.walkStartNanos = nn;
                g.lastMoveNanos = nn;
                if (nowMs - g.doorPhaseStart >= DOOR_ANIM_MILLIS) {
                    if (g.doorPhase == 1) {
                        g.inStorage = true;
                        g.storageStartMillis = nowMs;
                    }
                    g.doorPhase = 0;
                }
                return;
            }
            if (g.inStorage) {   // inside building 3: walks in from the exit door, bags the trash, walks back out
                if (!updateStorageGuard(g)) {
                    g.inStorage = false;
                    g.carrying = true;
                    g.storageBags = 3;
                    g.taskState = 3;
                    g.posX = TRASH_DOOR_X;
                    g.currentY = TRASH_DOOR_Y;
                    g.facing = FACE_DOWN;
                    g.doorPhase = 2;                       // steps back out through the door with the bag
                    g.doorPhaseStart = System.currentTimeMillis();
                    resetNav(g.nav);
                    currentEvent = "Guard came out of the storage room with the trash.";
                }
                return;
            }
            ensureNavGrids();
            placeActor(g);
            if (g.taskState == 10) {
                updateCalledGuard(g);
                return;
            }
            if (g.isInside) {
                updateGuardInside(g);
                return;
            }

            if (g.taskState == 0 && g.duty != 0 && g.escortTarget == null) pickCleanJob(g);

            float goalX, goalY;
            if (g.taskState == 2) {
                goalX = TRASH_DOOR_X;
                goalY = TRASH_DOOR_Y;
            } else if (g.taskState == 3) {
                goalX = TRASH_PILE_X;
                goalY = TRASH_PILE_Y;
            } else if (g.taskState == 6 || g.taskState == 7) {
                PatientData t = g.escortTarget;
                boolean over = t == null || !patients.contains(t) || t.leaving
                        || (g.taskState == 6 && !t.escaping)
                        || (g.taskState == 7 && !t.escorted);
                if (over) {
                    g.escortTarget = null;
                    g.taskState = 0;
                    g.roamPicked = false;
                    resetNav(g.nav);
                    return;
                }
                if (t.isInside) {                // the resident is in a ward: follow them in through the door
                    float sx = g.posX, sy = g.currentY;
                    boolean si = g.isInside;
                    travelTo(g, true, t.floor, t.ward, t.posX, t.currentY, g.taskState == 6 ? 2.1f : 1.3f);
                    guardAfterMove(g, sx, sy, si, g.floor);
                    return;
                }
                goalX = t.posX;
                goalY = t.currentY;
                double gap = Math.hypot(goalX - g.posX, goalY - g.currentY);
                if (g.taskState == 6 && gap <= 22) {       // caught!
                    t.escaping = false;
                    t.escorted = true;
                    g.taskState = 7;
                    resetNav(g.nav);
                    String msg = nameOf(g) + " stopped " + nameOf(t) + " and is escorting them back inside.";
                    currentEvent = msg;
                    addNotice(msg, new Color(245, 200, 112));
                    return;
                }
                if (g.taskState == 7 && gap <= 20) return;   // walking alongside: let the resident lead
            } else if (g.taskState == 8 || g.taskState == 9) {
                Object ct = g.cleanTarget;
                boolean valid = ct != null && (g.taskState == 8 ? puddles.contains(ct) : leafPiles.contains(ct));
                if (!valid) {
                    g.cleanTarget = null;
                    g.cleanStartMillis = 0L;
                    g.taskState = 0;
                    g.roamPicked = false;
                    resetNav(g.nav);
                    return;
                }
                goalX = (g.taskState == 8 ? ((Puddle) ct).x : ((LeafPile) ct).x) - 13f;
                goalY = (g.taskState == 8 ? ((Puddle) ct).y : ((LeafPile) ct).y) - 26f;
                if (Math.abs(g.posX - goalX) <= 8f && Math.abs(g.currentY - goalY) <= 8f) {
                    long workNow = System.currentTimeMillis();
                    if (g.cleanStartMillis == 0L) g.cleanStartMillis = workNow;
                    if (workNow - g.cleanStartMillis >= 1400L) {            // done scrubbing / sweeping
                        if (g.taskState == 8) {
                            puddles.remove(ct);
                            score += 5;
                        } else {
                            LeafPile done = (LeafPile) ct;
                            leafPiles.remove(done);
                            score += 2 * done.count;
                        }
                        g.cleanTarget = null;
                        g.cleanStartMillis = 0L;
                        g.taskState = 0;
                        g.roamPicked = false;
                        resetNav(g.nav);
                    }
                    return;
                }
                g.cleanStartMillis = 0L;
            } else {
                long nowG = System.currentTimeMillis();
                if (g.wantsIn && nowG > g.indoorUntilMillis) g.wantsIn = false;
                if (g.wantsIn) {                 // off to patrol inside a ward
                    float sx = g.posX, sy = g.currentY;
                    boolean si = g.isInside;
                    travelTo(g, true, 1, g.patrolWard, 580f, 470f, 0.9f);
                    if (g.isInside) {
                        g.wantsIn = false;
                        g.exitPicked = false;
                        g.roamPicked = false;
                        g.patrolFloor = 1;
                    }
                    guardAfterMove(g, sx, sy, si, g.floor);
                    return;
                }
                if (!g.roamPicked || nowG - g.roamTimer > 7000) {
                    g.roamPicked = true;
                    g.roamTimer = nowG;
                    if (g.duty == 0 && g.escortTarget == null && g.rand.nextInt(100) < 16) {   // sometimes: walk a round inside the wards
                        g.wantsIn = true;
                        g.patrolWard = g.rand.nextInt(2);
                        g.indoorUntilMillis = nowG + 26_000L + g.rand.nextInt(20_000);
                        return;
                    }
                    float[] spot = randomSpot(g.rand, false, 200, 750, 410, 90);
                    g.targetX = spot[0];
                    g.targetY = spot[1];
                }
                goalX = g.targetX;
                goalY = g.targetY;
            }

            float step = g.taskState == 6 ? 2.1f : g.taskState == 7 ? 1.3f : (g.taskState > 0) ? 1.5f : 0.6f;
            float startX = g.posX, startY = g.currentY;
            float[] pos = {startX, startY};
            boolean arrived = walkToward(g.nav, pos, false, goalX, goalY, step);
            g.posX = pos[0];
            g.currentY = pos[1];

            if (g.nav.unreachable && g.taskState != 0) {
                if (g.carrying) stackedTrashCount++;   // can't reach the pile: dump it where he stands
                g.carrying = false;
                g.escortTarget = null;
                g.cleanTarget = null;
                g.cleanStartMillis = 0L;
                g.taskState = 0; // unreachable job: drop it instead of pushing against a wall
                g.roamPicked = false;
                resetNav(g.nav);
                return;
            }

            // Facing / animation state, with hysteresis so diagonal steps don't flicker
            float movedX = g.posX - startX, movedY = g.currentY - startY;
            if (movedX != 0f || movedY != 0f) {
                updateGuardFlashlightAim(g, movedX, movedY);
                float ax = Math.abs(movedX), ay = Math.abs(movedY);
                if (ax > ay * 1.25f) g.facing = movedX < 0 ? FACE_LEFT : FACE_RIGHT;
                else if (ay > ax * 1.25f) g.facing = movedY < 0 ? FACE_UP : FACE_DOWN;
                long now = System.nanoTime();
                if (now - g.lastMoveNanos > GUARD_WALK_HOLD_NANOS) g.walkStartNanos = now;
                g.lastMoveNanos = now;
            }

            // Task hand-offs when the guard has reached the end of its path
            if (g.taskState == 2 && (arrived || (Math.abs(g.posX - TRASH_DOOR_X) <= 6f && Math.abs(g.currentY - TRASH_DOOR_Y) <= 6f))) {
                g.posX = TRASH_DOOR_X;                 // steps into building 3 (door animation first, then he is "inside")
                g.currentY = TRASH_DOOR_Y;
                g.doorPhase = 1;
                g.doorPhaseStart = System.currentTimeMillis();
                g.taskState = 5;
                resetNav(g.nav);
                currentEvent = "Guard went into the storage room to collect the trash.";
            } else if (g.taskState == 3 && (arrived || (Math.abs(g.posX - TRASH_PILE_X) <= 6f && Math.abs(g.currentY - TRASH_PILE_Y) <= 6f))) {
                stackedTrashCount++;
                g.carrying = false;
                g.taskState = 0;
                g.roamPicked = false;
                resetNav(g.nav);
            }
        }

        // ---------- calling a guard / the key-4 choice ----------
        private boolean callMenuOpen = false;
        private long callMenuSince = 0L;

        private void openCallMenu() {
            if (transitionActive() || endScreenOpen || isStorageRoom()) {
                if (isStorageRoom()) callDoctorToOverseer();
                return;
            }
            callMenuOpen = !callMenuOpen;
            callMenuSince = System.currentTimeMillis();
        }

        private void callMenuKey(int keyCode) {
            if (keyCode == KeyEvent.VK_1 || keyCode == KeyEvent.VK_NUMPAD1) {
                callMenuOpen = false;
                callDoctorToOverseer();
            } else if (keyCode == KeyEvent.VK_2 || keyCode == KeyEvent.VK_NUMPAD2) {
                callMenuOpen = false;
                callGuardToOverseer();
            } else if (keyCode == KeyEvent.VK_4 || keyCode == KeyEvent.VK_ESCAPE || keyCode == KeyEvent.VK_Q) {
                callMenuOpen = false;
            }
        }

        private GuardData calledGuard() {
            for (GuardData g : guards) if (g.taskState == 10) return g;
            return null;
        }

        /** Sends the nearest free guard to the overseer (or sends the one already called back to his patrol). */
        private void callGuardToOverseer() {
            tutGuardCalled = true;
            GuardData old = calledGuard();
            if (old != null) {
                old.taskState = 0;
                old.roamPicked = false;
                old.exitPicked = false;
                resetNav(old.nav);
                currentEvent = nameOf(old) + " went back to patrol.";
                addNotice(currentEvent, new Color(163, 188, 196));
                return;
            }
            boolean ovIn = insideBuilding != null && !isStorageRoom();
            GuardData best = null;
            double bestDist = Double.MAX_VALUE;
            for (GuardData g : guards) {
                if ((g.taskState != 0 && g.taskState != 8 && g.taskState != 9) || g.inStorage || g.entering || g.escortTarget != null) continue;
                double d = Math.hypot(g.posX - overseerX, g.currentY - overseerY) + (g.isInside != ovIn ? 300 : 0)
                        + (ovIn && g.isInside && (g.floor != currentFloor || g.ward != currentWard()) ? 150 : 0);
                if (d < bestDist) {
                    bestDist = d;
                    best = g;
                }
            }
            if (best == null) {
                currentEvent = "No guard is free right now - they are all busy.";
                return;
            }
            best.taskState = 10;
            best.cleanTarget = null;
            best.cleanStartMillis = 0L;
            best.wantsIn = false;
            best.calledUntilMillis = System.currentTimeMillis() + CALL_HOLD_MILLIS;
            resetNav(best.nav);
            currentEvent = nameOf(best) + " is coming to you. Press 4 then 2 to send him back.";
            addNotice(currentEvent, new Color(132, 207, 228));
        }

        /** A called guard walks to the overseer and stands by, and still runs after anyone who tries to escape. */
        private void updateCalledGuard(GuardData g) {
            long now = System.currentTimeMillis();
            if (now > g.calledUntilMillis) {
                g.taskState = 0;
                g.roamPicked = false;
                g.exitPicked = false;
                g.indoorUntilMillis = 0L;
                resetNav(g.nav);
                return;
            }
            float sx = g.posX, sy = g.currentY;
            boolean si = g.isInside;
            int sf = g.floor;
            boolean ovIn = insideBuilding != null && !isStorageRoom();
            float tx = ovIn ? overseerX + 40f : overseerX + 40f, ty = overseerY;
            boolean sameSpace = g.isInside == ovIn && (!ovIn || (g.floor == currentFloor && g.ward == currentWard()));
            double gap = sameSpace ? Math.hypot(g.posX - overseerX, g.currentY - overseerY) : Double.MAX_VALUE;
            if (gap > 62.0) {
                if (ovIn) travelTo(g, true, currentFloor, currentWard(), tx, ty, 1.9f);
                else travelTo(g, false, 1, tx, ty, 1.9f);
            } else {
                double dx = overseerX - g.posX, dy = overseerY - g.currentY;      // stands next to the overseer, facing the same way
                g.facing = Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? FACE_LEFT : FACE_RIGHT) : FACE_DOWN;
            }
            guardAfterMove(g, sx, sy, si, sf);
        }

        private int freeDoctorCount() {
            int n = 0;
            for (DoctorData d : doctors) if (d.state == 3 || (d.treatStartMillis == 0L && !d.entering && !d.sendInside)) n++;
            return n;
        }

        private int freeGuardCount() {
            int n = 0;
            for (GuardData g : guards) if (g.taskState == 10 || ((g.taskState == 0 || g.taskState == 8 || g.taskState == 9) && !g.inStorage && !g.entering && g.escortTarget == null)) n++;
            return n;
        }

        private void renderCallMenu(Graphics2D g) {
            if (System.currentTimeMillis() - callMenuSince > 15000L) { callMenuOpen = false; return; }
            int w = 520, h = 168, x = (WORLD_WIDTH - w) / 2, y = (WORLD_HEIGHT - h) / 2 - 40;
            g.setColor(new Color(0, 0, 0, 90));
            g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            g.setColor(new Color(10, 20, 28, 240));
            g.fillRoundRect(x, y, w, h, 16, 16);
            g.setColor(new Color(244, 153, 75));
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(x, y, w, h, 16, 16);
            g.setStroke(new BasicStroke(1f));
            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            g.drawString("WHO DO YOU WANT TO CALL?", x + 22, y + 32);
            boolean docOut = false;
            for (DoctorData d : doctors) if (d.state == 3) docOut = true;
            boolean guardOut = calledGuard() != null;
            String[] labels = {docOut ? "Send doctor back" : "Call a doctor", guardOut ? "Send guard back" : "Call a guard"};
            String[] subs = {"Heals sick residents", "Stops runaways, stays by you"};
            int[] free = {freeDoctorCount(), freeGuardCount()};
            boolean[] out = {docOut, guardOut};
            for (int i = 0; i < 2; i++) {
                int bx = x + 20 + i * 250;
                g.setColor(new Color(28, 46, 62, 245));
                g.fillRoundRect(bx, y + 48, 230, 82, 12, 12);
                g.setColor(new Color(244, 153, 75, 190));
                g.drawRoundRect(bx, y + 48, 230, 82, 12, 12);
                g.setFont(new Font("SansSerif", Font.BOLD, 34));
                g.setColor(new Color(244, 153, 75));
                g.drawString(String.valueOf(i + 1), bx + 16, y + 102);
                g.setFont(new Font("SansSerif", Font.BOLD, 16));
                g.setColor(new Color(244, 244, 236));
                g.drawString(labels[i], bx + 56, y + 80);
                g.setFont(new Font("SansSerif", Font.PLAIN, 12));
                g.setColor(new Color(163, 188, 196));
                g.drawString(subs[i], bx + 56, y + 98);
                g.setFont(new Font("SansSerif", Font.BOLD, 12));
                boolean any = free[i] > 0;
                g.setColor(out[i] ? new Color(132, 207, 228) : any ? new Color(132, 214, 165) : new Color(238, 128, 118));
                g.drawString(out[i] ? "on the way / with you" : any ? free[i] + " available" : "all busy right now", bx + 56, y + 118);
            }
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            g.setColor(new Color(151, 177, 188));
            g.drawString("PRESS  1  OR  2          4 / ESC  CANCEL", x + 22, y + h - 14);
        }

        /** Facing + walk animation after a guard moved (ignores the instant hops through doors and stairs). */
        private void guardAfterMove(GuardData g, float startX, float startY, boolean startInside, int startFloor) {
            if (g.isInside != startInside || g.floor != startFloor) return;
            float movedX = g.posX - startX, movedY = g.currentY - startY;
            if ((movedX != 0f || movedY != 0f) && Math.abs(movedX) < 12f && Math.abs(movedY) < 12f) {
                updateGuardFlashlightAim(g, movedX, movedY);
                float ax = Math.abs(movedX), ay = Math.abs(movedY);
                if (ax > ay * 1.25f) g.facing = movedX < 0 ? FACE_LEFT : FACE_RIGHT;
                else if (ay > ax * 1.25f) g.facing = movedY < 0 ? FACE_UP : FACE_DOWN;
                long now = System.nanoTime();
                if (now - g.lastMoveNanos > GUARD_WALK_HOLD_NANOS) g.walkStartNanos = now;
                g.lastMoveNanos = now;
            }
        }

        /** A guard inside a ward: follows a runaway / escorted resident, otherwise patrols the rooms for a while and walks back out. */
        private void updateGuardInside(GuardData g) {
            long now = System.currentTimeMillis();
            float sx = g.posX, sy = g.currentY;
            boolean si = g.isInside;
            int sf = g.floor;
            if (g.taskState == 6 || g.taskState == 7) {
                PatientData t = g.escortTarget;
                boolean over = t == null || !patients.contains(t) || t.leaving
                        || (g.taskState == 6 && !t.escaping) || (g.taskState == 7 && !t.escorted);
                if (over) {
                    g.escortTarget = null;
                    g.taskState = 0;
                    g.roamPicked = false;
                    g.exitPicked = false;
                    g.indoorUntilMillis = now + 9000L;       // look around the ward for a moment, then head back out
                    resetNav(g.nav);
                    return;
                }
                boolean same = t.isInside && t.floor == g.floor && t.ward == g.ward;
                double gap = same ? Math.hypot(t.posX - g.posX, t.currentY - g.currentY) : Double.MAX_VALUE;
                if (g.taskState == 6 && gap <= 22) {          // caught inside the building
                    t.escaping = false;
                    t.escorted = true;
                    g.taskState = 7;
                    resetNav(g.nav);
                    String msg = nameOf(g) + " stopped " + nameOf(t) + " and is escorting them back to their room.";
                    currentEvent = msg;
                    addNotice(msg, new Color(245, 200, 112));
                    return;
                }
                if (g.taskState == 7 && gap <= 20) return;      // walking alongside: let the resident lead
                travelTo(g, t.isInside, t.floor, t.ward, t.posX, t.currentY, g.taskState == 6 ? 2.1f : 1.3f);
            } else if (g.taskState != 0 || g.duty != 0 || now > g.indoorUntilMillis) {
                if (!g.exitPicked) {                             // time to go back out to the walkway
                    g.exitPicked = true;
                    float[] spot = randomSpot(g.rand, false, 200, 750, 410, 90);
                    g.targetX = spot[0];
                    g.targetY = spot[1];
                }
                travelTo(g, false, 1, g.targetX, g.targetY, g.taskState > 0 ? 1.5f : 0.9f);
                if (!g.isInside) {
                    g.roamPicked = true;
                    g.roamTimer = now;
                }
            } else {
                g.exitPicked = false;
                if (!g.roamPicked || now - g.roamTimer > 6500) {
                    g.roamPicked = true;
                    g.roamTimer = now;
                    float[] spot = randomSpot(g.rand, true, 180, 780, 280, 220);
                    g.targetX = spot[0];
                    g.targetY = spot[1];
                    if (g.rand.nextInt(100) < 30) g.patrolFloor = 1 + g.rand.nextInt(3);
                }
                travelTo(g, true, g.patrolFloor, g.ward, g.targetX, g.targetY, 0.7f);
            }
            guardAfterMove(g, sx, sy, si, sf);
        }

        /** Slowly swings the guard's flashlight toward the direction they are walking. */
        private void updateGuardFlashlightAim(GuardData guard, float moveX, float moveY) {
            double desiredAngle = Math.atan2(moveY, moveX);
            double angleDifference = Math.atan2(
                    Math.sin(desiredAngle - guard.flashlightAngle),
                    Math.cos(desiredAngle - guard.flashlightAngle));
            double maxTurnPerUpdate = 0.2;
            guard.flashlightAngle += Math.max(-maxTurnPerUpdate, Math.min(maxTurnPerUpdate, angleDifference));
        }

        // ---------- PATIENTS ----------
        private void updatePatientMovement(PatientData p) {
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

        private boolean isPatientBeingChased(PatientData p) {
            for (GuardData g : guards) {
                if (g.escortTarget == p && (g.taskState == 6 || g.taskState == 7)) return true;
            }
            return false;
        }

        /** Sends the nearest free guard after a resident who is heading for the gate. */
        private boolean dispatchGuardToRunaway(PatientData p) {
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

        // ---------- CRITICAL CONDITION, BED REST + SOCIAL ACTIVITIES ----------
        private static final float CRITICAL_HP = 30f;          // sick AND this weak = needs intensive care
        private static final float REST_HP_LOW = 40f;          // this weak: go to your own bed and lie down
        private static final float REST_HP_DONE = 75f;         // ...until you're back up to this
        private static final float REST_HEAL_PER_TICK = 0.025f;
        private static final String[] GAME_NAMES = {"Chess", "Cards", "Ball toss", "Chat", "Basketball"};
        private static final String[][] GAME_LINES = {
                {"Your move.", "Hmm... let me think.", "Check!", "Careful with that knight.", "Is that a trap?", "Checkmate in three...", "You always open like that."},
                {"Read 'em and weep!", "Go fish?", "I fold.", "Deal again.", "Full house!", "Are you bluffing?", "Last card, last chance."},
                {"Nice catch!", "Over here!", "Whoa, too high!", "Again!", "Bounce it!", "Butterfingers!", "Catch!"},
                {"Did you hear that?", "I miss home too.", "Tell me more.", "Ha, really?", "Remember the market?", "What's the first thing you'll eat?", "Rain again..."},
                {"Pass it here!", "Nice shot!", "Defence!", "Too easy!", "Game point!", "Splash!", "Rebound!", "Ankle-breaker!"}};
        // the basketball court painted on map_bg2.png (world pixels): hoops at x 750 and x 1030, centre line at y 152
        private static final float COURT_HOOP_LEFT_X = 752f, COURT_HOOP_RIGHT_X = 1030f, COURT_HOOP_Y = 152f;

        private boolean basketballBusy() {
            for (PatientData q : patients) if (q.playKind == 4 && q.playState != 0) return true;
            return false;
        }

        private boolean isCritical(PatientData p) {
            return !p.leaving && !p.arriving && !p.exiting && p.hp < CRITICAL_HP && !p.need.equals("HEALTHY");
        }

        private boolean freeToSocialise(PatientData p) {
            return p != talkTarget && !p.leaving && !p.arriving && !p.exiting && !p.escaping && !p.escorted
                    && !p.orderedToRoom && !p.resting && p.need.equals("HEALTHY") && p.canteenState == 0 && !isPatientBeingTended(p);
        }

        /** Looks for a free partner and sends both off to play something together. */
        private boolean tryStartPlay(PatientData p, long nowMs) {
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

        private void resetPlay(PatientData x, long now) {
            x.playState = 0;
            x.playPartner = null;
            x.playReady = false;
            x.playHost = false;
            x.roamTimer = now;
        }

        private void endPlay(PatientData p, boolean completed) {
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
        private boolean updatePlay(PatientData p, long nowMs) {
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

        private void drawSpeechBubble(Graphics2D g, String text, int cx, int top) {
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            int w = g.getFontMetrics().stringWidth(text) + 14, h = 18;
            int x = Math.max(6, Math.min(WORLD_WIDTH - w - 6, cx - w / 2));
            g.setColor(new Color(250, 248, 240, 235));
            g.fillRoundRect(x, top, w, h, 10, 10);
            g.fillPolygon(new int[]{cx - 4, cx + 4, cx}, new int[]{top + h - 1, top + h - 1, top + h + 5}, 3);
            g.setColor(new Color(60, 70, 80));
            g.drawString(text, x + 7, top + 13);
        }

        private void drawTinyTable(Graphics2D g, int cx, int by) {
            g.setColor(new Color(110, 78, 48));
            g.fillRect(cx - 12, by + 8, 24, 3);
            g.fillRect(cx - 10, by + 11, 3, 8);
            g.fillRect(cx + 7, by + 11, 3, 8);
        }

        // ---- little drawing helpers for the games ----
        private void drawHeartIcon(Graphics2D g, int x, int y, int r, Color c) {
            g.setColor(c);
            g.fillOval(x - r, y - r, r + 1, r + 1);
            g.fillOval(x, y - r, r + 1, r + 1);
            g.fillPolygon(new int[]{x - r, x + r + 1, x}, new int[]{y - r / 2 + 1, y - r / 2 + 1, y + r + 1}, 3);
        }

        private void drawNoteIcon(Graphics2D g, int x, int y, Color c) {
            g.setColor(c);
            g.fillOval(x - 2, y, 4, 3);
            g.drawLine(x + 1, y + 1, x + 1, y - 7);
            g.drawLine(x + 1, y - 7, x + 4, y - 5);
        }

        private void drawSparkle(Graphics2D g, int x, int y, int r, Color c) {
            g.setColor(c);
            g.drawLine(x - r, y, x + r, y);
            g.drawLine(x, y - r, x, y + r);
            g.drawLine(x - r / 2, y - r / 2, x + r / 2, y + r / 2);
            g.drawLine(x - r / 2, y + r / 2, x + r / 2, y - r / 2);
        }

        private void drawSpadeIcon(Graphics2D g, int x, int y, Color c) {
            g.setColor(c);
            g.fillOval(x - 3, y - 1, 3, 3);
            g.fillOval(x, y - 1, 3, 3);
            g.fillPolygon(new int[]{x - 3, x + 3, x}, new int[]{y, y, y - 4}, 3);
            g.fillRect(x - 1, y + 1, 2, 3);
        }

        private void drawCardRect(Graphics2D g, double x, double y, double angle, boolean faceUp, int suit, boolean winner) {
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
        private boolean basketMade(PatientData host, int n) {
            return Math.floorMod(n * 5 + host.id * 3, 7) < 4;
        }

        /** {host points, guest points} after the shots played so far (the host shoots on even turns, the guest on odd). */
        private int[] basketScores(PatientData host, long now) {
            long t = now - host.playStartMillis;
            int n = (int) Math.max(0, t / 3600L);
            double ph = (t % 3600L) / 3600.0;
            int a = 0, b = 0;
            for (int k = 0; k < n; k++) if (basketMade(host, k)) { if (k % 2 == 0) a++; else b++; }
            if (ph > 0.82 && basketMade(host, n)) { if (n % 2 == 0) a++; else b++; }
            return new int[]{a, b};
        }

        private void drawGameProp(Graphics2D g, PatientData p, PatientData q, double mx, double fy, long now) {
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
        private void renderPatientGames(Graphics2D g, boolean indoors) {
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

        /** Centre of a bed in world pixels (measured from the ward artwork, which is 1024x534 stretched onto the 1200x720 world). */
        private static float[] bedCenter(int room) {
            double sx = WORLD_WIDTH / 1024.0, sy = WORLD_HEIGHT / 534.0;
            int band;
            double ix;
            if (room < 7) { band = room; ix = 74; }
            else if (room < 14) { band = room - 7; ix = 950.5; }
            else if (room < 17) { band = room - 14; ix = 486; }
            else { band = room - 17; ix = 582; }
            return new float[]{(float) (ix * sx), (float) ((21.6 + 76.2 * band) * sy)};
        }

        private void drawLyingFrame(Graphics2D g, BufferedImage frame, int x, int y, PatientData p) {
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

        private boolean isRoomTaken(int ward, int floor, int room, PatientData except) {
            for (PatientData other : patients) {
                if (other != except && other.roomIndex == room && other.roomFloor == floor && other.ward == ward) return true;
            }
            return false;
        }

        /** Gives a patient their own bed in the emptier of the two wards: fills floor 1 first, then 2 and 3 (shares beds only if all are taken). */
        private void assignRoom(PatientData p) {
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

        private void setPatientRoom(PatientData p, int floor, int room) {
            p.roomFloor = floor;
            p.roomIndex = room;
            float[] spot = roomStandSpot(room);
            p.roomX = spot[0];
            p.roomY = spot[1];
        }

        private boolean isPatientBeingTended(PatientData patient) {
            for (DoctorData d : doctors) {
                if (d.state == 1 && d.targetPatient == patient && d.treatStartMillis != 0L) return true;
            }
            return false;
        }

        private void sendPatientToDestination(PatientData p, boolean inside, int floor, float[] spot) {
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

        private void updatePatientMovementLogic(PatientData p) {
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

        // ---------- DOCTORS ----------
        // ---------- CALLING A DOCTOR + INTENSIVE CARE ----------
        private static final long INTENSIVE_TREAT_MILLIS = 6500L;   // critical patients need a lot of attention
        private static final long CALL_HOLD_MILLIS = 120_000L;      // a called doctor stays near the overseer this long (press 4 again to send her back)

        /** The weakest critical patient that no other doctor is already on the way to. */
        private PatientData findCriticalPatientFor(DoctorData d) {
            PatientData best = null;
            for (PatientData p : patients) {
                if (!isCritical(p) || isTargetedByOtherDoctor(p, d)) continue;
                if (best == null || p.hp < best.hp) best = p;
            }
            return best;
        }

        private boolean takeCriticalCase(DoctorData d) {
            PatientData crit = findCriticalPatientFor(d);
            if (crit == null) return false;
            d.state = 1;
            d.targetPatient = crit;
            d.treatStartMillis = 0L;
            d.waitStartMillis = 0L;
            resetNav(d.nav);
            String msg = "Dr. " + nameOf(d) + ": " + nameOf(crit) + " is critical - I'm going to them right now!";
            currentEvent = msg;
            addNotice(msg, new Color(240, 130, 110));
            return true;
        }

        /** Key 4: calls the nearest free doctor to the overseer. Pressing it again sends called doctors back to their rounds. */
        private void callDoctorToOverseer() {
            tutDoctorPressed = true;
            boolean released = false;
            for (DoctorData d : doctors) {
                if (d.state == 3) {
                    d.state = 0;
                    d.trailing = false;
                    d.roamTimer = System.currentTimeMillis();
                    resetNav(d.nav);
                    released = true;
                }
            }
            if (released) {
                currentEvent = "Doctor sent back to her rounds.";
                addNotice(currentEvent, new Color(163, 188, 196));
                return;
            }
            nextEmergencyMillis = 0L;
            dispatchEmergencies();                              // pressing 4 also rescues critical residents first
            boolean ovIn = insideBuilding != null && !isStorageRoom();
            DoctorData best = null;
            double bestDist = Double.MAX_VALUE;
            for (DoctorData d : doctors) {
                if (d.treatStartMillis != 0L || d.entering || d.sendInside) continue;
                double dist = Math.hypot(d.posX - overseerX, d.currentY - overseerY) + (d.isInside != ovIn ? 300 : 0)
                        + (ovIn && (d.floor != currentFloor || d.ward != currentWard()) ? 150 : 0) + (d.state == 1 ? 120 : 0);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = d;
                }
            }
            if (best == null) {
                currentEvent = "No doctor is free right now - they are all busy with patients.";
                return;
            }
            best.state = 3;
            best.targetPatient = null;
            best.calledReported = false;
            best.trailing = true;
            best.calledStartMillis = System.currentTimeMillis();
            best.calledUntilMillis = 0L;
            best.waitStartMillis = 0L;
            resetNav(best.nav);
            currentEvent = "Dr. " + nameOf(best) + " is coming to you. Press 4 then 1 again to send her back.";
        }

        /** A called doctor looks after anyone who needs care close to the overseer. */
        private boolean takeNeedyNearOverseer(DoctorData d, boolean ovIn, float refX, float refY) {
            if (isStorageRoom()) return false;
            PatientData best = null;
            for (PatientData p : patients) {
                if (p.need.equals("HEALTHY") || p.leaving || p.arriving || p.exiting || p.canteenState != 0 || isTargetedByOtherDoctor(p, d)) continue;
                if (p.isInside != ovIn || (ovIn && (p.floor != currentFloor || p.ward != currentWard()))) continue;
                if (Math.hypot(p.posX - refX, p.currentY - refY) > 190.0) continue;
                if (best == null || p.hp < best.hp) best = p;
            }
            if (best == null) return false;
            d.state = 1;
            d.targetPatient = best;
            d.treatStartMillis = 0L;
            d.waitStartMillis = 0L;
            d.trailing = false;
            resetNav(d.nav);
            String msg = "Dr. " + nameOf(d) + " noticed " + nameOf(best) + " needs care nearby and is going to help.";
            currentEvent = msg;
            addNotice(msg, new Color(132, 207, 228));
            return true;
        }

        private void beginTreatment(DoctorData d, PatientData tp, long nowMs) {
            d.treatStartMillis = nowMs;
            d.waitStartMillis = 0L;
            d.treatIntensive = isCritical(tp);
            d.treatLength = d.treatIntensive ? INTENSIVE_TREAT_MILLIS : TREAT_MILLIS;
            currentEvent = d.treatIntensive
                    ? nameOf(d) + " is giving " + nameOf(tp) + " intensive care..."
                    : nameOf(d) + " is tending to " + nameOf(tp) + "...";
        }

        private long nextEmergencyMillis = 0L, lastEmergencyNoticeMillis = 0L;

        /** Twice a second: any critical resident nobody is on the way to gets the nearest doctor who is not already in the middle of a rescue. */
        private void dispatchEmergencies() {
            long now = System.currentTimeMillis();
            if (now < nextEmergencyMillis) return;
            nextEmergencyMillis = now + 500L;
            for (PatientData p : patients) {
                if (!isCritical(p)) continue;
                boolean covered = false;
                for (DoctorData d : doctors) if (d.state == 1 && d.targetPatient == p) covered = true;
                if (covered) continue;
                DoctorData best = null;
                double bestCost = Double.MAX_VALUE;
                for (DoctorData d : doctors) {
                    if (d.entering || d.sendInside || d.treatStartMillis != 0L) continue;
                    if (d.state == 1 && d.targetPatient != null && isCritical(d.targetPatient)) continue;
                    double cost = Math.hypot(d.posX - p.posX, d.currentY - p.currentY) + (d.isInside != p.isInside ? 250 : 0)
                            + (d.isInside && p.isInside && (d.floor != p.floor || d.ward != p.ward) ? 150 : 0)
                            + (d.state == 0 ? 0 : 40);
                    if (cost < bestCost) { bestCost = cost; best = d; }
                }
                if (best == null) continue;
                best.state = 1;
                best.targetPatient = p;
                best.treatStartMillis = 0L;
                best.waitStartMillis = 0L;
                best.trailing = false;
                resetNav(best.nav);
                if (now - lastEmergencyNoticeMillis > 3000L) {
                    lastEmergencyNoticeMillis = now;
                    String msg = "Dr. " + nameOf(best) + " is rushing to " + nameOf(p) + " (critical)!";
                    currentEvent = msg;
                    addNotice(msg, new Color(240, 130, 110));
                }
            }
        }

        private void updateCalledDoctor(DoctorData d, long nowMs) {
            if (takeCriticalCase(d)) return;                  // a dying resident comes before walking over to the overseer
            boolean storage = isStorageRoom();
            boolean ovIn = insideBuilding != null && !storage;
            float refX = storage ? TRASH_DOOR_X : overseerX;
            float refY = storage ? TRASH_DOOR_Y + 30f : overseerY;
            boolean sameSpace = d.isInside == ovIn && (!ovIn || (d.floor == currentFloor && d.ward == currentWard()));
            double dist = sameSpace ? Math.hypot(d.posX - refX, d.currentY - refY) : Double.MAX_VALUE;
            boolean arrived = dist < 50.0;
            if (arrived) d.trailing = false;
            else if (!d.calledReported || !sameSpace || dist > 130.0) d.trailing = true;   // only walks again once you're 130px away
            if (d.trailing && !arrived) {
                if (!d.calledReported && nowMs - d.calledStartMillis > 60_000L) {          // couldn't get to you
                    d.state = 0;
                    d.trailing = false;
                    return;
                }
                travelTo(d, ovIn, ovIn ? currentFloor : 1, ovIn ? currentWard() : d.ward, refX + (storage ? 0f : 28f), refY, 1.9f);
                return;
            }
            if (!d.calledReported) {
                d.calledReported = true;
                d.calledUntilMillis = nowMs + CALL_HOLD_MILLIS;
                if (takeCriticalCase(d) || takeNeedyNearOverseer(d, ovIn, refX, refY)) return;
                String msg = "Dr. " + nameOf(d) + " reporting - nobody needs care nearby. Press 4 then 1 to send me back.";
                currentEvent = msg;
                addNotice(msg, new Color(132, 207, 228));
            } else if (takeCriticalCase(d) || takeNeedyNearOverseer(d, ovIn, refX, refY)) {
                return;
            } else if (nowMs > d.calledUntilMillis) {
                d.state = 0;
                d.trailing = false;
                addNotice("Dr. " + nameOf(d) + " goes back to her rounds.", new Color(163, 188, 196));
            }
        }

        private boolean isTargetedByOtherDoctor(PatientData patient, DoctorData self) {
            for (DoctorData other : doctors) {
                if (other != self && other.state == 1 && other.targetPatient == patient) return true;
            }
            return false;
        }

        private void updateDoctor(DoctorData d) {
            if (d == talkTarget) return;
            if (d.entering) {
                d.entering = walkInThroughGate(d);
                d.facing = FACE_UP;
                long nn = System.nanoTime();
                if (nn - d.lastMoveNanos > DOCTOR_WALK_HOLD_NANOS) d.walkStartNanos = nn;
                d.lastMoveNanos = nn;
                return;
            }
            float startX = d.posX, startY = d.currentY;
            boolean startInside = d.isInside;
            int startFloor = d.floor;
            updateDoctorLogic(d);

            // Facing / animation state (ignore door and stairs hops, which move the doctor instantly)
            if (d.isInside != startInside || d.floor != startFloor) return;
            float movedX = d.posX - startX, movedY = d.currentY - startY;
            if ((movedX != 0f || movedY != 0f) && Math.abs(movedX) < 12f && Math.abs(movedY) < 12f) {
                float ax = Math.abs(movedX), ay = Math.abs(movedY);
                if (ax > ay * 1.25f) d.facing = movedX < 0 ? FACE_LEFT : FACE_RIGHT;
                else if (ay > ax * 1.25f) d.facing = movedY < 0 ? FACE_UP : FACE_DOWN;
                long now = System.nanoTime();
                if (now - d.lastMoveNanos > DOCTOR_WALK_HOLD_NANOS) d.walkStartNanos = now;
                d.lastMoveNanos = now;
            }
        }

        private void updateDoctorLogic(DoctorData d) {
            long nowMs = System.currentTimeMillis();

            // Patient died / was removed while the doctor was on the way
            if (d.state == 1 && (d.targetPatient == null || !patients.contains(d.targetPatient) || d.targetPatient.leaving)) {
                d.state = 0;
                d.targetPatient = null;
                d.treatStartMillis = 0L;
            }
            if (d.state == 3) {                    // called to the overseer
                updateCalledDoctor(d, nowMs);
                return;
            }
            // A seriously ill patient takes priority over whoever she was walking to
            if (d.state == 1 && d.treatStartMillis == 0L && d.targetPatient != null && !isCritical(d.targetPatient)) {
                PatientData crit = findCriticalPatientFor(d);
                if (crit != null) {
                    d.targetPatient = crit;
                    d.waitStartMillis = 0L;
                }
            }
            if (d.state == 0) {
                // Pick the patient who can be treated soonest: already in their room first, then the weakest
                PatientData best = null;
                float bestScore = Float.MAX_VALUE;
                for (PatientData p : patients) {
                    if (p.need.equals("HEALTHY") || p.canteenState != 0 || isTargetedByOtherDoctor(p, d) || !suppliesFor(p.need) || !priorityAllows(p)) continue;
                    assignRoom(p);
                    boolean inRoom = p.isInside && p.floor == p.roomFloor
                            && Math.hypot(p.posX - p.roomX, p.currentY - p.roomY) <= 24f;
                    float score = (isCritical(p) ? -5000f : 0f) + (inRoom ? -1000f : 0f) + p.hp;
                    if (score < bestScore) {
                        bestScore = score;
                        best = p;
                    }
                }
                if (best != null) {
                    d.state = 1;
                    d.targetPatient = best;
                }
            }

            if (d.state == 1 && d.targetPatient != null) {
                PatientData tp = d.targetPatient;
                if (d.treatStartMillis == 0L) {
                    // Go to the patient's ward room and wait beside the bed for them to get there
                    assignRoom(tp);
                    boolean patientInRoom = tp.isInside && tp.floor == tp.roomFloor
                            && Math.hypot(tp.posX - tp.roomX, tp.currentY - tp.roomY) <= 24f;
                    if (isCritical(tp) && !patientInRoom) {
                        // emergency: run straight to wherever the patient is and treat them on the spot (no waiting for the bed)
                        boolean sameSpace = d.isInside == tp.isInside && (!tp.isInside || (d.floor == tp.floor && d.ward == tp.ward));
                        travelTo(d, tp.isInside, tp.floor, tp.ward, tp.posX + 20f, tp.currentY, 2.2f);
                        double gap = sameSpace ? Math.hypot(d.posX - tp.posX, d.currentY - tp.currentY) : Double.MAX_VALUE;
                        if (gap < 44.0) beginTreatment(d, tp, nowMs);
                        else d.waitStartMillis = 0L;
                    } else {
                        // Go to the patient's ward room and wait beside the bed for them to get there
                        float[] spot = roomDoctorSpot(tp.roomIndex);
                        boolean arrived = travelTo(d, true, tp.roomFloor, tp.ward, spot[0], spot[1], isCritical(tp) ? 2.2f : 1.5f);
                        if (arrived) {
                            if (d.waitStartMillis == 0L) d.waitStartMillis = nowMs;
                            if (patientInRoom) {
                                beginTreatment(d, tp, nowMs);
                            } else if (nowMs - d.waitStartMillis > 20000L) {
                                d.state = 0;                   // patient never made it: free the doctor for someone else
                                d.targetPatient = null;
                                d.waitStartMillis = 0L;
                            }
                        } else {
                            d.waitStartMillis = 0L;
                        }
                    }
                } else if (nowMs - d.treatStartMillis >= d.treatLength) {
                    // Treatment finished
                    String curedNeed = tp.need;
                    daySupplies += curedNeed.equals("HUNGRY") ? costFood() : curedNeed.equals("THIRSTY") ? costWater()
                            : curedNeed.equals("SICK") ? costMedicine() : 0;
                    dayTreated++;
                    addPop(tp, "+HEALED", new Color(132, 214, 165));
                    playSound("chime");
                    checkDailyGoals();
                    if (curedNeed.equals("HUNGRY")) food = Math.max(0, food - costFood());
                    else if (curedNeed.equals("THIRSTY")) water = Math.max(0, water - costWater());
                    else if (curedNeed.equals("SICK")) medicine = Math.max(0, medicine - costMedicine());
                    tp.need = "HEALTHY";
                    boolean wasIntensive = d.treatIntensive;
                    boolean fullCare = !wasIntensive || medicine >= costIntensiveMedicine();   // no medicine = she can only stabilise them
                    if (wasIntensive) medicine = Math.max(0, medicine - costIntensiveMedicine());
                    tp.hp = Math.min(100f, tp.hp + (wasIntensive ? (fullCare ? 60f : 30f) : 40f));
                    d.treatIntensive = false;
                    d.treatLength = TREAT_MILLIS;
                    tp.needTimer = nowMs;
                    tp.roamTimer = nowMs;                  // rest a few seconds before wandering off again
                    d.state = 0;
                    d.targetPatient = null;
                    d.treatStartMillis = 0L;
                    d.targetX = d.posX;
                    d.targetY = d.currentY;
                    score += wasIntensive ? 45 : 20;
                    currentEvent = nameOf(d) + " treated " + nameOf(tp) + "! Supplies consumed & HP restored.";
                    if (wasIntensive) {
                        currentEvent = nameOf(tp) + " is stable again after intensive care from " + nameOf(d) + "!";
                        addNotice(currentEvent + "  +80", new Color(132, 214, 165));
                    }
                }
            } else {
                if (d.sendInside) {                    // a new hire first walks into her ward
                    if (d.isInside) d.sendInside = false;
                    else {
                        travelTo(d, true, 1, d.ward, 580f, 470f, 1.0f);
                        return;
                    }
                }
                if (nowMs - d.roamTimer > 6000) {
                    d.roamTimer = nowMs;
                    float[] spot = d.isInside ? randomSpot(d.rand, true, 180, 780, 280, 220)
                            : randomSpot(d.rand, false, 180, 780, 345, 110);
                    d.targetX = spot[0];
                    d.targetY = spot[1];
                }
                travelTo(d, d.isInside, d.floor, d.targetX, d.targetY, 0.6f);
            }
        }

        // ---------- STORAGE ROOM: logic ----------
        private boolean isStorageRoom() {
            return STORAGE_ROOM_NAME.equals(insideBuilding);
        }

        private int getOnHand(int item) {
            switch (item) {
                case 0: return food;
                case 1: return water;
                case 2: return medicine;
                default: return materials;
            }
        }

        private void setOnHand(int item, int value) {
            switch (item) {
                case 0: food = value; break;
                case 1: water = value; break;
                case 2: medicine = value; break;
                default: materials = value; break;
            }
        }

        /** Moves stock between the supply line ("on hand") and the storage room. amount > 0 stores, amount < 0 takes. */
        private void transferStock(int item, int amount) {
            String name = STORAGE_ITEM_NAMES[item];
            if (amount > 0) {
                int moved = Math.min(amount, Math.min(Math.max(0, getOnHand(item)), STORAGE_CAPACITY - storedStock[item]));
                if (moved <= 0) {
                    storageLastAction = storedStock[item] >= STORAGE_CAPACITY
                            ? name + " storage is full (" + STORAGE_CAPACITY + ")." : "No " + name + " on hand to store.";
                } else {
                    setOnHand(item, getOnHand(item) - moved);
                    storedStock[item] += moved;
                    storageLastAction = "Stored " + moved + " " + name + ".";
                }
            } else {
                int moved = Math.min(-amount, storedStock[item]);
                if (moved <= 0) {
                    storageLastAction = "No " + name + " in storage to take.";
                } else {
                    storedStock[item] -= moved;
                    setOnHand(item, getOnHand(item) + moved);
                    storageLastAction = "Took " + moved + " " + name + " out of storage.";
                }
            }
            currentEvent = storageLastAction;
        }

        /** Tells the player (once per shortage) when the supply line runs low, since stock is no longer shown on the top bar. */
        private void checkLowSupplies() {
            for (int item = 0; item < 4; item++) {
                int have = getOnHand(item);
                if (have <= LOW_SUPPLY_LEVEL[item]) {
                    if (!lowSupplyWarned[item]) {
                        lowSupplyWarned[item] = true;
                        String name = STORAGE_ITEM_NAMES[item].toLowerCase();
                        String msg = storedStock[item] > 0
                                ? "Running low on " + name + " (" + have + ")! Take some from the storage room."
                                : "Running low on " + name + " (" + have + ") and the storage room is empty - wait for the next truck!";
                        currentEvent = msg;
                        addNotice(msg, new Color(240, 140, 95));
                    }
                } else if (have > LOW_SUPPLY_LEVEL[item] * 2) {
                    lowSupplyWarned[item] = false;
                }
            }
        }

        /** Once a second: top up any item with auto-restock on whenever the supply line runs below its level. */
        private void runStorageAutoRestock() {
            for (int item = 0; item < storedStock.length; item++) {
                if (!autoRestock[item] || storedStock[item] <= 0 || getOnHand(item) >= restockBelow[item]) continue;
                int moved = Math.min(storedStock[item], Math.min(20, restockBelow[item] - getOnHand(item)));
                if (moved <= 0) continue;
                storedStock[item] -= moved;
                setOnHand(item, getOnHand(item) + moved);
                storageLastAction = "Auto-restock: issued " + moved + " " + STORAGE_ITEM_NAMES[item] + " from storage.";
            }
        }

        private void openStoragePanel(boolean manage, int[] items, int startRow) {
            storagePanelOpen = true;
            storagePanelManage = manage;
            storagePanelItems = items;
            storagePanelRow = Math.max(0, Math.min(items.length - 1, startRow));
            storageLastAction = "";
        }

        private int storageRackSide(int rackIndex, Rectangle playerBounds) {
            return playerBounds.getCenterX() < storageRackCenterX[rackIndex] ? 0 : 1;
        }

        private void interactInStorageRoom(Rectangle playerBounds) {
            if (playerBounds.intersects(storageExitZone)) {
                exitBuilding();
            } else if (playerBounds.intersects(storageTerminalZone)) {
                openStoragePanel(true, new int[]{0, 1, 2, 3}, 0);
            } else if (playerBounds.intersects(storageRackZones[0])) {
                openStoragePanel(false, new int[]{0, 1}, storageRackSide(0, playerBounds));
            } else if (playerBounds.intersects(storageRackZones[1])) {
                openStoragePanel(false, new int[]{2, 3}, storageRackSide(1, playerBounds));
            } else {
                currentEvent = "Stand at a rack (E01-E16) to store/take stock, at the terminal to manage it, or at the exit.";
            }
        }

        private String storagePromptFor(Rectangle playerBounds) {
            if (playerBounds.intersects(storageExitZone)) return "E  EXIT STORAGE ROOM";
            if (playerBounds.intersects(storageTerminalZone)) return "E  INVENTORY TERMINAL";
            for (int rack = 0; rack < 2; rack++) {
                if (playerBounds.intersects(storageRackZones[rack])) {
                    int item = rack * 2 + storageRackSide(rack, playerBounds);
                    return "E  RACK " + STORAGE_BAY_CODES[item] + "  ·  " + STORAGE_ITEM_NAMES[item];
                }
            }
            return null;
        }

        /** Keys while a storage panel is open: W/S select, D store, A take, R auto-restock, arrows adjust the level. */
        private void storagePanelKey(int keyCode, boolean shift) {
            long now = System.currentTimeMillis();
            if (now - storagePanelLastKeyMillis < 110) return; // tame OS key-repeat
            storagePanelLastKeyMillis = now;
            int rows = storagePanelItems.length;
            int item = storagePanelItems[storagePanelRow];
            int amount = shift ? 50 : 10;
            switch (keyCode) {
                case KeyEvent.VK_W:
                case KeyEvent.VK_UP:
                    storagePanelRow = (storagePanelRow - 1 + rows) % rows;
                    break;
                case KeyEvent.VK_S:
                case KeyEvent.VK_DOWN:
                    storagePanelRow = (storagePanelRow + 1) % rows;
                    break;
                case KeyEvent.VK_D:
                    transferStock(item, amount);
                    break;
                case KeyEvent.VK_A:
                    transferStock(item, -amount);
                    break;
                case KeyEvent.VK_B: {
                    int units = BUY_AMOUNT, cost = units * BUY_PRICE[item];
                    int room = STORAGE_CAPACITY - storedStock[item];
                    if (room < units) {
                        storageLastAction = STORAGE_ITEM_NAMES[item] + " storage is nearly full.";
                    } else if (currencyPoints < cost) {
                        storageLastAction = "Not enough supply points: " + units + " " + STORAGE_ITEM_NAMES[item] + " cost " + cost + ".";
                    } else {
                        currencyPoints -= cost;
                        storedStock[item] += units;
                        storageLastAction = "Ordered " + units + " " + STORAGE_ITEM_NAMES[item] + " for " + cost + " points - delivered to storage.";
                    }
                    break;
                }
                case KeyEvent.VK_R:
                    if (storagePanelManage) {
                        autoRestock[item] = !autoRestock[item];
                        storageLastAction = "Auto-restock for " + STORAGE_ITEM_NAMES[item] + (autoRestock[item] ? " ON." : " OFF.");
                    }
                    break;
                case KeyEvent.VK_LEFT:
                    if (storagePanelManage) {
                        restockBelow[item] = Math.max(0, restockBelow[item] - amount);
                        storageLastAction = "Restock level for " + STORAGE_ITEM_NAMES[item] + ": " + restockBelow[item] + ".";
                    }
                    break;
                case KeyEvent.VK_RIGHT:
                    if (storagePanelManage) {
                        restockBelow[item] = Math.min(STORAGE_CAPACITY, restockBelow[item] + amount);
                        storageLastAction = "Restock level for " + STORAGE_ITEM_NAMES[item] + ": " + restockBelow[item] + ".";
                    }
                    break;
                default:
                    break;
            }
        }

        // ---------- STORAGE ROOM: drawing ----------
        private void renderStorageRoom(Graphics2D g) {
            if (storageBgImage != null) {
                g.drawImage(storageBgImage, 0, 0, WORLD_WIDTH, WORLD_HEIGHT, null);
            } else {
                g.setColor(new Color(60, 66, 74));
                g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            }
            // stock tags on the four rack bays (the E01/E18/E15/E16 plates printed in the artwork)
            int[] bayCenterX = {609, 673, 812, 876};
            for (int item = 0; item < 4; item++) {
                Rectangle tagArea = storageRect(bayCenterX[item] - 27, 276, 54, 30);
                renderStockTag(g, tagArea, item);
            }
            // terminal label
            Rectangle terminal = storageRect(873, 656, 76, 80);
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            String label = "INVENTORY TERMINAL";
            int labelWidth = g.getFontMetrics().stringWidth(label) + 14;
            int labelX = terminal.x + terminal.width / 2 - labelWidth / 2;
            int labelY = terminal.y - 38;
            g.setColor(new Color(10, 20, 28, 215));
            g.fillRoundRect(labelX, labelY, labelWidth, 17, 8, 8);
            g.setColor(new Color(244, 153, 75));
            g.drawRoundRect(labelX, labelY, labelWidth, 17, 8, 8);
            g.setColor(new Color(247, 245, 236));
            g.drawString(label, labelX + 7, labelY + 12);
            renderStorageReceptionist(g);
            // a guard on a trash run bags rubbish in here
            for (GuardData guard : guards) {
                if (!guard.inStorage) continue;
                ensureStorageRoute();
                long el = System.currentTimeMillis() - guard.storageStartMillis, total = storageTotalMillis(), walkMs = storageWalkMillis();
                int bx = (int) storageBagX, by = (int) storageBagY;
                if (guard.storageBags > 0) drawStackedTrash(g, bx + 30, by + 22, guard.storageBags);    // the bags waiting on the floor
                boolean bagging = el >= walkMs && el < walkMs + STORAGE_COLLECT_MILLIS;
                String what = el < walkMs ? " - heading to the trash" : bagging ? " - bagging trash" : " - carrying it out";
                double alpha = Math.max(0.0, Math.min(1.0, Math.min(el / 450.0, (total - el) / 450.0)));   // steps in / out of the doorway
                Graphics2D gg = (Graphics2D) g.create();
                gg.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, (float) alpha));
                int gx = (int) guard.storageX, gy = (int) guard.storageY + (bagging ? (int) Math.round(Math.abs(Math.sin(el / 170.0)) * 3) : 0);   // bobs while bagging
                renderGuardian(gg, gx, gy, nameOf(guard) + what, guard);
                gg.dispose();
                if (bagging) {
                    double pr = (el - walkMs) / (double) STORAGE_COLLECT_MILLIS;
                    g.setColor(new Color(10, 20, 28, 220));
                    g.fillRoundRect(gx - 6, gy - 20, 36, 7, 4, 4);
                    g.setColor(new Color(244, 153, 75));
                    g.fillRoundRect(gx - 5, gy - 19, (int) Math.round(34 * pr), 5, 3, 3);
                }
                break;
            }
            renderOverseer(g, overseerX, overseerY);
        }

        private void renderStockTag(Graphics2D g, Rectangle area, int item) {
            g.setColor(new Color(10, 20, 28, 215));
            g.fillRoundRect(area.x, area.y, area.width, area.height, 7, 7);
            g.setColor(STORAGE_ITEM_COLORS[item]);
            g.drawRoundRect(area.x, area.y, area.width, area.height, 7, 7);
            g.setFont(new Font("SansSerif", Font.BOLD, 8));
            String name = STORAGE_ITEM_NAMES[item];
            g.drawString(name, area.x + (area.width - g.getFontMetrics().stringWidth(name)) / 2, area.y + 10);
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            g.setColor(new Color(236, 241, 238));
            String amount = String.valueOf(storedStock[item]);
            g.drawString(amount, area.x + (area.width - g.getFontMetrics().stringWidth(amount)) / 2, area.y + 23);
        }

        private void renderStoragePanel(Graphics2D g) {
            int rows = storagePanelItems.length;
            int rowH = storagePanelManage ? 84 : 66;
            int panelW = 640;
            int panelH = 54 + rows * rowH + (storagePanelManage ? 84 : 66);
            int panelX = (WORLD_WIDTH - panelW) / 2;
            int panelY = Math.max(112, (WORLD_HEIGHT + 100 - panelH) / 2);
            g.setColor(new Color(0, 0, 0, 110));
            g.fillRect(0, 100, WORLD_WIDTH, WORLD_HEIGHT - 100);
            g.setPaint(new GradientPaint(panelX, panelY, new Color(15, 27, 40, 250), panelX, panelY + panelH, new Color(20, 36, 49, 248)));
            g.fillRoundRect(panelX, panelY, panelW, panelH, 16, 16);
            g.setColor(new Color(104, 148, 159, 190));
            g.drawRoundRect(panelX, panelY, panelW, panelH, 16, 16);
            g.setColor(new Color(244, 153, 75));
            g.fillRoundRect(panelX, panelY, panelW, 4, 8, 8);

            g.setFont(new Font("SansSerif", Font.BOLD, 18));
            g.setColor(new Color(244, 244, 236));
            String title = storagePanelManage ? "INVENTORY TERMINAL"
                    : "STOCK RACK  ·  " + STORAGE_BAY_CODES[storagePanelItems[0]] + " / " + STORAGE_BAY_CODES[storagePanelItems[1]];
            g.drawString(title, panelX + 22, panelY + 32);
            g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            g.setColor(new Color(151, 177, 188));
            g.drawString("Capacity " + STORAGE_CAPACITY + " per item", panelX + panelW - 140, panelY + 30);

            for (int row = 0; row < rows; row++) {
                int item = storagePanelItems[row];
                int ry = panelY + 46 + row * rowH;
                boolean selected = row == storagePanelRow;
                g.setColor(selected ? new Color(36, 58, 70, 235) : new Color(24, 40, 52, 200));
                g.fillRoundRect(panelX + 14, ry, panelW - 28, rowH - 8, 10, 10);
                g.setColor(selected ? new Color(244, 153, 75) : new Color(70, 96, 110, 160));
                g.drawRoundRect(panelX + 14, ry, panelW - 28, rowH - 8, 10, 10);

                g.setColor(STORAGE_ITEM_COLORS[item]);
                g.fillOval(panelX + 30, ry + 14, 10, 10);
                g.setFont(new Font("SansSerif", Font.BOLD, 15));
                g.setColor(new Color(236, 241, 238));
                g.drawString(STORAGE_ITEM_NAMES[item], panelX + 48, ry + 24);
                g.setFont(new Font("SansSerif", Font.PLAIN, 9));
                g.setColor(new Color(151, 177, 188));
                g.drawString("BAY " + STORAGE_BAY_CODES[item], panelX + 48, ry + 37);

                g.setFont(new Font("SansSerif", Font.BOLD, 9));
                g.setColor(new Color(151, 177, 188));
                g.drawString("ON HAND", panelX + 200, ry + 17);
                g.drawString("STORED", panelX + 330, ry + 17);
                g.setFont(new Font("SansSerif", Font.BOLD, 20));
                g.setColor(new Color(229, 237, 235));
                g.drawString(String.valueOf(getOnHand(item)), panelX + 200, ry + 38);
                g.setColor(new Color(244, 183, 127));
                g.drawString(storedStock[item] + " / " + STORAGE_CAPACITY, panelX + 330, ry + 38);

                int barX = panelX + 48, barW = panelW - 28 - 48 - 8, barY = ry + 45;
                g.setColor(new Color(6, 13, 20, 220));
                g.fillRoundRect(barX, barY, barW, 8, 6, 6);
                g.setColor(STORAGE_ITEM_COLORS[item]);
                g.fillRoundRect(barX, barY, Math.max(0, Math.min(barW, barW * storedStock[item] / STORAGE_CAPACITY)), 8, 6, 6);

                if (storagePanelManage) {
                    boolean on = autoRestock[item];
                    g.setFont(new Font("SansSerif", Font.BOLD, 10));
                    g.setColor(on ? new Color(109, 198, 146) : new Color(151, 177, 188));
                    g.drawString("AUTO-RESTOCK " + (on ? "ON" : "OFF"), panelX + 48, ry + 70);
                    g.setFont(new Font("SansSerif", Font.PLAIN, 10));
                    g.setColor(new Color(163, 188, 196));
                    g.drawString("issue stock from storage when on-hand drops below " + restockBelow[item], panelX + 170, ry + 70);
                }
            }

            int fy = panelY + 46 + rows * rowH + 6;
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(244, 183, 127));
            g.drawString("W / S  SELECT   D  STORE 10   A  TAKE 10   B  BUY " + BUY_AMOUNT + " (" + (BUY_AMOUNT * BUY_PRICE[storagePanelItems[Math.min(storagePanelRow, storagePanelItems.length - 1)]]) + " pts)   SHIFT  x50", panelX + 24, fy + 12);
            if (storagePanelManage) {
                g.drawString("R  AUTO-RESTOCK ON/OFF     LEFT / RIGHT  RESTOCK LEVEL  (SHIFT  x50)", panelX + 24, fy + 29);
            }
            g.setColor(new Color(151, 177, 188));
            g.drawString("E / ESC  CLOSE", panelX + panelW - 104, fy + 12);
            if (!storageLastAction.isEmpty()) {
                g.setFont(new Font("SansSerif", Font.BOLD, 11));
                g.setColor(new Color(236, 241, 238));
                drawFittedString(g, storageLastAction, panelX + 24, fy + (storagePanelManage ? 50 : 34), panelW - 48,
                        new Font("SansSerif", Font.BOLD, 11));
            }
        }

        // ---------- DAILY GOALS, DAWN SUMMARY + DECISION EVENTS ----------
        private static class DailyGoal { String text; int type; int target; int reward; boolean done; }
        private final List<DailyGoal> dailyGoals = new ArrayList<>();
        private int dayTreated, daySwept, dayMopped, dayChats, daySupplies;
        private int dayStartScore = 300, dayStartLost = 0, dayStartDischarged = 0;
        private final Random eventRandom = new Random();

        // the summary card shown at every dawn
        private boolean summaryOpen = false;
        private long cardStartMillis = 0L;
        private int summaryDay, sumTreated, sumLost, sumDischarged, sumSupplies, sumScore;
        private final List<String> summaryLines = new ArrayList<>();

        // a decision card: an event that makes the player pick one of a few options
        private static class EventOption { String label, detail; Runnable effect; boolean enabled = true; String disabledReason = ""; }
        private static class EventCard { String title, text; Color color; final List<EventOption> options = new ArrayList<>(); }
        private EventCard decisionCard = null;
        private EventCard pendingCard = null;          // shown right after the dawn summary is closed
        private int decisionRow = 0;
        private int lastEventType = -1;

        // lasting effects of the choices
        private int priorityWard = -1;                 // outbreak: doctors look after this ward first until the next dawn (-1 = no focus)
        private boolean lateTruckPending = false;      // the delayed supply truck is still on its way
        private boolean blackoutTonight = false;       // storm: no generator, tonight is pitch black
        private boolean stormDay = false;
        private long runawayAtSeconds = -1;            // seconds left on the clock when a runaway event should fire (-1 = none today)

        private boolean cardOpen() { return summaryOpen || decisionCard != null; }

        // ---- daily goals ----
        private int goalProgress(DailyGoal g) {
            switch (g.type) {
                case 0: return dayTreated;
                case 2: return daySwept;
                case 3: return dayChats;
                case 4: return dayMopped;
                default: return 0;
            }
        }

        private void rollDailyGoals() {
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

        private void checkDailyGoals() {
            for (DailyGoal g : dailyGoals) {
                if (g.done || g.type == 1) continue;           // "lose nobody" is decided at dawn
                if (goalProgress(g) >= g.target) completeGoal(g);
            }
        }

        private void completeGoal(DailyGoal g) {
            g.done = true;
            currencyPoints += g.reward;
            score += g.reward;
            playSound("goal");
            addNotice("Goal complete: " + g.text + "   +" + g.reward + " pts", new Color(245, 200, 112));
        }

        /** First thing at dawn: settle the goals and freeze the figures of the day that just ended into the summary card. */
        private void finishDayStats() {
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

        private void openSummary() {
            summaryOpen = true;
            cardStartMillis = System.currentTimeMillis();
            talkTarget = null;
            storagePanelOpen = false;
            hirePanelOpen = false;
        }

        private void closeSummary() {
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

        private void openDecision(EventCard card) {
            playSound("event");
            decisionCard = card;
            decisionRow = 0;
            cardStartMillis = System.currentTimeMillis();
            talkTarget = null;
            storagePanelOpen = false;
            hirePanelOpen = false;
        }

        private void chooseDecision(int index) {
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
        private void cardKey(int keyCode) {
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
        private int healthyInWard(int ward) {
            int n = 0;
            for (PatientData p : patients) if (p.ward == ward && !p.arriving && !p.leaving && p.need.equals("HEALTHY")) n++;
            return n;
        }

        private PatientData pickRunawayCandidate() {
            List<PatientData> c = new ArrayList<>();
            for (PatientData p : patients) {
                if (p.restless && p.need.equals("HEALTHY") && !p.arriving && !p.leaving && !p.escaping && !p.escorted
                        && p.hp >= 40f && p.canteenState == 0 && !p.resting) c.add(p);
            }
            return c.isEmpty() ? null : c.get(eventRandom.nextInt(c.size()));
        }

        private EventOption option(String label, String detail, Runnable effect) {
            EventOption o = new EventOption();
            o.label = label;
            o.detail = detail;
            o.effect = effect;
            return o;
        }

        /** Chooses (or declines to choose) today's decision event. Returns null when it is a quiet day. */
        private EventCard rollDawnEvent() {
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

        private EventCard buildEvent(int type) {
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

        private void showEventResult(String text) {
            currentEvent = text;
            addNotice(text, new Color(245, 200, 112));
        }

        /** The mid-day event: somebody bolts for the gate with a bag of stolen supplies. */
        private void fireRunawayEvent() {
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

        private boolean blackoutActive() { return blackoutTonight && darkness() >= 0.45; }

        /** Does the outbreak focus allow doctors to start on this patient right now? */
        private boolean priorityAllows(PatientData p) {
            if (priorityWard < 0 || p.ward == priorityWard) return true;
            for (PatientData o : patients) {
                if (o.ward == priorityWard && !o.need.equals("HEALTHY") && !o.leaving && !o.arriving) return false;
            }
            return true;
        }

        private void deliverSupplies(float factor, String who) {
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
        private void renderGoalsCard(Graphics2D g) {
            if (dailyGoals.isEmpty() || insideBuilding != null) return;
            int x = 24, y = 142, w = 300, h = 22 + dailyGoals.size() * 17;
            g.setColor(new Color(8, 15, 23, 190));
            g.fillRoundRect(x, y, w, h, 9, 9);
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.setColor(new Color(244, 183, 127));
            g.drawString("TODAY'S GOALS", x + 12, y + 14);
            int ly = y + 31;
            for (DailyGoal dg : dailyGoals) {
                g.setColor(dg.done ? new Color(132, 214, 165) : new Color(222, 230, 228));
                String prog = dg.type == 1 ? "" : "  " + Math.min(goalProgress(dg), dg.target) + "/" + dg.target;
                drawFittedString(g, (dg.done ? "[x] " : "[ ] ") + dg.text + prog + "  (+" + dg.reward + ")", x + 12, ly, w - 20,
                        new Font("SansSerif", Font.PLAIN, 11));
                ly += 17;
            }
        }

        private void renderCardFrame(Graphics2D g, int w, int h, Color accent) {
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

        private void renderSummary(Graphics2D g) {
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

        private void renderDecision(Graphics2D g) {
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

        private List<String> wrapText(Graphics2D g, String text, int maxWidth) {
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

        // ---------- FLASHLIGHT BEAMS THAT WALLS AND BUILDINGS BLOCK ----------
        /** True where a beam of light stops: building footprints, the yard wall, the gate and the fences. */
        private boolean lightBlockedAt(double x, double y) {
            int px = (int) Math.round(x), py = (int) Math.round(y);
            if (py < 42) return true;
            for (Rectangle r : buildingWalls) if (r.contains(px, py)) return true;
            for (Rectangle r : lowerBuildingWalls) if (r.contains(px, py)) return true;
            return bottomWallLeft.contains(px, py) || bottomWallRight.contains(px, py) || gateWall.contains(px, py)
                    || leftWall.contains(px, py) || rightFence.contains(px, py);
        }

        /** Walks from (x0,y0) towards (x1,y1) and returns how far (0..1) the light gets before it hits something. */
        private double lightReach(double x0, double y0, double x1, double y1) {
            double len = Math.hypot(x1 - x0, y1 - y0);
            int steps = Math.max(1, (int) Math.ceil(len / 4.0));
            for (int i = 1; i <= steps; i++) {
                double t = i / (double) steps;
                if (lightBlockedAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)) return (i - 1) / (double) steps;
            }
            return 1.0;
        }

        /** The flashlight cone as a polygon, cut short wherever a wall or building is in the way. */
        private java.awt.Polygon beamPolygon(double originX, double originY, double dx, double dy) {
            double px = -dy, py = dx;
            final int rays = 12;
            java.awt.Polygon poly = new java.awt.Polygon();
            poly.addPoint((int) (originX - px * 7), (int) (originY - py * 7));
            for (int i = 0; i <= rays; i++) {
                double t = -1.0 + 2.0 * i / rays;
                double nx = originX + px * 7 * t, ny = originY + py * 7 * t;
                double fx = originX + dx * 150 + px * 42 * t, fy = originY + dy * 150 + py * 42 * t;
                double reach = lightReach(nx, ny, fx, fy);
                poly.addPoint((int) (nx + (fx - nx) * reach), (int) (ny + (fy - ny) * reach));
            }
            poly.addPoint((int) (originX + px * 7), (int) (originY + py * 7));
            return poly;
        }

        // ---------- PIXELATED FLASHLIGHT BEAMS ----------
        private static final int BEAM_PX = 3;                 // one "pixel" of light in world px (2 = finer, 4 = chunkier)
        private static final double BEAM_RANGE = 150.0;       // same as isOverseerInGuardLight()
        private static final int[][] BAYER4 = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};
        private static final int[] BEAM_ALPHA = {0, 30, 56, 84, 116};   // 5 light levels, like palette steps

        /** Pixel-art flashlight: banded + ordered-dithered cone, bright core, fades with distance, glows where it hits a wall. */
        private void renderPixelBeam(Graphics2D g, GuardData guard, double lamp) {
            double[] o = guardBeamOrigin(guard);
            renderPixelCone(g, o[0], o[1], Math.cos(guard.flashlightAngle), Math.sin(guard.flashlightAngle), BEAM_RANGE, 6, 44, lamp, true);
        }

        /** Generic pixel-art light cone (guard torches, car headlights). blockable = walls / buildings stop the light. */
        private void renderPixelCone(Graphics2D g, double ox, double oy, double dx, double dy, double range,
                                     double nearHalf, double farHalf, double lamp, boolean blockable) {
            double px = -dy, py = dx;
            final int rays = 28;

            double[] reach = new double[rays + 1];
            double[] rayLen = new double[rays + 1];
            for (int i = 0; i <= rays; i++) {
                double t = -1.0 + 2.0 * i / rays;
                double nx = ox + px * nearHalf * t, ny = oy + py * nearHalf * t;
                double fx = ox + dx * range + px * farHalf * t, fy = oy + dy * range + py * farHalf * t;
                reach[i] = blockable ? lightReach(nx, ny, fx, fy) : 1.0;
                rayLen[i] = Math.hypot(fx - ox, fy - oy);
            }

            Color[] pal = new Color[BEAM_ALPHA.length];
            for (int l = 1; l < pal.length; l++) {
                int a = (int) Math.round(BEAM_ALPHA[l] * Math.min(1.0, lamp));
                pal[l] = l == 4 ? new Color(255, 246, 200, a) : l == 3 ? new Color(255, 236, 150, a) : new Color(255, 224, 118, a);
            }

            double[] xs = {ox, ox + dx * range + px * farHalf, ox + dx * range - px * farHalf, ox + dx * range};
            double[] ys = {oy, oy + dy * range + py * farHalf, oy + dy * range - py * farHalf, oy + dy * range};
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                minX = Math.min(minX, xs[i]); maxX = Math.max(maxX, xs[i]);
                minY = Math.min(minY, ys[i]); maxY = Math.max(maxY, ys[i]);
            }
            int gx0 = (int) Math.floor((minX - 4) / BEAM_PX), gx1 = (int) Math.ceil((maxX + 4) / BEAM_PX);
            int gy0 = (int) Math.floor((minY - 4) / BEAM_PX), gy1 = (int) Math.ceil((maxY + 4) / BEAM_PX);

            for (int gy = gy0; gy <= gy1; gy++) {
                for (int gx = gx0; gx <= gx1; gx++) {
                    double cx = gx * BEAM_PX + BEAM_PX / 2.0, cy = gy * BEAM_PX + BEAM_PX / 2.0;
                    double rx = cx - ox, ry = cy - oy;
                    double along = rx * dx + ry * dy;
                    if (along < 1 || along > range) continue;
                    double across = rx * px + ry * py;
                    double half = nearHalf + (farHalf - nearHalf) * (along / range);
                    double t = across / half;
                    if (t < -1 || t > 1) continue;
                    int ri = (int) Math.round((t + 1) / 2 * rays);
                    double dist = Math.hypot(rx, ry);
                    double stop = reach[ri] * rayLen[ri];
                    if (dist > stop) continue;                              // blocked by a wall / building

                    double f = 1.0 - along / range;
                    double core = 1.0 - t * t;
                    double v = Math.pow(f, 1.15) * (0.30 + 0.70 * core);
                    if (along < 22) v += (1.0 - along / 22.0) * 0.45;       // hot lens flare at the torch
                    if (reach[ri] < 1.0 && dist > stop - 18) v += 0.30 * (1.0 - (stop - dist) / 18.0) * (0.4 + 0.6 * core);   // pooling on the wall it hits
                    double thr = (BAYER4[gy & 3][gx & 3] + 0.5) / 16.0;     // ordered dither
                    int lvl = (int) Math.floor(Math.min(1.0, v) * 4.0 + thr);
                    if (lvl <= 0) continue;
                    g.setColor(pal[Math.min(4, lvl)]);
                    g.fillRect(gx * BEAM_PX, gy * BEAM_PX, BEAM_PX, BEAM_PX);
                }
            }

            long ms = System.currentTimeMillis();
            for (int k = 0; k < 7; k++) {                                   // dust specks drifting through the light
                double p = ((ms / 5200.0) + k * 0.143) % 1.0;
                double along = 14 + p * (range - 20);
                double side = Math.sin(ms / 900.0 + k * 2.1) * (0.55 * (nearHalf + (farHalf - nearHalf) * along / range));
                double sx = ox + dx * along + px * side, sy = oy + dy * along + py * side;
                if (blockable && lightReach(ox, oy, sx, sy) < 1.0) continue;
                int a = (int) Math.round(170 * Math.min(1.0, lamp) * Math.sin(p * Math.PI));
                g.setColor(new Color(255, 250, 220, Math.max(0, Math.min(255, a))));
                g.fillRect((int) Math.floor(sx / 2) * 2, (int) Math.floor(sy / 2) * 2, 2, 2);
            }
        }

        // ---------- SOUND (generated in code - no audio files needed; press M to mute) ----------
        private boolean soundOn = !Settings.muted, soundBroken = false;
        private static final float SFX_RATE = 22050f;
        private final java.util.Map<String, javax.sound.sampled.Clip> sfxClips = new java.util.HashMap<>();
        private javax.sound.sampled.Clip rainClip, cricketClip;
        private long lastStepSoundMillis = 0L;

        private byte[] synthTones(double[][] notes) {     // {frequency (0 = rest), millis, wave (0 sine / 1 square / 2 noise), volume}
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

        private byte[] synth(String kind) {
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

        private void playSound(String kind) {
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

        private void setClipGain(javax.sound.sampled.Clip clip, float db) {
            try {
                javax.sound.sampled.FloatControl c = (javax.sound.sampled.FloatControl) clip.getControl(javax.sound.sampled.FloatControl.Type.MASTER_GAIN);
                c.setValue(Math.max(c.getMinimum(), Math.min(c.getMaximum(), db)));
            } catch (Throwable ignored) {
                // no volume control on this line
            }
        }

        private javax.sound.sampled.Clip loopClip(boolean rain) throws Exception {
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
        private void updateMusic() {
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
        private void updateAmbient() {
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

        // ---------- POP-UP TEXT + SCREEN SHAKE ----------
        private static class PopText { float x, y; String text; Color color; long born; boolean inside; int ward, floor; }
        private final List<PopText> popTexts = new CopyOnWriteArrayList<>();
        private long shakeUntilNanos = 0L;

        private void addPop(NavActor a, String text, Color color) {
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

        private void renderPopTexts(Graphics2D g) {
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

        private void triggerDawnEvent() {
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

        @Override
        public void render(Graphics2D g) {
            super.render(g);
            int screenWidth = Game.window().getRenderComponent().getWidth();
            int screenHeight = Game.window().getRenderComponent().getHeight();
            if (screenWidth <= 0 || screenHeight <= 0) return;
            drawFrameFull(g, screenWidth, screenHeight, false);
            if (photoSnapRequested) {
                photoSnapRequested = false;
                savePhoto(screenWidth, screenHeight);
            }
        }

        /** One whole picture: the shelter through the camera, HUD and cards, flashes. snapshot = true for a saved photo (no hint, no shake, no flash). */
        private void drawFrameFull(Graphics2D g, int screenWidth, int screenHeight, boolean snapshot) {
            g.setColor(new Color(9, 14, 20));
            g.fillRect(0, 0, screenWidth, screenHeight);
            double scale = Math.min(screenWidth / (double) WORLD_WIDTH, screenHeight / (double) WORLD_HEIGHT);
            double offsetX = (screenWidth - WORLD_WIDTH * scale) / 2.0;
            double offsetY = (screenHeight - WORLD_HEIGHT * scale) / 2.0;
            Graphics2D scene = (Graphics2D) g.create();
            try {
                scene.translate(offsetX, offsetY);
                scene.scale(scale, scale);
                scene.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                scene.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                scene.clipRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);                 // nothing (trucks, cars, rain) may spill into the black bars
                if (!snapshot && System.nanoTime() < shakeUntilNanos) {          // screen shake (someone died)
                    double k = (shakeUntilNanos - System.nanoTime()) / 450_000_000.0;
                    scene.translate((Math.random() - 0.5) * 9 * k, (Math.random() - 0.5) * 9 * k);
                }
                renderFrame(scene);
                if (!photoMode) renderDayCard(scene);
                if (talkTarget != null) renderTalkPanel(scene);
                if (summaryOpen) renderSummary(scene);
                if (decisionCard != null) renderDecision(scene);
                if (callMenuOpen) renderCallMenu(scene);
                if (pauseMenuOpen) renderPauseMenu(scene);
                if (endScreenOpen) renderEndScreen(scene);
                if (!snapshot) {
                    if (photoMode) renderPhotoHint(scene);
                    renderFlash(scene);
                }
            } finally {
                scene.dispose();
            }
            if (!snapshot) renderTransition(g, screenWidth, screenHeight);
        }

        private void renderFrame(Graphics2D g) {
            int screenWidth = WORLD_WIDTH;
            int screenHeight = WORLD_HEIGHT;
            if (isStorageRoom()) {
                final Graphics2D hudG = g;
                g = (Graphics2D) hudG.create();            // the storage room is zoomed on the overseer too; the HUD stays put
                applyCamera(g);
                renderStorageRoom(g);
                renderOldBuildingFlicker(g);
                if (!photoMode && !overseerAtDoor()) renderInteractionPrompt(g);
                g.dispose();
                g = hudG;
                if (photoMode) return;
                renderHud(g);
                renderOverlays(g);
                if (storagePanelOpen) renderStoragePanel(g);
                if (hirePanelOpen) renderHirePanel(g);
                return;
            }
            final Graphics2D screenG = g;                 // the HUD, cards and notices stay on the screen...
            g = (Graphics2D) screenG.create();            // ...while the shelter itself is drawn through the follow camera
            applyCamera(g);
            if (insideBuilding != null) {
                int ward = currentWard();
                BufferedImage ownArt = currentFloor > 1 ? interiorUpperBg2Image : interiorBg2Image;
                BufferedImage wardBg = ward == 1 && ownArt != null ? ownArt : (currentFloor > 1 ? interiorUpperBgImage : interiorBgImage);
                if (wardBg != null) {
                    g.drawImage(wardBg, 0, 0, screenWidth, screenHeight, null);
                } else {
                    g.setColor(new Color(35, 42, 50));
                    g.fillRect(0, 0, screenWidth, screenHeight);
                }
                if (ward == 1 && ownArt == null) {          // no separate art for ward 2: give it its own teal look
                    g.setColor(new Color(40, 150, 140, 44));
                    g.fillRect(0, 0, screenWidth, screenHeight);
                }
                g.setFont(new Font("SansSerif", Font.BOLD, 46));
                g.setColor(new Color(255, 255, 255, 34));
                g.drawString("WARD " + (ward + 1), 250, 640);
                renderCanteen(g);
                renderReceptionist(g);
                for (PatientData p : patients) {
                    if (p.isInside && p.floor == currentFloor && p.ward == ward) {
                        renderPatientWithSpriteAndHealth(g, (int) p.posX, (int) p.currentY, nameOf(p), p.need, p.hp, p.isFemale, p);
                    }
                }
                for (DoctorData doc : doctors) {
                    if (doc.isInside && doc.floor == currentFloor && doc.ward == ward) {
                        renderDoctor(g, (int) doc.posX, (int) doc.currentY, "Dr. " + nameOf(doc), doc);
                    }
                }
                for (GuardData gd : guards) {
                    if (gd.isInside && !gd.inStorage && gd.floor == currentFloor && gd.ward == ward) {
                        renderGuardian(g, (int) gd.posX, (int) gd.currentY, nameOf(gd), gd);
                    }
                }
                renderCanteenFront(g);
                renderFloatTexts(g);
                renderPatientGames(g, true);
                renderOverseer(g, overseerX, overseerY);
                renderOldBuildingFlicker(g);
            } else {
                if (mapBgImage != null) {
                    g.drawImage(mapBgImage, 0, 0, screenWidth, screenHeight, null);
                    renderTreeSway(g);
                } else {
                    g.setColor(new Color(30, 35, 42));
                    g.fillRect(0, 0, screenWidth, screenHeight);
                }
                renderLampPosts(g);
                renderIsolationWard(g);
                for (RoadTrafficCar car : roadTraffic) {
                    drawRoadCar(g, car);
                }
                if (supplyTruckActive) drawArrivalTruck(g, supplyTruckSprite, supplyTruckPosX, ARRIVAL_TRUCK_Y);
                if (garbageTruckActive) drawArrivalTruck(g, garbageTruckSprite, garbageTruckPosX, ARRIVAL_TRUCK_Y);
                renderWasteYardBack(g);
                if (stackedTrashCount > 0) drawStackedTrash(g, (int) TRASH_PILE_X + 18, 435, stackedTrashCount);
                renderWasteYardFront(g);
                renderGroundMess(g);
                renderToolStands(g);

                for (PatientData p : patients) {
                    if (!p.isInside && !hiddenAtDoor(p)) {
                        renderPatientWithSpriteAndHealth(g, (int) p.posX, (int) p.currentY, nameOf(p), p.need, p.hp, p.isFemale, p);
                    }
                }
                renderPatientGames(g, false);
                for (PatientData fp : patients) {
                    if (fp.leaving && !fp.isInside && fp.farewell != null && !fp.farewell.isEmpty()) {
                        drawSpeechBubble(g, fp.farewell, (int) fp.posX + PLAYER_WIDTH / 2, Math.max(205, (int) fp.currentY - 66));
                    }
                }
                for (DoctorData d : doctors) {
                    if (!d.isInside && !hiddenAtDoor(d)) {
                        renderDoctor(g, (int) d.posX, (int) d.currentY, "Dr. " + nameOf(d), d);
                    }
                }
                renderStorageDoor(g);
                renderWardDoors(g);
                for (GuardData gData : guards) {
                    if (gData.inStorage || gData.isInside || hiddenAtDoor(gData)) continue;   // inside building 3 / inside a ward / stepping out of a door
                    if (gData.doorPhase != 0) renderGuardDoorway(g, gData);
                    else renderGuardian(g, (int) gData.posX, (int) gData.currentY, nameOf(gData), gData);
                }
                renderDoorGhosts(g);
                renderDust(g);
                if (!overseerAtDoor()) renderOverseer(g, overseerX, overseerY);
                renderHeldTool(g);
                renderFallingLeaves(g);
                renderWallOverlay(g);
                renderPedestrians(g);   // on the pavement in front of the wall
                renderRain(g);
                if (darkness() > 0.01) {
                    renderNightLighting(g);
                    if (lightsOn() && isOverseerInGuardLight()) renderOverseerLightGlow(g);
                }
            }
            if (!photoMode && !overseerAtDoor()) renderInteractionPrompt(g);
            renderPopTexts(g);
            g.dispose();
            g = screenG;
            if (photoMode) return;
            renderHud(g);
            if (demoMode) renderDemoCard(g);
            renderOverlays(g);
            if (minimapOn && !hirePanelOpen && !isStorageRoom()) renderMinimap(g);
            if (hirePanelOpen) renderHirePanel(g);
        }


        // ---------- POLISH: photo mode, day title card, the overseer walking through doors, dust, soft shadows, screen flashes ----------
        /** A soft-edged shadow under a character: a few stacked, fading ellipses. */
        private void drawSoftShadow(Graphics2D g, int x, int groundY) {
            for (int i = 0; i < 4; i++) {
                int grow = (3 - i) * 2;
                g.setColor(new Color(5, 10, 16, 24));
                g.fill(new Ellipse2D.Double(x + 1 - grow, groundY - 4 - grow / 2.0, PLAYER_WIDTH - 2 + grow * 2, 7 + grow));
            }
        }

        // --- screen flash (a red vignette when someone dies, a warm one when someone goes home, a white shutter flash for photos)
        private Color flashColor = Color.WHITE;
        private long flashStartNanos = 0L, flashDurNanos = 1L;
        private boolean flashFull = false;

        private void screenFlash(Color c, long millis, boolean full) {
            flashColor = c;
            flashStartNanos = System.nanoTime();
            flashDurNanos = millis * 1_000_000L;
            flashFull = full;
        }

        private void renderFlash(Graphics2D g) {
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

        // --- footstep dust (outdoors only)
        private static class Dust { float x, y, vx, vy, size; long born; }
        private final List<Dust> dust = new CopyOnWriteArrayList<>();
        private long lastDustMillis = 0L;

        private void spawnFootDust() {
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

        private void renderDust(Graphics2D g) {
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

        // --- the overseer walks up the steps and through the door (wards and the storage room), like the guards do
        private long overseerDoorUntil = 0L;
        private String overseerEnterName = null;
        private int exitAnimDoor = -1;

        private boolean overseerAtDoor() {
            return overseerDoorUntil == Long.MAX_VALUE || System.currentTimeMillis() < overseerDoorUntil || overseerEnterName != null;
        }

        /** Where a person stands on the pavement in front of door 0 / 1 (wards) or 2 (storage room). */
        private float[] doorStand(int door) {
            if (door == 2) return new float[]{TRASH_DOOR_X, TRASH_DOOR_Y};
            return new float[]{door == 1 ? door2X : door1X, door1Y + 30};
        }

        private void addOverseerDoorEvent(int door, boolean enter, float x, float y) {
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

        private void overseerWalkIntoDoor(int door) {
            overseerEnterName = buildingNames[door];
            overseerDoorUntil = System.currentTimeMillis() + (long) (WARD_DOOR_MILLIS * 0.72);
            addOverseerDoorEvent(door, true, overseerX, overseerY);
            overseerFacing = FACE_UP;                         // walk up the steps with the walking animation
            overseerWalkStartNanos = System.nanoTime();
            talkTarget = null;
            playSound("step");
        }

        private void updateOverseerDoor() {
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
        private void updateExitAnim() {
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

        // --- the DAY title card at the start of every day
        private boolean dayCardPending = false;
        private long dayCardStartNanos = 0L;
        private int dayCardDay = 0;
        private static final long DAY_CARD_NANOS = 2_800_000_000L;

        private void renderDayCard(Graphics2D g) {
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

        // --- photo mode: P hides the HUD, C saves a PNG of the view to ~/.quarantine_haven/photos
        private boolean photoMode = false;
        private boolean photoSnapRequested = false;
        private String photoMsg = "";
        private long photoMsgUntil = 0L;

        private boolean photoModeBlocked() {
            return cardOpen() || endScreenOpen || pauseMenuOpen || talkTarget != null || callMenuOpen
                    || hirePanelOpen || storagePanelOpen || transitionActive();
        }

        private void togglePhotoMode() {
            if (photoMode) { photoMode = false; return; }
            if (photoModeBlocked()) return;
            photoMode = true;
            photoMsg = "";
        }

        private void takePhoto() {
            if (!photoMode || photoSnapRequested) return;
            photoSnapRequested = true;
        }

        private void savePhoto(int sw, int sh) {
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

        private void renderPhotoHint(Graphics2D g) {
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

        // ---------- DEMO MODE: a scripted showcase for presentations (own entry in the main menu, never touches the real save) ----------
        private boolean demoMode = false;
        private int demoScene = -1;
        private long demoElapsedMillis = 0L, demoLastMillis = 0L;
        private static final long DEMO_SCENE_MILLIS = 40_000L;
        private static final String[] DEMO_TITLES = {"THE GROUNDS", "A RESIDENT FALLS SICK", "OUTBREAK", "A RUNAWAY", "TRASH RUN",
                "NIGHT & BLACKOUT", "A HARD CHOICE", "THE RUN REPORT"};
        private static final String[] DEMO_HINTS = {
                "Zoomed camera, minimap, lamps, pedestrians. Walk around with W A S D.",
                "Doctors respond by themselves - or press 4 then 1 to call one to you. Walk into a ward to see the door.",
                "Sickness spreads. Masks help, and I moves a sick resident to the isolation ward.",
                "A guard chases the runaway and escorts them back - even into the ward. Press 4 then 2 to call a guard yourself.",
                "Watch the guard take the trash through the storage room door. Visit Jenny at the storage desk!",
                "A storm knocks the power out: only the guards' flashlights light the grounds.",
                "Dawn decisions always cost something. Pick with W / S then E.",
                "Press E on RUN REPORT to see graphs of the whole run."};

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

        private void updateDemo() {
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

        private PatientData demoPick(boolean healthyOnly) {
            List<PatientData> c = new ArrayList<>();
            for (PatientData p : patients) {
                if (p.leaving || p.arriving || p.escaping || p.escorted) continue;
                if (healthyOnly && !p.need.equals("HEALTHY")) continue;
                c.add(p);
            }
            return c.isEmpty() ? null : c.get(eventRandom.nextInt(c.size()));
        }

        private void demoNextScene() {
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

        private void renderDemoCard(Graphics2D g) {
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

        // ---------- MINIMAP (N toggles): where everyone is, since the camera only shows part of the grounds ----------
        private boolean minimapOn = true;

        private void renderMinimap(Graphics2D g) {
            int mw = 208, mh = 125, mx = 16, my = 210;
            double sx = mw / (double) WORLD_WIDTH, sy = mh / (double) WORLD_HEIGHT;
            long ms = System.currentTimeMillis();
            boolean blink = (ms / 350) % 2 == 0;
            g.setColor(new Color(8, 16, 22, 220));
            g.fillRoundRect(mx - 5, my - 5, mw + 10, mh + 10, 10, 10);
            java.awt.Shape old = g.getClip();
            g.clipRect(mx, my, mw, mh);
            boolean ovIn = insideBuilding != null && !isStorageRoom();
            if (!ovIn && mapBgImage != null) {
                g.drawImage(mapBgImage, mx, my, mw, mh, null);
                g.setColor(new Color(6, 12, 20, 120));
                g.fillRect(mx, my, mw, mh);
            } else {
                g.setColor(new Color(30, 44, 56));
                g.fillRect(mx, my, mw, mh);
                g.setColor(new Color(255, 255, 255, 40));
                g.setFont(new Font("SansSerif", Font.BOLD, 11));
                g.drawString(insideBuilding == null ? "" : "WARD " + (currentWard() + 1) + " · FLOOR " + currentFloor, mx + 8, my + 16);
            }
            int ward = ovIn ? currentWard() : -1;
            for (PatientData p : patients) {
                if (p.isInside != ovIn || (ovIn && (p.floor != currentFloor || p.ward != ward))) continue;
                boolean bad = !p.need.equals("HEALTHY");
                boolean crit = bad && isCritical(p);
                if (p.escaping) g.setColor(blink ? new Color(255, 80, 80) : new Color(255, 190, 60));
                else if (crit) g.setColor(blink ? new Color(255, 70, 70) : new Color(150, 30, 30));
                else if (bad) g.setColor(new Color(245, 200, 70));
                else g.setColor(new Color(120, 220, 140));
                int r = crit || p.escaping ? 3 : 2;
                g.fillOval(mx + (int) (p.posX * sx) - r, my + (int) (p.currentY * sy) - r, r * 2 + 1, r * 2 + 1);
            }
            for (DoctorData d : doctors) {
                if (d.isInside != ovIn || (ovIn && (d.floor != currentFloor || d.ward != ward))) continue;
                g.setColor(new Color(110, 190, 255));
                g.fillRect(mx + (int) (d.posX * sx) - 2, my + (int) (d.currentY * sy) - 2, 5, 5);
            }
            for (GuardData gd : guards) {
                if (gd.inStorage || gd.isInside != ovIn || (ovIn && (gd.floor != currentFloor || gd.ward != ward))) continue;
                g.setColor(new Color(244, 153, 75));
                int px = mx + (int) (gd.posX * sx), py = my + (int) (gd.currentY * sy);
                g.fillPolygon(new int[]{px, px - 3, px + 3}, new int[]{py - 3, py + 3, py + 3}, 3);
            }
            int ox = mx + (int) ((overseerX + PLAYER_WIDTH / 2.0) * sx), oy = my + (int) ((overseerY + PLAYER_HEIGHT / 2.0) * sy);
            g.setColor(Color.WHITE);
            g.fillOval(ox - 3, oy - 3, 7, 7);
            g.setColor(new Color(20, 30, 40));
            g.drawOval(ox - 3, oy - 3, 7, 7);
            double z = zoom();
            if (z > 1.001) {                                   // the part of the grounds the camera shows
                g.setColor(new Color(255, 255, 255, 190));
                g.drawRect(mx + (int) (camX * sx), my + (int) (camY * sy), (int) (mw / z), (int) (mh / z));
            }
            g.setClip(old);
            g.setColor(new Color(244, 153, 75, 200));
            g.drawRoundRect(mx - 5, my - 5, mw + 10, mh + 10, 10, 10);
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.setColor(new Color(151, 177, 188));
            int lx = mx - 2, ly = my + mh + 16;
            g.drawString("N MAP", lx, ly);
            Color[] kc = {new Color(120, 220, 140), new Color(245, 200, 70), new Color(255, 70, 70), new Color(110, 190, 255), new Color(244, 153, 75)};
            String[] kn = {"OK", "SICK", "CRITICAL", "DOCTOR", "GUARD"};
            lx += 44;
            for (int i = 0; i < kc.length; i++) {
                g.setColor(kc[i]);
                g.fillRect(lx, ly - 7, 7, 7);
                g.setColor(new Color(151, 177, 188));
                g.drawString(kn[i], lx + 10, ly);
                lx += 10 + g.getFontMetrics().stringWidth(kn[i]) + 8;
            }
        }

        // ---------- FOLLOW CAMERA (zoomed in, outside and inside) ----------
        private static final double[] ZOOM_LEVELS = {1.8};     // always zoomed in
        private static int zoomIndex = 0;
        private double camX = 0, camY = 0;
        private long camLastNanos = 0L;
        private String camKey = "";

        private double zoom() { return ZOOM_LEVELS[zoomIndex]; }

        /** Zooms on the overseer: the view glides after them and stops at the edge of the map; it snaps when they step through a door or stairs. */
        private void applyCamera(Graphics2D g) {
            double z = zoom();
            if (z <= 1.001) return;
            double vw = WORLD_WIDTH / z, vh = WORLD_HEIGHT / z;
            double tx = overseerX + PLAYER_WIDTH / 2.0, ty = overseerY + PLAYER_HEIGHT / 2.0 - 14;
            double goalX = Math.max(0, Math.min(WORLD_WIDTH - vw, tx - vw / 2));
            double goalY = Math.max(0, Math.min(WORLD_HEIGHT - vh, ty - vh / 2));
            long now = System.nanoTime();
            String key = insideBuilding + "/" + currentFloor;
            if (camLastNanos == 0L || !key.equals(camKey) || Math.abs(goalX - camX) > 400 || Math.abs(goalY - camY) > 300) {
                camX = goalX;
                camY = goalY;
            } else {
                double dt = Math.min(0.1, (now - camLastNanos) / 1e9);
                double k = 1 - Math.exp(-dt * 7.0);
                camX += (goalX - camX) * k;
                camY += (goalY - camY) * k;
            }
            camKey = key;
            camLastNanos = now;
            g.translate(-Math.round(camX * z), -Math.round(camY * z));
            g.scale(z, z);
        }

        /** The trees around the grounds (painted into the background) sway in the wind: thin slices of the picture are shifted sideways. */
        private void renderTreeSway(Graphics2D g) {
            if (mapBgImage == null) return;
            double t = System.nanoTime() / 1_000_000_000.0;
            double wind = 1.1 + 0.6 * Math.sin(t * 0.37) + 1.4 * rainIntensity + (stormDay ? 0.8 : 0.0);     // gusts, stronger in rain
            swayArea(g, 0, 0, 72, 600, t, wind);
            swayArea(g, 1166, 0, 1200, 600, t, wind);
            swayArea(g, 1118, 0, 1166, 408, t, wind);
            // the bushes along the wall and by the court rustle a little too
            int[][] bushes = {{129, 562, 177, 594}, {271, 563, 319, 595}, {451, 562, 499, 594}, {918, 563, 966, 595}, {1081, 560, 1129, 592},
                    {886, 236, 924, 270}, {1038, 236, 1076, 270}};
            for (int i = 0; i < bushes.length; i++) swayArea(g, bushes[i][0], bushes[i][1], bushes[i][2], bushes[i][3], t + i * 0.9, wind * 0.7);
            renderTreeLeaves(g, t, wind);
        }

        /** Leaves drift down from the trees all around the grounds (purely decorative). */
        private void renderTreeLeaves(Graphics2D g, double t, double wind) {
            Color[] palette = {new Color(112, 168, 78), new Color(150, 186, 84), new Color(214, 190, 80), new Color(220, 140, 56), new Color(176, 98, 50)};
            int count = 46;
            for (int i = 0; i < count; i++) {
                double period = 6.5 + ((i * 37) % 50) / 10.0;
                double shifted = t + i * 1.37;
                long cycle = (long) Math.floor(shifted / period);
                double ph = (shifted - cycle * period) / period;
                java.util.Random r = new java.util.Random(cycle * 131L + i * 7919L);
                int zone = i % 3;
                double x0 = zone == 0 ? 4 + r.nextInt(62) : zone == 1 ? 1172 + r.nextInt(24) : 1122 + r.nextInt(38);
                double y0 = 30 + r.nextInt(zone == 2 ? 330 : 520);
                double fall = 80 + r.nextInt(70);
                double x = x0 + Math.sin(ph * 9 + i) * 9 + ph * (zone == 0 ? 34 : -34 + (zone == 2 ? 10 : 0)) * (0.6 + wind * 0.25);
                double y = y0 + ph * fall;
                double a = ph < 0.1 ? ph / 0.1 : ph > 0.8 ? (1 - ph) / 0.2 : 1.0;
                Color c = palette[r.nextInt(palette.length)];
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(235 * a)));
                boolean flip = ((int) (ph * 14 + i)) % 2 == 0;
                if (flip) { g.fillRect((int) x, (int) y, 5, 3); g.setColor(new Color(0, 0, 0, 40)); g.fillRect((int) x + 1, (int) y + 1, 3, 1); } else { g.fillRect((int) x, (int) y, 3, 5); g.setColor(new Color(0, 0, 0, 40)); g.fillRect((int) x + 1, (int) y + 1, 1, 3); }
            }
        }

        private void swayArea(Graphics2D g, int x0, int y0, int x1, int y1, double t, double amp) {
            double kx = mapBgImage.getWidth() / (double) WORLD_WIDTH, ky = mapBgImage.getHeight() / (double) WORLD_HEIGHT;
            java.awt.Shape oldClip = g.getClip();
            g.clipRect(x0, y0, x1 - x0, y1 - y0);
            for (int y = y0; y < y1; y += 3) {
                int dx = (int) Math.round(Math.sin(t * 1.7 + y * 0.03 + x0 * 0.013) * amp
                        + Math.sin(t * 2.9 + y * 0.071) * amp * 0.35);
                if (dx == 0) continue;
                g.drawImage(mapBgImage, x0 + dx, y, x1 + dx, y + 3,
                        (int) (x0 * kx), (int) (y * ky), (int) (x1 * kx), (int) ((y + 3) * ky), null);
            }
            g.setClip(oldClip);
        }

        /** Indoors: the lights hum and now and then stutter or cut out for a moment, like an old building. */
        private void renderOldBuildingFlicker(Graphics2D g) {
            double cut = blackoutTonight ? smooth((darkness() - 0.3) / 0.2) : 0.0;
            if (cut > 0.01) {                       // storm blackout: every interior light is dead
                renderInteriorBlackout(g, cut);
                return;
            }
            long ms = System.currentTimeMillis();
            float alpha = 0.03f + 0.012f * (float) Math.sin(ms / 140.0);               // a constant weak hum
            long slot = ms / 4200L;                                                    // every ~4 s there may be a stutter (rarely)
            java.util.Random r = new java.util.Random(slot * 7919L + currentFloor * 31L + currentWard() * 17L);
            if (r.nextInt(100) < 18) {
                long dt = ms - (slot * 4200L + r.nextInt(3000));
                if (dt >= 0 && dt < 260) {
                    int step = (int) (dt / 55);
                    boolean out = (step * 7 + slot) % 3 == 0;
                    alpha += out ? 0.26f : (step % 2 == 0 ? 0.06f : 0.14f);
                }
            }
            if (alpha > 0.005f) {
                g.setColor(new Color(4, 8, 14, Math.min(235, Math.round(alpha * 255))));
                g.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            }
        }

        /** Blackout indoors: the room is almost black; only a small pool of light follows the overseer's torch, with a faint spark now and then. */
        private void renderInteriorBlackout(Graphics2D g, double cut) {
            long ms = System.currentTimeMillis();
            float wobble = 1f + 0.04f * (float) Math.sin(ms / 170.0);
            float radius = 170f * wobble;
            float cx = overseerX + PLAYER_WIDTH / 2f, cy = overseerY + PLAYER_HEIGHT / 2f;
            int edge = (int) Math.round(232 * cut), mid = (int) Math.round(150 * cut);
            Graphics2D d = (Graphics2D) g.create();
            d.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(cx, cy), radius,
                    new float[]{0f, 0.45f, 1f},
                    new Color[]{new Color(3, 5, 12, 0), new Color(3, 5, 12, mid), new Color(3, 5, 12, edge)}));
            d.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            d.dispose();
        }

        // ---------- contagion drawing ----------
        /** The isolation ward is the small building by the wall: a red cross over the door and a dot per bed. */
        private void renderIsolationWard(Graphics2D g) {
            int cx = 210, cy = 400;
            g.setColor(new Color(236, 240, 238));
            g.fillRoundRect(cx - 11, cy - 11, 22, 22, 6, 6);
            g.setColor(new Color(206, 52, 56));
            g.fillRect(cx - 7, cy - 2, 14, 4);
            g.fillRect(cx - 2, cy - 7, 4, 14);
            int beds = isolationBeds();
            for (int i = 0; i < beds; i++) {
                int bx = cx - (beds * 9) / 2 + 4 + i * 9;
                g.setColor(new Color(10, 16, 24, 200));
                g.fillOval(bx - 4, cy + 14, 8, 8);
                g.setColor(i < isolationWard.size() ? new Color(214, 70, 70) : new Color(110, 190, 130));
                g.fillOval(bx - 3, cy + 15, 6, 6);
            }
        }

        /** A pale green haze around contagious, unmasked residents shows who is spreading illness. */
        private void drawContagionAura(Graphics2D g, PatientData p, int x, int y) {
            if (!contagious(p) || p.masked) return;
            float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 260.0 + p.id);
            float r = (p.isInside ? 46f : 36f);
            float cx = x + PLAYER_WIDTH / 2f, cy = y - 4f;
            g.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(cx, cy), r,
                    new float[]{0f, 1f}, new Color[]{new Color(150, 230, 90, Math.round(120 * pulse)), new Color(150, 230, 90, 0)}));
            g.fillOval((int) (cx - r), (int) (cy - r), (int) (2 * r), (int) (2 * r));
        }

        private void drawMask(Graphics2D g, PatientData p, int x, int y) {
            if (!p.masked || !contagious(p)) return;
            g.setColor(new Color(236, 244, 246));
            g.fillRoundRect(x + PLAYER_WIDTH / 2 - 5, y - 7, 10, 5, 3, 3);
            g.setColor(new Color(120, 170, 190));
            g.drawRoundRect(x + PLAYER_WIDTH / 2 - 5, y - 7, 10, 5, 3, 3);
        }

        /** Small status pill under the HUD: masks, isolation beds, how many are sick, and the I-key prompt. */
        private void renderContagionHud(Graphics2D g) {
            if (day <= 1 && infectionsTotal == 0 && masks == 4 && isolationWard.isEmpty()) return;
            int sick = 0;
            for (PatientData p : patients) if (contagious(p)) sick++;
            PatientData near = nearestIsolable();
            int w = 262, h = near != null ? 44 : 26;
            int x = WORLD_WIDTH - 24 - w, y = 136;
            g.setColor(new Color(8, 15, 23, 205));
            g.fillRoundRect(x, y, w, h, 9, 9);
            g.setColor(new Color(150, 225, 120));
            g.fillRoundRect(x, y, 3, h, 3, 3);
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(210, 236, 244));
            g.drawString("MASKS " + masks, x + 14, y + 17);
            g.setColor(isolationWard.size() >= isolationBeds() ? new Color(240, 150, 125) : new Color(150, 225, 120));
            g.drawString("ISOLATION " + isolationWard.size() + "/" + isolationBeds(), x + 82, y + 17);
            g.setColor(sick > 0 ? new Color(255, 222, 149) : new Color(151, 177, 188));
            g.drawString("SICK " + sick, x + 178, y + 17);
            g.setColor(new Color(151, 177, 188));
            g.drawString("K BUY", x + 218, y + 17);
            if (near != null) {
                g.setColor(new Color(255, 240, 205));
                g.drawString("[I]  ISOLATE " + nameOf(near).toUpperCase(), x + 14, y + 36);
            }
        }

        // ---------- run report ----------
        /** A round top value that divides evenly into the chart's four grid steps. */
        private static int niceMax(int v) {
            if (v <= 4) return 4;
            if (v <= 8) return 8;
            if (v <= 12) return 12;
            if (v <= 16) return 16;
            if (v <= 20) return 20;
            int mag = 1;
            while (mag * 10 < v) mag *= 10;
            for (int m : new int[]{2, 4, 8, 10}) if (m * mag >= v) return m * mag;
            return 20 * mag;
        }

        private Rectangle chartFrame(Graphics2D g, int x, int y, int w, int h, String title, String note) {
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

        private void chartGrid(Graphics2D g, Rectangle pl, int yMax, int yMin) {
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

        private void emptyChart(Graphics2D g, Rectangle pl) {
            g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.setColor(new Color(151, 177, 188));
            String t = "Not enough data yet.";
            g.drawString(t, pl.x + (pl.width - g.getFontMetrics().stringWidth(t)) / 2, pl.y + pl.height / 2);
        }

        private void barChart(Graphics2D g, int x, int y, int w, int h, String title, int[] colA, Color ca, int[] colB, Color cb, String note) {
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

        private void lineChart(Graphics2D g, int x, int y, int w, int h, String title, int[][] series, Color[] colors, String[] names, boolean fill) {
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

        private void renderRunReport(Graphics2D g) {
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

        private void renderOverlays(Graphics2D g) {
            renderContagionHud(g);
            renderGoalsCard(g);
            renderTutorial(g);
            renderNotices(g);
        }

        /** Draws the two gate leaves (art embedded in GateArt.java). They slide apart behind the pillars as gateOpen goes 0 -> 1. */
        private void renderWallOverlay(Graphics2D g) {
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
        private boolean gateArtFailed = false;
        private static final int GATE_DRAW_HEIGHT = 130;                                         // drawn height (art is 196 tall): lower = smaller gate
        private static final int GATE_DRAW_Y = GateArt.Y + GateArt.HEIGHT - GATE_DRAW_HEIGHT;     // keeps the bottom on the wall base

        private final java.util.Map<BufferedImage, double[]> torchTipCache = new java.util.IdentityHashMap<>();

        /** Finds the lit tip of the flashlight in a sprite frame (the one bright-cream pixel colour). Null if none. */
        private double[] torchTipOf(BufferedImage frame) {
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
        private double[] guardBeamOrigin(GuardData guard) {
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

        private boolean isOverseerInGuardLight() {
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

        private void renderOverseerLightGlow(Graphics2D g) {
            Graphics2D glow = (Graphics2D) g.create();
            glow.setColor(new Color(255, 230, 145, 48));
            glow.fillOval(overseerX - 8, overseerY - 12, PLAYER_WIDTH + 16, PLAYER_HEIGHT + 24);
            glow.setColor(new Color(255, 239, 183, 36));
            glow.fillOval(overseerX - 3, overseerY - 6, PLAYER_WIDTH + 6, PLAYER_HEIGHT + 12);
            glow.dispose();
        }

        // ---------- street lamps, lit windows, door lights ----------
        private static final int[][] LAMPS = {          // base x, base y (world pixels)
                {309, 338}, {509, 338}, {716, 236}, {1066, 330}, {312, 428},
                {100, 598}, {225, 598}, {1010, 598}, {1160, 598}};
        private static final int[] WIN_COLS_X = {158, 208, 258, 358, 408, 458, 560, 610, 660};
        private static final int[] WIN_ROWS_Y = {108, 153, 197, 237};
        private static final int[] SMALL_WIN_X = {165, 210, 255};
        private static final int[] DOOR_X = {208, 408, 610, 210};
        private static final int[] DOOR_Y = {268, 268, 268, 455};

        private boolean lampsPowered() {
            return !(blackoutTonight && darkness() > 0.3);
        }

        /** The lamp posts themselves (always there; the bulb only shines when it is dark and the power is on). */
        private void renderLampPosts(Graphics2D g) {
            boolean lit = lampsPowered() && darkness() > 0.3;
            for (int[] l : LAMPS) {
                int x = l[0], y = l[1];
                g.setColor(new Color(0, 0, 0, 60));
                g.fillOval(x - 7, y - 3, 14, 6);
                g.setColor(new Color(36, 40, 50));
                g.fillRect(x - 4, y - 4, 8, 4);
                g.fillRect(x - 1, y - 32, 3, 29);
                g.setColor(new Color(58, 64, 78));
                g.fillRect(x - 6, y - 37, 12, 6);
                g.setColor(lit ? new Color(255, 238, 168) : new Color(150, 156, 160));
                g.fillRect(x - 4, y - 36, 8, 3);
            }
        }

        /** Night glow (drawn over the tint): lamp pools, windows in the buildings, lights over the doors. */
        private void renderOutdoorLights(Graphics2D g, double lamp) {
            long ms = System.currentTimeMillis();
            java.awt.Composite old = g.getComposite();
            for (int[] l : LAMPS) {
                float cx = l[0], cy = l[1] - 34;
                int a = (int) Math.round(120 * lamp);
                float r = l[1] > 560 ? 70f : 96f;
                g.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(cx, cy + 14), r,
                        new float[]{0f, 0.5f, 1f},
                        new Color[]{new Color(255, 214, 130, a), new Color(255, 200, 110, a / 3), new Color(255, 200, 110, 0)}));
                g.fillOval((int) (cx - r), (int) (cy + 14 - r), (int) (2 * r), (int) (2 * r));
                g.setColor(new Color(255, 244, 190, (int) Math.round(235 * lamp)));
                g.fillRect((int) cx - 4, (int) cy + 1, 8, 3);
            }
            // door lamps
            for (int i = 0; i < DOOR_X.length; i++) {
                float cx = DOOR_X[i], cy = DOOR_Y[i];
                int a = (int) Math.round(130 * lamp);
                g.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(cx, cy + 12), 44f,
                        new float[]{0f, 1f}, new Color[]{new Color(255, 214, 130, a), new Color(255, 200, 110, 0)}));
                g.fillOval((int) cx - 44, (int) cy + 12 - 44, 88, 88);
                g.setColor(new Color(255, 240, 180, (int) Math.round(230 * lamp)));
                g.fillRect((int) cx - 3, (int) cy - 2, 6, 3);
            }
            // windows: most are lit, a few stay dark, one or two buzz
            int idx = 0;
            for (int row = 0; row < WIN_ROWS_Y.length; row++) {
                for (int col = 0; col < WIN_COLS_X.length; col++, idx++) {
                    drawGlowWindow(g, WIN_COLS_X[col], WIN_ROWS_Y[row], 22, 20, idx, ms, lamp);
                }
            }
            for (int i = 0; i < SMALL_WIN_X.length; i++) drawGlowWindow(g, SMALL_WIN_X[i], 431, 22, 16, 100 + i, ms, lamp);
            g.setComposite(old);
        }

        private void drawGlowWindow(Graphics2D g, int cx, int cy, int w, int h, int idx, long ms, double lamp) {
            int hash = (idx * 2654435761L % 7 + 7) % 7 == 0 ? 0 : 1;         // roughly 1 in 7 windows is dark
            if (hash == 0) return;
            double buzz = 1.0;
            if (idx % 11 == 3) buzz = 0.75 + 0.25 * Math.sin(ms / 230.0 + idx);   // a tired old bulb
            int a = (int) Math.round(215 * lamp * buzz);
            g.setColor(new Color(255, 222, 140, Math.max(0, Math.min(255, a))));
            g.fillRect(cx - w / 2, cy - h / 2, w, h);
            g.setColor(new Color(255, 190, 90, (int) Math.round(55 * lamp * buzz)));
            g.fillRect(cx - w / 2 - 3, cy - h / 2 - 3, w + 6, h + 6);
        }

        /** Applies the outdoor night tint and draws lightweight warm beams around lights. */
        private void renderNightLighting(Graphics2D g) {
            Graphics2D lighting = (Graphics2D) g.create();
            double dark = darkness();
            double lamp = smooth((dark - 0.3) / 0.4);          // lights fade on as it gets dark
            lighting.setColor(new Color(8, 13, 30, (int) Math.round(125 * dark)));
            lighting.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
            if (blackoutTonight && dark > 0.3) {             // storm blackout: no lamps, much darker
                lighting.setColor(new Color(2, 4, 14, (int) Math.round(105 * dark)));
                lighting.fillRect(0, 0, WORLD_WIDTH, WORLD_HEIGHT);
                lighting.setColor(new Color(255, 229, 133, 125));            // only the guards' flashlights still work
                for (GuardData guard : guards) {
                    if (guard.inStorage || guard.isInside) continue;
                    renderPixelBeam(lighting, guard, 1.0);
                }
                lighting.dispose();
                return;
            }
            if (lamp <= 0.01) {
                lighting.dispose();
                return;
            }

            renderOutdoorLights(lighting, lamp);

            // Add simple translucent beams over the tint. Avoid per-frame clear compositing,
            // which can force the renderer into expensive software blending on large areas.
            lighting.setColor(new Color(255, 229, 133, (int) Math.round(105 * lamp)));

            for (RoadTrafficCar car : roadTraffic) {
                double direction = car.movingRight ? 1.0 : -1.0;
                double frontX = car.movingRight ? car.x + car.width : car.x;
                double centerY = car.laneY + ROAD_CAR_HEIGHT / 2.0;
                renderPixelCone(lighting, frontX, centerY, direction, 0.0, 128, 8, 30, lamp, false);   // pixel-art headlight beam
            }

            for (GuardData guard : guards) {
                if (guard.inStorage || guard.isInside) continue;
                renderPixelBeam(lighting, guard, lamp);
            }

            for (RoadTrafficCar car : roadTraffic) {
                int lampX = (int) Math.round(car.movingRight ? car.x + car.width - 6 : car.x + 1);
                lighting.setColor(new Color(255, 246, 190, (int) Math.round(235 * lamp)));
                lighting.fillRect(lampX, car.laneY + 11, 4, 6);
                lighting.fillRect(lampX, car.laneY + ROAD_CAR_HEIGHT - 17, 4, 6);
                lighting.setColor(new Color(255, 229, 133, (int) Math.round(105 * lamp)));
            }
            lighting.dispose();
        }

        // ---------- TUTORIAL: logic ----------
        private void updateTutorial() {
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

        private void advanceTutorial() {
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

        private void endTutorial(String message) {
            tutorialActive = false;
            long now = System.currentTimeMillis();
            for (PatientData p : patients) p.needTimer = now;   // normal sickness timers start fresh
            if (!message.isEmpty()) {
                currentEvent = message;
                addNotice(message, new Color(245, 200, 112));
            }
        }

        private void skipTutorial() {
            if (tutorialActive) endTutorial("Tutorial skipped. Good luck, Overseer!");
        }

        // ---------- TUTORIAL + NOTICES: drawing ----------
        private List<String> wrapText(Graphics2D g, String text, int maxWidth, Font font) {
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

        private void renderTutorial(Graphics2D g) {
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

        private void renderNotices(Graphics2D g) {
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
        private void renderPauseSettings(Graphics2D g) {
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
        private void renderPauseMenu(Graphics2D g) {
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

        // ---------- SAVE / LOAD ----------
        private static Path savePath() {
            return Paths.get(System.getProperty("user.home"), ".quarantine_haven", "savegame.properties");
        }

        private static void put(Properties pr, String key, Object value) {
            pr.setProperty(key, String.valueOf(value));
        }

        private static int getI(Properties pr, String key, int def) {
            try { return Integer.parseInt(pr.getProperty(key, String.valueOf(def)).trim()); } catch (Exception e) { return def; }
        }

        private static float getF(Properties pr, String key, float def) {
            try { return Float.parseFloat(pr.getProperty(key, String.valueOf(def)).trim()); } catch (Exception e) { return def; }
        }

        private static boolean getB(Properties pr, String key, boolean def) {
            String v = pr.getProperty(key);
            return v == null ? def : Boolean.parseBoolean(v.trim());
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

        private void resetToDayOne() {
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

        private synchronized boolean saveGame() {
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
        private synchronized boolean loadGame() {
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
        private void renderHirePanel(Graphics2D g) {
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

        private void renderInteractionPrompt(Graphics2D g) {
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

        private void renderHud(Graphics2D g) {
            if (insideBuilding != null) {
                renderInteriorHud(g);
                return;
            }
            int panelX = 24, panelY = 18, panelWidth = 1152, panelHeight = 112;
            g.setPaint(new GradientPaint(panelX, panelY, new Color(15, 27, 40, 246),
                    panelX, panelY + panelHeight, new Color(20, 36, 49, 238)));
            g.fillRoundRect(panelX, panelY, panelWidth, panelHeight, 14, 14);
            g.setColor(new Color(104, 148, 159, 180));
            g.drawRoundRect(panelX, panelY, panelWidth, panelHeight, 14, 14);
            g.setColor(new Color(244, 153, 75));
            g.fillRoundRect(panelX, panelY, panelWidth, 4, 7, 7);
            g.setFont(new Font("SansSerif", Font.BOLD, 21));
            g.setColor(new Color(244, 244, 236));
            g.drawString("QUARANTINE HAVEN", panelX + 20, panelY + 31);
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(163, 188, 196));
            g.drawString("OVERSIGHT  /  COMMUNITY STATUS", panelX + 22, panelY + 47);
            String location = insideBuilding == null
                    ? "GROUNDS ACTIVE"
                    : insideBuilding.toUpperCase() + "  ·  FLOOR " + currentFloor;
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            int locationWidth = Math.min(380, g.getFontMetrics().stringWidth(location) + 40);
            int locationX = panelX + panelWidth - locationWidth - 18;
            g.setColor(new Color(27, 53, 62, 230));
            g.fillRoundRect(locationX, panelY + 19, locationWidth, 30, 10, 10);
            g.setColor(new Color(90, 181, 155));
            g.fillOval(locationX + 11, panelY + 30, 8, 8);
            g.setColor(new Color(209, 232, 222));
            drawFittedString(g, location, locationX + 26, panelY + 39,
                    locationWidth - 36, new Font("SansSerif", Font.BOLD, 12));
            // only a small "holding" pill - weather and stock levels are no longer on the screen
            if (overseerTool != TOOL_NONE) {
                g.setColor(new Color(27, 53, 62, 230));
                g.fillRoundRect(panelX + 290, panelY + 19, 270, 30, 10, 10);
                g.setColor(new Color(244, 153, 75));
                g.fillOval(panelX + 301, panelY + 30, 8, 8);
                g.setColor(new Color(209, 232, 222));
                drawFittedString(g, "HOLDING " + TOOL_NAMES[overseerTool] + "  ·  F  USE",
                        panelX + 316, panelY + 39, 236, new Font("SansSerif", Font.BOLD, 11));
            }
            g.setColor(new Color(92, 119, 132, 170));
            g.drawLine(panelX + 18, panelY + 57, panelX + panelWidth - 18, panelY + 57);
            String[] metricLabels = {"DAY", "RESIDENTS", "NEXT TRUCK", "SCORE", "SUPPLY POINTS"};
            String[] metricValues = {
                    endlessMode ? String.format("%02d  ∞", day) : String.format("%02d / %d", day, WIN_DAYS), String.valueOf(patients.size() + isolationWard.size()),
                    String.format("%02d:%02d", secondsRemaining / 60, secondsRemaining % 60),
                    String.format("%,d", score), String.format("%,d", currencyPoints)
            };
            Color[] metricColors = {
                    new Color(244, 174, 103), new Color(213, 231, 235),
                    new Color(132, 207, 228), new Color(236, 224, 190),
                    new Color(245, 200, 112)
            };
            int metricX = panelX + 18;
            int metricWidth = (panelWidth - 36) / metricLabels.length;
            for (int i = 0; i < metricLabels.length; i++) {
                int x = metricX + i * metricWidth;
                if (i > 0) {
                    g.setColor(new Color(92, 119, 132, 125));
                    g.drawLine(x, panelY + 67, x, panelY + 103);
                }
                g.setFont(new Font("SansSerif", Font.BOLD, 10));
                g.setColor(new Color(151, 177, 188));
                g.drawString(metricLabels[i], x + 16, panelY + 76);
                g.setFont(new Font("SansSerif", Font.BOLD, 20));
                g.setColor(metricColors[i]);
                g.drawString(metricValues[i], x + 16, panelY + 99);
                if (i == 1) {      // run goal + losses next to the resident count
                    int vw = g.getFontMetrics().stringWidth(metricValues[i]);
                    g.setFont(new Font("SansSerif", Font.BOLD, 10));
                    g.setColor(new Color(240, 214, 160));
                    g.drawString(endlessMode ? "SAVED " + dischargedCount : "SAVED " + dischargedCount + "/" + WIN_DISCHARGED, x + 16 + vw + 10, panelY + 90);
                    g.setColor(lostCount - lostBaseline > 0 ? new Color(240, 140, 115) : new Color(151, 177, 188));
                    g.drawString("LOST " + (lostCount - lostBaseline) + "/" + LOSE_DEATHS, x + 16 + vw + 10, panelY + 102);
                }
            }
            // the two info strips sit at the bottom-left so the basketball court stays visible
            int stripY = WORLD_HEIGHT - 38;
            g.setColor(new Color(8, 15, 23, 224));
            g.fillRoundRect(24, stripY, 520, 30, 9, 9);
            g.setColor(new Color(244, 153, 75));
            g.fillRoundRect(24, stripY, 3, 30, 3, 3);
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(244, 183, 127));
            g.drawString("LATEST", 39, stripY + 19);
            drawFittedString(g, currentEvent, 89, stripY + 19, 445,
                    new Font("SansSerif", Font.PLAIN, 10));
            int playY = stripY - 36;
            g.setColor(new Color(8, 15, 23, 224));
            g.fillRoundRect(24, playY, 520, 30, 9, 9);
            g.setColor(new Color(107, 177, 196));
            g.fillRoundRect(24, playY, 3, 30, 3, 3);
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            g.setColor(new Color(151, 177, 188));
            g.drawString("PLAY", 39, playY + 19);
            String controlSummary = "WASD MOVE · E USE · F TOOL · 1–3 TASKS · 4 CALL · 5 RECALL · H HIRE · I ISOLATE · K MASKS · BKSP PAUSE";
            drawFittedString(g, controlSummary, 72, playY + 19, 380,
                    new Font("SansSerif", Font.PLAIN, 9));
            String displayMode = Game.config().graphics().getDisplayMode() == DisplayMode.FULLSCREEN
                    ? "F11 FULLSCREEN" : "F11 WINDOWED";
            g.setFont(new Font("SansSerif", Font.BOLD, 9));
            g.setColor(new Color(151, 177, 188));
            g.drawString(displayMode, 456, playY + 19);
        }

        private void renderInteriorHud(Graphics2D g) {
            int panelX = 20, panelY = 12, panelWidth = WORLD_WIDTH - 40, panelHeight = 86;
            g.setPaint(new GradientPaint(panelX, panelY, new Color(15, 27, 40, 244),
                    panelX, panelY + panelHeight, new Color(20, 36, 49, 232)));
            g.fillRoundRect(panelX, panelY, panelWidth, panelHeight, 12, 12);
            g.setColor(new Color(104, 148, 159, 170));
            g.drawRoundRect(panelX, panelY, panelWidth, panelHeight, 12, 12);
            g.setColor(new Color(244, 153, 75));
            g.fillRoundRect(panelX, panelY, panelWidth, 3, 6, 6);
            g.setFont(new Font("SansSerif", Font.BOLD, 17));
            g.setColor(new Color(244, 244, 236));
            g.drawString("QUARANTINE HAVEN", panelX + 16, panelY + 24);
            String location = isStorageRoom() ? insideBuilding.toUpperCase()
                    : insideBuilding.toUpperCase() + "  ·  FLOOR " + currentFloor;
            drawFittedString(g, location, panelX + panelWidth - 360, panelY + 24, 340,
                    new Font("SansSerif", Font.BOLD, 11));
            String[] labels = {"DAY", "RESIDENTS", "NEXT TRUCK", "SCORE", "SUPPLY POINTS"};
            String[] values = {endlessMode ? String.format("%02d ∞", day) : String.format("%02d/%d", day, WIN_DAYS), String.valueOf(patients.size() + isolationWard.size()),
                    String.format("%02d:%02d", secondsRemaining / 60, secondsRemaining % 60),
                    String.format("%,d", score), String.format("%,d", currencyPoints)};
            Color[] colors = {new Color(244, 174, 103), new Color(213, 231, 235),
                    new Color(132, 207, 228), new Color(236, 224, 190), new Color(245, 200, 112)};
            int columnX = panelX + 16;
            int columnWidth = 500 / labels.length;
            for (int i = 0; i < labels.length; i++) {
                int x = columnX + i * columnWidth;
                g.setFont(new Font("SansSerif", Font.BOLD, 9));
                g.setColor(new Color(151, 177, 188));
                g.drawString(labels[i], x, panelY + 45);
                g.setFont(new Font("SansSerif", Font.BOLD, 14));
                g.setColor(colors[i]);
                g.drawString(values[i], x, panelY + 62);
            }
            if (isStorageRoom()) {   // the stock board lives in the storage room only
                drawResourceCounter(g, panelX + 536, panelY + 84, "FOOD", food, new Color(109, 198, 146), storedStock[0], 131);
                drawResourceCounter(g, panelX + 667, panelY + 84, "WATER", water, new Color(105, 186, 225), storedStock[1], 139);
                drawResourceCounter(g, panelX + 806, panelY + 84, "MEDICINE", medicine, new Color(226, 138, 128), storedStock[2], 172);
                drawResourceCounter(g, panelX + 978, panelY + 84, "MATERIALS", materials, new Color(215, 184, 126), storedStock[3], 200);
                g.setFont(new Font("SansSerif", Font.BOLD, 9));
                g.setColor(new Color(166, 188, 194));
                g.drawString("WASTE " + waste + "%  ·  " + stackedTrashCount + " PILES", panelX + 536, panelY + 61);
            }
            if (isStorageRoom()) {
                g.setColor(new Color(8, 15, 23, 224));
                g.fillRoundRect(panelX, panelY + panelHeight + 8, 620, 28, 9, 9);
                g.setColor(new Color(244, 153, 75));
                g.fillRoundRect(panelX, panelY + panelHeight + 8, 3, 28, 3, 3);
                g.setFont(new Font("SansSerif", Font.BOLD, 10));
                g.setColor(new Color(244, 183, 127));
                g.drawString("LATEST", panelX + 15, panelY + panelHeight + 26);
                g.setColor(new Color(229, 237, 235));
                drawFittedString(g, currentEvent, panelX + 65, panelY + panelHeight + 26, 540,
                        new Font("SansSerif", Font.PLAIN, 10));
            }
        }

        private void drawResourceCounter(Graphics2D g, int x, int baseline, String label, int value, Color color) {
            drawResourceCounter(g, x, baseline, label, value, color, 0, 0);
        }

        /** Like above, plus a small "+N stored" note (or just "+N" if the column is tight) when some of the item is in storage. */
        private void drawResourceCounter(Graphics2D g, int x, int baseline, String label, int value, Color color,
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

        private void drawFittedString(Graphics2D g, String text, int x, int baseline, int maxWidth, Font font) {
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

        private BufferedImage currentDoctorFrame(DoctorData doctor) {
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

        private void renderDoctor(Graphics2D g, int x, int y, String label, DoctorData doctor) {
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

        private BufferedImage currentPatientFrame(PatientData patient) {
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

        private void renderPatientWithSpriteAndHealth(Graphics2D g, int x, int y, String label, String need, float hp,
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
        private void drawPatientTag(Graphics2D g, int x, int y, String label, String need, PatientData patient) {
            boolean leaving = patient != null && patient.leaving;
            String status = leaving ? "DISCHARGED" : (patient != null && patient.escaping) ? "ESCAPING!" : (patient != null && patient.escorted) ? "ESCORTED" : (patient != null && isCritical(patient)) ? "CRITICAL!" : (patient != null && patient.resting) ? "RESTING" : need;
            String days = patient == null ? ""
                    : "  " + Math.max(1, Math.min(QUARANTINE_DAYS, day - patient.arrivalDay + 1)) + "/" + QUARANTINE_DAYS;
            drawEntityLabel(g, label + " [" + status + "]" + days, x + PLAYER_WIDTH / 2, y + 42,
                    leaving ? new Color(160, 235, 180)
                            : (patient != null && isCritical(patient)) ? new Color(255, 140, 120)
                            : need.equals("HEALTHY") ? new Color(229, 237, 226) : new Color(255, 222, 149));
        }

        private BufferedImage currentGuardFrame(GuardData guard) {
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

        private void renderGuardian(Graphics2D g, int x, int y, String label, GuardData guard) {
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
                Graphics2D t = (Graphics2D) g.create();
                t.translate(x + 24, y + PLAYER_HEIGHT - 2);
                t.rotate(0.35 + swing);
                drawToolShape(t, guard.taskState == 8 ? TOOL_MOP : TOOL_BROOM);
                t.dispose();
                label = label + (guard.taskState == 8 ? " - mopping" : " - sweeping");
            }
            drawEntityLabel(g, label, x + PLAYER_WIDTH / 2, y + 42, new Color(231, 235, 249));
        }

        private void renderOverseer(Graphics2D g, int x, int y) {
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

        private void drawAnimatedFrame(Graphics2D g, BufferedImage frame, int x, int y, int height) {
            int width = Math.max(1, (int) Math.round(height * frame.getWidth() / (double) frame.getHeight()));
            int groundY = y + PLAYER_HEIGHT;
            int drawX = x + PLAYER_WIDTH / 2 - width / 2;
            int drawY = groundY - height;
            drawSoftShadow(g, x, groundY);
            g.drawImage(frame, drawX, drawY, width, height, null);
        }

        private void drawCharacterSprite(Graphics2D g, BufferedImage sprite, int x, int y, int height) {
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

        private void drawEntityLabel(Graphics2D g, String text, int centerX, int baseline, Color color) {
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

        private void renderCharacterBadge(Graphics2D g, int x, int y, Color color, String label, String tag) {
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

        private void drawRoadCar(Graphics2D g, RoadTrafficCar car) {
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

        private int getArrivalTruckWidth(BufferedImage sprite) {
            if (sprite == null) return 0;
            return Math.max(1, (int) Math.round(ARRIVAL_TRUCK_HEIGHT *
                    sprite.getWidth() / (double) sprite.getHeight()));
        }

        private void drawArrivalTruck(Graphics2D g, BufferedImage sprite, float x, int y) {
            if (sprite == null) return;
            int width = getArrivalTruckWidth(sprite);
            Graphics2D truckGraphics = (Graphics2D) g.create();
            truckGraphics.translate(Math.round(x), y);
            truckGraphics.scale(width / (double) sprite.getWidth(),
                    ARRIVAL_TRUCK_HEIGHT / (double) sprite.getHeight());
            truckGraphics.drawImage(sprite, 0, 0, null);
            truckGraphics.dispose();
        }

        private void drawStackedTrash(Graphics2D g, int x, int y, int count) {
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
    }
}