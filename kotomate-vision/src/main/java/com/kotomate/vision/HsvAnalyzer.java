package com.kotomate.vision;

public final class HsvAnalyzer {

    public record HsvStats(double meanHue, double meanSaturation, double meanValue, int pixelCount) {
    }

    public double[] rgbToHsv(int r, int g, int b) {
        double rf = r / 255.0, gf = g / 255.0, bf = b / 255.0;
        double max = Math.max(rf, Math.max(gf, bf));
        double min = Math.min(rf, Math.min(gf, bf));
        double delta = max - min;
        double hue;
        if (delta == 0.0) {
            hue = 0.0;
        } else if (max == rf) {
            hue = 60.0 * (((gf - bf) / delta) % 6.0);
        } else if (max == gf) {
            hue = 60.0 * (((bf - rf) / delta) + 2.0);
        } else {
            hue = 60.0 * (((rf - gf) / delta) + 4.0);
        }
        if (hue < 0.0) hue += 360.0;
        double saturation = max == 0.0 ? 0.0 : delta / max;
        double value = max;
        return new double[]{hue, saturation, value};
    }

    public HsvStats analyze(CapturedFrame frame, int x, int y, int width, int height) {
        int clampedX = Math.max(0, x);
        int clampedY = Math.max(0, y);
        int clampedW = Math.min(width, frame.width() - clampedX);
        int clampedH = Math.min(height, frame.height() - clampedY);
        if (clampedW <= 0 || clampedH <= 0) {
            return new HsvStats(0.0, 0.0, 0.0, 0);
        }
        double sumHue = 0.0, sumSat = 0.0, sumVal = 0.0;
        int count = 0;
        for (int py = clampedY; py < clampedY + clampedH; py++) {
            for (int px = clampedX; px < clampedX + clampedW; px++) {
                double[] hsv = rgbToHsv(frame.red(px, py), frame.green(px, py), frame.blue(px, py));
                sumHue += hsv[0];
                sumSat += hsv[1];
                sumVal += hsv[2];
                count++;
            }
        }
        return new HsvStats(sumHue / count, sumSat / count, sumVal / count, count);
    }

    public double saturationAt(CapturedFrame frame, int x, int y) {
        if (!frame.inBounds(x, y)) return 0.0;
        return rgbToHsv(frame.red(x, y), frame.green(x, y), frame.blue(x, y))[1];
    }

    public double[] hsvAt(CapturedFrame frame, int x, int y) {
        if (!frame.inBounds(x, y)) return new double[]{0.0, 0.0, 0.0};
        return rgbToHsv(frame.red(x, y), frame.green(x, y), frame.blue(x, y));
    }
}
