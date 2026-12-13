package com.kotomate.app;

import com.kotomate.app.map.MapCalibration;
import com.kotomate.app.map.MapCalibration.Ref;
import com.kotomate.app.map.MapPoint;
import com.kotomate.app.map.ZoneMaps;
import com.kotomate.core.nav.Coord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapDataTest {

    @Test
    void calibrationMapsBothWaysWithAFlippedYAxis() {
        // Image 1000 px for 1024 game units, game y grows upwards.
        MapCalibration c = new MapCalibration(new Ref(0, 1000, new Coord(0, 0)), new Ref(1000, 0, new Coord(1024, 1024)));
        assertArrayEquals(new double[]{500, 500}, c.toPixel(new Coord(512, 512)), 1e-9);
        assertArrayEquals(new double[]{0, 1000}, c.toPixel(new Coord(0, 0)), 1e-9);
        assertEquals(new Coord(497, 567), c.toGame(c.toPixel(new Coord(497, 567))[0], c.toPixel(new Coord(497, 567))[1]));
    }

    @Test
    void karusEslantMapIsOnePixelPerUnitWithYUp() {
        // The 1024x1024 zone image: image x = game x, image y = 1024 - game y.
        MapCalibration c = new MapCalibration(new Ref(0, 1024, new Coord(0, 0)), new Ref(1024, 0, new Coord(1024, 1024)));
        assertArrayEquals(new double[]{497, 457}, c.toPixel(new Coord(497, 567)), 1e-9); // Ardin
        assertArrayEquals(new double[]{507, 446}, c.toPixel(new Coord(507, 578)), 1e-9); // Inn Hostess
        assertEquals(new Coord(637, 105), c.toGame(637, 919));
        assertEquals(c, MapCalibration.plain(1024, 1024));
    }

    @Test
    void calibrationNeedsTwoDistinctPoints() {
        assertThrows(IllegalArgumentException.class,
                () -> new MapCalibration(new Ref(0, 0, new Coord(1, 1)), new Ref(10, 10, new Coord(1, 5))));
        assertThrows(IllegalArgumentException.class,
                () -> new MapCalibration(new Ref(0, 0, new Coord(1, 1)), new Ref(0, 10, new Coord(5, 5))));
    }

    @Test
    void calibrationRoundTrips(@TempDir Path dir) throws IOException {
        MapCalibration c = new MapCalibration(new Ref(12.5, 900, new Coord(10, 20)), new Ref(800, 40.25, new Coord(900, 950)));
        Path f = dir.resolve("maps").resolve("karus-eslant.calib");
        c.save(f);
        assertEquals(c, MapCalibration.load(f));
    }

    @Test
    void pointsLoadFromCsvWithQuotesAndSkipBadLines(@TempDir Path dir) throws IOException {
        Path csv = dir.resolve("karus-eslant-points.csv");
        Files.writeString(csv, String.join("\n",
                "type,name,info,x,y,incomplete_extra",
                "NPC,Ardin,Sarf malzemesi,497,567,",
                "MOB,\"Badin's Servant, the \"\"old\"\"\",,128,703,",
                "BOSS,Breth,Zorba,923,632,",
                "MOB,Booro,,795,935,5",
                "MOB,Broken,,x,1,"));
        int[] skipped = {0};
        List<MapPoint> pts = MapPoint.load(csv, skipped);
        assertEquals(4, pts.size());
        assertEquals(1, skipped[0]);
        assertEquals(new MapPoint(MapPoint.Type.NPC, "Ardin", "Sarf malzemesi", new Coord(497, 567), 0), pts.get(0));
        assertEquals("Badin's Servant, the \"old\"", pts.get(1).name());
        assertEquals(MapPoint.Type.BOSS, pts.get(2).type());
        assertEquals(5, pts.get(3).incompleteExtra());
    }

    @Test
    void zoneFilesAreFoundBySlug(@TempDir Path dir) throws IOException {
        assertEquals("karus-eslant", ZoneMaps.slug(" Karus Eslant "));
        ZoneMaps m = new ZoneMaps(dir);
        assertEquals(List.of("karus-eslant"), m.zones(), "bundled");
        Files.writeString(m.points("Karus Eslant"), "type,name,info,x,y,incomplete_extra\n");
        Files.writeString(m.calibration("moradon"), "");
        assertEquals(List.of("karus-eslant", "moradon"), m.zones());
        assertEquals(dir.resolve("karus-eslant.png"), m.background("Karus Eslant"));
    }

    @Test
    void karusEslantShipsWithKotomate(@TempDir Path empty) throws IOException {
        ZoneMaps maps = new ZoneMaps(empty.resolve("none"));
        assertEquals(List.of("karus-eslant"), maps.zones());
        assertEquals("gömülü", maps.source(ZoneMaps.calibrationName("Karus Eslant")));
        assertEquals(MapCalibration.plain(1024, 1024), maps.loadCalibration("Karus Eslant"));
        int[] skipped = {0};
        List<MapPoint> pts = maps.loadPoints("karus-eslant", skipped);
        assertEquals(0, skipped[0]);
        assertEquals(159, pts.size());
        assertEquals(16, pts.stream().filter(p -> p.type() == MapPoint.Type.NPC).count());
        assertTrue(pts.stream().anyMatch(p -> p.name().equals("Ardin")));
    }

    @Test
    void userFilesOverrideTheBundledOnes(@TempDir Path dir) throws IOException {
        ZoneMaps maps = new ZoneMaps(dir);
        Files.writeString(dir.resolve("karus-eslant-points.csv"), "type,name,info,x,y,incomplete_extra\nNPC,X,,1,2,\n");
        assertEquals("kullanıcı", maps.source(ZoneMaps.pointsName("karus-eslant")));
        assertEquals(1, maps.loadPoints("karus-eslant", null).size());
        assertEquals("gömülü", maps.source(ZoneMaps.calibrationName("karus-eslant")));
    }

    @Test
    void savingAPointCopiesTheBundledListFirst(@TempDir Path dir) throws IOException {
        ZoneMaps maps = new ZoneMaps(dir);
        maps.appendPoint("karus-eslant", MapPoint.Type.NPC, "Ardin, tamir", "oyunda", new Coord(540, 563));
        List<MapPoint> pts = maps.loadPoints("karus-eslant", null);
        assertEquals(160, pts.size());
        MapPoint last = pts.getLast();
        assertEquals("Ardin, tamir", last.name());
        assertEquals(new Coord(540, 563), last.at());
        maps.appendPoint("new-zone", MapPoint.Type.OTHER, "a", "", new Coord(1, 1));
        assertEquals(1, maps.loadPoints("new-zone", null).size());
    }
}
