package com.kotomate.core.action;

import java.util.PriorityQueue;
import java.util.function.Predicate;

/**
 * Bounded priority queue of actions. Higher priority runs first; equal priorities run in arrival order (FIFO).
 * Offering an action whose id is already queued replaces the queued one.
 */
public final class ActionQueue {
    private record Entry(Action action, long seq) {
    }

    private final int maxSize;
    private long nextSeq;
    private final PriorityQueue<Entry> queue = new PriorityQueue<>(
            (a, b) -> {
                int byPriority = Integer.compare(b.action().priority(), a.action().priority());
                return byPriority != 0 ? byPriority : Long.compare(a.seq(), b.seq());
            });

    public ActionQueue(int maxSize) {
        if (maxSize <= 0) throw new IllegalArgumentException("maxSize must be > 0");
        this.maxSize = maxSize;
    }

    public synchronized boolean offer(Action action) {
        if (action == null) throw new IllegalArgumentException("action must not be null");
        queue.removeIf(e -> e.action().id().equals(action.id()));
        if (queue.size() >= maxSize) return false;
        queue.add(new Entry(action, nextSeq++));
        notifyAll();
        return true;
    }

    public synchronized Action poll() {
        Entry e = queue.poll();
        return e == null ? null : e.action();
    }

    public synchronized Action poll(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (queue.isEmpty()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            wait(remaining);
        }
        return queue.poll().action();
    }

    /**
     * Removes and returns the next action whose priority is strictly above {@code priority}, or null. Lets a
     * long-running action hand the input over to urgent work (e.g. an HP potion) between its own steps.
     */
    public synchronized Action pollAbove(int priority) {
        Entry head = queue.peek();
        if (head == null || head.action().priority() <= priority) return null;
        return queue.poll().action();
    }

    /** Keeps only the queued actions matching {@code keep}; returns how many were dropped. */
    public synchronized int retainIf(Predicate<Action> keep) {
        int before = queue.size();
        queue.removeIf(e -> !keep.test(e.action()));
        int dropped = before - queue.size();
        if (dropped > 0) notifyAll();
        return dropped;
    }

    public synchronized boolean removeById(String id) {
        boolean removed = queue.removeIf(e -> e.action().id().equals(id));
        if (removed) notifyAll();
        return removed;
    }

    public synchronized void clear() {
        queue.clear();
        notifyAll();
    }

    public synchronized int size() {
        return queue.size();
    }

    public synchronized boolean contains(String id) {
        return queue.stream().anyMatch(e -> e.action().id().equals(id));
    }

    public synchronized boolean isEmpty() {
        return queue.isEmpty();
    }

    @Override
    public synchronized String toString() {
        return "ActionQueue{size=" + queue.size() + ", maxSize=" + maxSize + "}";
    }
}
