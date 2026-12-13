package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;

/**
 * ActionWorker: sanal iş parçacığında çalışan eylem tüketici.
 * ActionQueue'dan eylemleri alır, sırayla gerçekleştirir, FSM durumunu günceller.
 * {@link #abortCurrent()} çalışan çok adımlı eylemi bir sonraki güvenli noktada keser.
 */
public final class ActionWorker {

    private final FSM fsm;
    private final ActionQueue actionQueue;
    private volatile boolean running;
    private volatile long generation;
    private volatile boolean acting;
    private volatile String currentId;
    private volatile Thread thread;
    private volatile java.util.function.Consumer<String> onActionDone = id -> { };
    private volatile java.util.function.Consumer<String> trace = s -> { };

    public ActionWorker(FSM fsm, ActionQueue actionQueue) {
        if (fsm == null) throw new IllegalArgumentException("fsm null olamaz");
        if (actionQueue == null) throw new IllegalArgumentException("actionQueue null olamaz");
        this.fsm = fsm;
        this.actionQueue = actionQueue;
    }

    /**
     * Döngüyü başlatır — sanal iş parçacığında çalışır. A still-exiting thread from a previous stop() is
     * retired by the generation counter, so a quick stop → start never leaves the worker without a loop.
     */
    public synchronized void start() {
        if (running && thread != null && thread.isAlive()) return;
        long gen = ++generation;
        running = true;
        thread = Thread.ofVirtual().name("ActionWorker").start(() -> run(gen));
    }

    /** Döngüyü durdurur; çalışan eylemi keser. */
    public void stop() {
        Thread t;
        synchronized (this) {
            running = false;
            t = thread;
        }
        abortCurrent();
        if (t != null) {
            try { t.join(3000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Interrupts the action that is running right now (if any); it stops at its next safe point. */
    public void abortCurrent() {
        Thread t = thread;
        if (t != null && acting) t.interrupt();
    }

    /** Like {@link #abortCurrent()}, but leaves the running action alone when {@code keep} accepts its id. */
    public void abortCurrentUnless(java.util.function.Predicate<String> keep) {
        String id = currentId;
        if (id != null && keep.test(id)) return;
        abortCurrent();
    }

    /** Called with the id of every action that ran (also when it was cut short); for the session stats. */
    public void setOnActionDone(java.util.function.Consumer<String> listener) {
        onActionDone = listener != null ? listener : id -> { };
    }

    /** Told when an action starts, ends, is cut short or is skipped (session log). */
    public void setTrace(java.util.function.Consumer<String> listener) {
        trace = listener != null ? listener : s -> { };
    }

    private void trace(String text) {
        try {
            trace.accept(text);
        } catch (RuntimeException e) {
            // logging must never stop the worker
        }
    }

    /** Id of the action running right now (null when idle). */
    public String currentActionId() {
        return currentId;
    }

    private void run(long gen) {
        Log.info(ActionWorker.class, "ActionWorker başlatıldı");
        while (running && gen == generation) {
            try {
                Action action = actionQueue.poll(100);
                if (action == null) continue;

                // Mark as acting before the state check: a pause landing in between either is seen here or
                // finds acting == true and interrupts the action, so nothing runs to the end while paused.
                currentId = action.id();
                acting = true;
                FSMState state = fsm.current();
                if (state == FSMState.PAUSED || state == FSMState.IDLE) {
                    acting = false;
                    currentId = null;
                    Thread.interrupted();
                    trace("atlandı " + action.id() + " (" + state + ")");
                    continue;
                }

                fsm.transition(new Event.ActionQueued(action.id()));
                trace("başladı " + action.id());
                long t0 = System.nanoTime();
                String end = "bitti ";
                try {
                    action.action().run();
                } catch (ActionSteps.ActionAborted e) {
                    end = "kesildi ";
                    Log.info(ActionWorker.class, "eylem kesildi: " + action.id());
                } catch (RuntimeException e) {
                    end = "hata ";
                    throw e;
                } finally {
                    trace(end + action.id() + " (" + (System.nanoTime() - t0) / 1_000_000 + " ms)");
                    acting = false;
                    currentId = null;
                    Thread.interrupted(); // never leak an abort into the next action
                }
                fsm.transition(new Event.ActionCompleted(action.id()));
                try {
                    onActionDone.accept(action.id());
                } catch (RuntimeException e) {
                    Log.warn(ActionWorker.class, "eylem dinleyicisi hata: " + e.getClass().getSimpleName());
                }
            } catch (InterruptedException e) {
                // abort arrived while idle: nothing to stop, keep looping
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
