package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.NameplateInk;
import org.junit.jupiter.api.Test;

import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameplateInkTest {
    private static void put(byte[] px, int w, int x, int y, int r, int g, int b) {
        int o = (y * w + x) * 3;
        px[o] = (byte) r;
        px[o + 1] = (byte) g;
        px[o + 2] = (byte) b;
    }

    @Test
    void whiteAndOrangeNameTextCountsRedBarAndSkyDoNot() {
        int w = 10, h = 4;
        byte[] px = new byte[w * h * 3];
        for (int x = 0; x < w; x++) {
            put(px, w, x, 0, 100, 90, 160);   // purple sky
            put(px, w, x, 3, 195, 190, 230);  // light lavender sky
            put(px, w, x, 2, 200, 30, 30);    // red HP bar
        }
        put(px, w, 1, 1, 255, 255, 255);      // white letter
        put(px, w, 2, 1, 219, 127, 46);       // orange letter (Keilean)
        BitSet m = NameplateInk.mask(new CapturedFrame(w, h, 0, px), 0, 0, w, h);
        assertEquals(2, m.cardinality());
        assertTrue(m.get(1 * w + 1));
        assertTrue(m.get(1 * w + 2));
    }

    @Test
    void withoutARedHpBarThereIsNoTarget() {
        int w = 20, h = 3;
        byte[] px = new byte[w * h * 3];
        for (int x = 0; x < w; x++) put(px, w, x, 0, 255, 255, 255); // bright UI text, no target bar
        CapturedFrame noTarget = new CapturedFrame(w, h, 0, px);
        assertEquals(0, NameplateInk.targetMask(noTarget, 0, 0, w, h).cardinality());
        for (int x = 0; x < w; x++) put(px, w, x, 2, 200, 40, 40); // red HP bar
        CapturedFrame target = new CapturedFrame(w, h, 0, px);
        assertEquals(w, NameplateInk.targetMask(target, 0, 0, w, h).cardinality());
    }

    @Test
    void offFrameRegionIsEmpty() {
        byte[] px = new byte[4 * 4 * 3];
        assertEquals(0, NameplateInk.mask(new CapturedFrame(4, 4, 0, px), 10, 10, 5, 5).cardinality());
    }
}
