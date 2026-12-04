package com.kotomate.vision;

public record CapturedFrame(int width, int height, long timestampMs, byte[] pixels) {

    public CapturedFrame {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("frame dimensions must be > 0");
        if (timestampMs < 0) throw new IllegalArgumentException("timestampMs must be >= 0");
        if (pixels == null || pixels.length != width * height * 3) {
            throw new IllegalArgumentException("pixels must be width*height*3 bytes (RGB)");
        }
    }

    public int pixelOffset(int x, int y) {
        return (y * width + x) * 3;
    }

    public boolean inBounds(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    public int red(int x, int y) {
        return pixels[pixelOffset(x, y)] & 0xFF;
    }

    public int green(int x, int y) {
        return pixels[pixelOffset(x, y) + 1] & 0xFF;
    }

    public int blue(int x, int y) {
        return pixels[pixelOffset(x, y) + 2] & 0xFF;
    }
}
