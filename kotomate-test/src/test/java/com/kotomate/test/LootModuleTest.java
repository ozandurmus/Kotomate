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
        double score = 0.95;
        Boolean alive;
        final List<String> records = new ArrayList<>();
        final List<LootModule.Candidate> learnedList = new ArrayList<>();
        Rec input;

        @Override public boolean ready() { return true; }
        @Override public LootModule.Candidate bestChest() {
            return chest == null ? null : new LootModule.Candidate(chest, score, null);
        }
        @Override public Boolean targetAlive() { return alive; }
        @Override public void learn(LootModule.Candidate c) { learnedList.add(c); }
        @Override public void record(String name) { records.add(name); }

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

    /** Two searches 700 ms apart: a chest must be seen twice at the same spot before it is clicked. */
    private static void twice(LootModule m, long t, ActionQueue q) {
        m.evaluate(snap(t), q);
        m.evaluate(snap(t + 700), q);
    }

    @Test
    void oneSightingIsNotEnoughAndBetweenKillsNothingIsSearched() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true};
        LootModule m = new LootModule(in, LootModuleTest::on, s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(1000), q);
        assertNull(q.poll(), "seen once");
        s.alive = true;
        m.evaluate(snap(5000), q);
        m.evaluate(snap(6000), q);
        assertNull(q.poll(), "target alive, no kill yet: no search");
        s.alive = false;
        m.evaluate(snap(7000), q);
        m.evaluate(snap(7300), q);
        assertNotNull(q.poll(), "right after the kill, seen twice");
    }

    @Test
    void aJumpingLookAlikeIsNeverClicked() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true};
        LootModule m = new LootModule(in, LootModuleTest::on, s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        for (int i = 0; i < 6; i++) {
            s.chest = new Point2D(300 + 100 * i, 400);
            m.evaluate(snap(1000 + 700L * i), q);
        }
        assertNull(q.poll());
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
        twice(m, 1000, q);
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
        twice(m, 1000, q);
        runAll(q);
        assertEquals(1, m.missedCount());
        m.evaluate(snap(2000), q);
        assertNull(q.poll(), "blocked for blockMs");
        s.chest = new Point2D(800, 400);
        twice(m, 3000, q);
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
        twice(m, 1000, q);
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
            @Override public LootModule.Candidate bestChest() { looks[0]++; return null; }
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
    void learningTriesAWeakMatchAfterAKillAndLearnsItWhenItOpens() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true, false, false};
        s.score = 0.60;
        LootModule m = new LootModule(in, () -> on().withLearn(true), s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        s.alive = true;
        m.evaluate(snap(1000), q);
        assertNull(q.poll(), "0.60 is below the normal threshold");
        s.alive = false;
        m.evaluate(snap(1800), q);
        m.evaluate(snap(2100), q);
        assertEquals(1, m.killCount());
        runAll(q);
        assertEquals(1, m.openedCount());
        assertEquals(1, s.learnedList.size());
        assertEquals(1, m.learnedCount());
        m.evaluate(snap(2700), q);
        m.evaluate(snap(3700), q);
        assertEquals(List.of("kill-1800-800", "kill-1800-1800"), s.records);
    }

    @Test
    void withoutLearningAWeakMatchIsNeverClicked() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true};
        s.score = 0.60;
        LootModule m = new LootModule(in, LootModuleTest::on, s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        s.alive = true;
        m.evaluate(snap(1000), q);
        s.alive = false;
        m.evaluate(snap(1800), q);
        assertNull(q.poll());
        assertTrue(s.records.isEmpty());
    }

    @Test
    void aStrongMatchIsNotLearnedAgain() {
        Rec in = new Rec();
        FakeScreen s = new FakeScreen();
        s.input = in;
        s.full = new boolean[]{true};
        s.score = 0.95;
        LootModule m = new LootModule(in, () -> on().withLearn(true), s, ms -> { });
        ActionQueue q = new ActionQueue(10);
        twice(m, 1000, q);
        runAll(q);
        assertEquals(1, m.openedCount());
        assertTrue(s.learnedList.isEmpty());
    }

    @Test
    void settingsRoundTrip(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("loot.properties");
        LootConfig c = LootConfig.defaults().withEnabled(true).withSearchArea(new Rect(10, 20, 300, 200))
                .withChestThreshold(0.8).withCloseWithEsc(true).withClickDelayMs(500).withLearn(true)
                .withLearnThreshold(0.6);
        c.save(f);
        assertEquals(c, LootConfig.load(f));
        assertEquals(LootConfig.defaults(), LootConfig.load(dir.resolve("missing.properties")));
        Rect a = LootConfig.defaults().areaIn(1000, 800);
        assertEquals(new Rect(150, 120, 700, 560), a);
    }
}
