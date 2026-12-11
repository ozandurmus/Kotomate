package com.kotomate.core.nav;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Keeps routes as small text files, one per route ({@code <dir>/<name>.route}):
 * <pre>
 * # Kotomate route
 * name=sundries
 * zone=Karus
 * 637,105
 * 640,108
 * </pre>
 * The default folder is {@code ~/.kotomate/routes} (system property {@code kotomate.routes.dir} overrides it). A save
 * writes a temp file and moves it into place, like the profile.
 */
public final class RouteStore {
    static final String EXT = ".route";
    private final Path dir;

    public RouteStore(Path dir) {
        if (dir == null) throw new IllegalArgumentException("dir must not be null");
        this.dir = dir;
    }

    public static Path defaultDir() {
        String override = System.getProperty("kotomate.routes.dir");
        if (override != null && !override.isBlank()) return Path.of(override);
        return Path.of(System.getProperty("user.home"), ".kotomate", "routes");
    }

    public static RouteStore openDefault() {
        return new RouteStore(defaultDir());
    }

    public Path dir() {
        return dir;
    }

    Path fileOf(String name) {
        if (!Route.isValidName(name)) throw new IllegalArgumentException("bad route name: " + name);
        return dir.resolve(name + EXT);
    }

    public void save(Route route) throws IOException {
        Files.createDirectories(dir);
        Path path = fileOf(route.name());
        Path tmp = dir.resolve(route.name() + EXT + ".tmp");
        try (BufferedWriter w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            w.write("# Kotomate route\n");
            w.write("name=" + route.name() + "\n");
            w.write("zone=" + route.zone() + "\n");
            for (Coord c : route.waypoints()) w.write(c.format() + "\n");
        }
        try {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The route, or empty when no such file exists. Bad lines make the load fail rather than walk a wrong path. */
    public Optional<Route> load(String name) throws IOException {
        Path path = fileOf(name);
        if (!Files.exists(path)) return Optional.empty();
        return Optional.of(parse(name, Files.readAllLines(path, StandardCharsets.UTF_8)));
    }

    static Route parse(String fileName, List<String> lines) throws IOException {
        String name = fileName;
        String zone = "";
        List<Coord> pts = new ArrayList<>();
        int n = 0;
        for (String raw : lines) {
            n++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("name=")) {
                name = line.substring(5).strip();
            } else if (line.startsWith("zone=")) {
                zone = line.substring(5).strip();
            } else {
                try {
                    pts.add(Coord.parse(line));
                } catch (IllegalArgumentException e) {
                    throw new IOException("route " + fileName + " line " + n + ": " + e.getMessage(), e);
                }
            }
        }
        try {
            return new Route(name, zone, pts);
        } catch (IllegalArgumentException e) {
            throw new IOException("route " + fileName + ": " + e.getMessage(), e);
        }
    }

    /** Names of the saved routes, sorted. */
    public List<String> list() throws IOException {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + EXT)) {
            for (Path p : ds) {
                String f = p.getFileName().toString();
                String name = f.substring(0, f.length() - EXT.length());
                if (Route.isValidName(name)) out.add(name);
            }
        }
        out.sort(null);
        return out;
    }

    /**
     * All recordings of one destination: {@code base} itself and every {@code base_N} (N a number), e.g. the same
     * walk recorded from different spawn spots around the town tree. Sorted by name.
     */
    public List<Route> loadVariants(String base) throws IOException {
        if (!Route.isValidName(base)) throw new IllegalArgumentException("bad route name: " + base);
        List<Route> out = new ArrayList<>();
        for (String name : list()) {
            if (name.equals(base) || isVariantOf(name, base)) load(name).ifPresent(out::add);
        }
        return out;
    }

    static boolean isVariantOf(String name, String base) {
        if (!name.startsWith(base + "_")) return false;
        String n = name.substring(base.length() + 1);
        return !n.isEmpty() && n.chars().allMatch(Character::isDigit);
    }

    /** First free name for a new recording of {@code base}: {@code base}, then {@code base_2}, {@code base_3}... */
    public String nextVariantName(String base) throws IOException {
        if (!Route.isValidName(base)) throw new IllegalArgumentException("bad route name: " + base);
        List<String> names = list();
        if (!names.contains(base)) return base;
        for (int i = 2; ; i++) {
            String n = base + "_" + i;
            if (!names.contains(n)) return n;
        }
    }

    /** Every saved route that loads cleanly (for building a {@link GridMap}). */
    public List<Route> loadAll() throws IOException {
        List<Route> out = new ArrayList<>();
        for (String name : list()) load(name).ifPresent(out::add);
        return out;
    }
}
