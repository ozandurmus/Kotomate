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
import com.kotomate.modules.MeleeComboModule;
import com.kotomate.modules.WarriorComboModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WarriorComboTest {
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

    private static final List<SkillSlot> SKILLS = List.of(
            new SkillSlot("Hash", "F1", "DIGIT_1", 3_100, true),
            new SkillSlot("off", "F1", "DIGIT_9", 0, false),
            new SkillSlot("Pierce", "F2", "DIGIT_3", 500, true));

    private static Snapshot snap(long ts) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", 1.0), null, null, 0);
    }

    private static Snapshot icons(long ts, Map<String, Double> slots) {
        Map<String, Double> bars = new HashMap<>();
        bars.put("hp", 1.0);
        slots.forEach((k, v) -> bars.put(MeleeComboModule.SLOT_PROBE + k, v));
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, bars, null, null, 0);
    }

    private static FarmConfig farm() {
        return new FarmConfig(true, true, 300, 950, false, null, List.of(), List.<MobTarget>of());
    }

    private static AsasConfig combo(List<SkillSlot> skills, boolean z, long gap, long wait, boolean read) {
        return new AsasConfig(true, skills, z, true, gap, wait, 1_500, false, 4_000, null, 15, read,
                new ProfileConfig.Point2D(37, 240), new ProfileConfig.Point2D(0, 37), "F1", 0.90, true);
    }

    private static WarriorConfig warrior(List<SkillSlot> skills, int r, boolean idle, List<SkillSlot> buffs) {
        return new WarriorConfig(combo(skills, false, 100, 450, false), r, 150, idle, buffs);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    private static List<KeyCode> turn(WarriorComboModule m, RecordingInput in, ActionQueue q, Snapshot s) {
        in.taps.clear();
        m.evaluate(s, q);
        runAll(q);
        return new ArrayList<>(in.taps);
    }

    @Test
    void aTurnIsSkillThenTheConfiguredNumberOfRWithTheirGap() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig w = warrior(SKILLS, 2, true, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0), q);
        runAll(q);
        // "2rr": no R before the skill (that is the assassin turn), two R after it.
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R, KeyCode.R), in.taps);
        assertEquals(List.of(150L, 150L, 450L), waits);
        assertEquals("WarriorComboModule", m.name());
    }

    @Test
    void zeroRAndZBeforeTheSkill() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = new WarriorConfig(combo(SKILLS, true, 100, 450, false), 0, 150, true, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        assertEquals(List.of(KeyCode.Z, KeyCode.F1, KeyCode.DIGIT_1), turn(m, in, new ActionQueue(8), snap(0)));
    }

    @Test
    void rCountAndSkillWaitAreClamped() {
        WarriorConfig w = new WarriorConfig(combo(SKILLS, false, 100, 50, false), 9, -5, true, null);
        assertEquals(WarriorConfig.MAX_R, w.rCount());
        assertEquals(0, w.rGapMs());
        assertEquals(WarriorConfig.MIN_SKILL_WAIT_MS, w.combo().skillWaitMs());
        assertEquals(0, new WarriorConfig(null, -1, 0, true, null).rCount());
    }

    @Test
    void priorityOrderWithFallbackCooldownsAndRWhileNothingIsReady() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = warrior(SKILLS, 1, true, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        List<String> picks = new ArrayList<>();
        for (long t = 0; t <= 3_200; t += 400) {
            List<KeyCode> k = turn(m, in, q, snap(t));
            picks.add(k.contains(KeyCode.DIGIT_1) ? "Hash" : k.contains(KeyCode.DIGIT_3) ? "Pierce"
                    : k.equals(List.of(KeyCode.R)) ? "R" : k.toString());
        }
        // Hash at 0 (3.1 s), Pierce (0.5 s) whenever it is over, R alone in between, Hash again from 3.1 s.
        assertEquals(List.of("Hash", "Pierce", "R", "Pierce", "R", "Pierce", "R", "Pierce", "Hash"), picks);
    }

    @Test
    void withoutRSpamNothingIsPressedWhileNoSkillIsReady() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = warrior(List.of(SKILLS.get(0)), 1, false, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        turn(m, in, q, snap(0));
        assertEquals(List.of(), turn(m, in, q, snap(1_000)));
        assertEquals(0, q.size());
    }

    @Test
    void buffsAreRecastJustBeforeTheirIntervalEnds() {
        RecordingInput in = new RecordingInput();
        List<SkillSlot> buffs = List.of(new SkillSlot("Berserker", "F3", "DIGIT_1", 20_000, true),
                new SkillSlot("Gain", "F3", "DIGIT_2", 60_000, false));
        WarriorConfig w = warrior(List.of(SKILLS.get(0)), 1, true, buffs);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        // The buff goes first, as a turn of its own (no R), then the attack.
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_1), turn(m, in, q, snap(0)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(500)));
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(19_000)));
        // 20 s - 0.5 s lead: pressed again at 19.5 s (the switched-off Gain never is).
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_1), turn(m, in, q, snap(19_500)));
        assertEquals(List.of(KeyCode.R), turn(m, in, q, snap(19_600)));
    }

    @Test
    void barKeyOnlyWhenTheBarChanges() {
        RecordingInput in = new RecordingInput();
        List<SkillSlot> skills = List.of(new SkillSlot("A", "F1", "DIGIT_1", 5_000, true),
                new SkillSlot("B", "F1", "DIGIT_2", 5_000, true),
                new SkillSlot("C", "F2", "DIGIT_3", 5_000, true));
        WarriorConfig w = warrior(skills, 1, true, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(0)));
        assertEquals(List.of(KeyCode.DIGIT_2, KeyCode.R), turn(m, in, q, snap(500)));
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(1_000)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(6_000)));
    }

    @Test
    void aDarkIconIsNotSpammedEvenWhenItsFallbackCooldownIsOver() {
        RecordingInput in = new RecordingInput();
        List<SkillSlot> one = List.of(new SkillSlot("Hash", "F1", "DIGIT_1", 500, true));
        WarriorConfig w = new WarriorConfig(combo(one, false, 100, 450, true), 1, 150, true, List.of());
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertTrue(turn(m, in, q, icons(0, Map.of("DIGIT_1", 0.97))).contains(KeyCode.DIGIT_1));
        // Timer (0.5 s) over but the icon is dark: only R.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(1_000, Map.of("DIGIT_1", 0.30))));
        // Bright again: pressed.
        assertTrue(turn(m, in, q, icons(1_500, Map.of("DIGIT_1", 0.97))).contains(KeyCode.DIGIT_1));
    }

    @Test
    void offWhenTheWarriorIsNotActive() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = warrior(SKILLS, 1, true, List.of()).withActive(false);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0), q);
        assertEquals(0, q.size());
    }

    @Test
    void settingsSurviveSaveAndLoadAndDefaultsAreSane(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        WarriorConfig w = new WarriorConfig(combo(SKILLS, false, 120, 500, true).withCenter(
                new ProfileConfig.Point2D(5, 6)), 3, 180, false,
                List.of(new SkillSlot("Berserker", "F3", "DIGIT_1", 20_000, true)));
        ProfileConfig.Profile p = ProfileConfig.defaultProfile().withWarrior(w);
        ProfileConfig.save(p, file);
        ProfileConfig.Profile back = ProfileConfig.load(file);
        assertEquals(w, back.warrior());
        assertEquals(p.asas(), back.asas()); // the assassin keeps its own keys

        WarriorConfig d = ProfileConfig.defaultProfile().warrior();
        assertFalse(d.active());
        assertEquals(1, d.rCount());
        assertEquals(450, d.combo().skillWaitMs());
        assertTrue(d.rSpamIdle());
        assertEquals("Mangling (50)", d.combo().skills().get(0).name());
        assertEquals(3_100, d.combo().skills().get(0).cooldownMs());
        assertTrue(d.combo().skills().stream().anyMatch(s -> s.name().startsWith("Pierce") && s.cooldownMs() == 500));
        assertTrue(d.buffs().stream().noneMatch(SkillSlot::enabled));
        // An old profile without warrior keys loads the defaults.
        ProfileConfig.save(ProfileConfig.defaultProfile(), file);
        assertEquals(d, ProfileConfig.load(file).warrior());
    }
    private static WarriorConfig spam(boolean z, long skillMs, long rMs, int everyS) {
        return new WarriorConfig(combo(List.of(), z, 100, 450, false), 1, 150, true, List.of(), true, "F1",
                "DIGIT_3", skillMs, rMs, 1_500, List.of(new SkillSlot("a", "F2", "DIGIT_0", 0, true),
                new SkillSlot("off", "F2", "DIGIT_5", 0, false), new SkillSlot("b", "F2", "DIGIT_9", 0, true)),
                300, "Alt+8", everyS);
    }

    @Test
    void spamModePressesTheAttackSkillAndRAtTheirOwnRates() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig w = spam(false, 100, 150, 0);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0), q);
        runAll(q);
        // Skill at 0, 100, 200 ms, R at 150 ms over a 300 ms turn; the bar key once.
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.DIGIT_3, KeyCode.R, KeyCode.DIGIT_3), in.taps);
        assertEquals(List.of(100L, 50L, 50L, 100L), waits);
        // Next turn: same bar showing, no bar key.
        assertEquals(KeyCode.DIGIT_3, turn(m, in, q, snap(400)).get(0));
    }

    @Test
    void spamDefaultsAreAdseLikeAndClamped() {
        WarriorConfig d = ProfileConfig.defaultWarriorConfig();
        assertTrue(d.spamMode());
        assertEquals("F1", d.attackBar());
        assertEquals("DIGIT_3", d.attackSlot());
        assertEquals(1, d.spamSkillMs());
        assertEquals(10, d.spamRMs());
        assertEquals("Alt+8", d.yereVurKey());
        assertEquals(580, d.yereVurGapMs());
        assertTrue(d.yereVur().stream().anyMatch(e -> e.name().equals("HP Booster") && e.slotKey().equals("DIGIT_7")
                && !e.enabled()));
        assertTrue(d.yereVur().stream().anyMatch(e -> e.name().equals("Return to Life")
                && e.slotKey().equals("DIGIT_8") && !e.enabled()));
        assertEquals(d.buffs().size(), d.detect().groups().size());
        assertEquals("", d.toggleKey());
        assertEquals(List.of("DIGIT_0", "DIGIT_9", "DIGIT_8", "DIGIT_7"), d.yereVur().stream()
                .filter(SkillSlot::enabled).map(SkillSlot::slotKey).toList());
        WarriorConfig c = spam(false, 0, -3, -1);
        assertEquals(1, c.spamSkillMs());
        assertEquals(1, c.spamRMs());
        assertEquals(0, c.yereVurEveryS());
        // Very short gaps: the turn is capped, not hundreds of keys.
        RecordingInput in = new RecordingInput();
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> c, 10, ms -> { });
        List<KeyCode> keys = turn(m, in, new ActionQueue(8), snap(0));
        assertTrue(keys.size() <= 62, keys.size() + " keys");
    }

    @Test
    void spamSelectsTheAttackBarAgainWhenAPotionSwitchedIt() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = spam(false, 100, 1_000, 0);
        boolean[] potDone = {false};
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> {
            if (!potDone[0]) { // a potion on F2 runs during the first wait
                potDone[0] = true;
                in.taps.add(KeyCode.F2);
                in.taps.add(KeyCode.DIGIT_0);
            }
        });
        m.setActiveBar(() -> {
            for (int i = in.taps.size() - 1; i >= 0; i--) {
                String k = in.taps.get(i).name();
                if (k.matches("F[1-8]")) return k;
            }
            return null;
        });
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.F2, KeyCode.DIGIT_0, KeyCode.F1, KeyCode.DIGIT_3,
                KeyCode.DIGIT_3), turn(m, in, new ActionQueue(8), snap(0)));
    }

    @Test
    void spamZOnlyEveryZMs() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = spam(true, 100, 150, 0);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertEquals(KeyCode.Z, turn(m, in, q, snap(0)).get(0));
        assertFalse(turn(m, in, q, snap(500)).contains(KeyCode.Z));
        assertEquals(KeyCode.Z, turn(m, in, q, snap(1_500)).get(0));
    }

    @Test
    void yereVurPressesTheSequenceThenTheAttackGoesOn() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig w = spam(false, 100, 150, 0);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        turn(m, in, q, snap(0));
        m.requestSequence();
        waits.clear();
        // Enabled entries in order, 300 ms apart, the switched-off one skipped.
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0, KeyCode.DIGIT_9), turn(m, in, q, snap(400)));
        assertEquals(List.of(300L, 300L), waits);
        // Back to the attack: its bar first.
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3), turn(m, in, q, snap(1_000)).subList(0, 2));
        // Once only.
        assertEquals(KeyCode.DIGIT_3, turn(m, in, q, snap(1_400)).get(0));
    }

    @Test
    void yereVurAlsoRunsOnItsOwnEveryNSeconds() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = spam(false, 100, 150, 10);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertTrue(turn(m, in, q, snap(0)).contains(KeyCode.DIGIT_3));
        assertTrue(turn(m, in, q, snap(9_000)).contains(KeyCode.DIGIT_3));
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0, KeyCode.DIGIT_9), turn(m, in, q, snap(10_000)));
        assertTrue(turn(m, in, q, snap(10_700)).contains(KeyCode.DIGIT_3));
    }

    @Test
    void spamAndYereVurSettingsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        WarriorConfig w = spam(true, 5, 25, 30).withSpam(true, "F3", "DIGIT_4", 5, 25, 900);
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(w), file);
        assertEquals(w, ProfileConfig.load(file).warrior());
        WarriorConfig list = w.withSpam(false, "F1", "DIGIT_1", 10, 30, 1_500).withYereVur(List.of(), 0, "", 0);
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(list), file);
        assertEquals(list, ProfileConfig.load(file).warrior());
    }
    private static WarriorConfig buffWarrior(List<SkillSlot> buffs, List<String> groups) {
        return new WarriorConfig(combo(List.of(), false, 100, 450, false), 1, 150, true, buffs, true, "F1",
                "DIGIT_3", 100, 150, 1_500, List.of(), 300, "", 0,
                new ProfileConfig.BuffDetect(new ProfileConfig.Rect(0, 0, 200, 40), 0.80, groups), "");
    }

    private static Snapshot buffs(long ts, double... icons) {
        Map<String, Double> bars = new HashMap<>();
        bars.put("hp", 1.0);
        for (int i = 0; i < icons.length; i++) {
            if (!Double.isNaN(icons[i])) bars.put(com.kotomate.modules.ComboStyle.WARRIOR_BUFF_PROBE + i, icons[i]);
        }
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, bars, null, null, 0);
    }

    @Test
    void aDetectedBuffIsPressedOnlyWhileItsIconIsMissing() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = buffWarrior(List.of(new SkillSlot("Gain", "F3", "DIGIT_2", 600_000, true)), List.of(""));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        // Icon showing: no buff even though its timer was never started.
        assertFalse(turn(m, in, q, buffs(0, 0.95)).contains(KeyCode.F3));
        // Just missing: not yet (icons blink).
        assertFalse(turn(m, in, q, buffs(500, 0.30)).contains(KeyCode.DIGIT_2));
        // Missing for a whole second: pressed (whatever its 600 s interval says).
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_2), turn(m, in, q, buffs(1_500, 0.30)));
        // Still missing right after: not again yet (the icon may take a moment); after 1 s it is.
        assertFalse(turn(m, in, q, buffs(2_400, 0.30)).contains(KeyCode.DIGIT_2));
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_2), turn(m, in, q, buffs(2_500, 0.30)));
        // Without a reading (area not set / icon not learned) the timer decides.
        assertFalse(turn(m, in, q, buffs(3_000, Double.NaN)).contains(KeyCode.DIGIT_2));
    }

    @Test
    void aBlinkingBuffIconIsNotTakenForAMissingBuff() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = buffWarrior(List.of(new SkillSlot("Sprint", "F1", "DIGIT_5", 15_000, true)), List.of(""));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        // Seen live: the reading drops to ~50 % for a frame or two several times a second while Sprint is on.
        for (long t = 0; t < 10_000; t += 140) {
            double v = (t / 140) % 4 == 3 ? 0.50 : 1.00;
            assertFalse(turn(m, in, q, buffs(t, v)).contains(KeyCode.DIGIT_5), "pressed at " + t);
        }
        // Really gone: pressed once it has been missing for a second.
        assertFalse(turn(m, in, q, buffs(10_000, 0.40)).contains(KeyCode.DIGIT_5));
        assertTrue(turn(m, in, q, buffs(11_000, 0.40)).contains(KeyCode.DIGIT_5));
    }

    @Test
    void buffsOfOneGroupAreOneEffect() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = buffWarrior(List.of(new SkillSlot("Frenzy", "F3", "DIGIT_5", 60_000, true),
                new SkillSlot("Outrage", "F3", "DIGIT_6", 60_000, true)), List.of("1", "1"));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        // Both missing for a second: only the first of the group.
        assertFalse(turn(m, in, q, buffs(0, 0.2, 0.2)).contains(KeyCode.F3));
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_5), turn(m, in, q, buffs(1_000, 0.2, 0.2)));
        // Frenzy not showing yet: Outrage is not pressed meanwhile.
        assertFalse(turn(m, in, q, buffs(1_500, 0.2, 0.2)).contains(KeyCode.DIGIT_6));
        // Frenzy showing: Outrage stays off even though its icon is missing.
        assertFalse(turn(m, in, q, buffs(3_000, 0.9, 0.2)).contains(KeyCode.DIGIT_6));
        // Outrage showing (e.g. cast by hand): Frenzy is not pressed either.
        assertFalse(turn(m, in, q, buffs(5_000, 0.2, 0.9)).contains(KeyCode.DIGIT_5));
        // Both gone again: Frenzy first.
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_5), turn(m, in, q, buffs(7_000, 0.2, 0.2)));
    }

    @Test
    void buffDetectionAndToggleKeySurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        WarriorConfig w = buffWarrior(List.of(new SkillSlot("Frenzy", "F3", "DIGIT_5", 60_000, true),
                new SkillSlot("Outrage", "F3", "DIGIT_6", 60_000, false)), List.of("1", "1")).withToggleKey("X1");
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(w), file);
        assertEquals(w, ProfileConfig.load(file).warrior());
        // Groups follow the buff list: a removed buff takes its group with it, a new one gets none.
        WarriorConfig one = w.withBuffs(List.of(w.buffs().get(0)));
        assertEquals(List.of("1"), one.detect().groups());
        assertEquals(List.of("1", ""), one.withBuffs(w.buffs()).detect().groups());
    }
    private static WarriorConfig cancel(boolean read, int r, boolean rWait) {
        return spam(false, 100, 150, 0).withCombo(combo(List.of(), false, 100, 450, read))
                .withCancel(new ProfileConfig.AnimCancel(true, 60, r, 40, 850, rWait));
    }

    @Test
    void animationCancelIsSkillThenDelayThenR() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig w = cancel(false, 2, false);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        // "3RR": skill, 60 ms, R, 40 ms, R.
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.R, KeyCode.R), turn(m, in, q, snap(0)));
        assertEquals(List.of(60L, 40L), waits);
        assertEquals(new ProfileConfig.AnimCancel(true, 60, 2, 40, 850, false), w.cancel());
    }

    @Test
    void withoutIconTheNextSkillWaitsForTheCycleTime() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = cancel(false, 1, false);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(0)));
        assertEquals(List.of(), turn(m, in, q, snap(400)));
        assertEquals(List.of(), turn(m, in, q, snap(849)));
        assertEquals(List.of(KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(850)));
    }

    @Test
    void withTheIconReadTheSkillGoesAsSoonAsItIsBrightAgain() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = cancel(true, 1, true);
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertTrue(turn(m, in, q, icons(0, Map.of("DIGIT_3", 0.97))).contains(KeyCode.DIGIT_3));
        // Still bright right after the press: not trusted yet; R while waiting.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(100, Map.of("DIGIT_3", 0.97))));
        // Dark: wait (R).
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(400, Map.of("DIGIT_3", 0.20))));
        // Bright again before the 850 ms fallback: pressed now.
        assertEquals(List.of(KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, icons(600, Map.of("DIGIT_3", 0.97))));
        // Dark for too long (3 cycles): pressed anyway.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(2_000, Map.of("DIGIT_3", 0.20))));
        assertTrue(turn(m, in, q, icons(3_150, Map.of("DIGIT_3", 0.20))).contains(KeyCode.DIGIT_3));
    }

    @Test
    void yereVurAndBuffsStillWorkInAnimationCancel() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = cancel(false, 1, false).withBuffs(
                List.of(new SkillSlot("Gain", "F3", "DIGIT_2", 600_000, true)));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_2), turn(m, in, q, snap(0)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(500)));
        m.requestSequence();
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0, KeyCode.DIGIT_9), turn(m, in, q, snap(900)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(1_400)));
    }

    @Test
    void animationCancelSettingsSurviveSaveAndLoadAndAreClamped(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        WarriorConfig w = cancel(true, 2, true).withCancel(new ProfileConfig.AnimCancel(true, 90, 2, 30, 900, true));
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(w), file);
        assertEquals(w, ProfileConfig.load(file).warrior());
        ProfileConfig.AnimCancel c = new ProfileConfig.AnimCancel(true, 9_999, 0, -1, 10, false);
        assertEquals(500, c.skillToRMs());
        assertEquals(1, c.rCount());
        assertEquals(0, c.rGapMs());
        assertEquals(200, c.cycleMs());
        ProfileConfig.AnimCancel d = ProfileConfig.defaultWarriorConfig().cancel();
        assertFalse(d.on());
        assertEquals(new ProfileConfig.AnimCancel(false, 60, 1, 40, 850, false), d);
    }

    private static final SkillSlot A = new SkillSlot("A", "F1", "DIGIT_1", 3_100, true);
    private static final SkillSlot B = new SkillSlot("B", "F1", "DIGIT_2", 3_100, true);
    private static final SkillSlot C = new SkillSlot("C", "F2", "DIGIT_3", 3_100, true);

    private static WarriorConfig order(boolean read, boolean skip, boolean rWait, List<SkillSlot> skills) {
        return spam(false, 100, 150, 0).withCombo(combo(List.of(), false, 100, 450, read))
                .withCancel(new ProfileConfig.AnimCancel(false, 60, 1, 40, 850, false))
                .withOrder(new ProfileConfig.OrderCombo(true, skills, skip, rWait, 150));
    }

    @Test
    void orderedComboPressesTheSkillsInTurnEachFollowedByR() {
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig w = order(false, false, false,
                List.of(A, new SkillSlot("off", "F1", "DIGIT_5", 3_100, false), B, C));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(0)));
        assertEquals(List.of(60L), waits); // Skill→R gecikmesi
        assertEquals(List.of(KeyCode.DIGIT_2, KeyCode.R), turn(m, in, q, snap(100)));
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_3, KeyCode.R), turn(m, in, q, snap(200)));
        // All three cooling down (3.1 s without icon reading), "Beklerken R vur" off: nothing.
        assertEquals(List.of(), turn(m, in, q, snap(300)));
        assertEquals(List.of(), turn(m, in, q, snap(3_099)));
        // Back to the first one, then the second.
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(3_100)));
        assertEquals(List.of(KeyCode.DIGIT_2, KeyCode.R), turn(m, in, q, snap(3_200)));
    }

    @Test
    void orderedComboWaitsForTheNextSkillHittingRUnlessSkipIsOn() {
        SkillSlot fast = new SkillSlot("B", "F1", "DIGIT_2", 500, true);
        RecordingInput in = new RecordingInput();
        List<Long> waits = new ArrayList<>();
        WarriorConfig wait = order(false, false, true, List.of(A, fast));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> wait, 10, waits::add);
        ActionQueue q = new ActionQueue(8);
        turn(m, in, q, snap(0));
        assertEquals(List.of(KeyCode.DIGIT_2, KeyCode.R), turn(m, in, q, snap(100)));
        // A is next and not ready: R (every 150 ms), B is not pressed out of turn.
        waits.clear();
        assertEquals(List.of(KeyCode.R), turn(m, in, q, snap(700)));
        assertEquals(List.of(150L), waits);
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(3_100)));

        WarriorConfig skip = order(false, true, true, List.of(A, fast));
        WarriorComboModule s = new WarriorComboModule(in, WarriorComboTest::farm, () -> skip, 10, ms -> { });
        turn(s, in, q, snap(0));
        turn(s, in, q, snap(100));
        // "Hazır değilse atla": A is not ready, the next ready one in order (B) goes instead.
        assertEquals(List.of(KeyCode.DIGIT_2, KeyCode.R), turn(s, in, q, snap(700)));
        assertEquals(List.of(KeyCode.R), turn(s, in, q, snap(800)));
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(s, in, q, snap(3_100)));
    }

    @Test
    void orderedComboTrustsTheIconOnlyAfterSeeingItDarkenThenPressesADroppedSkillOnceMore() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = order(true, false, true, List.of(A));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        Map<String, Double> bright = Map.of("DIGIT_1", 0.97);
        Map<String, Double> dark = Map.of("DIGIT_1", 0.20);
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, icons(0, bright)));
        // Not trusted yet: still bright after the press is NOT a dropped key (no second press), R while waiting.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(350, bright)));
        // Dark after the press (seen), then bright before the CD: the timer decides while the icon is learned.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(700, dark)));
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(1_400, bright)));
        // Three presses that each darkened the icon: from the fourth press on the icon is trusted.
        long t = 3_100;
        for (int i = 0; i < 3; i++, t += 3_100) {
            assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, icons(t, bright)));
            turn(m, in, q, icons(t + 400, dark));
        }
        // Still bright 300 ms after the press: the game did not take it, pressed once more.
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, icons(t, bright)));
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, icons(t + 350, bright)));
        // Not a third time right away: R while waiting.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(t + 700, bright)));
        // Dark: cooling down.
        assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(t + 1_100, dark)));
        // Bright again long before the 3.1 s fallback: the trusted icon decides.
        assertEquals(List.of(KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, icons(t + 1_500, bright)));
    }

    @Test
    void orderedComboIgnoresAnIconThatNeverDarkens() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = order(true, false, true, List.of(A));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        Map<String, Double> bright = Map.of("DIGIT_1", 0.97);
        for (long t = 0; t < 5 * 3_100; t += 3_100) {
            assertEquals(t == 0 ? List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R) : List.of(KeyCode.DIGIT_1, KeyCode.R),
                    turn(m, in, q, icons(t, bright)));
            // Bright all the time (the learned picture matches the cooling icon): never a second press, the
            // 3.1 s timer decides.
            assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(t + 350, bright)));
            assertEquals(List.of(KeyCode.R), turn(m, in, q, icons(t + 1_500, bright)));
        }
    }

    @Test
    void yereVurAndBuffsStillWorkInTheOrderedCombo() {
        RecordingInput in = new RecordingInput();
        WarriorConfig w = order(false, false, false, List.of(A, B)).withBuffs(
                List.of(new SkillSlot("Gain", "F3", "DIGIT_2", 600_000, true)));
        WarriorComboModule m = new WarriorComboModule(in, WarriorComboTest::farm, () -> w, 10, ms -> { });
        ActionQueue q = new ActionQueue(8);
        assertEquals(List.of(KeyCode.F3, KeyCode.DIGIT_2), turn(m, in, q, snap(0)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1, KeyCode.R), turn(m, in, q, snap(500)));
        m.requestSequence();
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0, KeyCode.DIGIT_9), turn(m, in, q, snap(600)));
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_2, KeyCode.R), turn(m, in, q, snap(700)));
    }

    @Test
    void orderedComboIsTheDefaultAndItsSettingsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        ProfileConfig.OrderCombo d = ProfileConfig.defaultWarriorConfig().order();
        assertTrue(d.on());
        assertEquals(List.of("DIGIT_1", "DIGIT_2", "DIGIT_3"), d.skills().stream().map(SkillSlot::slotKey).toList());
        assertTrue(d.skills().stream().allMatch(x -> x.barKey().equals("F1") && x.cooldownMs() == 3_100
                && x.enabled()));
        assertFalse(d.skipNotReady());
        assertTrue(d.rWhileWaiting());
        assertEquals(150, d.rMs());

        Path file = dir.resolve("profile.properties");
        WarriorConfig w = order(true, true, false, List.of(C, A));
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(w), file);
        assertEquals(w, ProfileConfig.load(file).warrior());

        // A profile saved before the mode existed starts in it, unless "Animasyon iptal" was picked.
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(spam(false, 1, 10, 0)), file);
        dropOrderKeys(file);
        WarriorConfig old = ProfileConfig.load(file).warrior();
        assertTrue(old.order().on());
        assertEquals(1, old.spamSkillMs()); // the rest is kept
        ProfileConfig.save(ProfileConfig.defaultProfile().withWarrior(cancel(false, 2, false)), file);
        dropOrderKeys(file);
        assertFalse(ProfileConfig.load(file).warrior().order().on());
    }

    private static void dropOrderKeys(Path file) throws Exception {
        java.util.Properties p = new java.util.Properties();
        try (var r = java.nio.file.Files.newInputStream(file)) {
            p.load(r);
        }
        p.stringPropertyNames().stream().filter(k -> k.startsWith("warrior.order.")).forEach(p::remove);
        try (var wr = java.nio.file.Files.newOutputStream(file)) {
            p.store(wr, null);
        }
    }
}
