package com.kotomate.modules;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.snapshot.Snapshot;

public interface AutomationModule {
    String name();

    void evaluate(Snapshot snapshot, ActionQueue queue);
}
