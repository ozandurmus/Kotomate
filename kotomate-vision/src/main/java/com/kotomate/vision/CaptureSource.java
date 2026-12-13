package com.kotomate.vision;

public interface CaptureSource {

    CapturedFrame capture();

    /**
     * Captures only part of the source, in the same coordinates as {@link #capture()} frames. Used where a small area
     * is enough (live bar preview), because a full-screen grab costs far more CPU and memory. The default crops a full
     * capture; screen sources override it to grab just the rectangle. Returns null on failure or an empty rectangle.
     */
    default CapturedFrame captureRegion(int x, int y, int width, int height) {
        CapturedFrame full = capture();
        if (full == null) return null;
        int x0 = Math.max(0, x);
        int y0 = Math.max(0, y);
        int w = Math.min(x + width, full.width()) - x0;
        int h = Math.min(y + height, full.height()) - y0;
        if (w <= 0 || h <= 0) return null;
        byte[] out = new byte[w * h * 3];
        for (int row = 0; row < h; row++) {
            System.arraycopy(full.pixels(), full.pixelOffset(x0, y0 + row), out, row * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, full.timestampMs(), out);
    }
}
