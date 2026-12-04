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

import java.util.ArrayList;
import java.util.List;

public class AppContext {
    private final FSM fsm;
    private final ActionQueue actionQueue;
    private final SnapshotPublisher snapshotPublisher;
    private final InputProvider inputProvider;
    private final List<AutomationModule> modules;
    private final AppConfig appConfig;
    private final ProductConfig productConfig;
    private volatile boolean running;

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

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
