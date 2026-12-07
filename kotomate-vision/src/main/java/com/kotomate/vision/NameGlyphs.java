package com.kotomate.vision;

import java.util.ArrayList;
import java.util.List;

/**
 * The shape of a name as the game draws it: bright letters with a dark outline. The party list is see-through, so the
 * game world shows between and behind the letters and changes all the time; comparing whole images fails. This keeps
 * only the letter pixels (must be bright) and the outline pixels right next to them (must be dark), and ignores
 * everything else, so the same name is found over snow, grass or fire, in any text colour.
 *
 * <p>{@link #fromSelection} also cuts the name out of a larger box (bars, class icon and name), because people
 * tend to select the whole party entry.
 */
public final class NameGlyphs {

    /** Brightest channel at or above this is letter-bright. */
    static final int BRIGHT = 150;
    /** Brightest channel at or below this is outline-dark. */
    static final int DARK = 70;
    /** Bands of text rows shorter or taller than this are not a name. */
    static final int MIN_H = 5, MAX_H = 18;
    /** Text columns further apart than this belong to different words / the icon. */
    static final int GAP = 3;
    /** A text row has at least this many separate runs of letter pixels; a bar edge is one long run. */
    static final int MIN_RUNS = 3;

    private final int width;
    private final int height;
    private final int[] glyph;
    private final int[] outline;

    NameGlyphs(int width, int height, int[] glyph, int[] outline) {
        this.width = width;
        this.height = height;
        this.glyph = glyph;
        this.outline = outline;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Best match in an area: top-left of the name box, its score (0..1) and the best score elsewhere. */
    public record Hit(int x, int y, int width, int height, double score, double runnerUp) {
        public int centerX() {
            return x + width / 2;
        }

        public int centerY() {
            return y + height / 2;
        }
    }

    private static int max(CapturedFrame f, int x, int y) {
        return Math.max(f.red(x, y), Math.max(f.green(x, y), f.blue(x, y)));
    }

    /** Letter pixel: bright, not the saturated red / blue of a HP / MP bar, and touching a dark outline pixel. */
    static boolean letter(CapturedFrame f, int x, int y) {
        int r = f.red(x, y), g = f.green(x, y), b = f.blue(x, y);
        int mx = Math.max(r, Math.max(g, b));
        if (mx < BRIGHT) return false;
        int mn = Math.min(r, Math.min(g, b));
        boolean saturated = mx - mn > mx * 0.55;
        if (saturated && (r == mx && g < mx * 0.5 || b == mx)) return false; // red or blue bar fill
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx, yy = y + dy;
                if (f.inBounds(xx, yy) && max(f, xx, yy) <= DARK) return true;
            }
        }
        return false;
    }

    /** Cuts the name out of a selection; null when no name-like text band is found. */
    public static NameGlyphs fromSelection(CapturedFrame sel) {
        if (sel == null) return null;
        int w = sel.width(), h = sel.height();
        boolean[][] ink = new boolean[h][w];
        int[] rowCount = new int[h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                ink[y][x] = letter(sel, x, y);
                if (ink[y][x] && (x == 0 || !ink[y][x - 1])) rowCount[y]++; // runs of ink: text has many, bar edges few
            }
        }
        // Bands of consecutive rows with text; the name is the lowest band of a plausible height.
        int top = -1, bottom = -1;
        int y = h - 1;
        while (y >= 0) {
            if (rowCount[y] < MIN_RUNS) {
                y--;
                continue;
            }
            int end = y;
            while (y >= 0 && rowCount[y] >= MIN_RUNS) y--;
            int start = y + 1, bandH = end - start + 1;
            if (bandH >= MIN_H && bandH <= MAX_H) {
                top = start;
                bottom = end;
                break;
            }
        }
        if (top < 0) return null;
        // Widest run of text columns in the band (the name, not the class icon).
        int bestStart = -1, bestEnd = -1, runStart = -1, last = -1;
        for (int x = 0; x < w; x++) {
            boolean any = false;
            for (int yy = top; yy <= bottom && !any; yy++) any = ink[yy][x];
            if (!any) continue;
            if (runStart < 0 || x - last > GAP + 1) runStart = x;
            last = x;
            if (bestStart < 0 || last - runStart > bestEnd - bestStart) {
                bestStart = runStart;
                bestEnd = last;
            }
        }
        if (bestStart < 0 || bestEnd - bestStart + 1 < 12) return null;
        int x0 = Math.max(0, bestStart - 1), y0 = Math.max(0, top - 1);
        int x1 = Math.min(w - 1, bestEnd + 1), y1 = Math.min(h - 1, bottom + 1);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        List<Integer> g = new ArrayList<>();
        List<Integer> o = new ArrayList<>();
        for (int yy = 0; yy < bh; yy++) {
            for (int xx = 0; xx < bw; xx++) {
                int sx = x0 + xx, sy = y0 + yy;
                if (ink[sy][sx]) {
                    g.add(yy * bw + xx);
                } else if (max(sel, sx, sy) <= DARK && touchesInk(ink, sx, sy)) {
                    o.add(yy * bw + xx);
                }
            }
        }
        if (g.size() < 15) return null;
        return new NameGlyphs(bw, bh, g.stream().mapToInt(Integer::intValue).toArray(),
                o.stream().mapToInt(Integer::intValue).toArray());
    }

    /** A name-like text line found in an area: its box in area coordinates. */
    public record Line(int x, int y, int width, int height) {
    }

    /**
     * Every name-like line of text in {@code area} (e.g. the whole party list), top to bottom: bands of outlined text
     * rows 5–18 px high whose widest run of text is at least 30 px wide. Lets all members be added in one go.
     */
    public static List<Line> findLines(CapturedFrame area) {
        List<Line> out = new ArrayList<>();
        if (area == null) return out;
        int w = area.width(), h = area.height();
        boolean[][] ink = new boolean[h][w];
        int[] rowCount = new int[h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                ink[y][x] = letter(area, x, y);
                if (ink[y][x] && (x == 0 || !ink[y][x - 1])) rowCount[y]++; // runs of ink: text has many, bar edges few
            }
        }
        int y = 0;
        while (y < h) {
            if (rowCount[y] < MIN_RUNS) {
                y++;
                continue;
            }
            int start = y;
            while (y < h && rowCount[y] >= MIN_RUNS) y++;
            int end = y - 1, bandH = end - start + 1;
            if (bandH < MIN_H || bandH > MAX_H) continue;
            int bestStart = -1, bestEnd = -1, runStart = -1, last = -1;
            for (int x = 0; x < w; x++) {
                boolean any = false;
                for (int yy = start; yy <= end && !any; yy++) any = ink[yy][x];
                if (!any) continue;
                if (runStart < 0 || x - last > GAP + 1) runStart = x;
                last = x;
                if (bestStart < 0 || last - runStart > bestEnd - bestStart) {
                    bestStart = runStart;
                    bestEnd = last;
                }
            }
            if (bestStart < 0 || bestEnd - bestStart + 1 < 30) continue;
            int x0 = Math.max(0, bestStart - 2), y0 = Math.max(0, start - 2);
            int x1 = Math.min(w - 1, bestEnd + 2), y1 = Math.min(h - 1, end + 2);
            out.add(new Line(x0, y0, x1 - x0 + 1, y1 - y0 + 1));
        }
        return out;
    }

    private static boolean touchesInk(boolean[][] ink, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int yy = y + dy, xx = x + dx;
                if (yy >= 0 && yy < ink.length && xx >= 0 && xx < ink[0].length && ink[yy][xx]) return true;
            }
        }
        return false;
    }

    /** Share of letter pixels that are bright and outline pixels that are dark with the name placed at (x, y). */
    double scoreAt(CapturedFrame area, int x, int y) {
        int ok = 0;
        for (int i : glyph) {
            if (max(area, x + i % width, y + i / width) >= BRIGHT - 20) ok++;
        }
        for (int i : outline) {
            if (max(area, x + i % width, y + i / width) <= DARK + 20) ok++;
        }
        return (double) ok / (glyph.length + outline.length);
    }

    /** Best score of this name centred within a few pixels of (cx, cy) in {@code area}; 0 when it does not fit. */
    public double bestNear(CapturedFrame area, int cx, int cy) {
        double best = 0;
        for (int dy = -3; dy <= 3; dy++) {
            for (int dx = -6; dx <= 6; dx++) {
                int x = cx - width / 2 + dx, y = cy - height / 2 + dy;
                if (x < 0 || y < 0 || x + width > area.width() || y + height > area.height()) continue;
                best = Math.max(best, scoreAt(area, x, y));
            }
        }
        return best;
    }

    /**
     * Best placement of this name in {@code area}, or null when the best score is below {@code threshold}.
     * {@code runnerUp} is the best score at least a text line away, to tell a clear match from a guess.
     */
    public Hit find(CapturedFrame area, double threshold) {
        if (area == null || width > area.width() || height > area.height()) return null;
        double best = -1, second = -1;
        int bx = 0, by = 0;
        double[] rowBest = new double[area.height() - height + 1];
        for (int y = 0; y + height <= area.height(); y++) {
            double rb = -1;
            for (int x = 0; x + width <= area.width(); x++) {
                double s = scoreAt(area, x, y);
                if (s > rb) rb = s;
                if (s > best) {
                    best = s;
                    bx = x;
                    by = y;
                }
            }
            rowBest[y] = rb;
        }
        for (int y = 0; y < rowBest.length; y++) {
            if (Math.abs(y - by) > height && rowBest[y] > second) second = rowBest[y];
        }
        if (best < threshold) return null;
        return new Hit(bx, by, width, height, best, Math.max(0, second));
    }
}
