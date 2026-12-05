package com.example.game;

import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.Ellipse2D;
import java.util.Random;

/** The look of the world: weather, puddles and leaves, street lamps, flashlights, the follow camera and the minimap. */
abstract class ShelterWorld extends ShelterGoals {

    void updateWeather() {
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

    void moveRain(float dt) {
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
    boolean groundSpotFree(float px, float py) {
        if (outdoorCollides(px - 13, py - 26) || outdoorCollides(px - 25, py - 26) || outdoorCollides(px - 1, py - 26)) return false;
        for (float[] stand : TOOL_STANDS) {
            if (Math.abs(px - stand[0]) < 40 && Math.abs(py - stand[1]) < 30) return false;
        }
        return true;
    }

    void spawnPuddle(long now) {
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

    void spawnLeaf() {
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

    void landLeaf(FallingLeaf l) {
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

    int nearbyToolStand(Rectangle bounds) {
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

    void toggleTool(int tool) {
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
    boolean toolTargetNear() {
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
    void useTool() {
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

    void checkPuddleSlip(PatientData p, long nowMs) {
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
    void drawLeaf(Graphics2D g, double x, double y, double rot, Color c) {
        Graphics2D t = (Graphics2D) g.create();
        t.translate(x, y);
        t.rotate(rot);
        t.setColor(c);
        t.fill(new Ellipse2D.Double(-5, -2.5, 10, 5));
        t.setColor(c.darker());
        t.drawLine(-5, 0, 5, 0);
        t.dispose();
    }

    void renderGroundMess(Graphics2D g) {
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

    void renderFallingLeaves(Graphics2D g) {
        for (FallingLeaf l : fallingLeaves) {
            float k = Math.min(1f, l.z / 140f);
            double sx = l.landX + Math.sin(l.phase) * l.swayAmp * k;
            double sy = l.landY - l.z;
            drawLeaf(g, sx, sy, l.phase * 1.3, LEAF_COLORS[l.color]);
        }
    }

    void renderRain(Graphics2D g) {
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
    void drawToolShape(Graphics2D t, int tool) {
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
    void brickFace(Graphics2D g, int x, int y, int w, int h) {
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
    void renderWasteYardBack(Graphics2D g) {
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
    void renderWasteYardFront(Graphics2D g) {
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

    void renderToolStands(Graphics2D g) {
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

    void renderHeldTool(Graphics2D g) {
        if (overseerTool == TOOL_NONE) return;
        long since = System.currentTimeMillis() - toolSwingStartMillis;
        double swing = since < 380 ? Math.sin(since / 380.0 * Math.PI * 2) * 0.8 : 0;
        Graphics2D t = (Graphics2D) g.create();
        t.translate(overseerX + 24 + swing * 10, overseerY + PLAYER_HEIGHT - 2);
        t.rotate(0.35 + swing * 0.5);
        drawToolShape(t, overseerTool);
        t.dispose();
    }

    // ---------- FLASHLIGHT BEAMS THAT WALLS AND BUILDINGS BLOCK ----------
    /** True where a beam of light stops: building footprints, the yard wall, the gate and the fences. */
    boolean lightBlockedAt(double x, double y) {
        int px = (int) Math.round(x), py = (int) Math.round(y);
        if (py < 42) return true;
        for (Rectangle r : buildingWalls) if (r.contains(px, py)) return true;
        for (Rectangle r : lowerBuildingWalls) if (r.contains(px, py)) return true;
        return bottomWallLeft.contains(px, py) || bottomWallRight.contains(px, py) || gateWall.contains(px, py)
                || leftWall.contains(px, py) || rightFence.contains(px, py);
    }

    /** Walks from (x0,y0) towards (x1,y1) and returns how far (0..1) the light gets before it hits something. */
    double lightReach(double x0, double y0, double x1, double y1) {
        double len = Math.hypot(x1 - x0, y1 - y0);
        int steps = Math.max(1, (int) Math.ceil(len / 4.0));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            if (lightBlockedAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)) return (i - 1) / (double) steps;
        }
        return 1.0;
    }

    /** The flashlight cone as a polygon, cut short wherever a wall or building is in the way. */
    java.awt.Polygon beamPolygon(double originX, double originY, double dx, double dy) {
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
    }   // 5 light levels, like palette steps

    /** Pixel-art flashlight: banded + ordered-dithered cone, bright core, fades with distance, glows where it hits a wall. */
    void renderPixelBeam(Graphics2D g, GuardData guard, double lamp) {
        double[] o = guardBeamOrigin(guard);
        renderPixelCone(g, o[0], o[1], Math.cos(guard.flashlightAngle), Math.sin(guard.flashlightAngle), BEAM_RANGE, 6, 44, lamp, true);
    }

    /** Generic pixel-art light cone (guard torches, car headlights). blockable = walls / buildings stop the light. */
    void renderPixelCone(Graphics2D g, double ox, double oy, double dx, double dy, double range,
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

    void renderMinimap(Graphics2D g) {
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

    double zoom() { return ZOOM_LEVELS[zoomIndex]; }

    /** Zooms on the overseer: the view glides after them and stops at the edge of the map; it snaps when they step through a door or stairs. */
    void applyCamera(Graphics2D g) {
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
    void renderTreeSway(Graphics2D g) {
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
    void renderTreeLeaves(Graphics2D g, double t, double wind) {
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

    void swayArea(Graphics2D g, int x0, int y0, int x1, int y1, double t, double amp) {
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
    void renderOldBuildingFlicker(Graphics2D g) {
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
    void renderInteriorBlackout(Graphics2D g, double cut) {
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
    void renderIsolationWard(Graphics2D g) {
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
    void drawContagionAura(Graphics2D g, PatientData p, int x, int y) {
        if (!contagious(p) || p.masked) return;
        float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 260.0 + p.id);
        float r = (p.isInside ? 46f : 36f);
        float cx = x + PLAYER_WIDTH / 2f, cy = y - 4f;
        g.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(cx, cy), r,
                new float[]{0f, 1f}, new Color[]{new Color(150, 230, 90, Math.round(120 * pulse)), new Color(150, 230, 90, 0)}));
        g.fillOval((int) (cx - r), (int) (cy - r), (int) (2 * r), (int) (2 * r));
    }

    void drawMask(Graphics2D g, PatientData p, int x, int y) {
        if (!p.masked || !contagious(p)) return;
        g.setColor(new Color(236, 244, 246));
        g.fillRoundRect(x + PLAYER_WIDTH / 2 - 5, y - 7, 10, 5, 3, 3);
        g.setColor(new Color(120, 170, 190));
        g.drawRoundRect(x + PLAYER_WIDTH / 2 - 5, y - 7, 10, 5, 3, 3);
    }

    /** Small status pill under the HUD: masks, isolation beds, how many are sick, and the I-key prompt. */
    void renderContagionHud(Graphics2D g) {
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

    boolean lampsPowered() {
        return !(blackoutTonight && darkness() > 0.3);
    }

    /** The lamp posts themselves (always there; the bulb only shines when it is dark and the power is on). */
    void renderLampPosts(Graphics2D g) {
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
    void renderOutdoorLights(Graphics2D g, double lamp) {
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

    void drawGlowWindow(Graphics2D g, int cx, int cy, int w, int h, int idx, long ms, double lamp) {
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
    void renderNightLighting(Graphics2D g) {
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

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract void addNotice(String text, Color color);
}
