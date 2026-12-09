package com.example.game;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** Shared bits of the icon HUD (panels, segmented bars, key caps, the day badge). All static so every screen class can use them. */
final class HudDraw {
    private HudDraw() {}

    static final Color PANEL_TOP = new Color(15, 27, 40, 246), PANEL_BOT = new Color(20, 36, 49, 238);
    static final Color LINE = new Color(104, 148, 159, 180);
    static final Color TEXT = new Color(236, 241, 238), DIM = new Color(151, 177, 188);
    static final Color ORANGE = new Color(244, 153, 75), GOLD = new Color(245, 200, 112);
    static final Color GOOD = new Color(132, 214, 165), BAD = new Color(240, 120, 100), WARN = new Color(244, 190, 90);
    static final Color OUTLINE = new Color(9, 14, 20);
    static final Font NUM = new Font("SansSerif", Font.BOLD, 15);
    static final Font SMALL = new Font("SansSerif", Font.BOLD, 11);

    static void panel(Graphics2D g, int x, int y, int w, int h) {
        g.setPaint(new GradientPaint(x, y, PANEL_TOP, x, y + h, PANEL_BOT));
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setColor(LINE);
        g.drawRoundRect(x, y, w, h, 12, 12);
        g.setColor(ORANGE);
        g.fillRoundRect(x, y, w, 3, 6, 6);
    }

    static void pill(Graphics2D g, int x, int y, int w, int h, Color accent) {
        g.setColor(new Color(8, 15, 23, 226));
        g.fillRoundRect(x, y, w, h, 9, 9);
        g.setColor(accent);
        g.fillRoundRect(x, y, 3, h, 3, 3);
    }

    /** Segmented gauge: dark trough, 3 tones, a gap every 6px. warn = blinks red. */
    static void bar(Graphics2D g, int x, int y, int w, int h, float frac, Color color, boolean warn) {
        frac = Math.max(0f, Math.min(1f, frac));
        g.setColor(OUTLINE);
        g.fillRect(x - 1, y - 1, w + 2, h + 2);
        Color trough = new Color(24, 38, 50);
        g.setColor(trough);
        g.fillRect(x, y, w, h);
        int fw = Math.round(frac * w);
        if (frac > 0f && fw < 2) fw = 2;
        Color c = warn && (System.currentTimeMillis() / 300) % 2 == 0 ? new Color(255, 112, 90) : color;
        g.setColor(c.darker());
        g.fillRect(x, y, fw, h);
        g.setColor(c);
        g.fillRect(x, y, fw, h - 3);
        g.setColor(new Color(Math.min(255, c.getRed() + 60), Math.min(255, c.getGreen() + 60), Math.min(255, c.getBlue() + 60)));
        g.fillRect(x, y, fw, 1);
        g.setColor(trough);
        for (int sx = x + 5; sx < x + w; sx += 6) g.fillRect(sx, y, 1, h);
    }

    /** A little keyboard key. Returns its width. */
    static int key(Graphics2D g, String label, int x, int y) {
        g.setFont(new Font("SansSerif", Font.BOLD, 10));
        FontMetrics fm = g.getFontMetrics();
        int w = Math.max(18, fm.stringWidth(label) + 10), h = 16;
        g.setColor(OUTLINE);
        g.fillRect(x - 1, y - 1, w + 2, h + 2);
        g.setColor(new Color(62, 84, 98));
        g.fillRect(x, y, w, h);
        g.setColor(new Color(112, 138, 154));
        g.fillRect(x, y, w, 2);
        g.setColor(new Color(36, 52, 64));
        g.fillRect(x, y + h - 3, w, 3);
        g.setColor(TEXT);
        g.drawString(label, x + (w - fm.stringWidth(label)) / 2, y + h - 5);
        return w;
    }

    private static BufferedImage badge;

    /** The cog-shaped day badge (pixel art, 40 x 40) with the day number in the middle. */
    static void dayBadge(Graphics2D g, int x, int y, String number) {
        if (badge == null) {
            int n = 17;                                                    // art pixels; drawn 2x2
            BufferedImage small = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
            double c = (n - 1) / 2.0;
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    double dx = i - c, dy = j - c, d = Math.hypot(dx, dy);
                    double ang = Math.atan2(dy, dx) + Math.PI;
                    boolean tooth = (ang % (Math.PI / 4)) < Math.PI / 8;
                    double outer = tooth ? 8.4 : 6.9;
                    if (d > outer) continue;
                    int col;
                    if (d < 5.0) col = PixelArt.rgb(18, 32, 46);          // dark face for the number
                    else col = (dx + dy < 0) ? PixelArt.rgb(255, 190, 120) : (dx + dy > 4 ? PixelArt.rgb(190, 104, 44) : PixelArt.rgb(244, 153, 75));
                    small.setRGB(i, j, col);
                }
            }
            small = PixelArt.outline(small, PixelArt.OUT_COOL);
            badge = new BufferedImage(small.getWidth() * 2, small.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
            for (int j = 0; j < small.getHeight(); j++) for (int i = 0; i < small.getWidth(); i++) {
                int p = small.getRGB(i, j);
                if ((p >>> 24) != 0) PixelArt.rect(badge, i * 2, j * 2, 2, 2, p);
            }
        }
        g.drawImage(badge, x, y, null);
        g.setFont(new Font("SansSerif", Font.BOLD, number.length() > 2 ? 12 : 15));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(new Color(255, 214, 150));
        g.drawString(number, x + (badge.getWidth() - fm.stringWidth(number)) / 2, y + badge.getHeight() / 2 + fm.getAscent() / 2 - 2);
    }

    static int textWidth(Graphics2D g, Font f, String s) {
        return g.getFontMetrics(f).stringWidth(s);
    }
}
