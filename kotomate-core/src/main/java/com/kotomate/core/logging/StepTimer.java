package com.kotomate.core.logging;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Collects how long each step of the main loop (and the readers around it) takes, and turns the totals into one
 * summary line per period: average and worst time of every step, plus the number of loop rounds. Thread-safe, so
 * steps that run on other threads can report into the same timer.
 */
public final class StepTimer {

    /** Default reporting period. */
    public static final long DEFAULT_PERIOD_MS = 30_000;
    /** Steps listed in one summary line at most (the slowest first). */
    static final int MAX_LISTED = 14;

    private static final class Stat {
        long count;
        long totalNs;
        long maxNs;
    }

    private final long periodMs;
    private final Map<String, Stat> stats = new LinkedHashMap<>();
    private long rounds;
    private long periodStartMs = -1;

    public StepTimer() {
        this(DEFAULT_PERIOD_MS);
    }

    public StepTimer(long periodMs) {
        if (periodMs <= 0) throw new IllegalArgumentException("periodMs must be > 0");
        this.periodMs = periodMs;
    }

    /** Records one run of {@code step} that started at {@code startNs} (a {@link System#nanoTime()} value). */
    public void since(String step, long startNs) {
        add(step, System.nanoTime() - startNs);
    }

    /** Records one run of {@code step} that took {@code nanos}. */
    public synchronized void add(String step, long nanos) {
        Stat s = stats.computeIfAbsent(step, k -> new Stat());
        s.count++;
        s.totalNs += Math.max(0, nanos);
        s.maxNs = Math.max(s.maxNs, nanos);
    }

    /** Runs {@code body} and records its time under {@code step}. */
    public void time(String step, Runnable body) {
        long t0 = System.nanoTime();
        try {
            body.run();
        } finally {
            since(step, t0);
        }
    }

    /** Runs {@code body}, records its time under {@code step} and returns its result. */
    public <T> T time(String step, Supplier<T> body) {
        long t0 = System.nanoTime();
        try {
            return body.get();
        } finally {
            since(step, t0);
        }
    }

    /** Counts one loop round. */
    public synchronized void round() {
        rounds++;
    }

    /**
     * Returns the summary line once a period has passed since the first call (then starts a new period), else
     * null. The first call only starts the period.
     */
    public synchronized String reportIfDue(long nowMs) {
        if (periodStartMs < 0) {
            periodStartMs = nowMs;
            return null;
        }
        long elapsed = nowMs - periodStartMs;
        if (elapsed < periodMs) return null;
        String line = summary(elapsed);
        stats.clear();
        rounds = 0;
        periodStartMs = nowMs;
        return line;
    }

    /** Drops everything collected and starts over (e.g. on a new run). */
    public synchronized void reset() {
        stats.clear();
        rounds = 0;
        periodStartMs = -1;
    }

    private String summary(long elapsedMs) {
        List<Map.Entry<String, Stat>> list = new ArrayList<>(stats.entrySet());
        list.sort((a, b) -> Long.compare(b.getValue().totalNs, a.getValue().totalNs));
        StringBuilder sb = new StringBuilder();
        double perSec = elapsedMs <= 0 ? 0 : rounds * 1000.0 / elapsedMs;
        sb.append("Süreler (").append(elapsedMs / 1000).append(" sn, ").append(rounds).append(" tur, ")
                .append(String.format(java.util.Locale.ROOT, "%.1f", perSec)).append(" tur/sn; ort/en çok ms):");
        int n = 0;
        for (var e : list) {
            if (n++ >= MAX_LISTED) break;
            Stat s = e.getValue();
            sb.append(' ').append(e.getKey()).append(' ')
                    .append(ms(s.totalNs / Math.max(1, s.count))).append('/').append(ms(s.maxNs))
                    .append(" x").append(s.count).append(',');
        }
        if (sb.charAt(sb.length() - 1) == ',') sb.setLength(sb.length() - 1);
        return sb.toString();
    }

    private static String ms(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }
}
