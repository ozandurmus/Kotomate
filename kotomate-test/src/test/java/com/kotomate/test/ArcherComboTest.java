package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.ArcherConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.BuffConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.ArcherComboModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

import static org.junit.jupiter.api.Assertions.*;

/** Archer turn: Z, skill, W+S held equally long (animation cancel), then "Atak hızı" from the skill press. */
class ArcherComboTest {
    /** Fake time moved only by the pauses. */
    private static final class Clock implements LongConsumer {
        long ms;
        long paused;

        @Override
        public void accept(long v) {
            ms += v;
            paused += v;
        }
    }

    /** Records every key down / up with the fake time. */
    private static final class RecordingInput implements InputProvider {
        final Clock clock;
        final List<KeyCode> taps = new ArrayList<>();
        final Map<KeyCode, Long> downAt = new HashMap<>();
        final Map<KeyCode, Long> held = new HashMap<>();
        final List<long[]> times = new ArrayList<>(); // {key ordinal, time of press}

        RecordingInput(Clock clock) {
            this.clock = clock;
        }

        @Override
        public void pressKey(KeyCode key) {
            taps.add(key);
            downAt.put(key, clock.ms);
            times.add(new long[]{key.ordinal(), clock.ms});
        }

        @Override
        public void releaseKey(KeyCode key) {
            held.put(key, clock.ms - downAt.get(key));
        }

        long at(KeyCode key) {
            return times.stream().filter(t -> t[0] == key.ordinal()).findFirst().orElseThrow()[1];
        }
    }

    private static final List<SkillSlot> SKILLS = List.of(
            new SkillSlot("A", "F1", "DIGIT_1", 5_000, true),
            new SkillSlot("B", "F2", "DIGIT_2", 5_000, true));

    private static ArcherConfig archer(boolean z, boolean cancel, long gap, long attack) {
        AsasConfig c = new AsasConfig(true, SKILLS, z, false, 200, 500, 1_500, false, 4_000, null, 15, false, null,
                null, "F1", 0.90, true).withMrx(false, attack, 10, false, gap);
        return new ArcherConfig(c, new BuffConfig(List.of(), null), cancel, 60, 40, 20);
    }

    private static FarmConfig farm() {
        return new FarmConfig(true, true, 300, 950, false, null, List.of(), List.of());
    }

    private static Snapshot snap(long ts) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", 1.0), null, null, 0);
    }

    private static List<KeyCode> turn(ArcherComboModule m, RecordingInput in, Clock clock, long ts) {
        in.taps.clear();
        in.times.clear();
        clock.paused = 0;
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(ts), q);
        Action a;
        while ((a = q.poll()) != null) a.action().run();
        return new ArrayList<>(in.taps);
    }

    private static ArcherComboModule module(RecordingInput in, Clock clock, ArcherConfig a) {
        ArcherComboModule m = new ArcherComboModule(in, ArcherComboTest::farm, () -> a, 10, clock);
        m.setClock(() -> clock.ms);
        return m;
    }

    @Test
    void aTurnIsZSkillThenWAndSHeldEquallyLong() {
        Clock clock = new Clock();
        RecordingInput in = new RecordingInput(clock);
        ArcherComboModule m = module(in, clock, archer(true, true, 30, 700));
        assertEquals(List.of(KeyCode.Z, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.W, KeyCode.S),
                turn(m, in, clock, 0));
        assertEquals(40L, in.held.get(KeyCode.W));
        assertEquals(in.held.get(KeyCode.W), in.held.get(KeyCode.S), "W and S equal: the character ends in place");
        long skill = in.at(KeyCode.DIGIT_1);
        assertEquals(30, skill - in.at(KeyCode.Z), "Tuş arası between Z and the skill");
        assertEquals(60, in.at(KeyCode.W) - skill, "W+S gecikmesi after the skill");
        assertEquals(20, in.at(KeyCode.S) - (in.at(KeyCode.W) + 40), "W ile S arası");
        // Next turn: next skill, its page key only because the page changes.
        assertEquals(List.of(KeyCode.Z, KeyCode.F2, KeyCode.DIGIT_2, KeyCode.W, KeyCode.S),
                turn(m, in, clock, 800));
    }

    @Test
    void atakHiziIsCountedFromTheSkillPress() {
        Clock clock = new Clock();
        RecordingInput in = new RecordingInput(clock);
        ArcherComboModule m = module(in, clock, archer(true, true, 30, 700));
        turn(m, in, clock, 0);
        assertEquals(30 + 700, clock.paused, "Z-skill gap, then 700 ms from the skill (W+S inside it)");
        m = module(in, clock, archer(true, true, 30, 900));
        turn(m, in, clock, 0);
        assertEquals(30 + 900, clock.paused);
    }

    @Test
    void cancelOffMeansNoWOrS() {
        Clock clock = new Clock();
        RecordingInput in = new RecordingInput(clock);
        ArcherComboModule m = module(in, clock, archer(true, false, 30, 700));
        assertEquals(List.of(KeyCode.Z, KeyCode.F1, KeyCode.DIGIT_1), turn(m, in, clock, 0));
        assertEquals(30 + 700, clock.paused);
    }

    @Test
    void tusArasiAndZOptionAreRespected() {
        Clock clock = new Clock();
        RecordingInput in = new RecordingInput(clock);
        ArcherComboModule m = module(in, clock, archer(true, false, 75, 700));
        turn(m, in, clock, 0);
        assertEquals(75, in.at(KeyCode.DIGIT_1) - in.at(KeyCode.Z));
        Clock c2 = new Clock();
        RecordingInput in2 = new RecordingInput(c2);
        ArcherComboModule noZ = module(in2, c2, archer(false, true, 30, 700));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.W, KeyCode.S), turn(noZ, in2, c2, 0));
        assertEquals(700, c2.paused, "no Z: no gap before the skill");
    }

    @Test
    void nothingReadyPressesNothing() {
        Clock clock = new Clock();
        RecordingInput in = new RecordingInput(clock);
        ArcherComboModule m = module(in, clock, archer(true, true, 30, 700));
        turn(m, in, clock, 0);
        turn(m, in, clock, 800);
        assertEquals(List.of(), turn(m, in, clock, 1_600), "both skills cooling down");
    }

    @Test
    void defaultsMatchTheCard() {
        ArcherConfig d = ProfileConfig.defaultArcherConfig();
        assertFalse(d.active());
        assertTrue(d.cancel());
        assertTrue(d.combo().zBeforeSkill());
        assertEquals(30, d.combo().mrxGapMs());
        assertEquals(60, d.wsDelayMs());
        assertEquals(40, d.holdMs());
        assertEquals(20, d.wsGapMs());
        assertEquals(700, d.combo().attackMs());
        assertTrue(d.buffs().buffs().stream().noneMatch(SkillSlot::enabled));
    }

    @Test
    void archerSettingsPersist(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        ArcherConfig a = new ArcherConfig(archer(false, false, 45, 820).combo(), null, false, 90, 55, 15);
        ProfileConfig.Profile p = ProfileConfig.defaultProfile().withArcher(a);
        ProfileConfig.save(p, file);
        ArcherConfig back = ProfileConfig.load(file).archer();
        assertTrue(back.active());
        assertFalse(back.cancel());
        assertFalse(back.combo().zBeforeSkill());
        assertEquals(45, back.combo().mrxGapMs());
        assertEquals(820, back.combo().attackMs());
        assertEquals(90, back.wsDelayMs());
        assertEquals(55, back.holdMs());
        assertEquals(15, back.wsGapMs());
        assertEquals(SKILLS, back.combo().skills());
    }
}
