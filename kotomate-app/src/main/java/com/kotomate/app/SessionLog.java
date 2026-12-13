package com.kotomate.app;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.LongSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Plain-text log of one run, written to {@code ~/.kotomate/logs/session-<time>.log}: what the bot saw (bars,
 * recognised mob), what it decided (actions with their duration) and what it sent to the game (keys, clicks),
 * plus every Kotomate log line. Lines are written by a background thread so the action timing is not affected.
 * Only the newest {@link #KEEP_FILES} files are kept.
 */
public final class SessionLog {
    static final int KEEP_FILES = 30;
    private static final String STOP = "\u0000stop";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final Path dir;
    private final LongSupplier clock;
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord r) {
            if (r == null || r.getLevel().intValue() < Level.INFO.intValue()) return;
            String name = r.getLoggerName() == null ? "" : r.getLoggerName();
            if (!name.startsWith("com.kotomate") && name.contains(".")) return; // JavaFX / JDK noise
            String msg = r.getMessage() == null ? "" : r.getMessage();
            if (r.getThrown() != null) msg += " - " + r.getThrown();
            String tag = r.getLevel().intValue() >= Level.WARNING.intValue() ? "UYARI" : "LOG";
            line(tag, shortName(name) + ": " + msg);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };
    private LinkedBlockingQueue<String> pending;
    private Thread writer;
    private volatile Path file;

    public SessionLog() {
        this(defaultDir(), System::currentTimeMillis);
    }

    SessionLog(Path dir, LongSupplier clock) {
        this.dir = dir;
        this.clock = clock != null ? clock : System::currentTimeMillis;
    }

    static Path defaultDir() {
        String override = System.getProperty("kotomate.logs.dir");
        if (override != null && !override.isBlank()) return Path.of(override);
        String profile = System.getProperty("kotomate.profile.path");
        Path parent = profile == null || profile.isBlank() ? null : Path.of(profile).toAbsolutePath().getParent();
        return parent != null ? parent.resolve("logs")
                : Path.of(System.getProperty("user.home"), ".kotomate", "logs");
    }

    public Path dir() {
        return dir;
    }

    /** File of the open run (or the last one), null before the first run. */
    public Path file() {
        return file;
    }

    public synchronized boolean isOpen() {
        return writer != null;
    }

    /** Starts a new file and collects Kotomate log lines into it. A run already open is closed first. */
    public synchronized void open() {
        close();
        String stamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.getAsLong()), ZoneId.systemDefault())
                .format(STAMP);
        Path f = dir.resolve("session-" + stamp + ".log");
        BufferedWriter out;
        try {
            Files.createDirectories(dir);
            out = Files.newBufferedWriter(f, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException e) {
            return; // no log file is better than no bot
        }
        file = f;
        LinkedBlockingQueue<String> q = new LinkedBlockingQueue<>();
        pending = q;
        writer = Thread.ofVirtual().name("SessionLog").start(() -> drain(q, out));
        Logger.getLogger("").addHandler(handler);
        prune();
    }

    /** Stops collecting and writes out everything still queued. */
    public void close() {
        Thread t;
        synchronized (this) {
            if (writer == null) return;
            Logger.getLogger("").removeHandler(handler);
            pending.add(STOP);
            t = writer;
            writer = null;
            pending = null;
        }
        try {
            t.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Adds one line ("HH:mm:ss.SSS TAG text"); ignored while no run is open. */
    public void line(String tag, String text) {
        LinkedBlockingQueue<String> q;
        synchronized (this) {
            q = pending;
        }
        if (q == null) return;
        String time = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.getAsLong()), ZoneId.systemDefault())
                .format(CLOCK);
        q.add(time + "  " + String.format("%-6s", tag) + " " + text);
    }

    private static void drain(LinkedBlockingQueue<String> q, BufferedWriter out) {
        try (out) {
            while (true) {
                String s = q.take();
                if (s == STOP) break;
                out.write(s);
                out.newLine();
                if (q.isEmpty()) out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // the session goes on without its log
        }
    }

    private void prune() {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> logs = files.filter(p -> p.getFileName().toString().startsWith("session-"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString())).toList();
            for (int i = 0; i < logs.size() - KEEP_FILES; i++) Files.deleteIfExists(logs.get(i));
        } catch (IOException e) {
            // keep going
        }
    }

    private static String shortName(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1) : name;
    }
}
