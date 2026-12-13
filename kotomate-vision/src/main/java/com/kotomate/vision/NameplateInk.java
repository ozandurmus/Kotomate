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

    private NameplateInk() {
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
