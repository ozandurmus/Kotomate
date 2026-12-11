package com.kotomate.core.nav;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a stream of coordinate readings into route waypoints while the player walks. A reading becomes a waypoint
 * once the player is at least {@code minStep} units from the last waypoint. A reading that would need more than
 * {@code maxSpeed} units per second from the last accepted reading is treated as a misread and dropped; after
 * {@link #REANCHOR_AFTER} such readings in a row that agree with each other (a real jump, such as a teleport) the
 * recorder accepts the new place.
 */
public final class RouteRecorder {
    /** Agreeing out-of-range readings in a row after which the jump is taken as real. */
    public static final int REANCHOR_AFTER = 3;
    /** Shortest time used for the speed check, so two readings in the same millisecond are not "infinitely fast". */
    static final long MIN_DT_MS = 100;

    private final double minStep;
    private final double maxSpeed;
    private final List<Coord> points = new ArrayList<>();
    private Coord lastSeen;
    private long lastSeenMs;
    private Coord suspect;
    private long suspectMs;
    private int suspectCount;
    private int dropped;

    /**
     * @param minStep  units the player must move from the last waypoint before a new one is added (>= 1)
     * @param maxSpeed most units per second a walking or running player can cover (> 0)
     */
    public RouteRecorder(double minStep, double maxSpeed) {
        if (minStep < 1) throw new IllegalArgumentException("minStep must be >= 1");
        if (maxSpeed <= 0) throw new IllegalArgumentException("maxSpeed must be > 0");
        this.minStep = minStep;
        this.maxSpeed = maxSpeed;
    }

    /** Feeds one reading; returns true when it was added as a waypoint. A null reading (unreadable) is ignored. */
    public synchronized boolean offer(Coord c, long nowMs) {
        if (c == null) return false;
        if (lastSeen != null && !plausible(lastSeen, lastSeenMs, c, nowMs)) {
            if (suspect != null && plausible(suspect, suspectMs, c, nowMs)) {
                suspectCount++;
            } else {
                suspectCount = 1;
            }
            suspect = c;
            suspectMs = nowMs;
            if (suspectCount < REANCHOR_AFTER) {
                dropped++;
                return false;
            }
        }
        suspect = null;
        suspectCount = 0;
        lastSeen = c;
        lastSeenMs = nowMs;
        if (points.isEmpty() || points.getLast().distance(c) >= minStep) {
            points.add(c);
            return true;
        }
        return false;
    }

    private boolean plausible(Coord from, long fromMs, Coord to, long toMs) {
        long dt = Math.max(MIN_DT_MS, toMs - fromMs);
        return from.distance(to) <= maxSpeed * dt / 1000.0;
    }

    /** Adds the current place as the last waypoint even if it is closer than {@code minStep} (the destination). */
    public synchronized void finish() {
        if (lastSeen != null && (points.isEmpty() || !points.getLast().equals(lastSeen))) points.add(lastSeen);
    }

    public synchronized List<Coord> points() {
        return List.copyOf(points);
    }

    /** Readings dropped as implausible jumps. */
    public synchronized int dropped() {
        return dropped;
    }

    public synchronized Route toRoute(String name, String zone) {
        return new Route(name, zone, points);
    }

    public synchronized void reset() {
        points.clear();
        lastSeen = null;
        suspect = null;
        suspectCount = 0;
        dropped = 0;
    }
}
