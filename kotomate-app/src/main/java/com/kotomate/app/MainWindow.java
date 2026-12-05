package com.kotomate.app;

import com.kotomate.app.ui.AutopotView;
import com.kotomate.app.ui.FarmView;
import com.kotomate.app.ui.MageTpView;
import com.kotomate.app.ui.MiniHud;
import com.kotomate.app.ui.ProfileView;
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
import javafx.scene.control.Tooltip;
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
    private static final int AUTOPOT_VIEW = 1;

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
    private final Label queueLabel = new Label("Kuyruk: 0");
    private final VBox banner = new VBox(4);

    // sidebar + pages
    private final VBox sidebar = new VBox();
    private final Label farmDot = dot();
    private final Label potDot = dot();
    private final Label tpDot = dot();
    private final List<Button> navButtons = new ArrayList<>();
    private final StackPane content = new StackPane();
    private final List<Node> pages = new ArrayList<>();
    private final List<ProfileView> profileViews = new ArrayList<>();
    private final AutopotView autopotView;
    private final MiniHud hud = new MiniHud();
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
    private Consumer<String> onPickPartySlot;

    public MainWindow(AppContext ctx, SnapshotPublisher publisher) {
        this.ctx = ctx;
        Consumer<Profile> sink = this::push;
        FarmView farm = new FarmView(ctx, sink, () -> run(onPickMob), () -> run(onPickNovaPoint));
        autopotView = new AutopotView(ctx, sink, bar -> accept(onPickBar, bar));
        MageTpView tp = new MageTpView(ctx, sink, () -> run(onPickChatRegion), nick -> accept(onPickPartySlot, nick));
        profileViews.addAll(List.of(farm, autopotView, tp));
        for (ProfileView v : profileViews) pages.add(v.node());
        pages.add(placeholder("Rpr & Değiştir"));
        pages.add(placeholder("VIP Kasa"));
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
        HBox bar = new HBox(12, toggle, appTitle, spacer, stateChip, startButton, pauseButton);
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
        String[] names = {"Farm", "Autopot", "Mage TP", "Rpr & Değiştir", "VIP Kasa"};
        boolean[] soon = {false, false, false, true, true};
        Label[] dots = {farmDot, potDot, tpDot, null, null};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = new Button(names[i]);
            b.getStyleClass().add("km-nav");
            if (soon[i]) {
                b.getStyleClass().add("km-nav-soon");
                b.setTooltip(new Tooltip("Yakında"));
            }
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
        CheckBox hudBox = new CheckBox("Mini HUD");
        hudBox.selectedProperty().addListener((o, a, on) -> hud.setVisible(on, stylesheets()));
        CheckBox regionsBox = new CheckBox("Bölgeleri Göster");
        regionsBox.selectedProperty().addListener((o, a, on) -> accept(onToggleRegions, on));
        Label hint = new Label("F12 = Acil Durdur");
        hint.getStyleClass().add("km-hint");
        VBox viewBox = new VBox(8, viewTitle, hudBox, regionsBox, hint);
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

    private static Node placeholder(String name) {
        return new VBox(card(title(name), muted("Bu özellik henüz hazır değil (sonraki faz).")));
    }

    private void select(int index) {
        selectedView = index;
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisible(i == index);
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).getStyleClass().remove("km-nav-selected");
            if (i == index) navButtons.get(i).getStyleClass().add("km-nav-selected");
        }
    }

    // ---- live bar preview ---------------------------------------------------------------------

    /** Polls the HP/MP regions ~3x per second while the Autopot view is open, so calibration can be verified live. */
    private void startLivePreview() {
        Timeline tl = new Timeline(new KeyFrame(Duration.millis(350), e -> requestPreview()));
        tl.setCycleCount(Animation.INDEFINITE);
        tl.play();
    }

    private void requestPreview() {
        if (selectedView != AUTOPOT_VIEW || root.getScene() == null || root.getScene().getWindow() == null
                || !root.getScene().getWindow().isShowing()) return;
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
        farmDot.setVisible(running && p.farm().enabled());
        potDot.setVisible(running && (p.hpPot().enabled() || p.mpPot().enabled()));
        tpDot.setVisible(running && p.tp() != null && p.tp().enabled());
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

    private void setRunning(boolean on) {
        running = on;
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
        statusLabel.setText("Çerçeve " + s.frameIndex());
        setStateChip(s.state());
        hud.setText(stateText(s.state()) + " | HP " + hpText + " | MP " + mpText + " | F12");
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
            case PAUSED -> "DURAKLATILDI";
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

    public void setOnPickChatRegion(Runnable onPickChatRegion) {
        this.onPickChatRegion = onPickChatRegion;
    }

    public void setOnPickPartySlot(Consumer<String> onPickPartySlot) {
        this.onPickPartySlot = onPickPartySlot;
    }

    public BorderPane getRoot() {
        return root;
    }
}
