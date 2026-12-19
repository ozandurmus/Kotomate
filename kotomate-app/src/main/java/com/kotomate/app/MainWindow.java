package com.kotomate.app;

import com.kotomate.app.ui.AutopotView;
import com.kotomate.app.ui.FarmView;
import com.kotomate.app.ui.LootView;
import com.kotomate.app.ui.MageTpView;
import com.kotomate.app.ui.ProfileView;
import com.kotomate.app.ui.RepairView;
import com.kotomate.app.ui.SafetyView;
import com.kotomate.app.ui.UiKit.Section;
import com.kotomate.app.ui.VipView;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.input.WindowControl;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

import static com.kotomate.app.ui.UiKit.field;
import static com.kotomate.app.ui.UiKit.mini;
import static com.kotomate.app.ui.UiKit.muted;
import static com.kotomate.app.ui.UiKit.onCommit;
import static com.kotomate.app.ui.UiKit.noShrink;
import static com.kotomate.app.ui.UiKit.note;
import static com.kotomate.app.ui.UiKit.page;
import static com.kotomate.app.ui.UiKit.section;
import static com.kotomate.app.ui.UiKit.step;
import static com.kotomate.app.ui.UiKit.svg;
import static com.kotomate.app.ui.UiKit.sw;
import static com.kotomate.app.ui.UiKit.tonal;

/**
 * The slim side panel: a fixed header (state, HP / MP, start / stop, setup problems), icon tabs and one page per
 * feature ({@link FarmView}, {@link AutopotView}, {@link MageTpView} ...). It docks to a screen edge at full height so
 * the game stays visible next to it, and folds into a narrow rail of feature switches. While the bot runs, clicking
 * it does not take the keyboard from the game; only a text field or a list does, until the edit is committed. All UI
 * updates run on the FX thread.
 */
public class MainWindow {
    private static final int FARM_VIEW = 0;
    private static final int AUTOPOT_VIEW = 1;
    private static final int REPAIR_VIEW = 3;
    private static final int VIP_VIEW = 4;
    private static final int SAFETY_VIEW = 6;
    /** Panel width, and the width of its folded rail. */
    public static final double PANEL_WIDTH = 360;
    static final double RAIL_WIDTH = 64;
    /** The panel can be narrowed down to this by dragging its inner edge (and widened back up to the max). */
    static final double PANEL_MIN_WIDTH = 260;
    static final double PANEL_MAX_WIDTH = 560;
    /** How close to the inner edge (px) the mouse has to be to grab it. */
    static final double EDGE_GRAB = 6;

    private static final String[] TAB_NAMES = {"Farm", "Pot", "TP", "Tamir", "Kasa", "Loot", "Güvenlik", "Araçlar"};
    private static final String[] TAB_ICONS = {
            "M5 19l10-10M13 5h6v6M5 15l4 4",
            "M9 3h6M10 3v6l-5 9a2 2 0 002 3h10a2 2 0 002-3l-5-9V3",
            "M12 3v7m0 0l-3-3m3 3l3-3M12 21v-7m0 0l-3 3m3-3l3 3M3 12h4M17 12h4",
            "M14 6l4 4M4 20l9-9M13 5l6 6 2-2-6-6z",
            "M4 8l8-4 8 4v8l-8 4-8-4zM4 8l8 4 8-4M12 12v8",
            "M8 8V6a4 4 0 018 0v2M5 8h14l-1 12H6z",
            "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z",
            "M4 7h10M18 7h2M4 17h2M10 17h10M16 5v4M8 15v4"};

    private final AppContext ctx;
    private final StackPane root = new StackPane();
    private final BorderPane full = new BorderPane();
    private final VBox rail = new VBox();
    private final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();
    private final AtomicBoolean previewBusy = new AtomicBoolean();
    private final Preferences prefs = Preferences.userNodeForPackage(MainWindow.class);

    // header
    private final ProgressBar hpBar = new ProgressBar(0);
    private final ProgressBar mpBar = new ProgressBar(0);
    private final Label hpLabel = new Label("--%");
    private final Label mpLabel = new Label("--%");
    private final Button startButton = new Button("BAŞLAT · F10");
    private final Button pauseButton = new Button("Duraklat · F12");
    private final Label statusLabel = new Label("");
    private final Label stateChip = new Label("HAZIR");
    private final Circle stateDot = new Circle(5, Color.web("#71717a"));
    private final Label dryRunChip = new Label("KURU");
    private final Label lastLabel = new Label("Son işlem: —");
    private final Button bannerChip = new Button();
    private final VBox banner = new VBox(4);

    // rail
    private final Circle railDot = new Circle(6, Color.web("#71717a"));
    private final Button railStart = new Button("▶");
    private final Label railHp = new Label("--");
    private final Label railMp = new Label("--");
    private final Map<AppContext.Feature, Button> railSwitches = new EnumMap<>(AppContext.Feature.class);
    /** Index of the "Araçlar" tab: never hidden (its settings bring the others back). */
    static final int TOOLS_VIEW = 7;
    /** The header's HP / MP bars, hidden from "Araçlar → Sekmeler". */
    private Node vitalsNode;
    private final Label hiddenOnLabel = new Label();

    // tabs + pages
    private final List<Button> navButtons = new ArrayList<>();
    private final StackPane content = new StackPane();
    private final List<Node> pages = new ArrayList<>();
    private final List<ProfileView> profileViews = new ArrayList<>();
    private final AutopotView autopotView;
    private final RepairView repairView;
    private final VipView vipView;
    private final SafetyView safetyView;
    private Stage stage;
    private boolean railMode;
    private boolean editing;
    private double dragX;
    private double dragY;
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
        BiConsumer<String, Consumer<CalibrationDialog.CapturedSelection>> pickBox = (title, cb) -> {
            if (regionPicker != null) regionPicker.accept(title, cb);
        };
        Map<AppContext.Feature, AppContext.Hotkey> keys = ctx.featureHotkeys();
        FarmView farm = farmView = new FarmView(ctx, sink, () -> run(onPickMob), () -> run(onPickNovaPoint),
                () -> run(onPickCoordRegion), pick, key(keys, AppContext.Feature.FARM));
        autopotView = new AutopotView(ctx, sink, bar -> accept(onPickBar, bar), pick, key(keys, AppContext.Feature.POT));
        MageTpView tp = new MageTpView(ctx, sink, () -> run(onPickChatRegion), nick -> accept(onPickPartySlot, nick),
                () -> run(onPickPartyRegion), key(keys, AppContext.Feature.TP));
        repairView = new RepairView(ctx, sink, pick, key(keys, AppContext.Feature.RPR));
        vipView = new VipView(ctx, sink, pick, key(keys, AppContext.Feature.VIP));
        LootView loot = new LootView(ctx, sink, pickBox, pick, key(keys, AppContext.Feature.LOOT));
        safetyView = new SafetyView(ctx, sink, pick);
        profileViews.addAll(List.of(farm, autopotView, tp, repairView, vipView, loot, safetyView));
        for (ProfileView v : profileViews) pages.add(v.node());
        pages.add(buildToolsPage(keys));
        content.getChildren().addAll(pages);

        full.getStyleClass().add("km-root");
        rail.getStyleClass().add("km-root");
        full.setTop(new VBox(buildHeader(), buildTabs()));
        full.setCenter(content);
        lastLabel.setWrapText(true);
        statusLabel.setWrapText(true);
        VBox footer = new VBox(2, statusLabel, lastLabel);
        footer.getStyleClass().add("km-footer");
        full.setBottom(footer);
        buildRail(keys);
        applyTabVisibility();
        rail.setVisible(false);
        rail.setManaged(false);
        root.getChildren().addAll(full, rail);

        refreshFromProfile(ctx.profile());
        ctx.addProfileListener(p -> {
            if (!committing) Platform.runLater(() -> refreshFromProfile(p));
            else Platform.runLater(this::updateDots);
        });
        select(startView(prefs.getInt("view", 0)));
        refreshKeyLabels();
        setStatusText("");
        if (publisher != null) publisher.subscribe(this::updateStatus);
        startLivePreview();
    }

    private static String key(Map<AppContext.Feature, AppContext.Hotkey> keys, AppContext.Feature f) {
        AppContext.Hotkey h = keys.get(f);
        return h == null ? "" : h.toString();
    }

    private static void run(Runnable r) {
        if (r != null) r.run();
    }

    private static <T> void accept(Consumer<T> c, T value) {
        if (c != null) c.accept(value);
    }

    // ---- build --------------------------------------------------------------------------------

    private VBox buildHeader() {
        stateChip.getStyleClass().add("km-state");
        noShrink(stateChip);
        dryRunChip.getStyleClass().add("km-chip");
        noShrink(dryRunChip);
        dryRunChip.setTooltip(new Tooltip("Kuru çalıştırma açık: oyuna tuş gönderilmiyor (Güvenlik sekmesi)"));
        dryRunChip.setOnMouseClicked(e -> select(SAFETY_VIEW));
        Button fold = iconButton("»", "Şeride küçült", () -> setRail(true));
        Button minimise = iconButton("–", "Simge durumuna küçült", () -> {
            if (stage != null) stage.setIconified(true);
        });
        Button close = iconButton("✕", "Kotomate'i kapat", Platform::exit);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(8, stateDot, stateChip, dryRunChip, spacer, fold, minimise, close);
        top.setAlignment(Pos.CENTER_LEFT);
        makeDraggable(top);
        Tooltip.install(stateChip, new Tooltip("Sürükleyerek taşıyın"));

        hpBar.getStyleClass().add("km-hp");
        mpBar.getStyleClass().add("km-mp");
        Label hp = new Label("HP");
        Label mp = new Label("MP");
        hp.getStyleClass().add("km-vital-name");
        mp.getStyleClass().add("km-vital-name");
        hpLabel.getStyleClass().add("km-vital-value");
        mpLabel.getStyleClass().add("km-vital-value");
        GridPane vitals = new GridPane();
        vitals.setHgap(8);
        vitals.setVgap(6);
        vitals.addRow(0, hp, hpBar, hpLabel);
        vitals.addRow(1, mp, mpBar, mpLabel);
        ColumnConstraints name = new ColumnConstraints(22);
        ColumnConstraints bar = new ColumnConstraints();
        bar.setHgrow(Priority.ALWAYS);
        bar.setFillWidth(true);
        ColumnConstraints value = new ColumnConstraints(40);
        value.setHalignment(javafx.geometry.HPos.RIGHT);
        vitals.getColumnConstraints().addAll(name, bar, value);
        hpBar.setMaxWidth(Double.MAX_VALUE);
        mpBar.setMaxWidth(Double.MAX_VALUE);

        startButton.getStyleClass().add("km-start");
        HBox.setHgrow(startButton, Priority.ALWAYS);
        startButton.setOnAction(e -> {
            if (running) {
                run(onStop);
                setRunning(false);
            } else if (onStart == null || onStart.getAsBoolean()) {
                setRunning(true);
            }
        });
        pauseButton.getStyleClass().add("km-pause");
        pauseButton.setMinWidth(120);
        pauseButton.setDisable(true);
        pauseButton.setOnAction(e -> run(paused ? onResume : onPause));
        HBox actions = new HBox(8, startButton, pauseButton);

        bannerChip.getStyleClass().add("km-banner-chip");
        bannerChip.setMaxWidth(Double.MAX_VALUE);
        banner.getStyleClass().add("km-banner");
        banner.setVisible(false);
        banner.setManaged(false);
        bannerChip.setOnAction(e -> {
            boolean show = !banner.isVisible();
            banner.setVisible(show);
            banner.setManaged(show);
            paintBannerChip();
        });
        vitalsNode = vitals;
        VBox header = new VBox(top, vitals, actions, bannerChip, banner);
        header.getStyleClass().add("km-header");
        return header;
    }

    private static Button iconButton(String text, String tip, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("km-icon-button");
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> action.run());
        return b;
    }

    private HBox buildTabs() {
        HBox bar = new HBox(2);
        bar.getStyleClass().add("km-tabs");
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            Button b = new Button(TAB_NAMES[i], svg(TAB_ICONS[i], 18));
            b.getStyleClass().add("km-tab");
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            b.setOnAction(e -> select(idx));
            navButtons.add(b);
            bar.getChildren().add(b);
        }
        return bar;
    }

    /** The tab a feature's settings are on (its rail switch hides with the tab). */
    public static int tabOf(AppContext.Feature f) {
        return switch (f) {
            case FARM -> 0;
            case POT, MINOR -> 1;
            case TP -> 2;
            case RPR, SILAH -> 3;
            case VIP -> 4;
            case LOOT -> 5;
        };
    }

    /** True when the tab is turned off in "Araçlar → Sekmeler" (Araçlar itself never is). */
    public boolean tabHidden(int index) {
        return index != TOOLS_VIEW && prefs.getBoolean("tab.hide." + TAB_NAMES[index], false);
    }

    /** Shows only the chosen tabs (and their rail switches) and, if chosen, the HP / MP bars. */
    private void applyTabVisibility() {
        for (int i = 0; i < navButtons.size(); i++) {
            boolean show = !tabHidden(i);
            navButtons.get(i).setVisible(show);
            navButtons.get(i).setManaged(show);
        }
        for (var e : railSwitches.entrySet()) {
            boolean show = !tabHidden(tabOf(e.getKey()));
            e.getValue().setVisible(show);
            e.getValue().setManaged(show);
        }
        boolean vitals = prefs.getBoolean("show.vitals", true);
        if (vitalsNode != null) {
            vitalsNode.setVisible(vitals);
            vitalsNode.setManaged(vitals);
        }
        for (Label l : List.of(railHp, railMp)) {
            l.setVisible(vitals);
            l.setManaged(vitals);
        }
        if (tabHidden(selectedView)) select(startView(selectedView));
    }

    /** {@code wanted} when it is shown, else the first tab shown (Araçlar is never hidden). */
    int startView(int wanted) {
        if (wanted >= 0 && wanted < TAB_NAMES.length && !tabHidden(wanted)) return wanted;
        for (int i = 0; i < TAB_NAMES.length; i++) if (!tabHidden(i)) return i;
        return TOOLS_VIEW;
    }

    private void buildRail(Map<AppContext.Feature, AppContext.Hotkey> keys) {
        rail.getStyleClass().add("km-rail");
        railStart.getStyleClass().add("km-rail-start");
        railStart.setTooltip(new Tooltip("Başlat / Durdur (" + ctx.startHotkey() + ")"));
        railStart.setOnAction(e -> startButton.fire());
        railHp.getStyleClass().add("km-rail-value");
        railMp.getStyleClass().add("km-rail-value");
        railHp.setStyle("-fx-text-fill: #ff8589;");
        railMp.setStyle("-fx-text-fill: #8fb4ff;");
        Region drag = new Region();
        drag.setMinHeight(14);
        StackPane grip = new StackPane(drag, railDot);
        makeDraggable(grip);
        rail.getChildren().addAll(grip, railStart, railHp, railMp);
        Map<AppContext.Feature, String> icons = new EnumMap<>(AppContext.Feature.class);
        icons.put(AppContext.Feature.POT, TAB_ICONS[1]);
        icons.put(AppContext.Feature.MINOR, "M12 5v14M5 12h14");
        icons.put(AppContext.Feature.FARM, TAB_ICONS[0]);
        icons.put(AppContext.Feature.TP, TAB_ICONS[2]);
        icons.put(AppContext.Feature.RPR, TAB_ICONS[3]);
        icons.put(AppContext.Feature.VIP, TAB_ICONS[4]);
        icons.put(AppContext.Feature.SILAH, "M6 18L18 6M15 5l4 4M5 15l4 4");
        icons.put(AppContext.Feature.LOOT, TAB_ICONS[5]);
        for (AppContext.Feature f : AppContext.Feature.values()) {
            Button b = new Button(f.label(), svg(icons.get(f), 18));
            b.getStyleClass().add("km-rail-button");
            AppContext.Hotkey hk = keys.get(f);
            b.setTooltip(new Tooltip(f.label() + " aç / kapat" + (hk == null ? "" : " (" + hk + ")")));
            b.setOnAction(e -> Thread.ofVirtual().start(() -> ctx.toggleFeature(f)));
            railSwitches.put(f, b);
            rail.getChildren().add(b);
        }
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        Button unfold = iconButton("«", "Paneli aç", () -> setRail(false));
        unfold.setPrefWidth(50);
        rail.getChildren().addAll(grow, unfold);
    }

    /** "Araçlar" page: map, coordinate, the repair trip, how the panel sits on the screen, and the hot keys. */
    private Node buildToolsPage(Map<AppContext.Feature, AppContext.Hotkey> keys) {
        Button mapBox = tonal("Haritayı aç", () -> {
            if (mapWindow == null) mapWindow = new com.kotomate.app.map.MapWindow(ctx);
            mapWindow.show();
        });
        Button coordPick = mini("Seç", () -> run(onPickCoordRegion));
        coordLive.setWrapText(true);
        coordLive.getStyleClass().add("km-hint");
        Timeline coordTicker = new Timeline(new KeyFrame(Duration.millis(1000), e -> requestCoordLive()));
        coordTicker.setCycleCount(Timeline.INDEFINITE);
        coordTicker.play();
        Section map = section("tools.map", "Harita ve koordinat", true,
                step("Koordinat alanı (ekrandaki koordinat yazısı)", null, coordPick), coordLive, mapBox);

        Button routeBox = tonal("Tamir rotasını başlat", () -> { });
        Label routeState = note("Tamir rotası: bekliyor");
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
            routeBox.setText(active ? "Tamir rotasını durdur" : "Tamir rotasını başlat");
            if (active || m.step() == com.kotomate.modules.RepairRouteModule.Step.DONE
                    || m.step() == com.kotomate.modules.RepairRouteModule.Step.ABORT) {
                routeState.setText(routeStatus(m, ctx.profile().safety().dryRun()));
            }
        }));
        routeTicker.setCycleCount(Timeline.INDEFINITE);
        routeTicker.play();
        Section route = section("tools.route", "Tamir rotası", true, routeBox, routeState,
                note("Town atar, NPC'ye yürür, eşyaları tamir eder ve geri döner."));

        CheckBox onTop = new CheckBox("Panel her zaman üstte");
        onTop.setSelected(prefs.getBoolean("onTop", true));
        onTop.setOnAction(e -> {
            prefs.putBoolean("onTop", onTop.isSelected());
            if (stage != null) stage.setAlwaysOnTop(onTop.isSelected());
        });
        CheckBox regionsBox = new CheckBox("Seçili bölgeleri ekranda göster");
        regionsBox.selectedProperty().addListener((o, a, on) -> accept(onToggleRegions, on));
        Button side = tonal("Diğer kenara taşı", () -> {
            prefs.putBoolean("left", !prefs.getBoolean("left", false));
            prefs.remove("x");
            dock();
        });
        Section view = section("tools.view", "Görünüm", true, sw(onTop), sw(regionsBox), side,
                note("Üstteki durum satırından sürükleyerek taşınır. İç kenarından (sağdaysa sol kenar) "
                        + "sürükleyerek daraltılır. » ile ince şeride küçülür."));

        var ic = ctx.inputConfig();
        javafx.scene.control.TextField settle = new javafx.scene.control.TextField(Long.toString(ic.clickSettleMs()));
        javafx.scene.control.TextField hold = new javafx.scene.control.TextField(Long.toString(ic.clickHoldMs()));
        Runnable saveClick = () -> {
            var c = ctx.inputConfig();
            var n = new com.kotomate.core.config.InputConfig(
                    (long) com.kotomate.app.ui.UiKit.parseD(settle.getText(), c.clickSettleMs()),
                    (long) com.kotomate.app.ui.UiKit.parseD(hold.getText(), c.clickHoldMs()));
            ctx.setInputConfig(n);
            settle.setText(Long.toString(n.clickSettleMs()));
            hold.setText(Long.toString(n.clickHoldMs()));
        };
        for (javafx.scene.control.TextField t : java.util.List.of(settle, hold)) {
            t.setPrefColumnCount(5);
            com.kotomate.app.ui.UiKit.onCommit(t, saveClick);
        }
        Section click = section("tools.click", "Tıklama", false,
                com.kotomate.app.ui.UiKit.field("Üstünde bekle (ms)", settle),
                com.kotomate.app.ui.UiKit.field("Basılı tut (ms)", hold),
                note("Oyun hızlı tıklamayı almaz. Kasa, tamir ve loot tıklamaları önce imleci hedefte bekletir, "
                        + "sonra tuşu bu kadar basılı tutar. Önerilen: 250 / 120."));

        VBox tabChoices = new VBox(6);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            if (i == TOOLS_VIEW) continue;
            final String name = TAB_NAMES[i];
            CheckBox c = new CheckBox(name);
            c.setSelected(!prefs.getBoolean("tab.hide." + name, false));
            c.setOnAction(e -> {
                prefs.putBoolean("tab.hide." + name, !c.isSelected());
                applyTabVisibility();
                updateDots();
            });
            tabChoices.getChildren().add(sw(c));
        }
        CheckBox vitalsBox = new CheckBox("Üstte HP / MP çubukları");
        vitalsBox.setSelected(prefs.getBoolean("show.vitals", true));
        vitalsBox.setOnAction(e -> {
            prefs.putBoolean("show.vitals", vitalsBox.isSelected());
            applyTabVisibility();
        });
        hiddenOnLabel.setWrapText(true);
        hiddenOnLabel.getStyleClass().add("km-hint");
        hiddenOnLabel.setStyle("-fx-text-fill: #e3a33b;");
        Section tabs = section("tools.tabs", "Sekmeler", false, tabChoices, sw(vitalsBox), hiddenOnLabel,
                note("Kullanmadığın sekmeyi kapat, menüden kalkar. Sadece görünüşü sadeleştirir: kapalı sekmenin "
                        + "özelliği açıksa çalışmaya devam eder, ayarları silinmez."));

        String kill = ctx.killKeyText();
        VBox hot = new VBox(4);
        TextField startKeyField = new TextField(String.valueOf(ctx.startHotkey()));
        TextField stopKeyField = new TextField(String.valueOf(ctx.stopHotkey()));
        Label keyMsg = muted("");
        keyMsg.setWrapText(true);
        for (TextField tf : List.of(startKeyField, stopKeyField)) {
            tf.setPrefColumnCount(6);
            boolean start = tf == startKeyField;
            onCommit(tf, () -> {
                String raw = tf.getText();
                Thread.ofVirtual().start(() -> {
                    String msg = ctx.setStartStopKey(start, raw);
                    Platform.runLater(() -> {
                        keyMsg.setText(msg);
                        startKeyField.setText(String.valueOf(ctx.startHotkey()));
                        stopKeyField.setText(String.valueOf(ctx.stopHotkey()));
                        refreshKeyLabels();
                    });
                });
            });
        }
        hot.getChildren().add(field("Başlat / Durdur", startKeyField));
        hot.getChildren().add(field("Duraklat (acil durdur)", stopKeyField));
        hot.getChildren().add(keyMsg);
        if (!kill.isEmpty()) hot.getChildren().add(field("Durdur / Devam", muted(kill)));
        for (AppContext.Feature f : AppContext.Feature.values()) {
            AppContext.Hotkey hk = keys.get(f);
            if (hk != null) hot.getChildren().add(field(f.label() + " aç / kapat", muted(hk.toString())));
        }
        Section hotkeys = section("tools.keys", "Kısayollar", false, hot,
                note("Başlat ve Duraklat tuşunu kutuya yazıp Enter'a bas (örn. F9, Alt+0, X1 = farenin yan "
                        + "tuşu). Diğerleri ~/.kotomate/hotkeys.properties dosyasından değiştirilir."));
        return page("Araçlar", "", null, map.node(), route.node(), view.node(), tabs.node(), click.node(),
                hotkeys.node());
    }

    private void select(int index) {
        selectedView = index;
        prefs.putInt("view", index); // the panel opens on it next time
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisible(i == index);
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).getStyleClass().remove("km-tab-selected");
            if (i == index) navButtons.get(i).getStyleClass().add("km-tab-selected");
        }
    }

    // ---- window ---------------------------------------------------------------------------------

    /** Binds the panel to its (undecorated) stage: size, screen edge, always on top and the focus rules. */
    public void attach(Stage stage) {
        this.stage = stage;
        stage.setAlwaysOnTop(prefs.getBoolean("onTop", true));
        dock();
        Scene scene = stage.getScene();
        installEdgeResize(scene);
        // While the bot runs the panel does not take the keyboard; a text field or a list borrows it for one edit.
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (running && !editing && isEditor(e.getTarget())) {
                editing = true;
                WindowControl.setNoActivate(stage.getTitle(), false);
                WindowControl.activate(stage.getTitle());
            }
        });
        scene.addEventFilter(ActionEvent.ACTION, e -> {
            if (running && editing && isEditor(e.getTarget())) Platform.runLater(this::giveFocusBack);
        });
        stage.focusedProperty().addListener((o, was, now) -> {
            if (!now && running && editing) {
                editing = false;
                WindowControl.setNoActivate(stage.getTitle(), true);
            }
        });
    }

    private void giveFocusBack() {
        if (!running || stage == null) return;
        editing = false;
        root.requestFocus();
        WindowControl.setNoActivate(stage.getTitle(), true);
        Thread.ofVirtual().start(WindowControl::activateGame);
    }

    private static boolean isEditor(Object target) {
        for (Node n = target instanceof Node t ? t : null; n != null; n = n.getParent()) {
            if (n instanceof TextInputControl || n instanceof ComboBoxBase<?>) return true;
        }
        return false;
    }

    /** Full height at the remembered spot, by default against the right (or left) edge of the main screen. */
    private void dock() {
        if (stage == null) return;
        double w = railMode ? RAIL_WIDTH : panelWidth();
        Rectangle2D main = Screen.getPrimary().getVisualBounds();
        double x = prefs.getDouble("x", Double.NaN);
        Rectangle2D b = main;
        if (!Double.isNaN(x)) {
            for (Screen s : Screen.getScreens()) {
                Rectangle2D v = s.getVisualBounds();
                if (x + w / 2 >= v.getMinX() && x + w / 2 < v.getMaxX()) b = v;
            }
        }
        boolean left = prefs.getBoolean("left", false);
        if (Double.isNaN(x)) x = left ? b.getMinX() : b.getMaxX() - w;
        x = Math.max(b.getMinX(), Math.min(x, b.getMaxX() - w));
        stage.setWidth(w);
        stage.setHeight(b.getHeight());
        stage.setX(x);
        stage.setY(b.getMinY());
    }

    private void makeDraggable(Node grip) {
        grip.setOnMousePressed(e -> {
            if (stage == null) return;
            dragX = e.getScreenX() - stage.getX();
            dragY = e.getScreenY() - stage.getY();
        });
        grip.setOnMouseDragged(e -> {
            if (stage != null) stage.setX(e.getScreenX() - dragX);
        });
        grip.setOnMouseReleased(e -> {
            if (stage == null) return;
            // Remember the right edge for a right-docked panel, so the rail and the panel share that edge.
            Rectangle2D b = Screen.getPrimary().getVisualBounds();
            for (Screen s : Screen.getScreens()) {
                Rectangle2D v = s.getVisualBounds();
                double mid = stage.getX() + stage.getWidth() / 2;
                if (mid >= v.getMinX() && mid < v.getMaxX()) b = v;
            }
            boolean left = stage.getX() + stage.getWidth() / 2 < b.getMinX() + b.getWidth() / 2;
            prefs.putBoolean("left", left);
            if (Math.abs(stage.getX() - b.getMinX()) < 24 || Math.abs(stage.getX() + stage.getWidth() - b.getMaxX()) < 24) {
                prefs.remove("x");
                if (!left) prefs.putDouble("x", b.getMaxX() - stage.getWidth());
                else prefs.putDouble("x", b.getMinX());
            } else {
                prefs.putDouble("x", stage.getX());
            }
            dock();
        });
    }

    /** The panel's width as last dragged, kept between runs. */
    double panelWidth() {
        return clampWidth(prefs.getDouble("width", PANEL_WIDTH));
    }

    public static double clampWidth(double w) {
        if (Double.isNaN(w)) return PANEL_WIDTH;
        return Math.max(PANEL_MIN_WIDTH, Math.min(PANEL_MAX_WIDTH, w));
    }

    /**
     * Width a drag of the inner edge gives: on a right-docked panel the left edge moves (dragging it right narrows),
     * on a left-docked one the right edge.
     */
    public static double draggedWidth(double startWidth, double startScreenX, double screenX, boolean dockedLeft) {
        double dx = screenX - startScreenX;
        return clampWidth(dockedLeft ? startWidth + dx : startWidth - dx);
    }

    private double resizeStartX = Double.NaN;
    private double resizeStartW;
    private double resizeRightEdge;

    private boolean onInnerEdge(double sceneX) {
        if (stage == null || railMode) return false;
        boolean left = prefs.getBoolean("left", false);
        return left ? sceneX >= stage.getWidth() - EDGE_GRAB : sceneX <= EDGE_GRAB;
    }

    /** Dragging the inner edge (the left edge of a right-docked panel) narrows or widens the panel. */
    private void installEdgeResize(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, e ->
                scene.setCursor(onInnerEdge(e.getSceneX()) ? javafx.scene.Cursor.H_RESIZE : null));
        scene.addEventFilter(MouseEvent.MOUSE_EXITED_TARGET, e -> {
            if (Double.isNaN(resizeStartX)) scene.setCursor(null);
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, e -> {
            if (!onInnerEdge(e.getSceneX())) return;
            resizeStartX = e.getScreenX();
            resizeStartW = stage.getWidth();
            resizeRightEdge = stage.getX() + stage.getWidth();
            e.consume();
        });
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, e -> {
            if (Double.isNaN(resizeStartX)) return;
            boolean left = prefs.getBoolean("left", false);
            double w = draggedWidth(resizeStartW, resizeStartX, e.getScreenX(), left);
            stage.setWidth(w);
            if (!left) stage.setX(resizeRightEdge - w);
            e.consume();
        });
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            if (Double.isNaN(resizeStartX)) return;
            resizeStartX = Double.NaN;
            scene.setCursor(null);
            prefs.putDouble("width", stage.getWidth());
            if (!prefs.getBoolean("left", false)) prefs.putDouble("x", stage.getX());
            dock();
            e.consume();
        });
    }

    /** Folds the panel into the narrow rail (or back), keeping the edge it is docked to. */
    private void setRail(boolean on) {
        if (railMode == on) return;
        double rightEdge = stage == null ? 0 : stage.getX() + stage.getWidth();
        boolean left = prefs.getBoolean("left", false);
        railMode = on;
        full.setVisible(!on);
        full.setManaged(!on);
        rail.setVisible(on);
        rail.setManaged(on);
        if (stage == null) return;
        double w = on ? RAIL_WIDTH : panelWidth();
        if (!left) prefs.putDouble("x", rightEdge - w);
        dock();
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
        boolean[] on = {p.farm().enabled(), p.hpPot().enabled() || p.mpPot().enabled(),
                p.tp() != null && p.tp().enabled(), p.repair().enabled(), p.vip().enabled(),
                ctx.featureOn(AppContext.Feature.LOOT), false, false};
        StringBuilder hiddenOn = new StringBuilder();
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).getStyleClass().remove("km-tab-on");
            if (on[i]) navButtons.get(i).getStyleClass().add("km-tab-on");
            if (on[i] && tabHidden(i)) hiddenOn.append(hiddenOn.isEmpty() ? "" : ", ").append(TAB_NAMES[i]);
        }
        hiddenOnLabel.setText(hiddenOn.isEmpty() ? "" : "Gizli ama açık: " + hiddenOn
                + ". Kapatmak için sekmeyi geri aç ya da kısayolunu kullan.");
        hiddenOnLabel.setVisible(!hiddenOn.isEmpty());
        hiddenOnLabel.setManaged(!hiddenOn.isEmpty());
        for (var e : railSwitches.entrySet()) {
            e.getValue().getStyleClass().remove("km-rail-on");
            if (ctx.featureOn(e.getKey())) e.getValue().getStyleClass().add("km-rail-on");
        }
    }

    /** Blocking setup problems (red) and hints (amber) while the bot is stopped, folded behind one line. */
    private void updateBanner() {
        banner.getChildren().clear();
        if (!running) {
            for (String issue : ctx.preflightIssues()) banner.getChildren().add(bannerLine("✕  " + issue, "km-banner-error"));
            for (String w : ctx.preflightWarnings()) banner.getChildren().add(bannerLine("!  " + w, "km-banner-warn"));
        }
        boolean any = !banner.getChildren().isEmpty();
        bannerChip.setVisible(any);
        bannerChip.setManaged(any);
        if (!any) {
            banner.setVisible(false);
            banner.setManaged(false);
        }
        paintBannerChip();
    }

    private void paintBannerChip() {
        int n = banner.getChildren().size();
        bannerChip.setText(n + " kurulum uyarısı  ·  " + (banner.isVisible() ? "gizle" : "göster"));
    }

    private static Label bannerLine(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add(style);
        return l;
    }

    // ---- status -------------------------------------------------------------------------------

    /** Start / pause button texts with the keys chosen in Araçlar. */
    private void refreshKeyLabels() {
        startButton.setText((running ? "DURDUR · " : "BAŞLAT · ") + ctx.startHotkey());
        if (!paused) pauseButton.setText("Duraklat · " + ctx.stopHotkey());
        railStart.setTooltip(new Tooltip("Başlat / Durdur (" + ctx.startHotkey() + ")"));
    }

    private void setRunning(boolean on) {
        boolean wasRunning = running;
        running = on;
        if (stage != null) {
            if (on && !wasRunning) {
                // Started: the panel stays next to the game but hands the keyboard back to it.
                editing = false;
                WindowControl.setNoActivate(stage.getTitle(), true);
                Thread.ofVirtual().start(WindowControl::activateGame);
            } else if (!on) {
                editing = false;
                WindowControl.setNoActivate(stage.getTitle(), false);
            }
        }
        refreshKeyLabels();
        startButton.getStyleClass().remove("km-start-stop");
        railStart.getStyleClass().remove("km-rail-stop");
        railStart.setText(on ? "■" : "▶");
        if (on) {
            startButton.getStyleClass().add("km-start-stop");
            railStart.getStyleClass().add("km-rail-stop");
        }
        pauseButton.setDisable(!on);
        if (!on) {
            pendingSnapshot.set(null);
            paused = false;
            pauseButton.setText("Duraklat · " + ctx.stopHotkey());
            hpBar.setProgress(0);
            mpBar.setProgress(0);
            hpLabel.setText("--%");
            mpLabel.setText("--%");
            railHp.setText("--");
            railMp.setText("--");
            setStatusText("");
            setStateChip(null);
        } else {
            setStateChip(FSMState.MONITORING);
        }
        updateDots();
    }

    /** The alert line above "last action": why the bot paused; hidden while there is nothing to say. */
    private void setStatusText(String text) {
        boolean show = text != null && !text.isEmpty();
        statusLabel.setText(show ? text : "");
        statusLabel.setVisible(show);
        statusLabel.setManaged(show);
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
        boolean hasHp = s.bar("hp").isPresent(), hasMp = s.bar("mp").isPresent();
        hpBar.setProgress(hp);
        mpBar.setProgress(mp);
        hpLabel.setText(hasHp ? Math.round(hp * 100) + "%" : "--%");
        mpLabel.setText(hasMp ? Math.round(mp * 100) + "%" : "--%");
        railHp.setText(hasHp ? Long.toString(Math.round(hp * 100)) : "--");
        railMp.setText(hasMp ? Long.toString(Math.round(mp * 100)) : "--");
        paused = s.state() == FSMState.PAUSED;
        pauseButton.setText(paused ? "Devam" : "Duraklat · " + ctx.stopHotkey());
        String reason = ctx.pauseReason();
        setStatusText(reason == null ? "" : (paused ? "Durduruldu: " : "") + reason
                + (ctx.killKeyText().isEmpty() ? "" : "  (" + ctx.killKeyText() + " = Devam)"));
        statusLabel.getStyleClass().remove("km-status-alert");
        if (reason != null) statusLabel.getStyleClass().add("km-status-alert");
        setStateChip(s.state());
        String l = ctx.lastAction();
        lastLabel.setText("Son işlem: " + (l == null || l.isEmpty() ? "—" : l));
    }

    private void setStateChip(FSMState state) {
        stateChip.setText(stateText(state));
        stateChip.getStyleClass().remove("km-state-alert");
        if (state == FSMState.PAUSED) stateChip.getStyleClass().add("km-state-alert");
        Color c = Color.web(state == null || state == FSMState.IDLE ? "#71717a"
                : state == FSMState.PAUSED ? "#ef4444" : state == FSMState.ACTING ? "#4c8dff" : "#3ecf8e");
        stateDot.setFill(c);
        railDot.setFill(c);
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

    /** The start key (F10 by default): same as pressing the start / stop button (start still runs the pre-flight check). */
    public void toggleStartStop() {
        startButton.fire();
    }

    public StackPane getRoot() {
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
