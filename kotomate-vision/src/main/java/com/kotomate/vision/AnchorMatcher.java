package com.kotomate.vision;

public final class AnchorMatcher {

    public record AnchorStats(String name, int x, int y, int width, int height,
                               double meanHue, double meanSaturation, double meanValue, int pixelCount) {
    }

    private final String name;
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final double expectedMeanValue;
    private final double tolerance;
    private final HsvAnalyzer hsvAnalyzer;

    public AnchorMatcher(String name, int x, int y, int width, int height,
                         double expectedMeanValue, double tolerance) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("region must be > 0");
        if (tolerance < 0.0) throw new IllegalArgumentException("tolerance must be >= 0");
        this.name = name;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.expectedMeanValue = expectedMeanValue;
        this.tolerance = tolerance;
        this.hsvAnalyzer = new HsvAnalyzer();
    }

    public AnchorStats stats(CapturedFrame frame) {
        HsvAnalyzer.HsvStats stats = hsvAnalyzer.analyze(frame, x, y, width, height);
        return new AnchorStats(name, x, y, width, height,
                stats.meanHue(), stats.meanSaturation(), stats.meanValue(), stats.pixelCount());
    }

    public boolean matches(CapturedFrame frame) {
        AnchorStats stats = stats(frame);
        if (stats.pixelCount() == 0) return false;
        return Math.abs(stats.meanValue() - expectedMeanValue) <= tolerance;
    }

    public String name() {
        return name;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }
}
