package com.example.game;

import de.gurkenlabs.litiengine.gui.screens.GameScreen;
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

/** Moving around: grid A* pathfinding, the gate, ward doors, pedestrians and road traffic, the loading screen. */
abstract class ShelterMovement extends ShelterStaff {

    // ---------- PEDESTRIANS: sprites ----------
    /** Uses /pedestrian_N_walk_side.png (64px frames, facing right); without them it falls back to recoloured guards. */
    void loadPedestrianSprites() {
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
    BufferedImage[] recolorGuardFrames(BufferedImage[] source, float targetHue) {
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
    void updatePedestrians() {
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

    void spawnPedestrian() {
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

    void renderPedestrians(Graphics2D g) {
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
    void drawRainCover(Graphics2D g, Pedestrian ped, int cx, int top) {
        int dir = ped.movingRight ? 1 : -1;
        Graphics2D u = (Graphics2D) g.create();
        int hx = cx + dir * 10, hy = top + 38;                  // the gripping hand (side view: just in front of the torso)
        if (ped.umbrella >= 0) {
            // pixel-art umbrella: everything is built from 2x2 "dots" (no arcs, no rotation, no smoothing), leaning into the wind in whole-dot steps
            Color[] c = UMBRELLA_COLORS[ped.umbrella];
            Color ink = new Color(16, 14, 18);
            Color hi = new Color((c[0].getRed() * 3 + 255 * 2) / 5, (c[0].getGreen() * 3 + 255 * 2) / 5, (c[0].getBlue() * 3 + 255 * 2) / 5);
            final int HW = 11, H = 8;                           // canopy: up to 23 dots wide, 8 dots tall
            int baseY = top + 1;                                // canopy rim sits just above the head
            int topY = baseY - H * 2;
            int lean = dir * 4;                                 // how far the canopy top leans from the hand
            // the pole: a stair-stepped line from the hand up to the canopy
            u.setColor(new Color(96, 92, 104));
            for (int y = topY - 2; y <= hy + 4; y += 2) {
                int sh = (int) Math.round(lean * (double) (hy - Math.max(y, baseY)) / (hy - baseY) / 2.0) * 2;
                u.fillRect(hx + sh - 1, y, 2, 2);
            }
            int ox = hx + lean - 1;                             // x of the canopy's centre dot (column 0)
            boolean[][] in = new boolean[H][2 * HW + 1];
            for (int r = 0; r < H; r++) {
                double dy = (H - r - 0.5) / H;
                int hw = (int) Math.round(HW * Math.sqrt(1 - dy * dy));
                for (int col = -hw; col <= hw; col++) in[r][col + HW] = true;
            }
            for (int r = 0; r < H; r++) {
                for (int col = -HW; col <= HW; col++) {
                    if (!in[r][col + HW]) continue;
                    boolean edge = r == H - 1 || r == 0 || col == -HW || col == HW || !in[r][col + HW - 1] || !in[r][col + HW + 1]
                            || (r > 0 && !in[r - 1][col + HW]);
                    u.setColor(edge ? ink : c[0]);
                    u.fillRect(ox + col * 2, topY + r * 2, 2, 2);
                }
            }
            u.setColor(c[1]);                                   // ribs run from the tip to the rim
            for (int rib = -8; rib <= 8; rib += 4) {
                for (int r = 1; r < H - 1; r++) {
                    int col = (int) Math.round(rib * (double) r / (H - 1));
                    if (in[r][col + HW] && in[r][Math.max(0, col + HW - 1)] && in[r][Math.min(2 * HW, col + HW + 1)])
                        u.fillRect(ox + col * 2, topY + r * 2, 2, 2);
                }
            }
            u.setColor(hi);                                     // a little shine, up on the left
            int[][] shine = {{2, -6}, {2, -5}, {3, -7}, {3, -6}};
            for (int[] sp : shine) if (in[sp[0]][sp[1] + HW]) u.fillRect(ox + sp[1] * 2, topY + sp[0] * 2, 2, 2);
            for (int col = -HW + 1; col <= HW - 1; col++) {     // scalloped rim: a little bump hangs between every two ribs
                int m = Math.floorMod(col, 4);
                if (m == 0 || !in[H - 1][col + HW]) continue;
                u.setColor(m == 2 ? c[0] : ink);
                u.fillRect(ox + col * 2, topY + H * 2, 2, 2);
                if (m == 2) { u.setColor(ink); u.fillRect(ox + col * 2, topY + H * 2 + 2, 2, 2); }
            }
            u.setColor(ink);                                    // tip on top
            u.fillRect(ox, topY - 4, 2, 2);
            // J-shaped handle below the hand, then the fist wrapped round the pole
            u.setColor(new Color(28, 24, 30));
            u.fillRect(hx - 1, hy + 3, 2, 4);
            u.fillRect(hx + (dir > 0 ? 1 : -3), hy + 5, 2, 2);
            u.setColor(new Color(20, 16, 16));
            u.fillRect(hx - 3, hy - 3, 6, 6);
            u.setColor(new Color(236, 196, 160));
            u.fillRect(hx - 2, hy - 2, 4, 4);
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
    BufferedImage[] tintFrames(BufferedImage[] source) {
        return tintFrames(source, 0.58f);
    }

    BufferedImage[] tintFrames(BufferedImage[] source, float hue) {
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

    /** Same-size copy of a frame with only the top part of the character left: she sits behind the desk. */
    BufferedImage upperHalf(BufferedImage frame) {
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
    }                                     // top of the unit behind her

    void renderReceptionist(Graphics2D g) {
        ReceptionistData rec = null;
        for (ReceptionistData r : receptionists) if (r.floor == currentFloor && r.ward == currentWard()) rec = r;
        if (rec == null) return;
        drawReceptionDesk(g, rec, RECEPTION_DESK, RECEPTION_BACK_Y, receptionistFrames, "RECEPTION");
    }

    /** The storage room's front desk, run by Jenny. */
    void renderStorageReceptionist(Graphics2D g) {
        ReceptionistData rec = jenny();
        if (rec == null) return;
        drawReceptionDesk(g, rec, JENNY_DESK, JENNY_BACK_Y, jennyFrames, "STOREROOM");
    }

    void drawReceptionDesk(Graphics2D g, ReceptionistData rec, Rectangle d, int backY, BufferedImage[] frames, String title) {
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

    String stockReportText() {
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

    String floorReportText() {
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
    void receptionistReport() {
        String msg = "Receptionist: " + floorReportText();
        currentEvent = msg;
        addNotice(msg, new Color(132, 207, 228));
    }

    BufferedImage[] loadFrames(String path, boolean mirrored) {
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

    boolean canMoveTo(int x, int y) {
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

    Rectangle actorBoundsAt(float x, float y) {
        return new Rectangle((int) Math.floor(x) + (PLAYER_WIDTH - PLAYER_COLLISION_WIDTH) / 2,
                (int) Math.floor(y) + PLAYER_HEIGHT - PLAYER_COLLISION_HEIGHT,
                PLAYER_COLLISION_WIDTH, PLAYER_COLLISION_HEIGHT);
    }

    int nearbyBuildingEntrance(Rectangle actorBounds) {
        for (int i = 0; i < buildingEntrances.length; i++) {
            if (actorBounds.intersects(buildingEntrances[i])) return i;
        }
        return -1;
    }

    void moveOverseer(int dirX, int dirY) {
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

    BufferedImage currentOverseerFrame() {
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

    void interactWithLocation() {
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

    void enterBuilding(String buildingName) {
        startTransition(buildingName, "ENTERING " + buildingName, () -> enterBuildingNow(buildingName));
    }

    void enterBuildingNow(String buildingName) {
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

    void exitBuilding() {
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

    boolean transitionActive() {
        return transitionStartNanos != 0L;
    }

    void startTransition(String title, String subtitle, Runnable action) {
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
    void updateTransition() {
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

    void renderTransition(Graphics2D g, int sw, int sh) {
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

    void assignTaskToNearestStaff(int taskType) {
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

    void orderPatientsBackToRooms() {
        tutRecallPressed = true;
        for (PatientData p : patients) {
            p.orderedToRoom = true;
        }
        currentEvent = "Order [5]: Patients walking back to their visible rooms!";
    }

    void toggleHirePanel() {
        if (hirePanelOpen) {
            hirePanelOpen = false;
        } else if (!storagePanelOpen) {
            hirePanelOpen = true;
            hirePanelRow = 0;
        }
    }

    /** Keys while the hire menu is open: W/S (or arrows) select, E/Enter hire, 1/2 hire directly, ESC/H close. */
    void hirePanelKey(int keyCode) {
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

    void confirmHire() {
        int row = hirePanelRow;
        boolean wasActive = hireVehicleActive;
        hireStaffMember(HIRE_ROLES[row], HIRE_COSTS[row]);
        // Close once the order went through; stay open (showing the reason) if it was refused
        if (!wasActive && hireVehicleActive) hirePanelOpen = false;
    }

    void hireStaffMember(String role, int cost) {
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

    boolean indoorCollides(float x, float y) {
        Rectangle rect = actorBoundsAt(x, y);
        return rect.x < 0 || rect.y < 0 || rect.x + rect.width > WORLD_WIDTH ||
                rect.y + rect.height > WORLD_HEIGHT || intersectsAny(rect, indoorSolids);
    }

    boolean intersectsAny(Rectangle actor, Rectangle[] obstacles) {
        for (Rectangle obstacle : obstacles) {
            if (actor.intersects(obstacle)) return true;
        }
        return false;
    }

    boolean outdoorCollides(float x, float y) {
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

    void updateRoadTraffic() {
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

    boolean roadTrafficPositionIsClear(RoadTrafficCar movingCar, float nextX) {
        for (RoadTrafficCar other : roadTraffic) {
            if (other == movingCar || other.laneY != movingCar.laneY) continue;
            if (nextX < other.x + other.width && nextX + movingCar.width > other.x) return false;
        }
        return true;
    }

    /** A taxi joins the upper lane at the left edge and parks in front of the gate. Null if the road is not free right now. */
    RoadTrafficCar spawnPickupCar() {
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

    void updateGate() {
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
    void trySpawnHireVan() {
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

    boolean hireStaffClear() {                 // the new hire has walked away from the van door
        if (hireDoc != null && hireDoc.entering && hireDoc.currentY > 556f) return false;
        return hireGuard == null || !hireGuard.entering || hireGuard.currentY <= 556f;
    }
    void deliverHire() {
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
    boolean walkInThroughGate(NavActor a) {
        if (a.currentY > 574f && gateOpen < 0.85f) return true;
        a.currentY -= GATE_WALK_SPEED;
        if (a.currentY <= GATE_MOUTH_Y) {
            a.currentY = GATE_MOUTH_Y;
            return false;
        }
        return true;
    }

    boolean spawnRoadTrafficCar() {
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

    void addDoorEvent(NavActor a, int ward, boolean enter, float x, float y) {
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

    double doorEventOpen(DoorEvent e) {
        double p = Math.min(1.0, (System.currentTimeMillis() - e.start) / (double) WARD_DOOR_MILLIS);
        return e.enter
                ? (p < 0.45 ? 0.0 : p < 0.65 ? (p - 0.45) / 0.2 : p > 0.88 ? (1 - p) / 0.12 : 1.0)
                : (p < 0.1 ? p / 0.1 : p < 0.5 ? 1.0 : p < 0.72 ? (0.72 - p) / 0.22 : 0.0);
    }

    void renderWardDoors(Graphics2D g) {
        long now = System.currentTimeMillis();
        doorEvents.removeIf(e -> now - e.start > WARD_DOOR_MILLIS + 50);
        double[] open = new double[3];
        for (DoorEvent e : doorEvents) open[e.ward] = Math.max(open[e.ward], doorEventOpen(e));
        for (int w = 0; w < 3; w++) drawDoorOpening(g, WARD_DOORS[w], open[w]);
    }

    /** The people on the steps: walking up into the door (fading into it) or coming out of it and down to the pavement. */
    void renderDoorGhosts(Graphics2D g) {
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

    boolean hiddenAtDoor(NavActor a) {
        return a.doorHideUntil != 0L && System.currentTimeMillis() < a.doorHideUntil;
    }

    /** The storage room door: swings open for a guard going in or out, spills warm light, and shows a bagging progress bar while he is inside. */
    void renderStorageDoor(Graphics2D g) {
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
    void renderGuardDoorway(Graphics2D g, GuardData gd) {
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

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract BufferedImage loadImage(String path);
    abstract BufferedImage flipHorizontally(BufferedImage image);
    abstract boolean isStorageRoom();
    abstract void interactInStorageRoom(Rectangle playerBounds);
    abstract boolean cardOpen();
    abstract int nearbyToolStand(Rectangle bounds);
    abstract void toggleTool(int tool);
    abstract void addNotice(String text, Color color);
    abstract void renderDoctor(Graphics2D g, int x, int y, String label, DoctorData doctor);
    abstract void renderPatientWithSpriteAndHealth(Graphics2D g, int x, int y, String label, String need, float hp, boolean isFemale, PatientData patient);
    abstract void renderGuardian(Graphics2D g, int x, int y, String label, GuardData guard);
    abstract void renderOverseer(Graphics2D g, int x, int y);
    abstract void renderCharacterBadge(Graphics2D g, int x, int y, Color color, String label, String tag);
    abstract void playSound(String kind);
    abstract void spawnFootDust();
    abstract boolean overseerAtDoor();
    abstract float[] doorStand(int door);
    abstract void overseerWalkIntoDoor(int door);
    abstract void updateExitAnim();
}
