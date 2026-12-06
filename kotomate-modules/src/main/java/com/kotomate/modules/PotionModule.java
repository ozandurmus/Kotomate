package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.function.Predicate;

public final class PotionModule implements AutomationModule {
    private final InputProvider input;
    private final String barName;
    private final double lowThreshold;
    private final KeyCode potionKey;
    private final KeyCode barKey;
    private final KeyCode mainBarKey;
    private final boolean returnToMainBar;
    private final long debounceMs;
    private Long lastOfferMs;
    private final int priority;
    private final String id;
    private final Predicate<Snapshot> allow;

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
        this(input, barName, lowThreshold, barKey, potionKey, mainBarKey, returnToMainBar, debounceMs, priority,
                null, null);
    }

    /**
     * @param id    action id suffix (default: bar name), e.g. "minor" so a Minör and an HP pot do not collide
     * @param allow extra condition on the snapshot (e.g. Minör only while MP is high enough); null = always
     */
    public PotionModule(InputProvider input, String barName, double lowThreshold,
                        KeyCode barKey, KeyCode potionKey, KeyCode mainBarKey,
                        boolean returnToMainBar, long debounceMs, int priority, String id,
                        Predicate<Snapshot> allow) {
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
        if (debounceMs <= 0) throw new IllegalArgumentException("debounceMs must be > 0");
        this.debounceMs = debounceMs;
        this.priority = priority;
        this.id = id != null && !id.isBlank() ? id : barName;
        this.allow = allow != null ? allow : snap -> true;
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
        if (ratio >= lowThreshold || !allow.test(snapshot)) return;
        long now = snapshot.timestampMs();
        if (lastOfferMs != null && now - lastOfferMs < debounceMs) return;
        boolean queued = queue.offer(new Action("potion-" + id + "-" + potionKey, priority, () -> {
            // Always select the pot's bar: another module may have left a different bar active.
            if (barKey != null) input.tap(barKey);
            input.tap(potionKey);
            if (barKey != null && mainBarKey != null && !barKey.equals(mainBarKey) && returnToMainBar) {
                input.tap(mainBarKey);
            }
        }));
        // Start the cooldown only when the pot was really queued, so a full queue does not eat it.
        if (queued) lastOfferMs = now;
    }
}
