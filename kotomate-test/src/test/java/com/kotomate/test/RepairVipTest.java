package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.VipConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.modules.VipStorageModule;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.SlotProbe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Repair & swap and VIP storage: config, probes, module decisions and the recorded input sequences. */
class RepairVipTest {

    @TempDir
    Path dir;
    private String oldProfile;
    private String oldTemplates;

    private static class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();
        int mx;
        int my;

        @Override public void pressKey(KeyCode key) { events.add("key:" + key); }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { mx = x; my = y; }
        @Override public void pressLeftMouse() { events.add("left:" + mx + "," + my); }
        @Override public void pressRightMouse() { events.add("right:" + mx + "," + my); }
    }

    @BeforeEach
    void isolate() {
        oldProfile = System.getProperty("kotomate.profile.path");
        oldTemplates = System.getProperty("kotomate.templates.dir");
        System.setProperty("kotomate.profile.path", dir.resolve("profile.properties").toString());
        System.setProperty("kotomate.templates.dir", dir.resolve("templates").toString());
    }

    @AfterEach
    void restore() {
        restore("kotomate.profile.path", oldProfile);
        restore("kotomate.templates.dir", oldTemplates);
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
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

    private static CapturedFrame solid(int w, int h, int r, int g, int b) {
        byte[] px = new byte[w * h * 3];
        for (int i = 0; i < px.length; i += 3) {
            px[i] = (byte) r;
            px[i + 1] = (byte) g;
            px[i + 2] = (byte) b;
        }
        return new CapturedFrame(w, h, 0, px);
    }

    private static VipConfig grid() {
        return ProfileConfig.defaultVipConfig().withEnabled(true)
                .withSlot1(new Point2D(100, 200)).withSlotLast(new Point2D(400, 350))
                .withVipButton(new Point2D(50, 60));
    }

    // ---- config -------------------------------------------------------------------------------

    @Test
    void repairAndVipSettingsSurviveSaveAndLoad() throws Exception {
        Profile p = ProfileConfig.defaultProfile();
        RepairConfig r = p.repair().withEnabled(true).withWeaponSlot(new Point2D(11, 22)).withBrokenThreshold(0.55)
                .withHammerSlot("F3", "DIGIT_5").withSwapEnabled(true)
                .withSwapItems(List.of(new Point2D(1, 2), new Point2D(3, 4))).withCooldownMs(1234);
        VipConfig v = grid().withVipSlot1(new Point2D(100, 150)).withTransferSlots(List.of(28, 1, 1, 99))
                .withEnterAfterEach(true);
        Path file = dir.resolve("p.properties");
        ProfileConfig.save(p.withRepair(r).withVip(v), file);
        Profile loaded = ProfileConfig.load(file);
        assertEquals(r, loaded.repair());
        assertEquals(v, loaded.vip());
        assertEquals(List.of(1, 28), loaded.vip().transferSlots());
    }

    @Test
    void oldProtectedSlotsBecomeTheComplementAsTransferSlots() throws Exception {
        Path file = dir.resolve("old-vip.properties");
        java.nio.file.Files.writeString(file, "vip.enabled=true\nvip.protected=21,22,23,24,25,26,27,28\n"
                + "vip.timerMode=true\nvip.intervalMs=60000\nvip.checkSlot=14\n");
        VipConfig v = ProfileConfig.load(file).vip();
        assertTrue(v.enabled());
        assertEquals(java.util.stream.IntStream.rangeClosed(1, 20).boxed().toList(), v.transferSlots());

        java.nio.file.Files.writeString(file, "vip.enabled=true\nvip.protected=\n");
        assertEquals(28, ProfileConfig.load(file).vip().transferSlots().size(), "nothing protected: all ticked");
        java.nio.file.Files.writeString(file, "vip.enabled=true\nvip.protected=1\nvip.transferSlots=5,6\n");
        assertEquals(List.of(5, 6), ProfileConfig.load(file).vip().transferSlots(), "new key wins");
    }

    @Test
    void oldProfilesLoadWithDisabledDefaults() throws Exception {
        Path file = dir.resolve("old.properties");
        java.nio.file.Files.writeString(file, "mainSkillBar=F2\n");
        Profile loaded = ProfileConfig.load(file);
        assertFalse(loaded.repair().enabled());
        assertFalse(loaded.vip().enabled());
        assertNull(loaded.repair().weaponSlot());
        assertTrue(loaded.vip().transferSlots().isEmpty(), "no slot ticked by default");
        assertFalse(VipStorageModule.ready(grid().withTransferSlots(List.of())), "not ready without a ticked slot");
    }

    @Test
    void vipGridComputesSlotCentresAndVipOffset() {
        VipConfig v = grid();
        assertTrue(v.gridCalibrated());
        assertEquals(50.0, v.spacingX(), 1e-9);
        assertEquals(50.0, v.spacingY(), 1e-9);
        assertEquals(30, v.probeSize());
        assertEquals(new Point2D(100, 200), v.slotCenter(1, false));
        assertEquals(new Point2D(400, 200), v.slotCenter(7, false));
        assertEquals(new Point2D(100, 250), v.slotCenter(8, false));
        assertEquals(new Point2D(400, 350), v.slotCenter(28, false));
        assertNull(v.slotCenter(29, false));
        VipConfig shifted = v.withVipSlot1(new Point2D(100, 150));
        assertEquals(new Point2D(150, 150), shifted.slotCenter(2, true));
        assertEquals(new Point2D(150, 200), shifted.slotCenter(2, false));
        assertFalse(v.withSlotLast(new Point2D(90, 350)).gridCalibrated());
    }

    // ---- probes -------------------------------------------------------------------------------

    @Test
    void redRatioSeesBrokenTintOnly() {
        assertEquals(1.0, SlotProbe.redRatio(solid(40, 40, 200, 30, 30), 20, 20, 20), 1e-9);
        assertEquals(0.0, SlotProbe.redRatio(solid(40, 40, 120, 120, 120), 20, 20, 20), 1e-9);
        assertEquals(0.0, SlotProbe.redRatio(solid(40, 40, 30, 30, 200), 20, 20, 20), 1e-9);
        assertEquals(0.0, SlotProbe.redRatio(solid(40, 40, 200, 30, 30), 500, 500, 20), 1e-9);
    }

    @Test
    void similarityIsOneForSameImageAndDropsForDifferentOne() {
        CapturedFrame gray = solid(60, 60, 40, 40, 40);
        CapturedFrame sample = SlotProbe.cropCentered(gray, 30, 30, 10, 10);
        assertNotNull(sample);
        assertEquals(1.0, SlotProbe.similarity(gray, 30, 30, sample), 1e-9);
        assertTrue(SlotProbe.similarity(solid(60, 60, 220, 220, 40), 30, 30, sample) < 0.6);
        assertEquals(0.0, SlotProbe.similarity(gray, 2, 2, sample), 1e-9);
        assertNull(SlotProbe.cropCentered(gray, 2, 2, 10, 10));
    }

    // ---- repair module ------------------------------------------------------------------------

    private static RepairConfig repairCfg(boolean swap) {
        return ProfileConfig.defaultRepairConfig().withEnabled(true).withWeaponSlot(new Point2D(5, 5))
                .withHammerSlot("F2", "DIGIT_7").withCooldownMs(1000).withSwapEnabled(swap)
                .withSwapItems(List.of(new Point2D(10, 10), new Point2D(20, 20)));
    }

    @Test
    void healthyWeaponDoesNothing() {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> repairCfg(true), () -> KeyCode.F1, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of(RepairSwapModule.PROBE, 0.2)), q);
        m.evaluate(snap(100, Map.of()), q);
        assertTrue(q.isEmpty());
    }

    @Test
    void brokenWeaponHammersFirstThenSwapsInTurnAfterCooldown() {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> repairCfg(true), () -> KeyCode.F1, ms -> { });
        ActionQueue q = new ActionQueue(10);
        Map<String, Double> broken = Map.of(RepairSwapModule.PROBE, 0.9);

        m.evaluate(snap(0, broken), q);
        assertTrue(q.contains("repair-cycle"));
        runAll(q);
        assertEquals(List.of("key:F2", "key:DIGIT_7", "key:F1"), rec.events);

        m.evaluate(snap(1000, broken), q);
        assertTrue(q.isEmpty(), "cooldown");

        rec.events.clear();
        m.evaluate(snap(2000, broken), q);
        runAll(q);
        assertEquals(List.of("right:10,10"), rec.events, "inventory state unknown: no I toggling");

        rec.events.clear();
        m.evaluate(snap(4000, broken), q);
        runAll(q);
        assertEquals(List.of("right:20,20"), rec.events);
        assertEquals(1, m.repairCount());
        assertEquals(2, m.swapCount());

        // repaired: the next break starts with the hammer again
        m.evaluate(snap(5000, Map.of(RepairSwapModule.PROBE, 0.1)), q);
        rec.events.clear();
        m.evaluate(snap(6000, broken), q);
        runAll(q);
        assertEquals(List.of("key:F2", "key:DIGIT_7", "key:F1"), rec.events);
    }

    @Test
    void hammerOnlyHammersTwiceThenGivesUpAndDisabledModuleIsSilent() {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> repairCfg(false), () -> KeyCode.F2, ms -> { });
        ActionQueue q = new ActionQueue(10);
        Map<String, Double> broken = Map.of(RepairSwapModule.PROBE, 0.9);
        m.evaluate(snap(0, broken), q);
        runAll(q);
        m.evaluate(snap(2000, broken), q);
        runAll(q);
        assertEquals(List.of("key:F2", "key:DIGIT_7", "key:F2", "key:DIGIT_7"), rec.events,
                "the hammer bar is always selected; same bar as main: no return press");
        // Still broken after the paper twice (out of paper), no backup: Rpr gives up instead of pressing on.
        java.util.concurrent.atomic.AtomicInteger gaveUp = new java.util.concurrent.atomic.AtomicInteger();
        m.setOnOutOfWeapons(gaveUp::incrementAndGet);
        m.evaluate(snap(4000, broken), q);
        runAll(q);
        assertEquals(4, rec.events.size(), "no third press");
        assertEquals(1, gaveUp.get());

        RepairSwapModule off = new RepairSwapModule(rec, () -> repairCfg(true).withEnabled(false), null, null);
        off.evaluate(snap(0, broken), q);
        assertTrue(q.isEmpty());
    }

    @Test
    void equipAllRightClicksEveryItemInOrder() {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> repairCfg(true).withToggleInventory(false), null,
                ms -> { });
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.equipAll(q));
        runAll(q);
        assertEquals(List.of("right:10,10", "right:20,20"), rec.events);
    }

    // ---- VIP module ---------------------------------------------------------------------------

    /** Gray (empty) 500x400 screen with the slots of {@link #grid()}; full slots are painted orange. */
    private static final class Bag {
        final java.util.Set<Integer> full = new java.util.TreeSet<>();
        final Map<Integer, Integer> clicksToEmpty = new HashMap<>();
        final Map<Integer, Integer> clicks = new HashMap<>();

        CapturedFrame frame() {
            CapturedFrame f = solid(500, 400, 40, 40, 40);
            for (int n : full) {
                Point2D c = grid().slotCenter(n, false);
                for (int y = c.y() - 15; y < c.y() + 16; y++) {
                    for (int x = c.x() - 15; x < c.x() + 16; x++) {
                        int o = f.pixelOffset(x, y);
                        f.pixels()[o] = (byte) 230;
                        f.pixels()[o + 1] = (byte) 180;
                        f.pixels()[o + 2] = (byte) 20;
                    }
                }
            }
            return f;
        }

        /** Right-click at a slot centre empties it after {@code clicksToEmpty} clicks (default 1, 0 = never). */
        void rightClick(int x, int y) {
            for (int n = 1; n <= VipConfig.SLOTS; n++) {
                if (!grid().slotCenter(n, true).equals(new Point2D(x, y))) continue;
                int c = clicks.merge(n, 1, Integer::sum);
                int need = clicksToEmpty.getOrDefault(n, 1);
                if (need > 0 && c >= need) full.remove(n);
            }
        }
    }

    private static final class BagRec extends Rec {
        final Bag bag;

        BagRec(Bag bag) {
            this.bag = bag;
        }

        @Override public void pressRightMouse() {
            super.pressRightMouse();
            bag.rightClick(mx, my);
        }
    }

    private static CapturedFrame emptySample() {
        return SlotProbe.cropCentered(solid(60, 60, 40, 40, 40), 30, 30, 30, 30);
    }

    private static long rights(Rec rec) {
        return rec.events.stream().filter(e -> e.startsWith("right:")).count();
    }

    @Test
    void autoModeDumpsOnlyWhenEveryTickedSlotIsFullWithMinimumGap() {
        Rec rec = new Rec();
        VipConfig cfg = grid().withTransferSlots(List.of(3, 4, 5));
        VipStorageModule m = new VipStorageModule(rec, () -> cfg, null, null, ms -> { });
        ActionQueue q = new ActionQueue(10);

        m.evaluate(snap(0, Map.of(VipStorageModule.PROBE, 2 / 3.0)), q);
        assertTrue(q.isEmpty(), "one ticked slot is still empty");
        m.evaluate(snap(100, Map.of()), q);
        assertTrue(q.isEmpty(), "no probe value");

        m.evaluate(snap(200, Map.of(VipStorageModule.PROBE, 1.0)), q);
        assertTrue(q.contains("vip-dump"));
        runAll(q);
        assertEquals("left:50,60", rec.events.get(0));
        assertEquals("left:50,60", rec.events.get(1));
        assertEquals(List.of("right:200,200", "right:250,200", "right:300,200"),
                rec.events.stream().filter(e -> e.startsWith("right:")).toList(), "only the ticked slots");
        assertEquals("key:ESCAPE", rec.events.get(rec.events.size() - 1));
        assertEquals(1, m.dumpCount());
        assertEquals(3, m.depositedCount());

        m.evaluate(snap(10_000, Map.of(VipStorageModule.PROBE, 1.0)), q);
        assertTrue(q.isEmpty(), "30 s minimum gap");
        m.evaluate(snap(30_200, Map.of(VipStorageModule.PROBE, 1.0)), q);
        assertTrue(q.contains("vip-dump"));
    }

    @Test
    void fullCountLooksAtTickedSlotsOnly() {
        Bag bag = new Bag();
        bag.full.addAll(List.of(1, 2, 21, 22, 23, 24, 25, 26, 27, 28));
        VipConfig cfg = grid().withTransferSlots(List.of(1, 2, 3));
        assertEquals(2, VipStorageModule.fullCount(cfg, bag.frame(), emptySample(), false),
                "full unticked pots do not count");
        bag.full.add(3);
        assertEquals(3, VipStorageModule.fullCount(cfg, bag.frame(), emptySample(), false));
        assertEquals(0, VipStorageModule.fullCount(cfg, null, emptySample(), false));
    }

    @Test
    void closedInventoryCheckDumpsOnlyWhenAllTickedSlotsAreFull() {
        Bag bag = new Bag();
        BagRec rec = new BagRec(bag);
        java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean();
        Rec opener = new Rec() {
            @Override public void pressKey(KeyCode key) {
                rec.pressKey(key);
                if (key == KeyCode.I) open.set(!open.get());
            }
            @Override public void moveMouse(int x, int y) { rec.moveMouse(x, y); }
            @Override public void pressLeftMouse() { rec.pressLeftMouse(); }
            @Override public void pressRightMouse() { rec.pressRightMouse(); }
        };
        com.kotomate.modules.InventoryGate gate = new com.kotomate.modules.InventoryGate(bag::frame,
                f -> open.get(), () -> true);
        VipConfig cfg = grid().withTransferSlots(List.of(1, 2));
        VipStorageModule m = new VipStorageModule(opener, () -> cfg, bag::frame, RepairVipTest::emptySample,
                ms -> { }, gate);
        ActionQueue q = new ActionQueue(10);
        bag.full.addAll(List.of(1, 28));
        m.evaluate(snap(0, Map.of()), q);
        runAll(q);
        assertEquals(List.of("key:I", "key:I"), rec.events, "opened, slot 2 empty, closed again");
        assertFalse(open.get());

        bag.full.add(2);
        rec.events.clear();
        m.evaluate(snap(30_000, Map.of()), q);
        assertTrue(q.isEmpty(), "one check a minute");
        m.evaluate(snap(60_000, Map.of()), q);
        runAll(q);
        assertEquals(List.of("right:100,200", "right:150,200"),
                rec.events.stream().filter(e -> e.startsWith("right:")).toList());
        assertEquals(java.util.Set.of(28), bag.full, "the unticked slot 28 is never touched");
        assertEquals(2, m.depositedCount());
        assertEquals(0, m.failedCount());
    }

    @Test
    void depositIsVerifiedAndRetriedThenCountedAsFailed() {
        Bag bag = new Bag();
        bag.full.addAll(List.of(1, 2, 3, 5));
        bag.clicksToEmpty.put(2, 2);   // needs a second right-click
        bag.clicksToEmpty.put(3, 0);   // never leaves (e.g. VIP storage full)
        BagRec rec = new BagRec(bag);
        VipConfig cfg = grid().withTransferSlots(List.of(1, 2, 3, 4));
        VipStorageModule m = new VipStorageModule(rec, () -> cfg, bag::frame, RepairVipTest::emptySample,
                ms -> { });
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.dumpNow(q));
        runAll(q);
        assertEquals(1, bag.clicks.get(1));
        assertEquals(2, bag.clicks.get(2), "retried once, then verified empty");
        assertEquals(3, bag.clicks.get(3), "first click + 2 retries");
        assertNull(bag.clicks.get(4), "empty ticked slot is skipped");
        assertNull(bag.clicks.get(5), "unticked slot is never clicked");
        assertEquals(6, rights(rec));
        assertEquals(2, m.depositedCount());
        assertEquals(1, m.failedCount());
        assertEquals("key:ESCAPE", rec.events.get(rec.events.size() - 1));
        assertFalse(cfg.slotCenter(1, true).equals(new Point2D(rec.mx, rec.my)),
                "the mouse is parked off the slot for the check");
    }

    @Test
    void interruptStopsSendingMidDump() {
        Bag bag = new Bag();
        bag.full.addAll(List.of(1, 2, 3));
        BagRec rec = new BagRec(bag);
        VipConfig cfg = grid().withTransferSlots(List.of(1, 2, 3));
        VipStorageModule m = new VipStorageModule(rec, () -> cfg, bag::frame, RepairVipTest::emptySample, ms -> {
            if (rights(rec) >= 1) Thread.currentThread().interrupt();
        });
        ActionQueue q = new ActionQueue(10);
        assertTrue(m.dumpNow(q));
        try {
            assertThrows(com.kotomate.core.action.ActionSteps.ActionAborted.class, () -> q.poll().action().run());
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, rights(rec), "nothing after F12");
        assertFalse(rec.events.contains("key:ESCAPE"));
    }

    @Test
    void uncalibratedVipNeverDumps() {
        VipConfig cfg = ProfileConfig.defaultVipConfig().withEnabled(true).withTransferSlots(List.of(1));
        VipStorageModule m = new VipStorageModule(new Rec(), () -> cfg, null, null, null);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of(VipStorageModule.PROBE, 1.0)), q);
        m.evaluate(snap(100_000, Map.of(VipStorageModule.PROBE, 1.0)), q);
        assertTrue(q.isEmpty());
        assertFalse(m.dumpNow(q));
    }

    @Test
    void depositSkipsEmptyAndUntickedSlots() {
        VipConfig cfg = grid().withTransferSlots(java.util.stream.IntStream.rangeClosed(1, 27).filter(n -> n != 3)
                .boxed().toList());
        Bag bag = new Bag();
        bag.full.addAll(List.of(3, 8, 28));
        assertEquals(List.of(8), VipStorageModule.slotsToDeposit(cfg, bag.frame(), emptySample()));
        assertEquals(26, VipStorageModule.slotsToDeposit(cfg, null, emptySample()).size(), "no frame: all ticked");
    }

    // ---- app wiring ---------------------------------------------------------------------------

    @Test
    void preflightFlagsIncompleteRepairAndVipSetup() {
        AppContext ctx = new AppContext(new Rec(), new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        }, new MockCaptureSource(8, 8, new byte[8 * 8 * 3]));
        Profile p = ctx.profile();
        ctx.updateProfile(p.withRepair(p.repair().withEnabled(true)).withVip(p.vip().withEnabled(true)));
        List<String> issues = ctx.preflightIssues();
        assertTrue(issues.stream().anyMatch(s -> s.contains("silah slotu")), issues.toString());
        assertTrue(issues.stream().anyMatch(s -> s.contains("VIP butonu")), issues.toString());
        assertTrue(issues.stream().anyMatch(s -> s.contains("boş slot örneği")), issues.toString());
        assertTrue(issues.stream().anyMatch(s -> s.contains("aktarılacak slotlar")), issues.toString());

        ctx.onRepairWeaponPicked(new Point2D(4, 4));
        ctx.onVipPointPicked("slot1", new Point2D(1, 1));
        ctx.onVipPointPicked("slotLast", new Point2D(7, 7));
        ctx.onVipPointPicked("button", new Point2D(2, 2));
        ctx.updateProfile(ctx.profile().withVip(ctx.profile().vip().withTransferSlots(List.of(1, 2))));
        assertTrue(ctx.onVipEmptySlotPicked(new Point2D(4, 4), new CapturedFrame(8, 8, 0, new byte[8 * 8 * 3])));
        List<String> after = ctx.preflightIssues();
        assertTrue(after.stream().noneMatch(s -> (s.contains("Rpr") || s.contains("VIP"))
                && !s.contains("envanter referansı")), after.toString());
        assertTrue(after.stream().anyMatch(s -> s.contains("envanter referansı")), after.toString());
        assertFalse(ctx.dumpVipNow(), "manual dump only while running");
    }
}
