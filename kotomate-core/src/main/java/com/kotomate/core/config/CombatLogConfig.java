package com.kotomate.core.config;

import com.kotomate.core.config.ProfileConfig.Rect;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Combat log reading ("Savaş logu"), kept in {@code combatlog.properties} next to the profile and shared by the
 * Asas and the Warrior farm. The game's Info box (right side) is read by OCR while the melee combo runs: which
 * skill was used, MP/SP spent and the damage done. From that the skill rate, damage per second and the "sekme"
 * rate are measured (a skill hit far weaker than usual: the skill did not land, only a plain hit went out).
 *
 * @param enabled       reading on / off
 * @param area          the Info box, in the coordinates of the captured game frame; null: not picked yet
 * @param intervalMs    how often the box is read (an OCR run takes about 100-300 ms, a new read starts only when
 *                      the previous one is done)
 * @param sekmePercent  a skill hit below this share (%) of the usual (median) skill damage counts as "sekme"
 * @param sekmeFloor    a skill hit below this damage counts as "sekme" once the usual damage is known
 * @param windowS       the rolling window of the live numbers, in seconds
 */
public record CombatLogConfig(boolean enabled, Rect area, long intervalMs, double sekmePercent, int sekmeFloor,
                              int windowS) {
    public static final long MIN_INTERVAL_MS = 100;

    public CombatLogConfig {
        if (area != null && (area.width() < 8 || area.height() < 8)) area = null;
        intervalMs = Math.max(MIN_INTERVAL_MS, intervalMs);
        sekmePercent = Double.isNaN(sekmePercent) ? 15 : Math.max(1, Math.min(90, sekmePercent));
        sekmeFloor = Math.max(0, sekmeFloor);
        windowS = Math.max(5, Math.min(600, windowS));
    }

    /** Off, no area, read every 200 ms, sekme below 15% of the usual skill hit or below 100, 30 s window. */
    public static CombatLogConfig defaults() {
        return new CombatLogConfig(false, null, 200, 15, 100, 30);
    }

    public CombatLogConfig withEnabled(boolean v) {
        return new CombatLogConfig(v, area, intervalMs, sekmePercent, sekmeFloor, windowS);
    }

    public CombatLogConfig withArea(Rect v) {
        return new CombatLogConfig(enabled, v, intervalMs, sekmePercent, sekmeFloor, windowS);
    }

    /** Reading can run: on and an area picked. */
    public boolean ready() {
        return enabled && area != null;
    }

    // ---- persistence --------------------------------------------------------------------------

    /** {@code combatlog.properties} next to the profile file (so a test profile path also moves it). */
    public static Path defaultPath() {
        return ProfileConfig.defaultPath().resolveSibling("combatlog.properties");
    }

    public static CombatLogConfig load() {
        return load(defaultPath());
    }

    /** Reads the file; a missing or unreadable file gives the defaults, a bad value its default. */
    public static CombatLogConfig load(Path path) {
        CombatLogConfig d = defaults();
        if (path == null || !Files.exists(path)) return d;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException | RuntimeException e) {
            return d;
        }
        return new CombatLogConfig(
                Boolean.parseBoolean(p.getProperty("combatlog.enabled", Boolean.toString(d.enabled()))),
                rect(p.getProperty("combatlog.area", "")),
                lng(p, "combatlog.intervalMs", d.intervalMs()),
                dbl(p, "combatlog.sekmePercent", d.sekmePercent()),
                (int) lng(p, "combatlog.sekmeFloor", d.sekmeFloor()),
                (int) lng(p, "combatlog.windowS", d.windowS()));
    }

    public void save() throws IOException {
        save(defaultPath());
    }

    public void save(Path path) throws IOException {
        Properties p = new Properties();
        p.setProperty("combatlog.enabled", Boolean.toString(enabled));
        p.setProperty("combatlog.area", area == null ? ""
                : area.x() + "," + area.y() + "," + area.width() + "," + area.height());
        p.setProperty("combatlog.intervalMs", Long.toString(intervalMs));
        p.setProperty("combatlog.sekmePercent", Double.toString(sekmePercent));
        p.setProperty("combatlog.sekmeFloor", Integer.toString(sekmeFloor));
        p.setProperty("combatlog.windowS", Integer.toString(windowS));
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            p.store(w, "Kotomate savas logu");
        }
    }

    private static Rect rect(String s) {
        String[] parts = s.strip().split(",");
        if (parts.length != 4) return null;
        try {
            return new Rect(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()),
                    Integer.parseInt(parts[2].strip()), Integer.parseInt(parts[3].strip()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double dbl(Properties p, String k, double d) {
        try {
            return Double.parseDouble(p.getProperty(k, Double.toString(d)).strip());
        } catch (RuntimeException e) {
            return d;
        }
    }

    private static long lng(Properties p, String k, long d) {
        try {
            return Long.parseLong(p.getProperty(k, Long.toString(d)).strip());
        } catch (RuntimeException e) {
            return d;
        }
    }
}
