package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.BuffConfig;
import com.kotomate.core.config.ProfileConfig.BuffDetect;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.AsasComboModule;
import com.kotomate.modules.ComboStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Buff icon detection on the assassin (Wolf ...), the same engine part the warrior uses. */
class AsasBuffTest {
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

    private static final List<SkillSlot> SKILLS = List.of(new SkillSlot("Big", "F1", "DIGIT_1", 2_000, true));

    private static FarmConfig farm() {
        return new FarmConfig(true, true, 300, 950, false, null, List.of(), List.<MobTarget>of());
    }

    private static AsasConfig asas() {
        return new AsasConfig(true, SKILLS, false, true, 300, 500);
    }

    private static Snapshot snap(long ts, double wolf) {
        Map<String, Double> bars = new HashMap<>();
        bars.put("hp", 1.0);
        if (!Double.isNaN(wolf)) bars.put(ComboStyle.ASAS_BUFF_PROBE + "0", wolf);
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, bars, null, null, 0);
    }

    private static List<KeyCode> turn(AsasComboModule m, RecordingInput in, ActionQueue q, Snapshot s) {
        in.taps.clear();
        m.evaluate(s, q);
        Action a;
        while ((a = q.poll()) != null) a.action().run();
        return new ArrayList<>(in.taps);
    }

    private static BuffConfig wolf(boolean on) {
        return new BuffConfig(List.of(new SkillSlot("Wolf", "F3", "DIGIT_1", 120_000, on)),
                new BuffDetect(new ProfileConfig.Rect(0, 0, 200, 40), 0.80, List.of("")));
    }

    @Test
    void wolfIsCastAgainWhenItsIconIsGone() {
        RecordingInput in = new RecordingInput();
        AsasComboModule m = new AsasComboModule(in, AsasBuffTest::farm, AsasBuffTest::asas, () -> wolf(true), 10,
                ms -> { });
        ActionQueue q = new ActionQueue(8);
        // Wolf showing: the normal assassin turn (R, bar, skill, R).
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(0, 0.95)));
        // Wolf just gone: it may only be blinking, so not yet.
        assertFalse(turn(m, in, q, snap(500, 0.20)).contains(KeyCode.F3));
        // Gone for a whole second: Wolf first, as its own turn.
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_1), turn(m, in, q, snap(1_500, 0.20)));
        // Showing again: back to attacking.
        assertFalse(turn(m, in, q, snap(2_000, 0.95)).contains(KeyCode.F3));
    }

    @Test
    void offBuffsAndNoBuffsLeaveTheAssassinTurnAsItWas() {
        RecordingInput in = new RecordingInput();
        AsasComboModule off = new AsasComboModule(in, AsasBuffTest::farm, AsasBuffTest::asas, () -> wolf(false), 10,
                ms -> { });
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R),
                turn(off, in, new ActionQueue(8), snap(0, 0.10)));
        AsasComboModule plain = new AsasComboModule(in, AsasBuffTest::farm, AsasBuffTest::asas, 10, ms -> { });
        assertEquals(List.of(KeyCode.R, KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R),
                turn(plain, in, new ActionQueue(8), snap(0, 0.10)));
    }

    @Test
    void asasBuffsAreStoredApartFromTheWarriorsAndDefaultOff(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        BuffConfig d = ProfileConfig.defaultProfile().asasBuffs();
        assertEquals("Wolf", d.buffs().get(0).name());
        assertTrue(d.buffs().stream().noneMatch(SkillSlot::enabled));
        assertNull(d.detect().area());

        ProfileConfig.Profile p = ProfileConfig.defaultProfile().withAsasBuffs(wolf(true));
        ProfileConfig.save(p, file);
        ProfileConfig.Profile back = ProfileConfig.load(file);
        assertEquals(wolf(true), back.asasBuffs());
        assertEquals(p.warrior(), back.warrior());
        assertEquals(p.asas(), back.asas());
        // An older profile without assassin buff keys loads the defaults.
        ProfileConfig.save(ProfileConfig.defaultProfile(), file);
        assertEquals(d, ProfileConfig.load(file).asasBuffs());
    }
}
