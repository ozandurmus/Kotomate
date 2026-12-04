package com.kotomate.core.action;

import java.util.PriorityQueue;

public final class ActionQueue {
    private final int maxSize;
    private final PriorityQueue<Action> queue = new PriorityQueue<>(
            (a, b) -> {
                int byPriority = Integer.compare(b.priority(), a.priority());
                return byPriority != 0 ? byPriority : a.id().compareTo(b.id());
            });

    public ActionQueue(int maxSize) {
        if (maxSize <= 0) throw new IllegalArgumentException("maxSize must be > 0");
        this.maxSize = maxSize;
    }

    public synchronized boolean offer(Action action) {
        if (action == null) throw new IllegalArgumentException("action must not be null");
        queue.removeIf(a -> a.id().equals(action.id()));
        if (queue.size() >= maxSize) return false;
        queue.add(action);
        notifyAll();
        return true;
    }

    public synchronized Action poll() {
        return queue.poll();
    }

    public synchronized Action poll(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (queue.isEmpty()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            wait(remaining);
        }
        return queue.poll();
    }

    public synchronized boolean removeById(String id) {
        boolean removed = queue.removeIf(a -> a.id().equals(id));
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
        return queue.stream().anyMatch(a -> a.id().equals(id));
    }

    public synchronized boolean isEmpty() {
        return queue.isEmpty();
    }

    @Override
    public synchronized String toString() {
        return "ActionQueue{size=" + queue.size() + ", maxSize=" + maxSize + "}";
    }
}
