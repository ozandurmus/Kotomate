package com.kotomate.vision;

/**
 * Reads which member the party list shows as selected: the game draws a bright lime / yellow frame around the selected
 * member's box (bars and name). Used to confirm a TP click landed on the intended member before the TP key is pressed.
 */
public final class PartySelection {

    private PartySelection() {
    }

    /** True for the frame colours (#C0FF00, #FFFF00 and close shades). */
    static boolean isFramePixel(int r, int g, int b) {
        return g >= 220 && r >= 150 && b <= 80;
    }

    /**
     * True when the selection frame visible in {@code area} encloses the point ({@code x}, {@code y}). The frame is
     * recognised by its vertical edges: columns holding a long unbroken run of frame-coloured pixels. Bars and names
     * in a similar colour are horizontal and short, so they never form such an edge.
     */
    public static boolean framesPoint(CapturedFrame area, int x, int y) {
        if (area == null) return false;
        int minX = Integer.MAX_VALUE, maxX = -1, minY = Integer.MAX_VALUE, maxY = -1;
        for (int px = 0; px < area.width(); px++) {
            int run = 0, runStart = 0;
            for (int py = 0; py <= area.height(); py++) {
                boolean on = py < area.height() && isFramePixel(area.red(px, py), area.green(px, py), area.blue(px, py));
                if (on) {
                    if (run == 0) runStart = py;
                    run++;
                    continue;
                }
                if (run >= MIN_EDGE_RUN) {
                    minX = Math.min(minX, px);
                    maxX = Math.max(maxX, px);
                    minY = Math.min(minY, runStart);
                    maxY = Math.max(maxY, runStart + run - 1);
                }
                run = 0;
            }
        }
        if (maxX < 0 || maxX - minX < MIN_FRAME_WIDTH) return false; // need both the left and the right edge
        return x >= minX && x <= maxX && y >= minY && y <= maxY;
    }

    /** Shortest vertical run counted as a frame edge (a member box is ~50 px tall). */
    static final int MIN_EDGE_RUN = 25;
    /** Left and right edges must be at least this far apart. */
    static final int MIN_FRAME_WIDTH = 40;
}
