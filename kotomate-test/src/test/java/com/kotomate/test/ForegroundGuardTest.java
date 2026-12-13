package com.kotomate.test;

import com.kotomate.input.ForegroundGuardInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ForegroundGuardTest {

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
        public void leftClick(int x, int y) {
            log.add("click:" + x + "," + y);
        }
    }

    @Test
    void inputGoesOutOnlyWhileGameIsInFront() {
        Rec rec = new Rec();
        AtomicReference<Boolean> front = new AtomicReference<>(Boolean.FALSE);
        List<String> notes = new ArrayList<>();
        ForegroundGuardInputProvider g = new ForegroundGuardInputProvider(rec, front::get, notes::add);

        g.pressKey(KeyCode.F1);
        g.leftClick(10, 20);
        g.releaseKey(KeyCode.F1);
        assertEquals(List.of("release:F1"), rec.log, "releases always pass so no key stays held");
        assertEquals(1, notes.size(), "blocked input is reported, but not for every key");

        front.set(Boolean.TRUE);
        g.pressKey(KeyCode.F2);
        g.leftClick(1, 2);
        assertEquals(List.of("release:F1", "press:F2", "click:1,2"), rec.log);
    }

    @Test
    void unknownFrontWindowLetsInputThroughAndSaysSoOnce() {
        Rec rec = new Rec();
        List<String> notes = new ArrayList<>();
        ForegroundGuardInputProvider g = new ForegroundGuardInputProvider(rec, () -> null, notes::add);
        g.pressKey(KeyCode.F1);
        g.pressKey(KeyCode.F2);
        assertEquals(List.of("press:F1", "press:F2"), rec.log);
        assertEquals(1, notes.size());
    }
}
