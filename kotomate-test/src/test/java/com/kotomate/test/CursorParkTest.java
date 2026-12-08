package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.VipConfig;
import com.kotomate.core.config.ProfileConfig.WeaponSwapConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.modules.VipStorageModule;
import com.kotomate.modules.WeaponSwapModule;
import com.kotomate.vision.CapturedFrame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** After an item is clicked or dragged the cursor leaves it, so the item tooltip cannot spoil the next read. */
class CursorParkTest {

    private static final Point2D PARK = new Point2D(960, 540);

    private static final class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();
        int mx;
        int my;

        @Override public void pressKey(KeyCode key) { events.add("key:" + key); }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { mx = x; my = y; events.add("move:" + x + "," + y); }
        @Override public void pressLeftMouse() { events.add("left:" + mx + "," + my); }
        @Override public void pressRightMouse() { events.add("right:" + mx + "," + my); }
    }

    private static CapturedFrame gray() {
        byte[] px = new byte[60 * 60 * 3];
        java.util.Arrays.fill(px, (byte) 90);
        return new CapturedFrame(60, 60, 1L, px);
    }

    /** Open inventory gate that records which cursor position each screen read saw. */
    private static InventoryGate gate(Rec rec, List<String> reads, Point2D park) {
        return new InventoryGate(() -> {
            reads.add(rec.mx + "," + rec.my);
            return gray();
        }, f -> true, () -> true, null, () -> park);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    private static Snapshot snap(long ts, Map<String, Double> bars) {
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, bars, null, null, 0);
    }

    @Test
    void weaponSwapParksTheCursorBeforeCheckingTheWornWeapon() {
        for (boolean drag : new boolean[] {false, true}) {
            Rec rec = new Rec();
            List<String> reads = new ArrayList<>();
            WeaponSwapConfig cfg = new WeaponSwapConfig(true, "mp", 0.30, 0.90, new Point2D(10, 10),
                    new Point2D(40, 40), drag);
            WeaponSwapModule m = new WeaponSwapModule(rec, () -> cfg, null, null, ms -> { }, gate(rec, reads, PARK));
            ActionQueue q = new ActionQueue(10);
            m.evaluate(snap(0, Map.of("hp", 1.0, "mp", 0.1)), q);
            runAll(q);
            assertEquals("move:960,540", rec.events.getLast(), "drag=" + drag + " " + rec.events);
            assertEquals("960,540", reads.getLast(), "the check after the swap reads with the cursor parked");
            assertEquals(1, m.swapCount());
        }
    }

    @Test
    void repairBackupSwapAndEquipAllParkTheCursor() {
        RepairConfig cfg = ProfileConfig.defaultRepairConfig().withEnabled(true).withWeaponSlot(new Point2D(10, 10))
                .withProbeSize(8).withSwapEnabled(true).withUseHammer(false).withCooldownMs(1000)
                .withSwapItems(List.of(new Point2D(30, 10), new Point2D(50, 10))).withToggleInventory(true);
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                gate(rec, new ArrayList<>(), PARK));
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.equipAll(q));
        runAll(q);
        assertEquals(List.of("move:30,10", "right:30,10", "move:50,10", "right:50,10", "move:960,540"), rec.events);

        // Broken weapon (probe value; no frame to re-check) -> the first backup is equipped, then the cursor parks.
        Rec rec2 = new Rec();
        RepairSwapModule broken = new RepairSwapModule(rec2, () -> cfg.withBrokenThreshold(0.5), () -> KeyCode.F1,
                ms -> { }, new InventoryGate(() -> null, f -> true, () -> true, null, () -> PARK));
        broken.evaluate(snap(0, Map.of("hp", 1.0, RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        assertEquals(List.of("move:30,10", "right:30,10", "move:960,540"), rec2.events);
    }

    @Test
    void vipDumpParksAfterTheVipButtonAndAfterDepositing() {
        VipConfig cfg = ProfileConfig.defaultVipConfig().withEnabled(true)
                .withSlot1(new Point2D(5, 5)).withSlotLast(new Point2D(35, 20)).withVipButton(new Point2D(50, 50))
                .withProtectedSlots(java.util.stream.IntStream.rangeClosed(2, 28).boxed().toList())
                .withStepDelayMs(100).withEnterAfterEach(false).withCloseWithEsc(false).withDoubleClickButton(false);
        Rec rec = new Rec();
        List<String> reads = new ArrayList<>();
        InventoryGate g = gate(rec, reads, PARK);
        VipStorageModule m = new VipStorageModule(rec, () -> cfg, g.grab(), () -> null, ms -> { }, g);
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.dumpNow(q));
        runAll(q);
        Point2D slot1 = cfg.slotCenter(1, true);
        assertEquals(List.of("move:50,50", "left:50,50", "move:960,540",
                "move:" + slot1.x() + "," + slot1.y(), "right:" + slot1.x() + "," + slot1.y(), "move:960,540"),
                rec.events);
        assertEquals("960,540", reads.getLast(), "slots are read with the cursor off the VIP button");
    }

    @Test
    void noParkPointOrStopLeavesTheCursorAlone() {
        Rec rec = new Rec();
        InventoryGate.UNKNOWN.parkCursor(rec);
        new InventoryGate(() -> null, f -> true, () -> true, null, () -> null).parkCursor(rec);
        InventoryGate g = new InventoryGate(() -> null, f -> true, () -> true, null, () -> PARK);
        Thread.currentThread().interrupt();
        try {
            g.parkCursor(rec);
        } finally {
            Thread.interrupted();
        }
        assertTrue(rec.events.isEmpty(), rec.events.toString());
        g.parkCursor(rec);
        assertEquals(List.of("move:960,540"), rec.events);
    }
}
