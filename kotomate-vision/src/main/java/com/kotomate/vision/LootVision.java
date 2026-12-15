package com.kotomate.vision;

import static org.bytedeco.opencv.global.opencv_core.CV_32FC1;
import static org.bytedeco.opencv.global.opencv_core.CV_8UC3;
import static org.bytedeco.opencv.global.opencv_core.minMaxLoc;
import static org.bytedeco.opencv.global.opencv_imgproc.TM_CCOEFF_NORMED;
import static org.bytedeco.opencv.global.opencv_imgproc.INTER_AREA;
import static org.bytedeco.opencv.global.opencv_imgproc.resize;
import static org.bytedeco.opencv.global.opencv_imgproc.matchTemplate;

import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.javacpp.DoublePointer;
import org.bytedeco.javacpp.indexer.FloatIndexer;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Point;
import org.bytedeco.opencv.opencv_core.Size;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the loot chest a dead mob leaves on the ground and reads the loot window it opens.
 * <ul>
 *   <li>Chest: plain template match of learned chest pictures (several may be learned: the ground under it
 *       changes from place to place).</li>
 *   <li>Loot window: every slot has the same frame, so the learned slot picture is matched on its frame ring
 *       only (a masked match ignores what is inside), which finds every slot, empty or not, wherever the window
 *       opened. A slot is empty when its inside looks like the inside of the learned (empty) slot.</li>
 * </ul>
 * Coordinates are those of the frame passed in. Pure functions; all OpenCV objects are closed.
 */
public final class LootVision {
    static {
        org.bytedeco.javacpp.Loader.load(org.bytedeco.opencv.global.opencv_core.class);
    }

    /** Width of the slot frame line (olive / dark stripes) around the black inside. */
    public static final int BORDER = 4;
    /** Pixels of the slot picture's edge that make up the frame ring: the frame line and one black row. */
    public static final int RING = BORDER + 1;
    /** Inside pixels darker than this (every channel) count as the empty black inside when calibrating. */
    static final int DARK = 20;
    /** Inside of a slot that is compared for "empty": the slot minus this much on every side. */
    public static final int INSET = 6;
    /** Inside similarity at or above which a slot is empty. */
    public static final double EMPTY_MATCH = 0.90;
    /** At most this many slots are returned (the window has 3 to 6). */
    public static final int MAX_SLOTS = 8;

    private LootVision() {
    }

    /** A found chest: centre in frame coordinates, how alike it was (0..1) and the matched picture's size. */
    public record Chest(int x, int y, double score, int width, int height) {
    }

    /** A loot slot: top-left, size, centre, match score of its frame and whether it is empty. */
    public record Slot(int x, int y, int width, int height, double score, boolean empty) {
        public int centerX() {
            return x + width / 2;
        }

        public int centerY() {
            return y + height / 2;
        }
    }

    /** Chest picture sizes tried (the camera may be closer or farther than when it was learned). */
    static final double[] SCALES = {0.85, 1.0, 1.18};
    /** Frames wider than this are searched at half size (4x faster; a chest is still 20+ px there). */
    static final int HALF_SIZE_ABOVE = 500;

    /** A chest spot must have at least this share of grey (low-saturation) pixels: bare ground has almost none. */
    public static final double MIN_GREY = 0.12;
    /** Peaks tried per picture and size before giving up (the best one may be ground that fails the grey check). */
    static final int PEAKS = 6;

    /**
     * Best chest match of any sample at any scale, or null when none was compared or none passed the grey check:
     * a spot counts only when enough of it is grey like the chest's metal bands ({@link #MIN_GREY}), so textured
     * ground that happens to correlate is not taken for a chest.
     */
    public static Chest bestChest(CapturedFrame frame, List<CapturedFrame> samples) {
        if (frame == null || samples == null) return null;
        double f = frame.width() > HALF_SIZE_ABOVE ? 0.5 : 1.0;
        Chest best = null;
        try (BytePointer fp = new BytePointer(frame.pixels());
             Mat full = new Mat(frame.height(), frame.width(), CV_8UC3, fp);
             Mat src = new Mat()) {
            if (f < 1.0) {
                try (Size half = new Size((int) Math.round(frame.width() * f), (int) Math.round(frame.height() * f))) {
                    resize(full, src, half, 0, 0, INTER_AREA);
                }
            } else {
                full.copyTo(src);
            }
            for (CapturedFrame s : samples) {
                if (s == null) continue;
                try (BytePointer tp = new BytePointer(s.pixels());
                     Mat base = new Mat(s.height(), s.width(), CV_8UC3, tp)) {
                    for (double scale : SCALES) {
                        int w = (int) Math.round(s.width() * scale * f);
                        int h = (int) Math.round(s.height() * scale * f);
                        if (w < 8 || h < 8 || w > src.cols() || h > src.rows()) continue;
                        try (Mat templ = new Mat();
                             Size size = new Size(w, h);
                             Mat result = new Mat()) {
                            resize(base, templ, size, 0, 0, INTER_AREA);
                            matchTemplate(src, templ, result, TM_CCOEFF_NORMED);
                            Chest c = bestGreyPeak(frame, result, w, h, f);
                            if (c != null && (best == null || c.score() > best.score())) best = c;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** Highest peaks of a match result, best first, until one sits on a grey spot. */
    private static Chest bestGreyPeak(CapturedFrame frame, Mat result, int w, int h, double f) {
        if (result.type() != CV_32FC1) return null;
        try (FloatIndexer idx = result.createIndexer()) {
            int rw = result.cols();
            int rh = result.rows();
            for (int k = 0; k < PEAKS; k++) {
                float bestV = -2;
                int bx = -1;
                int by = -1;
                for (int y = 0; y < rh; y++) {
                    for (int x = 0; x < rw; x++) {
                        float v = idx.get(y, x);
                        if (Float.isFinite(v) && v <= 1.0001f && v > bestV) {
                            bestV = v;
                            bx = x;
                            by = y;
                        }
                    }
                }
                if (bx < 0 || bestV <= 0) return null;
                int cx = (int) Math.round((bx + w / 2.0) / f);
                int cy = (int) Math.round((by + h / 2.0) / f);
                int fw = (int) Math.round(w / f);
                int fh = (int) Math.round(h / f);
                if (greyShare(frame, cx, cy, fw, fh) >= MIN_GREY) return new Chest(cx, cy, bestV, fw, fh);
                // Not grey: blank this peak's neighbourhood and look at the next one.
                for (int y = Math.max(0, by - h / 2); y < Math.min(rh, by + h / 2 + 1); y++) {
                    for (int x = Math.max(0, bx - w / 2); x < Math.min(rw, bx + w / 2 + 1); x++) idx.put(y, x, -2f);
                }
            }
        }
        return null;
    }

    /** Grey metal: neither black nor white, and with little colour. */
    static boolean grey(int r, int g, int b) {
        int mx = Math.max(r, Math.max(g, b));
        int mn = Math.min(r, Math.min(g, b));
        return mx >= 30 && mx <= 235 && (mx - mn) < 0.22 * mx;
    }

    /** Share of grey pixels in the middle 70% of the box centred on (cx, cy). */
    public static double greyShare(CapturedFrame f, int cx, int cy, int w, int h) {
        int iw = Math.max(1, (int) (w * 0.7));
        int ih = Math.max(1, (int) (h * 0.7));
        int x0 = Math.max(0, cx - iw / 2);
        int y0 = Math.max(0, cy - ih / 2);
        int x1 = Math.min(f.width(), cx - iw / 2 + iw);
        int y1 = Math.min(f.height(), cy - ih / 2 + ih);
        int n = 0;
        int g = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                n++;
                if (grey(f.red(x, y), f.green(x, y), f.blue(x, y))) g++;
            }
        }
        return n == 0 ? 0 : (double) g / n;
    }

    /** Copy of the {@code w}x{@code h} box at ({@code x}, {@code y}); null when it is not fully inside. */
    public static CapturedFrame crop(CapturedFrame f, int x, int y, int w, int h) {
        if (f == null || w <= 0 || h <= 0 || x < 0 || y < 0 || x + w > f.width() || y + h > f.height()) return null;
        byte[] out = new byte[w * h * 3];
        for (int row = 0; row < h; row++) {
            System.arraycopy(f.pixels(), f.pixelOffset(x, y + row), out, row * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, f.timestampMs(), out);
    }

    /** Cell size of the chest finder inside a drawn box. */
    static final int CELL = 4;

    /**
     * The chest inside a box the user drew (which may hold a lot of ground, the character or UI): the chest is grey
     * metal on coloured ground, so low-saturation pixels that are neither black nor white are grouped in
     * {@value #CELL}px cells, and the biggest group nearest the box centre is taken. Returns {x, y, w, h} inside
     * {@code box} (with 3 px margin), or null when no grey object is found.
     */
    public static int[] trimChest(CapturedFrame box) {
        if (box == null) return null;
        int cw = box.width() / CELL;
        int ch = box.height() / CELL;
        if (cw < 3 || ch < 3) return null;
        boolean[] on = new boolean[cw * ch];
        for (int cy = 0; cy < ch; cy++) {
            for (int cx = 0; cx < cw; cx++) {
                int n = 0;
                for (int y = cy * CELL; y < cy * CELL + CELL; y++) {
                    for (int x = cx * CELL; x < cx * CELL + CELL; x++) {
                        int r = box.red(x, y);
                        int g = box.green(x, y);
                        int b = box.blue(x, y);
                        int mx = Math.max(r, Math.max(g, b));
                        int mn = Math.min(r, Math.min(g, b));
                        if (mx >= 30 && mx <= 235 && (mx - mn) < 0.22 * mx) n++;
                    }
                }
                on[cy * cw + cx] = n >= 3;
            }
        }
        int[] label = new int[cw * ch];
        int[] best = null;
        double bestScore = 0;
        int next = 0;
        double diag = Math.hypot(cw, ch);
        int[] stack = new int[cw * ch];
        for (int start = 0; start < on.length; start++) {
            if (!on[start] || label[start] != 0) continue;
            next++;
            int sp = 0;
            stack[sp++] = start;
            label[start] = next;
            int count = 0;
            int x0 = cw, y0 = ch, x1 = -1, y1 = -1;
            long sx = 0, sy = 0;
            while (sp > 0) {
                int c = stack[--sp];
                int cx = c % cw;
                int cy = c / cw;
                count++;
                sx += cx;
                sy += cy;
                x0 = Math.min(x0, cx);
                y0 = Math.min(y0, cy);
                x1 = Math.max(x1, cx);
                y1 = Math.max(y1, cy);
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx;
                        int ny = cy + dy;
                        if (nx < 0 || ny < 0 || nx >= cw || ny >= ch) continue;
                        int k = ny * cw + nx;
                        if (on[k] && label[k] == 0) {
                            label[k] = next;
                            stack[sp++] = k;
                        }
                    }
                }
            }
            if (count < 6) continue;
            double dist = Math.hypot(sx / (double) count - cw / 2.0, sy / (double) count - ch / 2.0);
            double score = count / (1.0 + 6.0 * dist / diag);
            if (score > bestScore) {
                bestScore = score;
                best = new int[]{x0, y0, x1, y1};
            }
        }
        if (best == null) return null;
        int x = Math.max(0, best[0] * CELL - 3);
        int y = Math.max(0, best[1] * CELL - 3);
        int r = Math.min(box.width(), (best[2] + 1) * CELL + 3);
        int b = Math.min(box.height(), (best[3] + 1) * CELL + 3);
        if (r - x < 12 || b - y < 12) return null;
        return new int[]{x, y, r - x, b - y};
    }

    /** The chest when the best match reaches {@code threshold}, else null. */
    public static Chest findChest(CapturedFrame frame, List<CapturedFrame> samples, double threshold) {
        Chest c = bestChest(frame, samples);
        return c != null && c.score() >= threshold ? c : null;
    }

    /**
     * Every slot of the loot window seen in {@code frame}, top to bottom, of the column closest to
     * ({@code nearX}, {@code nearY}) (the chest that was clicked). Empty list: no window.
     *
     * @param slot      learned picture of one (empty) slot, cut tight around its frame
     * @param threshold how alike (0..1) the frame ring must be
     */
    public static List<Slot> findSlots(CapturedFrame frame, CapturedFrame slot, double threshold, int nearX,
                                       int nearY) {
        List<Slot> all = matchSlotFrames(frame, slot, threshold);
        if (all.isEmpty()) return all;
        // Group into columns (same x within a few pixels); take the column nearest to the chest.
        List<List<Slot>> columns = new ArrayList<>();
        for (Slot s : all) {
            List<Slot> col = null;
            for (List<Slot> c : columns) {
                if (Math.abs(c.get(0).x() - s.x()) <= 4) {
                    col = c;
                    break;
                }
            }
            if (col == null) {
                col = new ArrayList<>();
                columns.add(col);
            }
            col.add(s);
        }
        List<Slot> best = null;
        double bestD = Double.MAX_VALUE;
        for (List<Slot> c : columns) {
            c.sort(Comparator.comparingInt(Slot::y));
            List<Slot> run = longestRun(c, slot.height());
            Slot mid = run.get(run.size() / 2);
            double d = Math.hypot(mid.centerX() - nearX, mid.centerY() - nearY) - run.size() * 1000.0;
            if (d < bestD) {
                bestD = d;
                best = run;
            }
        }
        List<Slot> out = new ArrayList<>();
        for (Slot s : best) {
            out.add(new Slot(s.x(), s.y(), s.width(), s.height(), s.score(), isEmpty(frame, s, slot)));
            if (out.size() >= MAX_SLOTS) break;
        }
        return out;
    }

    /** Slots stacked one under the other with no gap bigger than half a slot: the window itself. */
    private static List<Slot> longestRun(List<Slot> col, int slotH) {
        List<Slot> best = new ArrayList<>();
        List<Slot> cur = new ArrayList<>();
        for (Slot s : col) {
            if (!cur.isEmpty()) {
                int gap = s.y() - cur.get(cur.size() - 1).y();
                if (gap > slotH * 1.5) {
                    if (cur.size() > best.size()) best = cur;
                    cur = new ArrayList<>();
                }
            }
            cur.add(s);
        }
        if (cur.size() > best.size()) best = cur;
        return best;
    }

    /** All places whose frame ring matches the slot picture, strongest first, overlapping ones removed. */
    static List<Slot> matchSlotFrames(CapturedFrame frame, CapturedFrame slot, double threshold) {
        List<Slot> out = new ArrayList<>();
        if (frame == null || slot == null || slot.width() <= 2 * RING || slot.height() <= 2 * RING
                || slot.width() > frame.width() || slot.height() > frame.height()) {
            return out;
        }
        int w = slot.width();
        int h = slot.height();
        byte[] maskBytes = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x < RING || y < RING || x >= w - RING || y >= h - RING) {
                    int o = (y * w + x) * 3;
                    maskBytes[o] = maskBytes[o + 1] = maskBytes[o + 2] = (byte) 0xFF;
                }
            }
        }
        List<double[]> peaks = new ArrayList<>();
        try (BytePointer fp = new BytePointer(frame.pixels());
             Mat src = new Mat(frame.height(), frame.width(), CV_8UC3, fp);
             BytePointer tp = new BytePointer(slot.pixels());
             Mat templ = new Mat(h, w, CV_8UC3, tp);
             BytePointer mp = new BytePointer(maskBytes);
             Mat mask = new Mat(h, w, CV_8UC3, mp);
             Mat result = new Mat()) {
            // Correlation of the frame ring only: whatever is inside a slot (an item or nothing) is ignored, and
            // a flat dark background (no stripes) does not correlate.
            matchTemplate(src, templ, result, TM_CCOEFF_NORMED, mask);
            if (result.type() != CV_32FC1) return out;
            try (FloatIndexer idx = result.createIndexer()) {
                int rw = result.cols();
                int rh = result.rows();
                for (int y = 0; y < rh; y++) {
                    for (int x = 0; x < rw; x++) {
                        double score = idx.get(y, x);
                        if (Double.isFinite(score) && score >= threshold && score <= 1.0001) peaks.add(new double[]{score, x, y});
                    }
                }
            }
        }
        peaks.sort((a, b) -> Double.compare(b[0], a[0]));
        int minDx = Math.max(2, w / 2);
        int minDy = Math.max(2, h / 2);
        for (double[] p : peaks) {
            int px = (int) p[1];
            int py = (int) p[2];
            boolean taken = false;
            for (Slot s : out) {
                if (Math.abs(s.x() - px) < minDx && Math.abs(s.y() - py) < minDy) {
                    taken = true;
                    break;
                }
            }
            if (!taken) {
                out.add(new Slot(px, py, w, h, p[0], false));
                if (out.size() >= MAX_SLOTS * 4) break;
            }
        }
        return out;
    }

    /**
     * The frame of the empty slot whose black inside contains ({@code cx}, {@code cy}): the dark inside is followed
     * outwards until it ends, then {@link #BORDER} pixels of frame line are added. Null when the point is not on a
     * dark inside, or the result is implausibly small or large.
     */
    public static int[] slotFromCenter(CapturedFrame frame, int cx, int cy) {
        if (frame == null || !frame.inBounds(cx, cy) || !dark(frame, cx, cy)) return null;
        int l = cx;
        while (l - 1 >= 0 && dark(frame, l - 1, cy)) l--;
        int r = cx;
        while (r + 1 < frame.width() && dark(frame, r + 1, cy)) r++;
        int t = cy;
        while (t - 1 >= 0 && dark(frame, cx, t - 1)) t--;
        int b = cy;
        while (b + 1 < frame.height() && dark(frame, cx, b + 1)) b++;
        int x = l - BORDER;
        int y = t - BORDER;
        int w = r - l + 1 + 2 * BORDER;
        int h = b - t + 1 + 2 * BORDER;
        if (w < 20 || h < 20 || w > 120 || h > 120) return null;
        if (x < 0 || y < 0 || x + w > frame.width() || y + h > frame.height()) return null;
        return new int[]{x, y, w, h};
    }

    private static boolean dark(CapturedFrame f, int x, int y) {
        return f.red(x, y) < DARK && f.green(x, y) < DARK && f.blue(x, y) < DARK;
    }

    /** True when the inside of {@code s} looks like the inside of the learned empty slot. */
    public static boolean isEmpty(CapturedFrame frame, Slot s, CapturedFrame emptySlot) {
        return insideSimilarity(frame, s, emptySlot) >= EMPTY_MATCH;
    }

    /** 1 - mean absolute difference / 255 of the slot insides (INSET from every side); 0 when off-frame. */
    public static double insideSimilarity(CapturedFrame frame, Slot s, CapturedFrame emptySlot) {
        if (frame == null || emptySlot == null) return 0;
        int iw = Math.min(s.width(), emptySlot.width()) - 2 * INSET;
        int ih = Math.min(s.height(), emptySlot.height()) - 2 * INSET;
        if (iw <= 0 || ih <= 0) return 0;
        int fx = s.x() + INSET;
        int fy = s.y() + INSET;
        if (fx < 0 || fy < 0 || fx + iw > frame.width() || fy + ih > frame.height()) return 0;
        long sum = 0;
        for (int y = 0; y < ih; y++) {
            int fo = frame.pixelOffset(fx, fy + y);
            int to = emptySlot.pixelOffset(INSET, INSET + y);
            for (int i = 0; i < iw * 3; i++) {
                sum += Math.abs((frame.pixels()[fo + i] & 0xFF) - (emptySlot.pixels()[to + i] & 0xFF));
            }
        }
        return 1.0 - (double) sum / ((long) iw * ih * 3) / 255.0;
    }
}
