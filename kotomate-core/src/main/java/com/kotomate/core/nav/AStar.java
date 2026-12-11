package com.kotomate.core.nav;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;

/**
 * Shortest path over the known-walkable cells of a {@link GridMap}, 8 neighbours (diagonal steps cost sqrt 2), octile
 * heuristic. Start and goal are snapped to the nearest walkable cell within {@code snapRadius} cells; a goal that
 * cannot be reached over walked ground gives an empty result rather than a guess.
 */
public final class AStar {
    /** Default snap distance (cells) for start/goal points that are just off a walked line. */
    public static final int DEFAULT_SNAP = 3;
    /** Upper bound on expanded cells, so a huge map can never hang the caller. */
    static final int MAX_EXPANSIONS = 200_000;
    private static final double DIAG = Math.sqrt(2);

    private AStar() {
    }

    public static Optional<List<Coord>> findPath(GridMap map, Coord startWorld, Coord goalWorld) {
        return findPath(map, startWorld, goalWorld, DEFAULT_SNAP);
    }

    /** Path in world coordinates (cell centres), from start to goal inclusive; the last point is {@code goalWorld}. */
    public static Optional<List<Coord>> findPath(GridMap map, Coord startWorld, Coord goalWorld, int snapRadius) {
        var s = map.nearestWalkableCell(map.cellOf(startWorld), snapRadius);
        var g = map.nearestWalkableCell(map.cellOf(goalWorld), snapRadius);
        if (s.isEmpty() || g.isEmpty()) return Optional.empty();
        var cells = findCellPath(map, s.get(), g.get());
        if (cells.isEmpty()) return Optional.empty();
        List<Coord> out = new ArrayList<>();
        for (Coord c : cells.get()) out.add(map.centerOf(c));
        out.set(out.size() - 1, goalWorld);
        return Optional.of(out);
    }

    private record Node(Coord cell, double f) {
    }

    static Optional<List<Coord>> findCellPath(GridMap map, Coord start, Coord goal) {
        if (!map.isWalkableCell(start) || !map.isWalkableCell(goal)) return Optional.empty();
        Map<Coord, Double> gScore = new HashMap<>();
        Map<Coord, Coord> cameFrom = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        gScore.put(start, 0.0);
        open.add(new Node(start, h(start, goal)));
        int expansions = 0;
        while (!open.isEmpty()) {
            Node n = open.poll();
            Coord cur = n.cell;
            double gCur = gScore.get(cur);
            if (n.f > gCur + h(cur, goal) + 1e-9) continue; // stale entry
            if (cur.equals(goal)) return Optional.of(rebuild(cameFrom, cur));
            if (++expansions > MAX_EXPANSIONS) return Optional.empty();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (dx == 0 && dy == 0) continue;
                    Coord nb = new Coord(cur.x() + dx, cur.y() + dy);
                    if (!map.isWalkableCell(nb)) continue;
                    double tentative = gCur + (dx != 0 && dy != 0 ? DIAG : 1.0);
                    Double old = gScore.get(nb);
                    if (old == null || tentative < old - 1e-9) {
                        gScore.put(nb, tentative);
                        cameFrom.put(nb, cur);
                        open.add(new Node(nb, tentative + h(nb, goal)));
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** Octile distance. */
    static double h(Coord a, Coord b) {
        int dx = Math.abs(a.x() - b.x()), dy = Math.abs(a.y() - b.y());
        return Math.max(dx, dy) + (DIAG - 1) * Math.min(dx, dy);
    }

    private static List<Coord> rebuild(Map<Coord, Coord> cameFrom, Coord end) {
        List<Coord> path = new ArrayList<>();
        Coord c = end;
        while (c != null) {
            path.add(c);
            c = cameFrom.get(c);
        }
        Collections.reverse(path);
        return path;
    }
}
