package com.example.game;

import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import de.gurkenlabs.litiengine.input.Input;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** The finished game screen: constructor, the update loop and the main render. */
public class ShelterScreen extends ShelterShowcase {

    /** Pause on / off (Backspace or Delete, or a click on the pause hint). */
    void togglePauseFromInput() {
        if (Game.screens().current() != this) return;
        if (endScreenOpen || cardOpen()) return;
        if (pauseMenuOpen) closePauseMenu();
        else openPauseMenu();
    }

    /** Backspace / Delete, each acting once per physical press. Shared by the engine's handler and the raw keyboard watcher. */
    private final java.util.function.Consumer<KeyEvent> backspacePress = oncePerPress(KeyEvent.VK_BACK_SPACE, e -> togglePauseFromInput());
    private final java.util.function.Consumer<KeyEvent> deletePress = oncePerPress(KeyEvent.VK_DELETE, e -> togglePauseFromInput());

    public ShelterScreen() {
        super();
        installKeyTracker();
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
        // hover descriptions for the HUD icons: just remember where the mouse is
        Input.mouse().onMoved(e -> HudTips.mouseMoved(e.getX(), e.getY()));
        Input.mouse().onDragged(e -> HudTips.mouseMoved(e.getX(), e.getY()));
        for (int k : new int[]{KeyEvent.VK_E, KeyEvent.VK_ENTER, KeyEvent.VK_W, KeyEvent.VK_S, KeyEvent.VK_UP, KeyEvent.VK_DOWN}) {
            Input.keyboard().onKeyReleased(k, e -> talkKeysDown.remove(k));
        }
        // Q = leave the conversation
        Input.keyboard().onKeyPressed(KeyEvent.VK_Q, e -> {
            if (!pauseMenuOpen && talkTarget != null) closeTalk();
        });
        bindKey(KeyEvent.VK_ENTER, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_ENTER); });
        // BACKSPACE (or DELETE) = pause menu (resume / save / log out). Also watched on the raw keyboard in case the engine misses it.
        Input.keyboard().onKeyPressed(KeyEvent.VK_BACK_SPACE, e -> backspacePress.accept(e));
        Input.keyboard().onKeyPressed(KeyEvent.VK_DELETE, e -> deletePress.accept(e));
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(ev -> {
            if (ev.getID() == KeyEvent.KEY_PRESSED) {
                if (ev.getKeyCode() == KeyEvent.VK_BACK_SPACE) backspacePress.accept(ev);
                else if (ev.getKeyCode() == KeyEvent.VK_DELETE) deletePress.accept(ev);
            }
            return false;
        });
        Input.mouse().onClicked(e -> HudTips.click(e.getX(), e.getY()));
        // ESC = close a panel, otherwise step back out of the building
        onKeyOnce(KeyEvent.VK_M, e -> toggleMute());
        onKeyOnce(KeyEvent.VK_P, e -> togglePhotoMode());
        onKeyOnce(KeyEvent.VK_C, e -> takePhoto());
        onKeyOnce(KeyEvent.VK_SPACE, e -> { if (cardOpen() && !endScreenOpen && !pauseMenuOpen) cardKey(KeyEvent.VK_SPACE); });
        onKeyOnce(KeyEvent.VK_ESCAPE, e -> {
            if (endScreenOpen || cardOpen()) return;
            if (pauseMenuOpen) {
                if (pauseSettingsOpen) pauseSettingsOpen = false;     // ESC steps back out of the volume page first
                else closePauseMenu();
            }
            else if (talkTarget != null) closeTalk();
            else if (hirePanelOpen) hirePanelOpen = false;
            else if (storagePanelOpen) storagePanelOpen = false;
            else if (insideBuilding == null) openPauseMenu();          // nothing to close and not inside: ESC pauses too
            else exitBuilding();
        });
        bindKey(KeyEvent.VK_1, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_1); else assignTaskToNearestStaff(1); });
        bindKey(KeyEvent.VK_2, e -> { if (hirePanelOpen) hirePanelKey(KeyEvent.VK_2); else assignTaskToNearestStaff(2); });
        bindKey(KeyEvent.VK_3, e -> { if (!hirePanelOpen) assignTaskToNearestStaff(3); });
        bindKey(KeyEvent.VK_4, e -> { if (!hirePanelOpen) openCallMenu(); });
        bindKey(KeyEvent.VK_PERIOD, e -> { if (demoMode && !hirePanelOpen && !storagePanelOpen) demoNextScene(); });
        bindKey(KeyEvent.VK_N, e -> { minimapOn = !minimapOn; tutZoomPressed = true; });
        bindKey(KeyEvent.VK_Z, e -> changeZoom(1));       // Z = zoom in, X = zoom out (the mouse wheel does the same)
        bindKey(KeyEvent.VK_X, e -> changeZoom(-1));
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

    void updateGameLoop() {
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

    private boolean wheelHooked = false;
    private volatile long lastRenderNanos = 0L;

    @Override
    public void render(Graphics2D g) {
        super.render(g);
        lastRenderNanos = System.nanoTime();
        if (!wheelHooked && Game.window().getRenderComponent() != null) {
            wheelHooked = true;       // mouse wheel: roll up to zoom in, down to zoom out (not while a menu or card is open, or another screen is showing)
            Game.window().getRenderComponent().addMouseWheelListener(ev -> {
                if (!zoomAllowed() || System.nanoTime() - lastRenderNanos > 300_000_000L) return;
                int notches = ev.getWheelRotation();
                if (notches != 0) changeZoom(notches < 0 ? 1 : -1);
            });
        }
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
    void drawFrameFull(Graphics2D g, int screenWidth, int screenHeight, boolean snapshot) {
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
            HudTips.beginFrame(scale, offsetX, offsetY);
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
                boolean panelCoversHud = cardOpen() || pauseMenuOpen || endScreenOpen || callMenuOpen || talkTarget != null
                        || hirePanelOpen || storagePanelOpen || photoMode || transitionActive();
                if (!panelCoversHud) HudTips.draw(scene, WORLD_WIDTH, WORLD_HEIGHT);   // the hover description, always on top
            }
        } finally {
            scene.dispose();
        }
        if (!snapshot) renderTransition(g, screenWidth, screenHeight);
    }

    void renderFrame(Graphics2D g) {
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
}
