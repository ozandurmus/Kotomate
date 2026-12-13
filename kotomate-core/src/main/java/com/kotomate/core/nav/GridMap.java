package com.kotomate.core.nav;

import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * What is known about a zone's walkable ground, on a grid of {@code cellSize} game units. Only places the player has
 * actually walked are walkable: each recorded route marks the cells along every segment between two waypoints.
 * Cells found blocked (the player got stuck there) stay blocked even if a route crosses them later.
 * Cell coordinates are {@link Coord}s too ({@link #cellOf(Coord)} / {@link #centerOf(Coord)}).
 */
public final class GridMap {
    private final int cellSize;
    private final Set<Coord> walkable = new HashSet<>();
    private final Set<Coord> blocked = new HashSet<>();

    public GridMap(int cellSize) {
        if (cellSize < 1) throw new IllegalArgumentException("cellSize must be >= 1");
        this.cellSize = cellSize;
    }

    public static GridMap fromRoutes(Collection<Route> routes, int cellSize) {
        GridMap m = new GridMap(cellSize);
        if (routes != null) for (Route r : routes) m.addRoute(r);
        return m;
    }

    public int cellSize() {
        return cellSize;
    }

    public Coord cellOf(Coord world) {
        return new Coord(Math.floorDiv(world.x(), cellSize), Math.floorDiv(world.y(), cellSize));
    }

    public Coord centerOf(Coord cell) {
        return new Coord(cell.x() * cellSize + cellSize / 2, cell.y() * cellSize + cellSize / 2);
    }

    public void addRoute(Route r) {
        var pts = r.waypoints();
        if (pts.size() == 1) markWalkable(pts.getFirst());
        for (int i = 1; i < pts.size(); i++) markSegment(pts.get(i - 1), pts.get(i));
    }

    /** Marks every cell on the straight line between two world points (Bresenham on the cell grid). */
    public void markSegment(Coord a, Coord b) {
        Coord c0 = cellOf(a);
        Coord c1 = cellOf(b);
        int x = c0.x(), y = c0.y();
        int dx = Math.abs(c1.x() - x), dy = -Math.abs(c1.y() - y);
        int sx = x < c1.x() ? 1 : -1, sy = y < c1.y() ? 1 : -1;
        int err = dx + dy;
        while (true) {
            walkable.add(new Coord(x, y));
            if (x == c1.x() && y == c1.y()) break;
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y += sy;
            }
        }
    }

    public void markWalkable(Coord world) {
        walkable.add(cellOf(world));
    }

    public void markBlocked(Coord world) {
        blocked.add(cellOf(world));
    }

    /** True when the cell (cell coordinates) was walked and is not blocked. */
    public boolean isWalkableCell(Coord cell) {
        return walkable.contains(cell) && !blocked.contains(cell);
    }

    public boolean isWalkable(Coord world) {
        return isWalkableCell(cellOf(world));
    }

    public int walkableCount() {
        int n = 0;
        for (Coord c : walkable) if (!blocked.contains(c)) n++;
        return n;
    }

    /** The walkable cell nearest to {@code cell} within {@code maxRadius} cells (ring search), if any. */
    public Optional<Coord> nearestWalkableCell(Coord cell, int maxRadius) {
        if (isWalkableCell(cell)) return Optional.of(cell);
        for (int r = 1; r <= maxRadius; r++) {
            Coord best = null;
            double bestD = Double.MAX_VALUE;
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    Coord c = new Coord(cell.x() + dx, cell.y() + dy);
                    if (!isWalkableCell(c)) continue;
                    double d = c.distance(cell);
                    if (d < bestD) {
                        bestD = d;
                        best = c;
                    }
                }
            }
            if (best != null) return Optional.of(best);
        }
        return Optional.empty();
    }
}
