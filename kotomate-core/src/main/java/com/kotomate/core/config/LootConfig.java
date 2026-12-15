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
 * Auto loot settings, kept in {@code loot.properties} next to the profile. A dead mob leaves a small chest on the
 * ground; clicking it opens a vertical loot window of 3 to 6 equal slots, and left-clicking a slot picks its item.
 *
 * @param enabled         loot on / off
 * @param searchArea      where chests are looked for, relative to the game's client area; null: the middle of the
 *                        client area (see {@link #DEFAULT_AREA_MARGIN})
 * @param chestThreshold  how alike (0..1) a spot must be to a learned chest picture to count as a chest
 * @param slotThreshold   how alike (0..1) a slot frame must be to the learned slot frame
 * @param checkMs         how often the screen is searched for a chest
 * @param openWaitMs      how long the loot window may take to open after the chest is clicked (the character may
 *                        first walk to it)
 * @param clickDelayMs    wait after each item click before the window is read again
 * @param closeWithEsc    press Esc when the window is still open after looting
 * @param blockMs         a chest that gave nothing (did not open, or was empty) is skipped this long at that spot
 * @param learn           learning mode: right after a kill a weaker match ({@code learnThreshold}) is tried too,
 *                        a chest that opens is saved as a new chest picture, and the screen after every kill is
 *                        saved to loot-learn/ for checking
 * @param learnThreshold  lowest chest similarity tried in learning mode, right after a kill
 */
public record LootConfig(boolean enabled, Rect searchArea, double chestThreshold, double slotThreshold, long checkMs,
                         long openWaitMs, long clickDelayMs, boolean closeWithEsc, long blockMs, boolean learn,
                         double learnThreshold) {
    /** Without a search area: this share of the client area is left out on every side (UI bars, chat). */
    public static final double DEFAULT_AREA_MARGIN = 0.15;

    public LootConfig {
        chestThreshold = clamp(chestThreshold, 0.3, 0.99);
        slotThreshold = clamp(slotThreshold, 0.3, 0.99);
        checkMs = Math.max(200, checkMs);
        openWaitMs = Math.max(300, openWaitMs);
        clickDelayMs = Math.max(100, clickDelayMs);
        blockMs = Math.max(0, blockMs);
        learnThreshold = clamp(learnThreshold, 0.3, 0.99);
        if (searchArea != null && (searchArea.width() <= 0 || searchArea.height() <= 0)) searchArea = null;
    }

    public static LootConfig defaults() {
        return new LootConfig(false, null, 0.75, 0.80, 700, 1800, 350, false, 20_000, false, 0.55);
    }

    /** The search area inside a client area of {@code w} x {@code h} (client-relative). */
    public Rect areaIn(int w, int h) {
        if (searchArea != null) return searchArea;
        int mx = (int) Math.round(w * DEFAULT_AREA_MARGIN);
        int my = (int) Math.round(h * DEFAULT_AREA_MARGIN);
        return new Rect(mx, my, Math.max(1, w - 2 * mx), Math.max(1, h - 2 * my));
    }

    public LootConfig withEnabled(boolean v) {
        return new LootConfig(v, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withSearchArea(Rect v) {
        return new LootConfig(enabled, v, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withChestThreshold(double v) {
        return new LootConfig(enabled, searchArea, v, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withSlotThreshold(double v) {
        return new LootConfig(enabled, searchArea, chestThreshold, v, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withCheckMs(long v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, v, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withOpenWaitMs(long v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, v, clickDelayMs,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withClickDelayMs(long v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, v,
                closeWithEsc, blockMs, learn, learnThreshold);
    }

    public LootConfig withCloseWithEsc(boolean v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                v, blockMs, learn, learnThreshold);
    }

    public LootConfig withBlockMs(long v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, v, learn, learnThreshold);
    }

    public LootConfig withLearn(boolean v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, v, learnThreshold);
    }

    public LootConfig withLearnThreshold(double v) {
        return new LootConfig(enabled, searchArea, chestThreshold, slotThreshold, checkMs, openWaitMs, clickDelayMs,
                closeWithEsc, blockMs, learn, v);
    }

    private static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    // ---- persistence --------------------------------------------------------------------------

    /** {@code loot.properties} next to the profile file (so a test profile path also moves it). */
    public static Path defaultPath() {
        return ProfileConfig.defaultPath().resolveSibling("loot.properties");
    }

    public static LootConfig load() {
        return load(defaultPath());
    }

    /** Reads the file; a missing or unreadable file gives the defaults. */
    public static LootConfig load(Path path) {
        LootConfig d = defaults();
        if (path == null || !Files.exists(path)) return d;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException | RuntimeException e) {
            return d;
        }
        Rect area = null;
        String a = p.getProperty("loot.area", "").strip();
        if (!a.isEmpty()) {
            String[] parts = a.split(",");
            if (parts.length == 4) {
                try {
                    area = new Rect(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()),
                            Integer.parseInt(parts[2].strip()), Integer.parseInt(parts[3].strip()));
                } catch (RuntimeException ignored) {
                    area = null;
                }
            }
        }
        return new LootConfig(Boolean.parseBoolean(p.getProperty("loot.enabled", Boolean.toString(d.enabled()))),
                area, dbl(p, "loot.chestThreshold", d.chestThreshold()), dbl(p, "loot.slotThreshold", d.slotThreshold()),
                lng(p, "loot.checkMs", d.checkMs()), lng(p, "loot.openWaitMs", d.openWaitMs()),
                lng(p, "loot.clickDelayMs", d.clickDelayMs()),
                Boolean.parseBoolean(p.getProperty("loot.closeWithEsc", Boolean.toString(d.closeWithEsc()))),
                lng(p, "loot.blockMs", d.blockMs()),
                Boolean.parseBoolean(p.getProperty("loot.learn", Boolean.toString(d.learn()))),
                dbl(p, "loot.learnThreshold", d.learnThreshold()));
    }

    public void save() throws IOException {
        save(defaultPath());
    }

    public void save(Path path) throws IOException {
        Properties p = new Properties();
        p.setProperty("loot.enabled", Boolean.toString(enabled));
        p.setProperty("loot.area", searchArea == null ? ""
                : searchArea.x() + "," + searchArea.y() + "," + searchArea.width() + "," + searchArea.height());
        p.setProperty("loot.chestThreshold", Double.toString(chestThreshold));
        p.setProperty("loot.slotThreshold", Double.toString(slotThreshold));
        p.setProperty("loot.checkMs", Long.toString(checkMs));
        p.setProperty("loot.openWaitMs", Long.toString(openWaitMs));
        p.setProperty("loot.clickDelayMs", Long.toString(clickDelayMs));
        p.setProperty("loot.closeWithEsc", Boolean.toString(closeWithEsc));
        p.setProperty("loot.blockMs", Long.toString(blockMs));
        p.setProperty("loot.learn", Boolean.toString(learn));
        p.setProperty("loot.learnThreshold", Double.toString(learnThreshold));
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            p.store(w, "Kotomate oto loot");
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
