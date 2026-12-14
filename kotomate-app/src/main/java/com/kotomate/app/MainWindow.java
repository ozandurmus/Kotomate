package com.kotomate.app;

import com.kotomate.app.ui.AutopotView;
import com.kotomate.app.ui.FarmView;
import com.kotomate.app.ui.MageTpView;
import com.kotomate.app.ui.ProfileView;
import com.kotomate.app.ui.RepairView;
import com.kotomate.app.ui.SafetyView;
import com.kotomate.app.ui.VipView;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.card;
import static com.kotomate.app.ui.UiKit.muted;
import static com.kotomate.app.ui.UiKit.noShrink;
import static com.kotomate.app.ui.UiKit.title;

/**
 * Main window shell: top bar, vitals strip, setup banner, collapsible sidebar and the page views
 * ({@link FarmView}, {@link AutopotView}, {@link MageTpView}). All UI updates run on the FX thread.
 */
public class MainWindow {
    private static final int FARM_VIEW = 0;
    private static final int AUTOPOT_VIEW = 1;
    private static final int REPAIR_VIEW = 3;
    private static final int VIP_VIEW = 4;
    private static final int SAFETY_VIEW = 5;

    private final AppContext ctx;
    private final BorderPane root = new BorderPane();
    private final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();
    private final AtomicBoolean previewBusy = new AtomicBoolean();

    // top bar + vitals
    private final ProgressBar hpBar = new ProgressBar(0);
    private final ProgressBar mpBar = new ProgressBar(0);
    private final Label hpLabel = new Label("--%");
    private final Label mpLabel = new Label("--%");
    private final Button startButton = new Button("▶ BAŞLAT");
    private final Button pauseButton = new Button("Duraklat (F12)");
    private final Label statusLabel = new Label("Durduruldu");
    private final Label stateChip = new Label("HAZIR");
    private final Label dryRunChip = new Label("KURU ÇALIŞTIRMA");
    private final Label queueLabel = new Label("Kuyruk: 0");
    private final VBox banner = new VBox(4);

    // sidebar + pages
    private final VBox sidebar = new VBox();
    private final Label farmDot = dot();
    private final Label potDot = dot();
    private final Label tpDot = dot();
    private final Label repairDot = dot();
    private final Label vipDot = dot();
    private final List<Button> navButtons = new ArrayList<>();
    private final StackPane content = new StackPane();
    private final List<Node> pages = new ArrayList<>();
    private final List<ProfileView> profileViews = new ArrayList<>();
    private final AutopotView autopotView;
    private final RepairView repairView;
    private final VipView vipView;
    private final SafetyView safetyView;
    private com.kotomate.app.ui.ControlPanel panel;
    private boolean iconListener;
    private int selectedView;

    private boolean committing;
    private boolean running;
    private boolean paused;

    private BooleanSupplier onStart;
    private Runnable onStop;
    private Runnable onPause;
    private Runnable onResume;
    private Consumer<Boolean> onToggleRegions;
    private Consumer<String> onPickBar;
    private Runnable onPickMob;
    private Runnable onPickNovaPoint;
    private Runnable onPickChatRegion;
    private Runnable onPickCoordRegion;
    private FarmView farmView;
    private Consumer<String> onPickPartySlot;
    private Runnable onPickPartyRegion;
    private BiConsumer<String, Consumer<CalibrationDialog.PointPick>> pointPicker;
    private BiConsumer<String, Consumer<CalibrationDialog.CapturedSelection>> regionPicker;
    private com.kotomate.app.map.MapWindow mapWindow;

    public MainWindow(AppContext ctx, SnapshotPublisher publisher) {
        this.ctx = ctx;
        Consumer<Profile> sink = this::push;
        BiConsumer<String, Consumer<CalibrationDialog.PointPick>> pick = (title, cb) -> {
            if (pointPicker != null) pointPicker.accept(title, cb);
        };
        FarmView farm = farmView = new FarmView(ctx, sink, () -> run(onPickMob), () -> run(onPickNovaPoint),
                () -> run(onPickCoordRegion), pick, (title, cb) -> {
                    if (regionPicker != null) regionPicker.accept(title, cb);
                });
        autopotView = new AutopotView(ctx, sink, bar -> accept(onPickBar, bar), pick);
        MageTpView tp = new MageTpView(ctx, sink, () -> run(onPickChatRegion), nick -> accept(onPickPartySlot, nick),
                () -> run(onPickPartyRegion));
        repairView = new RepairView(ctx, sink, pick);
        vipView = new VipView(ctx, sink, pick);
        safetyView = new SafetyView(ctx, sink, pick);
        profileViews.addAll(List.of(farm, autopotView, tp, repairView, vipView, safetyView));
        for (ProfileView v : profileViews) pages.add(v.node());
        content.getChildren().addAll(pages);

        root.getStyleClass().add("km-root");
        root.setTop(new VBox(buildTopBar(), buildVitalsBar()));
        root.setLeft(buildSidebar());
        banner.getStyleClass().add("km-banner");
        VBox center = new VBox(10, banner, content);
        VBox.setVgrow(content, Priority.ALWAYS);
        root.setCenter(center);
        BorderPane.setMargin(center, new Insets(14));

        refreshFromProfile(ctx.profile());
        ctx.addProfileListener(p -> {
            if (!committing) Platform.runLater(() -> refreshFromProfile(p));
        });
        select(0);
        if (publisher != null) publisher.subscribe(this::updateStatus);
        startLivePreview();
    }

    private static void run(Runnable r) {
        if (r != null) r.run();
    }

    private static <T> void accept(Consumer<T> c, T value) {
        if (c != null) c.accept(value);
    }

    // ---- build --------------------------------------------------------------------------------

    private HBox buildTopBar() {
        Button toggle = new Button("☰");
        toggle.getStyleClass().add("km-icon-button");
        toggle.setOnAction(e -> {
            boolean show = !sidebar.isVisible();
            sidebar.setVisible(show);
            sidebar.setManaged(show);
        });
        Label appTitle = new Label("Kotomate");
        appTitle.getStyleClass().add("km-title");
        noShrink(appTitle);

        stateChip.getStyleClass().addAll("km-chip", "km-chip-idle");
        noShrink(stateChip);
        dryRunChip.getStyleClass().addAll("km-chip", "km-chip-pause");
        noShrink(dryRunChip);
        dryRunChip.setOnMouseClicked(e -> select(SAFETY_VIEW));

        startButton.getStyleClass().add("km-pill");
        noShrink(startButton);
        startButton.setOnAction(e -> {
            if (running) {
                run(onStop);
                setRunning(false);
            } else if (onStart == null || onStart.getAsBoolean()) {
                setRunning(true);
            }
        });
        pauseButton.getStyleClass().addAll("km-pill", "km-pill-tonal");
        noShrink(pauseButton);
        pauseButton.setDisable(true);
        pauseButton.setOnAction(e -> run(paused ? onResume : onPause));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(12, toggle, appTitle, spacer, dryRunChip, stateChip, startButton, pauseButton);
        bar.getStyleClass().add("km-topbar");
        return bar;
    }

    private HBox buildVitalsBar() {
        hpBar.getStyleClass().add("km-hp");
        mpBar.getStyleClass().add("km-mp");
        Label hp = new Label("HP");
        Label mp = new Label("MP");
        hp.getStyleClass().add("km-vital-name");
        mp.getStyleClass().add("km-vital-name");
        for (Label l : List.of(hp, mp, hpLabel, mpLabel, queueLabel, statusLabel)) noShrink(l);
        hpLabel.getStyleClass().add("km-vital-value");
        mpLabel.getStyleClass().add("km-vital-value");
        queueLabel.getStyleClass().add("km-muted");
        statusLabel.getStyleClass().add("km-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(10, hp, hpBar, hpLabel, mp, mpBar, mpLabel, spacer, queueLabel, statusLabel);
        bar.getStyleClass().add("km-vitals");
        return bar;
    }

    private VBox buildSidebar() {
        sidebar.getStyleClass().add("km-sidebar");
        String[] names = {"Farm", "Autopot", "Mage TP", "Rpr & Değiştir", "VIP Kasa", "Güvenlik"};
        Label[] dots = {farmDot, potDot, tpDot, repairDot, vipDot, null};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = new Button(names[i]);
            b.getStyleClass().add("km-nav");
            b.setOnAction(e -> select(idx));
            navButtons.add(b);
            Label d = dots[i] != null ? dots[i] : dot();
            HBox row = new HBox(6, d, b);
            row.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(b, Priority.ALWAYS);
            sidebar.getChildren().add(row);
        }
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        Label viewTitle = new Label("GÖRÜNÜM");
        viewTitle.getStyleClass().add("km-section-label");
        // The old one-line "Mini HUD" is replaced by the control panel (also opened by BAŞLAT).
        Button hudBox = new Button("Kontrol Paneli");
        hudBox.getStyleClass().addAll("km-pill", "km-pill-tonal");
        hudBox.setOnAction(e -> {
            panel().show();
            panel.update(running ? "İZLİYOR" : "HAZIR", paused, running, "--%", "--%",
                    ctx.profile().safety().dryRun() ? "KURU | " : "");
        });
        Button mapBox = new Button("Harita");
        mapBox.getStyleClass().addAll("km-pill", "km-pill-tonal");
        mapBox.setOnAction(e -> {
            if (mapWindow == null) mapWindow = new com.kotomate.app.map.MapWindow(ctx);
            mapWindow.show();
        });
        Button routeBox = new Button("Tamir rotası");
        routeBox.getStyleClass().addAll("km-pill", "km-pill-tonal");
        Label routeState = new Label("Tamir rotası: bekliyor");
        routeState.setWrapText(true);
        routeState.getStyleClass().add("km-hint");
        routeBox.setOnAction(e -> {
            if (ctx.repairRouteActive()) {
                ctx.stopRepairRoute();
                routeState.setText("Tamir rotası: durduruldu");
            } else {
                String why = ctx.startRepairRoute();
                routeState.setText(why == null ? "Tamir rotası: başladı"
                        + (ctx.profile().safety().dryRun() ? " (kuru çalıştırma)" : "") : "Tamir rotası: " + why);
            }
        });
        Timeline routeTicker = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            var m = ctx.repairRoute();
            if (m == null) return;
            boolean active = ctx.repairRouteActive();
            routeBox.setText(active ? "Tamir rotasını durdur" : "Tamir rotası");
            if (active || m.step() == com.kotomate.modules.RepairRouteModule.Step.DONE
                    || m.step() == com.kotomate.modules.RepairRouteModule.Step.ABORT) {
                routeState.setText(routeStatus(m, ctx.profile().safety().dryRun()));
            }
        }));
        routeTicker.setCycleCount(Timeline.INDEFINITE);
        routeTicker.play();
        CheckBox regionsBox = new CheckBox("Bölgeleri Göster");
        regionsBox.selectedProperty().addListener((o, a, on) -> accept(onToggleRegions, on));
        String kill = ctx.killKeyText();
        Label hint = new Label((kill.isEmpty() ? "" : kill + " Durdur/Devam · ")
                + "F12 Acil durdur · F10 Başlat/Durdur · Alt+1…7 özellik aç/kapa");
        hint.setWrapText(true);
        hint.getStyleClass().add("km-hint");
        Button coordPick = new Button("Koordinat Alanı Seç");
        coordPick.getStyleClass().addAll("km-pill", "km-pill-tonal");
        coordPick.setMaxWidth(Double.MAX_VALUE);
        coordPick.setOnAction(e -> run(onPickCoordRegion));
        coordLive.setWrapText(true);
        coordLive.getStyleClass().add("km-hint");
        Timeline coordTicker = new Timeline(new KeyFrame(Duration.millis(1000), e -> requestCoordLive()));
        coordTicker.setCycleCount(Timeline.INDEFINITE);
        coordTicker.play();
        VBox viewBox = new VBox(8, viewTitle, hudBox, mapBox, routeBox, routeState, coordPick, coordLive, regionsBox,
                hint);
        viewBox.setPadding(new Insets(0, 6, 0, 10));
        sidebar.getChildren().addAll(grow, viewBox);
        return sidebar;
    }

    private List<String> stylesheets() {
        List<String> all = new ArrayList<>(root.getStylesheets());
        if (root.getScene() != null) all.addAll(root.getScene().getStylesheets());
        return all;
    }

    private static Label dot() {
        Label l = new Label("●");
        l.getStyleClass().add("km-dot");
        l.setVisible(false);
        return l;
    }

    private void select(int index) {
        selectedView = index;
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisible(i == index);
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).getStyleClass().remove("km-nav-selected");
            if (i == index) navButtons.get(i).getStyleClass().add("km-nav-selected");
        }
    }

    // ---- live coordinate ------------------------------------------------------------------------

    private final Label coordLive = new Label("Koordinat: -");
    private final AtomicBoolean coordBusy = new AtomicBoolean();

    /** Reads the player's coordinate about once a second while the window is visible, or shows why it fails. */
    private void requestCoordLive() {
        if (root.getScene() == null || root.getScene().getWindow() == null
                || !root.getScene().getWindow().isShowing()) return;
        if (root.getScene().getWindow() instanceof javafx.stage.Stage st && st.isIconified()) return;
        if (!coordBusy.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("CoordPreview").start(() -> {
            try {
                String text = ctx.coordStatus();
                Platform.runLater(() -> coordLive.setText(text));
            } catch (RuntimeException ex) {
                // preview is best effort
            } finally {
                coordBusy.set(false);
            }
        });
    }

    // ---- live bar preview ---------------------------------------------------------------------

    /** Polls the HP/MP regions ~3x per second while the Autopot view is open, so calibration can be verified live. */
    private void startLivePreview() {
        Timeline tl = new Timeline(new KeyFrame(Duration.millis(350), e -> requestPreview()));
        tl.setCycleCount(Animation.INDEFINITE);
        tl.play();
    }

    private void requestPreview() {
        int view = selectedView;
        if (root.getScene() == null || root.getScene().getWindow() == null
                || !root.getScene().getWindow().isShowing()) return;
        // Nobody sees the preview while the window is minimised: skip the screen grab.
        if (root.getScene().getWindow() instanceof javafx.stage.Stage st && st.isIconified()) return;
        if (view == SAFETY_VIEW) {
            if (!previewBusy.compareAndSet(false, true)) return;
            Thread.ofVirtual().name("SafetyPreview").start(() -> {
                try {
                    AppContext.WatchPreview w = ctx.previewWatch();
                    List<String> lines = ctx.dryRunLines();
                    long total = ctx.dryRunCount();
                    Platform.runLater(() -> safetyView.showLive(lines, total, w));
                } catch (RuntimeException ex) {
                    // preview is best effort
                } finally {
                    previewBusy.set(false);
                }
            });
            return;
        }
        if (view == REPAIR_VIEW || view == VIP_VIEW) {
            if (!previewBusy.compareAndSet(false, true)) return;
            Thread.ofVirtual().name("ProbePreview").start(() -> {
                try {
                    AppContext.ProbePreview p = view == REPAIR_VIEW ? ctx.previewRepair() : ctx.previewVip();
                    AppContext.ProbePreview inv = ctx.previewInventory();
                    Platform.runLater(() -> {
                        if (view == REPAIR_VIEW) {
                            repairView.showLive(p);
                            repairView.showInventory(inv);
                        } else {
                            vipView.showLive(p);
                            vipView.showInventory(inv);
                        }
                    });
                } catch (RuntimeException ex) {
                    // preview is best effort
                } finally {
                    previewBusy.set(false);
                }
            });
            return;
        }
        if (view == FARM_VIEW && farmView != null && farmView.asasShown()) {
            if (!previewBusy.compareAndSet(false, true)) return;
            Thread.ofVirtual().name("AsasSlotPreview").start(() -> {
                try {
                    java.util.Map<String, Double> slots = ctx.previewAsasSlots();
                    Platform.runLater(() -> farmView.showAsasSlots(slots));
                } catch (RuntimeException ex) {
                    // preview is best effort
                } finally {
                    previewBusy.set(false);
                }
            });
            return;
        }
        if (view != AUTOPOT_VIEW) return;
        if (!previewBusy.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("BarPreview").start(() -> {
            try {
                List<AppContext.BarPreview> previews = ctx.previewBars();
                Platform.runLater(() -> {
                    for (AppContext.BarPreview p : previews) {
                        autopotView.showLive(p);
                        if (!running && p.calibrated()) {
                            boolean hp = "hp".equals(p.name());
                            (hp ? hpBar : mpBar).setProgress(p.ratio());
                            (hp ? hpLabel : mpLabel).setText(Math.round(p.ratio() * 100) + "%");
                            statusLabel.setText("Önizleme");
                        }
                    }
                });
            } catch (RuntimeException ex) {
                // preview is best effort
            } finally {
                previewBusy.set(false);
            }
        });
    }

    // ---- profile ------------------------------------------------------------------------------

    private void refreshFromProfile(Profile p) {
        for (ProfileView v : profileViews) v.refresh(p);
        updateDots();
    }

    private void push(Profile updated) {
        committing = true;
        try {
            ctx.updateProfile(updated);
        } finally {
            committing = false;
        }
        updateDots();
    }

    private void updateDots() {
        updateBanner();
        Profile p = ctx.profile();
        dryRunChip.setVisible(p.safety().dryRun());
        dryRunChip.setManaged(p.safety().dryRun());
        farmDot.setVisible(running && p.farm().enabled());
        potDot.setVisible(running && (p.hpPot().enabled() || p.mpPot().enabled()));
        tpDot.setVisible(running && p.tp() != null && p.tp().enabled());
        repairDot.setVisible(running && p.repair().enabled());
        vipDot.setVisible(running && p.vip().enabled());
    }

    /** Shows blocking setup problems (red) and hints (amber) while the bot is stopped. */
    private void updateBanner() {
        banner.getChildren().clear();
        if (!running) {
            for (String issue : ctx.preflightIssues()) banner.getChildren().add(bannerLine("✕  " + issue, "km-banner-error"));
            for (String w : ctx.preflightWarnings()) banner.getChildren().add(bannerLine("!  " + w, "km-banner-warn"));
        }
        boolean show = !banner.getChildren().isEmpty();
        banner.setVisible(show);
        banner.setManaged(show);
    }

    private static Label bannerLine(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add(style);
        return l;
    }

    // ---- status -------------------------------------------------------------------------------

    private javafx.stage.Stage mainStage() {
        return root.getScene() != null && root.getScene().getWindow() instanceof javafx.stage.Stage s ? s : null;
    }

    private com.kotomate.app.ui.ControlPanel panel() {
        if (panel == null) {
            panel = new com.kotomate.app.ui.ControlPanel(ctx, () -> run(paused ? onResume : onPause),
                    this::toggleStartStop, this::openMainWindow);
        }
        javafx.stage.Stage s = mainStage();
        if (s != null && !iconListener) {
            iconListener = true;
            // Minimising the main window while running brings the panel up.
            s.iconifiedProperty().addListener((o, was, now) -> {
                if (now && running) panel.show();
            });
        }
        return panel;
    }

    /** Panel's "main window" button: restore the main window and hide the panel. */
    private void openMainWindow() {
        javafx.stage.Stage s = mainStage();
        if (s != null) {
            s.setIconified(false);
            s.toFront();
        }
        if (panel != null) panel.hide();
    }

    private void setRunning(boolean on) {
        boolean wasRunning = running;
        running = on;
        if (on && !wasRunning) {
            // Started: switch to the small panel and give the keyboard back to the game.
            panel().show();
            javafx.stage.Stage s = mainStage();
            if (s != null) s.setIconified(true);
            Thread.ofVirtual().start(com.kotomate.input.WindowControl::activateGame);
        }
        if (panel != null) {
            String dry = ctx.profile().safety().dryRun() ? "KURU | " : "";
            panel.update(on ? stateText(FSMState.MONITORING) : "DURDU", false, on, "--%", "--%", dry);
        }
        startButton.setText(on ? "■ DURDUR" : "▶ BAŞLAT");
        startButton.getStyleClass().remove("km-pill-stop");
        if (on) startButton.getStyleClass().add("km-pill-stop");
        pauseButton.setDisable(!on);
        if (!on) {
            pendingSnapshot.set(null);
            paused = false;
            pauseButton.setText("Duraklat (F12)");
            hpBar.setProgress(0);
            mpBar.setProgress(0);
            hpLabel.setText("--%");
            mpLabel.setText("--%");
            queueLabel.setText("Kuyruk: 0");
            statusLabel.setText("Durduruldu");
            setStateChip(null);
        }
        updateDots();
    }

    public void updateStatus(Snapshot snapshot) {
        // Coalesce rapid updates: only the latest snapshot is rendered.
        if (pendingSnapshot.getAndSet(snapshot) == null) {
            Platform.runLater(this::renderStatus);
        }
    }

    private void renderStatus() {
        Snapshot s = pendingSnapshot.getAndSet(null);
        if (s == null || !running) return;
        double hp = s.bar("hp").orElse(0), mp = s.bar("mp").orElse(0);
        String hpText = s.bar("hp").isPresent() ? Math.round(hp * 100) + "%" : "--%";
        String mpText = s.bar("mp").isPresent() ? Math.round(mp * 100) + "%" : "--%";
        hpBar.setProgress(hp);
        mpBar.setProgress(mp);
        hpLabel.setText(hpText);
        mpLabel.setText(mpText);
        paused = s.state() == FSMState.PAUSED;
        pauseButton.setText(paused ? "Devam" : "Duraklat (F12)");
        queueLabel.setText("Kuyruk: " + s.queuedActions());
        String reason = ctx.pauseReason();
        statusLabel.setText(reason == null ? "Çerçeve " + s.frameIndex()
                : (paused ? "Durduruldu: " : "") + reason
                + (ctx.killKeyText().isEmpty() ? "" : "  (" + ctx.killKeyText() + " = Devam)"));
        statusLabel.getStyleClass().remove("km-status-alert");
        if (reason != null) statusLabel.getStyleClass().add("km-status-alert");
        setStateChip(s.state());
        String dry = ctx.profile().safety().dryRun() ? "KURU | " : "";
        if (panel != null && panel.isShowing()) {
            String why = reason == null ? "" : " · " + reason;
            panel.update(stateText(s.state()) + why, paused, true, hpText, mpText, dry);
        }
    }

    private void setStateChip(FSMState state) {
        stateChip.getStyleClass().removeAll("km-chip-idle", "km-chip-run", "km-chip-act", "km-chip-pause");
        stateChip.setText(stateText(state));
        stateChip.getStyleClass().add(state == null || state == FSMState.IDLE ? "km-chip-idle"
                : state == FSMState.PAUSED ? "km-chip-pause"
                : state == FSMState.ACTING ? "km-chip-act" : "km-chip-run");
    }

    private static String stateText(FSMState state) {
        if (state == null) return "HAZIR";
        return switch (state) {
            case IDLE -> "HAZIR";
            case MONITORING -> "İZLİYOR";
            case ACTING -> "EYLEMDE";
            case PAUSED -> "DURDURULDU";
        };
    }

    // ---- wiring -------------------------------------------------------------------------------

    /** Start hook; return {@code false} to keep the bot stopped (e.g. failed pre-flight check). */
    public void setOnStart(BooleanSupplier onStart) {
        this.onStart = onStart;
    }

    public void setOnStop(Runnable onStop) {
        this.onStop = onStop;
    }

    public void setOnToggleRegions(Consumer<Boolean> onToggleRegions) {
        this.onToggleRegions = onToggleRegions;
    }

    public void setOnPause(Runnable onPause) {
        this.onPause = onPause;
    }

    public void setOnResume(Runnable onResume) {
        this.onResume = onResume;
    }

    public void setOnPickBar(Consumer<String> onPickBar) {
        this.onPickBar = onPickBar;
    }

    public void setOnPickMob(Runnable onPickMob) {
        this.onPickMob = onPickMob;
    }

    public void setOnPickNovaPoint(Runnable onPickNovaPoint) {
        this.onPickNovaPoint = onPickNovaPoint;
    }

    /** Shows the result of a coordinate-region pick under the Asas centre buttons (FX thread). */
    public void showCoordNote(String msg) {
        if (farmView != null) farmView.showCoordNote(msg);
        coordLive.setText(msg);
    }

    public void setOnPickCoordRegion(Runnable onPickCoordRegion) {
        this.onPickCoordRegion = onPickCoordRegion;
    }

    public void setOnPickChatRegion(Runnable onPickChatRegion) {
        this.onPickChatRegion = onPickChatRegion;
    }

    public void setOnPickPartySlot(Consumer<String> onPickPartySlot) {
        this.onPickPartySlot = onPickPartySlot;
    }

    public void setOnPickPartyRegion(Runnable onPickPartyRegion) {
        this.onPickPartyRegion = onPickPartyRegion;
    }

    /** Opens a point picker with a title; the callback receives the picked point and its frame. */
    public void setPointPicker(BiConsumer<String, Consumer<CalibrationDialog.PointPick>> pointPicker) {
        this.pointPicker = pointPicker;
    }

    /** Opens the box picker; the callback gets the drawn box (screen coordinates and crop). */
    public void setRegionPicker(BiConsumer<String, Consumer<CalibrationDialog.CapturedSelection>> regionPicker) {
        this.regionPicker = regionPicker;
    }

    /** F10: same as pressing the start / stop button (start still runs the pre-flight check). */
    public void toggleStartStop() {
        startButton.fire();
    }

    public BorderPane getRoot() {
        return root;
    }

    /** One line for the repair trip: its step in words, the abort reason, and whether inputs are only logged. */
    static String routeStatus(com.kotomate.modules.RepairRouteModule m, boolean dryRun) {
        String step = switch (m.step()) {
            case IDLE -> "bekliyor";
            case TOWN -> "town atılıyor";
            case WAIT_ARRIVE -> "town bekleniyor";
            case WALK_ROUTE -> "NPC'ye yürüyor";
            case CLICK_NPC -> "NPC'ye tıklıyor";
            case WAIT_DIALOG -> "diyalog bekleniyor";
            case WAIT_REPAIR_WINDOW -> "tamir penceresi bekleniyor";
            case REPAIR -> "eşyalar tamir ediliyor";
            case CHAT_TPTP -> "sohbete yazıyor";
            case DONE -> "bitti";
            case ABORT -> "durdu: " + m.abortReason();
        };
        return "Tamir rotası: " + step + (dryRun ? " (kuru)" : "");
    }
}
