package com.kotomate.app;

import com.kotomate.core.logging.Log;
import com.kotomate.vision.CapturedFrame;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Flight recorder for live sessions. It keeps the last few seconds of screen (half resolution, one frame every
 * {@link #FRAME_EVERY_MS}) and the last log lines in memory; {@link #dump} writes them to
 * {@code ~/.kotomate/blackbox/<time>-<reason>/} (frame-NN.png + events.txt) so a problem seen in the game can be
 * replayed afterwards. Automatic dumps are rate limited; only the newest {@link #KEEP_DUMPS} folders are kept.
 */
public final class BlackBoxRecorder {
    static final long FRAME_EVERY_MS = 500;
    static final int MAX_FRAMES = 10;
    static final int MAX_EVENTS = 300;
    static final long MIN_DUMP_GAP_MS = 30_000;
    static final int KEEP_DUMPS = 20;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final Path dir;
    private final BooleanSupplier enabled;
    private final LongSupplier clock;
    private final boolean async;
    private final Deque<CapturedFrame> frames = new ArrayDeque<>();
    private final Deque<String> events = new ArrayDeque<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord r) {
            if (r == null || r.getLevel().intValue() < Level.INFO.intValue()) return;
            String name = r.getLoggerName() == null ? "" : r.getLoggerName();
            if (!name.startsWith("com.kotomate") && name.contains(".")) return; // JavaFX / JDK noise
            String msg = r.getMessage() == null ? "" : r.getMessage();
            if (r.getThrown() != null) msg += " — " + r.getThrown();
            event(r.getLevel().getName() + " " + shortName(name) + ": " + msg);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };
    private long lastFrameMs = Long.MIN_VALUE;
    private long lastDumpMs = Long.MIN_VALUE;
    private volatile Path lastDump;
    private volatile boolean installed;

    public BlackBoxRecorder(BooleanSupplier enabled) {
        this(defaultDir(), enabled, System::currentTimeMillis, true);
    }

    BlackBoxRecorder(Path dir, BooleanSupplier enabled, LongSupplier clock, boolean async) {
        this.dir = dir;
        this.async = async;
        this.enabled = enabled != null ? enabled : () -> true;
        this.clock = clock != null ? clock : System::currentTimeMillis;
    }

    static Path defaultDir() {
        String override = System.getProperty("kotomate.blackbox.dir");
        if (override != null && !override.isBlank()) return Path.of(override);
        // Next to a relocated profile (tests, portable setups); otherwise ~/.kotomate/blackbox.
        String profile = System.getProperty("kotomate.profile.path");
        Path parent = profile == null || profile.isBlank() ? null : Path.of(profile).toAbsolutePath().getParent();
        return parent != null ? parent.resolve("blackbox")
                : Path.of(System.getProperty("user.home"), ".kotomate", "blackbox");
    }

    public Path dir() {
        return dir;
    }

    /** Starts collecting log lines (INFO and above) from the root logger. */
    public synchronized void install() {
        if (installed) return;
        Logger.getLogger("").addHandler(handler);
        installed = true;
    }

    public synchronized void uninstall() {
        if (!installed) return;
        Logger.getLogger("").removeHandler(handler);
        installed = false;
    }

    /** Offers a captured frame; one is kept every {@link #FRAME_EVERY_MS}, at half resolution. */
    public void offerFrame(CapturedFrame frame) {
        if (frame == null || !enabled.getAsBoolean()) return;
        long now = clock.getAsLong();
        synchronized (this) {
            if (lastFrameMs != Long.MIN_VALUE && now - lastFrameMs < FRAME_EVERY_MS) return;
            lastFrameMs = now;
        }
        CapturedFrame half = halfSize(frame);
        synchronized (this) {
            frames.addLast(half);
            while (frames.size() > MAX_FRAMES) frames.removeFirst();
        }
    }

    public void event(String text) {
        String line = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.getAsLong()), ZoneId.systemDefault())
                .format(CLOCK) + "  " + text;
        synchronized (this) {
            events.addLast(line);
            while (events.size() > MAX_EVENTS) events.removeFirst();
        }
    }

    /** Drops buffered frames (new run): a dump never shows the screen of an earlier session. */
    public synchronized void clearFrames() {
        frames.clear();
        lastFrameMs = Long.MIN_VALUE;
    }

    public synchronized int frameCount() {
        return frames.size();
    }

    public Path lastDump() {
        return lastDump;
    }

    /**
     * Automatic dump, written on a background thread so the capture loop (potions) is never held up. Skipped when
     * recording is off, no frame is buffered, or the last dump was too recent. Returns whether a dump was started.
     */
    public boolean dump(String reason) {
        if (!enabled.getAsBoolean()) return false;
        long now = clock.getAsLong();
        synchronized (this) {
            if (frames.isEmpty()) return false;
            if (lastDumpMs != Long.MIN_VALUE && now - lastDumpMs < MIN_DUMP_GAP_MS) return false;
            lastDumpMs = now;
        }
        if (async) Thread.ofVirtual().name("BlackBox").start(() -> write(reason, now));
        else write(reason, now);
        return true;
    }

    /** Manual dump (button, call off the FX thread): always writes what is buffered, right away. */
    public Path dumpNow(String reason) {
        long now = clock.getAsLong();
        synchronized (this) {
            lastDumpMs = now;
        }
        return write(reason, now);
    }

    private Path write(String reason, long now) {
        List<CapturedFrame> f;
        List<String> e;
        synchronized (this) {
            f = new ArrayList<>(frames);
            e = new ArrayList<>(events);
        }
        String stamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(STAMP);
        Path out = dir.resolve(stamp + "-" + slug(reason));
        try {
            Files.createDirectories(out);
            for (int i = 0; i < f.size(); i++) {
                ImageIO.write(FrameSaver.toBufferedImage(f.get(i)), "png",
                        out.resolve(String.format(Locale.ROOT, "frame-%02d.png", i + 1)).toFile());
            }
            List<String> text = new ArrayList<>();
            text.add("Sebep: " + reason);
            text.add("Kare: " + f.size() + " (en eskiden en yeniye, " + FRAME_EVERY_MS
                    + " ms arayla, yarım çözünürlük)");
            text.add("");
            text.addAll(e);
            Files.write(out.resolve("events.txt"), text, StandardCharsets.UTF_8);
            lastDump = out;
            prune();
            Log.info("BlackBox", "Kara kutu kaydedildi: " + out);
            return out;
        } catch (IOException | RuntimeException ex) {
            Log.warn("BlackBox", "kara kutu yazılamadı: " + ex.getMessage());
            return null;
        }
    }

    private void prune() throws IOException {
        if (!Files.isDirectory(dir)) return;
        List<Path> dumps;
        try (Stream<Path> s = Files.list(dir)) {
            dumps = s.filter(Files::isDirectory).sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
        for (int i = 0; i < dumps.size() - KEEP_DUMPS; i++) {
            try (Stream<Path> files = Files.walk(dumps.get(i))) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    static String slug(String reason) {
        String s = reason == null ? "kayit" : reason.toLowerCase(Locale.ROOT)
                .replace('ı', 'i').replace('ş', 's').replace('ğ', 'g').replace('ü', 'u').replace('ö', 'o')
                .replace('ç', 'c').replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (s.isEmpty()) s = "kayit";
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    private static String shortName(String logger) {
        int dot = logger.lastIndexOf('.');
        return dot >= 0 ? logger.substring(dot + 1) : logger;
    }

    static CapturedFrame halfSize(CapturedFrame f) {
        int w = Math.max(1, f.width() / 2);
        int h = Math.max(1, f.height() / 2);
        byte[] src = f.pixels();
        byte[] out = new byte[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int s = f.pixelOffset(Math.min(f.width() - 1, x * 2), Math.min(f.height() - 1, y * 2));
                int d = (y * w + x) * 3;
                out[d] = src[s];
                out[d + 1] = src[s + 1];
                out[d + 2] = src[s + 2];
            }
        }
        return new CapturedFrame(w, h, f.timestampMs(), out);
    }
}
