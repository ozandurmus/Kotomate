package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.Debouncer;

public final class PotionModule implements AutomationModule {
    private final InputProvider input;
    private final double lowThreshold;
    private final KeyCode potionKey;
    private final Debouncer debouncer;
    private final int priority;

    public PotionModule(InputProvider input, double lowThreshold, KeyCode potionKey, long debounceMs) {
        this(input, lowThreshold, potionKey, debounceMs, 20);
    }

    public PotionModule(InputProvider input, double lowThreshold, KeyCode potionKey, long debounceMs, int priority) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (lowThreshold < 0.0 || lowThreshold > 1.0) throw new IllegalArgumentException("lowThreshold must be in [0,1]");
        if (potionKey == null) throw new IllegalArgumentException("potionKey must not be null");
        this.input = input;
        this.lowThreshold = lowThreshold;
        this.potionKey = potionKey;
        this.debouncer = new Debouncer(debounceMs);
        this.priority = priority;
    }

    @Override
    public String name() {
        return "PotionModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        if (snapshot.barFillRatio() >= lowThreshold) return;
        if (!debouncer.trigger("potion", snapshot.timestampMs())) return;
        queue.offer(new Action("potion-" + potionKey, priority, () -> input.tap(potionKey)));
    }
}
