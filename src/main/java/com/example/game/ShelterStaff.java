package com.example.game;

import de.gurkenlabs.litiengine.gui.screens.GameScreen;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

/** Guards and doctors: patrols, chasing runaways, trash runs, cleaning duty, the call menu, intensive care, the receptionists (including Jenny). */
abstract class ShelterStaff extends ShelterPeople {

    // ---------- GUARD CLEANING DUTY (asked for in conversation) ----------
    boolean targetedByOtherGuard(Object target, GuardData self) {
        for (GuardData o : guards) if (o != self && o.cleanTarget == target) return true;
        return false;
    }

    void pickCleanJob(GuardData g) {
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

    String setGuardDuty(GuardData g, int duty) {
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
    void unstickOverseer() {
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

    void addJenny() {
        ReceptionistData jenny = new ReceptionistData(JENNY_DESK.x + JENNY_DESK.width / 2f - PLAYER_WIDTH / 2f, JENNY_DESK.y - 6f, 0, 9);
        jenny.storage = true;
        jenny.name = "Jenny";
        receptionists.add(jenny);
    }

    ReceptionistData jenny() {
        for (ReceptionistData r : receptionists) if (r.storage) return r;
        return null;
    }

    /** Your own Jenny art (any of these names, a single sprite or a row of square frames) is used if present. */
    BufferedImage[] loadJennyFrames() {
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

    boolean collidesIn(boolean inside, float x, float y) {
        return inside ? indoorCollides(x, y) : outdoorCollides(x, y);
    }

    NavGrid buildNavGrid(boolean inside) {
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

    void ensureNavGrids() {
        if (outdoorNav != null) return;
        outdoorNav = buildNavGrid(false);
        indoorNav = buildNavGrid(true);
    }

    NavGrid navGrid(boolean inside) {
        ensureNavGrids();
        return inside ? indoorNav : outdoorNav;
    }

    boolean navFree(NavGrid grid, int cx, int cy) {
        return cx >= 0 && cy >= 0 && cx < grid.cols && cy < grid.rows && grid.walkable[cx][cy];
    }

    /** Closest walkable cell to (cx, cy), or null if none is nearby. */
    int[] nearestWalkableCell(NavGrid grid, int cx, int cy) {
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

    int navHeuristic(int ax, int ay, int bx, int by) {
        int dx = Math.abs(ax - bx), dy = Math.abs(ay - by);
        return 10 * (dx + dy) - 6 * Math.min(dx, dy); // octile distance
    }

    /** A* over a walkable grid. Returns waypoint cells (start..goal) or null if unreachable. */
    List<int[]> findNavPath(NavGrid grid, float fromX, float fromY, float toX, float toY) {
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
    float[] randomSpot(Random rand, boolean inside, int x0, int w, int y0, int h) {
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
    void placeActor(NavActor a) {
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

    void resetNav(NavAgent nav) {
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
    boolean walkToward(NavAgent nav, float[] pos, boolean inside, float gx, float gy, float speed) {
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

    float nearestDoorX(float x) {
        float[] doors = {door1X, door2X}; // the 3rd building is the storage room: NPCs never enter it
        float best = doors[0];
        for (float d : doors) {
            if (Math.abs(x - d) < Math.abs(x - best)) best = d;
        }
        return best;
    }

    float randomDoorX() {
        float[] doors = {door1X, door2X};
        return doors[navRandom.nextInt(doors.length)];
    }

    /**
     * Walks an actor toward a destination that may be in another space or on another floor: it heads for
     * the nearest ward door, the stairs, or the exit as needed, and passes through them.
     * Returns true only when the actor has reached the final destination.
     */
    boolean travelTo(NavActor a, boolean targetInside, int targetFloor, float tx, float ty, float speed) {
        return travelTo(a, targetInside, targetFloor, a.ward, tx, ty, speed);
    }

    /** Same, but the destination is inside a particular ward building (0 or 1). */
    boolean travelTo(NavActor a, boolean targetInside, int targetFloor, int targetWard, float tx, float ty, float speed) {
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
    }     // the doorway of building 3 in the map art (the guard waits on the steps below it)

    /** Door leaf swinging back to show a warm lit doorway, with light spilling onto the steps. open: 0 = shut, 1 = wide open. */
    void drawDoorOpening(Graphics2D g, Rectangle d, double open) {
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
    }      // pixels per second

    boolean storageFree(int x, int y) {
        Rectangle b = actorBoundsAt(x, y);
        return b.x >= 0 && b.y >= 0 && b.x + b.width <= WORLD_WIDTH && b.y + b.height <= WORLD_HEIGHT && !intersectsAny(b, storageSolids);
    }

    boolean storageLineFree(float x0, float y0, float x1, float y1) {
        float d = (float) Math.hypot(x1 - x0, y1 - y0);
        int n = Math.max(1, (int) (d / 3f));
        for (int i = 0; i <= n; i++) {
            if (!storageFree(Math.round(x0 + (x1 - x0) * i / n), Math.round(y0 + (y1 - y0) * i / n))) return false;
        }
        return true;
    }

    /** Works out (once) a clear walking route round the racks from the exit door to the spot nearest the trash. */
    void ensureStorageRoute() {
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

    long storageWalkMillis() {
        ensureStorageRoute();
        return Math.max(700L, (long) (storageRouteLen / STORAGE_GUARD_SPEED * 1000f));
    }

    long storageTotalMillis() {
        return 2 * storageWalkMillis() + STORAGE_COLLECT_MILLIS;
    }

    /** Where the route is after walking dist pixels, and which way he is heading. */
    float[] storageRoutePoint(float dist) {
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
    boolean updateStorageGuard(GuardData g) {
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

    void updateGuard(GuardData g) {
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

    void openCallMenu() {
        if (transitionActive() || endScreenOpen || isStorageRoom()) {
            if (isStorageRoom()) callDoctorToOverseer();
            return;
        }
        callMenuOpen = !callMenuOpen;
        callMenuSince = System.currentTimeMillis();
    }

    void callMenuKey(int keyCode) {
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

    GuardData calledGuard() {
        for (GuardData g : guards) if (g.taskState == 10) return g;
        return null;
    }

    /** Sends the nearest free guard to the overseer (or sends the one already called back to his patrol). */
    void callGuardToOverseer() {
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
    void updateCalledGuard(GuardData g) {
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

    int freeDoctorCount() {
        int n = 0;
        for (DoctorData d : doctors) if (d.state == 3 || (d.treatStartMillis == 0L && !d.entering && !d.sendInside)) n++;
        return n;
    }

    int freeGuardCount() {
        int n = 0;
        for (GuardData g : guards) if (g.taskState == 10 || ((g.taskState == 0 || g.taskState == 8 || g.taskState == 9) && !g.inStorage && !g.entering && g.escortTarget == null)) n++;
        return n;
    }

    void renderCallMenu(Graphics2D g) {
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
    void guardAfterMove(GuardData g, float startX, float startY, boolean startInside, int startFloor) {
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
    void updateGuardInside(GuardData g) {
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
    void updateGuardFlashlightAim(GuardData guard, float moveX, float moveY) {
        double desiredAngle = Math.atan2(moveY, moveX);
        double angleDifference = Math.atan2(
                Math.sin(desiredAngle - guard.flashlightAngle),
                Math.cos(desiredAngle - guard.flashlightAngle));
        double maxTurnPerUpdate = 0.2;
        guard.flashlightAngle += Math.max(-maxTurnPerUpdate, Math.min(maxTurnPerUpdate, angleDifference));
    }      // a called doctor stays near the overseer this long (press 4 again to send her back)

    /** The weakest critical patient that no other doctor is already on the way to. */
    PatientData findCriticalPatientFor(DoctorData d) {
        PatientData best = null;
        for (PatientData p : patients) {
            if (!isCritical(p) || isTargetedByOtherDoctor(p, d)) continue;
            if (best == null || p.hp < best.hp) best = p;
        }
        return best;
    }

    boolean takeCriticalCase(DoctorData d) {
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
    void callDoctorToOverseer() {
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
    boolean takeNeedyNearOverseer(DoctorData d, boolean ovIn, float refX, float refY) {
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

    void beginTreatment(DoctorData d, PatientData tp, long nowMs) {
        d.treatStartMillis = nowMs;
        d.waitStartMillis = 0L;
        d.treatIntensive = isCritical(tp);
        d.treatLength = d.treatIntensive ? INTENSIVE_TREAT_MILLIS : TREAT_MILLIS;
        currentEvent = d.treatIntensive
                ? nameOf(d) + " is giving " + nameOf(tp) + " intensive care..."
                : nameOf(d) + " is tending to " + nameOf(tp) + "...";
    }

    /** Twice a second: any critical resident nobody is on the way to gets the nearest doctor who is not already in the middle of a rescue. */
    void dispatchEmergencies() {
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

    void updateCalledDoctor(DoctorData d, long nowMs) {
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

    boolean isTargetedByOtherDoctor(PatientData patient, DoctorData self) {
        for (DoctorData other : doctors) {
            if (other != self && other.state == 1 && other.targetPatient == patient) return true;
        }
        return false;
    }

    void updateDoctor(DoctorData d) {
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

    void updateDoctorLogic(DoctorData d) {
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

    // ---- implemented further down the chain (needed here because this file calls them) ----
    abstract boolean canMoveTo(int x, int y);
    abstract Rectangle actorBoundsAt(float x, float y);
    abstract boolean transitionActive();
    abstract boolean indoorCollides(float x, float y);
    abstract boolean intersectsAny(Rectangle actor, Rectangle[] obstacles);
    abstract boolean outdoorCollides(float x, float y);
    abstract boolean walkInThroughGate(NavActor a);
    abstract void addDoorEvent(NavActor a, int ward, boolean enter, float x, float y);
    abstract BufferedImage loadImage(String path);
    abstract boolean isStorageRoom();
    abstract void checkDailyGoals();
    abstract boolean priorityAllows(PatientData p);
    abstract void addNotice(String text, Color color);
    abstract void playSound(String kind);
    abstract void addPop(NavActor a, String text, Color color);
}
