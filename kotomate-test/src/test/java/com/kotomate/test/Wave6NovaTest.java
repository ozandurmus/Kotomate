package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.KeyTiming;
import com.kotomate.modules.MageFarmComboModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Wave6NovaTest {

    private static final class Rec implements InputProvider {
        final List<String> log = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            log.add("press:" + key);
        }

        @Override
        public void releaseKey(KeyCode key) {
            log.add("release:" + key);
        }

        @Override
        public void moveMouse(int x, int y) {
            log.add("move:" + x + "," + y);
        }

        @Override
        public void pressLeftMouse() {
            log.add("down");
        }

        @Override
        public void releaseLeftMouse() {
            log.add("up");
        }

        @Override
        public void leftClick(int x, int y) {
            log.add("click:" + x + "," + y);
        }
    }

    private static Snapshot snap(long ts) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", 1.0), null, null, 0);
    }

    @Test
    void humanizedLeftClickOrdersEventsAndSleepsInRange() {
        Rec rec = new Rec();
        List<Long> sleeps = new ArrayList<>();
        HumanizedInputProvider h = new HumanizedInputProvider(rec, KeyTiming.DEFAULT, new Random(1), ms -> {
            rec.log.add("sleep");
            sleeps.add(ms);
        });
        h.leftClick(5, 6);
        assertEquals(List.of("move:5,6", "down", "sleep", "up"), rec.log);
        assertTrue(sleeps.get(0) >= 40 && sleeps.get(0) <= 90);
    }

    @Test
    void humanizedLeftClickReleasesOnInterrupt() {
        Rec rec = new Rec();
        HumanizedInputProvider h = new HumanizedInputProvider(rec, KeyTiming.DEFAULT, new Random(1), ms -> {
            throw new InterruptedException();
        });
        h.leftClick(1, 2);
        assertEquals(List.of("move:1,2", "down", "up"), rec.log);
        assertTrue(Thread.interrupted());
    }

    @Test
    void defaultLeftClickComposesMovePressRelease() {
        List<String> log = new ArrayList<>();
        InputProvider p = new InputProvider() {
            public void pressKey(KeyCode k) {
            }

            public void releaseKey(KeyCode k) {
            }

            public void moveMouse(int x, int y) {
                log.add("move");
            }

            public void pressLeftMouse() {
                log.add("down");
            }

            public void releaseLeftMouse() {
                log.add("up");
            }
        };
        p.leftClick(1, 1);
        assertEquals(List.of("move", "down", "up"), log);
    }

    @Test
    void profileRoundtripKeepsNovaFields(@TempDir Path dir) throws Exception {
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        assertTrue(d.farm().skills().get(0).areaSkill());
        assertTrue(d.farm().skills().get(1).areaSkill());
        assertFalse(d.farm().skills().get(2).areaSkill());
        FarmConfig f = d.farm();
        FarmConfig nf = new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                f.requireTargetMatch(), f.targetRegion(), f.skills(), f.mobs(),
                List.of(new Point2D(100, 200), new Point2D(300, 400)), true);
        ProfileConfig.Profile p = new ProfileConfig.Profile(d.mainSkillBar(), d.hpBar(), d.mpBar(), d.hpPot(),
                d.mpPot(), d.critGuardEnabled(), d.critThreshold(), d.critAction(), nf);
        Path file = dir.resolve("p.properties");
        ProfileConfig.save(p, file);
        FarmConfig lf = ProfileConfig.load(file).farm();
        assertEquals(nf.novaPoints(), lf.novaPoints());
        assertTrue(lf.novaSwCancel());
        assertEquals(nf.skills(), lf.skills());
    }

    @Test
    void novaRoundRobinClickAndSwCancel() {
        Rec rec = new Rec();
        List<SkillSlot> skills = List.of(
                new SkillSlot("Super Nova", "F1", "DIGIT_3", 0, true, true),
                new SkillSlot("18 Tekli", "F1", "DIGIT_1", 0, false, false));
        FarmConfig cfg = new FarmConfig(true, false, 300, 0, false, null, skills, List.of(),
                List.of(new Point2D(1, 2), new Point2D(3, 4)), true);
        MageFarmComboModule m = new MageFarmComboModule(rec, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);
        for (long t = 1000; t <= 2000; t += 1000) {
            m.evaluate(snap(t), q);
            Action a = q.poll();
            assertNotNull(a);
            a.action().run();
        }
        List<String> clicks = rec.log.stream().filter(s -> s.startsWith("click:")).toList();
        assertEquals(List.of("click:1,2", "click:3,4"), clicks);
        assertTrue(rec.log.contains("press:S") && rec.log.contains("press:W"));
        assertTrue(rec.log.indexOf("press:S") > rec.log.indexOf("click:1,2"));
    }

    @Test
    void nonAreaSkillDoesNotClick() {
        Rec rec = new Rec();
        FarmConfig cfg = new FarmConfig(true, false, 300, 0, false, null,
                List.of(new SkillSlot("18 Tekli", "F1", "DIGIT_1", 0, true, false)), List.of(),
                List.of(new Point2D(1, 2)), true);
        MageFarmComboModule m = new MageFarmComboModule(rec, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(1000), q);
        q.poll().action().run();
        assertTrue(rec.log.stream().noneMatch(s -> s.startsWith("click:")));
        assertFalse(rec.log.contains("press:S"));
    }
}
