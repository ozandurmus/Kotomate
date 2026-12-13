package com.kotomate.vision;

import com.kotomate.core.config.BarSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * Learns an HSV {@link BarSpec} from a user-selected crop of a resource bar.
 *
 * <p>The crop often catches a bit of a neighbouring bar (for example the thin HP and MP bars drawn right on top of
 * each other above the character). So the learner takes the <em>dominant</em> hue of the crop instead of the mean of
 * all coloured pixels (red + blue would average to purple and match neither), and then trims the region to the rows
 * that actually carry that colour.
 */
public final class BarColorLearner {

    private static final int BIN_DEGREES = 5;
    private static final int BINS = 360 / BIN_DEGREES;
    /** Width of the hue window searched for the dominant colour: 9 bins = 45 degrees. */
    private static final int WINDOW_BINS = 9;

    private BarColorLearner() {
    }

    public static BarSpec learn(String name, int screenX, int screenY, CapturedFrame crop) {
        HsvAnalyzer hsv = new HsvAnalyzer();
        List<double[]> px = collect(hsv, crop, 0.20, 0.20);
        if (px.isEmpty()) px = collect(hsv, crop, 0.05, 0.0);
        if (px.isEmpty()) px = collect(hsv, crop, 0.0, 0.0);

        List<double[]> dominant = dominantHue(px, expectedHue(name));
        double sumSin = 0, sumCos = 0, sumSat = 0, sumVal = 0;
        for (double[] c : dominant) {
            double rad = Math.toRadians(c[0]);
            sumSin += Math.sin(rad);
            sumCos += Math.cos(rad);
            sumSat += c[1];
            sumVal += c[2];
        }
        double n = dominant.size();
        double meanHue = Math.toDegrees(Math.atan2(sumSin, sumCos));
        if (meanHue < 0) meanHue += 360.0;
        meanHue %= 360.0;
        double meanSat = sumSat / n;
        double meanVal = sumVal / n;
        double hueMin = (meanHue - 22.0 + 360.0) % 360.0;
        double hueMax = (meanHue + 22.0) % 360.0;
        double satMin = Math.max(0.18, Math.min(0.85, meanSat * 0.45));
        double valMin = Math.max(0.15, Math.min(0.85, meanVal * 0.40));
        BarSpec spec = new BarSpec(name, screenX, screenY, crop.width(), crop.height(), hueMin, hueMax, satMin, valMin);
        return trimRows(spec, hsv, crop);
    }

    /** {hue, sat, val} of every pixel with sat >= minSat and val >= minVal. */
    private static List<double[]> collect(HsvAnalyzer hsv, CapturedFrame crop, double minSat, double minVal) {
        List<double[]> out = new ArrayList<>();
        for (int py = 0; py < crop.height(); py++) {
            for (int px = 0; px < crop.width(); px++) {
                double[] c = hsv.hsvAt(crop, px, py);
                if (c[1] < minSat || c[2] < minVal) continue;
                out.add(c);
            }
        }
        return out;
    }

    /**
     * Expected fill hue for well-known bar names (HP is red, MP is blue), or NaN. Used only as a preference: when the
     * crop holds a fair amount of that colour, the dominant window is searched near it first.
     */
    private static double expectedHue(String name) {
        if (name == null) return Double.NaN;
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "hp" -> 0.0;
            case "mp" -> 225.0;
            default -> Double.NaN;
        };
    }

    /** Pixels inside the 45-degree hue window (circular) that holds the most pixels. */
    private static List<double[]> dominantHue(List<double[]> px, double preferredHue) {
        int[] hist = new int[BINS];
        for (double[] c : px) hist[bin(c[0])]++;
        int bestStart = bestWindow(hist, preferredHue);
        if (bestStart < 0 || windowCount(hist, bestStart) * 20 < px.size()) {
            bestStart = bestWindow(hist, Double.NaN); // expected colour (almost) absent: plain dominant hue
        }
        List<double[]> out = new ArrayList<>();
        for (double[] c : px) {
            if (Math.floorMod(bin(c[0]) - bestStart, BINS) < WINDOW_BINS) out.add(c);
        }
        return out.isEmpty() ? px : out;
    }

    /** Start bin of the fullest window; with a preferred hue only windows centred within 60 degrees of it count. */
    private static int bestWindow(int[] hist, double preferredHue) {
        int bestStart = -1, bestCount = -1;
        for (int start = 0; start < BINS; start++) {
            if (!Double.isNaN(preferredHue)) {
                double centre = (start + WINDOW_BINS / 2.0) * BIN_DEGREES;
                double d = Math.abs(((centre - preferredHue) % 360.0 + 540.0) % 360.0 - 180.0);
                if (d > 60.0) continue;
            }
            int count = windowCount(hist, start);
            if (count > bestCount) {
                bestCount = count;
                bestStart = start;
            }
        }
        return bestStart;
    }

    private static int windowCount(int[] hist, int start) {
        int count = 0;
        for (int k = 0; k < WINDOW_BINS; k++) count += hist[(start + k) % BINS];
        return count;
    }

    private static int bin(double hue) {
        return Math.floorMod((int) Math.floor(hue / BIN_DEGREES), BINS);
    }

    /**
     * Shrinks the region to the rows whose count of bar-coloured pixels is at least half that of the best row, so rows
     * of a neighbouring bar or of the frame around it do not dilute the column test in {@link BarReader}.
     */
    private static BarSpec trimRows(BarSpec spec, HsvAnalyzer hsv, CapturedFrame crop) {
        int[] rowCount = new int[crop.height()];
        int best = 0;
        for (int py = 0; py < crop.height(); py++) {
            for (int px = 0; px < crop.width(); px++) {
                double[] c = hsv.hsvAt(crop, px, py);
                if (spec.contains(c[0], c[1], c[2])) rowCount[py]++;
            }
            best = Math.max(best, rowCount[py]);
        }
        if (best == 0) return spec;
        int top = -1, bottom = -1;
        for (int py = 0; py < crop.height(); py++) {
            if (rowCount[py] * 2 >= best) {
                if (top < 0) top = py;
                bottom = py;
            }
        }
        if (top == 0 && bottom == crop.height() - 1) return spec;
        return new BarSpec(spec.name(), spec.x(), spec.y() + top, spec.width(), bottom - top + 1,
                spec.hueMin(), spec.hueMax(), spec.satMin(), spec.valMin());
    }
}
