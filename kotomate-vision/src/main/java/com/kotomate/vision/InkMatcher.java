package com.kotomate.vision;

/**
 * Finds a small text image (such as a party member's name) inside an area, ignoring the text colour: both images are
 * reduced to "ink" (the brightest channel of each pixel) before template matching, so a name drawn white, yellow or
 * green still matches the same sample.
 */
public final class InkMatcher {

    /** Lowest normalised correlation accepted as the same name. */
    public static final double DEFAULT_THRESHOLD = 0.80;

    private InkMatcher() {
    }

    /** Best match of {@code sample} in {@code area} (area coordinates), or null below {@code threshold}. */
    public static TemplateMatcher.Match find(CapturedFrame area, CapturedFrame sample, double threshold) {
        if (area == null || sample == null) return null;
        if (sample.width() > area.width() || sample.height() > area.height()) return null;
        return new TemplateMatcher(threshold).match(ink(area), ink(sample), "ink");
    }

    /** Grey image whose level is the brightest channel of each pixel. */
    static CapturedFrame ink(CapturedFrame f) {
        byte[] src = f.pixels();
        byte[] out = new byte[src.length];
        for (int i = 0; i < src.length; i += 3) {
            int v = Math.max(src[i] & 0xFF, Math.max(src[i + 1] & 0xFF, src[i + 2] & 0xFF));
            out[i] = out[i + 1] = out[i + 2] = (byte) v;
        }
        return new CapturedFrame(f.width(), f.height(), f.timestampMs(), out);
    }
}
