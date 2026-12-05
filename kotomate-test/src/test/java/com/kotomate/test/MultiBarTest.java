package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotBuilder;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.PotionModule;
import com.kotomate.vision.BarReader;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.HsvAnalyzer;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MultiBarTest {

    private static final BarSpec RED = new BarSpec("hp", 0, 0, 10, 4, 340, 20, 0.35, 0.25);
    private static final BarSpec BLUE = new BarSpec("mp", 0, 5, 10, 4, 200, 250, 0.35, 0.25);

    /** Paints columns [0,cols) of rows [y0,y0+h) with the given colour; rest is dark grey. */
    private static void paint(byte[] px, int w, int y0, int h, int cols, int r, int g, int b) {
        for (int y = y0; y < y0 + h; y++) {
            for (int x = 0; x < cols; x++) {
                int o = (y * w + x) * 3;
                px[o] = (byte) r;
                px[o + 1] = (byte) g;
                px[o + 2] = (byte) b;
            }
        }
    }

    private static CapturedFrame frame(int redCols, int blueCols) {
        byte[] px = new byte[10 * 10 * 3];
        paint(px, 10, 0, 4, redCols, 220, 20, 20);
        paint(px, 10, 5, 4, blueCols, 20, 40, 220);
        return new CapturedFrame(10, 10, 1L, px);
    }

    // ---- BarSpec ----

    @Test
    void barSpecNormalHue() {
        BarSpec s = new BarSpec("mp", 0, 0, 5, 5, 200, 250, 0.3, 0.2);
        assertTrue(s.contains(220, 0.5, 0.5));
        assertTrue(s.contains(200, 0.3, 0.2));
        assertFalse(s.contains(199, 0.5, 0.5));
        assertFalse(s.contains(220, 0.29, 0.5));
        assertFalse(s.contains(220, 0.5, 0.19));
    }

    @Test
    void barSpecWrapAroundHue() {
        assertTrue(RED.contains(350, 0.9, 0.9));
        assertTrue(RED.contains(5, 0.9, 0.9));
        assertTrue(RED.contains(340, 0.9, 0.9));
        assertTrue(RED.contains(20, 0.9, 0.9));
        assertFalse(RED.contains(180, 0.9, 0.9));
    }

    @Test
    void barSpecValidation() {
        assertThrows(IllegalArgumentException.class, () -> new BarSpec(" ", 0, 0, 1, 1, 0, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 0, 1, 0, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 1, 0, 0, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 1, 1, -1, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 1, 1, 0, 361, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 1, 1, 0, 1, 1.1, 0));
        assertThrows(IllegalArgumentException.class, () -> new BarSpec("a", 0, 0, 1, 1, 0, 1, 0, -0.1));
    }

    // ---- HsvAnalyzer / BarReader ----

    @Test
    void hsvAtReturnsHueAndOutOfBoundsZeros() {
        CapturedFrame f = frame(10, 0);
        double[] hsv = new HsvAnalyzer().hsvAt(f, 0, 0);
        assertTrue(hsv[0] < 1.0 || hsv[0] > 359.0);
        assertArrayEquals(new double[]{0, 0, 0}, new HsvAnalyzer().hsvAt(f, 99, 99));
    }

    @Test
    void columnReaderHalfFilled() {
        assertEquals(0.5, new BarReader().read(frame(5, 0), RED), 1e-9);
        assertEquals(1.0, new BarReader().read(frame(10, 0), RED), 1e-9);
        assertEquals(0.0, new BarReader().read(frame(0, 0), RED), 1e-9);
    }

    @Test
    void columnReaderPartialColumnCountsAtFiftyPercent() {
        byte[] px = new byte[10 * 10 * 3];
        paint(px, 10, 0, 2, 4, 220, 20, 20); // 2 of 4 rows -> exactly 50% -> filled
        assertEquals(0.4, new BarReader().read(new CapturedFrame(10, 10, 1L, px), RED), 1e-9);
        byte[] px2 = new byte[10 * 10 * 3];
        paint(px2, 10, 0, 1, 4, 220, 20, 20); // 1 of 4 rows -> not filled
        assertEquals(0.0, new BarReader().read(new CapturedFrame(10, 10, 1L, px2), RED), 1e-9);
    }

    @Test
    void columnReaderBridgesShortGapsButStopsAtLongOnes() {
        byte[] px = new byte[10 * 10 * 3];
        paint(px, 10, 0, 4, 3, 220, 20, 20);
        // column 3 empty (e.g. a white digit), column 4.. filled again: a 1-column gap is bridged
        for (int y = 0; y < 4; y++) {
            for (int x = 4; x < 10; x++) {
                int o = (y * 10 + x) * 3;
                px[o] = (byte) 220; px[o + 1] = 20; px[o + 2] = 20;
            }
        }
        assertEquals(1.0, new BarReader().read(new CapturedFrame(10, 10, 1L, px), RED), 1e-9);
        // columns 3..5 empty: longer than the allowed gap, the fill ends at column 3
        byte[] px2 = new byte[10 * 10 * 3];
        paint(px2, 10, 0, 4, 3, 220, 20, 20);
        for (int y = 0; y < 4; y++) {
            for (int x = 6; x < 10; x++) {
                int o = (y * 10 + x) * 3;
                px2[o] = (byte) 220; px2[o + 1] = 20; px2[o + 2] = 20;
            }
        }
        assertEquals(0.3, new BarReader().read(new CapturedFrame(10, 10, 1L, px2), RED), 1e-9);
    }

    @Test
    void columnReaderRejectsWrongHue() {
        assertEquals(0.0, new BarReader().read(frame(10, 0),
                new BarSpec("x", 0, 0, 10, 4, 200, 250, 0.35, 0.25)), 1e-9);
    }

    @Test
    void columnReaderOutOfBoundsIsZero() {
        BarSpec off = new BarSpec("off", 50, 50, 5, 5, 0, 360, 0, 0);
        assertEquals(0.0, new BarReader().read(frame(10, 10), off), 1e-9);
    }

    // ---- VisionEngine + Snapshot ----

    @Test
    void engineMeasuresAllBars() {
        VisionResult vr = new VisionEngine().analyzeBars(frame(6, 3), List.of(RED, BLUE), List.of());
        assertEquals(0.6, vr.bar("hp").orElseThrow(), 1e-9);
        assertEquals(0.3, vr.bar("mp").orElseThrow(), 1e-9);
    }

    @Test
    void snapshotBuilderCarriesMultipleBars() {
        VisionResult vr = new VisionEngine().analyzeBars(frame(6, 3), List.of(RED, BLUE), List.of());
        SnapshotBuilder b = SnapshotBuilder.frame(1, 10, 10);
        for (var e : vr.bars().entrySet()) b = b.bar(e.getKey(), e.getValue());
        Snapshot s = b.bar("extra", 5.0).build();
        assertEquals(0.6, s.bar("hp").orElseThrow(), 1e-9);
        assertEquals(0.3, s.bar("mp").orElseThrow(), 1e-9);
        assertEquals(1.0, s.bar("extra").orElseThrow(), 1e-9);
        assertTrue(s.bar("nope").isEmpty());
        assertEquals(0.6, s.barFillRatio(), 1e-9);
    }

    @Test
    void snapshotLegacyConstructorAndValidation() {
        Snapshot s = new Snapshot(0, 0, 1, 1, FSMState.IDLE, 0.4, null, null, 0);
        assertEquals(Map.of("hp", 0.4), s.bars());
        assertEquals(1.0, Snapshot.empty(FSMState.IDLE).barFillRatio());
        assertEquals(1.0, new Snapshot(0, 0, 1, 1, FSMState.IDLE, (Map<String, Double>) null, null, null, 0).barFillRatio());
        assertThrows(IllegalArgumentException.class,
                () -> new Snapshot(0, 0, 1, 1, FSMState.IDLE, Map.of("mp", 1.5), null, null, 0));
    }

    // ---- PotionModule ----

    private static final class Rec implements InputProvider {
        final List<KeyCode> pressed = new ArrayList<>();
        @Override public void pressKey(KeyCode key) { pressed.add(key); }
        @Override public void releaseKey(KeyCode key) { }
    }

    @Test
    void potionBoundToMpIgnoresHp() {
        Rec in = new Rec();
        ActionQueue q = new ActionQueue(10);
        PotionModule mp = new PotionModule(in, "mp", 0.5, KeyCode.W, 1000, 20);
        assertEquals("mp", mp.barName());
        Snapshot lowHpOnly = new Snapshot(0, 0, 1, 1, FSMState.MONITORING,
                Map.of("hp", 0.1, "mp", 0.9), null, null, 0);
        mp.evaluate(lowHpOnly, q);
        assertNull(q.poll());

        Snapshot lowMp = new Snapshot(5000, 0, 1, 1, FSMState.MONITORING,
                Map.of("hp", 0.9, "mp", 0.1), null, null, 0);
        mp.evaluate(lowMp, q);
        Action a = q.poll();
        assertNotNull(a);
        assertEquals("potion-mp-W", a.id());
        a.action().run();
        assertEquals(List.of(KeyCode.W), in.pressed);
    }

    @Test
    void potionDefaultsToHp() {
        Rec in = new Rec();
        ActionQueue q = new ActionQueue(10);
        PotionModule hp = new PotionModule(in, 0.5, KeyCode.Q, 1000);
        assertEquals("hp", hp.barName());
        hp.evaluate(new Snapshot(0, 0, 1, 1, FSMState.MONITORING,
                Map.of("hp", 0.1, "mp", 0.9), null, null, 0), q);
        assertEquals("potion-hp-Q", q.poll().id());
    }
}
