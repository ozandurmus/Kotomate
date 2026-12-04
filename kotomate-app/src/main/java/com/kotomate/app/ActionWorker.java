package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;

import java.util.concurrent.TimeoutException;

/**
 * ActionWorker: sanal iş parçacığında çalışan eylem tüketici.
 * ActionQueue'dan eylemleri alır, sırayla gerçekleştirir, FSM durumunu günceller.
 */
public final class ActionWorker {

    private final FSM fsm;
    private final ActionQueue actionQueue;
    private volatile boolean running;
    private volatile Thread thread;

    public ActionWorker(FSM fsm, ActionQueue actionQueue) {
        if (fsm == null) throw new IllegalArgumentException("fsm null olamaz");
        if (actionQueue == null) throw new IllegalArgumentException("actionQueue null olamaz");
        this.fsm = fsm;
        this.actionQueue = actionQueue;
    }

    /** Döngüyü başlatır — sanal iş parçacığında çalışır. */
    public void start() {
        if (thread != null && thread.isAlive()) return;
        running = true;
        thread = Thread.ofVirtual().name("ActionWorker").start(this::run);
    }

    /** Döngüyü durdurur. */
    public void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(3000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void run() {
        Log.info(ActionWorker.class, "ActionWorker başlatıldı");
        while (running) {
            try {
                Action action = actionQueue.poll(100);
                if (action == null) continue;

                // Duraklatılmış veya durdurulmuş iken eylem çalıştırma
                FSMState state = fsm.current();
                if (state == FSMState.PAUSED || state == FSMState.IDLE) continue;

                // FSM: ACTING'e geç
                fsm.transition(new Event.ActionQueued(action.id()));

                // Eylemi gerçekleştir
                action.action().run();

                // FSM: MONITORING'e dön
                fsm.transition(new Event.ActionCompleted(action.id()));

            } catch (Exception e) {
                Log.error(ActionWorker.class, "ActionWorker hata: " + e.getMessage(), e);
            }
        }
        Log.info(ActionWorker.class, "ActionWorker durdu");
    }

    public boolean isAlive() {
        return thread != null && thread.isAlive();
    }
}
