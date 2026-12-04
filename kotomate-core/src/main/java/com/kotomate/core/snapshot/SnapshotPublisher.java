package com.kotomate.core.snapshot;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class SnapshotPublisher {
    private final List<Consumer<Snapshot>> listeners = new CopyOnWriteArrayList<>();
    private volatile Snapshot latest;

    public void publish(Snapshot snapshot) {
        latest = snapshot;
        for (Consumer<Snapshot> listener : listeners) {
            try {
                listener.accept(snapshot);
            } catch (RuntimeException ignored) {
            }
        }
    }

    public void subscribe(Consumer<Snapshot> listener) {
        listeners.add(listener);
        Snapshot current = latest;
        if (current != null) {
            try {
                listener.accept(current);
            } catch (RuntimeException ignored) {
            }
        }
    }

    public void unsubscribe(Consumer<Snapshot> listener) {
        listeners.remove(listener);
    }

    public Snapshot latest() {
        return latest;
    }

    public int listenerCount() {
        return listeners.size();
    }
}
