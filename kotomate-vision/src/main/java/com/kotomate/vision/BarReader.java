package com.kotomate.vision;

public final class BarReader {

    private static final double MIN_FILL_SATURATION = 0.15;

    private final HsvAnalyzer hsvAnalyzer;

    public BarReader() {
        this(new HsvAnalyzer());
    }

    public BarReader(HsvAnalyzer hsvAnalyzer) {
        this.hsvAnalyzer = hsvAnalyzer;
    }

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
}
