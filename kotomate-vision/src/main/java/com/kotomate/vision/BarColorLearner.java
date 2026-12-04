package com.kotomate.vision;

import com.kotomate.core.config.BarSpec;

/** Learns an HSV {@link BarSpec} from a user-selected crop of a resource bar. */
public final class BarColorLearner {

    private BarColorLearner() {
    }

    public static BarSpec learn(String name, int screenX, int screenY, CapturedFrame crop) {
        HsvAnalyzer hsv = new HsvAnalyzer();
        double[] strict = accumulate(hsv, crop, 0.20, 0.20);
        double[] acc = strict[0] > 0 ? strict : accumulate(hsv, crop, 0.05, 0.0);
        if (acc[0] == 0) acc = accumulate(hsv, crop, 0.0, 0.0);
        double n = acc[0];
        double meanHue = Math.toDegrees(Math.atan2(acc[1], acc[2]));
        if (meanHue < 0) meanHue += 360.0;
        meanHue %= 360.0;
        double meanSat = acc[3] / n;
        double meanVal = acc[4] / n;
        double hueMin = (meanHue - 22.0 + 360.0) % 360.0;
        double hueMax = (meanHue + 22.0) % 360.0;
        double satMin = Math.max(0.18, Math.min(0.85, meanSat * 0.45));
        double valMin = Math.max(0.15, Math.min(0.85, meanVal * 0.40));
        return new BarSpec(name, screenX, screenY, crop.width(), crop.height(), hueMin, hueMax, satMin, valMin);
    }

    /** Returns {count, sumSin, sumCos, sumSat, sumVal} over pixels with sat >= minSat and val >= minVal. */
    private static double[] accumulate(HsvAnalyzer hsv, CapturedFrame crop, double minSat, double minVal) {
        double count = 0, sumSin = 0, sumCos = 0, sumSat = 0, sumVal = 0;
        for (int py = 0; py < crop.height(); py++) {
            for (int px = 0; px < crop.width(); px++) {
                double[] c = hsv.hsvAt(crop, px, py);
                if (c[1] < minSat || c[2] < minVal) continue;
                double rad = Math.toRadians(c[0]);
                sumSin += Math.sin(rad);
                sumCos += Math.cos(rad);
                sumSat += c[1];
                sumVal += c[2];
                count++;
            }
        }
        return new double[]{count, sumSin, sumCos, sumSat, sumVal};
    }
}
