package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.Debouncer;

public final class PotionModule implements AutomationModule {
    private final InputProvider input;
    private final String barName;
    private final double lowThreshold;
    private final KeyCode potionKey;
    private final KeyCode barKey;
    private final KeyCode mainBarKey;
    private final boolean returnToMainBar;
    private final Debouncer debouncer;
    private final int priority;

    public PotionModule(InputProvider input, double lowThreshold, KeyCode potionKey, long debounceMs) {
        this(input, lowThreshold, potionKey, debounceMs, 20);
    }

    public PotionModule(InputProvider input, double lowThreshold, KeyCode potionKey, long debounceMs, int priority) {
        this(input, "hp", lowThreshold, potionKey, debounceMs, priority);
    }

    public PotionModule(InputProvider input, String barName, double lowThreshold, KeyCode potionKey,
                        long debounceMs, int priority) {
        this(input, barName, lowThreshold, null, potionKey, null, false, debounceMs, priority);
    }

    public PotionModule(InputProvider input, String barName, double lowThreshold,
                        KeyCode barKey, KeyCode potionKey, KeyCode mainBarKey,
                        boolean returnToMainBar, long debounceMs, int priority) {
        if (barName == null || barName.isBlank()) throw new IllegalArgumentException("barName must not be blank");
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (lowThreshold < 0.0 || lowThreshold > 1.0) throw new IllegalArgumentException("lowThreshold must be in [0,1]");
        if (potionKey == null) throw new IllegalArgumentException("potionKey must not be null");
        this.input = input;
        this.barName = barName;
        this.lowThreshold = lowThreshold;
        this.potionKey = potionKey;
        this.barKey = barKey;
        this.mainBarKey = mainBarKey;
        this.returnToMainBar = returnToMainBar;
        this.debouncer = new Debouncer(debounceMs);
        this.priority = priority;
    }

    public String barName() {
        return barName;
    }

    @Override
    public String name() {
        return "PotionModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        double ratio = snapshot.bar(barName).orElse(1.0);
        if (ratio >= lowThreshold) return;
        if (!debouncer.trigger("potion", snapshot.timestampMs())) return;
        queue.offer(new Action("potion-" + barName + "-" + potionKey, priority, () -> {
            boolean switchBar = barKey != null && mainBarKey != null && !barKey.equals(mainBarKey);
            if (switchBar) input.tap(barKey);
            input.tap(potionKey);
            if (switchBar && returnToMainBar) input.tap(mainBarKey);
        }));
    }
}
