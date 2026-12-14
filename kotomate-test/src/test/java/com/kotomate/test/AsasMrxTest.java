package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.WarriorConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.AsasComboModule;
import com.kotomate.modules.ComboStyle;
import com.kotomate.modules.MeleeComboModule;
import com.kotomate.modules.WarriorComboModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

import static org.junit.jupiter.api.Assertions.*;

/** Asas MRX rhythm: Z, R, skill a small gap apart, then the "Atak hızı" wait; icons read per bar page. */
class AsasMrxTest {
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

    /** Fake time moved only by the pauses. */
    private static final class Clock implements LongConsumer {
        long ms;
        long paused;
        Runnable onPause = () -> { };

        @Override
        public void accept(long v) {
            ms += v;
            paused += v;
            onPause.run();
        }
    }

    private static final List<SkillSlot> SKILLS = List.of(
            new SkillSlot("A", "F1", "DIGIT_1", 5_000, true),
            new SkillSlot("B", "F1", "DIGIT_2", 5_000, true),
            new SkillSlot("C", "F2", "DIGIT_3", 5_000, true));

    private static AsasConfig mrx(boolean z, boolean rSpam, long rRepeat, boolean read) {
        return new AsasConfig(true, SKILLS, z, true, 300, 500, 1_500, false, 4_000, null, 15, read,
                new ProfileConfig.Point2D(37, 209), new ProfileConfig.Point2D(0, 37), "F1", 0.90, true,
                true, 680, rRepeat, rSpam, 30);
    }

    private static FarmConfig farm(boolean require, List<MobTarget> mobs) {
        return new FarmConfig(true, true, 300, 950, require, null, List.of(), mobs);
    }

    private static Snapshot snap(long ts, String template, Map<String, Double> probes) {
        Map<String, Double> bars = new HashMap<>(probes);
        bars.put("hp", 1.0);
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, bars, null, template, 0);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    private static AsasComboModule module(RecordingInput in, FarmConfig f, AsasConfig a, Clock clock) {
        AsasComboModule m = new AsasComboModule(in, () -> f, () -> a, 10, clock);
        m.setClock(() -> clock.ms);
        return m;
    }

    private static List<KeyCode> turn(MeleeComboModule m, RecordingInput in, ActionQueue q, Snapshot s) {
        in.taps.clear();
        m.evaluate(s, q);
        runAll(q);
        return new ArrayList<>(in.taps);
    }

    @Test
    void aTurnIsZRSkillASmallGapApartThenTheAttackWait() {
        RecordingInput in = new RecordingInput();
        Clock clock = new Clock();
        AsasComboModule m = module(in, farm(false, List.of()), mrx(true, false, 10, false), clock);
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1),
                turn(m, in, q, snap(0, null, Map.of())));
        assertEquals(30 + 30 + 680, clock.paused, "Z-R and R-skill gaps, then Atak hızı from the skill press");
        // Next turn: the next skill, the page key only when it changes.
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.DIGIT_2), turn(m, in, q, snap(800, null, Map.of())));
        assertEquals(List.of(KeyCode.Z, KeyCode.R, KeyCode.F2, KeyCode.DIGIT_3),
                turn(m, in, q, snap(1_600, null, Map.of())));
        // Nothing ready: Z, R and the same wait.
        clock.paused = 0;
        assertEquals(List.of(KeyCode.Z, KeyCode.R), turn(m, in, q, snap(2_400, null, Map.of())));
        assertEquals(30 + 680, clock.paused);
    }

    @Test
    void rSpamRepeatsRWithinTheInterval() {
        RecordingInput in = new RecordingInput();
        Clock clock = new Clock();
        AsasComboModule m = module(in, farm(false, List.of()), mrx(false, true, 100, false), clock);
        ActionQueue q = new ActionQueue(8);
        List<KeyCode> t = turn(m, in, q, snap(0, null, Map.of()));
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1), t.subList(0, 3));
        assertEquals(6, t.subList(3, t.size()).stream().filter(k -> k == KeyCode.R).count(), t.toString());
        assertEquals(3 + 6, t.size(), "only R after the skill");
        assertFalse(t.contains(KeyCode.Z));
        assertEquals(30 + 680, clock.paused);
    }

    @Test
    void nameCheckOnMeansNoZInTheTurnAndRStopsWhenTheMobIsGone() {
        RecordingInput in = new RecordingInput();
        Clock clock = new Clock();
        List<MobTarget> mobs = List.of(new MobTarget("Worm", "mob-worm", true));
        AsasComboModule m = module(in, farm(true, mobs), mrx(true, true, 50, false), clock);
        ActionQueue q = new ActionQueue(8);
        ActionQueue other = new ActionQueue(8);
        // 200 ms into the wait the nameplate is gone (mob dead): the turn ends at once.
        clock.onPause = () -> {
            if (clock.ms >= 230) m.evaluate(snap(clock.ms, null, Map.of()), other);
        };
        List<KeyCode> t = turn(m, in, q, snap(0, "mob-worm", Map.of()));
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1), t.subList(0, 3));
        assertFalse(t.contains(KeyCode.Z));
        long rs = t.subList(3, t.size()).stream().filter(k -> k == KeyCode.R).count();
        assertTrue(rs <= 4, "R stopped early: " + t);
        assertTrue(clock.ms < 400, "wait ended early: " + clock.ms);
        assertTrue(other.isEmpty(), "nothing else queued while the turn ran");
    }

    @Test
    void iconsAreReadForThePageShowingOthersUseTheirTimers() {
        RecordingInput in = new RecordingInput();
        Clock clock = new Clock();
        AsasConfig a = mrx(false, false, 10, true).withSkills(List.of(SKILLS.get(0), SKILLS.get(2)));
        AsasComboModule m = module(in, farm(false, List.of()), a, clock);
        ActionQueue q = new ActionQueue(8);
        Map<String, Double> f1Dark = Map.of(MeleeComboModule.SLOT_PROBE + "F1.DIGIT_1", 0.30,
                MeleeComboModule.SLOT_PROBE + "F2.DIGIT_3", 0.97);
        // Page unknown at start: timers decide, the first skill's page key goes first.
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1), turn(m, in, q, snap(0, null, f1Dark)));
        // F1 showing: A's icon is dark (read) so it waits; C is on F2 (not showing): its timer says ready.
        assertEquals(List.of(KeyCode.R, KeyCode.F2, KeyCode.DIGIT_3), turn(m, in, q, snap(1_000, null, f1Dark)));
        // F2 showing now: C still bright 1 s after the press, so the game did not take it: pressed again, though
        // its timer says 5 s; A's F1 icon (bright) is not on screen, A's timer is not over.
        Map<String, Double> cBright = Map.of(MeleeComboModule.SLOT_PROBE + "F1.DIGIT_1", 0.97,
                MeleeComboModule.SLOT_PROBE + "F2.DIGIT_3", 0.97);
        assertEquals(List.of(KeyCode.R, KeyCode.DIGIT_3), turn(m, in, q, snap(2_100, null, cBright)));
    }

    @Test
    void warriorTurnsIgnoreTheAsasRhythm() {
        WarriorConfig base = ProfileConfig.defaultWarriorConfig().withActive(true);
        AsasConfig c = base.combo();
        WarriorConfig withMrx = base.withCombo(c.withMrx(true, 680, 10, true, 30));
        List<List<KeyCode>> runs = new ArrayList<>();
        for (WarriorConfig w : List.of(base, withMrx)) {
            RecordingInput in = new RecordingInput();
            WarriorComboModule m = new WarriorComboModule(in, () -> farm(false, List.of()), () -> w, 10, ms -> { });
            ActionQueue q = new ActionQueue(8);
            List<KeyCode> all = new ArrayList<>();
            for (long t = 0; t <= 3_000; t += 500) all.addAll(turn(m, in, q, snap(t, null, Map.of())));
            runs.add(all);
        }
        assertFalse(runs.get(0).isEmpty());
        assertEquals(runs.get(0), runs.get(1));
        assertNull(ComboStyle.warrior(withMrx).mrx());
        assertFalse(ComboStyle.warrior(withMrx).perPageIcons());
    }

    @Test
    void asasDefaultsToTheMrxRhythmAndTheSettingsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        AsasConfig d = ProfileConfig.defaultAsasConfig();
        assertTrue(d.mrx());
        assertEquals(680, d.attackMs());
        assertEquals(30, d.mrxGapMs());
        assertFalse(d.rSpam());
        assertTrue(d.zBeforeSkill());
        ComboStyle st = ComboStyle.assassin(d);
        assertNotNull(st.mrx());
        assertTrue(st.perPageIcons());
        assertFalse(ProfileConfig.defaultWarriorConfig().combo().mrx());

        Path file = dir.resolve("profile.properties");
        AsasConfig a = mrx(true, true, 25, true).withMrx(true, 650, 25, true, 0);
        ProfileConfig.Profile p = ProfileConfig.defaultProfile().withAsas(a);
        ProfileConfig.save(p, file);
        assertEquals(a, ProfileConfig.load(file).asas());
        // A profile saved before MRX existed gets the default rhythm.
        java.util.Properties old = new java.util.Properties();
        try (var r = java.nio.file.Files.newBufferedReader(file)) {
            old.load(r);
        }
        old.keySet().removeIf(k -> k.toString().startsWith("asas.") && List.of("mrx", "attackMs", "rRepeatMs",
                "rSpam", "mrxGapMs").contains(k.toString().substring(5)));
        try (var w = java.nio.file.Files.newBufferedWriter(file)) {
            old.store(w, null);
        }
        AsasConfig back = ProfileConfig.load(file).asas();
        assertTrue(back.mrx());
        assertEquals(680, back.attackMs());
    }
}
