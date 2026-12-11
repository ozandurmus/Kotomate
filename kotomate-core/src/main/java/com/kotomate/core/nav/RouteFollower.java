package com.kotomate.core.nav;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Decides where to walk next along a recorded route, from coordinate readings alone (no game input here: the
 * caller turns each {@link Command.MoveTo} into movement).
 *
 * <p><b>Joining.</b> The start is not fixed (after a town teleport the player appears somewhere around the town
 * tree). On the first reading the follower picks, over all route variants, the waypoint closest to the player and
 * joins there; when the player is already past that waypoint along its segment it joins at the next one, so it never
 * walks backwards. A player further than {@code maxJoinDistance} from every route fails instead of walking blind.
 *
 * <p><b>Getting around obstacles.</b> When the player has not moved for {@code stuckAfterMs} the cell just ahead
 * is marked blocked in the {@link GridMap}, and a detour is put in front of the current target, planned from the
 * place it first got stuck: back off {@code backoffUnits} away from the target, sidestep to one side (left on odd
 * attempts, right on even ones, {@code sidestepUnits} wide, twice as wide after both sides failed once), walk on
 * past the stuck place, then, when the map knows a way over walked ground, follow the A* path to the target. Reaching a real waypoint clears the attempt count; more than {@code maxAttempts} stucks
 * for the same waypoint fail with the place it got stuck.
 */
public final class RouteFollower {

    public record Settings(int arriveRadius, long stuckAfterMs, double minMove, int backoffUnits, int sidestepUnits,
                           int maxAttempts, double maxJoinDistance, long unreadableAfterMs) {
        public static final Settings DEFAULT = new Settings(2, 2_500, 1.0, 3, 6, 4, 40, 5_000);

        public Settings {
            if (arriveRadius < 1) throw new IllegalArgumentException("arriveRadius must be >= 1");
            if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be >= 1");
            if (backoffUnits < 0 || sidestepUnits < 1) throw new IllegalArgumentException("bad detour sizes");
        }

        public Settings withArriveRadius(int v) {
            return new Settings(v, stuckAfterMs, minMove, backoffUnits, sidestepUnits, maxAttempts, maxJoinDistance,
                    unreadableAfterMs);
        }
    }

    /** What to do now. */
    public sealed interface Command {
        /** Walk towards {@code target}; {@code detour} is true for an obstacle detour point. */
        record MoveTo(Coord target, boolean detour) implements Command {
        }

        /** The last waypoint is reached. */
        record Arrived() implements Command {
        }

        /** Nothing to do this tick (e.g. one unreadable coordinate). */
        record Wait() implements Command {
        }

        /** Give up; {@code reason} says why and where. */
        record Failed(String reason) implements Command {
        }
    }

    private record Target(Coord at, boolean waypoint) {
    }

    private final List<Route> variants;
    private final GridMap map;
    private final Settings s;
    private final StuckDetector stuck;
    private final Deque<Target> targets = new ArrayDeque<>();
    private Route chosen;
    private boolean joined;
    private Command finalCommand;
    private Target current;
    private int attempts;
    /** Where the player first got stuck on the way to the current waypoint; every detour is planned from here. */
    private Coord stuckOrigin;
    private int totalStucks;
    private long lastReadMs = -1;

    public RouteFollower(List<Route> variants, GridMap map, Settings settings) {
        if (variants == null || variants.isEmpty()) throw new IllegalArgumentException("no route");
        this.variants = List.copyOf(variants);
        this.map = map != null ? map : GridMap.fromRoutes(this.variants, 2);
        this.s = settings != null ? settings : Settings.DEFAULT;
        this.stuck = new StuckDetector(Math.max(1, s.stuckAfterMs()), s.minMove());
    }

    /** The variant that was joined (null before the first reading). */
    public Route chosenRoute() {
        return chosen;
    }

    public int attempts() {
        return attempts;
    }

    /** Stucks seen over the whole walk. */
    public int totalStucks() {
        return totalStucks;
    }

    public Command update(Coord cur, long nowMs) {
        if (finalCommand != null) return finalCommand;
        if (cur == null) {
            if (lastReadMs >= 0 && nowMs - lastReadMs >= s.unreadableAfterMs()) {
                return finish(new Command.Failed("koordinat okunamıyor (" + (nowMs - lastReadMs) + " ms)"));
            }
            if (lastReadMs < 0) lastReadMs = nowMs;
            return new Command.Wait();
        }
        lastReadMs = nowMs;
        if (!joined) {
            Command c = join(cur);
            if (c != null) return finish(c);
            joined = true;
        }
        // Drop every target already reached (a waypoint passed clears the attempt count).
        while (!targets.isEmpty() && targets.peekFirst().at().distance(cur) <= s.arriveRadius()) {
            Target t = targets.pollFirst();
            if (t.waypoint()) {
                attempts = 0;
                stuckOrigin = null;
            }
        }
        if (targets.isEmpty()) return finish(new Command.Arrived());
        Target front = targets.peekFirst();
        if (!front.equals(current)) {
            current = front;
            stuck.reset(cur, nowMs);
        } else if (stuck.update(cur, nowMs)) {
            totalStucks++;
            attempts++;
            if (attempts > s.maxAttempts()) {
                return finish(new Command.Failed("sıkıştı: " + cur.format() + " -> " + nextWaypoint().format()
                        + " (" + s.maxAttempts() + " deneme)"));
            }
            detour(cur);
            front = targets.peekFirst();
            current = front;
            stuck.reset(cur, nowMs);
        }
        return new Command.MoveTo(front.at(), !front.waypoint());
    }

    private Command finish(Command c) {
        finalCommand = c;
        return c;
    }

    private Coord nextWaypoint() {
        for (Target t : targets) if (t.waypoint()) return t.at();
        return targets.isEmpty() ? null : targets.peekLast().at();
    }

    private Command join(Coord cur) {
        Route best = null;
        int bestIdx = -1;
        double bestD = Double.MAX_VALUE;
        for (Route r : variants) {
            if (r.isEmpty()) continue;
            int i = r.nearestIndex(cur);
            double d = r.waypoints().get(i).distance(cur);
            if (d < bestD) {
                bestD = d;
                best = r;
                bestIdx = i;
            }
        }
        if (best == null) return new Command.Failed("rota boş");
        if (bestD > s.maxJoinDistance()) {
            return new Command.Failed("rotaya çok uzak: " + cur.format() + " (en yakın nokta "
                    + best.waypoints().get(bestIdx).format() + ")");
        }
        List<Coord> wp = best.waypoints();
        if (bestIdx < wp.size() - 1 && pastAlongSegment(wp.get(bestIdx), wp.get(bestIdx + 1), cur)) bestIdx++;
        chosen = best;
        for (int i = bestIdx; i < wp.size(); i++) targets.addLast(new Target(wp.get(i), true));
        return null;
    }

    /** True when {@code p} projects beyond {@code a} on the segment a->b (it is already on its way to b). */
    static boolean pastAlongSegment(Coord a, Coord b, Coord p) {
        double vx = b.x() - a.x(), vy = b.y() - a.y();
        double len2 = vx * vx + vy * vy;
        if (len2 == 0) return false;
        double t = ((p.x() - a.x()) * vx + (p.y() - a.y()) * vy) / len2;
        return t > 0;
    }

    private void detour(Coord cur) {
        Coord target = nextWaypoint();
        // Drop detour points left from an earlier attempt: the new detour starts from here.
        while (!targets.isEmpty() && !targets.peekFirst().waypoint()) targets.pollFirst();
        if (stuckOrigin == null) stuckOrigin = cur;
        Coord origin = stuckOrigin;
        double dx = target.x() - origin.x(), dy = target.y() - origin.y();
        double len = Math.hypot(dx, dy);
        if (len < 1e-9) {
            dx = 1;
            dy = 0;
            len = 1;
        }
        double ux = dx / len, uy = dy / len;
        int cell = map.cellSize();
        map.markBlocked(new Coord((int) Math.round(cur.x() + ux * cell), (int) Math.round(cur.y() + uy * cell)));
        // Left of the walking direction on odd attempts, right on even ones; wider after both sides failed.
        double side = attempts % 2 == 1 ? 1 : -1;
        int width = s.sidestepUnits() * ((attempts + 1) / 2);
        double px = -uy * side, py = ux * side;
        Coord back = new Coord((int) Math.round(origin.x() - ux * s.backoffUnits()),
                (int) Math.round(origin.y() - uy * s.backoffUnits()));
        Coord step = new Coord((int) Math.round(back.x() + px * width), (int) Math.round(back.y() + py * width));
        // Then straight on, past the place it got stuck, before heading for the waypoint again.
        double ahead = s.backoffUnits() + s.sidestepUnits();
        Coord pass = new Coord((int) Math.round(step.x() + ux * ahead), (int) Math.round(step.y() + uy * ahead));
        if (pass.distance(origin) > target.distance(origin)) pass = null; // the waypoint is closer than that
        Deque<Target> front = new ArrayDeque<>();
        if (s.backoffUnits() > 0) front.addLast(new Target(back, false));
        front.addLast(new Target(step, false));
        if (pass != null) front.addLast(new Target(pass, false));
        Coord from = pass != null ? pass : step;
        if (map.walkableCount() > 0) {
            AStar.findPath(map, from, target).ifPresent(path -> {
                // Inner points only: the target itself is already queued as a waypoint.
                for (int i = 1; i < path.size() - 1; i++) front.addLast(new Target(path.get(i), false));
            });
        }
        while (!front.isEmpty()) targets.addFirst(front.pollLast());
    }
}
