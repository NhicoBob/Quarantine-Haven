package com.example.game;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * Tiny pixel-art icons for the HUD (one letter = one art pixel, drawn 2x2 on screen, auto-outlined).
 * Same hard-edged look as PixelArt: no anti-aliasing, flat colours, 1px dark outline.
 */
final class HudIcons {
    private HudIcons() {}

    static final int SCALE = 2;

    private static final Map<Character, Integer> PAL = new HashMap<>();
    static {
        c('k', 14, 20, 28);   c('w', 240, 244, 242); c('g', 176, 190, 198); c('G', 112, 128, 140); c('D', 64, 78, 90);
        c('r', 226, 84, 70);  c('R', 150, 48, 44);   c('o', 244, 153, 75);  c('O', 176, 102, 42);
        c('y', 246, 206, 96); c('Y', 190, 146, 50);  c('l', 132, 214, 165); c('n', 70, 150, 104);
        c('b', 110, 190, 236); c('B', 52, 110, 176); c('c', 176, 232, 244);
        c('p', 240, 200, 160); c('P', 190, 140, 100); c('t', 196, 150, 96); c('T', 122, 88, 54);
    }
    private static void c(char ch, int r, int g, int b) { PAL.put(ch, PixelArt.rgb(r, g, b)); }

    private static final Map<String, String[]> ART = new HashMap<>();
    private static void a(String name, String... rows) { ART.put(name, rows); }

    static {
        a("food",
                ".....T.nn.",
                ".....Tnn..",
                "..rrrrrrr.",
                ".rrwrrrrrr",
                "rrwrrrrrrR",
                "rrwrrrrrrR",
                "rrrrrrrrRR",
                "rrrrrrrrRR",
                ".rrrrrrRR.",
                "..rrrrRR..");
        a("water",
                "....c....",
                "...cbb...",
                "...cbb...",
                "..cbbbb..",
                ".cbbbbbB.",
                ".cbbbbbB.",
                "cbbbbbbbB",
                "cbbbbbbBB",
                ".bbbbbBB.",
                "..bbBBB..");
        a("medicine",
                "...GGGG...",
                ".wwwwwwwwG",
                "wwwwrrwwwG",
                "wwwwrrwwwG",
                "wwrrrrrrwG",
                "wwrrrrrrwG",
                "wwwwrrwwwG",
                "wwwwrrwwwG",
                ".GGGGGGGG.");
        a("materials",
                "tttttttttt",
                "tTttttttTt",
                "ttTttttTtt",
                "tttTttTttt",
                "ttttTTtttt",
                "tttTttTttt",
                "ttTttttTtt",
                "tTttttttTt",
                "tttttttttt");
        a("trash",
                "...GGG...",
                "GGGGGGGGG",
                ".GgGgGgG.",
                ".GgGgGgG.",
                ".GgGgGgG.",
                ".GgGgGgG.",
                ".GgGgGgG.",
                ".GGGGGGG.");
        a("person",
                "...pppp...",
                "..pppppp..",
                "..pppppp..",
                "...pppp...",
                ".bbbbbbbb.",
                "bbbbbbbbbB",
                "bbbbbbbbbB",
                "bbbbbbbbbB",
                "bbbbbbbbbB");
        a("heart",
                ".rrr...rrr.",
                "rrwrr.rrrrR",
                "rwrrrrrrrrR",
                "rrrrrrrrrrR",
                ".rrrrrrrrR.",
                "..rrrrrrR..",
                "...rrrrR...",
                "....rrR....",
                ".....R.....");
        a("skull",
                "..wwwwww..",
                ".wwwwwwww.",
                "wwwwwwwwww",
                "wwkkwwkkww",
                "wwkkwwkkww",
                "wwwwkkwwww",
                ".wwwwwwww.",
                "..wkwkwkw.",
                "..wkwkwkw.");
        a("star",
                ".....y.....",
                "....yyy....",
                "yyyyyyyyyyy",
                ".yyyyyyyyy.",
                "..yyyyyyy..",
                "..yyyyyyy..",
                ".yyyy.yyyy.",
                ".yyy...yyy.");
        a("coin",
                "..yyyyyy..",
                ".yyyyyyyy.",
                "yyyyYYyyyY",
                "yyywYYyyyY",
                "yyywYYyyyY",
                "yyyyYYyyyY",
                "yyyyYYyyYY",
                ".yyyyyyYY.",
                "..YYYYYY..");
        a("truck",
                "wwwwwwwwwo...",
                "wwwwwwwwwooo.",
                "wwwwwwwwwoobo",
                "wwgggwwwwoooo",
                "wwwwwwwwwoooo",
                "DDDDDDDDDDDDD",
                ".kkk....kkk..",
                ".kkk....kkk..");
        a("sun",
                ".....o.....",
                ".o..yyy..o.",
                "..yyyyyyy..",
                "..yyyyyyy..",
                "oyyyyyyyyyo",
                "..yyyyyyy..",
                "..yyyyyyy..",
                ".o..yyy..o.",
                ".....o.....");
        a("moon",
                "..yyyyy..",
                ".yyy.....",
                "yyy......",
                "yyy......",
                "yyy......",
                "yyyy.....",
                ".yyyyyyy.",
                "..yyyyyY.");
        a("rain",
                "...ggggg....",
                "..ggggggg...",
                ".gggggggggg.",
                "gggggggggggg",
                ".GGGGGGGGGG.",
                "..b..b..b...",
                ".b..b..b....",
                "..b..b..b...");
        a("bolt",
                "....yy.",
                "...yy..",
                "..yy...",
                ".yyyyy.",
                "...yy..",
                "..yy...",
                ".yy....");
        a("boltoff",
                "....rr.",
                "...rr..",
                "..rr...",
                ".rrrrr.",
                "...rr..",
                "..rr...",
                ".rr....");
        a("mask",
                "g.........g",
                "gbbbbbbbbbg",
                ".bcccccccb.",
                ".bbbbbbbbb.",
                ".bcccccccb.",
                ".bbbbbbbbb.");
        a("bed",
                "D...........",
                "Dwwbbbbbbbbb",
                "DwwbbbbbbbbB",
                "DDDDDDDDDDDD",
                "D..........D");
        a("therm",
                "..ww..",
                ".wggw.",
                ".wgrw.",
                ".wgrw.",
                ".wgrw.",
                "wwgrww",
                "wrrrrw",
                "wrrrrw",
                ".wrrw.");
        a("pin",
                ".rrrrr.",
                "rrrrrrr",
                "rrwwwrr",
                "rrwwwrr",
                "rrrrrrr",
                ".rrrrr.",
                "..rrr..",
                "...r...");
        a("hand",
                "....pp....",
                "....pp....",
                "....pp....",
                ".pp.pppppp",
                ".pppppppppP",
                ".pppppppppP",
                "..ppppppppP",
                "...pppppPP.");
        a("mop",
                "....T.....",
                "....T.....",
                "....T.....",
                "....T.....",
                "...GGGG...",
                ".wgwgwgww.",
                ".wgwgwgww.",
                ".gwgwgwgw.",
                ".g.g.g.g..");
        a("broom",
                "....T.....",
                "....T.....",
                "....T.....",
                "...GGG....",
                "..yyyyy...",
                ".yYyyyYy..",
                ".yyYyyyy..",
                ".yYyyyYy..");
        a("chat",
                ".wwwwwwww.",
                "wwwwwwwwww",
                "wwGwwGwwGw",
                "wwwwwwwwww",
                ".wwwwwwww.",
                "..ww......",
                "..w.......");
        a("bell",
                "....y....",
                "...yyy...",
                "..yyyyy..",
                "..yyyyy..",
                ".yyyyyyy.",
                ".yyyyyyy.",
                "yyyyyyyyy",
                ".........",
                "...YYY...");
        a("check",
                "......ll",
                ".....ll.",
                "l...ll..",
                "ll.ll...",
                ".lll....",
                "..l.....");
        a("clip",
                "...ggg...",
                ".ttttttt.",
                ".twwwwwt.",
                ".twGGGwt.",
                ".twwwwwt.",
                ".twGGGwt.",
                ".twwwwwt.",
                ".twGGGwt.",
                ".ttttttt.");
        a("mega",
                ".......oo..",
                ".....ooooo.",
                ".ggooooooo.",
                "gggooooooo.",
                "gggooooooo.",
                ".ggooooooo.",
                ".....ooooo.",
                ".......oo..");
        a("undo",
                "...g......",
                "..gg......",
                ".ggggggggg",
                "..gg.....g",
                "...g.....g",
                ".........g",
                "...ggggggg");
        a("plus",
                "...lll...",
                "...lll...",
                "...lll...",
                "lllllllll",
                "lllllllll",
                "lllllllll",
                "...lll...",
                "...lll...",
                "...lll...");
        a("hire",
                "..pppp.....",
                ".pppppp....",
                ".pppppp..l.",
                "..pppp..lll",
                ".bbbbbb..l.",
                "bbbbbbbb...",
                "bbbbbbbbB..",
                "bbbbbbbbB..");
        a("pause",
                "ww..ww",
                "ww..ww",
                "ww..ww",
                "ww..ww",
                "ww..ww",
                "ww..ww",
                "ww..ww");
        a("shelf",
                "DDDDDDDDDDD",
                "D.rr.yy.bbD",
                "D.rr.yy.bbD",
                "DDDDDDDDDDD",
                "D.ll.tt.ggD",
                "D.ll.tt.ggD",
                "DDDDDDDDDDD");
        a("win",
                "GGGGGGGGGG",
                "GbbbbbbbbG",
                "GwwwwwwwwG",
                "GwwwwwwwwG",
                "GwwwwwwwwG",
                "GGGGGGGGGG");
    }

    private static final Map<String, BufferedImage> CACHE = new HashMap<>();

    /** The icon drawn 2x2 per art pixel with a 1px outline, or a tiny blank if the name is unknown. */
    static BufferedImage get(String name) {
        BufferedImage cached = CACHE.get(name);
        if (cached != null) return cached;
        String[] rows = ART.get(name);
        if (rows == null) return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        int w = 0;
        for (String r : rows) w = Math.max(w, r.length());
        BufferedImage small = new BufferedImage(w + 2, rows.length + 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                Integer col = PAL.get(rows[y].charAt(x));
                if (col != null) small.setRGB(x + 1, y + 1, col);
            }
        }
        small = PixelArt.outline(small, PixelArt.OUT_COOL);
        BufferedImage big = new BufferedImage(small.getWidth() * SCALE, small.getHeight() * SCALE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < small.getHeight(); y++) {
            for (int x = 0; x < small.getWidth(); x++) {
                int p = small.getRGB(x, y);
                if ((p >>> 24) != 0) PixelArt.rect(big, x * SCALE, y * SCALE, SCALE, SCALE, p);
            }
        }
        CACHE.put(name, big);
        return big;
    }

    /** Draws an icon centred in a 26 x 26 cell whose top-left is (x, y). */
    static void draw(java.awt.Graphics2D g, String name, int x, int y) {
        BufferedImage im = get(name);
        g.drawImage(im, x + (26 - im.getWidth()) / 2, y + (26 - im.getHeight()) / 2, null);
    }
}
