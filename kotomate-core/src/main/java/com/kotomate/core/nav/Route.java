package com.kotomate.core.nav;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A recorded walk: the waypoints in walking order, the zone it was recorded in and a name that is also its file
 * name ({@code <name>.route}), so only letters, digits, '-' and '_' are allowed.
 */
public record Route(String name, String zone, List<Coord> waypoints) {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    public Route {
        if (!isValidName(name)) throw new IllegalArgumentException("bad route name: " + name);
        zone = zone == null ? "" : zone.trim();
        if (waypoints == null) throw new IllegalArgumentException("waypoints must not be null");
        waypoints = List.copyOf(waypoints);
    }

    public static boolean isValidName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    public boolean isEmpty() {
        return waypoints.isEmpty();
    }

    public Coord start() {
        return waypoints.isEmpty() ? null : waypoints.getFirst();
    }

    public Coord end() {
        return waypoints.isEmpty() ? null : waypoints.getLast();
    }

    /** Index of the waypoint closest to {@code c} (-1 for an empty route). */
    public int nearestIndex(Coord c) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < waypoints.size(); i++) {
            double d = waypoints.get(i).distance(c);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Sum of the segment lengths. */
    public double length() {
        double sum = 0;
        for (int i = 1; i < waypoints.size(); i++) sum += waypoints.get(i - 1).distance(waypoints.get(i));
        return sum;
    }
}
