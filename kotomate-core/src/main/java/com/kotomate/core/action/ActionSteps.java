package com.kotomate.core.action;

import java.util.function.LongConsumer;

/**
 * Helper for multi-step actions (VIP dump, item swap) that run on the action worker thread. Every
 * {@link #pause(long)} is a safe point: it aborts the action when the worker thread was interrupted (F12 / stop)
 * and first runs any queued action with a higher priority (e.g. an HP potion), so a long sequence never blocks
 * urgent input.
 */
public final class ActionSteps {
    private final LongConsumer sleeper;
    private final ActionQueue queue;
    private final int priority;

    /**
     * @param sleeper  waits the given milliseconds (restores the interrupt flag when interrupted)
     * @param queue    queue to pull urgent actions from; null disables yielding
     * @param priority priority of the running action; only strictly higher ones are run in between
     */
    public ActionSteps(LongConsumer sleeper, ActionQueue queue, int priority) {
        if (sleeper == null) throw new IllegalArgumentException("sleeper must not be null");
        this.sleeper = sleeper;
        this.queue = queue;
        this.priority = priority;
    }

    /** Waits, then aborts if interrupted, then runs pending higher-priority actions. */
    public void pause(long ms) {
        if (ms > 0) sleeper.accept(ms);
        checkpoint();
    }

    /** Aborts if interrupted, then runs pending higher-priority actions. */
    public void checkpoint() {
        abortIfInterrupted();
        if (queue == null) return;
        Action urgent;
        while ((urgent = queue.pollAbove(priority)) != null) {
            urgent.action().run();
            abortIfInterrupted();
        }
    }

    public static void abortIfInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new ActionAborted();
    }

    /** Thrown inside an action to stop it at a safe point; the action worker treats it as a normal stop. */
    public static final class ActionAborted extends RuntimeException {
        public ActionAborted() {
            super("action aborted", null, false, false);
        }
    }
}
