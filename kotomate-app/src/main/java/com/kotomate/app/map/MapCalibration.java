package com.kotomate.app.map;

import com.kotomate.core.nav.Coord;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Ties a map image to game coordinates with two reference points (image pixel and the game coordinate shown there).
 * Each axis is mapped linearly on its own, so a map whose game Y grows upwards while image Y grows downwards works
 * without special cases. The two points must differ on both axes.
 */
public record MapCalibration(Ref a, Ref b) {

    /** One reference: image pixel (px, py) shows game coordinate {@code game}. */
    public record Ref(double px, double py, Coord game) {
    }

    public MapCalibration {
        if (a == null || b == null) throw new IllegalArgumentException("two reference points are needed");
        if (a.game().x() == b.game().x() || a.game().y() == b.game().y()) {
            throw new IllegalArgumentException("reference points must differ in both game x and y");
        }
        if (a.px() == b.px() || a.py() == b.py()) {
            throw new IllegalArgumentException("reference points must differ in both image x and y");
        }
    }

    /**
     * Without a background image: game (0..size) drawn into a {@code canvas} square, north (larger y) up. This is a
     * guess of the game's axis directions until a real calibration replaces it.
     */
    public static MapCalibration plain(int size, double canvas) {
        return new MapCalibration(new Ref(0, canvas, new Coord(0, 0)), new Ref(canvas, 0, new Coord(size, size)));
    }

    public double[] toPixel(Coord g) {
        double sx = (b.px() - a.px()) / (b.game().x() - a.game().x());
        double sy = (b.py() - a.py()) / (b.game().y() - a.game().y());
        return new double[]{a.px() + (g.x() - a.game().x()) * sx, a.py() + (g.y() - a.game().y()) * sy};
    }

    public Coord toGame(double px, double py) {
        double gx = a.game().x() + (px - a.px()) * (b.game().x() - a.game().x()) / (b.px() - a.px());
        double gy = a.game().y() + (py - a.py()) * (b.game().y() - a.game().y()) / (b.py() - a.py());
        return new Coord((int) Math.round(gx), (int) Math.round(gy));
    }

    public void save(Path file) throws IOException {
        Properties p = new Properties();
        put(p, "a", a);
        put(p, "b", b);
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        try (OutputStream out = Files.newOutputStream(file)) {
            p.store(out, "Kotomate map calibration");
        }
    }

    public static MapCalibration load(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return load(in, file.toString());
        }
    }

    /** Reads a calibration from a stream (a bundled resource); {@code name} is for the error message. */
    public static MapCalibration load(InputStream in, String name) throws IOException {
        Properties p = new Properties();
        p.load(in);
        try {
            return new MapCalibration(get(p, "a"), get(p, "b"));
        } catch (RuntimeException e) {
            throw new IOException("bad calibration " + name + ": " + e.getMessage(), e);
        }
    }

    private static void put(Properties p, String k, Ref r) {
        p.setProperty(k + ".px", String.format(Locale.ROOT, "%.2f", r.px()));
        p.setProperty(k + ".py", String.format(Locale.ROOT, "%.2f", r.py()));
        p.setProperty(k + ".x", Integer.toString(r.game().x()));
        p.setProperty(k + ".y", Integer.toString(r.game().y()));
    }

    private static Ref get(Properties p, String k) {
        return new Ref(Double.parseDouble(p.getProperty(k + ".px")), Double.parseDouble(p.getProperty(k + ".py")),
                new Coord(Integer.parseInt(p.getProperty(k + ".x")), Integer.parseInt(p.getProperty(k + ".y"))));
    }
}
