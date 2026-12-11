package com.kotomate.app.map;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Where a zone's map files live ({@code ~/.kotomate/maps}, property {@code kotomate.maps.dir} overrides):
 * {@code <zone>.png} (background, captured by the user from the game's own map), {@code <zone>.calib} (two
 * reference points) and {@code <zone>-points.csv} (named places). Nothing here is downloaded.
 */
public final class ZoneMaps {
    private final Path dir;

    public ZoneMaps(Path dir) {
        this.dir = dir;
    }

    public static ZoneMaps openDefault() {
        String o = System.getProperty("kotomate.maps.dir");
        return new ZoneMaps(o != null && !o.isBlank() ? Path.of(o)
                : Path.of(System.getProperty("user.home"), ".kotomate", "maps"));
    }

    public Path dir() {
        return dir;
    }

    /** "Karus Eslant" -> "karus-eslant". */
    public static String slug(String zone) {
        String s = zone == null ? "" : zone.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        return s.replaceAll("^-+|-+$", "");
    }

    public Path background(String zone) {
        return dir.resolve(slug(zone) + ".png");
    }

    public Path calibration(String zone) {
        return dir.resolve(slug(zone) + ".calib");
    }

    public Path points(String zone) {
        return dir.resolve(slug(zone) + "-points.csv");
    }

    /** Zones that have any map file, sorted. */
    public List<String> zones() throws IOException {
        TreeSet<String> out = new TreeSet<>();
        if (!Files.isDirectory(dir)) return List.of();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String f = p.getFileName().toString();
                if (f.endsWith("-points.csv")) out.add(f.substring(0, f.length() - "-points.csv".length()));
                else if (f.endsWith(".png")) out.add(f.substring(0, f.length() - 4));
                else if (f.endsWith(".calib")) out.add(f.substring(0, f.length() - 6));
            }
        }
        return List.copyOf(out);
    }
}
