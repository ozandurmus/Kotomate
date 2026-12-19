package com.kotomate.core.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Mouse click timing, kept in {@code input.properties} next to the profile. The game ignores a click sent the
 * moment the cursor arrives or released at once, so every click rests on the target and holds the button.
 *
 * @param clickSettleMs wait after moving the cursor onto the target, before pressing (0..2000)
 * @param clickHoldMs   how long the button is held down (10..1000)
 */
public record InputConfig(long clickSettleMs, long clickHoldMs) {
    public static final long MAX_SETTLE_MS = 2_000;
    public static final long MIN_HOLD_MS = 10;
    public static final long MAX_HOLD_MS = 1_000;

    public InputConfig {
        clickSettleMs = Math.max(0, Math.min(MAX_SETTLE_MS, clickSettleMs));
        clickHoldMs = Math.max(MIN_HOLD_MS, Math.min(MAX_HOLD_MS, clickHoldMs));
    }

    /** Rest 250 ms on the target, hold 120 ms: what moved items in and out of the VIP vault in the game. */
    public static InputConfig defaults() {
        return new InputConfig(250, 120);
    }

    public static Path defaultPath() {
        return ProfileConfig.defaultPath().resolveSibling("input.properties");
    }

    public static InputConfig load() {
        return load(defaultPath());
    }

    /** Reads the file; a missing or unreadable file gives the defaults, a bad value its default. */
    public static InputConfig load(Path path) {
        InputConfig d = defaults();
        if (path == null || !Files.exists(path)) return d;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException | RuntimeException e) {
            return d;
        }
        return new InputConfig(lng(p, "click.settleMs", d.clickSettleMs()), lng(p, "click.holdMs", d.clickHoldMs()));
    }

    public void save() throws IOException {
        save(defaultPath());
    }

    public void save(Path path) throws IOException {
        Properties p = new Properties();
        p.setProperty("click.settleMs", Long.toString(clickSettleMs));
        p.setProperty("click.holdMs", Long.toString(clickHoldMs));
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        try (Writer w = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            p.store(w, "Kotomate tiklama zamanlamasi");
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
