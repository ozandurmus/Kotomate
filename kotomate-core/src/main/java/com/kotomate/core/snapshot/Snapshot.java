package com.kotomate.core.snapshot;

import com.kotomate.core.fsm.FSMState;

import java.util.Map;
import java.util.OptionalDouble;

public record Snapshot(long timestampMs, int frameIndex, int width, int height, FSMState state,
                       Map<String, Double> bars, String lastAnchor, String lastTemplate, int queuedActions) {

    public Snapshot {
        if (timestampMs < 0) throw new IllegalArgumentException("timestampMs must be >= 0");
        if (frameIndex < 0) throw new IllegalArgumentException("frameIndex must be >= 0");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions must be > 0");
        if (state == null) throw new IllegalArgumentException("state must not be null");
        bars = bars == null ? Map.of() : Map.copyOf(bars);
        for (Map.Entry<String, Double> e : bars.entrySet()) {
            double v = e.getValue();
            if (v < 0.0 || v > 1.0) throw new IllegalArgumentException("bar '" + e.getKey() + "' must be in [0,1]");
        }
        if (queuedActions < 0) throw new IllegalArgumentException("queuedActions must be >= 0");
    }

    /** Backwards-compatible constructor: a single "hp" bar. */
    public Snapshot(long timestampMs, int frameIndex, int width, int height, FSMState state,
                    double barFillRatio, String lastAnchor, String lastTemplate, int queuedActions) {
        this(timestampMs, frameIndex, width, height, state, Map.of("hp", barFillRatio),
                lastAnchor, lastTemplate, queuedActions);
    }

    public OptionalDouble bar(String name) {
        Double v = bars.get(name);
        return v == null ? OptionalDouble.empty() : OptionalDouble.of(v);
    }

    public double barFillRatio() {
        return bar("hp").orElse(1.0);
    }

    public static Snapshot empty(FSMState state) {
        return new Snapshot(0L, 0, 1, 1, state, Map.of("hp", 1.0), null, null, 0);
    }
}
