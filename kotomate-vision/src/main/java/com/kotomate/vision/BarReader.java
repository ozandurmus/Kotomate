package com.kotomate.vision;

import com.kotomate.core.config.BarSpec;

public final class BarReader {

    private static final double MIN_FILL_SATURATION = 0.15;

    private final HsvAnalyzer hsvAnalyzer;

    public BarReader() {
        this(new HsvAnalyzer());
    }

    public BarReader(HsvAnalyzer hsvAnalyzer) {
        this.hsvAnalyzer = hsvAnalyzer;
    }

    @Deprecated
    public double read(CapturedFrame frame, int x, int y, int width, int height) {
        int clampedX = Math.max(0, x);
        int clampedY = Math.max(0, y);
        int clampedW = Math.min(width, frame.width() - clampedX);
        int clampedH = Math.min(height, frame.height() - clampedY);
        if (clampedW <= 0 || clampedH <= 0) return 0.0;
        int total = clampedW * clampedH;
        int filled = 0;
        for (int py = clampedY; py < clampedY + clampedH; py++) {
            for (int px = clampedX; px < clampedX + clampedW; px++) {
                if (hsvAnalyzer.saturationAt(frame, px, py) >= MIN_FILL_SATURATION) filled++;
            }
        }
        return (double) filled / total;
    }

    /** Column-based fill: contiguous columns from the left where >= 50% of pixels match the spec's HSV filter. */
    public double read(CapturedFrame frame, BarSpec spec) {
        int clampedX = Math.max(0, spec.x());
        int clampedY = Math.max(0, spec.y());
        int clampedW = Math.min(spec.width(), frame.width() - clampedX);
        int clampedH = Math.min(spec.height(), frame.height() - clampedY);
        if (clampedW <= 0 || clampedH <= 0) return 0.0;
        int contiguousFilled = 0;
        for (int px = clampedX; px < clampedX + clampedW; px++) {
            int filledRows = 0;
            for (int py = clampedY; py < clampedY + clampedH; py++) {
                double[] hsv = hsvAnalyzer.hsvAt(frame, px, py);
                if (spec.contains(hsv[0], hsv[1], hsv[2])) filledRows++;
            }
            if (filledRows * 2 < clampedH) break;
            contiguousFilled++;
        }
        return (double) contiguousFilled / clampedW;
    }
}
