package com.kotomate.vision;

import java.util.BitSet;

/**
 * The text of the target nameplate as a pixel mask, to tell whether the same target is still selected. Mob names are
 * drawn white or orange/yellow above a red HP bar. A pixel counts as name text when it is near white (all channels
 * high) or orange/yellow (red high, green medium or more, blue low). That leaves out the red bar (green low), the
 * frame and the sky (a light lavender sky has blue high). Checked on a "Scorpion" plate and the Keilean template
 * (orange 219,127,46).
 */
public final class NameplateInk {
    static final int WHITE_MIN = 200;
    static final int ORANGE_MIN_RED = 200;
    static final int ORANGE_MIN_GREEN = 100;
    static final int ORANGE_MAX_BLUE = 120;

    /** Red fill of the target's HP bar (measured about 200,40,40); the orange name text has more green. */
    static final int BAR_MIN_RED = 140;
    static final int BAR_MAX_GREEN = 80;
    static final int BAR_MAX_BLUE = 80;
    /** Fewer red bar pixels than this: no target selected (or it is dead: its bar has emptied). */
    public static final int MIN_BAR_PIXELS = 12;

    private NameplateInk() {
    }

    /** Pixels of the region that look like the target HP bar's red fill. */
    public static int barPixels(CapturedFrame frame, int x, int y, int width, int height) {
        if (frame == null) return 0;
        int n = 0;
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < width; dx++) {
                int px = x + dx;
                int py = y + dy;
                if (!frame.inBounds(px, py)) continue;
                if (frame.red(px, py) >= BAR_MIN_RED && frame.green(px, py) <= BAR_MAX_GREEN
                        && frame.blue(px, py) <= BAR_MAX_BLUE) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * The name mask when a target with HP left is selected (its red HP bar is shown), else an empty mask. Without
     * the bar check, steady bright pixels that are not a nameplate (another window over the game, UI text) would
     * look like a target that never goes away.
     */
    public static BitSet targetMask(CapturedFrame frame, int x, int y, int width, int height) {
        if (barPixels(frame, x, y, width, height) < MIN_BAR_PIXELS) return new BitSet();
        return mask(frame, x, y, width, height);
    }

    /** One bit per pixel of the region (row by row) that looks like name text; empty when the region is off-frame. */
    public static BitSet mask(CapturedFrame frame, int x, int y, int width, int height) {
        BitSet bits = new BitSet(Math.max(0, width * height));
        if (frame == null || width <= 0 || height <= 0) return bits;
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < width; dx++) {
                int px = x + dx;
                int py = y + dy;
                if (!frame.inBounds(px, py)) continue;
                int r = frame.red(px, py);
                int g = frame.green(px, py);
                int b = frame.blue(px, py);
                boolean white = Math.min(r, Math.min(g, b)) >= WHITE_MIN;
                boolean orange = r >= ORANGE_MIN_RED && g >= ORANGE_MIN_GREEN && b <= ORANGE_MAX_BLUE;
                if (white || orange) bits.set(dy * width + dx);
            }
        }
        return bits;
    }
}
