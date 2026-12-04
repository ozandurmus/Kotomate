package com.kotomate.core.snapshot;

import com.kotomate.core.fsm.FSMState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * SnapshotBuilder: vision analiz sonuçlarını birleştirip Snapshot oluşturur.
 * MainWorker tarafından kullanılır — her döngüde yeni bir Snapshot yapar.
 */
public final class SnapshotBuilder {

    private final long timestampMs;
    private final int frameIndex;
    private final int width;
    private final int height;
    private final String barResult;
    private final List<String> anchorHits;
    private final String templateHit;
    private final int queuedActions;
    private final FSMState state;

    private SnapshotBuilder(long timestampMs, int frameIndex, int width, int height,
                            String barResult, List<String> anchorHits,
                            String templateHit, int queuedActions, FSMState state) {
        this.timestampMs = timestampMs;
        this.frameIndex = frameIndex;
        this.width = width;
        this.height = height;
        this.barResult = barResult;
        this.anchorHits = anchorHits != null ? anchorHits : Collections.emptyList();
        this.templateHit = templateHit;
        this.queuedActions = queuedActions;
        this.state = state;
    }

    public static SnapshotBuilder frame(int frameIndex, int width, int height) {
        return new SnapshotBuilder(System.currentTimeMillis(), frameIndex, width, height,
                null, null, null, 0, FSMState.IDLE);
    }

    public SnapshotBuilder barFillRatio(double barFillRatio) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                String.format("%.2f", barFillRatio), anchorHits, templateHit, queuedActions, state);
    }

    public SnapshotBuilder addAnchorHit(String anchorName) {
        List<String> hits = anchorHits != null ? new ArrayList<>(anchorHits) : new ArrayList<>();
        hits.add(anchorName);
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                barResult, hits, templateHit, queuedActions, state);
    }

    public SnapshotBuilder templateHit(String templateName) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                barResult, anchorHits, templateName, queuedActions, state);
    }

    public SnapshotBuilder queuedActions(int count) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                barResult, anchorHits, templateHit, count, state);
    }

    public SnapshotBuilder state(FSMState state) {
        return new SnapshotBuilder(timestampMs, frameIndex, width, height,
                barResult, anchorHits, templateHit, queuedActions, state);
    }

    /**
     * Tamamlanmış Snapshot oluşturur.
     * Bar sonuçları float'a çevrilir; anchor hit varsa isimlerinden ilki kullanılır.
     */
    public Snapshot build() {
        double barRatio = 1.0;
        if (barResult != null) {
            try {
                barRatio = Double.parseDouble(barResult);
            } catch (NumberFormatException ignored) {
                barRatio = 1.0;
            }
        }
        String firstAnchor = (anchorHits == null || anchorHits.isEmpty()) ? null : anchorHits.get(0);
        return new Snapshot(
                timestampMs, frameIndex, width, height, state,
                Math.max(0.0, Math.min(1.0, barRatio)),
                firstAnchor, templateHit, queuedActions
        );
    }
}
