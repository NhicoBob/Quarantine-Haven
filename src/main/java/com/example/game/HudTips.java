package com.example.game;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

/**
 * Hover descriptions for the HUD. While the HUD is drawn, every icon registers the rectangle it covers plus a title and
 * a short description (add). At the end of the frame, draw() looks for the rectangle under the mouse and shows a small
 * box next to the cursor. All static, so any screen class can register a tip.
 */
final class HudTips {
    private HudTips() {}

    private static final class Tip {
        final Rectangle area;
        final String title, body;
        Tip(Rectangle area, String title, String body) { this.area = area; this.title = title; this.body = body; }
    }

    private static final class Click {
        final Rectangle area;
        final Runnable action;
        Click(Rectangle area, Runnable action) { this.area = area; this.action = action; }
    }

    private static final List<Tip> TIPS = new ArrayList<>();
    private static final List<Click> CLICKS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile double lastScale = 1.0, lastOffsetX = 0, lastOffsetY = 0;
    private static volatile int rawX = -1, rawY = -1;       // mouse position in window pixels (written by the input thread)
    private static int mouseX = -1, mouseY = -1;            // the same point in world pixels (set once per frame)

    private static final Font TITLE_FONT = new Font("SansSerif", Font.BOLD, 13);
    private static final Font BODY_FONT = new Font("SansSerif", Font.PLAIN, 12);
    private static final int MAX_TEXT_WIDTH = 270;

    /** Called by the mouse listener. */
    static void mouseMoved(int screenX, int screenY) {
        rawX = screenX;
        rawY = screenY;
    }

    /** Start of a frame: forget last frame's rectangles and turn the mouse position into world pixels. */
    static void beginFrame(double scale, double offsetX, double offsetY) {
        TIPS.clear();
        CLICKS.clear();
        lastScale = scale;
        lastOffsetX = offsetX;
        lastOffsetY = offsetY;
        int rx = rawX, ry = rawY;
        if (rx < 0 || ry < 0 || scale <= 0) {
            mouseX = -1;
            mouseY = -1;
        } else {
            mouseX = (int) Math.floor((rx - offsetX) / scale);
            mouseY = (int) Math.floor((ry - offsetY) / scale);
        }
    }

    /** Registers a hover area. Use "\n" in body for line breaks. */
    static void add(int x, int y, int w, int h, String title, String body) {
        TIPS.add(new Tip(new Rectangle(x, y, w, h), title, body));
    }

    /** Registers a clickable HUD area for this frame. */
    static void addClick(int x, int y, int w, int h, Runnable action) {
        CLICKS.add(new Click(new Rectangle(x, y, w, h), action));
    }

    /** A mouse click in window pixels. Returns true if it hit a clickable HUD area (and ran its action). */
    static boolean click(int screenX, int screenY) {
        double sc = lastScale;
        if (sc <= 0) return false;
        int wx = (int) Math.floor((screenX - lastOffsetX) / sc);
        int wy = (int) Math.floor((screenY - lastOffsetY) / sc);
        for (int i = CLICKS.size() - 1; i >= 0; i--) {
            Click c = CLICKS.get(i);
            if (c.area.contains(wx, wy)) {
                c.action.run();
                return true;
            }
        }
        return false;
    }

    /** Draws the box for the area under the mouse (if any). Call last, so it sits on top of everything. */
    static void draw(Graphics2D g, int worldWidth, int worldHeight) {
        if (mouseX < 0 || mouseY < 0) return;
        Tip hit = null;
        for (int i = TIPS.size() - 1; i >= 0; i--) {         // the one drawn last is on top
            if (TIPS.get(i).area.contains(mouseX, mouseY)) {
                hit = TIPS.get(i);
                break;
            }
        }
        if (hit == null) return;

        FontMetrics tfm = g.getFontMetrics(TITLE_FONT);
        FontMetrics bfm = g.getFontMetrics(BODY_FONT);
        List<String> lines = new ArrayList<>();
        if (hit.body != null) {
            for (String paragraph : hit.body.split("\n")) wrap(paragraph, bfm, MAX_TEXT_WIDTH, lines);
        }
        int textW = tfm.stringWidth(hit.title);
        for (String line : lines) textW = Math.max(textW, bfm.stringWidth(line));
        int pad = 10;
        int w = Math.min(MAX_TEXT_WIDTH, textW) + pad * 2;
        int lineH = bfm.getHeight();
        int h = pad + tfm.getHeight() + (lines.isEmpty() ? 0 : 4 + lines.size() * lineH) + pad - 2;

        int x = mouseX + 16;
        int y = mouseY + 20;
        if (x + w > worldWidth - 6) x = mouseX - w - 12;      // no room on the right: flip to the left of the cursor
        if (y + h > worldHeight - 6) y = mouseY - h - 12;     // no room below: flip above the cursor
        x = Math.max(6, x);
        y = Math.max(6, y);

        g.setColor(new Color(8, 15, 23, 240));
        g.fillRoundRect(x, y, w, h, 10, 10);
        g.setColor(HudDraw.ORANGE);
        g.drawRoundRect(x, y, w, h, 10, 10);
        g.setFont(TITLE_FONT);
        g.setColor(HudDraw.GOLD);
        int ty = y + pad + tfm.getAscent() - 2;
        g.drawString(hit.title, x + pad, ty);
        g.setFont(BODY_FONT);
        g.setColor(HudDraw.TEXT);
        ty += tfm.getDescent() + 4;
        for (String line : lines) {
            ty += bfm.getAscent();
            g.drawString(line, x + pad, ty);
            ty += bfm.getDescent();
        }
    }

    /** Greedy word wrap of one paragraph into lines no wider than maxWidth. */
    private static void wrap(String text, FontMetrics fm, int maxWidth, List<String> out) {
        if (text.isEmpty()) {
            out.add("");
            return;
        }
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && fm.stringWidth(test) > maxWidth) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(test);
            }
        }
        if (line.length() > 0) out.add(line.toString());
    }
}
