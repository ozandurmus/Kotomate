package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.logging.Log;
import com.kotomate.core.nav.Coord;
import com.kotomate.input.InputProvider;

import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Walks by clicking the ground (the game's click-to-move), seen in a recorded walk: the character runs to the
 * clicked spot at about 4.3 game units per second while the camera keeps it in the middle of the screen.
 *
 * <p>The camera can turn, so the screen direction that moves the character "north" is not fixed. The walker keeps
 * an estimate {@code yaw}: a click at screen angle θ (counter-clockwise, 0 = right, measured with screen y pointing
 * up) moves the character along world angle θ + yaw (0 = +x, 90° = +y). It starts at 0 (screen right = +x, screen
 * up = +y, as observed) and learns from every click: once the character has moved {@link #LEARN_MIN_UNITS} after a
 * click, the observed world direction gives a new yaw sample, blended in (taken whole when it is far off, e.g.
 * after the camera turned).
 *
 * <p>Clicks are re-sent every {@link #RECLICK_MS} or at once when the target changes, at a screen distance that
 * grows with the remaining distance ({@code pixelsPerUnit}) between {@link #MIN_RADIUS_PX} and
 * {@link #MAX_RADIUS_PX}, and are pulled in towards the character until they land in the safe area (game world,
 * not a UI panel); with no safe spot the click is skipped. Clicks go through {@code run} (the action queue in the
 * app), so a dry run only records them.
 */
public final class ClickWalker implements Walker {
    public static final long RECLICK_MS = 600;
    public static final double LEARN_MIN_UNITS = 2.0;
    public static final int MIN_RADIUS_PX = 50;
    public static final int MAX_RADIUS_PX = 220;
    /** Above this difference (radians) a yaw sample replaces the estimate instead of being blended in. */
    static final double RELEARN_RAD = Math.toRadians(45);
    static final double BLEND = 0.5;

    private final InputProvider input;
    private final Supplier<Point2D> character;
    private final Predicate<Point2D> safe;
    private final Consumer<Runnable> run;
    private final LongSupplier clock;
    private final double pixelsPerUnit;

    private double yaw;
    private int samples;
    private Coord lastTarget;
    private long lastClickMs = Long.MIN_VALUE;
    private Coord clickFrom;
    private double clickTheta;
    private int clicks;

    /**
     * @param character where the character stands on screen (null: unknown, nothing is clicked)
     * @param safe      true for screen points that hit the game world (not a UI window)
     * @param run       runs one click (the app queues it; tests run it at once)
     */
    public ClickWalker(InputProvider input, Supplier<Point2D> character, Predicate<Point2D> safe,
                       Consumer<Runnable> run, LongSupplier clock, double pixelsPerUnit) {
        if (input == null || character == null) throw new IllegalArgumentException("input and character required");
        this.input = input;
        this.character = character;
        this.safe = safe != null ? safe : p -> true;
        this.run = run != null ? run : Runnable::run;
        this.clock = clock != null ? clock : System::currentTimeMillis;
        this.pixelsPerUnit = pixelsPerUnit > 0 ? pixelsPerUnit : 20;
    }

    /** Current camera estimate in degrees (0 = screen right is +x). */
    public double yawDegrees() {
        return Math.toDegrees(yaw);
    }

    public int yawSamples() {
        return samples;
    }

    public int clicks() {
        return clicks;
    }

    /** Sets the estimate (e.g. from an earlier session). */
    public void setYawDegrees(double deg) {
        yaw = normalize(Math.toRadians(deg));
    }

    @Override
    public void walkTo(Coord current, Coord target) {
        if (current == null || target == null) return;
        learn(current);
        long now = clock.getAsLong();
        boolean newTarget = !target.equals(lastTarget);
        if (!newTarget && now - lastClickMs < RECLICK_MS) return;
        double dx = target.x() - current.x(), dy = target.y() - current.y();
        double dist = Math.hypot(dx, dy);
        if (dist < 0.5) return;
        Point2D me = character.get();
        if (me == null) return;
        double theta = normalize(Math.atan2(dy, dx) - yaw);
        Point2D click = clickPoint(me, theta, radiusFor(dist), safe);
        if (click == null) {
            Log.warn("ClickWalker", "Tıklanacak güvenli yer yok (hedef " + target.format() + ")");
            lastClickMs = now;
            return;
        }
        lastTarget = target;
        lastClickMs = now;
        clickFrom = current;
        clickTheta = theta;
        clicks++;
        run.accept(() -> input.leftClick(click.x(), click.y()));
    }

    @Override
    public void stop() {
        lastTarget = null;
        clickFrom = null;
    }

    /** One yaw sample once the character has moved far enough since the last click. */
    private void learn(Coord current) {
        if (clickFrom == null) return;
        double mx = current.x() - clickFrom.x(), my = current.y() - clickFrom.y();
        if (Math.hypot(mx, my) < LEARN_MIN_UNITS) return;
        double sample = normalize(Math.atan2(my, mx) - clickTheta);
        double diff = normalize(sample - yaw);
        if (samples == 0 || Math.abs(diff) > RELEARN_RAD) {
            yaw = sample;
        } else {
            yaw = normalize(yaw + BLEND * diff);
        }
        samples++;
        clickFrom = null; // one sample per click
    }

    int radiusFor(double units) {
        return (int) Math.round(Math.max(MIN_RADIUS_PX, Math.min(MAX_RADIUS_PX, units * pixelsPerUnit)));
    }

    /**
     * Screen point at {@code radius} from the character along screen angle {@code theta} (counter-clockwise, screen
     * y up), pulled in until it is safe; null when even {@link #MIN_RADIUS_PX} is not.
     */
    static Point2D clickPoint(Point2D me, double theta, int radius, Predicate<Point2D> safe) {
        for (int r = radius; r >= MIN_RADIUS_PX; r -= 10) {
            Point2D p = new Point2D((int) Math.round(me.x() + r * Math.cos(theta)),
                    (int) Math.round(me.y() - r * Math.sin(theta)));
            if (safe.test(p)) return p;
        }
        return null;
    }

    static double normalize(double a) {
        double r = a % (2 * Math.PI);
        if (r > Math.PI) r -= 2 * Math.PI;
        if (r <= -Math.PI) r += 2 * Math.PI;
        return r;
    }
}
