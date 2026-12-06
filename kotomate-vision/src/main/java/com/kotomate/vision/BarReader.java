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

    /**
     * Column-based fill: a column counts as filled when >= 50% of its pixels match the spec's HSV filter. The fill
     * ends at the right-most filled column that is reachable from the left edge across gaps of at most
     * {@link #maxGap(int)} columns, so the white HP/MP numbers drawn on the bar do not cut the reading short. The same
     * tolerance applies at the left edge, so a selection a pixel or two wider than the bar does not read 0.
     */
    public double read(CapturedFrame frame, BarSpec spec) {
        int clampedX = Math.max(0, spec.x());
        int clampedY = Math.max(0, spec.y());
        int clampedW = Math.min(spec.width(), frame.width() - clampedX);
        int clampedH = Math.min(spec.height(), frame.height() - clampedY);
        if (clampedW <= 0 || clampedH <= 0) return 0.0;
        int maxGap = maxGap(clampedW);
        int filledUpTo = 0;
        int gap = 0;
        for (int i = 0; i < clampedW; i++) {
            int px = clampedX + i;
            int filledRows = 0;
            for (int py = clampedY; py < clampedY + clampedH; py++) {
                double[] hsv = hsvAnalyzer.hsvAt(frame, px, py);
                if (spec.contains(hsv[0], hsv[1], hsv[2])) filledRows++;
            }
            if (filledRows * 2 >= clampedH) {
                filledUpTo = i + 1;
                gap = 0;
            } else if (++gap > maxGap) {
                break; // also covers a selection that starts a few columns left of the bar
            }
        }
        return (double) filledUpTo / clampedW;
    }

    /** Largest run of unmatched columns bridged inside the fill: about 12% of the bar, at least 2 columns. */
    static int maxGap(int width) {
        return Math.max(2, width * 12 / 100);
    }
}
