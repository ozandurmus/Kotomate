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
        try {
            BufferedImage img = robot.createScreenCapture(
                    new Rectangle(x, y, width, height));
            int w = img.getWidth();
            int h = img.getHeight();
            byte[] pixels = new byte[w * h * 3];
            int idx = 0;
            for (int row = 0; row < h; row++) {
                for (int col = 0; col < w; col++) {
                    int rgb = img.getRGB(col, row);
                    pixels[idx++] = (byte) ((rgb >> 16) & 0xFF);  // R
                    pixels[idx++] = (byte) ((rgb >> 8) & 0xFF);    // G
                    pixels[idx++] = (byte) (rgb & 0xFF);           // B
                }
            }
            return new CapturedFrame(w, h, System.currentTimeMillis(), pixels);
        } catch (Exception e) {
            return null;
        }
    }

    public int x() { return x; }
    public int y() { return y; }
    public int width() { return width; }
    public int height() { return height; }
}
