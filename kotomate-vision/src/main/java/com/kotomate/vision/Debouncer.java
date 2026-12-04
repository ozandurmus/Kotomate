package com.kotomate.vision;

import java.util.HashMap;
import java.util.Map;

public final class Debouncer {

    private final long windowMs;
    private final Map<String, Long> lastTriggerByKey = new HashMap<>();

    public Debouncer(long windowMs) {
        if (windowMs <= 0) throw new IllegalArgumentException("windowMs must be > 0");
        this.windowMs = windowMs;
    }

    public synchronized boolean trigger(long nowMs) {
        return trigger("default", nowMs);
    }

    public synchronized boolean trigger(String key, long nowMs) {
        long last = lastTriggerByKey.getOrDefault(key, Long.MIN_VALUE);
        if (nowMs - last >= windowMs) {
            lastTriggerByKey.put(key, nowMs);
            return true;
        }
        return false;
    }

    public synchronized void reset() {
        lastTriggerByKey.clear();
    }
}
