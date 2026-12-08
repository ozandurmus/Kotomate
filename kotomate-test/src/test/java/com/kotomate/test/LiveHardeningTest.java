package com.kotomate.test;

import com.kotomate.app.ActionWorker;
import com.kotomate.app.MainWorker;
import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.VipConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.KeyTiming;
import com.kotomate.modules.AutomationModule;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.PotionModule;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.modules.VipStorageModule;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.VisionEngine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Fixes from the live-session review: inventory gate, abortable / yielding actions, crit hold, queue order. */
class LiveHardeningTest {

    private static class Rec implements InputProvider {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final AtomicBoolean inventoryOpen = new AtomicBoolean();
        int mx;
        int my;

        @Override public void pressKey(KeyCode key) {
            events.add("key:" + key);
            if (key == KeyCode.I) inventoryOpen.set(!inventoryOpen.get());
        }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { mx = x; my = y; }
        @Override public void pressLeftMouse() { events.add("left:" + mx + "," + my); }
        @Override public void pressRightMouse() { events.add("right:" + mx + "," + my); }
    }

    private static Snapshot snap(long ts, Map<String, Double> values) {
        Map<String, Double> bars = new HashMap<>(values);
        bars.putIfAbsent("hp", 1.0);
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, bars, null, null, 0);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    /** 60x60 gray frame with red squares (side 8) centred on the given points. */
    private static CapturedFrame frameWithRedAt(Point2D... reds) {
        int w = 60;
        int h = 60;
        byte[] px = new byte[w * h * 3];
        for (int i = 0; i < px.length; i++) px[i] = (byte) 90;
        for (Point2D p : reds) {
            for (int y = p.y() - 4; y < p.y() + 4; y++) {
                for (int x = p.x() - 4; x < p.x() + 4; x++) {
                    int o = (y * w + x) * 3;
                    px[o] = (byte) 220;
                    px[o + 1] = 20;
                    px[o + 2] = 20;
                }
            }
        }
        return new CapturedFrame(w, h, 1L, px);
    }

    private static InventoryGate gate(Rec rec, CapturedFrame frame) {
        return new InventoryGate(() -> frame, f -> rec.inventoryOpen.get(), () -> true);
    }

    // ---- queue --------------------------------------------------------------------------------

    @Test
    void equalPrioritiesRunInArrivalOrderAndPollAboveOnlyTakesUrgentWork() {
        ActionQueue q = new ActionQueue(10);
        q.offer(new Action("zeta", 10, () -> { }));
        q.offer(new Action("alpha", 10, () -> { }));
        assertNull(q.pollAbove(10));
        q.offer(new Action("potion", 20, () -> { }));
        assertEquals("potion", q.pollAbove(10).id());
        assertEquals("zeta", q.poll().id(), "FIFO among equal priorities");
        assertEquals("alpha", q.poll().id());

        q.offer(new Action("potion-hp", 20, () -> { }));
        q.offer(new Action("farm-z", 11, () -> { }));
        assertEquals(1, q.retainIf(a -> a.id().startsWith("potion-")));
        assertEquals(1, q.size());
    }

    // ---- action steps -------------------------------------------------------------------------

    @Test
    void stepsRunHigherPriorityActionsInBetweenAndAbortWhenInterrupted() {
        ActionQueue q = new ActionQueue(10);
        List<String> log = new ArrayList<>();
        ActionSteps steps = new ActionSteps(ms -> log.add("wait"), q, 15);
        q.offer(new Action("potion", 20, () -> log.add("potion")));
        q.offer(new Action("farm", 10, () -> log.add("farm")));
        steps.pause(5);
        assertEquals(List.of("wait", "potion"), log, "only the higher-priority action runs in between");
        assertTrue(q.contains("farm"));

        Thread.currentThread().interrupt();
        try {
            assertThrows(ActionSteps.ActionAborted.class, () -> steps.pause(5));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void workerAbortsLongActionAndRestartsCleanlyAfterQuickStop() throws Exception {
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        ActionQueue q = new ActionQueue(10);
        ActionWorker worker = new ActionWorker(fsm, q);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch after = new CountDownLatch(1);
        AtomicInteger loops = new AtomicInteger();
        ActionSteps steps = new ActionSteps(ms -> {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, q, 15);
        q.offer(new Action("vip-dump", 15, () -> {
            started.countDown();
            while (loops.incrementAndGet() < 10_000) steps.pause(5);
        }));
        worker.start();
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS));
            worker.abortCurrent();
            q.offer(new Action("next", 10, after::countDown));
            assertTrue(after.await(2, TimeUnit.SECONDS), "the worker keeps running after an abort");
            assertTrue(loops.get() < 10_000, "the long action stopped early");

            worker.stop();
            worker.start();
            CountDownLatch again = new CountDownLatch(1);
            q.offer(new Action("again", 10, again::countDown));
            assertTrue(again.await(2, TimeUnit.SECONDS), "stop then start must leave a running loop");
        } finally {
            worker.stop();
        }
    }

    // ---- repair -------------------------------------------------------------------------------

    private static final Point2D WEAPON = new Point2D(10, 10);
    private static final Point2D BACKUP_BROKEN = new Point2D(30, 10);
    private static final Point2D BACKUP_OK = new Point2D(50, 10);

    private static RepairConfig repair() {
        return ProfileConfig.defaultRepairConfig().withEnabled(true).withWeaponSlot(WEAPON).withProbeSize(8)
                .withHammerSlot("F2", "DIGIT_7").withCooldownMs(1000).withSwapEnabled(true).withUseHammer(false)
                .withSwapItems(List.of(BACKUP_BROKEN, BACKUP_OK)).withToggleInventory(true);
    }

    @Test
    void closedInventoryIsOpenedAndKeptOpen() {
        Rec rec = new Rec();
        CapturedFrame healthy = frameWithRedAt();
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                gate(rec, healthy));
        ActionQueue q = new ActionQueue(10);
        Map<String, Double> closed = Map.of(RepairSwapModule.INVENTORY_PROBE, 0.0);
        m.evaluate(snap(0, closed), q);
        m.evaluate(snap(2900, closed), q);
        assertTrue(q.isEmpty(), "closed for less than 3 s: nothing yet");
        m.evaluate(snap(3000, closed), q);
        runAll(q);
        assertEquals(List.of("key:I"), rec.events, "opened, weapon healthy, left open");
        assertTrue(rec.inventoryOpen.get());

        m.evaluate(snap(3500, Map.of(RepairSwapModule.INVENTORY_PROBE, 1.0)), q);
        rec.inventoryOpen.set(false); // closed by hand
        m.evaluate(snap(4000, closed), q);
        m.evaluate(snap(6000, closed), q);
        assertTrue(q.isEmpty(), "it has to stay closed 3 s again");
        m.evaluate(snap(7000, closed), q);
        runAll(q);
        assertEquals(List.of("key:I", "key:I"), rec.events, "a closed inventory is opened again");
        assertTrue(rec.inventoryOpen.get());
    }

    @Test
    void closedReadingDoesNotCountWhileTheMouseIsOnTheInventory() {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                gate(rec, frameWithRedAt()));
        m.setMouseReturn(() -> new Point2D(30, 40), null); // resting on an item: its tooltip hides the anchor
        ActionQueue q = new ActionQueue(10);
        for (long t = 0; t <= 10_000; t += 500) m.evaluate(snap(t, Map.of(RepairSwapModule.INVENTORY_PROBE, 0.0)), q);
        assertTrue(q.isEmpty(), "no open/close while the user's mouse is on the inventory");
    }

    @Test
    void closedInventoryIsOpenedThenBrokenWeaponIsSwappedAndMouseLeavesTheSlots() {
        Rec rec = new Rec();
        CapturedFrame frame = frameWithRedAt(WEAPON, BACKUP_BROKEN);
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                gate(rec, frame));
        m.setMouseReturn(() -> new Point2D(51, 12), () -> new Point2D(400, 300));
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of(RepairSwapModule.INVENTORY_PROBE, 0.0)), q);
        m.setMouseReturn(() -> new Point2D(500, 500), () -> new Point2D(400, 300));
        m.evaluate(snap(0, Map.of(RepairSwapModule.INVENTORY_PROBE, 0.0)), q);
        m.evaluate(snap(3000, Map.of(RepairSwapModule.INVENTORY_PROBE, 0.0)), q);
        m.setMouseReturn(() -> new Point2D(51, 12), () -> new Point2D(400, 300));
        runAll(q);
        assertEquals(List.of("key:I", "right:50,10"), rec.events, "open, see the broken weapon, equip the backup");
        assertTrue(rec.inventoryOpen.get(), "inventory stays open after the swap");
        assertEquals(400, rec.mx, "the old position covered a slot, so the mouse is parked");
        assertEquals(300, rec.my);

        m.setMouseReturn(() -> new Point2D(200, 200), null);
        m.evaluate(snap(4500, Map.of(RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        assertEquals(List.of("key:I", "right:50,10", "right:50,10"), rec.events);
        assertEquals(200, rec.mx, "the mouse goes back where it was");
        assertEquals(200, rec.my);
    }

    @Test
    void brokenBackupIsSkippedAndInventoryIsNotToggledWhenAlreadyOpen() {
        Rec rec = new Rec();
        rec.inventoryOpen.set(true);
        CapturedFrame frame = frameWithRedAt(WEAPON, BACKUP_BROKEN);
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                gate(rec, frame));
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of(RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        assertEquals(List.of("right:50,10"), rec.events);
        assertTrue(rec.inventoryOpen.get());
    }

    @Test
    void failedOpenIsRetriedEveryFewSecondsThenSlower() {
        Rec rec = new Rec();
        InventoryGate stuck = new InventoryGate(() -> frameWithRedAt(WEAPON), f -> false, () -> true);
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                stuck);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of()), q);
        m.evaluate(snap(3000, Map.of()), q);
        runAll(q);
        assertEquals(List.of("key:I"), rec.events, "tried to open, no click on items while closed");
        assertEquals(1, m.failedOpens());
        m.evaluate(snap(4000, Map.of()), q);
        assertTrue(q.isEmpty(), "not again within 2 s");
        long t = 5000;
        for (int i = 0; i < 4; i++, t += 2000) {
            m.evaluate(snap(t, Map.of()), q);
            runAll(q);
        }
        assertEquals(5, m.failedOpens());
        m.evaluate(snap(t, Map.of()), q);
        assertTrue(q.isEmpty(), "after 5 failed tries the pace slows down");
        m.evaluate(snap(t + 3000, Map.of()), q);
        runAll(q);
        assertEquals(6, rec.events.size());

        m.evaluate(snap(t + 4000, Map.of(RepairSwapModule.INVENTORY_PROBE, 1.0)), q);
        assertEquals(0, m.failedOpens(), "seeing the inventory open resets the count");
    }

    @Test
    void neverTogglesWhileTheInventoryReadsOpen() {
        Rec rec = new Rec();
        rec.inventoryOpen.set(true);
        RepairSwapModule m = new RepairSwapModule(rec, LiveHardeningTest::repair, () -> KeyCode.F1, ms -> { },
                gate(rec, frameWithRedAt()));
        ActionQueue q = new ActionQueue(10);
        for (long t = 0; t < 20_000; t += 500) {
            m.evaluate(snap(t, Map.of(RepairSwapModule.PROBE, 0.0, RepairSwapModule.INVENTORY_PROBE, 1.0)), q);
            runAll(q);
        }
        assertTrue(rec.events.isEmpty());
        assertTrue(rec.inventoryOpen.get());
    }

    @Test
    void gameClickHoversHoldsAndRestsOnTheTarget() {
        List<String> seen = new ArrayList<>();
        Rec rec = new Rec() {
            @Override public void releaseRightMouse() { seen.add("release"); }
        };
        com.kotomate.modules.GameClick.right(rec, 7, 9, ms -> seen.add("wait:" + ms));
        assertEquals(List.of("right:7,9"), rec.events);
        assertEquals(List.of("wait:" + com.kotomate.modules.GameClick.HOVER_MS,
                "wait:" + com.kotomate.modules.GameClick.HOLD_MS, "release",
                "wait:" + com.kotomate.modules.GameClick.AFTER_MS), seen);
    }

    @Test
    void gateNeedsTwoClosedReadingsBeforeToggling() {
        Rec rec = new Rec();
        AtomicInteger reads = new AtomicInteger();
        // A tooltip over the anchor: the first reading says closed, the next one open again.
        InventoryGate gate = new InventoryGate(() -> frameWithRedAt(), f -> reads.incrementAndGet() > 1,
                () -> true);
        assertEquals(InventoryGate.Opened.ALREADY,
                gate.ensureOpen(rec, new com.kotomate.core.action.ActionSteps(ms -> { }, null, 0)));
        assertTrue(rec.events.isEmpty(), "no toggle on a single closed reading");
    }

    @Test
    void gateClicksTheInventoryButtonInsteadOfPressingI() {
        Rec rec = new Rec();
        AtomicInteger clicks = new AtomicInteger();
        Rec clicker = new Rec() {
            @Override public void pressLeftMouse() {
                super.pressLeftMouse();
                clicks.incrementAndGet();
                inventoryOpen.set(!inventoryOpen.get());
            }
        };
        InventoryGate gate = new InventoryGate(() -> frameWithRedAt(), f -> clicker.inventoryOpen.get(), () -> true,
                null, () -> new Point2D(40, 500));
        assertEquals(InventoryGate.Opened.BY_US,
                gate.ensureOpen(clicker, new com.kotomate.core.action.ActionSteps(ms -> { }, null, 0)));
        assertEquals(List.of("left:40,500"), clicker.events);
        assertEquals(1, clicks.get());
        assertEquals(350, clicker.my, "the mouse leaves the button after the click");
        assertTrue(rec.events.isEmpty());
    }

    @Test
    void swapsAreNeverCloserThanTheMinimumGap() {
        Rec rec = new Rec();
        rec.inventoryOpen.set(true);
        CapturedFrame frame = frameWithRedAt(WEAPON);
        RepairSwapModule m = new RepairSwapModule(rec, () -> repair().withCooldownMs(3), () -> KeyCode.F1,
                ms -> { }, gate(rec, frame));
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of(RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        m.evaluate(snap(500, Map.of(RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        assertEquals(1, rec.events.size(), "the icon has not updated yet: no second swap 500 ms later");
        m.evaluate(snap(1600, Map.of(RepairSwapModule.PROBE, 1.0)), q);
        runAll(q);
        assertEquals(2, rec.events.size());
    }

    // ---- VIP ----------------------------------------------------------------------------------

    private static VipConfig vip() {
        return ProfileConfig.defaultVipConfig().withEnabled(true).withTimerMode(true).withIntervalMs(1000)
                .withSlot1(new Point2D(5, 5)).withSlotLast(new Point2D(35, 20)).withVipButton(new Point2D(50, 50))
                .withProtectedSlots(java.util.stream.IntStream.rangeClosed(3, 28).boxed().toList())
                .withStepDelayMs(100).withEnterAfterEach(false).withCloseWithEsc(true);
    }

    @Test
    void vipDumpAbortsWhenInventoryStaysClosed() {
        Rec rec = new Rec();
        InventoryGate stuck = new InventoryGate(() -> frameWithRedAt(), f -> false, () -> true);
        VipStorageModule m = new VipStorageModule(rec, LiveHardeningTest::vip, null, null, ms -> { }, stuck);
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.dumpNow(q));
        runAll(q);
        assertEquals(List.of("key:I"), rec.events);
        assertEquals(1, m.abortedCount());
        assertEquals(0, m.dumpCount());
    }

    @Test
    void vipDumpLetsAPotionRunBetweenSlots() {
        Rec rec = new Rec();
        rec.inventoryOpen.set(true);
        ActionQueue q = new ActionQueue(10);
        AtomicInteger waits = new AtomicInteger();
        VipStorageModule m = new VipStorageModule(rec, LiveHardeningTest::vip, null, null, ms -> {
            if (waits.incrementAndGet() == 2) q.offer(new Action("potion-hp", 20, () -> rec.events.add("POT")));
        }, gate(rec, frameWithRedAt()));
        assertTrue(m.dumpNow(q));
        runAll(q);
        assertEquals(List.of("left:50,50", "left:50,50", "right:5,5", "POT", "right:10,5", "key:ESCAPE"),
                rec.events);
        assertEquals(2, m.depositedCount());
    }

    // ---- potion -------------------------------------------------------------------------------

    @Test
    void potionCooldownIsNotConsumedWhenTheQueueIsFull() {
        Rec rec = new Rec();
        ActionQueue full = new ActionQueue(1);
        full.offer(new Action("busy", 1, () -> { }));
        PotionModule pot = new PotionModule(rec, "hp", 0.5, KeyCode.F1, KeyCode.DIGIT_9, KeyCode.F1, false, 1500, 20);
        pot.evaluate(snap(0, Map.of("hp", 0.2)), full);
        assertFalse(full.contains("potion-hp-DIGIT_9"));
        full.clear();
        pot.evaluate(snap(100, Map.of("hp", 0.2)), full);
        assertTrue(full.contains("potion-hp-DIGIT_9"), "the next frame may still queue the pot");
    }

    // ---- humanized gaps -----------------------------------------------------------------------

    @Test
    void humanizedGapsPauseAfterTapsAndBeforeClicks() {
        Rec rec = new Rec();
        List<Long> sleeps = new ArrayList<>();
        HumanizedInputProvider p = new HumanizedInputProvider(rec, KeyTiming.DEFAULT, new SplittableRandom(1),
                sleeps::add, true);
        p.tap(KeyCode.Q);
        assertEquals(2, sleeps.size(), "hold + gap");
        assertTrue(sleeps.get(1) >= 20 && sleeps.get(1) <= 60, sleeps.toString());
        sleeps.clear();
        p.rightClick(3, 4);
        assertEquals(2, sleeps.size(), "settle + hold");
        assertTrue(sleeps.get(0) >= 30 && sleeps.get(0) <= 50, sleeps.toString());
    }

    // ---- crit hold ----------------------------------------------------------------------------

    private static final class Counting implements AutomationModule {
        final String name;
        final AtomicInteger calls = new AtomicInteger();

        Counting(String name) {
            this.name = name;
        }

        @Override public String name() { return name; }
        @Override public void evaluate(Snapshot snapshot, ActionQueue queue) { calls.incrementAndGet(); }
    }

    @Test
    void criticalHpKeepsOnlyPotionModulesRunning() throws Exception {
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        SnapshotPublisher publisher = new SnapshotPublisher();
        Counting pot = new Counting("pot");
        Counting farm = new Counting("farm");
        AtomicInteger holds = new AtomicInteger();
        AtomicInteger pauses = new AtomicInteger();
        ProfileConfig.Profile profile = ProfileConfig.defaultProfile();
        MainWorker worker = MainWorker.builder(new MockCaptureSource(8, 8, new byte[8 * 8 * 3]), new VisionEngine(),
                        fsm, new ActionQueue(16), publisher)
                .liveBars(List::of)
                .liveProfile(() -> profile)
                .liveProbes(f -> Map.of("hp", 0.05))
                .modules(List.of(pot, farm))
                .critExempt(mod -> mod == pot)
                .onCritHold(holds::incrementAndGet)
                .onCritGuard(pauses::incrementAndGet)
                .pollIntervalMs(1)
                .build();
        worker.start();
        try {
            long deadline = System.currentTimeMillis() + 3000;
            while (pot.calls.get() < 20 && System.currentTimeMillis() < deadline) Thread.sleep(5);
        } finally {
            worker.stop();
        }
        assertTrue(pot.calls.get() >= 20, "potions keep running at critical HP");
        assertTrue(farm.calls.get() <= 2, "farm only ran on the frames before the guard confirmed");
        assertEquals(1, holds.get());
        assertEquals(0, pauses.get(), "no full pause before the hold timeout");
    }
}
