package com.kotomate.core.snapshot;

import com.kotomate.core.fsm.FSMState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SnapshotBuilder: vision analiz sonuçlarını birleştirip Snapshot oluşturur.
 * MainWorker tarafından kullanılır — her döngüde yeni bir Snapshot yapar.
 */
public final class SnapshotBuilder {

    private final long timestampMs;
    private final int frameIndex;
    private final int width;
    private final int height;
    private final Map<String, Double> bars;
    private final List<String> anchorHits;
    private final String templateHit;
    private final int queuedActions;
    private final FSMState state;

    private SnapshotBuilder(long timestampMs, int frameIndex, int width, int height,
                            Map<String, Double> bars, List<String> anchorHits,
                            String templateHit, int queuedActions, FSMState state) {
        this.timestampMs = timestampMs;
        this.frameIndex = frameIndex;
        this.width = width;
        this.height = height;
        this.bars = bars != null ? bars : new LinkedHashMap<>();
        this.anchorHits = anchorHits != null ? anchorHits : Collections.emptyList();
        this.templateHit = templateHit;
        this.queuedActions = queuedActions;
        this.state = state;
    }

    public static SnapshotBuilder frame(int frameIndex, int width, int height) {
        return new SnapshotBuilder(System.currentTimeMillis(), frameIndex, width, height,
                new LinkedHashMap<>(), null, null, 0, FSMState.IDLE);
    }

    public SnapshotBuilder bar(String name, double ratio) {
        Map<String, Double> copy = new LinkedHashMap<>(bars);
        copy.put(name, Math.max(0.0, Math.min(1.0, ratio)));
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                copy, anchorHits, templateHit, queuedActions, state);
    }

    public SnapshotBuilder barFillRatio(double barFillRatio) {
        return bar("hp", barFillRatio);
    }

    public SnapshotBuilder addAnchorHit(String anchorName) {
        List<String> hits = anchorHits != null ? new ArrayList<>(anchorHits) : new ArrayList<>();
        hits.add(anchorName);
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                bars, hits, templateHit, queuedActions, state);
    }

    public SnapshotBuilder templateHit(String templateName) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                bars, anchorHits, templateName, queuedActions, state);
    }

    public SnapshotBuilder queuedActions(int count) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                bars, anchorHits, templateHit, count, state);
    }

    public SnapshotBuilder state(FSMState state) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                bars, anchorHits, templateHit, queuedActions, state);
    }

    /**
     * Tamamlanmış Snapshot oluşturur.
     * Bar sonuçları float'a çevrilir; anchor hit varsa isimlerinden ilki kullanılır.
     */
    public Snapshot build() {
        String firstAnchor = (anchorHits == null || anchorHits.isEmpty()) ? null : anchorHits.get(0);
        return new Snapshot(
                timestampMs, frameIndex, width, height, state,
                bars.isEmpty() ? Map.of("hp", 1.0) : bars,
                firstAnchor, templateHit, queuedActions
        );
    }
}
