package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.modules.ScreenProbe;
import com.kotomate.vision.CaptureSource;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.TemplateLoader;
import com.kotomate.vision.TemplateMatcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * {@link ScreenProbe} over the user's route templates ({@code <dir>/<name>.png}, cut from a screenshot of the game),
 * matched inside the game window. A template is reloaded when its file changes; a missing file means "no template".
 */
final class RouteTemplateProbe implements ScreenProbe {
    static final double THRESHOLD = 0.80;

    private record Cached(long modified, CapturedFrame frame) {
    }

    private final Path dir;
    private final CaptureSource capture;
    private final Supplier<int[]> window;
    private final TemplateMatcher matcher = new TemplateMatcher(THRESHOLD);
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    /** @param window the game window {x, y, w, h} on screen (null result: not found, nothing matches) */
    RouteTemplateProbe(Path dir, CaptureSource capture, Supplier<int[]> window) {
        this.dir = dir;
        this.capture = capture;
        this.window = window;
    }

    private Path file(String name) {
        return dir.resolve(name + ".png");
    }

    @Override
    public boolean has(String name) {
        return Files.isRegularFile(file(name));
    }

    @Override
    public Optional<Point2D> find(String name) {
        CapturedFrame templ = template(name);
        if (templ == null) return Optional.empty();
        int[] w = window.get();
        if (w == null || w[2] <= 0 || w[3] <= 0) return Optional.empty();
        try {
            CapturedFrame shot = capture.captureRegion(w[0], w[1], w[2], w[3]);
            TemplateMatcher.Match m = matcher.match(shot, templ, name);
            if (m == null) return Optional.empty();
            return Optional.of(new Point2D(w[0] + m.x() + m.width() / 2, w[1] + m.y() + m.height() / 2));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private CapturedFrame template(String name) {
        Path f = file(name);
        try {
            if (!Files.isRegularFile(f)) return null;
            long modified = Files.getLastModifiedTime(f).toMillis();
            Cached c = cache.get(name);
            if (c != null && c.modified() == modified) return c.frame();
            TemplateLoader.TemplateFile tf = TemplateLoader.loadFromPath(f);
            CapturedFrame frame = new CapturedFrame(tf.width(), tf.height(), modified, tf.pixels());
            cache.put(name, new Cached(modified, frame));
            return frame;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
