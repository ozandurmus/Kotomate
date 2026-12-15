package com.kotomate.modules.combatlog;

import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.LogTextImage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Reads the game's Info box: the crop is turned black-on-white ({@link LogTextImage}), OCR'd, the lines not seen
 * in the previous read are kept ({@link LogLineTracker}), parsed ({@link CombatLogParser}) and counted
 * ({@link ComboStats}). Lines that arrive in one read share its time, one millisecond apart so their order stays.
 * Every {@link #LOG_EVERY_MS} the numbers are written to the app log. Not thread safe on its own: one read at a
 * time (the caller runs it on one worker).
 */
public final class CombatLogReader {
    /** How often the measured numbers are written to the app log while reading. */
    public static final long LOG_EVERY_MS = 10_000;

    private final Function<CapturedFrame, List<String>> ocr;
    private final LogLineTracker tracker = new LogLineTracker();
    private final ComboStats stats;
    /** How many of the last new lines {@link #recentLines()} keeps. */
    public static final int RECENT = 8;

    /** A new line as read, and what it was understood as ("?" when nothing). */
    public record Line(String text, String meaning) {
    }

    private final java.util.ArrayDeque<Line> recent = new java.util.ArrayDeque<>();
    private Long lastLogAt;
    private boolean seenLogged;

    /** @param ocr text lines of an image, top to bottom (tesseract); may return an empty list */
    public CombatLogReader(Function<CapturedFrame, List<String>> ocr, ComboStats stats) {
        if (ocr == null) throw new IllegalArgumentException("ocr must not be null");
        this.ocr = ocr;
        this.stats = stats != null ? stats : new ComboStats(null);
    }

    public ComboStats stats() {
        return stats;
    }

    /** Reads one crop of the Info box taken at {@code atMs}; returns the events of its new lines. */
    public List<CombatEvent> read(CapturedFrame crop, long atMs) {
        if (crop == null) return List.of();
        List<String> lines = ocr.apply(LogTextImage.forOcr(crop));
        if (lines == null) lines = List.of();
        List<String> fresh = tracker.newLines(lines);
        List<CombatEvent> events = new ArrayList<>();
        for (int i = 0; i < fresh.size(); i++) {
            Optional<CombatEvent> e = CombatLogParser.parse(fresh.get(i), atMs + i);
            remember(new Line(fresh.get(i), e.map(CombatLogReader::meaning).orElse("?")), atMs + i);
            e.ifPresent(ev -> {
                events.add(ev);
                stats.add(ev);
            });
        }
        if (!seenLogged && !lines.isEmpty()) {
            seenLogged = true;
            Log.info("Savaş logu", "Info kutusu okunuyor (" + lines.size() + " satır)");
        }
        if (lastLogAt == null) {
            lastLogAt = atMs;
        } else if (atMs - lastLogAt >= LOG_EVERY_MS) {
            lastLogAt = atMs;
            Log.info("Savaş logu", stats.snapshot(atMs).summary());
        }
        return events;
    }

    private volatile java.util.function.BiConsumer<Long, Line> lineSink;

    /** Receives every new line with its read time (for a diagnosis file); null: none. */
    public void setLineSink(java.util.function.BiConsumer<Long, Line> sink) {
        this.lineSink = sink;
    }

    private void remember(Line l, long atMs) {
        var sink = lineSink;
        if (sink != null) {
            try {
                sink.accept(atMs, l);
            } catch (RuntimeException ignored) {
                // a diagnosis file must never stop the reading
            }
        }
        synchronized (recent) {
            recent.addLast(l);
            while (recent.size() > RECENT) recent.removeFirst();
        }
    }

    /** The last {@link #RECENT} new lines, oldest first (any thread). */
    public List<Line> recentLines() {
        synchronized (recent) {
            return List.copyOf(recent);
        }
    }

    /** Short Turkish description of an event, for checking the OCR by eye. */
    public static String meaning(CombatEvent e) {
        return switch (e) {
            case CombatEvent.SkillUsed u -> (CombatLogParser.attackSkill(u.skill()) ? "skill: " : "kullanım (sayılmaz): ")
                    + u.skill();
            case CombatEvent.Damage d -> "hasar " + d.amount() + (d.target().isEmpty() ? "" : " → " + d.target());
            case CombatEvent.ResourceUsed r -> r.amount() + " " + r.kind();
            case CombatEvent.AttackStart a -> "saldırı başladı" + (a.target().isEmpty() ? "" : ": " + a.target());
            case CombatEvent.AttackStop a -> "saldırı durdu";
            case CombatEvent.SkillFailed f -> f.comboFailure() ? "skill başarısız"
                    : "skill başarısız (" + f.reason() + ", sayılmaz)";
        };
    }

    /** A new run: forget the previous read and the numbers. */
    public void reset() {
        synchronized (recent) {
            recent.clear();
        }
        tracker.reset();
        stats.reset();
        lastLogAt = null;
        seenLogged = false;
    }
}
