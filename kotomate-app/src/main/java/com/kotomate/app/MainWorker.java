package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;
import com.kotomate.core.logging.StepTimer;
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
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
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
    private final Runnable onCritHold;
    private final Predicate<AutomationModule> critExempt;
    /** Consecutive critical frames needed before the guard reacts (one misread frame must not trip it). */
    static final int CRIT_FRAMES = 3;
    /** How long HP may stay critical (potions only) before the bot pauses completely. */
    static final long CRIT_PAUSE_AFTER_MS = 10_000;
    private int critStreak;
    private long critSinceMs = -1;
    private final Consumer<CapturedFrame> onFrameCaptured;
    private final Function<CapturedFrame, Map<String, Double>> liveProbes;
    private final StepTimer timer;

    private volatile boolean running;
    private volatile int frameIndex;
    private volatile Thread thread;
    private volatile long generation;

    private MainWorker(Builder b) {
        this.captureSource = b.captureSource;
        this.visionEngine = b.visionEngine;
        this.referenceFrames = b.referenceFrames;
        this.barSpecs = List.copyOf(b.barSpecs);
        this.farmTemplateName = b.farmTemplateName;
        this.fsm = b.fsm;
        this.actionQueue = b.actionQueue;
        this.snapshotPublisher = b.snapshotPublisher;
        this.modules = b.modules;
        this.pollIntervalMs = b.pollIntervalMs;
        this.isModuleEnabled = b.isModuleEnabled;
        this.liveBars = b.liveBars;
        this.liveMobRefs = b.liveMobRefs;
        this.liveRegion = b.liveRegion;
        this.liveProfile = b.liveProfile;
        this.onCritGuard = b.onCritGuard;
        this.onCritHold = b.onCritHold;
        this.critExempt = b.critExempt;
        this.onFrameCaptured = b.onFrameCaptured;
        this.liveProbes = b.liveProbes;
        this.timer = b.timer;
    }

    /** Starts a builder with the required collaborators; everything else is optional. */
    public static Builder builder(CaptureSource captureSource, VisionEngine visionEngine, FSM fsm,
                                  ActionQueue actionQueue, SnapshotPublisher snapshotPublisher) {
        return new Builder(captureSource, visionEngine, fsm, actionQueue, snapshotPublisher);
    }

    /**
     * Configures a {@link MainWorker}. Static mode uses fixed {@link #bars bars} / {@link #farmTemplate template};
     * live mode ({@link #liveBars}, {@link #liveMobRefs}, {@link #liveRegion}, {@link #liveProfile}) re-reads
     * them every frame.
     */
    public static final class Builder {
        private final CaptureSource captureSource;
        private final VisionEngine visionEngine;
        private final FSM fsm;
        private final ActionQueue actionQueue;
        private final SnapshotPublisher snapshotPublisher;
        private List<CapturedFrame> referenceFrames = List.of();
        private List<BarSpec> barSpecs = List.of();
        private String farmTemplateName;
        private List<AutomationModule> modules = List.of();
        private int pollIntervalMs = 100;
        private Predicate<AutomationModule> isModuleEnabled = m -> true;
        private Supplier<List<BarSpec>> liveBars;
        private Supplier<List<TemplateRef>> liveMobRefs;
        private Supplier<Region> liveRegion;
        private Supplier<ProfileConfig.Profile> liveProfile;
        private Runnable onCritGuard;
        private Runnable onCritHold;
        private Predicate<AutomationModule> critExempt = m -> false;
        private Consumer<CapturedFrame> onFrameCaptured;
        private Function<CapturedFrame, Map<String, Double>> liveProbes;
        private StepTimer timer = new StepTimer();

        private Builder(CaptureSource captureSource, VisionEngine visionEngine, FSM fsm, ActionQueue actionQueue,
                        SnapshotPublisher snapshotPublisher) {
            if (captureSource == null) throw new IllegalArgumentException("captureSource null olamaz");
            if (visionEngine == null) throw new IllegalArgumentException("visionEngine null olamaz");
            if (fsm == null) throw new IllegalArgumentException("fsm null olamaz");
            if (actionQueue == null) throw new IllegalArgumentException("actionQueue null olamaz");
            if (snapshotPublisher == null) throw new IllegalArgumentException("snapshotPublisher null olamaz");
            this.captureSource = captureSource;
            this.visionEngine = visionEngine;
            this.fsm = fsm;
            this.actionQueue = actionQueue;
            this.snapshotPublisher = snapshotPublisher;
        }

        public Builder referenceFrames(List<CapturedFrame> frames) {
            this.referenceFrames = frames != null ? frames : List.of();
            return this;
        }

        /** Fixed bar regions measured every frame. */
        public Builder bars(List<BarSpec> specs) {
            this.barSpecs = specs != null ? specs : List.of();
            return this;
        }

        /** Legacy single "hp" bar using the default red-ish HSV filter. */
        public Builder barRegion(Region r) {
            return bars(r == null ? List.of()
                    : List.of(new BarSpec("hp", r.x(), r.y(), r.width(), r.height(), 0.0, 360.0, 0.15, 0.0)));
        }

        public Builder farmTemplate(String templateName) {
            this.farmTemplateName = templateName;
            return this;
        }

        public Builder modules(List<AutomationModule> modules) {
            this.modules = modules != null ? modules : List.of();
            return this;
        }

        public Builder pollIntervalMs(int ms) {
            this.pollIntervalMs = ms;
            return this;
        }

        public Builder moduleEnabled(Predicate<AutomationModule> predicate) {
            this.isModuleEnabled = predicate != null ? predicate : m -> true;
            return this;
        }

        public Builder liveBars(Supplier<List<BarSpec>> bars) {
            this.liveBars = bars;
            return this;
        }

        public Builder liveMobRefs(Supplier<List<TemplateRef>> mobRefs) {
            this.liveMobRefs = mobRefs;
            return this;
        }

        public Builder liveRegion(Supplier<Region> region) {
            this.liveRegion = region;
            return this;
        }

        /** Profile read per frame for the crit guard. */
        public Builder liveProfile(Supplier<ProfileConfig.Profile> profile) {
            this.liveProfile = profile;
            return this;
        }

        public Builder onCritGuard(Runnable onCritGuard) {
            this.onCritGuard = onCritGuard;
            return this;
        }

        /** Per-frame hook called while MONITORING / ACTING, e.g. for chat OCR. */
        public Builder onFrameCaptured(Consumer<CapturedFrame> hook) {
            this.onFrameCaptured = hook;
            return this;
        }

        /** Called once when HP turns critical: only {@link #critExempt} modules (potions) keep running. */
        public Builder onCritHold(Runnable hook) {
            this.onCritHold = hook;
            return this;
        }

        /** Modules that keep being evaluated while HP is critical (the potion modules). */
        public Builder critExempt(Predicate<AutomationModule> exempt) {
            this.critExempt = exempt != null ? exempt : m -> false;
            return this;
        }

        /** Extra per-frame measurements (0..1, e.g. repair / VIP probes) added to the snapshot's values. */
        public Builder liveProbes(Function<CapturedFrame, Map<String, Double>> probes) {
            this.liveProbes = probes;
            return this;
        }

        /** Where the loop reports how long each step took (a summary line every 30 s in the log). */
        public Builder timer(StepTimer timer) {
            this.timer = timer != null ? timer : new StepTimer();
            return this;
        }

        public MainWorker build() {
            return new MainWorker(this);
        }
    }

    /** Döngüyü başlatır — sanal iş parçacığında çalışır. */
    public synchronized void start() {
        if (running && thread != null && thread.isAlive()) return;
        long gen = ++generation;
        running = true;
        critStreak = 0;
        critSinceMs = -1;
        timer.reset();
        thread = Thread.ofVirtual().name("MainWorker").start(() -> run(gen));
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

    private void run(long gen) {
        Log.info(MainWorker.class, "MainWorker başlatıldı");
        while (running && gen == generation) {
            try {
                long loopStart = System.nanoTime();
                CapturedFrame frame = captureSource.capture();
                timer.since("yakalama", loopStart);
                if (frame == null) {
                    Thread.sleep(pollIntervalMs);
                    continue;
                }

                frameIndex++;

                // 1. Görüntü analizi — tek geçiş
                VisionResult vr;
                String foundTemplate;
                long t0 = System.nanoTime();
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

                timer.since("analiz", t0);

                // 3. Snapshot oluştur — bar + template + anchor bilgisi ile
                SnapshotBuilder builder = SnapshotBuilder.frame(frameIndex, frame.width(), frame.height())
                        .templateHit(foundTemplate)
                        .state(fsm.current())
                        .queuedActions(actionQueue.size());
                for (var bar : vr.bars().entrySet()) {
                    builder = builder.bar(bar.getKey(), bar.getValue());
                }
                if (liveProbes != null) {
                    long tp = System.nanoTime();
                    try {
                        Map<String, Double> extra = liveProbes.apply(frame);
                        if (extra != null) {
                            for (var e : extra.entrySet()) {
                                double v = e.getValue() == null ? 0.0 : e.getValue();
                                builder = builder.bar(e.getKey(), Math.max(0.0, Math.min(1.0, v)));
                            }
                        }
                    } catch (RuntimeException e) {
                        Log.warn(MainWorker.class, "probe hata: " + e.getMessage());
                    }
                    timer.since("prob", tp);
                }
                for (var a : vr.anchorHits()) {
                    builder = builder.addAnchorHit(a.name());
                }
                Snapshot snapshot = builder.build();

                // 4. Modülleri değerlendir — yalnızca MONITORING / ACTING durumunda
                FSMState current = fsm.current();
                if (current == FSMState.MONITORING || current == FSMState.ACTING) {
                    boolean crit = critState(snapshot);
                    if (crit && critSinceMs >= 0 && System.currentTimeMillis() - critSinceMs >= CRIT_PAUSE_AFTER_MS) {
                        Log.warn(MainWorker.class, "Kritik can uzun sürdü — duraklatılıyor");
                        critStreak = 0;
                        critSinceMs = -1;
                        onCritGuard.run();
                        snapshotPublisher.publish(snapshot);
                        Thread.sleep(pollIntervalMs);
                        continue;
                    }
                    for (AutomationModule mod : modules) {
                        if (!isModuleEnabled.test(mod)) continue;
                        if (crit && !critExempt.test(mod)) continue;
                        long tm = System.nanoTime();
                        try {
                            mod.evaluate(snapshot, actionQueue);
                        } catch (RuntimeException e) {
                            Log.warn(MainWorker.class, mod.name() + " hata: " + e.getMessage());
                        }
                        timer.since("mod." + mod.name(), tm);
                    }
                    if (onFrameCaptured != null) {
                        long tf = System.nanoTime();
                        try {
                            onFrameCaptured.accept(frame);
                        } catch (RuntimeException e) {
                            Log.warn(MainWorker.class, "frame hook hata: " + e.getMessage());
                        }
                        timer.since("kare", tf);
                    }
                }

                // 6. Snapshot yayınla
                long tpub = System.nanoTime();
                snapshotPublisher.publish(snapshot);
                timer.since("yayın", tpub);
                timer.since("TUR", loopStart);
                timer.round();
                String report = timer.reportIfDue(System.currentTimeMillis());
                if (report != null) Log.info(MainWorker.class, report);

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

    /**
     * Tracks the critical-HP state: true after {@link #CRIT_FRAMES} consecutive frames at or below the threshold
     * (the first such frame calls onCritHold), false again as soon as one frame is above it.
     */
    private boolean critState(Snapshot snapshot) {
        boolean low = critGuardLow(snapshot);
        if (!low) {
            critStreak = 0;
            critSinceMs = -1;
            return false;
        }
        critStreak++;
        if (critStreak < CRIT_FRAMES) return false;
        if (critSinceMs < 0) {
            critSinceMs = System.currentTimeMillis();
            Log.warn(MainWorker.class, "Kritik can — yalnızca pot");
            if (onCritHold != null) onCritHold.run();
        }
        return true;
    }

    private boolean critGuardLow(Snapshot snapshot) {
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
