package com.kotomate.test;

import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FSMTest {
    private FSM fsm;

    @BeforeEach
    void setUp() {
        fsm = new FSM();
    }

    @Nested
    @DisplayName("InitialState")
    class InitialState {
        @Test
        @DisplayName("default state is IDLE")
        void testInitialState() {
            assertEquals(FSMState.IDLE, fsm.current());
        }
    }

    @Nested
    @DisplayName("Transitions")
    class Transitions {
        @Test
        @DisplayName("RunRequested -> MONITORING")
        void testRunRequested() {
            FSMState state = fsm.transition(new Event.RunRequested());
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("PauseRequested from MONITORING -> PAUSED")
        void testPauseRequested() {
            fsm.transition(new Event.RunRequested());
            FSMState state = fsm.transition(new Event.PauseRequested());
            assertEquals(FSMState.PAUSED, state);
        }

        @Test
        @DisplayName("PauseRequested from IDLE stays IDLE")
        void testPauseFromIdle() {
            FSMState state = fsm.transition(new Event.PauseRequested());
            assertEquals(FSMState.IDLE, state);
        }

        @Test
        @DisplayName("ResumeRequested from PAUSED -> MONITORING")
        void testResumeFromPaused() {
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.PauseRequested());
            FSMState state = fsm.transition(new Event.ResumeRequested());
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("FrameCaptured from IDLE -> MONITORING")
        void testFrameCaptureStarts() {
            FSMState state = fsm.transition(new Event.FrameCaptured(0, 1920, 1080, 0L));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("FrameCaptured from PAUSED stays PAUSED")
        void testFrameCapturePaused() {
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.PauseRequested());
            FSMState state = fsm.transition(new Event.FrameCaptured(0, 1920, 1080, 0L));
            assertEquals(FSMState.PAUSED, state);
        }

        @Test
        @DisplayName("FrameCaptured from MONITORING stays MONITORING")
        void testFrameCaptureMonitoring() {
            fsm.transition(new Event.RunRequested());
            FSMState state = fsm.transition(new Event.FrameCaptured(0, 1920, 1080, 0L));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("ActionQueued -> ACTING")
        void testActionQueued() {
            fsm.transition(new Event.RunRequested());
            FSMState state = fsm.transition(new Event.ActionQueued("test-action"));
            assertEquals(FSMState.ACTING, state);
        }

        @Test
        @DisplayName("ActionCompleted from ACTING -> MONITORING")
        void testActionCompleted() {
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.ActionQueued("test"));
            FSMState state = fsm.transition(new Event.ActionCompleted("test"));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("AnchorHit from IDLE -> MONITORING")
        void testAnchorHit() {
            FSMState state = fsm.transition(new Event.AnchorHit("test", 100, 200, 50, 50));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("TemplateHit from IDLE -> MONITORING")
        void testTemplateHit() {
            FSMState state = fsm.transition(new Event.TemplateHit("test", 100, 200, 50, 50, 0.9));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("BarRead from IDLE -> MONITORING")
        void testBarRead() {
            FSMState state = fsm.transition(new Event.BarRead(0.5));
            assertEquals(FSMState.MONITORING, state);
        }

        @Test
        @DisplayName("reset returns to IDLE")
        void testReset() {
            fsm.transition(new Event.RunRequested());
            fsm.reset();
            assertEquals(FSMState.IDLE, fsm.current());
        }
    }

    @Nested
    @DisplayName("PausedInvariant")
    class PausedInvariant {
        @Test
        @DisplayName("ActionQueued in PAUSED stays PAUSED")
        void testActionQueuedWhilePaused() {
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.PauseRequested());
            assertEquals(FSMState.PAUSED, fsm.transition(new Event.ActionQueued("a")));
            assertEquals(FSMState.PAUSED, fsm.current());
        }

        @Test
        @DisplayName("ResumeRequested after ActionQueued in PAUSED -> MONITORING")
        void testResumeAfterActionQueuedWhilePaused() {
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.PauseRequested());
            fsm.transition(new Event.ActionQueued("a"));
            assertEquals(FSMState.MONITORING, fsm.transition(new Event.ResumeRequested()));
        }
    }
}
