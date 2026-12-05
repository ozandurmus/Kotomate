package com.kotomate.vision;

/**
 * Small square probes around a screen point: the share of red-tinted pixels (broken item overlay) and the
 * similarity of a slot to a learned empty-slot sample. Pure Java, no native memory.
 */
public final class SlotProbe {
    private static final HsvAnalyzer HSV = new HsvAnalyzer();

    private SlotProbe() {
    }

    /**
     * Share (0..1) of pixels in the {@code size}x{@code size} box centred on (cx, cy) that are red: hue 0-30 or
     * 320-360 degrees, saturation >= 0.2, value >= 0.16 (the broken-item tint range used by SEGE-MACRO).
     * Returns 0 when the box is entirely off-frame.
     */
    public static double redRatio(CapturedFrame frame, int cx, int cy, int size) {
        if (frame == null || size <= 0) return 0.0;
        int x0 = Math.max(0, cx - size / 2);
        int y0 = Math.max(0, cy - size / 2);
        int x1 = Math.min(frame.width(), cx - size / 2 + size);
        int y1 = Math.min(frame.height(), cy - size / 2 + size);
        int total = 0;
        int red = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                double[] hsv = HSV.rgbToHsv(frame.red(x, y), frame.green(x, y), frame.blue(x, y));
                total++;
                if ((hsv[0] <= 30.0 || hsv[0] >= 320.0) && hsv[1] >= 0.2 && hsv[2] >= 0.16) red++;
            }
        }
        return total == 0 ? 0.0 : (double) red / total;
    }

    /**
     * Similarity (0..1) between the template and the same-sized box centred on (cx, cy):
     * {@code 1 - meanAbsoluteDifference / 255} over all RGB channels. 0 when the box does not fit the frame.
     */
    public static double similarity(CapturedFrame frame, int cx, int cy, CapturedFrame template) {
        if (frame == null || template == null) return 0.0;
        int x0 = cx - template.width() / 2;
        int y0 = cy - template.height() / 2;
        if (x0 < 0 || y0 < 0 || x0 + template.width() > frame.width() || y0 + template.height() > frame.height()) {
            return 0.0;
        }
        long sum = 0;
        byte[] fp = frame.pixels();
        byte[] tp = template.pixels();
        int rowBytes = template.width() * 3;
        for (int y = 0; y < template.height(); y++) {
            int fo = frame.pixelOffset(x0, y0 + y);
            int to = y * rowBytes;
            for (int i = 0; i < rowBytes; i++) {
                sum += Math.abs((fp[fo + i] & 0xFF) - (tp[to + i] & 0xFF));
            }
        }
        double mad = (double) sum / ((long) rowBytes * template.height());
        return 1.0 - mad / 255.0;
    }

    /** Copy of the {@code w}x{@code h} box centred on (cx, cy), or null if any part is off-frame. */
    public static CapturedFrame cropCentered(CapturedFrame frame, int cx, int cy, int w, int h) {
        if (frame == null || w <= 0 || h <= 0) return null;
        int x0 = cx - w / 2;
        int y0 = cy - h / 2;
        if (x0 < 0 || y0 < 0 || x0 + w > frame.width() || y0 + h > frame.height()) return null;
        byte[] out = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            System.arraycopy(frame.pixels(), frame.pixelOffset(x0, y0 + y), out, y * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, frame.timestampMs(), out);
    }
}
