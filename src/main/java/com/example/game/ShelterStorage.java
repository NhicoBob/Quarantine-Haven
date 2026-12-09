package com.example.game;

import de.gurkenlabs.litiengine.Game;
import de.gurkenlabs.litiengine.configuration.DisplayMode;
import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import de.gurkenlabs.litiengine.input.Input;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/** The storage room: racks, inventory terminal, stock logic and drawing. */
abstract class ShelterStorage extends ShelterMovement {

    Rectangle storageRect(int x, int y, int w, int h) {
        return new Rectangle((int) Math.round(x * STORAGE_IMG_SCALE), STORAGE_IMG_TOP + (int) Math.round(y * STORAGE_IMG_SCALE),
                (int) Math.round(w * STORAGE_IMG_SCALE), (int) Math.round(h * STORAGE_IMG_SCALE));
    }

    // ---------- one action per physical key press ----------
    // Holding a key makes the engine / OS fire the "pressed" handlers again and again. Toggles (4, N, H, ESC, Backspace ...) then
    // flipped on and off and one-shot actions repeated. The raw keyboard is watched once here: every NEW physical press gets a serial
    // number, and oncePerPress() lets a handler act only the first time it sees each serial. Movement keys are NOT wrapped.
    private final java.util.Map<Integer, Long> keysHeld = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<Integer, Long> pressSerial = new java.util.concurrent.ConcurrentHashMap<>();
    volatile boolean keyTrackerActive = false;       // true once the first real key event has been seen
    private boolean keyTrackerInstalled = false;

    void installKeyTracker() {
        if (keyTrackerInstalled) return;
        keyTrackerInstalled = true;
        java.awt.KeyboardFocusManager focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
        focus.addKeyEventDispatcher(ev -> {
            int code = ev.getKeyCode();
            if (ev.getID() == KeyEvent.KEY_PRESSED) {
                long now = System.currentTimeMillis();
                Long previous = keysHeld.put(code, now);
                // a new physical press = the key was not already down (1.5 s with no event = the release was missed)
                if (previous == null || now - previous > 1500L) pressSerial.merge(code, 1L, Long::sum);
                keyTrackerActive = true;
            } else if (ev.getID() == KeyEvent.KEY_RELEASED) {
                keysHeld.remove(code);
            }
            return false;                                     // never swallow the event
        });
        // Alt-tabbing away while a key is down would otherwise leave it "held"
        focus.addPropertyChangeListener("focusOwner", change -> {
            if (change.getNewValue() == null) keysHeld.clear();
        });
    }

    /** Wraps a key handler so it runs once per physical press, however many times the engine calls it while the key is held. */
    java.util.function.Consumer<KeyEvent> oncePerPress(int keyCode, java.util.function.Consumer<KeyEvent> action) {
        final long[] handled = {-1L};
        return e -> {
            if (keyTrackerActive) {
                long serial = pressSerial.getOrDefault(keyCode, 0L);
                if (serial == handled[0]) return;             // same press as last time: it is being held
                handled[0] = serial;
            }
            action.accept(e);
        };
    }

    /** Keys that should act once per press (toggles, orders, menus). Movement and menu scrolling keys are left out: they may repeat. */
    private static final java.util.Set<Integer> TAP_KEYS = java.util.Set.of(
            KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4, KeyEvent.VK_5,
            KeyEvent.VK_E, KeyEvent.VK_F, KeyEvent.VK_H, KeyEvent.VK_I, KeyEvent.VK_K, KeyEvent.VK_N,
            KeyEvent.VK_T, KeyEvent.VK_R, KeyEvent.VK_B, KeyEvent.VK_ENTER, KeyEvent.VK_MINUS, KeyEvent.VK_PERIOD);

    /** Binds a key; while the pause menu is open every key goes to the menu instead. */
    void bindKey(int keyCode, java.util.function.Consumer<KeyEvent> action) {
        java.util.function.Consumer<KeyEvent> routed = e -> {
            if (endScreenOpen) endScreenKey(keyCode);
            else if (cardOpen()) cardKey(keyCode);
            else if (pauseMenuOpen) pauseMenuKey(keyCode);
            else if (callMenuOpen) callMenuKey(keyCode);
            else if (talkTarget != null) talkMenuKey(keyCode);
            else action.accept(e);
        };
        if (TAP_KEYS.contains(keyCode)) {
            onKeyOnce(keyCode, routed);
        } else {
            Input.keyboard().onKeyPressed(keyCode, e -> routed.accept(e));
        }
    }

    /** Registers a key handler that runs once per physical press (see oncePerPress). */
    void onKeyOnce(int keyCode, java.util.function.Consumer<KeyEvent> action) {
        final java.util.function.Consumer<KeyEvent> once = oncePerPress(keyCode, action);
        Input.keyboard().onKeyPressed(keyCode, e -> once.accept(e));
    }

    void openPauseMenu() {
        if (transitionActive() || cardOpen()) return;
        callMenuOpen = false;
        pauseMenuOpen = true;
        pauseSettingsOpen = false;
        pauseMenuRow = 0;
        pauseConfirmErase = false;
        pauseMessage = "";
        pauseStartMillis = System.currentTimeMillis();
    }

    void closePauseMenu() {
        if (!pauseMenuOpen) return;
        shiftTimers(System.currentTimeMillis() - pauseStartMillis);   // the game was frozen: nothing "happened" meanwhile
        pauseMenuOpen = false;
        pauseSettingsOpen = false;
        pauseConfirmErase = false;
    }

    /** Pushes every running timer forward by the time spent paused. */
    void shiftTimers(long ms) {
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

    void pauseMenuKey(int keyCode) {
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
    void pauseSettingsKey(int keyCode) {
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

    void adjustSetting(int dir) {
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

    void toggleMute() {
        soundOn = !soundOn;
        Settings.muted = !soundOn;
        Music.setMuted(!soundOn);
        Settings.save();
        currentEvent = soundOn ? "Sound on  (M to mute)." : "Sound muted  (M to unmute).";
    }

    void pauseMenuSelect() {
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
    void goToMainMenu() {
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

    void exitGame() {
        try {
            Game.exit();
        } catch (Throwable t) {
            System.exit(0);
        }
    }

    void skipDaylight() {
        if (!isNight()) {
            secondsRemaining = DAY_DURATION_SECONDS - (int) FULL_NIGHT_SECONDS;
            lastTickTime = System.currentTimeMillis();
            currentEvent = "Night has fallen. Guards and passing cars have switched on their lights.";
        }
    }

    void toggleDisplayMode() {
        var graphics = Game.config().graphics();
        graphics.setDisplayMode(graphics.getDisplayMode() == DisplayMode.FULLSCREEN
                ? DisplayMode.WINDOWED : DisplayMode.FULLSCREEN);
    }

    BufferedImage loadImage(String path) {
        try (InputStream is = getClass().getResourceAsStream(path)) {
            if (is != null) {
                BufferedImage image = ImageIO.read(is);
                if (image != null) return image;
            }
        } catch (Exception ignored) {}
        return null;
    }

    BufferedImage trimTransparent(BufferedImage image) {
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

    BufferedImage flipHorizontally(BufferedImage image) {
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
    BufferedImage buildUpperFloorBg(BufferedImage base) {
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

    // ---------- STORAGE ROOM: logic ----------
    boolean isStorageRoom() {
        return STORAGE_ROOM_NAME.equals(insideBuilding);
    }

    int getOnHand(int item) {
        switch (item) {
            case 0: return food;
            case 1: return water;
            case 2: return medicine;
            default: return materials;
        }
    }

    void setOnHand(int item, int value) {
        switch (item) {
            case 0: food = value; break;
            case 1: water = value; break;
            case 2: medicine = value; break;
            default: materials = value; break;
        }
    }

    /** Moves stock between the supply line ("on hand") and the storage room. amount > 0 stores, amount < 0 takes. */
    void transferStock(int item, int amount) {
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
    void checkLowSupplies() {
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
    void runStorageAutoRestock() {
        for (int item = 0; item < storedStock.length; item++) {
            if (!autoRestock[item] || storedStock[item] <= 0 || getOnHand(item) >= restockBelow[item]) continue;
            int moved = Math.min(storedStock[item], Math.min(20, restockBelow[item] - getOnHand(item)));
            if (moved <= 0) continue;
            storedStock[item] -= moved;
            setOnHand(item, getOnHand(item) + moved);
            storageLastAction = "Auto-restock: issued " + moved + " " + STORAGE_ITEM_NAMES[item] + " from storage.";
        }
    }

    void openStoragePanel(boolean manage, int[] items, int startRow) {
        storagePanelOpen = true;
        storagePanelManage = manage;
        storagePanelItems = items;
        storagePanelRow = Math.max(0, Math.min(items.length - 1, startRow));
        storageLastAction = "";
    }

    int storageRackSide(int rackIndex, Rectangle playerBounds) {
        return playerBounds.getCenterX() < storageRackCenterX[rackIndex] ? 0 : 1;
    }

    void interactInStorageRoom(Rectangle playerBounds) {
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

    String storagePromptFor(Rectangle playerBounds) {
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
    void storagePanelKey(int keyCode, boolean shift) {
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
    void renderStorageRoom(Graphics2D g) {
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

    void renderStockTag(Graphics2D g, Rectangle area, int item) {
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

    void renderStoragePanel(Graphics2D g) {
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

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract void endScreenKey(int keyCode);
    abstract boolean cardOpen();
    abstract void cardKey(int keyCode);
    abstract void addNotice(String text, Color color);
    abstract boolean saveGame();
    abstract void drawFittedString(Graphics2D g, String text, int x, int baseline, int maxWidth, Font font);
    abstract void renderGuardian(Graphics2D g, int x, int y, String label, GuardData guard);
    abstract void renderOverseer(Graphics2D g, int x, int y);
    abstract void drawStackedTrash(Graphics2D g, int x, int y, int count);
}
