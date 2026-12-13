package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.AsasComboModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AsasComboTest {
    private static final class RecordingInput implements InputProvider {
        final List<KeyCode> taps = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            taps.add(key);
        }

        @Override
        public void releaseKey(KeyCode key) {
        }
    }

    private static Snapshot snap(long ts, String template) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", 1.0), null, template, 0);
    }

    private static Snapshot snapHp(long ts, String template, double hp) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", hp), null, template, 0);
    }

    private static FarmConfig farm(boolean require, List<MobTarget> mobs) {
        return new FarmConfig(true, true, 300, 950, require, null, List.of(), mobs);
    }

    private static final List<SkillSlot> SKILLS = List.of(
            new SkillSlot("Big", "F1", "DIGIT_1", 2_000, true),
            new SkillSlot("off", "F1", "DIGIT_9", 0, false),
            new SkillSlot("Small", "F2", "DIGIT_3", 1_000, true));

    private static AsasConfig asas(boolean active) {
        return new AsasConfig(active, SKILLS, true, true, 300, 500);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    @Test
    void eachTurnIsZRSkillRWithTheFirstReadySkill() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        AsasComboModule m = new AsasComboModule(in, () -> farm(false, List.of()), () -> asas(true), 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, null), q);
        runAll(q);
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), in.taps);
        assertEquals(List.of(300L, 300L, 300L, 500L), waits);
    }

    @Test
    void usedSkillsWaitForTheirOwnCooldownWhileTheNextReadyOneIsPressed() {
        RecordingInput in = new RecordingInput();
        AsasComboModule m = new AsasComboModule(in, () -> farm(false, List.of()), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        List<KeyCode> slots = new ArrayList<>();
        // A turn every 500 ms.
        for (long t = 0; t <= 3000; t += 500) {
            in.taps.clear();
            m.evaluate(snap(t, null), q);
            runAll(q);
            slots.add(in.taps.contains(KeyCode.DIGIT_1) ? KeyCode.DIGIT_1
                    : in.taps.contains(KeyCode.DIGIT_3) ? KeyCode.DIGIT_3 : KeyCode.R);
        }
        // Cooldowns count from the key press (turn start + 600 ms): Big at 0, Small at 500, nothing ready until
        // Small again at 2500 (1100 + 1000) and Big at 3000 (600 + 2000).
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.DIGIT_3, KeyCode.R, KeyCode.R, KeyCode.R, KeyCode.DIGIT_3,
                KeyCode.DIGIT_1), slots);
    }

    @Test
    void oneTurnAtATime() {
        RecordingInput in = new RecordingInput();
        AsasComboModule m = new AsasComboModule(in, () -> farm(false, List.of()), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, null), q);
        m.evaluate(snap(100, null), q);
        assertEquals(1, q.size());
    }

    @Test
    void withoutAWantedMobOnlyZIsPressed() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Worm", "mob-worm", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, null), q);
        runAll(q);
        m.evaluate(snap(100, null), q);
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
        m.evaluate(snap(200, "mob-worm"), q); // frame may predate the Z: wait
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
        m.evaluate(snap(500, "mob-worm"), q); // checked target: attack with no Z of its own
        runAll(q);
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), in.taps);
        in.taps.clear();
        m.evaluate(snap(5000, "mob-other"), q); // wrong mob: only Z, never R
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
        m.evaluate(snap(6000, "mob-other"), q); // next search Z only after the search interval (1.5 s)
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
        m.evaluate(snap(6500, "mob-other"), q);
        runAll(q);
        assertEquals(List.of(KeyCode.Z, KeyCode.Z), in.taps);
    }

    @Test
    void anUnlistedMobHittingTheCharacterIsFoughtUntilTheHitsStop() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, "mob-scorpion", 1.0), q); // not listed, not hit: search Z only
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
        in.taps.clear();
        m.evaluate(snapHp(50, "mob-scorpion", 0.95), q); // first lower reading: not yet a hit
        runAll(q);
        m.evaluate(snapHp(100, "mob-scorpion", 0.95), q); // HP dropped: fight back, Z first then R + skill
        runAll(q);
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), in.taps);
        in.taps.clear();
        m.evaluate(snapHp(4200, "mob-scorpion", 0.95), q); // no hit for 4 s: name check is back
        runAll(q);
        assertEquals(List.of(KeyCode.Z), in.taps);
    }

    @Test
    void theAttackerIsFoughtUntilItsNameplateGoesAway() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        java.util.BitSet scorpion = new java.util.BitSet();
        scorpion.set(0, 30);
        java.util.concurrent.atomic.AtomicReference<java.util.BitSet> plate =
                new java.util.concurrent.atomic.AtomicReference<>(scorpion);
        m.setTargetPlate(plate::get);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, "mob-scorpion", 1.0), q); // not hit: search Z
        runAll(q);
        m.evaluate(snapHp(50, "mob-scorpion", 0.95), q);
        runAll(q);
        m.evaluate(snapHp(100, "mob-scorpion", 0.95), q); // hit: select the attacker with Z
        runAll(q);
        assertEquals(List.of(KeyCode.Z, KeyCode.Z), in.taps);
        in.taps.clear();
        m.evaluate(snapHp(300, "mob-scorpion", 0.95), q); // nameplate not settled yet
        runAll(q);
        assertTrue(in.taps.isEmpty());
        m.evaluate(snapHp(600, "mob-scorpion", 0.95), q); // nameplate locked: attack without Z
        runAll(q);
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), in.taps);
        assertTrue(m.defending());
        in.taps.clear();
        m.evaluate(snapHp(9000, "mob-scorpion", 0.95), q); // no new hit but same target: keep hitting it
        runAll(q);
        assertTrue(in.taps.contains(KeyCode.R));
        assertFalse(in.taps.contains(KeyCode.Z));
        in.taps.clear();
        plate.set(new java.util.BitSet()); // the scorpion died: nameplate gone
        m.evaluate(snapHp(9100, null, 0.95), q);
        runAll(q);
        assertFalse(m.defending());
        assertEquals(List.of(KeyCode.Z), in.taps); // straight back to looking for Keilean
    }

    @Test
    void anotherNameplateEndsTheDefence() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        java.util.BitSet a = new java.util.BitSet();
        a.set(0, 30);
        java.util.BitSet b = new java.util.BitSet();
        b.set(100, 130);
        java.util.concurrent.atomic.AtomicReference<java.util.BitSet> plate =
                new java.util.concurrent.atomic.AtomicReference<>(a);
        m.setTargetPlate(plate::get);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, null, 1.0), q);
        runAll(q);
        m.evaluate(snapHp(1950, null, 0.9), q);
        runAll(q);
        m.evaluate(snapHp(2000, null, 0.9), q);
        runAll(q);
        m.evaluate(snapHp(2500, null, 0.9), q);
        runAll(q);
        assertTrue(m.defending());
        plate.set(b);
        in.taps.clear();
        m.evaluate(snapHp(2600, null, 0.9), q);
        runAll(q);
        assertFalse(m.defending());
        assertFalse(in.taps.contains(KeyCode.R));
    }

    @Test
    void farFromTheCentreWithNoFightItWalksBackThenSearchesAgain() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasConfig cfg = asas(true).withCenter(new ProfileConfig.Point2D(100, 100));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> cfg, 10, ms -> { });
        java.util.concurrent.atomic.AtomicReference<com.kotomate.core.nav.Coord> pos =
                new java.util.concurrent.atomic.AtomicReference<>(new com.kotomate.core.nav.Coord(130, 100));
        List<com.kotomate.core.nav.Coord> walkedTo = new ArrayList<>();
        int[] stops = {0};
        m.setHome(() -> java.util.Optional.of(pos.get()), new com.kotomate.modules.Walker() {
            @Override
            public void walkTo(com.kotomate.core.nav.Coord current, com.kotomate.core.nav.Coord target) {
                walkedTo.add(target);
            }

            @Override
            public void stop() {
                stops[0]++;
            }
        });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, null, 1.0), q); // 30 units away: walk, no Z
        runAll(q);
        assertTrue(m.returning());
        assertEquals(List.of(new com.kotomate.core.nav.Coord(100, 100)), walkedTo);
        assertTrue(in.taps.isEmpty());
        pos.set(new com.kotomate.core.nav.Coord(101, 100));
        m.evaluate(snapHp(2000, null, 1.0), q); // arrived: stop and search again
        runAll(q);
        assertFalse(m.returning());
        assertEquals(1, stops[0]);
        assertEquals(List.of(KeyCode.Z), in.taps);
    }

    @Test
    void withinTheLeashNothingWalks() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasConfig cfg = asas(true).withCenter(new ProfileConfig.Point2D(100, 100));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> cfg, 10, ms -> { });
        List<com.kotomate.core.nav.Coord> walkedTo = new ArrayList<>();
        m.setHome(() -> java.util.Optional.of(new com.kotomate.core.nav.Coord(110, 100)),
                new com.kotomate.modules.Walker() {
                    @Override
                    public void walkTo(com.kotomate.core.nav.Coord current, com.kotomate.core.nav.Coord target) {
                        walkedTo.add(target);
                    }

                    @Override
                    public void stop() {
                    }
                });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, null, 1.0), q);
        runAll(q);
        assertTrue(walkedTo.isEmpty());
        assertEquals(List.of(KeyCode.Z), in.taps);
    }

    @Test
    void oneBadHpFrameOrAnEmptyReadingIsNotAHit() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, null, 1.0), q);
        m.evaluate(snapHp(100, null, 0.0), q);   // bar not read
        m.evaluate(snapHp(200, null, 0.8), q);   // one bad frame
        m.evaluate(snapHp(300, null, 1.0), q);
        runAll(q);
        assertFalse(m.defending());
        assertFalse(in.taps.contains(KeyCode.R));
    }

    @Test
    void healingIsNotAHit() {
        RecordingInput in = new RecordingInput();
        List<MobTarget> mobs = List.of(new MobTarget("Keilean", "mob-keilean", true));
        AsasComboModule m = new AsasComboModule(in, () -> farm(true, mobs), () -> asas(true), 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snapHp(0, null, 0.50), q);
        runAll(q);
        m.evaluate(snapHp(2000, null, 0.99), q); // potion: up, then tiny noise below
        runAll(q);
        m.evaluate(snapHp(4000, null, 0.985), q);
        runAll(q);
        assertFalse(in.taps.contains(KeyCode.R));
    }

    @Test
    void inactiveClassOrFarmOffDoesNothing() {
        RecordingInput in = new RecordingInput();
        ActionQueue q = new ActionQueue(8);
        new AsasComboModule(in, () -> farm(false, List.of()), () -> asas(false), 10, ms -> { })
                .evaluate(snap(0, null), q);
        FarmConfig off = farm(false, List.of()).withEnabled(false);
        new AsasComboModule(in, () -> off, () -> asas(true), 10, ms -> { }).evaluate(snap(0, null), q);
        assertTrue(q.isEmpty());
    }

    @Test
    void asasSurvivesSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        ProfileConfig.Profile p = ProfileConfig.defaultProfile()
                .withAsas(new AsasConfig(true, SKILLS, false, true, 250, 650, 2_000, false, 6_000,
                        new ProfileConfig.Point2D(637, 105), 20));
        ProfileConfig.save(p, file);
        ProfileConfig.Profile back = ProfileConfig.load(file);
        assertEquals(p.asas(), back.asas());
        assertEquals(p.farm(), back.farm());
    }

    @Test
    void defaultIsOffWithSkillsInPriorityOrder() {
        AsasConfig d = ProfileConfig.defaultProfile().asas();
        assertFalse(d.active());
        assertTrue(d.zBeforeSkill());
        assertTrue(d.rAfterSkill());
        assertEquals(AsasConfig.DEFAULT_SEARCH_Z_MS, d.searchZMs());
        assertTrue(d.defendWhenHit());
        assertEquals(10, d.skills().size());
        assertEquals("Bloody Beast (70)", d.skills().get(0).name());
        assertEquals(11_200, d.skills().get(1).cooldownMs());
    }
}
