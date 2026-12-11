package com.kotomate.test;

import com.kotomate.core.nav.Coord;
import com.kotomate.core.nav.GridMap;
import com.kotomate.core.nav.Route;
import com.kotomate.core.nav.RouteFollower;
import com.kotomate.core.nav.RouteFollower.Command;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteFollowerTest {
    static final RouteFollower.Settings FAST = new RouteFollower.Settings(1, 500, 0.5, 3, 6, 4, 40, 2_000);

    /** A player that walks one unit per tick straight at its target and cannot enter blocked ground. */
    static final class Sim {
        double x, y;
        final Predicate<Coord> blocked;
        boolean touchedBlocked;

        Sim(double x, double y, Predicate<Coord> blocked) {
            this.x = x;
            this.y = y;
            this.blocked = blocked;
        }

        Coord at() {
            return new Coord((int) Math.round(x), (int) Math.round(y));
        }

        void stepToward(Coord t) {
            double dx = t.x() - x, dy = t.y() - y, len = Math.hypot(dx, dy);
            if (len < 1e-9) return;
            double s = Math.min(1.0, len);
            double nx = x + dx / len * s, ny = y + dy / len * s;
            Coord next = new Coord((int) Math.round(nx), (int) Math.round(ny));
            if (blocked.test(next)) {
                touchedBlocked = true;
                return;
            }
            x = nx;
            y = ny;
        }
    }

    /** Runs the follower against the sim for at most {@code ticks} ticks of 100 ms; returns the final command. */
    static Command run(RouteFollower f, Sim sim, int ticks) {
        long t = 0;
        for (int i = 0; i < ticks; i++, t += 100) {
            Command c = f.update(sim.at(), t);
            if (c instanceof Command.MoveTo m) sim.stepToward(m.target());
            else if (!(c instanceof Command.Wait)) return c;
        }
        return new Command.Wait();
    }

    /** The town tree: a 7x7 block around (50, 50). */
    static boolean tree(Coord c) {
        return Math.abs(c.x() - 50) <= 3 && Math.abs(c.y() - 50) <= 3;
    }

    static final Route WEST = new Route("sundries", "Karus",
            List.of(new Coord(45, 50), new Coord(45, 57), new Coord(60, 57), new Coord(80, 50)));
    static final Route EAST = new Route("sundries_2", "Karus",
            List.of(new Coord(55, 50), new Coord(65, 50), new Coord(80, 50)));

    @Test
    void joinsTheRecordingNearestToEachSpawnSide() {
        for (Coord spawn : List.of(new Coord(46, 49), new Coord(56, 51), new Coord(45, 56))) {
            RouteFollower f = new RouteFollower(List.of(WEST, EAST), null, FAST);
            Sim sim = new Sim(spawn.x(), spawn.y(), RouteFollowerTest::tree);
            Command end = run(f, sim, 400);
            assertInstanceOf(Command.Arrived.class, end, "spawn " + spawn);
            assertFalse(sim.touchedBlocked, "never walks into the tree from " + spawn);
            assertEquals(spawn.x() < 50 ? "sundries" : "sundries_2", f.chosenRoute().name());
            assertTrue(sim.at().distance(new Coord(80, 50)) <= 1);
        }
    }

    @Test
    void joinsAheadOfTheClosestPointInsteadOfWalkingBack() {
        Route r = new Route("r", "", List.of(new Coord(0, 0), new Coord(10, 0), new Coord(20, 0)));
        RouteFollower f = new RouteFollower(List.of(r), null, FAST);
        Command c = f.update(new Coord(12, 1), 0); // nearest is (10,0) but the player is already past it
        assertEquals(new Coord(20, 0), ((Command.MoveTo) c).target());
    }

    @Test
    void failsWhenTooFarFromEveryRoute() {
        RouteFollower f = new RouteFollower(List.of(WEST), null, FAST);
        Command c = f.update(new Coord(500, 500), 0);
        assertInstanceOf(Command.Failed.class, c);
        assertTrue(((Command.Failed) c).reason().contains("500,500"));
    }

    @Test
    void sidestepsAroundAnObstacleAfterGettingStuck() {
        Route r = new Route("r", "", List.of(new Coord(0, 0), new Coord(20, 0)));
        Predicate<Coord> wall = c -> (c.x() == 10 || c.x() == 11) && Math.abs(c.y()) <= 3;
        RouteFollower f = new RouteFollower(List.of(r), GridMap.fromRoutes(List.of(r), 2), FAST);
        Sim sim = new Sim(0, 0, wall);
        Command end = run(f, sim, 400);
        assertInstanceOf(Command.Arrived.class, end);
        assertTrue(f.totalStucks() >= 1);
        assertTrue(sim.at().distance(new Coord(20, 0)) <= 1);
    }

    @Test
    void triesTheOtherSideWhenTheFirstSidestepIsBlockedToo() {
        Route r = new Route("r", "", List.of(new Coord(0, 0), new Coord(20, 0)));
        // Wall open only far below: the left (upper) sidestep hits more wall, the right one gets through.
        Predicate<Coord> wall = c -> (c.x() == 10 || c.x() == 11) && c.y() >= -3 && c.y() <= 30;
        RouteFollower f = new RouteFollower(List.of(r), null, FAST);
        Sim sim = new Sim(0, 0, wall);
        Command end = run(f, sim, 600);
        assertInstanceOf(Command.Arrived.class, end);
        assertTrue(f.totalStucks() >= 2, "first side failed, second side worked");
    }

    @Test
    void abortsWithThePlaceWhenStuckEverywhere() {
        Route r = new Route("r", "", List.of(new Coord(0, 0), new Coord(20, 0)));
        RouteFollower f = new RouteFollower(List.of(r), null, FAST);
        Sim sim = new Sim(0, 0, c -> !c.equals(new Coord(0, 0))); // cannot move at all
        Command end = run(f, sim, 1000);
        Command.Failed failed = assertInstanceOf(Command.Failed.class, end);
        assertTrue(failed.reason().contains("0,0"), failed.reason());
        assertEquals(FAST.maxAttempts() + 1, f.totalStucks());
    }

    @Test
    void unreadableCoordinatesWaitThenFail() {
        RouteFollower f = new RouteFollower(List.of(WEST), null, FAST);
        assertInstanceOf(Command.MoveTo.class, f.update(new Coord(45, 50), 0));
        assertInstanceOf(Command.Wait.class, f.update(null, 1000));
        assertInstanceOf(Command.Failed.class, f.update(null, 2100));
    }
}
