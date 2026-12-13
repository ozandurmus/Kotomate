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

    private static final class Rec implements InputProvider {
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
        VipConfig v = grid().withVipSlot1(new Point2D(100, 150)).withProtectedSlots(List.of(28, 1, 1, 99))
                .withTimerMode(true).withIntervalMs(120_000).withCheckSlot(14).withEnterAfterEach(true);
        Path file = dir.resolve("p.properties");
        ProfileConfig.save(p.withRepair(r).withVip(v), file);
        Profile loaded = ProfileConfig.load(file);
        assertEquals(r, loaded.repair());
        assertEquals(v, loaded.vip());
        assertEquals(List.of(1, 28), loaded.vip().protectedSlots());
    }

    @Test
    void oldProfilesLoadWithDisabledDefaults() throws Exception {
        Path file = dir.resolve("old.properties");
        java.nio.file.Files.writeString(file, "mainSkillBar=F2\n");
        Profile loaded = ProfileConfig.load(file);
        assertFalse(loaded.repair().enabled());
        assertFalse(loaded.vip().enabled());
        assertNull(loaded.repair().weaponSlot());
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
    void hammerOnlyKeepsHammeringAndDisabledModuleIsSilent() {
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

    @Test
    void autoModeDumpsWhenCheckSlotIsNotEmptyWithMinimumGap() {
        Rec rec = new Rec();
        VipConfig cfg = grid().withProtectedSlots(List.of(1, 2));
        VipStorageModule m = new VipStorageModule(rec, () -> cfg, null, null, ms -> { });
        ActionQueue q = new ActionQueue(10);

        m.evaluate(snap(0, Map.of(VipStorageModule.PROBE, 0.97)), q);
        assertTrue(q.isEmpty(), "check slot still empty");
        m.evaluate(snap(100, Map.of()), q);
        assertTrue(q.isEmpty(), "no probe value");

        m.evaluate(snap(200, Map.of(VipStorageModule.PROBE, 0.4)), q);
        assertTrue(q.contains("vip-dump"));
        runAll(q);
        assertEquals("left:50,60", rec.events.get(0));
        assertEquals("left:50,60", rec.events.get(1));
        assertEquals("right:200,200", rec.events.get(2), "slots 1-2 protected, starts at 3");
        assertEquals(26, rec.events.stream().filter(e -> e.startsWith("right:")).count());
        assertEquals("key:ESCAPE", rec.events.get(rec.events.size() - 1));
        assertEquals(1, m.dumpCount());
        assertEquals(26, m.depositedCount());

        m.evaluate(snap(10_000, Map.of(VipStorageModule.PROBE, 0.4)), q);
        assertTrue(q.isEmpty(), "30 s minimum gap");
        m.evaluate(snap(30_200, Map.of(VipStorageModule.PROBE, 0.4)), q);
        assertTrue(q.contains("vip-dump"));
    }

    @Test
    void timerModeDumpsEveryInterval() {
        VipConfig cfg = grid().withTimerMode(true).withIntervalMs(60_000);
        VipStorageModule m = new VipStorageModule(new Rec(), () -> cfg, null, null, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1_000, Map.of()), q);
        m.evaluate(snap(60_000, Map.of()), q);
        assertTrue(q.isEmpty());
        m.evaluate(snap(61_000, Map.of()), q);
        assertTrue(q.contains("vip-dump"));
        q.clear();
        m.evaluate(snap(100_000, Map.of()), q);
        assertTrue(q.isEmpty());
        m.evaluate(snap(121_000, Map.of()), q);
        assertTrue(q.contains("vip-dump"));
    }

    @Test
    void uncalibratedVipNeverDumps() {
        VipConfig cfg = ProfileConfig.defaultVipConfig().withEnabled(true).withTimerMode(true).withIntervalMs(1);
        VipStorageModule m = new VipStorageModule(new Rec(), () -> cfg, null, null, null);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, Map.of()), q);
        m.evaluate(snap(10_000, Map.of()), q);
        assertTrue(q.isEmpty());
        assertFalse(m.dumpNow(q));
    }

    @Test
    void depositSkipsEmptyAndProtectedSlots() {
        VipConfig cfg = grid().withProtectedSlots(List.of(3));
        CapturedFrame frame = solid(500, 400, 40, 40, 40);          // every slot looks empty...
        byte[] px = frame.pixels();
        for (int y = 235; y < 266; y++) {                            // ...except slot 8 at (100, 250)
            for (int x = 85; x < 116; x++) {
                int o = frame.pixelOffset(x, y);
                px[o] = (byte) 230;
                px[o + 1] = (byte) 180;
                px[o + 2] = (byte) 20;
            }
        }
        CapturedFrame empty = SlotProbe.cropCentered(solid(60, 60, 40, 40, 40), 30, 30, 30, 30);
        assertEquals(List.of(8), VipStorageModule.slotsToDeposit(cfg, frame, empty));
        assertEquals(27, VipStorageModule.slotsToDeposit(cfg, null, empty).size(), "no frame: all unprotected");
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

        ctx.onRepairWeaponPicked(new Point2D(4, 4));
        ctx.onVipPointPicked("slot1", new Point2D(1, 1));
        ctx.onVipPointPicked("slotLast", new Point2D(7, 7));
        ctx.onVipPointPicked("button", new Point2D(2, 2));
        ctx.updateProfile(ctx.profile().withVip(ctx.profile().vip().withTimerMode(true)));
        List<String> after = ctx.preflightIssues();
        assertTrue(after.stream().noneMatch(s -> (s.contains("Rpr") || s.contains("VIP"))
                && !s.contains("envanter referansı")), after.toString());
        assertTrue(after.stream().anyMatch(s -> s.contains("envanter referansı")), after.toString());
        assertFalse(ctx.dumpVipNow(), "manual dump only while running");
    }
}
