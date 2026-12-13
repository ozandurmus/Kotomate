package com.kotomate.test;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.nav.Coord;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.WindowControl;
import com.kotomate.modules.ClickWalker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickWalkerTest {
    static final Point2D ME = new Point2D(800, 520);
    static final double PPU = 20;
    static final double SPEED = 0.43; // units per 100 ms tick (~4.3 units/s)

    /** A character that runs towards the last clicked spot; the camera turns the click by {@code yawDeg}. */
    static final class Sim implements InputProvider {
        double x, y;
        double yawDeg;
        double headX, headY, left;
        final List<Point2D> clicks = new ArrayList<>();

        Sim(double x, double y, double yawDeg) {
            this.x = x;
            this.y = y;
            this.yawDeg = yawDeg;
        }

        @Override
        public void pressKey(KeyCode key) {
        }

        @Override
        public void releaseKey(KeyCode key) {
        }

        @Override
        public void leftClick(int sx, int sy) {
            clicks.add(new Point2D(sx, sy));
            double screen = Math.atan2(-(sy - ME.y()), sx - ME.x());
            double world = screen + Math.toRadians(yawDeg);
            headX = Math.cos(world);
            headY = Math.sin(world);
            left = Math.hypot(sx - ME.x(), sy - ME.y()) / PPU;
        }

        void tick() {
            double step = Math.min(SPEED, left);
            x += headX * step;
            y += headY * step;
            left -= step;
        }

        Coord at() {
            return new Coord((int) Math.round(x), (int) Math.round(y));
        }
    }

    static ClickWalker walker(Sim sim, long[] clock, Predicate<Point2D> safe) {
        return new ClickWalker(sim, () -> ME, safe, Runnable::run, () -> clock[0], PPU);
    }

    /** Walks until the target is within 2 units or {@code ticks} run out; returns the ticks used. */
    static int walk(ClickWalker w, Sim sim, long[] clock, Coord target, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (sim.at().distance(target) <= 2) return i;
            w.walkTo(sim.at(), target);
            sim.tick();
            clock[0] += 100;
        }
        return ticks;
    }

    @Test
    void reachesATargetAndLearnsTheCameraTurn() {
        Sim sim = new Sim(500, 500, 35);
        long[] clock = {0};
        ClickWalker w = walker(sim, clock, p -> true);
        int used = walk(w, sim, clock, new Coord(540, 530), 400);
        assertTrue(used < 400, "arrived, at " + sim.at());
        assertTrue(w.yawSamples() >= 1);
        assertEquals(35, w.yawDegrees(), 10);
    }

    @Test
    void relearnsWhenTheCameraTurnsMidWalk() {
        Sim sim = new Sim(500, 500, 0);
        long[] clock = {0};
        ClickWalker w = walker(sim, clock, p -> true);
        assertTrue(walk(w, sim, clock, new Coord(530, 500), 300) < 300);
        sim.yawDeg = 120; // the user rotated the camera
        assertTrue(walk(w, sim, clock, new Coord(530, 540), 600) < 600, "arrived, at " + sim.at());
        assertEquals(120, w.yawDegrees(), 15);
    }

    @Test
    void clicksArePulledInsideTheSafeArea() {
        Sim sim = new Sim(500, 500, 0);
        long[] clock = {0};
        ClickWalker w = walker(sim, clock, p -> Math.hypot(p.x() - ME.x(), p.y() - ME.y()) <= 100);
        w.walkTo(sim.at(), new Coord(560, 500)); // 60 units: would be the 220 px maximum
        assertEquals(1, sim.clicks.size());
        Point2D c = sim.clicks.getFirst();
        assertTrue(Math.hypot(c.x() - ME.x(), c.y() - ME.y()) <= 100, c.toString());
        assertTrue(c.x() > ME.x(), "screen right is +x at yaw 0");
    }

    @Test
    void noSafeSpotMeansNoClick() {
        Sim sim = new Sim(500, 500, 0);
        long[] clock = {0};
        ClickWalker w = walker(sim, clock, p -> false);
        w.walkTo(sim.at(), new Coord(560, 500));
        assertEquals(List.of(), sim.clicks);
    }

    @Test
    void reclicksOnlyAfterTheIntervalOrForANewTarget() {
        Sim sim = new Sim(500, 500, 0);
        long[] clock = {0};
        ClickWalker w = walker(sim, clock, p -> true);
        Coord target = new Coord(560, 500);
        w.walkTo(sim.at(), target);
        clock[0] += ClickWalker.RECLICK_MS / 2;
        w.walkTo(sim.at(), target);
        assertEquals(1, sim.clicks.size());
        w.walkTo(sim.at(), new Coord(500, 560));
        assertEquals(2, sim.clicks.size(), "a new target is clicked at once");
        clock[0] += ClickWalker.RECLICK_MS;
        w.walkTo(sim.at(), new Coord(500, 560));
        assertEquals(3, sim.clicks.size());
    }

    @Test
    void clicksGoThroughTheRunner() {
        Sim sim = new Sim(500, 500, 0);
        List<Runnable> queued = new ArrayList<>();
        ClickWalker w = new ClickWalker(sim, () -> ME, p -> true, queued::add, () -> 0L, PPU);
        w.walkTo(sim.at(), new Coord(520, 500));
        assertEquals(List.of(), sim.clicks, "nothing sent until the queue runs it");
        assertEquals(1, queued.size());
        queued.getFirst().run();
        assertEquals(1, sim.clicks.size());
    }

    @Test
    void unknownCharacterPositionClicksNothing() {
        Sim sim = new Sim(500, 500, 0);
        ClickWalker w = new ClickWalker(sim, () -> null, p -> true, Runnable::run, () -> 0L, PPU);
        w.walkTo(sim.at(), new Coord(520, 500));
        assertEquals(List.of(), sim.clicks);
    }

    @Test
    void clientAreaIsBelowTheTitleBarBetweenTheBorders() {
        // Window (168,0)-(1784,939) with a 1600x900 client: 8 px borders, 31 px title bar.
        assertArrayEquals(new int[]{176, 31, 1600, 900}, WindowControl.clientOnScreen(168, 0, 1784, 939, 1600, 900));
        // Borderless: the client is the window.
        assertArrayEquals(new int[]{0, 0, 1920, 1080}, WindowControl.clientOnScreen(0, 0, 1920, 1080, 1920, 1080));
        assertEquals(null, WindowControl.clientOnScreen(0, 0, 10, 10, 0, 0));
    }
}
