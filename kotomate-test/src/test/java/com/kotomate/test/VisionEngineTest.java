package com.kotomate.test;

import com.kotomate.vision.AnchorMatcher;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VisionEngineTest {
    /** 10x10 frame: left half pure red (saturated), right half mid gray. */
    private static CapturedFrame frame() {
        int w = 10, h = 10;
        byte[] px = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int o = (y * w + x) * 3;
                if (x < 5) {
                    px[o] = (byte) 255;
                } else {
                    px[o] = px[o + 1] = px[o + 2] = (byte) 128;
                }
            }
        }
        return new CapturedFrame(w, h, 42L, px);
    }

    @Test
    void readsBarAndFiltersAnchors() {
        // red region: mean value 1.0 ; gray region: mean value ~0.502
        AnchorMatcher redAnchor = new AnchorMatcher("red", 0, 0, 5, 10, 1.0, 0.05);
        AnchorMatcher grayAnchor = new AnchorMatcher("gray", 5, 0, 5, 10, 128 / 255.0, 0.05);
        AnchorMatcher wrongValue = new AnchorMatcher("wrong", 5, 0, 5, 10, 1.0, 0.05);
        VisionEngine engine = new VisionEngine(List.of(redAnchor, grayAnchor, wrongValue), List.of());

        VisionResult r = engine.analyze(frame(), new VisionEngine.Region(0, 0, 10, 10), List.of());

        assertEquals(42L, r.frameTimestampMs());
        assertTrue(r.bar("hp").isPresent());
        assertEquals(0.5, r.bar("hp").getAsDouble(), 1e-9);
        assertTrue(r.bestMatch("anything").isEmpty());
        assertEquals(2, r.anchorHits().size());
        assertEquals("red", r.anchorHits().get(0).name());
        assertEquals("gray", r.anchorHits().get(1).name());
    }

    @Test
    void noBarRegionMeansNoBar() {
        VisionResult r = new VisionEngine().analyze(frame(), null, List.of());
        assertTrue(r.bar("hp").isEmpty());
        assertTrue(r.anchorHits().isEmpty());
    }

    @Test
    void nullFrameRejected() {
        assertThrows(IllegalArgumentException.class, () -> new VisionEngine().analyze(null, null, List.of()));
    }
}
