package com.kotomate.vision;

import com.kotomate.core.nav.Coord;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads "X, Y" from the coordinate text with digit templates, fast enough to run many times a second (pure Java,
 * no OCR engine). The crop is reduced to "ink" (pixels whose brightest channel reaches {@code inkLevel}: the game
 * draws the text white with a dark outline), split into glyphs at empty columns, and each glyph is compared with the
 * ten digit templates (best overlap, allowing a one-pixel shift). Numbers are runs of digits; a wide gap, a comma (a
 * small glyph below the middle of the line) or any glyph that is not a digit separates them, so a crop that also
 * holds the zone name ("Karus") still reads. The last two numbers are X and Y; anything less is "unreadable".
 */
public final class DigitTemplateCoordReader implements CoordReader {
    /** Default brightness (0..255) from which a pixel counts as text. */
    public static final int DEFAULT_INK_LEVEL = 170;
    /** Default lowest overlap (intersection over union) for a glyph to count as a digit. */
    public static final double DEFAULT_MIN_SCORE = 0.70;
    /** Default empty columns that split two numbers even without a comma. */
    public static final int DEFAULT_GAP_PX = 3;

    private final Map<Integer, boolean[][]> templates;
    private final int inkLevel;
    private final double minScore;
    private final int gapPx;

    /** @param templates digit (0..9) to a sample image of that digit; every digit must be present. */
    public DigitTemplateCoordReader(Map<Integer, CapturedFrame> templates, int inkLevel, double minScore, int gapPx) {
        if (templates == null) throw new IllegalArgumentException("templates must not be null");
        if (inkLevel < 1 || inkLevel > 255) throw new IllegalArgumentException("inkLevel must be 1..255");
        if (minScore <= 0 || minScore > 1) throw new IllegalArgumentException("minScore must be in (0, 1]");
        if (gapPx < 2) throw new IllegalArgumentException("gapPx must be >= 2");
        this.inkLevel = inkLevel;
        this.minScore = minScore;
        this.gapPx = gapPx;
        Map<Integer, boolean[][]> t = new HashMap<>();
        for (int d = 0; d <= 9; d++) {
            CapturedFrame f = templates.get(d);
            if (f == null) throw new IllegalArgumentException("missing template for digit " + d);
            boolean[][] mask = trim(ink(f, inkLevel));
            if (mask.length == 0) throw new IllegalArgumentException("template " + d + " has no ink");
            t.put(d, mask);
        }
        this.templates = Map.copyOf(t);
    }

    public DigitTemplateCoordReader(Map<Integer, CapturedFrame> templates) {
        this(templates, DEFAULT_INK_LEVEL, DEFAULT_MIN_SCORE, DEFAULT_GAP_PX);
    }

    /** Loads {@code 0.png} .. {@code 9.png} from {@code dir}. */
    public static DigitTemplateCoordReader fromFolder(Path dir) throws IOException {
        Map<Integer, CapturedFrame> t = new HashMap<>();
        for (int d = 0; d <= 9; d++) {
            Path p = dir.resolve(d + ".png");
            if (!Files.exists(p)) throw new IOException("missing digit template " + p);
            BufferedImage img;
            try (InputStream in = Files.newInputStream(p)) {
                img = javax.imageio.ImageIO.read(in);
            }
            if (img == null) throw new IOException("not an image: " + p);
            t.put(d, toFrame(img));
        }
        return new DigitTemplateCoordReader(t);
    }

    static CapturedFrame toFrame(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        byte[] px = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = img.getRGB(x, y);
                int o = (y * w + x) * 3;
                px[o] = (byte) (rgb >> 16);
                px[o + 1] = (byte) (rgb >> 8);
                px[o + 2] = (byte) rgb;
            }
        }
        return new CapturedFrame(w, h, 0, px);
    }

    @Override
    public Optional<Coord> read(CapturedFrame crop) {
        List<Integer> numbers = readNumbers(crop);
        if (numbers.size() < 2) return Optional.empty();
        return Optional.of(new Coord(numbers.get(numbers.size() - 2), numbers.getLast()));
    }

    /** Every number found left to right (package-visible for tests). */
    List<Integer> readNumbers(CapturedFrame crop) {
        List<Integer> out = new ArrayList<>();
        if (crop == null) return out;
        boolean[][] ink = ink(crop, inkLevel);
        int h = crop.height(), w = crop.width();
        // Text line: rows that hold ink.
        int lineTop = -1, lineBottom = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (ink[y][x]) {
                    if (lineTop < 0) lineTop = y;
                    lineBottom = y;
                    break;
                }
            }
        }
        if (lineTop < 0) return out;
        int lineMid = (lineTop + lineBottom) / 2;

        StringBuilder digits = new StringBuilder();
        int x = 0, lastEnd = -1;
        while (x < w) {
            if (!columnHasInk(ink, x, h)) {
                x++;
                continue;
            }
            int start = x;
            while (x < w && columnHasInk(ink, x, h)) x++;
            int end = x - 1;
            if (lastEnd >= 0 && start - lastEnd - 1 >= gapPx) flush(digits, out);
            lastEnd = end;
            boolean[][] glyph = trim(cut(ink, start, end, h));
            int glyphTop = topOf(ink, start, end, h);
            if (glyphTop > lineMid) { // comma or dot below the middle of the line
                flush(digits, out);
                continue;
            }
            int d = classify(glyph);
            if (d < 0) flush(digits, out);
            else digits.append((char) ('0' + d));
        }
        flush(digits, out);
        return out;
    }

    private static void flush(StringBuilder digits, List<Integer> out) {
        if (digits.isEmpty()) return;
        if (digits.length() <= 6) out.add(Integer.parseInt(digits.toString()));
        digits.setLength(0);
    }

    /** Best digit for a glyph, or -1 when no template overlaps it well enough. */
    int classify(boolean[][] glyph) {
        int best = -1;
        double bestScore = minScore;
        for (int d = 0; d <= 9; d++) {
            double s = score(glyph, templates.get(d));
            if (s >= bestScore) {
                bestScore = s;
                best = d;
            }
        }
        return best;
    }

    /** Intersection over union of two masks, best over shifts of -1..1 pixels on both axes. */
    static double score(boolean[][] a, boolean[][] b) {
        if (a.length == 0 || b.length == 0) return 0;
        int ah = a.length, aw = a[0].length, bh = b.length, bw = b[0].length;
        if (Math.abs(ah - bh) > 2 || Math.abs(aw - bw) > 2) return 0;
        double best = 0;
        for (int oy = -1; oy <= 1; oy++) {
            for (int ox = -1; ox <= 1; ox++) {
                int inter = 0, union = 0;
                int y0 = Math.min(0, oy), y1 = Math.max(ah, bh + oy);
                int x0 = Math.min(0, ox), x1 = Math.max(aw, bw + ox);
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        boolean pa = y >= 0 && y < ah && x >= 0 && x < aw && a[y][x];
                        int by = y - oy, bx = x - ox;
                        boolean pb = by >= 0 && by < bh && bx >= 0 && bx < bw && b[by][bx];
                        if (pa && pb) inter++;
                        if (pa || pb) union++;
                    }
                }
                if (union > 0) best = Math.max(best, (double) inter / union);
            }
        }
        return best;
    }

    static boolean[][] ink(CapturedFrame f, int level) {
        boolean[][] m = new boolean[f.height()][f.width()];
        for (int y = 0; y < f.height(); y++) {
            for (int x = 0; x < f.width(); x++) {
                int v = Math.max(f.red(x, y), Math.max(f.green(x, y), f.blue(x, y)));
                m[y][x] = v >= level;
            }
        }
        return m;
    }

    private static boolean columnHasInk(boolean[][] ink, int x, int h) {
        for (int y = 0; y < h; y++) if (ink[y][x]) return true;
        return false;
    }

    private static int topOf(boolean[][] ink, int x0, int x1, int h) {
        for (int y = 0; y < h; y++) {
            for (int x = x0; x <= x1; x++) if (ink[y][x]) return y;
        }
        return h;
    }

    private static boolean[][] cut(boolean[][] ink, int x0, int x1, int h) {
        boolean[][] out = new boolean[h][x1 - x0 + 1];
        for (int y = 0; y < h; y++) System.arraycopy(ink[y], x0, out[y], 0, x1 - x0 + 1);
        return out;
    }

    /** The mask cut to its ink bounding box (empty array when there is no ink). */
    static boolean[][] trim(boolean[][] m) {
        int top = -1, bottom = -1, left = Integer.MAX_VALUE, right = -1;
        for (int y = 0; y < m.length; y++) {
            for (int x = 0; x < m[y].length; x++) {
                if (!m[y][x]) continue;
                if (top < 0) top = y;
                bottom = y;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        if (top < 0) return new boolean[0][0];
        boolean[][] out = new boolean[bottom - top + 1][right - left + 1];
        for (int y = top; y <= bottom; y++) System.arraycopy(m[y], left, out[y - top], 0, right - left + 1);
        return out;
    }
}
