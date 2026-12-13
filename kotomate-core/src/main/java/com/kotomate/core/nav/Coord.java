package com.kotomate.core.nav;

/** A position in game units, as shown by the game's coordinate text ("Karus 637, 105"). */
public record Coord(int x, int y) {

    /** Straight-line distance. */
    public double distance(Coord o) {
        return Math.hypot((double) x - o.x, (double) y - o.y);
    }

    /** Largest of the two axis differences (8-neighbour steps on a grid). */
    public int chebyshev(Coord o) {
        return Math.max(Math.abs(x - o.x), Math.abs(y - o.y));
    }

    /** "637,105". */
    public String format() {
        return x + "," + y;
    }

    /** Parses "637,105" or "637, 105" (spaces allowed around the comma). */
    public static Coord parse(String s) {
        if (s == null) throw new IllegalArgumentException("coord must not be null");
        String[] parts = s.split(",");
        if (parts.length != 2) throw new IllegalArgumentException("not a coord: " + s);
        try {
            return new Coord(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a coord: " + s, e);
        }
    }
}
