package com.kotomate.test;

import com.kotomate.core.nav.Coord;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.DigitTemplateCoordReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoordReaderTest {
    /** A 5x7 digit font, like the game's coordinate text (white on dark, 1 px gap between digits). */
    static final String[][] FONT = {
            {".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."},
            {"..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."},
            {".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"},
            {"####.", "....#", "....#", ".###.", "....#", "....#", "####."},
            {"...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."},
            {"#####", "#....", "####.", "....#", "....#", "#...#", ".###."},
            {"..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###."},
            {"#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."},
            {".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."},
            {".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##.."},
    };
    static final String[] LETTER_K = {"#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"};
    static final String[] COMMA = {"##", "##", ".#"};

    static final class Canvas {
        final int w, h;
        final byte[] px;

        Canvas(int w, int h, int bg) {
            this.w = w;
            this.h = h;
            px = new byte[w * h * 3];
            java.util.Arrays.fill(px, (byte) bg);
        }

        int draw(String[] glyph, int x, int y) {
            for (int r = 0; r < glyph.length; r++) {
                for (int c = 0; c < glyph[r].length(); c++) {
                    if (glyph[r].charAt(c) != '#') continue;
                    int o = ((y + r) * w + x + c) * 3;
                    px[o] = px[o + 1] = px[o + 2] = (byte) 235;
                }
            }
            return x + glyph[0].length() + 1;
        }

        int text(String s, int x, int y) {
            for (char ch : s.toCharArray()) {
                if (ch == ' ') x += 4;
                else if (ch == ',') x = draw(COMMA, x, y + 5) + 1;
                else if (ch == 'K') x = draw(LETTER_K, x, y);
                else x = draw(FONT[ch - '0'], x, y);
            }
            return x;
        }

        CapturedFrame frame() {
            return new CapturedFrame(w, h, 0, px);
        }
    }

    static Map<Integer, CapturedFrame> templates() {
        Map<Integer, CapturedFrame> t = new HashMap<>();
        for (int d = 0; d <= 9; d++) {
            Canvas c = new Canvas(9, 11, 20);
            c.draw(FONT[d], 2, 2);
            t.put(d, c.frame());
        }
        return t;
    }

    static CapturedFrame line(String text) {
        Canvas c = new Canvas(110, 16, 30);
        c.text(text, 3, 3);
        return c.frame();
    }

    @Test
    void readsBothNumbersSeparatedByAComma() {
        var reader = new DigitTemplateCoordReader(templates());
        assertEquals(Optional.of(new Coord(637, 105)), reader.read(line("637, 105")));
        assertEquals(Optional.of(new Coord(637, 104)), reader.read(line("637, 104")));
        assertEquals(Optional.of(new Coord(8, 1999)), reader.read(line("8,1999")));
    }

    @Test
    void tellsFourFromFive() {
        var reader = new DigitTemplateCoordReader(templates());
        assertEquals(Optional.of(new Coord(45, 54)), reader.read(line("45, 54")));
    }

    @Test
    void aWideGapSeparatesNumbersWithoutAComma() {
        var reader = new DigitTemplateCoordReader(templates());
        assertEquals(Optional.of(new Coord(12, 34)), reader.read(line("12 34")));
    }

    @Test
    void skipsAZoneNameInFront() {
        var reader = new DigitTemplateCoordReader(templates());
        assertEquals(Optional.of(new Coord(637, 105)), reader.read(line("K 637, 105")));
    }

    @Test
    void ignoresDimOutlinePixelsAndBrightNoiseIsTolerated() {
        CapturedFrame f = line("637, 105");
        byte[] px = f.pixels().clone();
        // A mid-grey outline pixel next to a digit and one flipped dark pixel inside a digit.
        int o = (3 * f.width() + 2) * 3;
        px[o] = px[o + 1] = px[o + 2] = (byte) 120;
        int p = (6 * f.width() + 5) * 3;
        px[p] = px[p + 1] = px[p + 2] = (byte) 30;
        var reader = new DigitTemplateCoordReader(templates());
        assertEquals(Optional.of(new Coord(637, 105)), reader.read(new CapturedFrame(f.width(), f.height(), 0, px)));
    }

    @Test
    void unreadableWhenThereIsOnlyOneNumberOrNoInk() {
        var reader = new DigitTemplateCoordReader(templates());
        assertTrue(reader.read(line("637")).isEmpty());
        assertTrue(reader.read(new Canvas(40, 10, 10).frame()).isEmpty());
        assertTrue(reader.read(null).isEmpty());
    }

    @Test
    void ignoresBrightSceneryBelowTheText() {
        Canvas c = new Canvas(110, 22, 30);
        c.text("637, 105", 3, 3);
        for (int y = 14; y < 22; y++) { // a band of bright sky under the outline row
            for (int x = 0; x < c.w; x++) {
                int o = (y * c.w + x) * 3;
                c.px[o] = (byte) 120;
                c.px[o + 1] = (byte) 230;
                c.px[o + 2] = (byte) 240;
            }
        }
        assertEquals(Optional.of(new Coord(637, 105)), new DigitTemplateCoordReader(templates()).read(c.frame()));
    }

    @Test
    void aTemplateCutTooWideKeepsOnlyItsOwnDigit() {
        Map<Integer, CapturedFrame> t = templates();
        Canvas wide = new Canvas(13, 11, 20);
        wide.draw(new String[]{"#", "#", "#", "#", "#", "#", "#"}, 0, 2); // sliver of the neighbour
        wide.draw(FONT[3], 2, 2);
        t.put(3, wide.frame());
        assertEquals(Optional.of(new Coord(33, 3)), new DigitTemplateCoordReader(t).read(line("33, 3")));
    }

    @Test
    void tightTemplatesKeepAFullTopBar() {
        // Templates cut with one pixel of margin: the top bar of "7" and "5" fills most of the row.
        Map<Integer, CapturedFrame> t = new HashMap<>();
        for (int d = 0; d <= 9; d++) {
            Canvas c = new Canvas(7, 11, 20);
            c.draw(FONT[d], 1, 2);
            t.put(d, c.frame());
        }
        assertEquals(Optional.of(new Coord(757, 72)), new DigitTemplateCoordReader(t).read(line("757, 72")));
    }

    @Test
    void needsAllTenTemplates() {
        Map<Integer, CapturedFrame> t = templates();
        t.remove(7);
        assertThrows(IllegalArgumentException.class, () -> new DigitTemplateCoordReader(t));
    }

    @Test
    void loadsTemplatesFromAFolder(@TempDir Path dir) throws Exception {
        for (var e : templates().entrySet()) {
            CapturedFrame f = e.getValue();
            BufferedImage img = new BufferedImage(f.width(), f.height(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < f.height(); y++) {
                for (int x = 0; x < f.width(); x++) {
                    img.setRGB(x, y, (f.red(x, y) << 16) | (f.green(x, y) << 8) | f.blue(x, y));
                }
            }
            javax.imageio.ImageIO.write(img, "png", dir.resolve(e.getKey() + ".png").toFile());
        }
        var reader = DigitTemplateCoordReader.fromFolder(dir);
        assertEquals(Optional.of(new Coord(637, 105)), reader.read(line("637, 105")));
    }
}
