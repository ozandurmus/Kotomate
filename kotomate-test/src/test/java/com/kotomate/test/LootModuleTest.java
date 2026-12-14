package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.LootConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.LootModule;
import com.kotomate.modules.LootModule.SlotView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Auto loot decisions with a fake screen: chest click, item clicks, blocked chests, settings file. */
class LootModuleTest {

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

    /** A loot window whose items vanish when their slot is clicked; opens once the chest was clicked. */
    private static class FakeScreen implements LootModule.Eyes {
        Point2D chest = new Point2D(500, 400);
        boolean[] full;
        boolean opened;
        boolean opens = true;
        boolean stuck;
        Rec input;

        @Override public boolean ready() { return true; }
        @Override public Point2D findChest() { return chest; }

        @Override
        public List<SlotView> slots(Point2D near) {
            if (!opened && input.events.contains("left:" + chest.x() + "," + chest.y()) && opens) opened = true;
            List<SlotView> out = new ArrayList<>();
            if (!opened) return out;
            for (int i = 0; i < full.length; i++) {
                if (full[i] && !stuck && input.events.contains("left:550," + (300 + 51 * i))) full[i] = false;
                out.add(new SlotView(new Point2D(550, 300 + 51 * i), !full[i]));
            }
            return out;
        }
    }

    private static Snapshot snap(long ts) {
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, new HashMap<>(), null, null, 0);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    private static LootConfig on() {
        return LootConfig.defaults().withEnabled(true);
    }

    @Test
    void clicksTheChestThenEveryFullSlot() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true, false, true, false, false, false};
        LootModule m = new LootModule(in, LootModuleTest::on, s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1000), q);
        runAll(q);
        assertEquals(List.of("left:500,400", "left:550,300", "left:550,402"), in.events);
        assertEquals(1, m.openedCount());
        assertEquals(2, m.pickedCount());
    }

    @Test
    void offAndUncalibratedDoNothing() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true};
        ActionQueue q = new ActionQueue(10);
        new LootModule(in, LootConfig::defaults, s, ms -> { }).evaluate(snap(1000), q);
        assertNull(q.poll());
    }

    @Test
    void aChestThatDoesNotOpenIsNotClickedAgainAtThatSpot() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.opens = false;
        s.full = new boolean[]{true};
        LootModule m = new LootModule(in, LootModuleTest::on, s, ms -> { });
        m.setClock(() -> 5_000);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1000), q);
        runAll(q);
        assertEquals(1, m.missedCount());
        m.evaluate(snap(2000), q);
        assertNull(q.poll(), "blocked for blockMs");
        s.chest = new Point2D(800, 400);
        m.evaluate(snap(3000), q);
        assertNotNull(q.poll(), "another chest elsewhere is clicked");
    }

    @Test
    void anItemThatStaysIsGivenUpAfterTwoClicks() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.stuck = true;
        s.full = new boolean[]{true, false, false};
        LootModule m = new LootModule(in, () -> on().withCloseWithEsc(true), s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1000), q);
        runAll(q);
        assertEquals(List.of("left:500,400", "left:550,300", "left:550,300", "key:ESCAPE"), in.events);
        assertEquals(0, m.pickedCount());
    }

    @Test
    void searchesOnlyEveryCheckMs() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.opens = false;
        s.full = new boolean[]{true};
        int[] looks = {0};
        LootModule.Eyes counting = new LootModule.Eyes() {
            @Override public boolean ready() { return true; }
            @Override public Point2D findChest() { looks[0]++; return null; }
            @Override public List<SlotView> slots(Point2D near) { return List.of(); }
        };
        LootModule m = new LootModule(in, LootModuleTest::on, counting, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1000), q);
        m.evaluate(snap(1300), q);
        m.evaluate(snap(1800), q);
        assertEquals(2, looks[0]);
    }

    @Test
    void settingsRoundTrip(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("loot.properties");
        LootConfig c = LootConfig.defaults().withEnabled(true).withSearchArea(new Rect(10, 20, 300, 200))
                .withChestThreshold(0.8).withCloseWithEsc(true).withClickDelayMs(500);
        c.save(f);
        assertEquals(c, LootConfig.load(f));
        assertEquals(LootConfig.defaults(), LootConfig.load(dir.resolve("missing.properties")));
        Rect a = LootConfig.defaults().areaIn(1000, 800);
        assertEquals(new Rect(150, 120, 700, 560), a);
    }
}
