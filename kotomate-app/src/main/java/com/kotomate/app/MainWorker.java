package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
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
import com.kotomate.vision.TemplateMatcher;
import com.kotomate.vision.TemplateRef;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionEngine.Region;
import com.kotomate.vision.VisionResult;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * MainWorker: sanal iş parçacığında çalışan ana döngü.
 * Her döngüde: yakala → analiz et → modülleri değerlendir → yayınla.
 * Main thread'te başlatılır/durdurulur.
 */
public final class MainWorker {

    private final CaptureSource captureSource;
    private final VisionEngine visionEngine;
    private final List<CapturedFrame> referenceFrames;
    private final List<BarSpec> barSpecs;
    private final String farmTemplateName;
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final List<AutomationModule> modules;
    private final int pollIntervalMs;
    private final Predicate<AutomationModule> isModuleEnabled;
    // Live (Wave 4b) mode: bars / mob templates / ROI / crit guard are re-read every frame.
    private final Supplier<List<BarSpec>> liveBars;
    private final Supplier<List<TemplateRef>> liveMobRefs;
    private final Supplier<Region> liveRegion;
    private final Supplier<ProfileConfig.Profile> liveProfile;
    private final Runnable onCritGuard;
    private final Consumer<CapturedFrame> onFrameCaptured;

    private volatile boolean running;
    private volatile int frameIndex;
    private volatile Thread thread;

    /** Legacy single-region constructor: measures one "hp" bar using the default red-ish HSV filter. */
    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      List<CapturedFrame> referenceFrames, Region barRegion, String farmTemplateName,
                      FSM fsm, ActionQueue actionQueue,
                      SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs) {
        this(captureSource, visionEngine, referenceFrames, legacySpecs(barRegion), farmTemplateName,
                fsm, actionQueue, snapshotPublisher, modules, pollIntervalMs);
    }

    private static List<BarSpec> legacySpecs(Region r) {
        return r == null ? List.of()
                : List.of(new BarSpec("hp", r.x(), r.y(), r.width(), r.height(), 0.0, 360.0, 0.15, 0.0));
    }

    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      List<CapturedFrame> referenceFrames, List<BarSpec> barSpecs, String farmTemplateName,
                      FSM fsm, ActionQueue actionQueue,
                      SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs) {
        this(captureSource, visionEngine, referenceFrames, barSpecs, farmTemplateName,
                fsm, actionQueue, snapshotPublisher, modules, pollIntervalMs, m -> true);
    }

    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      List<CapturedFrame> referenceFrames, List<BarSpec> barSpecs, String farmTemplateName,
                      FSM fsm, ActionQueue actionQueue,
                      SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs,
                      Predicate<AutomationModule> isModuleEnabled) {
        this(captureSource, visionEngine, referenceFrames, barSpecs, farmTemplateName, fsm, actionQueue,
                snapshotPublisher, modules, pollIntervalMs, isModuleEnabled, null, null, null, null, null, null);
    }

    /** Live constructor: bars, mob templates, search ROI and crit-guard profile are supplied per frame. */
    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      Supplier<List<BarSpec>> bars, Supplier<List<TemplateRef>> mobRefs,
                      Supplier<Region> targetRegion, Supplier<ProfileConfig.Profile> profile,
                      Runnable onCritGuard,
                      FSM fsm, ActionQueue actionQueue, SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs,
                      Predicate<AutomationModule> isModuleEnabled) {
        this(captureSource, visionEngine, bars, mobRefs, targetRegion, profile, onCritGuard, fsm, actionQueue,
                snapshotPublisher, modules, pollIntervalMs, isModuleEnabled, null);
    }

    /** Live constructor with a per-frame hook (called while MONITORING / ACTING), e.g. for chat OCR. */
    public MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                      Supplier<List<BarSpec>> bars, Supplier<List<TemplateRef>> mobRefs,
                      Supplier<Region> targetRegion, Supplier<ProfileConfig.Profile> profile,
                      Runnable onCritGuard,
                      FSM fsm, ActionQueue actionQueue, SnapshotPublisher snapshotPublisher,
                      List<AutomationModule> modules, int pollIntervalMs,
                      Predicate<AutomationModule> isModuleEnabled,
                      Consumer<CapturedFrame> onFrameCaptured) {
        this(captureSource, visionEngine, null, null, null, fsm, actionQueue, snapshotPublisher, modules,
                pollIntervalMs, isModuleEnabled, bars, mobRefs, targetRegion, profile, onCritGuard,
                onFrameCaptured);
    }

    private MainWorker(CaptureSource captureSource, VisionEngine visionEngine,
                       List<CapturedFrame> referenceFrames, List<BarSpec> barSpecs, String farmTemplateName,
                       FSM fsm, ActionQueue actionQueue, SnapshotPublisher snapshotPublisher,
                       List<AutomationModule> modules, int pollIntervalMs,
                       Predicate<AutomationModule> isModuleEnabled,
                       Supplier<List<BarSpec>> liveBars, Supplier<List<TemplateRef>> liveMobRefs,
                       Supplier<Region> liveRegion, Supplier<ProfileConfig.Profile> liveProfile,
                       Runnable onCritGuard, Consumer<CapturedFrame> onFrameCaptured) {
        if (captureSource == null) throw new IllegalArgumentException("captureSource null olamaz");
        if (visionEngine == null) throw new IllegalArgumentException("visionEngine null olamaz");
        if (fsm == null) throw new IllegalArgumentException("fsm null olamaz");
        if (actionQueue == null) throw new IllegalArgumentException("actionQueue null olamaz");
        if (snapshotPublisher == null) throw new IllegalArgumentException("snapshotPublisher null olamaz");

        this.captureSource = captureSource;
        this.visionEngine = visionEngine;
        this.referenceFrames = referenceFrames != null ? referenceFrames : List.of();
        this.barSpecs = barSpecs != null ? List.copyOf(barSpecs) : List.of();
        this.farmTemplateName = farmTemplateName;
        this.fsm = fsm;
        this.actionQueue = actionQueue;
        this.snapshotPublisher = snapshotPublisher;
        this.modules = modules != null ? modules : List.of();
        this.pollIntervalMs = pollIntervalMs;
        this.isModuleEnabled = isModuleEnabled != null ? isModuleEnabled : m -> true;
        this.liveBars = liveBars;
        this.liveMobRefs = liveMobRefs;
        this.liveRegion = liveRegion;
        this.liveProfile = liveProfile;
        this.onCritGuard = onCritGuard;
        this.onFrameCaptured = onFrameCaptured;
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

                // 1. Görüntü analizi — tek geçiş
                VisionResult vr;
                String foundTemplate;
                if (liveBars != null) {
                    vr = visionEngine.analyzeFull(frame, liveBars.get(),
                            liveMobRefs != null ? liveMobRefs.get() : List.of(),
                            liveRegion != null ? liveRegion.get() : null);
                    foundTemplate = vr.templateMatches().stream()
                            .max(java.util.Comparator.comparingDouble(TemplateMatcher.Match::confidence))
                            .map(TemplateMatcher.Match::templateName).orElse(null);
                } else {
                    vr = visionEngine.analyzeBars(frame, barSpecs, referenceFrames);
                    // 2. Farm template sonucu (MageFarmModule için)
                    foundTemplate = farmTemplateName == null ? null
                            : vr.bestMatch(farmTemplateName).map(TemplateMatcher.Match::templateName).orElse(null);
                }

                // 3. Snapshot oluştur — bar + template + anchor bilgisi ile
                SnapshotBuilder builder = SnapshotBuilder.frame(frameIndex, frame.width(), frame.height())
                        .templateHit(foundTemplate)
                        .state(fsm.current())
                        .queuedActions(actionQueue.size());
                for (var bar : vr.bars().entrySet()) {
                    builder = builder.bar(bar.getKey(), bar.getValue());
                }
                for (var a : vr.anchorHits()) {
                    builder = builder.addAnchorHit(a.name());
                }
                Snapshot snapshot = builder.build();

                // 4. Modülleri değerlendir — yalnızca MONITORING / ACTING durumunda
                FSMState current = fsm.current();
                if (current == FSMState.MONITORING || current == FSMState.ACTING) {
                    if (critGuardTripped(snapshot)) {
                        Log.warn(MainWorker.class, "Kritik can eşiği — duraklatılıyor");
                        onCritGuard.run();
                        snapshotPublisher.publish(snapshot);
                        Thread.sleep(pollIntervalMs);
                        continue;
                    }
                    for (AutomationModule mod : modules) {
                        if (!isModuleEnabled.test(mod)) continue;
                        try {
                            mod.evaluate(snapshot, actionQueue);
                        } catch (RuntimeException e) {
                            Log.warn(MainWorker.class, mod.name() + " hata: " + e.getMessage());
                        }
                    }
                    if (onFrameCaptured != null) {
                        try {
                            onFrameCaptured.accept(frame);
                        } catch (RuntimeException e) {
                            Log.warn(MainWorker.class, "frame hook hata: " + e.getMessage());
                        }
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

    private boolean critGuardTripped(Snapshot snapshot) {
        if (onCritGuard == null || liveProfile == null) return false;
        ProfileConfig.Profile p = liveProfile.get();
        if (p == null || !p.critGuardEnabled()) return false;
        var hp = snapshot.bar("hp");
        return hp.isPresent() && hp.getAsDouble() <= p.critThreshold();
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
