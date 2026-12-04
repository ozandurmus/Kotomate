package com.kotomate.app;

import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.AppConfig;
import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.RobotInputProvider;
import com.kotomate.modules.AutomationModule;
import com.kotomate.modules.MageFarmModule;
import com.kotomate.modules.PotionModule;
import com.kotomate.vision.AnchorMatcher;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.ScreenCaptureSource;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionEngine.Region;

import java.util.ArrayList;
import java.util.List;

/**
 * Uygulama bağlamı — tüm modüllerin ve worker'ların ortak sahip olduğu durum.
 * MainWorker, ActionWorker ve UI tarafından okunur/yazılır.
 */
public class AppContext {
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final InputProvider inputProvider;
    private final List<AutomationModule> modules;
    private final AppConfig appConfig;
    private final ProductConfig productConfig;
    private final ScreenCaptureSource captureSource;
    private final VisionEngine visionEngine;
    private volatile boolean running;

    private MainWorker mainWorker;
    private ActionWorker actionWorker;

    public AppContext() {
        this(new RobotInputProvider());
    }

    public AppContext(InputProvider inputProvider) {
        if (inputProvider == null) throw new IllegalArgumentException("inputProvider must not be null");
        this.fsm = new FSM();
        try {
            AppConfig cfg = AppConfig.load();
            this.actionQueue = new ActionQueue(cfg.actionQueueMaxSize());
            this.snapshotPublisher = new SnapshotPublisher();
            this.inputProvider = inputProvider;
            this.appConfig = cfg;
            this.productConfig = ProductConfig.load();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("config yüklenemedi", e);
        }

        // Vision araçları — boş liste ile başlar, calibration ile doldurulur
        List<AnchorMatcher> anchors = List.of();
        this.visionEngine = new VisionEngine(anchors, List.of());
        this.captureSource = new ScreenCaptureSource();

        modules = new ArrayList<>();
        modules.add(new PotionModule(inputProvider, 0.3, KeyCode.Q, 2000));
        modules.add(new MageFarmModule(inputProvider, "farm_ready", KeyCode.ENTER, 5000));
    }

    public FSM fsm() {
        return fsm;
    }

    public ActionQueue actionQueue() {
        return actionQueue;
    }

    public SnapshotPublisher snapshotPublisher() {
        return snapshotPublisher;
    }

    public InputProvider inputProvider() {
        return inputProvider;
    }

    public List<AutomationModule> modules() {
        return modules;
    }

    public AppConfig appConfig() {
        return appConfig;
    }

    public ProductConfig productConfig() {
        return productConfig;
    }

    /** Ekran yakalama kaynağı — oyun penceresi koordinatlarıyla yapılandırılabilir. */
    public ScreenCaptureSource captureSource() {
        return captureSource;
    }

    /** Görüntü analiz motoru — template matching, bar okuma, anchor kontrolü. */
    public VisionEngine visionEngine() {
        return visionEngine;
    }

    /** MainWorker başlat — MainWorker gerçek yakalama-analiz-döngüsünü yürütür. */
    public MainWorker start() {
        if (mainWorker == null) {
            mainWorker = new MainWorker(
                    captureSource, visionEngine, List.of(), null, null,
                    fsm, actionQueue, snapshotPublisher, modules, appConfig.pollIntervalMs());
        }
        mainWorker.start();
        if (actionWorker == null) {
            actionWorker = new ActionWorker(fsm, actionQueue);
        }
        actionWorker.start();
        setRunning(true);
        return mainWorker;
    }

    /** MainWorker ve ActionWorker durdur. */
    public void stop() {
        setRunning(false);
        if (mainWorker != null) mainWorker.stop();
        if (actionWorker != null) actionWorker.stop();
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
