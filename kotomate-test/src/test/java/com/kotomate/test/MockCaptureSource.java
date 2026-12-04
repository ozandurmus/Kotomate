package com.kotomate.test;

import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;

public final class MockCaptureSource implements CaptureSource {
    private final int width;
    private final int height;
    private final byte[] basePixels;

    public MockCaptureSource(int width, int height, byte[] basePixels) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions must be > 0");
        if (basePixels == null || basePixels.length != width * height * 3) throw new IllegalArgumentException("pixels must match dimensions");
        this.width = width;
        this.height = height;
        this.basePixels = basePixels;
    }

    @Override
    public CapturedFrame capture() {
        byte[] copy = basePixels.clone();
        return new CapturedFrame(width, height, System.currentTimeMillis(), copy);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }
}
