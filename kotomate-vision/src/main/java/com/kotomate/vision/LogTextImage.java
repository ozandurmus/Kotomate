package com.kotomate.vision;

/**
 * Prepares the game's Info box for OCR: the log is small coloured text (white, yellow, green, red ...) on a dark,
 * half see-through box. Tesseract reads black text on white far better, whatever the colour, so every pixel whose
 * brightest channel is at least {@code threshold} becomes black and all else white.
 */
public final class LogTextImage {
    /** Brightest channel from which a pixel is text; the box background stays well below it. */
    public static final int DEFAULT_THRESHOLD = 110;

    private LogTextImage() {
    }

    public static CapturedFrame forOcr(CapturedFrame crop) {
        return forOcr(crop, DEFAULT_THRESHOLD);
    }

    public static CapturedFrame forOcr(CapturedFrame crop, int threshold) {
        if (crop == null) return null;
        byte[] out = new byte[crop.pixels().length];
        for (int y = 0; y < crop.height(); y++) {
            for (int x = 0; x < crop.width(); x++) {
                int max = Math.max(crop.red(x, y), Math.max(crop.green(x, y), crop.blue(x, y)));
                byte v = max >= threshold ? 0 : (byte) 255;
                int o = crop.pixelOffset(x, y);
                out[o] = v;
                out[o + 1] = v;
                out[o + 2] = v;
            }
        }
        return new CapturedFrame(crop.width(), crop.height(), crop.timestampMs(), out);
    }
}
