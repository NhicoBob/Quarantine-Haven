package com.example.game;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Hard-edged pixel-art sprites for the things that used to be drawn with smooth, anti-aliased shapes:
 * rain puddles, the mop and broom (+ their stands) and the canteen chairs.
 * Everything is baked once into a BufferedImage with NO anti-aliasing (every pixel is one solid colour,
 * 1px dark outline, a few flat shades, a little dithering) and cached, so it matches the rest of the sprites.
 */
final class PixelArt {
    private PixelArt() {}

    // ---------- tiny raster helpers (no anti-aliasing anywhere) ----------
    static int rgb(int r, int g, int b) { return 0xFF000000 | (r << 16) | (g << 8) | b; }
    static int rgba(int r, int g, int b, int a) { return (a << 24) | (r << 16) | (g << 8) | b; }

    static final int OUT = rgb(24, 20, 18);          // warm dark outline (tools, stands)
    static final int OUT_COOL = rgb(9, 14, 20);      // same as ShelterBase.PX_OUTLINE (furniture)

    static void set(BufferedImage im, int x, int y, int c) {
        if (x >= 0 && y >= 0 && x < im.getWidth() && y < im.getHeight()) im.setRGB(x, y, c);
    }

    static void rect(BufferedImage im, int x, int y, int w, int h, int c) {
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) set(im, x + i, y + j, c);
    }

    /** Filled ellipse using a pixel-centre test: hard edges, no smoothing. */
    static void ellipse(BufferedImage im, double cx, double cy, double rx, double ry, int c) {
        int x0 = (int) Math.floor(cx - rx), x1 = (int) Math.ceil(cx + rx);
        int y0 = (int) Math.floor(cy - ry), y1 = (int) Math.ceil(cy + ry);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double nx = (x + 0.5 - cx) / rx, ny = (y + 0.5 - cy) / ry;
                if (nx * nx + ny * ny <= 1.0) set(im, x, y, c);
            }
        }
    }

    static boolean solid(BufferedImage im, int x, int y) {
        return x >= 0 && y >= 0 && x < im.getWidth() && y < im.getHeight() && (im.getRGB(x, y) >>> 24) >= 128;
    }

    /** Puts a 1px outline round every opaque shape (only on empty pixels, 4-neighbour). */
    static BufferedImage outline(BufferedImage src, int color) {
        int w = src.getWidth(), h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (solid(src, x, y)) {
                    out.setRGB(x, y, src.getRGB(x, y));
                } else if (solid(src, x - 1, y) || solid(src, x + 1, y) || solid(src, x, y - 1) || solid(src, x, y + 1)) {
                    out.setRGB(x, y, color);
                }
            }
        }
        return out;
    }

    /** A pixel ring made of square dots on a grid of {@code step} px (used for the mop / broom target glow and the rain ripples). */
    static void pixelRing(Graphics2D g, int cx, int cy, int rx, int ry, Color c, int step, boolean dashed, int phase) {
        g.setColor(c);
        int n = Math.max(12, (int) (Math.PI * (rx + ry) / step));
        int lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE, k = 0;
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            int x = cx + (int) Math.round(Math.cos(a) * rx / step) * step;
            int y = cy + (int) Math.round(Math.sin(a) * ry / step) * step;
            if (x == lastX && y == lastY) continue;
            lastX = x;
            lastY = y;
            k++;
            if (dashed && ((k + phase) / 2) % 2 == 0) continue;
            g.fillRect(x - step / 2, y - step / 2, step, step);
        }
    }

    private static boolean inAt(boolean[][] in, int j, int i) {
        return j >= 0 && i >= 0 && j < in.length && i < in[0].length && in[j][i];
    }

    // ---------- PUDDLES ----------
    private static final Map<Long, BufferedImage> PUDDLES = new HashMap<>();
    // ---------- leaves ----------
    private static final Map<Long, BufferedImage> LEAVES = new HashMap<>();
    /** Leaf shapes in 4 turns (0 = flat, 1 = leaning "\\", 2 = upright, 3 = leaning "/"). B body, L light tip, D stem / dark edge. */
    private static final String[][] LEAF_SHAPES = {
            {".LBB.", "DBBBB", ".BBD."},
            {"LB..", "BBB.", ".BBB", "...D"},
            {".L.", "BBB", "BBB", ".B.", ".D."},
            {"..LB", ".BBB", "BBB.", "D..."}};

    private static int shade(Color c, double k) {
        return rgb(Math.min(255, (int) (c.getRed() * k)), Math.min(255, (int) (c.getGreen() * k)), Math.min(255, (int) (c.getBlue() * k)));
    }

    /** A pixel-art leaf (hard edges, flat shades, 1px dark outline) drawn at 2x2 screen pixels per art pixel. turn = 0..3. */
    static BufferedImage leaf(Color c, int turn) {
        turn = ((turn % 4) + 4) % 4;
        long key = ((long) c.getRGB() << 3) ^ turn;
        BufferedImage cached = LEAVES.get(key);
        if (cached != null) return cached;
        String[] rows = LEAF_SHAPES[turn];
        int w = 0;
        for (String r : rows) w = Math.max(w, r.length());
        BufferedImage small = new BufferedImage(w + 2, rows.length + 2, BufferedImage.TYPE_INT_ARGB);
        int body = rgb(c.getRed(), c.getGreen(), c.getBlue()), light = shade(c, 1.28), dark = shade(c, 0.62);
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                char ch = rows[y].charAt(x);
                if (ch == '.') continue;
                small.setRGB(x + 1, y + 1, ch == 'L' ? light : ch == 'D' ? dark : body);
            }
        }
        small = outline(small, OUT);
        BufferedImage big = new BufferedImage(small.getWidth() * 2, small.getHeight() * 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < small.getHeight(); y++) {
            for (int x = 0; x < small.getWidth(); x++) {
                int px = small.getRGB(x, y);
                if ((px >>> 24) != 0) rect(big, x * 2, y * 2, 2, 2, px);
            }
        }
        if (LEAVES.size() > 200) LEAVES.clear();
        LEAVES.put(key, big);
        return big;
    }

    static final int PUDDLE_PX = 2;                      // one art pixel = 2x2 screen pixels: chunky, like the lamp posts and signs

    /** A rain puddle sprite wA x hA art pixels big (drawn at PUDDLE_PX scale). Irregular blob, dark rim, 2 blues, dithered shine. */
    static BufferedImage puddle(int wA, int hA, float seed) {
        wA = Math.max(3, wA);
        hA = Math.max(2, hA);
        long key = ((long) Float.floatToIntBits(seed) << 24) ^ ((long) wA << 12) ^ hA;
        BufferedImage cached = PUDDLES.get(key);
        if (cached != null) return cached;
        if (PUDDLES.size() > 400) PUDDLES.clear();

        Random rnd = new Random(Float.floatToIntBits(seed) * 7919L + 13);
        double p1 = rnd.nextDouble() * 6.28, p2 = rnd.nextDouble() * 6.28, p3 = rnd.nextDouble() * 6.28;
        boolean[][] in = new boolean[hA + 2][wA + 2];       // 1 cell of margin all round
        for (int j = 0; j < hA; j++) {
            for (int i = 0; i < wA; i++) {
                double nx = (i + 0.5 - wA / 2.0) / (wA / 2.0), ny = (j + 0.5 - hA / 2.0) / (hA / 2.0);
                double ang = Math.atan2(ny, nx);
                double r = 0.90 + 0.10 * Math.sin(3 * ang + p1) + 0.06 * Math.sin(5 * ang + p2) + 0.04 * Math.sin(2 * ang + p3);
                in[j + 1][i + 1] = nx * nx + ny * ny <= r * r;
            }
        }
        int RIM = rgba(30, 54, 90, 185), SHADE = rgba(58, 94, 142, 165), BODY = rgba(96, 146, 198, 150);
        int BODY_LIGHT = rgba(126, 174, 218, 150), DEEP = rgba(74, 122, 176, 158);
        int SHINE = rgba(224, 240, 255, 200), SPARK = rgba(245, 250, 255, 225);
        BufferedImage small = new BufferedImage(wA, hA, BufferedImage.TYPE_INT_ARGB);
        for (int j = 0; j < hA; j++) {
            for (int i = 0; i < wA; i++) {
                if (!in[j + 1][i + 1]) continue;
                boolean edge = !in[j][i + 1] || !in[j + 2][i + 1] || !in[j + 1][i] || !in[j + 1][i + 2];
                int c;
                if (edge) {
                    c = RIM;
                } else {
                    boolean nearEdge = !inAt(in, j - 1, i + 1) || !inAt(in, j + 3, i + 1) || !inAt(in, j + 1, i - 1) || !inAt(in, j + 1, i + 3);
                    double ny = (j + 0.5 - hA / 2.0) / (hA / 2.0);
                    if (nearEdge && ny > -0.2) c = SHADE;                 // darker lower rim: depth
                    else if (ny > 0.35) c = DEEP;
                    else if (ny < -0.15 && ((i + j) & 1) == 0) c = BODY_LIGHT;  // dithered light on the top half
                    else c = BODY;
                }
                small.setRGB(i, j, c);
            }
        }
        // shine streak + a couple of sparkles
        int sy = Math.max(1, (int) (hA * 0.30));
        int sx0 = Math.max(1, (int) (wA * 0.20)), sx1 = Math.max(sx0 + 1, (int) (wA * 0.20) + Math.max(2, wA / 5));
        for (int i = sx0; i <= sx1; i++) if (solid(small, i, sy) && small.getRGB(i, sy) != RIM) small.setRGB(i, sy, SHINE);
        if (hA >= 6 && solid(small, sx0 + 1, sy + 1)) small.setRGB(sx0 + 1, sy + 1, SHINE);
        for (int k = 0; k < 2; k++) {
            int x = 1 + rnd.nextInt(Math.max(1, wA - 2)), y = 1 + rnd.nextInt(Math.max(1, hA - 2));
            if (solid(small, x, y) && small.getRGB(x, y) != RIM) small.setRGB(x, y, SPARK);
        }
        BufferedImage big = new BufferedImage(wA * PUDDLE_PX, hA * PUDDLE_PX, BufferedImage.TYPE_INT_ARGB);
        for (int j = 0; j < hA; j++) for (int i = 0; i < wA; i++) rect(big, i * PUDDLE_PX, j * PUDDLE_PX, PUDDLE_PX, PUDDLE_PX, small.getRGB(i, j));
        PUDDLES.put(key, big);
        return big;
    }

    // ---------- MOP + BROOM ----------
    /** A sprite and where its anchor (the tool's head / hand point) sits inside it. */
    static final class Sprite {
        final BufferedImage img;
        final int offX, offY;                // top-left of img relative to the anchor
        Sprite(BufferedImage img, int offX, int offY) { this.img = img; this.offX = offX; this.offY = offY; }
    }

    private static final Map<Integer, Sprite> TOOLS = new HashMap<>();
    private static final int SRC_W = 40, SRC_H = 72, SRC_AX = 20, SRC_AY = 54;
    private static final int DST_W = 110, DST_H = 110, DST_AX = 55, DST_AY = 75;

    /** The tool drawn upright (handle going up from the anchor), flat colours only, no outline yet. tool: 1 = mop, 2 = broom. */
    private static BufferedImage toolUpright(int tool) {
        BufferedImage im = new BufferedImage(SRC_W, SRC_H, BufferedImage.TYPE_INT_ARGB);
        final int ax = SRC_AX, ay = SRC_AY;
        // wooden handle: 2px core (light | dark) + grain; the outline pass makes it 4px wide
        int wl = rgb(168, 136, 96), wd = rgb(112, 84, 56), wg = rgb(86, 62, 42);
        for (int y = -42; y <= -3; y++) {
            set(im, ax - 1, ay + y, y < -38 ? rgb(190, 158, 114) : wl);
            set(im, ax, ay + y, wd);
        }
        set(im, ax, ay - 31, wg); set(im, ax, ay - 30, wg);
        set(im, ax - 1, ay - 22, rgb(138, 108, 74)); set(im, ax - 1, ay - 21, rgb(138, 108, 74));
        set(im, ax, ay - 14, wg);
        set(im, ax - 1, ay - 38, rgb(94, 68, 46));                       // a knot near the top
        if (tool == 1) {
            // steel clamp with rivets
            rect(im, ax - 5, ay - 10, 10, 6, rgb(132, 140, 146));
            rect(im, ax - 5, ay - 10, 10, 1, rgb(190, 198, 202));
            rect(im, ax - 5, ay - 5, 10, 1, rgb(86, 92, 98));
            set(im, ax - 3, ay - 8, rgb(70, 76, 82));
            set(im, ax + 2, ay - 8, rgb(70, 76, 82));
            set(im, ax - 4, ay - 9, rgb(214, 220, 222));
            // string head: uneven, slightly tangled strands with a damp, darker tip
            int[] lens = {9, 10, 10, 12, 11, 12, 11, 12, 10, 11, 10, 10, 8};
            int light = rgb(214, 214, 204), mid = rgb(176, 178, 170), shade = rgb(138, 142, 138);
            int damp = rgb(112, 124, 128), damp2 = rgb(92, 104, 110);
            for (int i = 0; i < lens.length; i++) {
                int bend = (i % 3 == 0) ? 1 : (i % 3 == 1 ? 0 : -1);
                for (int k = 0; k < lens[i]; k++) {
                    int x = ax - 6 + i + (k > lens[i] / 2 ? bend : 0);
                    int c = (i % 2 == 0) ? mid : light;
                    if (i % 4 == 3 && k > 1) c = shade;                  // dark gap between clumps
                    if (k >= lens[i] - 3) c = (i % 2 == 0) ? damp : damp2;
                    set(im, x, ay - 4 + k, c);
                }
            }
            for (int x = ax - 6; x <= ax + 6; x++) set(im, x, ay - 4, shade);   // band under the clamp
        } else {
            // wire-wrapped ferrule
            rect(im, ax - 3, ay - 12, 7, 6, rgb(112, 116, 120));
            rect(im, ax - 3, ay - 12, 7, 1, rgb(176, 182, 186));
            rect(im, ax - 3, ay - 7, 7, 1, rgb(72, 76, 82));
            set(im, ax + 1, ay - 9, rgb(160, 166, 170));
            set(im, ax - 2, ay - 10, rgb(150, 156, 160));
            // straw bundle: narrow at the binding, spreading to a ragged cut
            int lightS = rgb(230, 200, 124), midS = rgb(196, 160, 82), darkS = rgb(148, 112, 54);
            for (int y = -6; y <= 13; y++) {
                int hw = 3 + (y + 6) * 6 / 17;
                for (int x = -hw; x <= hw; x++) {
                    int endY = 10 + Math.floorMod(x * 7 + 3, 4);          // ragged bottom edge
                    if (y > endY) continue;
                    int c;
                    switch (Math.floorMod(x + 40, 3)) {
                        case 0: c = lightS; break;
                        case 1: c = midS; break;
                        default: c = darkS; break;
                    }
                    if (x > hw / 2 + 1 && c == lightS) c = midS;           // right side in shade
                    if (x < -hw / 2 - 1 && c == darkS) c = midS;           // left side catches the light
                    set(im, ax + x, ay + y, c);
                }
            }
            for (int x = -6; x <= 6; x++) {                                // second wire, half-way down
                int hw = 3 + (1 + 6) * 6 / 17;
                if (Math.abs(x) <= hw) set(im, ax + x, ay + 1, x % 2 == 0 ? rgb(112, 116, 120) : rgb(160, 166, 170));
            }
            set(im, ax + 6, ay + 8, midS); set(im, ax - 7, ay + 12, midS);  // stray straws
            set(im, ax + 9, ay + 11, darkS); set(im, ax - 9, ay + 9, darkS);
        }
        return im;
    }

    /** Tool sprite tilted by {@code angle} radians (clockwise), rotated in pixel space (nearest neighbour) and outlined afterwards, so every edge stays crisp. */
    static Sprite tool(int tool, double angle) {
        int step = (int) Math.round(angle / 0.06);
        int key = tool * 1000 + step;
        Sprite cached = TOOLS.get(key);
        if (cached != null) return cached;
        BufferedImage src = toolUpright(tool);
        double a = step * 0.06, cos = Math.cos(a), sin = Math.sin(a);
        BufferedImage dst = new BufferedImage(DST_W, DST_H, BufferedImage.TYPE_INT_ARGB);
        for (int dy = 0; dy < DST_H; dy++) {
            for (int dx = 0; dx < DST_W; dx++) {
                double rx = dx + 0.5 - DST_AX, ry = dy + 0.5 - DST_AY;
                int sx = (int) Math.floor(rx * cos + ry * sin + SRC_AX);
                int sy = (int) Math.floor(-rx * sin + ry * cos + SRC_AY);
                if (sx < 0 || sy < 0 || sx >= SRC_W || sy >= SRC_H) continue;
                int c = src.getRGB(sx, sy);
                if ((c >>> 24) != 0) dst.setRGB(dx, dy, c);
            }
        }
        dst = outline(dst, OUT);
        Sprite s = trim(dst, DST_AX, DST_AY);
        TOOLS.put(key, s);
        return s;
    }

    private static Sprite trim(BufferedImage im, int ax, int ay) {
        int minX = im.getWidth(), minY = im.getHeight(), maxX = -1, maxY = -1;
        for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < im.getWidth(); x++) {
            if ((im.getRGB(x, y) >>> 24) != 0) { minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y); }
        }
        if (maxX < 0) return new Sprite(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), 0, 0);
        BufferedImage out = im.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
        BufferedImage copy = new BufferedImage(out.getWidth(), out.getHeight(), BufferedImage.TYPE_INT_ARGB);
        copy.getGraphics().drawImage(out, 0, 0, null);
        return new Sprite(copy, minX - ax, minY - ay);
    }

    /** Draws the mop (1) or broom (2) with its head at (x, y), handle tilted by angle. */
    static void drawTool(Graphics2D g, int tool, double angle, int x, int y) {
        Sprite s = tool(tool, angle);
        g.drawImage(s.img, x + s.offX, y + s.offY, null);
    }

    // ---------- TOOL STANDS (water bucket for the mop, wooden rack for the broom) ----------
    private static final Map<Integer, Sprite> STANDS = new HashMap<>();

    /** i == 0: the mop bucket, otherwise the broom rack. Anchor = the stand's ground point (x, y) used by the game. */
    static Sprite stand(int i) {
        Sprite cached = STANDS.get(i);
        if (cached != null) return cached;
        BufferedImage im = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
        int ax = 20, ay = 30;                                   // ground point
        if (i == 0) {
            int metal = rgb(118, 128, 134), light = rgb(166, 176, 180), shade = rgb(80, 88, 94), band = rgb(94, 102, 108);
            for (int y = -16; y <= 0; y++) {                    // tapered body
                int hw = 10 - (y + 16) * 3 / 16;
                for (int x = -hw; x <= hw; x++) {
                    int c = metal;
                    if (x <= -hw + 2) c = light;
                    else if (x >= hw - 2) c = shade;
                    if (y == -8 || y == -7) c = (x <= -hw + 2) ? rgb(140, 150, 156) : (x >= hw - 2 ? rgb(66, 72, 78) : band);
                    set(im, ax + x, ay + y, c);
                }
            }
            for (int x = -7; x <= 7; x += 2) set(im, ax + x, ay - 4, x < 0 ? rgb(134, 144, 150) : rgb(102, 110, 116));  // dented texture
            ellipse(im, ax, ay - 16, 11, 4, rgb(176, 184, 188));            // rim
            ellipse(im, ax, ay - 16, 9, 3, rgb(52, 72, 88));                 // dark water
            rect(im, ax - 5, ay - 17, 3, 1, rgb(112, 152, 184));            // water glint
            set(im, ax + 3, ay - 15, rgb(84, 118, 148));
            set(im, ax - 12, ay - 16, rgb(132, 140, 146)); set(im, ax + 11, ay - 16, rgb(132, 140, 146));   // bail ears
        } else {
            int wl = rgb(150, 116, 78), wm = rgb(120, 90, 60), wd = rgb(88, 64, 44), steel = rgb(128, 134, 140);
            rect(im, ax - 12, ay - 4, 24, 4, wm);                              // base plank
            rect(im, ax - 12, ay - 4, 24, 1, wl);
            rect(im, ax - 12, ay - 1, 24, 1, wd);
            for (int x = -9; x <= 9; x += 6) set(im, ax + x, ay - 2, wd);        // grain
            rect(im, ax - 10, ay - 14, 3, 11, wm);                              // left post
            rect(im, ax - 10, ay - 14, 1, 11, wl);
            rect(im, ax + 7, ay - 14, 3, 11, wm);                               // right post
            rect(im, ax + 7, ay - 14, 1, 11, wl);
            rect(im, ax + 9, ay - 14, 1, 11, wd);
            rect(im, ax - 10, ay - 11, 20, 2, wm);                              // cross bar
            rect(im, ax - 10, ay - 11, 20, 1, wl);
            set(im, ax - 9, ay - 10, steel); set(im, ax + 8, ay - 10, steel);    // brackets
            set(im, ax - 9, ay - 3, steel); set(im, ax + 8, ay - 3, steel);
        }
        im = outline(im, OUT);
        Sprite s = new Sprite(im, -ax, -ay);
        STANDS.put(i, s);
        return s;
    }

    /** Blocky ground shadow (stacked rects instead of a smooth oval). */
    static void blockShadow(Graphics2D g, int x, int y, int halfW) {
        g.setColor(new Color(5, 10, 16, 72));
        g.fillRect(x - halfW + 3, y - 3, (halfW - 3) * 2, 1);
        g.fillRect(x - halfW + 1, y - 2, (halfW - 1) * 2, 2);
        g.fillRect(x - halfW, y, halfW * 2, 2);
        g.fillRect(x - halfW + 2, y + 2, (halfW - 2) * 2, 2);
    }

    // ---------- CANTEEN CHAIR ----------
    private static final Map<Integer, BufferedImage> CHAIRS = new HashMap<>();

    /**
     * One canteen chair, 28 x 40 px: slatted backrest, stitched cushion with a trim in the ward colour, legs and a floor shadow.
     * Place it at (cx - 14, CANTEEN_TABLE_Y - 37).
     */
    static BufferedImage chair(Color accent) {
        int key = accent.getRGB();
        BufferedImage cached = CHAIRS.get(key);
        if (cached != null) return cached;
        BufferedImage im = new BufferedImage(28, 40, BufferedImage.TYPE_INT_ARGB);
        int frame = rgb(40, 56, 70), frameHi = rgb(76, 98, 114), slatA = rgb(62, 82, 98), slatB = rgb(52, 70, 86), gap = rgb(30, 44, 56);
        int rail = rgb(98, 122, 138), railHi = rgb(134, 158, 174);
        // backrest (rows 1..21)
        rect(im, 2, 1, 24, 21, frame);
        rect(im, 2, 1, 24, 3, rail);                                   // top rail
        rect(im, 2, 1, 24, 1, railHi);
        rect(im, 2, 3, 24, 1, rgb(70, 92, 108));
        for (int x = 5; x <= 22; x++) {                               // slats
            int m = (x - 5) % 4;
            int c = m < 2 ? slatA : (m == 2 ? slatB : gap);
            rect(im, x, 4, 1, 15, c);
            if (m == 0) set(im, x, 4, rgb(80, 102, 118));                // slat top catches the light
        }
        rect(im, 2, 4, 1, 15, frameHi);                               // left upright highlight
        rect(im, 3, 4, 2, 15, frame);
        rect(im, 23, 4, 3, 15, rgb(30, 42, 54));                      // right upright in shade
        rect(im, 2, 19, 24, 3, frame);                                // bottom rail
        rect(im, 2, 19, 24, 1, rgb(60, 80, 96));
        set(im, 2, 1, 0); set(im, 25, 1, 0); set(im, 2, 2, 0); set(im, 25, 2, 0);   // rounded top corners
        // gap between back and seat
        rect(im, 3, 22, 22, 1, rgb(14, 22, 30));
        // seat cushion (rows 23..31)
        rect(im, 4, 23, 20, 9, rgb(70, 92, 108));
        rect(im, 4, 23, 20, 1, rgb(160, 186, 202));                   // lit edge
        rect(im, 4, 24, 20, 1, rgb(124, 150, 166));
        rect(im, 4, 30, 20, 2, rgb(46, 62, 76));                      // shaded front
        for (int x = 5; x < 23; x += 2) set(im, x, 28, accent.getRGB() | 0xFF000000);   // stitched trim in the ward colour
        rect(im, 4, 25, 1, 5, rgb(96, 122, 138));
        rect(im, 23, 25, 1, 5, rgb(54, 72, 88));
        set(im, 4, 23, 0); set(im, 23, 23, 0); set(im, 4, 31, 0); set(im, 23, 31, 0);   // rounded seat corners
        // legs (rows 32..35)
        rect(im, 5, 32, 2, 4, rgb(34, 46, 58));
        rect(im, 21, 32, 2, 4, rgb(34, 46, 58));
        set(im, 5, 32, rgb(78, 100, 116)); set(im, 21, 32, rgb(78, 100, 116));
        rect(im, 4, 35, 4, 1, rgb(20, 28, 36)); rect(im, 20, 35, 4, 1, rgb(20, 28, 36));  // feet
        im = outline(im, OUT_COOL);
        for (int x = 3; x <= 24; x++) {                               // dithered floor shadow
            for (int y = 36; y <= 37; y++) if (((x + y) & 1) == 0 && !solid(im, x, y)) im.setRGB(x, y, rgba(0, 0, 0, 70));
        }
        CHAIRS.put(key, im);
        return im;
    }
}
