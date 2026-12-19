package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.DualWield;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.GameClick;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.vision.CapturedFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * "Silah tipi": one two-handed weapon, or a weapon in each hand. A right-click equips to the left hand, so a broken
 * right-hand weapon is replaced by dragging its backup onto the right-hand slot.
 */
class DualWieldRepairTest {
    private static final Point2D LEFT = new Point2D(10, 10);
    private static final Point2D RIGHT = new Point2D(10, 40);
    private static final Point2D LEFT_BACKUP = new Point2D(40, 10);
    private static final Point2D RIGHT_BACKUP = new Point2D(40, 40);

    private static final class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();
        int mx;
        int my;

        @Override public void pressKey(KeyCode key) { events.add("key:" + key); }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { mx = x; my = y; }
        @Override public void pressLeftMouse() { events.add("ldown:" + mx + "," + my); }
        @Override public void releaseLeftMouse() { events.add("lup:" + mx + "," + my); }
        @Override public void pressRightMouse() { events.add("right:" + mx + "," + my); }
    }

    /** 60x60 gray frame with red squares (side 8) on the given points. */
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

    private static RepairConfig dual(boolean hammer) {
        return ProfileConfig.defaultRepairConfig().withEnabled(true).withWeaponSlot(LEFT).withProbeSize(8)
                .withHammerSlot("F2", "DIGIT_7").withCooldownMs(1000).withSwapEnabled(true).withUseHammer(hammer)
                .withSwapItems(List.of(LEFT_BACKUP)).withToggleInventory(false)
                .withDual(new DualWield(true, RIGHT, List.of(RIGHT_BACKUP)));
    }

    private static Snapshot snap(long ts, double left, double right) {
        Map<String, Double> bars = new HashMap<>();
        bars.put("hp", 1.0);
        bars.put(RepairSwapModule.PROBE, left);
        bars.put(RepairSwapModule.RIGHT_PROBE, right);
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, bars, null, null, 0);
    }

    private static List<String> run(RepairConfig cfg, CapturedFrame frame, Snapshot s) {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> frame, f -> true, () -> true));
        m.setMouseReturn(() -> new Point2D(300, 300), null);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(s, q);
        Action a;
        while ((a = q.poll()) != null) a.action().run();
        return rec.events;
    }

    @Test
    void aBrokenRightHandWeaponIsDraggedOntoTheRightHandSlot() {
        List<String> ev = run(dual(false), frameWithRedAt(RIGHT), snap(0, 0.0, 1.0));
        assertEquals(List.of("ldown:40,40", "lup:10,40"), ev, "picked up at the backup, let go on the right hand");
    }

    @Test
    void aBrokenLeftHandWeaponIsEquippedByRightClick() {
        assertEquals(List.of("right:40,10"), run(dual(false), frameWithRedAt(LEFT), snap(0, 1.0, 0.0)));
    }

    @Test
    void bothBrokenSwapsBothAndTheHammerIsPressedOnceForBoth() {
        assertEquals(List.of("right:40,10", "ldown:40,40", "lup:10,40"),
                run(dual(false), frameWithRedAt(LEFT, RIGHT), snap(0, 1.0, 1.0)));
        // Hammer first: one press repairs everything worn.
        assertEquals(List.of("key:F2", "key:DIGIT_7", "key:F1"),
                run(dual(true), frameWithRedAt(LEFT, RIGHT), snap(0, 1.0, 1.0)));
    }

    @Test
    void twoHandedWatchesOnlyTheOneSlotAndRightClicks() {
        RepairConfig two = dual(false).withDual(dual(false).dual().withOn(false));
        // A right-hand reading is ignored with one two-handed weapon.
        assertEquals(List.of(), run(two, frameWithRedAt(RIGHT), snap(0, 0.0, 1.0)));
        assertEquals(List.of("right:40,10"), run(two, frameWithRedAt(LEFT), snap(0, 1.0, 0.0)));
    }

    @Test
    void weaponTypeSurvivesSaveAndLoadAndOldProfilesAreTwoHanded(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        assertEquals(DualWield.OFF, ProfileConfig.defaultProfile().repair().dual());
        ProfileConfig.save(ProfileConfig.defaultProfile().withRepair(dual(true)), file);
        assertEquals(dual(true), ProfileConfig.load(file).repair());
        // Withers keep the hands.
        assertEquals(dual(true).dual(), dual(true).withCooldownMs(5000).withEnabled(false).dual());
        ProfileConfig.save(ProfileConfig.defaultProfile(), file);
        assertFalse(ProfileConfig.load(file).repair().dual().on());
    }

    @Test
    void dragRestsHoldsMovesInStepsAndAlwaysReleases() {
        Rec rec = new Rec();
        List<Long> waits = new ArrayList<>();
        GameClick.drag(rec, 0, 0, 60, 30, waits::add);
        assertEquals(List.of("ldown:0,0", "lup:60,30"), rec.events);
        assertEquals(GameClick.hoverMs(), waits.get(0));
        assertEquals(GameClick.holdMs(), waits.get(1));
        // The clicks follow the "Tıklama" settings once the app sets them.
        try {
            GameClick.setTiming(250, 120);
            List<Long> w2 = new ArrayList<>();
            GameClick.right(new Rec(), 1, 1, w2::add);
            assertEquals(List.of(250L, 120L, GameClick.AFTER_MS), w2);
        } finally {
            GameClick.setTiming(GameClick.HOVER_MS, GameClick.HOLD_MS);
        }
    }
}
