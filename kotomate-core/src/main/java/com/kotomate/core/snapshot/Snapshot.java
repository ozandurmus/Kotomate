package com.kotomate.core.snapshot;

import com.kotomate.core.fsm.FSMState;

public record Snapshot(long timestampMs, int frameIndex, int width, int height, FSMState state,
                       double barFillRatio, String lastAnchor, String lastTemplate, int queuedActions) {

    public Snapshot {
        if (timestampMs < 0) throw new IllegalArgumentException("timestampMs must be >= 0");
        if (frameIndex < 0) throw new IllegalArgumentException("frameIndex must be >= 0");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions must be > 0");
        if (state == null) throw new IllegalArgumentException("state must not be null");
        if (barFillRatio < 0.0 || barFillRatio > 1.0) throw new IllegalArgumentException("barFillRatio must be in [0,1]");
        if (queuedActions < 0) throw new IllegalArgumentException("queuedActions must be >= 0");
    }

    public static Snapshot empty(FSMState state) {
        return new Snapshot(0L, 0, 1, 1, state, 1.0, null, null, 0);
    }
}
