package com.example.game;

import com.example.game.model.StaffUnit;
import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/** All the shared game state: constants and fields (day, resources, patients, staff, storage, camera, flags ...). The other Shelter* classes build on this one. */
abstract class ShelterBase extends GameScreen {
    ShelterBase() {
        super("SHELTER_SCREEN");
    }

    static final int WORLD_WIDTH = 1200;
    static final int WORLD_HEIGHT = 720;
    static final int ROAD_CAR_HEIGHT = 44;
    static final double ROAD_CAR_BOUNCE_HZ = 3.7;               // bounces per second (all cars)
    static final int ROAD_CAR_SPAWN_GAP = 100;
    static final int ROAD_LANE_UPPER_Y = 614;   // top of a car driving right (upper lane)
    static final int ROAD_LANE_LOWER_Y = 670;   // top of a car driving left (lower lane)
    static final float ROAD_TRAFFIC_SPEED = 132.0f;
    static final int ARRIVAL_TRUCK_HEIGHT = 56;
    static final float ARRIVAL_TRUCK_SPEED = 132.0f;
    static final int ARRIVAL_TRUCK_Y = ROAD_LANE_UPPER_Y + (ROAD_CAR_HEIGHT - ARRIVAL_TRUCK_HEIGHT) / 2;
    static final float HIRE_DROP_OFF_X = 700f;   // the recruitment van drops the new hire when it passes the gate
    // Pedestrians stroll along the pavement between the wall and the road (much slower than the cars)
    static final int PEDESTRIAN_HEIGHT = 58;
    static final float PEDESTRIAN_SPEED = 26.0f;       // px per second (cars do 132)
    static final int PEDESTRIAN_LANE_RIGHT_Y = 591;    // feet of someone walking right
    static final int PEDESTRIAN_LANE_LEFT_Y = 603;     // feet of someone walking left (nearer the road)
    static final int PEDESTRIAN_MAX = 5;
    static final int PEDESTRIAN_EDGE_MARGIN = PEDESTRIAN_HEIGHT / 2 + 4;  // centre is this far past the edge = fully out of sight
    static final long PEDESTRIAN_FRAME_MILLIS = 120L;
    static final int PEDESTRIAN_VARIANTS = 6;      // 3 men + 3 women (pedestrian_1..6_walk_side.png)
    static final float[] PEDESTRIAN_HUES = {0.00f, 0.33f, 0.08f, 0.78f, 0.50f, 0.92f};   // only used if the PNGs are missing

    int day = 1;
    int score = 300;
    int currencyPoints = 350;
    int power = 98;
    int waste = 22;
    int stackedTrashCount = 0;
    int food = 120;
    int water = 120;
    int medicine = 60;
    int materials = 40;
    static final int DAY_DURATION_SECONDS = 300;
    // Day cycle: full daylight until 2:00, slowly darkens until full night at 4:00, night until 5:00.
    // After the 5:00 mark the next day starts and the sun slowly rises over its first 45 seconds.
    static final double DUSK_START_SECONDS = 120.0;
    static final double FULL_NIGHT_SECONDS = 240.0;
    static final double SUNRISE_SECONDS = 45.0;
    int secondsRemaining = DAY_DURATION_SECONDS;
    long lastTickTime = System.currentTimeMillis();
    String currentEvent = "Welcome to Quarantine Haven! Follow the tutorial card (press T to skip it).";
    int overseerX = 580;
    int overseerY = 420;

    static double smooth(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3 - 2 * t);
    }

    static final int PLAYER_WIDTH = 26;
    static final int PLAYER_HEIGHT = 26;
    static final int PLAYER_COLLISION_WIDTH = 20;
    static final int PLAYER_COLLISION_HEIGHT = 14;
    static final int OVERSEER_DRAW_HEIGHT = 56;
    static final float MOVE_SPEED = 2.5f; // pixels per step; fractions are carried over between steps
    float moveRemainderX = 0f, moveRemainderY = 0f;

    // BUILDING & FLOOR MANAGEMENT
    String insideBuilding = null;
    int currentFloor = 1;

    BufferedImage mapBgImage;
    BufferedImage interiorBgImage;       // ground floor: has the exit door
    BufferedImage interiorUpperBgImage;  // floors 2 and 3: same ward without the exit
    BufferedImage overseerSheet;
    // Overseer animation frames (64x64 each): side view faces right, left is mirrored at load time
    static final int OVERSEER_FRAME_SIZE = 64;
    static final long OVERSEER_FRAME_NANOS = 130_000_000L;
    static final long OVERSEER_WALK_HOLD_NANOS = 180_000_000L;
    static final int FACE_DOWN = 0, FACE_UP = 1, FACE_LEFT = 2, FACE_RIGHT = 3;
    BufferedImage[] overseerWalkDown, overseerWalkUp, overseerWalkLeft, overseerWalkRight, overseerIdleDown;
    int overseerFacing = FACE_DOWN;
    long overseerLastMoveNanos = 0L;
    long overseerWalkStartNanos = 0L;
    BufferedImage doctorSheet;
    // Doctor animation frames (64x64 each): side view faces right, left is mirrored at load time
    static final long DOCTOR_FRAME_NANOS = 150_000_000L;
    static final long DOCTOR_WALK_HOLD_NANOS = 120_000_000L;
    BufferedImage[] doctorWalkDown, doctorWalkUp, doctorWalkLeft, doctorWalkRight, doctorIdleDown;
    BufferedImage guardianSheet;
    // Guard animation frames (64x64 each): side view faces right, left is mirrored at load time
    static final long GUARD_FRAME_NANOS = 150_000_000L;
    static final long GUARD_WALK_HOLD_NANOS = 120_000_000L;
    BufferedImage[] guardWalkDown, guardWalkUp, guardWalkLeft, guardWalkRight, guardIdleDown;
    // night version: the guard holds a flashlight (guard_flash_*.png); the day version has none
    BufferedImage[] guardFlashDown, guardFlashUp, guardFlashLeft, guardFlashRight, guardFlashIdleDown;
    BufferedImage femalePatientSheet;
    BufferedImage[] femalePatientWalkDown, femalePatientWalkUp, femalePatientWalkLeft, femalePatientWalkRight, femalePatientIdleDown;
    BufferedImage malePatientSheet;
    // Male patient animation frames (64x64 each): side view faces right, left is mirrored at load time
    static final long PATIENT_FRAME_NANOS = 170_000_000L;
    static final long PATIENT_WALK_HOLD_NANOS = 120_000_000L;
    BufferedImage[] malePatientWalkDown, malePatientWalkUp, malePatientWalkLeft, malePatientWalkRight, malePatientIdleDown;
    BufferedImage supplyTruckSprite;
    BufferedImage garbageTruckSprite;
    BufferedImage trashSprite;

    float supplyTruckPosX = -150;
    boolean supplyTruckActive = false;
    float garbageTruckPosX = -150;
    boolean garbageTruckActive = false;

    boolean hireVehicleActive = false;   // an order is pending or the van is still on the road
    boolean hirePendingSpawn = false;    // van is waiting for a gap in the traffic to join the road
    RoadTrafficCar hireCar = null;
    String hiredRoleName = "";
    boolean hireDelivered = false; // the new hire spawns exactly once per vehicle
    boolean interactionKeyDown;
    boolean displayModeKeyDown;

    // ---------- QUARANTINE: arrivals and discharge ----------
    static final int START_PATIENTS = 3;        // patients on day 1
    // difficulty: HP lost per tick while a need is unmet (a patient lasts a couple of minutes), supplies used per treatment,
    // and what the supply truck drops off in the storage room every dawn
    // The game starts gentle and ramps up over DIFFICULTY_DAYS days: people fall ill more often, lose HP faster while
    // unattended, treatments cost more, and the truck's surplus shrinks - while more patients arrive each week.
    static final int DIFFICULTY_DAYS = 20;
    static final float NEED_DECAY_EASY = 0.0065f, NEED_DECAY_HARD = 0.011f;   // HP lost per tick while a need is unmet
    static final float LYING_DECAY_FACTOR = 0.6f;
    static final int[] BUY_PRICE = {5, 5, 9, 7};      // supply points per unit when ordering at the terminal (B)
    static final int BUY_AMOUNT = 20;

    static float lerpF(float a, float b, float t) { return a + (b - a) * t; }
    static final int[] LOW_SUPPLY_LEVEL = {30, 30, 20, 10};
    final boolean[] lowSupplyWarned = new boolean[4];
    static final int QUARANTINE_DAYS = 5;       // days a patient stays before going home
    static final float GATE_MOUTH_X = 710f;     // where patients line up with the gate (top-left of 26px box)
    static final float GATE_MOUTH_Y = 440f;     // just inside the grounds
    static final float GATE_OUTSIDE_Y = 590f;   // on the pavement outside the wall
    static final float GATE_WALK_SPEED = 1.1f;
    int nextPatientId = 1;
    int dischargedCount = 0;
    final List<PatientData> departedPatients = new ArrayList<>();
    final List<Notice> notices = new CopyOnWriteArrayList<>();

    // ---------- TUTORIAL (first day) ----------
    static final String[] TUTORIAL_TITLES = {
            "MOVE AROUND", "MINIMAP", "ENTER A WARD", "LEAVE THE WARD", "SICK PATIENT",
            "CALL A GUARD", "SUPPLIES", "CLEAN UP", "RECALL PATIENTS", "HIRING STAFF",
            "STORAGE ROOM", "MEET JENNY", "MASKS & ISOLATION", "DAILY GOALS", "DAWN DECISIONS",
            "THE GATE", "RESIDENTS & GAMES", "NIGHT & BLACKOUTS", "YOU'RE READY"};
    static final String[] TUTORIAL_TEXT = {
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
    boolean tutorialActive = true;
    int tutorialStep = 0;
    long tutorialStepStartMillis = System.currentTimeMillis();
    float tutMoveDist = 0f;
    boolean tutEnteredWard = false, tutEnteredStorage = false, tutHireSeen = false;
    boolean tutDoctorPressed = false, tutRecallPressed = false;
    boolean tutZoomPressed = false, tutGuardCalled = false, tutMetJenny = false, tutMasksPressed = false;
    final boolean[] tutTaskPressed = new boolean[6];
    PatientData tutPatient = null;

    // ---------- NAMES, PERSONALITIES AND CONVERSATIONS ----------
    static final String[] NPC_NAMES = {
            "Aiko", "Ben", "Carla", "Dmitri", "Elena", "Farid", "Grace", "Hugo", "Ines", "Jamal",
            "Kira", "Liam", "Maya", "Nico", "Olga", "Pedro", "Quinn", "Rosa", "Sam", "Tara",
            "Umar", "Vera", "Wes", "Ximena", "Yusuf", "Zoe", "Andre", "Bianca", "Callum", "Dalia",
            "Emil", "Fiona", "Gideon", "Hana", "Ivan", "Jade", "Kofi", "Lena", "Marco", "Nadia",
            "Oscar", "Priya", "Rafael", "Sofia", "Theo", "Uma", "Victor", "Wren", "Yara", "Zane"};
    static final String[] NPC_LIKES = {
            "music", "reading old novels", "gardening", "board games", "fresh bread", "football", "drawing",
            "cooking shows", "stargazing", "cats", "puzzles", "knitting", "old movies", "fishing", "jazz",
            "hot tea", "chess", "dancing", "photography", "baking"};
    final Random npcRandom = new Random();
    NavActor talkTarget = null;
    int talkRow = 0;
    String talkReply = "";
    long talkLastKeyMillis = 0L;
    final java.util.Set<Integer> talkKeysDown = new java.util.HashSet<>();

    // ======================= PERSONALITY, CONTAGION, MASKS, ISOLATION =======================
    static final int TRAIT_ANXIOUS = 0, TRAIT_STUBBORN = 1, TRAIT_KIND = 2, TRAIT_TROUBLE = 3;
    static final String[] TRAIT_NAMES = {"anxious", "stubborn", "kind", "troublemaker"};
    static final String[] JOBS = {"a bus driver", "a schoolteacher", "a night-shift cook", "a university student",
            "a delivery rider", "a seamstress", "a barber", "a fisherman", "a nurse's aide", "a street musician",
            "a shop clerk", "a carpenter"};
    static final int MASK_CAP = 30;
    static final float ISO_DOOR_X = 335f, ISO_DOOR_Y = 430f;
    int masks = 4;
    final List<PatientData> isolationWard = new CopyOnWriteArrayList<>();   // sick residents kept apart (not in `patients`)
    long nextContagionMillis = 0L, lastInfectNoticeMillis = 0L;
    int infectionsToday = 0, infectionsTotal = 0;
    int peakSick = 0, peakSickDay = 0;      // most residents sick at the same time, and the day it happened
    final List<int[]> history = new ArrayList<>();   // per finished day: day, saved, lost, infections, score, food, water, medicine, masks
    final List<int[]> samples = new ArrayList<>();   // every 10 s: elapsed seconds, food, water, medicine, score, masks
    int historyLastDay = 0;
    boolean endReportOpen = false;

    // Head portrait for the dialogue box: the top of the character's idle sprite, cropped once and cached
    final java.util.Map<BufferedImage, BufferedImage> portraitCache = new java.util.IdentityHashMap<>();

    // ---------- TWO SEPARATE WARDS ----------
    BufferedImage interiorBg2Image, interiorUpperBg2Image;

    // ---------- CANTEEN (on every floor of both wards) ----------
    static final Rectangle CANTEEN_COUNTER = new Rectangle(800, 576, 200, 30);
    static final Rectangle CANTEEN_SOLID = new Rectangle(798, 512, 204, 94);    // sign + kitchen unit + counter: nobody walks onto it
    static final float[][] CANTEEN_SPOTS = {{774f, 636f}, {800f, 636f}, {844f, 636f}, {870f, 636f},
            {914f, 636f}, {940f, 636f}, {984f, 636f}, {1010f, 636f}};   // two seats per table
    static final int[] CANTEEN_TABLE_X = {772, 842, 912, 982};
    static final int CANTEEN_TABLE_Y = 666;
    static final int MEAL_FOOD = 3, MEAL_WATER = 2;        // what a meal at the canteen uses up
    static final long CANTEEN_EAT_MILLIS = 5500L;
    final List<FloatText> floatTexts = new CopyOnWriteArrayList<>();

    static final Color PX_OUTLINE = new Color(9, 14, 20);

    // ---------- RUN GOAL, MEMORIAL + END SCREEN ----------
    static final int WIN_DAYS = 20;          // goal 1: keep the shelter running this many days...
    static final int WIN_DISCHARGED = 30;    // goal 2: ...or send this many residents home healthy
    static final int LOSE_DEATHS = 5;        // lose this many residents and the shelter is closed down
    static final int LOSE_SCORE = 0;         // ...or let the score fall below this
    static final String[] WAITING_FOR = {"daughter", "little brother", "dog", "grandmother", "partner",
            "best friend", "parents", "cat", "twin sister", "neighbours"};
    final List<Memorial> memorial = new ArrayList<>();
    int lostCount = 0;
    boolean endlessMode = false;      // chosen after a win: the run goes on with no goal, only the lose conditions
    int lostBaseline = 0;             // residents lost before going endless (a fresh set of lives)
    String wonGrade = "";
    boolean endScreenOpen = false, runWon = false, endNewBest = false;
    String endReason = "", endGrade = "";
    int endRow = 0, endDays = 0, endSaved = 0, endLost = 0, endScore = 0, bestScore = 0;
    long endShownMillis = 0L, endLastKeyMillis = 0L;

    static Path bestPath() {
        return Paths.get(System.getProperty("user.home"), ".quarantine_haven", "best.properties");
    }
    static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    // ---------- PAUSE MENU (press BACKSPACE) ----------
    static final String[] PAUSE_ITEMS = {"RESUME", "SAVE GAME", "SETTINGS", "SAVE & MAIN MENU"};
    static final String[] PAUSE_HINTS = {
            "Back to the shelter.", "Write your progress to the save file.",
            "Music and sound volume.", "Save, then go back to the main menu.",
    };
    boolean pauseMenuOpen = false;
    boolean pauseSettingsOpen = false;      // the volume page inside the pause menu
    int pauseSetRow = 0;                    // 0 music, 1 effects, 2 mute, 3 back
    int pauseMenuRow = 0;
    boolean pauseConfirmErase = false;
    long pauseStartMillis = 0L;
    long pauseLastKeyMillis = 0L;
    String pauseMessage = "";
    boolean skipSaveOnExit = false;
    long lastAutosaveMillis = System.currentTimeMillis();

    // ---------- HIRE MENU (press H) ----------
    static final String[] HIRE_ROLES = {"Doctor", "Guard"};
    static final int[] HIRE_COSTS = {150, 100};
    static final String[] HIRE_DESCRIPTIONS = {
            "Treats sick, hungry and thirsty patients in their rooms.",
            "Patrols the grounds and hauls trash away."};
    static final Color[] HIRE_COLORS = {new Color(109, 198, 146), new Color(120, 160, 230)};
    boolean hirePanelOpen = false;
    boolean hKeyHeld = false;
    int hirePanelRow = 0;
    long hirePanelLastKeyMillis = 0L;
    final List<RoadTrafficCar> roadTraffic = new CopyOnWriteArrayList<>();
    final Random roadTrafficRandom = new Random();
    BufferedImage[] roadCarSprites;
    long nextRoadTrafficSpawn;
    long lastRoadTrafficUpdateNanos = System.nanoTime();
    static final Color[][] UMBRELLA_COLORS = {      // canopy, rib/shade
            {new Color(40, 62, 120), new Color(24, 38, 84)}, {new Color(176, 52, 56), new Color(120, 30, 36)},
            {new Color(222, 178, 60), new Color(158, 120, 34)}, {new Color(58, 128, 96), new Color(34, 84, 62)},
            {new Color(70, 74, 86), new Color(40, 42, 52)}, {new Color(150, 90, 170), new Color(98, 56, 118)}};
    final List<Pedestrian> pedestrians = new CopyOnWriteArrayList<>();
    final Random pedestrianRandom = new Random();
    BufferedImage[][] pedestrianFramesRight = new BufferedImage[PEDESTRIAN_VARIANTS][];
    BufferedImage[][] pedestrianFramesLeft = new BufferedImage[PEDESTRIAN_VARIANTS][];
    long nextPedestrianSpawn = System.currentTimeMillis() + 2000L;
    long lastPedestrianUpdateNanos = System.nanoTime();
    List<DoctorData> doctors = new CopyOnWriteArrayList<>();
    List<PatientData> patients = new CopyOnWriteArrayList<>();
    List<GuardData> guards = new CopyOnWriteArrayList<>();
    final List<ReceptionistData> receptionists = new CopyOnWriteArrayList<>();
    List<StaffUnit> staffList = new ArrayList<>();

    final Rectangle[] buildingWalls = {
            new Rectangle(122, 42, 174, 238), new Rectangle(122, 280, 62, 22), new Rectangle(234, 280, 62, 22),
            new Rectangle(322, 42, 177, 238), new Rectangle(322, 280, 64, 22), new Rectangle(435, 280, 64, 22),
            new Rectangle(522, 42, 177, 238), new Rectangle(522, 280, 64, 22), new Rectangle(637, 280, 62, 22)
    };
    final Rectangle[] buildingEntrances = {
            new Rectangle(181, 265, 54, 103),
            new Rectangle(383, 265, 52, 103),
            new Rectangle(584, 265, 53, 103)
    };
    static final String STORAGE_ROOM_NAME = "STORAGE ROOM";
    final String[] buildingNames = {"PATIENT WARD 1", "PATIENT WARD 2", STORAGE_ROOM_NAME}; // 3rd building = storage room
    // the small building at the lower left is solid all the way across (art spans x 137-288, y 380-462)
    final Rectangle[] lowerBuildingWalls = {
            new Rectangle(134, 380, 154, 84)
    };
    final Rectangle bottomWallLeft = new Rectangle(74, 470, 486, 100);
    final Rectangle bottomWallRight = new Rectangle(886, 470, 234, 100);
    // The gate sits in the gap between the two wall pieces: it is solid, nobody walks through or onto it
    final Rectangle gateWall = new Rectangle(560, 470, 326, 100);
    final Rectangle leftWall = new Rectangle(74, 42, 48, 428);
    final Rectangle rightFence = new Rectangle(1086, 42, 66, 428);
    // things standing in the yard next to the basketball court (map_bg2.png): two benches and two bushes
    static final int WY_X = 940, WY_W = 106;       // waste yard: left edge and width (world px)
    final Rectangle[] yardProps = {
            new Rectangle(922, 242, 52, 20), new Rectangle(986, 242, 52, 20),
            new Rectangle(886, 238, 36, 30), new Rectangle(1038, 238, 36, 30),
            // the waste yard (bottom right): brick walls solid over their whole drawn footprint; the gap is on the west side (y 406-446)
            new Rectangle(WY_X, 376, WY_W, 26), new Rectangle(WY_X + WY_W - 8, 376, 8, 100),
            new Rectangle(WY_X, 376, 8, 30), new Rectangle(WY_X, 446, 8, 30), new Rectangle(WY_X, 462, WY_W, 14)
    };
    // ---------- WARD INTERIOR (interior_map.png) ----------
    // The art has 7 small ward rooms down each side wall (each with a doorway on its inner edge), a 6-room medical
    // block in the middle, an UP staircase on the left and a DOWN staircase on the right. Rooms repeat every 101px.
    static final int WARD_BAND_TOP = 8;
    static final int WARD_BAND_PERIOD = 101;
    static final int WARD_DOOR_START = 54;   // doorway = band top + 54 ... + 84 (30px tall)
    static final int WARD_DOOR_END = 84;
    // room numbers: 0-6 left wall, 7-13 right wall, 14-16 centre block (west column), 17-19 centre block (east column).
    // Bed order: the top row (0, 7, 14, 17) sits behind the HUD panel, so those rooms are used last.
    static final int[] WARD_ROOM_ORDER = {1, 8, 2, 9, 3, 10, 4, 11, 5, 12, 6, 13, 15, 18, 16, 19, 0, 7, 14, 17};
    final Rectangle[] indoorSolids = buildIndoorSolids(true);          // ground floor (with exit console)
    final Rectangle[] indoorSolidsUpper = buildIndoorSolids(false);    // floors 2-3 (no exit)
    final Rectangle indoorStairsUp = new Rectangle(225, 112, 150, 44);
    final Rectangle indoorStairsDown = new Rectangle(820, 112, 155, 44);
    final Rectangle indoorExit = new Rectangle(550, 654, 100, 56);

    // ---------- RECEPTIONISTS (one at the front desk on every floor) ----------
    static final float RECEPTION_X = 587f, RECEPTION_Y = 346f;   // stands in the gap of the medical desk
    final Rectangle receptionZone = new Rectangle(520, 330, 162, 92);
    BufferedImage[] receptionistFrames;
    BufferedImage[] jennyFrames;

    // ---------- JENNY: the receptionist of the storage room ----------
    static final Rectangle JENNY_DESK = new Rectangle(925, 176, 140, 30);
    static final int JENNY_BACK_Y = 152;

    BufferedImage[] serverFramesA, serverFramesB;   // canteen servers (the nurse sprite in amber / teal)

    static int wardBandTop(int band) {
        return WARD_BAND_TOP + WARD_BAND_PERIOD * band;
    }

    static Rectangle[] buildIndoorSolids(boolean withExitConsole) {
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
    static float[] roomDoctorSpot(int room) {
        float[] spot = roomStandSpot(room);
        if (room < 7) return new float[]{spot[0] - 28f, spot[1]};
        if (room < 14) return new float[]{spot[0] + 28f, spot[1]};
        if (room < 17) return new float[]{spot[0] + 30f, spot[1]};
        return new float[]{spot[0] - 30f, spot[1]};
    }

    /** Where a patient stands inside a ward room (top-left of the 26x26 actor box), clear of the bed and the doorway. */
    static float[] roomStandSpot(int room) {
        if (room < 7) return new float[]{60f, wardBandTop(room) + 52f};
        if (room < 14) return new float[]{WORLD_WIDTH - 60f - 26f, wardBandTop(room - 7) + 52f};
        if (room < 17) return new float[]{515f, wardBandTop(room - 14) + 52f};
        return new float[]{655f, wardBandTop(room - 17) + 52f};
    }
    final float door1X = 194;
    final float door1Y = 315;
    final float door2X = 394;
    final float door2Y = 315;

    // ---------- STORAGE ROOM (3rd building) ----------
    // Rectangles below are in the ORIGINAL 1411x736 artwork's pixel coordinates; storageRect() maps them onto the
    // 1200x720 world (the art is scaled to full width and sits below a 94px strip that the HUD covers).
    static final double STORAGE_IMG_SCALE = 1200.0 / 1411.0;
    static final int STORAGE_IMG_TOP = 94;
    static final int STORAGE_CAPACITY = 500;                 // max stored per item
    static final String[] STORAGE_ITEM_NAMES = {"FOOD", "WATER", "MEDICINE", "MATERIALS"};
    static final String[] STORAGE_BAY_CODES = {"E01", "E18", "E15", "E16"}; // labels printed on the racks
    static final Color[] STORAGE_ITEM_COLORS = {
            new Color(109, 198, 146), new Color(105, 186, 225), new Color(226, 138, 128), new Color(215, 184, 126)};
    BufferedImage storageBgImage;

    // Wall + gate cut-out (transparent PNG, 1346x265) drawn OVER the characters so nobody walks on top of it.
    // It is scaled to the 1200px world width and placed so the wall lines up with the map's bottom wall.
    // If it looks shifted up/down on your map, change WALL_OVERLAY_Y.
    static final int WALL_OVERLAY_Y = 364;
    BufferedImage wallOverlayImage;
    final int[] storedStock = {200, 200, 100, 60};                    // what is in the storage room
    final boolean[] autoRestock = new boolean[4];            // issue stock to the supply line automatically
    final int[] restockBelow = {120, 120, 60, 40};           // ...whenever on-hand falls below this
    boolean storagePanelOpen = false;
    boolean storagePanelManage = false;                      // true = inventory terminal, false = rack
    int[] storagePanelItems = {0, 1, 2, 3};
    int storagePanelRow = 0;
    long storagePanelLastKeyMillis = 0L;
    String storageLastAction = "";

    final Rectangle[] storageSolids = {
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
    final Rectangle[] storageRackZones = {storageRect(578, 332, 130, 70), storageRect(783, 332, 130, 70)};
    final int[] storageRackCenterX = {(int) Math.round(643 * STORAGE_IMG_SCALE), (int) Math.round(846 * STORAGE_IMG_SCALE)};
    final Rectangle storageTerminalZone = storageRect(850, 610, 125, 50);
    final Rectangle storageExitZone = storageRect(700, 650, 95, 90);
    final int storageSpawnX = (int) Math.round(745 * STORAGE_IMG_SCALE) - PLAYER_WIDTH / 2;
    final int storageSpawnY = STORAGE_IMG_TOP + (int) Math.round(635 * STORAGE_IMG_SCALE) - PLAYER_HEIGHT;

    // ---------- WEATHER, PUDDLES, FALLING LEAVES + CLEANING TOOLS ----------
    static final int WEATHER_CLEAR = 0, WEATHER_RAIN = 1;
    static final int TOOL_NONE = 0, TOOL_MOP = 1, TOOL_BROOM = 2;
    static final String[] TOOL_NAMES = {"", "MOP", "BROOM"};
    static final int MAX_PUDDLES = 10, MAX_LEAF_PILES = 12, MAX_FALLING_LEAVES = 14;
    static final float TOOL_REACH = 62f;
    static final long TOOL_COOLDOWN_MILLIS = 380L;
    static final long PUDDLE_DRY_MILLIS = 150_000L;
    // tool stands out in the yard, right next to the waste yard / trash place (feet position): walk up and press E to pick the tool up / put it back
    static final float[][] TOOL_STANDS = {{894f, 458f}, {924f, 458f}};
    static final int RAIN_DROPS = 150;
    static final Color[] LEAF_COLORS = {new Color(214, 120, 40), new Color(190, 60, 40),
            new Color(222, 176, 52), new Color(150, 98, 46), new Color(120, 150, 52)};
    final List<Puddle> puddles = new CopyOnWriteArrayList<>();
    final List<FallingLeaf> fallingLeaves = new CopyOnWriteArrayList<>();
    final List<LeafPile> leafPiles = new CopyOnWriteArrayList<>();
    final Random weatherRandom = new Random();
    int weather = WEATHER_CLEAR;
    float rainIntensity = 0f;
    long nextWeatherChangeMillis = System.currentTimeMillis() + 75_000L;
    long rainEndedMillis = 0L;
    long nextPuddleMillis = 0L;
    long nextLeafMillis = System.currentTimeMillis() + 4000L;
    long lastWeatherUpdateNanos = System.nanoTime();
    boolean rainHintShown = false, leafHintShown = false;
    int overseerTool = TOOL_NONE;
    long toolSwingStartMillis = 0L, lastToolUseMillis = 0L;
    final float[] rainX = new float[RAIN_DROPS], rainY = new float[RAIN_DROPS], rainSpeed = new float[RAIN_DROPS];
    boolean rainSeeded = false;

    final java.util.Map<BufferedImage, BufferedImage> upperHalfCache = new java.util.IdentityHashMap<>();

    static final Rectangle RECEPTION_DESK = new Rectangle(530, 352, 140, 30);   // counter in front of the receptionist
    static final int RECEPTION_BACK_Y = 328;

    // ---------- LOADING / TRANSITION SCREEN (falling viruses, like the main menu) ----------
    static final long TRANSITION_FADE_NANOS = 380_000_000L;
    static final long TRANSITION_HOLD_NANOS = 950_000_000L;
    static final String[] LOADING_TIPS = {
            "Critical patients rest in bed - press 4 then 1 to bring a doctor to you.",
            "Rain makes puddles: mop them before somebody slips.",
            "Leaves pile up in the yard - sweep them with the broom.",
            "Check your stock in the storage room (3rd building).",
            "Guards stop runaways and escort them back to their ward.",
            "Patients who play games together recover a little health.",
            "Press Backspace to pause and save your progress."};
    long transitionStartNanos = 0L;
    boolean transitionActionDone = false;
    Runnable transitionAction = null;
    String transitionTitle = "", transitionSubtitle = "", transitionTip = "";
    BufferedImage virusLoadingTile;
    boolean virusLoadingTileTried = false;

    // ---------- GATE (slides open for people going in or out) ----------
    float gateOpen = 0f;                 // 0 = shut, 1 = fully open
    long lastGateNanos = System.nanoTime();
    static final int GATE_LEAF_FROM = 588, GATE_LEAF_TO = 868, GATE_SLIDE = 132;
    BufferedImage gateLeafLeft, gateLeafRight;

    DoctorData hireDoc;
    GuardData hireGuard;

    // ---------- NPC PATHFINDING (grid A*, shared by guards, doctors and patients) ----------
    static final int NAV_CELL = 8;
    static final float NAV_REPLAN_DISTANCE = 16f;
    static final long NAV_RETRY_NANOS = 500_000_000L;
    static final int PORTAL_NONE = 0, PORTAL_DOOR_IN = 1, PORTAL_STAIRS_UP = 2, PORTAL_EXIT = 3, PORTAL_STAIRS_DOWN = 4;
    // spots just below each staircase (top-left of the actor box) that fall inside the stairs' interaction zone
    static final float STAIRS_UP_GOAL_X = 272f, STAIRS_DOWN_GOAL_X = 884f, STAIRS_GOAL_Y = 114f;
    static final float EXIT_GOAL_X = 584f, EXIT_GOAL_Y = 655f;
    final Random navRandom = new Random();
    static final long TREAT_MILLIS = 2000L;   // how long a doctor tends a patient before they are cured
    static final int INDOOR_ROAM_X = 170, INDOOR_ROAM_W = 860, INDOOR_ROAM_Y = 330, INDOOR_ROAM_H = 300; // open lobby
    NavGrid outdoorNav, indoorNav;

    // ---------- GUARDS ----------
    // Trash run: walk to the door of building 3, go in and bag the trash, carry it out to the pile
    static final float TRASH_DOOR_X = 598f, TRASH_DOOR_Y = 348f;
    static final float TRASH_PILE_X = 964f, TRASH_PILE_Y = 428f;   // inside the walled waste yard at the bottom right
    static final long STORAGE_COLLECT_MILLIS = 4500L;
    static final long DOOR_ANIM_MILLIS = 1500L;
    static final Rectangle STORAGE_DOOR = new Rectangle(599, 266, 25, 26);

    // ---------- ward doors: everyone who walks into / out of building 1 or 2 now uses the door visibly ----------
    static final long WARD_DOOR_MILLIS = 1200L;
    static final Rectangle[] WARD_DOORS = {new Rectangle(195, 266, 25, 26), new Rectangle(396, 266, 25, 26), STORAGE_DOOR};
    final List<DoorEvent> doorEvents = new CopyOnWriteArrayList<>();

    // ---------- a guard's trash run INSIDE the storage room: walks in from the exit door, bags the trash, walks back out ----------
    List<float[]> storageRoute = null;       // waypoints from the exit door to the bagging spot
    float[] storageRouteCum = null;
    float storageRouteLen = 0f, storageBagX = 520f, storageBagY = 468f;
    static final float STORAGE_GUARD_SPEED = 95f;

    // ---------- calling a guard / the key-4 choice ----------
    boolean callMenuOpen = false;
    long callMenuSince = 0L;

    // ---------- CRITICAL CONDITION, BED REST + SOCIAL ACTIVITIES ----------
    static final float CRITICAL_HP = 30f;          // sick AND this weak = needs intensive care
    static final float REST_HP_LOW = 40f;          // this weak: go to your own bed and lie down
    static final float REST_HP_DONE = 75f;         // ...until you're back up to this
    static final float REST_HEAL_PER_TICK = 0.025f;
    static final String[] GAME_NAMES = {"Chess", "Cards", "Ball toss", "Chat", "Basketball"};
    static final String[][] GAME_LINES = {
            {"Your move.", "Hmm... let me think.", "Check!", "Careful with that knight.", "Is that a trap?", "Checkmate in three...", "You always open like that."},
            {"Read 'em and weep!", "Go fish?", "I fold.", "Deal again.", "Full house!", "Are you bluffing?", "Last card, last chance."},
            {"Nice catch!", "Over here!", "Whoa, too high!", "Again!", "Bounce it!", "Butterfingers!", "Catch!"},
            {"Did you hear that?", "I miss home too.", "Tell me more.", "Ha, really?", "Remember the market?", "What's the first thing you'll eat?", "Rain again..."},
            {"Pass it here!", "Nice shot!", "Defence!", "Too easy!", "Game point!", "Splash!", "Rebound!", "Ankle-breaker!"}};
    // the basketball court painted on map_bg2.png (world pixels): hoops at x 750 and x 1030, centre line at y 152
    static final float COURT_HOOP_LEFT_X = 752f, COURT_HOOP_RIGHT_X = 1030f, COURT_HOOP_Y = 152f;

    /** Centre of a bed in world pixels (measured from the ward artwork, which is 1024x534 stretched onto the 1200x720 world). */
    static float[] bedCenter(int room) {
        double sx = WORLD_WIDTH / 1024.0, sy = WORLD_HEIGHT / 534.0;
        int band;
        double ix;
        if (room < 7) { band = room; ix = 74; }
        else if (room < 14) { band = room - 7; ix = 950.5; }
        else if (room < 17) { band = room - 14; ix = 486; }
        else { band = room - 17; ix = 582; }
        return new float[]{(float) (ix * sx), (float) ((21.6 + 76.2 * band) * sy)};
    }

    // ---------- DOCTORS ----------
    // ---------- CALLING A DOCTOR + INTENSIVE CARE ----------
    static final long INTENSIVE_TREAT_MILLIS = 6500L;   // critical patients need a lot of attention
    static final long CALL_HOLD_MILLIS = 120_000L;

    long nextEmergencyMillis = 0L, lastEmergencyNoticeMillis = 0L;
    final List<DailyGoal> dailyGoals = new ArrayList<>();
    int dayTreated, daySwept, dayMopped, dayChats, daySupplies;
    int dayStartScore = 300, dayStartLost = 0, dayStartDischarged = 0;
    final Random eventRandom = new Random();

    // the summary card shown at every dawn
    boolean summaryOpen = false;
    long cardStartMillis = 0L;
    int summaryDay, sumTreated, sumLost, sumDischarged, sumSupplies, sumScore;
    final List<String> summaryLines = new ArrayList<>();
    EventCard decisionCard = null;
    EventCard pendingCard = null;          // shown right after the dawn summary is closed
    int decisionRow = 0;
    int lastEventType = -1;

    // lasting effects of the choices
    int priorityWard = -1;                 // outbreak: doctors look after this ward first until the next dawn (-1 = no focus)
    boolean lateTruckPending = false;      // the delayed supply truck is still on its way
    boolean blackoutTonight = false;       // storm: no generator, tonight is pitch black
    boolean stormDay = false;
    long runawayAtSeconds = -1;

    // ---------- PIXELATED FLASHLIGHT BEAMS ----------
    static final int BEAM_PX = 3;                 // one "pixel" of light in world px (2 = finer, 4 = chunkier)
    static final double BEAM_RANGE = 150.0;       // same as isOverseerInGuardLight()
    static final int[][] BAYER4 = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};
    static final int[] BEAM_ALPHA = {0, 30, 56, 84, 116};

    // ---------- SOUND (generated in code - no audio files needed; press M to mute) ----------
    boolean soundOn = !Settings.muted, soundBroken = false;
    static final float SFX_RATE = 22050f;
    final java.util.Map<String, javax.sound.sampled.Clip> sfxClips = new java.util.HashMap<>();
    javax.sound.sampled.Clip rainClip, cricketClip;
    long lastStepSoundMillis = 0L;
    final List<PopText> popTexts = new CopyOnWriteArrayList<>();
    long shakeUntilNanos = 0L;

    // --- screen flash (a red vignette when someone dies, a warm one when someone goes home, a white shutter flash for photos)
    Color flashColor = Color.WHITE;
    long flashStartNanos = 0L, flashDurNanos = 1L;
    boolean flashFull = false;
    final List<Dust> dust = new CopyOnWriteArrayList<>();
    long lastDustMillis = 0L;

    // --- the overseer walks up the steps and through the door (wards and the storage room), like the guards do
    long overseerDoorUntil = 0L;
    String overseerEnterName = null;
    int exitAnimDoor = -1;

    // --- the DAY title card at the start of every day
    boolean dayCardPending = false;
    long dayCardStartNanos = 0L;
    int dayCardDay = 0;
    static final long DAY_CARD_NANOS = 2_800_000_000L;

    // --- photo mode: P hides the HUD, C saves a PNG of the view to ~/.quarantine_haven/photos
    boolean photoMode = false;
    boolean photoSnapRequested = false;
    String photoMsg = "";
    long photoMsgUntil = 0L;

    // ---------- DEMO MODE: a scripted showcase for presentations (own entry in the main menu, never touches the real save) ----------
    boolean demoMode = false;
    int demoScene = -1;
    long demoElapsedMillis = 0L, demoLastMillis = 0L;
    static final long DEMO_SCENE_MILLIS = 40_000L;
    static final String[] DEMO_TITLES = {"THE GROUNDS", "A RESIDENT FALLS SICK", "OUTBREAK", "A RUNAWAY", "TRASH RUN",
            "NIGHT & BLACKOUT", "A HARD CHOICE", "THE RUN REPORT"};
    static final String[] DEMO_HINTS = {
            "Zoomed camera, minimap, lamps, pedestrians. Walk around with W A S D.",
            "Doctors respond by themselves - or press 4 then 1 to call one to you. Walk into a ward to see the door.",
            "Sickness spreads. Masks help, and I moves a sick resident to the isolation ward.",
            "A guard chases the runaway and escorts them back - even into the ward. Press 4 then 2 to call a guard yourself.",
            "Watch the guard take the trash through the storage room door. Visit Jenny at the storage desk!",
            "A storm knocks the power out: only the guards' flashlights light the grounds.",
            "Dawn decisions always cost something. Pick with W / S then E.",
            "Press E on RUN REPORT to see graphs of the whole run."};

    // ---------- MINIMAP (N toggles): where everyone is, since the camera only shows part of the grounds ----------
    boolean minimapOn = true;

    // ---------- FOLLOW CAMERA (zoomed in, outside and inside) ----------
    static final double ZOOM_MIN = 1.0, ZOOM_MAX = 3.0, ZOOM_STEP = 0.2;     // 1.0 = whole map on screen
    static double zoomTarget = 1.8;                // where the player set the zoom (mouse wheel, Z / X)
    static double zoomShown = 1.8;                 // what is on screen right now; glides toward zoomTarget
    long zoomLastNanos = 0L;
    double camX = 0, camY = 0;
    long camLastNanos = 0L;
    String camKey = "";

    // ---------- run report ----------
    /** A round top value that divides evenly into the chart's four grid steps. */
    static int niceMax(int v) {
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
    boolean gateArtFailed = false;
    static final int GATE_DRAW_HEIGHT = 130;                                         // drawn height (art is 196 tall): lower = smaller gate
    static final int GATE_DRAW_Y = GateArt.Y + GateArt.HEIGHT - GATE_DRAW_HEIGHT;     // keeps the bottom on the wall base

    final java.util.Map<BufferedImage, double[]> torchTipCache = new java.util.IdentityHashMap<>();

    // ---------- street lamps, lit windows, door lights ----------
    static final int[][] LAMPS = {          // base x, base y (world pixels)
            {309, 338}, {509, 338}, {716, 236}, {1066, 330}, {312, 428},
            {100, 598}, {225, 598}, {1010, 598}, {1160, 598}};
    static final int[] WIN_COLS_X = {158, 208, 258, 358, 408, 458, 560, 610, 660};
    static final int[] WIN_ROWS_Y = {108, 153, 197, 237};
    static final int[] SMALL_WIN_X = {165, 210, 255};
    static final int[] DOOR_X = {208, 408, 610, 210};
    static final int[] DOOR_Y = {268, 268, 268, 455};

    // ---------- SAVE / LOAD ----------
    static Path savePath() {
        return Paths.get(System.getProperty("user.home"), ".quarantine_haven", "savegame.properties");
    }

    static void put(Properties pr, String key, Object value) {
        pr.setProperty(key, String.valueOf(value));
    }

    static int getI(Properties pr, String key, int def) {
        try { return Integer.parseInt(pr.getProperty(key, String.valueOf(def)).trim()); } catch (Exception e) { return def; }
    }

    static float getF(Properties pr, String key, float def) {
        try { return Float.parseFloat(pr.getProperty(key, String.valueOf(def)).trim()); } catch (Exception e) { return def; }
    }

    static boolean getB(Properties pr, String key, boolean def) {
        String v = pr.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract Rectangle storageRect(int x, int y, int w, int h);
    abstract boolean isOverseerInGuardLight();
}
