package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.Debouncer;

public final class MageFarmModule implements AutomationModule {
    private final InputProvider input;
    private final String farmTemplateName;
    private final KeyCode farmKey;
    private final Debouncer debouncer;
    private final int priority;

    public MageFarmModule(InputProvider input, String farmTemplateName, KeyCode farmKey, long debounceMs) {
        this(input, farmTemplateName, farmKey, debounceMs, 10);
    }

    public MageFarmModule(InputProvider input, String farmTemplateName, KeyCode farmKey, long debounceMs, int priority) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (farmTemplateName == null || farmTemplateName.isBlank()) throw new IllegalArgumentException("farmTemplateName must not be blank");
        if (farmKey == null) throw new IllegalArgumentException("farmKey must not be null");
        this.input = input;
        this.farmTemplateName = farmTemplateName;
        this.farmKey = farmKey;
        this.debouncer = new Debouncer(debounceMs);
        this.priority = priority;
    }

    @Override
    public String name() {
        return "MageFarmModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        String lastTemplate = snapshot.lastTemplate();
        if (lastTemplate == null || !lastTemplate.equals(farmTemplateName)) return;
        if (!debouncer.trigger("magefarm", snapshot.timestampMs())) return;
        queue.offer(new Action("magefarm-" + farmKey, priority, () -> input.tap(farmKey)));
    }
}
