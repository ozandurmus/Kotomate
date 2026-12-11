package com.kotomate.core.nav;

/**
 * Says when the player has not really moved for a while although it should be walking: if no reading has been at
 * least {@code minMove} units away from the anchor (the place where it was last seen moving) for {@code stuckAfterMs},
 * it is stuck. Unreadable coordinates (null) do not count as movement, so a lost coordinate read also ends in
 * "stuck" instead of walking blind forever.
 */
public final class StuckDetector {
    private final long stuckAfterMs;
    private final double minMove;
    private Coord anchor;
    private long anchorMs;
    private boolean started;

    public StuckDetector(long stuckAfterMs, double minMove) {
        if (stuckAfterMs <= 0) throw new IllegalArgumentException("stuckAfterMs must be > 0");
        if (minMove <= 0) throw new IllegalArgumentException("minMove must be > 0");
        this.stuckAfterMs = stuckAfterMs;
        this.minMove = minMove;
    }

    /** Starts (or restarts) watching from now, e.g. when a new walk command is sent. */
    public synchronized void reset(Coord at, long nowMs) {
        anchor = at;
        anchorMs = nowMs;
        started = true;
    }

    /** Feeds one reading; returns true when the player counts as stuck. */
    public synchronized boolean update(Coord c, long nowMs) {
        if (!started) reset(c, nowMs);
        if (c != null && (anchor == null || anchor.distance(c) >= minMove)) {
            anchor = c;
            anchorMs = nowMs;
            return false;
        }
        return nowMs - anchorMs >= stuckAfterMs;
    }

    /** Time since the player was last seen moving (0 before the first reading). */
    public synchronized long stillForMs(long nowMs) {
        return started ? nowMs - anchorMs : 0;
    }
}
