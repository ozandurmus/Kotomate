package com.kotomate.app.map;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Where a zone's map files live: {@code <zone>.png} (background, the game's own map), {@code <zone>.calib} (two
 * reference points) and {@code <zone>-points.csv} (named places). Kotomate ships these for some zones as resources
 * under {@code /maps/}; a file with the same name in the user folder ({@code ~/.kotomate/maps}, property
 * {@code kotomate.maps.dir} overrides) takes precedence, and everything the map window saves goes there. Nothing
 * here is downloaded.
 */
public final class ZoneMaps {
    /** Classpath folder of the bundled map files. */
    public static final String BUNDLED_DIR = "/maps/";
    /** Zones with bundled map files. */
    public static final List<String> BUNDLED_ZONES = List.of("karus-eslant");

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

    public static String backgroundName(String zone) {
        return slug(zone) + ".png";
    }

    public static String calibrationName(String zone) {
        return slug(zone) + ".calib";
    }

    public static String pointsName(String zone) {
        return slug(zone) + "-points.csv";
    }

    /** User file (may not exist); saving goes here. */
    public Path background(String zone) {
        return dir.resolve(backgroundName(zone));
    }

    public Path calibration(String zone) {
        return dir.resolve(calibrationName(zone));
    }

    public Path points(String zone) {
        return dir.resolve(pointsName(zone));
    }

    /** Opens a map file: the user's copy if present, else the bundled one, else null. Caller closes it. */
    public InputStream open(String fileName) throws IOException {
        Path user = dir.resolve(fileName);
        if (Files.isRegularFile(user)) return Files.newInputStream(user);
        return bundled(fileName);
    }

    /** "kullanıcı" / "gömülü" / null: where {@link #open} would read the file from. */
    public String source(String fileName) {
        if (Files.isRegularFile(dir.resolve(fileName))) return "kullanıcı";
        return ZoneMaps.class.getResource(BUNDLED_DIR + fileName) != null ? "gömülü" : null;
    }

    /** A bundled map file, or null. Caller closes it. */
    public static InputStream bundled(String fileName) {
        return ZoneMaps.class.getResourceAsStream(BUNDLED_DIR + fileName);
    }

    /** The zone's calibration, or null when there is none. */
    public MapCalibration loadCalibration(String zone) throws IOException {
        try (InputStream in = open(calibrationName(zone))) {
            return in == null ? null : MapCalibration.load(in, calibrationName(zone));
        }
    }

    /** The zone's named places (empty when there are none); unparsable lines are counted in {@code skipped}. */
    public List<MapPoint> loadPoints(String zone, int[] skipped) throws IOException {
        try (InputStream in = open(pointsName(zone))) {
            if (in == null) return List.of();
            return MapPoint.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList(), skipped);
        }
    }

    /**
     * Appends one named place to the user's points file. When there is none yet but a bundled one exists, the
     * bundled list is copied first, so the user file (which then overrides it) keeps every bundled place.
     */
    public void appendPoint(String zone, MapPoint.Type type, String name, String info,
                            com.kotomate.core.nav.Coord at) throws IOException {
        Path file = points(zone);
        Files.createDirectories(dir);
        if (!Files.exists(file)) {
            try (InputStream in = bundled(pointsName(zone))) {
                if (in != null) Files.write(file, in.readAllBytes());
                else Files.writeString(file, "type,name,info,x,y,incomplete_extra\n", StandardCharsets.UTF_8);
            }
        }
        String existing = Files.readString(file, StandardCharsets.UTF_8);
        String row = MapPoint.csvRow(type, name, info, at);
        String prefix = existing.isEmpty() || existing.endsWith("\n") ? "" : "\n";
        Files.writeString(file, prefix + row + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
    }

    /** Zones that have any map file (user folder or bundled), sorted. */
    public List<String> zones() throws IOException {
        TreeSet<String> out = new TreeSet<>();
        for (String z : BUNDLED_ZONES) {
            if (source(calibrationName(z)) != null || source(pointsName(z)) != null) out.add(z);
        }
        if (!Files.isDirectory(dir)) return List.copyOf(out);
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
