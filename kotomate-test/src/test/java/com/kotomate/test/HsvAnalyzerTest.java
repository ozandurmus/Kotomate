package com.kotomate.test;

import com.kotomate.vision.HsvAnalyzer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HsvAnalyzerTest {
    private final HsvAnalyzer hsv = new HsvAnalyzer();

    @Test
    void pureRed() {
        assertArrayEquals(new double[]{0.0, 1.0, 1.0}, hsv.rgbToHsv(255, 0, 0), 1e-9);
    }

    @Test
    void pureGreen() {
        assertArrayEquals(new double[]{120.0, 1.0, 1.0}, hsv.rgbToHsv(0, 255, 0), 1e-9);
    }

    @Test
    void pureBlue() {
        assertArrayEquals(new double[]{240.0, 1.0, 1.0}, hsv.rgbToHsv(0, 0, 255), 1e-9);
    }

    @Test
    void grayHasZeroSaturationAndHue() {
        double[] g = hsv.rgbToHsv(128, 128, 128);
        assertEquals(0.0, g[0], 1e-9);
        assertEquals(0.0, g[1], 1e-9);
        assertEquals(128 / 255.0, g[2], 1e-9);
    }

    @Test
    void blackIsZero() {
        assertArrayEquals(new double[]{0.0, 0.0, 0.0}, hsv.rgbToHsv(0, 0, 0), 1e-9);
    }
}
