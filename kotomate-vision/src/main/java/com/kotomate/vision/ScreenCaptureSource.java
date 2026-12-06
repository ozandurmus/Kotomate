package com.kotomate.vision;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Ekran yakalama kaynağı — java.awt.Robot.createScreenCapture kullanır.
 * Tam ekran veya belirlenmiş bir bölgeyi yakalar.
 */
public final class ScreenCaptureSource implements CaptureSource {

    private final Robot robot;
    private final int x, y, width, height;

    public ScreenCaptureSource() {
        this(0, 0, Toolkit.getDefaultToolkit().getScreenSize().width,
             Toolkit.getDefaultToolkit().getScreenSize().height);
    }

    public ScreenCaptureSource(int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("boyutlar pozitif olmalı");
        try {
            this.robot = new Robot();
        } catch (AWTException e) {
            throw new IllegalStateException("ekran yakalayıcı oluşturulamadı", e);
        }
        this.x = Math.max(0, x);
        this.y = Math.max(0, y);
        this.width = width;
        this.height = height;
    }

    @Override
    public CapturedFrame capture() {
        return grab(x, y, width, height);
    }

    /** Grabs just the rectangle (frame coordinates, clipped to this source) instead of the whole screen. */
    @Override
    public CapturedFrame captureRegion(int rx, int ry, int rw, int rh) {
        int x0 = Math.max(0, rx);
        int y0 = Math.max(0, ry);
        int w = Math.min(rx + rw, width) - x0;
        int h = Math.min(ry + rh, height) - y0;
        if (w <= 0 || h <= 0) return null;
        return grab(x + x0, y + y0, w, h);
    }

    private CapturedFrame grab(int sx, int sy, int sw, int sh) {
        try {
            BufferedImage img = robot.createScreenCapture(
                    new Rectangle(sx, sy, sw, sh));
            int w = img.getWidth();
            int h = img.getHeight();
            int[] argb = img.getType() == BufferedImage.TYPE_INT_RGB
                    && img.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferInt db
                    && db.getNumBanks() == 1 && db.getData().length == w * h
                    ? db.getData()
                    : img.getRGB(0, 0, w, h, null, 0, w);
            return new CapturedFrame(w, h, System.currentTimeMillis(), toRgb(argb, w * h));
        } catch (Exception e) {
            return null;
        }
    }

    /** Converts packed (A)RGB ints to the interleaved RGB byte layout of {@link CapturedFrame}. */
    public static byte[] toRgb(int[] argb, int count) {
        byte[] pixels = new byte[count * 3];
        for (int i = 0, idx = 0; i < count; i++) {
            int rgb = argb[i];
            pixels[idx++] = (byte) (rgb >> 16);
            pixels[idx++] = (byte) (rgb >> 8);
            pixels[idx++] = (byte) rgb;
        }
        return pixels;
    }

    public int x() { return x; }
    public int y() { return y; }
    public int width() { return width; }
    public int height() { return height; }
}
