package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.MageFarmModule;
import com.kotomate.modules.PotionModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ModulesTest {
    private static final class RecordingInput implements InputProvider {
        final List<String> events = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            events.add("press:" + key);
        }

        @Override
        public void releaseKey(KeyCode key) {
            events.add("release:" + key);
        }
    }

    private RecordingInput input;
    private ActionQueue queue;

    @BeforeEach
    void setUp() {
        input = new RecordingInput();
        queue = new ActionQueue(10);
    }

    private static Snapshot snap(long ts, double bar, String template) {
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, bar, null, template, 0);
    }

    private void drain() {
        Action a;
        while ((a = queue.poll()) != null) a.action().run();
    }

    @Test
    void potionTriggersBelowThreshold() {
        PotionModule m = new PotionModule(input, 0.5, KeyCode.F1, 1000);
        m.evaluate(snap(0, 0.3, null), queue);
        drain();
        assertEquals(List.of("press:F1", "release:F1"), input.events);
    }

    @Test
    void potionSkipsAtOrAboveThreshold() {
        PotionModule m = new PotionModule(input, 0.5, KeyCode.F1, 1000);
        m.evaluate(snap(0, 0.5, null), queue);
        m.evaluate(snap(5000, 0.9, null), queue);
        assertTrue(queue.isEmpty());
    }

    @Test
    void potionRespectsDebounce() {
        PotionModule m = new PotionModule(input, 0.5, KeyCode.F1, 1000);
        m.evaluate(snap(0, 0.1, null), queue);
        drain();
        m.evaluate(snap(500, 0.1, null), queue);
        assertTrue(queue.isEmpty());
        m.evaluate(snap(1000, 0.1, null), queue);
        assertEquals(1, queue.size());
    }

    @Test
    void mageFarmTriggersOnMatchingTemplate() {
        MageFarmModule m = new MageFarmModule(input, "farm", KeyCode.F2, 1000);
        m.evaluate(snap(0, 1.0, "farm"), queue);
        drain();
        assertEquals(List.of("press:F2", "release:F2"), input.events);
    }

    @Test
    void mageFarmSkipsNullOrOtherTemplate() {
        MageFarmModule m = new MageFarmModule(input, "farm", KeyCode.F2, 1000);
        m.evaluate(snap(0, 1.0, null), queue);
        m.evaluate(snap(0, 1.0, "other"), queue);
        assertTrue(queue.isEmpty());
    }

    @Test
    void mageFarmRespectsDebounce() {
        MageFarmModule m = new MageFarmModule(input, "farm", KeyCode.F2, 1000);
        m.evaluate(snap(0, 1.0, "farm"), queue);
        drain();
        m.evaluate(snap(999, 1.0, "farm"), queue);
        assertTrue(queue.isEmpty());
        m.evaluate(snap(1000, 1.0, "farm"), queue);
        assertEquals(1, queue.size());
    }
}
