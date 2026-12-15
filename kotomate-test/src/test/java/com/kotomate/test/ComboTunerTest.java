package com.kotomate.test;

import com.kotomate.modules.combatlog.ComboStats;
import com.kotomate.modules.combatlog.ComboTuner;
import com.kotomate.modules.combatlog.ComboTuner.Knob;
import com.kotomate.modules.combatlog.ComboTuner.Measure;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class ComboTunerTest {
    private static Map<String, Long> start() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("delay", 100L);
        m.put("gap", 40L);
        m.put("count", 2L);
        return m;
    }

    private static List<Knob> knobs() {
        return List.of(Knob.lower("delay", "Skill→R", 0, 20), Knob.lower("gap", "R arası", 0, 20),
                Knob.choice("count", "R sayısı", List.of(1L, 2L)));
    }

    /** Runs the tuner to the end against a simulated game. */
    private static ComboTuner run(ComboTuner t, Function<Map<String, Long>, Measure> game) {
        for (int i = 0; i < 100 && !t.done(); i++) t.finishTrial(game.apply(t.current()));
        assertTrue(t.done(), "tuner must finish");
        return t;
    }

    @Test
    void lowersEachKnobUntilSekmeAndBacksOffOneStep() {
        // Faster is more damage; the skill sekmes when delay < 60 or gap < 20.
        ComboTuner t = run(new ComboTuner(knobs(), start(), 0.05, 5), v -> {
            boolean sekme = v.get("delay") < 60 || v.get("gap") < 20;
            double dps = 1000 - v.get("delay") - v.get("gap") + (v.get("count") == 1 ? -50 : 0);
            return new Measure(sekme ? 400 : dps, sekme ? 0.30 : 0.02, 1, 20);
        });
        assertEquals(Map.of("delay", 60L, "gap", 20L, "count", 2L), t.best().values());
        assertEquals(t.best().values(), t.current());
        // baseline, delay 80, 60, 40(x), gap 20, 0(x), count 1
        assertEquals(7, t.trials().size());
        assertFalse(t.trials().get(3).ok());
    }

    @Test
    void choiceKnobKeepsTheBetterValue() {
        ComboTuner t = run(new ComboTuner(List.of(Knob.choice("count", "R sayısı", List.of(1L, 2L))), start(),
                0.05, 5), v -> new Measure(v.get("count") == 1 ? 1200 : 1000, 0.01, 1, 20));
        assertEquals(1L, t.best().values().get("count"));
        assertEquals(2, t.trials().size());
    }

    @Test
    void choiceOverTheLimitIsNotTaken() {
        ComboTuner t = run(new ComboTuner(List.of(Knob.choice("count", "R sayısı", List.of(1L, 2L))), start(),
                0.05, 5), v -> new Measure(v.get("count") == 1 ? 1500 : 1000, v.get("count") == 1 ? 0.2 : 0.01,
                1, 20));
        assertEquals(2L, t.best().values().get("count"));
        assertEquals(2L, t.current().get("count"));
    }

    @Test
    void trialWithTooFewSkillsIsRepeated() {
        ComboTuner t = new ComboTuner(knobs(), start(), 0.05, 5);
        assertFalse(t.finishTrial(new Measure(0, 0, 0, 2)));
        assertEquals(start(), t.current());
        assertTrue(t.trials().isEmpty());
        assertTrue(t.finishTrial(new Measure(900, 0.01, 1, 10)));
        assertEquals(80L, t.current().get("delay"));
    }

    @Test
    void baselineOverTheLimitRaisesTheLimitToTheBaselinePlusTheLimit() {
        // The game always shows 30 % (mobs dying under the skill ...); under 60 ms delay it is 50 %.
        ComboTuner t = run(new ComboTuner(List.of(Knob.lower("delay", "Skill→R", 0, 20)), start(), 0.05, 5),
                v -> new Measure(1000 - v.get("delay"), v.get("delay") < 60 ? 0.5 : 0.3, 1, 20));
        assertEquals(0.3, t.baselineSekme(), 1e-9);
        assertEquals(0.35, t.limit(), 1e-9);
        assertTrue(t.trials().getFirst().ok());
        assertEquals(60L, t.best().values().get("delay"));
        assertEquals(start(), t.original());
    }

    @Test
    void aTrialFarBelowTheBaselineDamageIsRunOnceMore() {
        ComboTuner t = new ComboTuner(knobs(), start(), 0.05, 5);
        t.finishTrial(new Measure(1000, 0.01, 1, 20));
        Map<String, Long> trying = t.current();
        // Looting / no mob: 10 % of the baseline damage, run again with the same values.
        assertFalse(t.finishTrial(new Measure(100, 0.0, 1, 20)));
        assertEquals(trying, t.current());
        // The second time it counts.
        assertTrue(t.finishTrial(new Measure(100, 0.0, 1, 20)));
        assertEquals(2, t.trials().size());
    }

    @Test
    void knobAtItsMinimumIsSkipped() {
        Map<String, Long> s = start();
        s.put("delay", 0L);
        ComboTuner t = new ComboTuner(knobs(), s, 0.05, 5);
        t.finishTrial(new Measure(900, 0.01, 1, 10));
        assertEquals("R arası", t.phase());
        assertEquals(20L, t.current().get("gap"));
    }

    @Test
    void measureIsTheDifferenceOfTwoSnapshots() {
        ComboStats.Snapshot a = snap(10, 8, 1, 1, 10_000);
        ComboStats.Snapshot b = snap(30, 26, 2, 1, 40_000);
        Measure m = Measure.between(a, b, 20_000);
        assertEquals(1500, m.dps(), 1e-9);
        assertEquals(20, m.skillUses());
        assertEquals(1.0, m.skillsPerSec(), 1e-9);
        assertEquals(0.05, m.sekmeRate(), 1e-9);
    }

    private static ComboStats.Snapshot snap(long uses, long hits, long sekme, long failed, long dmg) {
        return new ComboStats.Snapshot(1000, 0, Map.of(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, uses, hits, sekme, failed,
                dmg, 0);
    }
}
