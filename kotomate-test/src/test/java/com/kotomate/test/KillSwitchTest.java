package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.core.action.Action;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class KillSwitchTest {
    private static final InputProvider NO_INPUT = new InputProvider() {
        @Override
        public void pressKey(KeyCode key) {
        }

        @Override
        public void releaseKey(KeyCode key) {
        }
    };

    @Test
    void f11StopsEverythingAndTheSecondPressBringsItBack() {
        Map<KeyCode, Runnable> keys = new HashMap<>();
        HotkeyListener listener = new HotkeyListener() {
            @Override
            public void register(KeyCode key, Runnable callback) {
                keys.put(key, callback);
            }

            @Override
            public void close() {
            }
        };
        AppContext ctx = new AppContext(NO_INPUT, listener, new MockCaptureSource(8, 8, new byte[8 * 8 * 3]));
        Runnable kill = keys.get(KeyCode.F11);
        assertNotNull(kill, "F11 is the kill switch");
        assertEquals("F11", ctx.killKeyText());

        kill.run(); // not running: nothing to stop
        assertEquals(FSMState.IDLE, ctx.fsm().current());

        ctx.fsm().transition(new Event.RunRequested());
        ProfileConfig.Profile before = ctx.profile();
        ctx.actionQueue().offer(new Action("a", 1, () -> { }));
        kill.run();
        assertEquals(FSMState.PAUSED, ctx.fsm().current());
        assertTrue(ctx.actionQueue().isEmpty());
        assertEquals(before, ctx.profile(), "stopping switches no feature off");

        kill.run();
        assertNotEquals(FSMState.PAUSED, ctx.fsm().current());
        assertEquals(before, ctx.profile());
    }
}
