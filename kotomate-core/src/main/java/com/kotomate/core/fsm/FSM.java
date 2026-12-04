package com.kotomate.core.fsm;

import com.kotomate.core.event.Event;

public final class FSM {
    private FSMState state = FSMState.IDLE;

    public synchronized FSMState current() {
        return state;
    }

    public synchronized FSMState transition(Event event) {
        FSMState next = switch (event) {
            case Event.RunRequested ignored -> FSMState.MONITORING;
            case Event.PauseRequested ignored -> state == FSMState.IDLE ? FSMState.IDLE : FSMState.PAUSED;
            case Event.ResumeRequested ignored -> state == FSMState.PAUSED ? FSMState.MONITORING : state;
            case Event.FrameCaptured ignored ->
                    state == FSMState.IDLE ? FSMState.MONITORING
                            : state == FSMState.PAUSED ? FSMState.PAUSED
                            : state;
            case Event.ActionQueued ignored -> state == FSMState.PAUSED ? FSMState.PAUSED : FSMState.ACTING;
            case Event.ActionCompleted ignored -> state == FSMState.ACTING ? FSMState.MONITORING : state;
            case Event.AnchorHit ignored -> state == FSMState.IDLE ? FSMState.MONITORING : state;
            case Event.TemplateHit ignored -> state == FSMState.IDLE ? FSMState.MONITORING : state;
            case Event.BarRead ignored -> state == FSMState.IDLE ? FSMState.MONITORING : state;
        };
        state = next;
        return state;
    }

    public synchronized void reset() {
        state = FSMState.IDLE;
    }
}
