package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.vision.CapturedFrame;

import java.util.OptionalDouble;

/**
 * Notices when farming makes no sense any more: the character died (HP bar empty for {@link #HP_ZERO_MS}, or the
 * learned death-window sample is on screen), the client disconnected (learned disconnect-window sample on screen)
 * or the picture froze (nothing changed for the configured seconds: game hung, minimised or covered). Fed once per
 * frame while the bot runs; reports each problem once until {@link #reset()}.
 */
public final class GameWatch {
    /** HP at or below this counts as empty. */
    static final double HP_EMPTY = 0.02;
    static final long HP_ZERO_MS = 3_000;
    /** Consecutive frames a window sample must match before it counts. */
    static final int SCREEN_FRAMES = 3;
    public static final double SCREEN_MATCH = 0.88;
    /**
     * Sampling grid for the frozen-picture check: the picture changed when at least {@link #CHANGE_CELLS} cells
     * differ by {@link #CHANGE_LEVEL} or more (grey 0..255), so small animations count but nothing else does.
     */
    static final int GRID_W = 96;
    static final int GRID_H = 54;
    static final int CHANGE_LEVEL = 12;
    static final int CHANGE_CELLS = 3;

    public enum Alarm {
        DEATH_HP("Ölüm algılandı (HP boş)"),
        DEATH_SCREEN("Ölüm penceresi algılandı"),
        DISCONNECT("Bağlantı koptu (bağlantı penceresi)"),
        FROZEN("Ekran donmuş: oyun takılmış, küçültülmüş ya da kapanmış olabilir");

        private final String text;

        Alarm(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /** Per-frame input. Similarities are 0 when the matching sample is not set up. */
    public record Reading(long nowMs, OptionalDouble hp, double deathSimilarity, double disconnectSimilarity,
                          byte[] signature) {
    }

    private long hpEmptySinceMs = -1;
    private int deathFrames;
    private int disconnectFrames;
    private byte[] lastSignature;
    private long lastChangeMs = -1;
    private Alarm raised;

    public synchronized void reset() {
        hpEmptySinceMs = -1;
        deathFrames = 0;
        disconnectFrames = 0;
        lastSignature = null;
        lastChangeMs = -1;
        raised = null;
    }

    /** The alarm already raised since the last reset (null if none). */
    public synchronized Alarm raised() {
        return raised;
    }

    /** Seconds since the picture last changed (0 when unknown). */
    public synchronized long stillSeconds(long nowMs) {
        return lastChangeMs < 0 ? 0 : Math.max(0, (nowMs - lastChangeMs) / 1000);
    }

    /** Returns a newly detected problem, or null. Nothing more is reported until {@link #reset()}. */
    public synchronized Alarm feed(Reading r, SafetyConfig cfg) {
        if (raised != null || cfg == null) return null;
        Alarm a = check(r, cfg);
        if (a != null) raised = a;
        return a;
    }

    private Alarm check(Reading r, SafetyConfig cfg) {
        disconnectFrames = r.disconnectSimilarity() >= SCREEN_MATCH ? disconnectFrames + 1 : 0;
        if (cfg.disconnectAnchor() != null && disconnectFrames >= SCREEN_FRAMES) return Alarm.DISCONNECT;
        deathFrames = r.deathSimilarity() >= SCREEN_MATCH ? deathFrames + 1 : 0;
        if (cfg.deathAnchor() != null && deathFrames >= SCREEN_FRAMES) return Alarm.DEATH_SCREEN;

        boolean empty = r.hp().isPresent() && r.hp().getAsDouble() <= HP_EMPTY;
        if (!empty) hpEmptySinceMs = -1;
        else if (hpEmptySinceMs < 0) hpEmptySinceMs = r.nowMs();
        if (cfg.deathByHp() && empty && r.nowMs() - hpEmptySinceMs >= HP_ZERO_MS) return Alarm.DEATH_HP;

        if (r.signature() != null) {
            if (lastSignature == null || changed(lastSignature, r.signature())) lastChangeMs = r.nowMs();
            lastSignature = r.signature();
            if (cfg.freezeCheck() && r.nowMs() - lastChangeMs >= cfg.freezeSeconds() * 1000L) return Alarm.FROZEN;
        }
        return null;
    }

    /** Coarse grey thumbnail of the frame used to tell whether the picture changes at all. */
    public static byte[] signature(CapturedFrame f) {
        if (f == null || f.width() < GRID_W || f.height() < GRID_H) return null;
        byte[] out = new byte[GRID_W * GRID_H];
        for (int gy = 0; gy < GRID_H; gy++) {
            int y = (int) ((gy + 0.5) * f.height() / GRID_H);
            for (int gx = 0; gx < GRID_W; gx++) {
                int x = (int) ((gx + 0.5) * f.width() / GRID_W);
                out[gy * GRID_W + gx] = (byte) ((f.red(x, y) + f.green(x, y) + f.blue(x, y)) / 3);
            }
        }
        return out;
    }

    static boolean changed(byte[] a, byte[] b) {
        if (a.length != b.length) return true;
        int cells = 0;
        for (int i = 0; i < a.length; i++) {
            if (Math.abs((a[i] & 0xFF) - (b[i] & 0xFF)) >= CHANGE_LEVEL && ++cells >= CHANGE_CELLS) return true;
        }
        return false;
    }
}
