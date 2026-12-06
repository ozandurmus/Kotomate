package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.InkMatcher;
import com.kotomate.vision.TemplateMatcher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class InkMatcherTest {

    /** Draws a fake "name" (a fixed pseudo-random glyph pattern) in the given colour at (x, y). */
    private static void glyphs(byte[] px, int w, int x, int y, long seed, int r, int g, int b) {
        java.util.Random rnd = new java.util.Random(seed);
        for (int yy = 0; yy < 8; yy++) {
            for (int xx = 0; xx < 40; xx++) {
                if (!rnd.nextBoolean()) continue;
                int o = ((y + yy) * w + x + xx) * 3;
                px[o] = (byte) r;
                px[o + 1] = (byte) g;
                px[o + 2] = (byte) b;
            }
        }
    }

    private static CapturedFrame list(long firstSeed, long secondSeed, int r, int g, int b) {
        int w = 80, h = 60;
        byte[] px = new byte[w * h * 3];
        java.util.Arrays.fill(px, (byte) 20);
        glyphs(px, w, 10, 10, firstSeed, 230, 230, 230);
        glyphs(px, w, 10, 40, secondSeed, r, g, b);
        return new CapturedFrame(w, h, 0, px);
    }

    private static CapturedFrame cut(CapturedFrame f, int x, int y, int w, int h) {
        byte[] out = new byte[w * h * 3];
        for (int row = 0; row < h; row++) {
            System.arraycopy(f.pixels(), ((y + row) * f.width() + x) * 3, out, row * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, 0, out);
    }

    @Test
    void findsNameAfterPartyOrderAndColourChange() {
        // Sample taken while "Ali" (seed 2) was second and drawn white...
        CapturedFrame before = list(1, 2, 230, 230, 230);
        CapturedFrame sample = cut(before, 8, 38, 44, 12);
        // ...now Ali is first and drawn green (e.g. party leader).
        int w = 80, h = 60;
        byte[] px = new byte[w * h * 3];
        java.util.Arrays.fill(px, (byte) 20);
        glyphs(px, w, 10, 10, 2, 40, 220, 60);
        glyphs(px, w, 10, 40, 1, 230, 230, 230);
        TemplateMatcher.Match m = InkMatcher.find(new CapturedFrame(w, h, 0, px), sample, InkMatcher.DEFAULT_THRESHOLD);
        assertNotNull(m);
        assertEquals(8, m.x());
        assertEquals(8, m.y());
    }

    @Test
    void otherNamesDoNotMatch() {
        CapturedFrame sample = cut(list(1, 2, 230, 230, 230), 8, 38, 44, 12);
        assertNull(InkMatcher.find(list(3, 4, 230, 230, 230), sample, InkMatcher.DEFAULT_THRESHOLD));
    }
}
