package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotBuilder;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.modules.AutomationModule;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.CaptureSource;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionEngine.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * MainWorker: sanal iş parçacığında çalışan ana döngü.
 * Her döngüde: yakala → analiz et → modülleri değerlendir → yayınla.
 * Main thread'te başlatılır/durdurulur.
 */
public final class MainWorker {

    private final CaptureSource captureSource;
    private final VisionEngine visionEngine;
    private final List<CapturedFrame> referenceFrames;
    private final Region barRegion;
    private final String farmTemplateName;
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final List<AutomationModule> modules;
    private final int pollIntervalMs;

    private volatile boolean running;
    private int frameIndex;
    private Thread thread;

    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      List<CapturedFrame> referenceFrames, Region barRegion, String farmTemplateName,
                      FSM fsm, ActionQueue actionQueue,
                      SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs) {
        if (captureSource == null) throw new IllegalArgumentException("captureSource null olamaz");
        if (visionEngine == null) throw new IllegalArgumentException("visionEngine null olamaz");
        if (fsm == null) throw new IllegalArgumentException("fsm null olamaz");
        if (actionQueue == null) throw new IllegalArgumentException("actionQueue null olamaz");
        if (snapshotPublisher == null) throw new IllegalArgumentException("snapshotPublisher null olamaz");

        this.captureSource = captureSource;
        this.visionEngine = visionEngine;
        this.referenceFrames = referenceFrames != null ? referenceFrames : List.of();
        this.barRegion = barRegion;
        this.farmTemplateName = farmTemplateName;
        this.fsm = fsm;
        this.actionQueue = actionQueue;
        this.snapshotPublisher = snapshotPublisher;
        this.modules = modules != null ? modules : List.of();
        this.pollIntervalMs = pollIntervalMs;
    }

    /** Döngüyü başlatır — sanal iş parçacığında çalışır. */
    public void start() {
        if (thread != null && thread.isAlive()) return;
        running = true;
        thread = Thread.ofVirtual().name("MainWorker").start(this::run);
    }

    /** Döngüyü durdurur. */
    public void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(3000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void run() {
        Log.info(MainWorker.class, "MainWorker başlatıldı");
        while (running) {
            try {
                CapturedFrame frame = captureSource.capture();
                if (frame == null) {
                    Thread.sleep(pollIntervalMs);
                    continue;
                }

                frameIndex++;

                // 1. Görüntü analizi — bar bölgesi + referans frame'ler
                double barRatio = visionEngine.analyze(frame, barRegion, referenceFrames);

                // 2. Farm template matching (MageFarmModule için sonuca bak)
                String foundTemplate = null;
                if (farmTemplateName != null) {
                    for (CapturedFrame ref : referenceFrames) {
                        com.kotomate.vision.TemplateMatcher.Match m = visionEngine.match(frame, ref, farmTemplateName);
                        if (m != null) {
                            foundTemplate = m.templateName();
                            break;
                        }
                    }
                }

                // 3. Anchor kontrolü
                List<String> anchorNames = List.of();
                try {
                    List<com.kotomate.vision.AnchorMatcher.AnchorStats> hits = visionEngine.checkAnchors(frame);
                    List<String> names = new ArrayList<>();
                    for (var hit : hits) {
                        names.add(hit.name());
                    }
                    anchorNames = names;
                } catch (Exception ignored) {
                }

                // 4. Snapshot oluştur — bar + template + anchor bilgisi ile
                Snapshot snapshot = SnapshotBuilder.frame(frameIndex, frame.width(), frame.height())
                        .barFillRatio(barRatio)
                        .templateHit(foundTemplate)
                        .state(fsm.current())
                        .queuedActions(actionQueue.size())
                        .build();

                // 5. Modülleri değerlendir
                for (AutomationModule mod : modules) {
                    try {
                        mod.evaluate(snapshot, actionQueue);
                    } catch (RuntimeException e) {
                        Log.warn(MainWorker.class, mod.name() + " hata: " + e.getMessage());
                    }
                }

                // 6. Snapshot yayınla
                snapshotPublisher.publish(snapshot);

                Thread.sleep(pollIntervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                Log.error(MainWorker.class, "MainWorker döngü hatası", e);
                try { Thread.sleep(pollIntervalMs); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        Log.info(MainWorker.class, "MainWorker durdu");
    }

    /** Frame sayacını sıfırla. */
    public void resetFrameIndex() {
        frameIndex = 0;
    }

    public int frameIndex() {
        return frameIndex;
    }

    public boolean isAlive() {
        return thread != null && thread.isAlive();
    }
}
