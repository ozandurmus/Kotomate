package com.kotomate.app;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Counts what the bot did in the current run (from the ids of the actions it executed, plus alarms) and formats a
 * short summary for the UI and the phone.
 */
public final class SessionStats {
    private final LongSupplier clock;
    private final Map<String, AtomicLong> counts = new ConcurrentHashMap<>();
    private volatile long startMs = -1;

    public SessionStats() {
        this(System::currentTimeMillis);
    }

    SessionStats(LongSupplier clock) {
        this.clock = clock;
    }

    public void start() {
        counts.clear();
        startMs = clock.getAsLong();
    }

    public void stop() {
        startMs = -1;
    }

    public boolean running() {
        return startMs >= 0;
    }

    /** Minutes since start (0 when not running). */
    public long minutes() {
        return startMs < 0 ? 0 : (clock.getAsLong() - startMs) / 60_000;
    }

    public long elapsedMs() {
        return startMs < 0 ? 0 : clock.getAsLong() - startMs;
    }

    /** Records one executed action by its id. */
    public void action(String id) {
        if (id == null) return;
        count(category(id));
    }

    public void count(String key) {
        counts.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
    }

    public long get(String key) {
        AtomicLong v = counts.get(key);
        return v == null ? 0 : v.get();
    }

    static String category(String id) {
        if (id.startsWith("potion-minor")) return "Minör";
        if (id.startsWith("potion-hp")) return "HP pot";
        if (id.startsWith("potion-mp")) return "MP pot";
        if (id.startsWith("farm-skill-")) return "Skill";
        if (id.startsWith("magefarm-")) return "Skill";
        if (id.equals("farm-z")) return "Z";
        if (id.startsWith("tp")) return "TP";
        if (id.startsWith("repair")) return "Tamir / değiştir";
        if (id.startsWith("vip")) return "VIP boşaltma";
        if (id.startsWith("weapon-swap")) return "Silah değişimi";
        if (id.equals("town")) return "Town";
        return "Diğer";
    }

    /**
     * When a run started at {@code startMs} must stop for a daily stop time of {@code minutesOfDay} (the next such
     * clock time after the start, so 02:00 set at 23:00 means tomorrow night); -1 when no stop time is set.
     */
    static long stopAtMs(int minutesOfDay, long startMs, java.time.ZoneId zone) {
        if (minutesOfDay < 0) return -1;
        var start = java.time.Instant.ofEpochMilli(startMs).atZone(zone);
        var at = start.toLocalDate().atTime(minutesOfDay / 60, minutesOfDay % 60).atZone(zone);
        if (!at.isAfter(start)) at = at.plusDays(1);
        return at.toInstant().toEpochMilli();
    }

    /** "1 sa 12 dk · HP pot 40 (33/sa) · Skill 812 · ..." */
    public String summary() {
        long ms = elapsedMs();
        long min = ms / 60_000;
        StringBuilder b = new StringBuilder(min >= 60 ? (min / 60) + " sa " + (min % 60) + " dk" : min + " dk");
        Map<String, Long> sorted = new LinkedHashMap<>();
        for (String k : new String[]{"HP pot", "MP pot", "Minör", "Skill", "Z", "TP", "Tamir / değiştir",
                "Silah değişimi", "VIP boşaltma", "Town", "Alarm"}) {
            long v = get(k);
            if (v > 0) sorted.put(k, v);
        }
        for (var e : sorted.entrySet()) {
            b.append(" · ").append(e.getKey()).append(' ').append(e.getValue());
            if (e.getKey().endsWith("pot") && ms >= 600_000) {
                b.append(" (").append(Math.round(e.getValue() * 3_600_000.0 / ms)).append("/sa)");
            }
        }
        return b.toString();
    }
}
