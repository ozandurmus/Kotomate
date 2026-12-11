package com.kotomate.test;

import com.kotomate.core.nav.AStar;
import com.kotomate.core.nav.Coord;
import com.kotomate.core.nav.GridMap;
import com.kotomate.core.nav.Route;
import com.kotomate.core.nav.RouteRecorder;
import com.kotomate.core.nav.RouteStore;
import com.kotomate.core.nav.StuckDetector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NavTest {

    @Test
    void coordParsesAndFormats() {
        assertEquals(new Coord(637, 105), Coord.parse("637, 105"));
        assertEquals("637,105", new Coord(637, 105).format());
        assertThrows(IllegalArgumentException.class, () -> Coord.parse("637"));
        assertEquals(5, new Coord(0, 0).chebyshev(new Coord(3, 5)));
    }

    @Test
    void routeRejectsUnsafeNames() {
        assertThrows(IllegalArgumentException.class, () -> new Route("../x", "", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Route("a b", "", List.of()));
        Route r = new Route("sundries_2", "Karus", List.of(new Coord(0, 0), new Coord(3, 4)));
        assertEquals(5.0, r.length(), 1e-9);
        assertEquals(1, r.nearestIndex(new Coord(4, 4)));
    }

    @Test
    void recorderAddsAWaypointEveryMinStep() {
        RouteRecorder rec = new RouteRecorder(3, 20);
        long t = 0;
        for (int x = 0; x <= 10; x++) rec.offer(new Coord(x, 0), t += 200);
        assertEquals(List.of(new Coord(0, 0), new Coord(3, 0), new Coord(6, 0), new Coord(9, 0)), rec.points());
        rec.finish();
        assertEquals(new Coord(10, 0), rec.points().getLast());
        assertFalse(rec.offer(null, t + 200));
    }

    @Test
    void recorderDropsAMisreadJump() {
        RouteRecorder rec = new RouteRecorder(1, 10); // 10 units/s
        rec.offer(new Coord(100, 100), 0);
        assertFalse(rec.offer(new Coord(900, 100), 200), "800 units in 0.2 s is a misread");
        assertTrue(rec.offer(new Coord(101, 100), 400));
        assertEquals(1, rec.dropped());
        assertEquals(List.of(new Coord(100, 100), new Coord(101, 100)), rec.points());
    }

    @Test
    void recorderAcceptsARealJumpSeenSeveralTimes() {
        RouteRecorder rec = new RouteRecorder(1, 10);
        rec.offer(new Coord(0, 0), 0);
        assertFalse(rec.offer(new Coord(500, 500), 200));
        assertFalse(rec.offer(new Coord(500, 501), 400));
        assertTrue(rec.offer(new Coord(501, 501), 600), "three agreeing readings: the jump was real");
        assertEquals(new Coord(501, 501), rec.points().getLast());
    }

    @Test
    void storeRoundTripsListsAndFindsVariants(@TempDir Path dir) throws IOException {
        RouteStore store = new RouteStore(dir.resolve("routes"));
        assertEquals(List.of(), store.list());
        assertEquals("sundries", store.nextVariantName("sundries"));
        Route a = new Route("sundries", "Karus", List.of(new Coord(637, 105), new Coord(640, 110)));
        store.save(a);
        assertEquals(a, store.load("sundries").orElseThrow());
        assertEquals("sundries_2", store.nextVariantName("sundries"));
        store.save(new Route("sundries_2", "Karus", List.of(new Coord(650, 100))));
        store.save(new Route("sundries_x", "Karus", List.of(new Coord(1, 1))));
        store.save(new Route("inn", "Karus", List.of(new Coord(1, 1))));
        assertEquals(List.of("inn", "sundries", "sundries_2", "sundries_x"), store.list());
        assertEquals(List.of("sundries", "sundries_2"),
                store.loadVariants("sundries").stream().map(Route::name).toList());
        assertEquals("sundries_3", store.nextVariantName("sundries"));
        assertTrue(store.load("missing").isEmpty());
        assertFalse(Files.exists(dir.resolve("routes").resolve("sundries.route.tmp")));
    }

    @Test
    void storeRefusesACorruptFile(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("bad.route"), "name=bad\nzone=Karus\n1,2\nnot a coord\n");
        assertThrows(IOException.class, () -> new RouteStore(dir).load("bad"));
    }

    @Test
    void gridMarksRecordedSegmentsAndBlocks() {
        GridMap m = GridMap.fromRoutes(List.of(new Route("r", "", List.of(new Coord(0, 0), new Coord(10, 10)))), 1);
        assertTrue(m.isWalkable(new Coord(5, 5)));
        assertFalse(m.isWalkable(new Coord(5, 0)));
        m.markBlocked(new Coord(5, 5));
        assertFalse(m.isWalkable(new Coord(5, 5)));
        m.markSegment(new Coord(5, 5), new Coord(6, 6));
        assertFalse(m.isWalkable(new Coord(5, 5)), "a blocked cell stays blocked");
        assertEquals(new Coord(4, 4), m.nearestWalkableCell(new Coord(5, 4), 2).orElseThrow());
    }

    @Test
    void aStarFindsAWayAroundABlockOverWalkedGround() {
        // Two recorded walks: a straight one and one that bends around; the straight one gets blocked.
        Route straight = new Route("a", "", List.of(new Coord(0, 0), new Coord(20, 0)));
        Route bend = new Route("b", "", List.of(new Coord(0, 0), new Coord(5, 5), new Coord(15, 5), new Coord(20, 0)));
        GridMap m = GridMap.fromRoutes(List.of(straight, bend), 1);
        assertEquals(21, AStar.findPath(m, new Coord(0, 0), new Coord(20, 0)).orElseThrow().size());
        m.markBlocked(new Coord(10, 0));
        List<Coord> path = AStar.findPath(m, new Coord(0, 0), new Coord(20, 0)).orElseThrow();
        assertFalse(path.contains(new Coord(10, 0)));
        assertTrue(path.contains(new Coord(10, 5)), "goes over the bend");
        assertEquals(new Coord(20, 0), path.getLast());
        m.markBlocked(new Coord(10, 5));
        assertTrue(AStar.findPath(m, new Coord(0, 0), new Coord(20, 0)).isEmpty(), "no walked way left");
    }

    @Test
    void aStarSnapsAStartJustOffTheLine() {
        GridMap m = GridMap.fromRoutes(List.of(new Route("a", "", List.of(new Coord(0, 0), new Coord(10, 0)))), 1);
        assertTrue(AStar.findPath(m, new Coord(2, 2), new Coord(10, 0)).isPresent());
        assertTrue(AStar.findPath(m, new Coord(2, 9), new Coord(10, 0)).isEmpty(), "too far from known ground");
    }

    @Test
    void stuckDetectorNeedsRealMovement() {
        StuckDetector d = new StuckDetector(1000, 1.0);
        d.reset(new Coord(0, 0), 0);
        assertFalse(d.update(new Coord(0, 0), 900));
        assertTrue(d.update(new Coord(0, 0), 1000));
        assertFalse(d.update(new Coord(2, 0), 1100), "moved: not stuck");
        assertFalse(d.update(null, 1500));
        assertTrue(d.update(null, 2100), "unreadable for a second counts as stuck");
    }
}
