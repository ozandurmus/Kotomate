package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.AppContext.Feature;
import com.kotomate.input.WindowControl;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.prefs.Preferences;

/**
 * Always-on-top panel shown over the game while Kotomate runs: state (with the kill switch), HP / MP, a switch for
 * each feature that is on (a feature switched off here stays as a grey switch until the panel closes, so it can be
 * switched back on), the last action, and stop / start-stop / main-window buttons. On Windows it is a "no activate" window, so
 * clicking it never takes the keyboard focus from the game. Its position is remembered.
 */
public final class ControlPanel {
    /** Window title; also how the native window is found to make it non-activating. */
    static final String TITLE = "Kotomate Panel";
    private static final String FEATURE_BASE = "-fx-background-radius: 7; -fx-padding: 5 10 5 10;"
            + " -fx-font-size: 13px; -fx-font-weight: bold; -fx-cursor: hand; -fx-min-width: 104px;"
            + " -fx-alignment: center-left;";
    private static final String ON = "-fx-background-color: #15803d; -fx-text-fill: white;";
    private static final String OFF = "-fx-background-color: #3f3f46; -fx-text-fill: #d4d4d8;";
    private static final String ACTION = "-fx-background-radius: 7; -fx-padding: 5 12 5 12; -fx-font-size: 12px;"
            + " -fx-cursor: hand; -fx-background-color: #27272a; -fx-text-fill: white;"
            + " -fx-border-color: #52525b; -fx-border-radius: 7;";
    private static final String STOP = "-fx-background-radius: 7; -fx-padding: 5 12 5 12; -fx-font-size: 12px;"
            + " -fx-font-weight: bold; -fx-cursor: hand; -fx-background-color: #b91c1c; -fx-text-fill: white;";
    private static final String GO = "-fx-background-radius: 7; -fx-padding: 5 12 5 12; -fx-font-size: 12px;"
            + " -fx-font-weight: bold; -fx-cursor: hand; -fx-background-color: #2563eb; -fx-text-fill: white;";

    private final AppContext ctx;
    private final Runnable onPauseResume;
    private final Runnable onStartStop;
    private final Runnable onMainWindow;
    private final Map<Feature, Button> switches = new EnumMap<>(Feature.class);
    /** Features switched off from this panel since it was opened: kept visible so they can be switched back on. */
    private final Set<Feature> offHere = EnumSet.noneOf(Feature.class);
    private final Label noFeature = new Label("Açık özellik yok");
    private final Circle dot = new Circle(6, Color.web("#71717a"));
    private final Label state = new Label("HAZIR");
    private final ProgressBar hpBar = new ProgressBar(0);
    private final ProgressBar mpBar = new ProgressBar(0);
    private final Label hpText = new Label("--%");
    private final Label mpText = new Label("--%");
    private final Label last = new Label("Son işlem: —");
    private final Button pause = new Button("Durdur");
    private final Button startStop = new Button("Başlat (F10)");
    private final Preferences prefs = Preferences.userNodeForPackage(ControlPanel.class);
    private Stage stage;
    private double dragX;
    private double dragY;

    public ControlPanel(AppContext ctx, Runnable onPauseResume, Runnable onStartStop, Runnable onMainWindow) {
        this.ctx = ctx;
        this.onPauseResume = onPauseResume;
        this.onStartStop = onStartStop;
        this.onMainWindow = onMainWindow;
        ctx.addProfileListener(p -> Platform.runLater(this::refreshSwitches));
    }

    public boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    public void show() {
        if (stage == null) create();
        refreshSwitches();
        stage.show();
        // Clicking the panel must not steal the keyboard from the game.
        WindowControl.makeNoActivate(TITLE);
    }

    public void hide() {
        if (stage != null) stage.hide();
        offHere.clear();
    }

    /** Status from the main window's snapshot rendering (FX thread); hp / mp as "85%" or "--%". */
    public void update(String stateText, boolean paused, boolean running, String hp, String mp, String dryRun) {
        state.setText(dryRun + stateText);
        state.setStyle("-fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: "
                + (paused ? "#f87171;" : "white;"));
        dot.setFill(Color.web(!running ? "#71717a" : paused ? "#ef4444" : "#22c55e"));
        hpText.setText(hp);
        mpText.setText(mp);
        hpBar.setProgress(percent(hp));
        mpBar.setProgress(percent(mp));
        String k = ctx.killKeyText();
        String key = k.isEmpty() ? "" : " (" + k + ")";
        pause.setText(paused ? "Devam" + key : "Durdur" + key);
        pause.setDisable(!running);
        startStop.setText(running ? "Durdur (F10)" : "Başlat (F10)");
        startStop.setStyle(running ? STOP : GO);
        String l = ctx.lastAction();
        last.setText("Son işlem: " + (l == null || l.isEmpty() ? "—" : l));
    }

    private static double percent(String s) {
        try {
            return Math.max(0, Math.min(1, Integer.parseInt(s.replace("%", "").strip()) / 100.0));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private void refreshSwitches() {
        Map<Feature, AppContext.Hotkey> keys = ctx.featureHotkeys();
        boolean any = false;
        for (var e : switches.entrySet()) {
            boolean on = ctx.featureOn(e.getKey());
            if (on) offHere.remove(e.getKey());
            boolean visible = on || offHere.contains(e.getKey());
            any |= visible;
            Button b = e.getValue();
            b.setVisible(visible);
            b.setManaged(visible);
            AppContext.Hotkey hk = keys.get(e.getKey());
            b.setText((on ? "✓ " : "✗ ") + e.getKey().label() + (hk == null ? "" : "  " + hk));
            b.setStyle(FEATURE_BASE + (on ? ON : OFF));
        }
        noFeature.setVisible(!any);
        noFeature.setManaged(!any);
        if (stage != null) stage.sizeToScene();
    }

    private void create() {
        state.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 14px;");
        for (Label l : new Label[]{hpText, mpText}) {
            l.setStyle("-fx-text-fill: #e4e4e7; -fx-font-size: 13px; -fx-font-weight: bold;");
            l.setMinWidth(40);
        }
        hpBar.setPrefSize(80, 12);
        mpBar.setPrefSize(80, 12);
        hpBar.setStyle("-fx-accent: #dc2626; -fx-control-inner-background: #27272a;");
        mpBar.setStyle("-fx-accent: #2563eb; -fx-control-inner-background: #27272a;");
        Label hpName = small("HP");
        Label mpName = small("MP");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(8, dot, state, spacer, hpName, hpBar, hpText, mpName, mpBar, mpText);
        top.setAlignment(Pos.CENTER_LEFT);

        FlowPane features = new FlowPane(6, 6);
        features.setPrefWrapLength(420);
        noFeature.setStyle("-fx-text-fill: #a1a1aa; -fx-font-size: 12px;");
        features.getChildren().add(noFeature);
        for (Feature f : Feature.values()) {
            Button b = new Button(f.label());
            b.setTooltip(new Tooltip(f.label() + " özelliğini aç / kapat"));
            b.setOnAction(e -> {
                if (ctx.featureOn(f)) offHere.add(f);
                Thread.ofVirtual().start(() -> ctx.toggleFeature(f));
            });
            switches.put(f, b);
            features.getChildren().add(b);
        }

        pause.setStyle(ACTION);
        pause.setOnAction(e -> run(onPauseResume));
        startStop.setStyle(GO);
        startStop.setOnAction(e -> run(onStartStop));
        Button main = new Button("Ana Pencere");
        main.setStyle(ACTION);
        main.setOnAction(e -> run(onMainWindow));
        HBox actions = new HBox(6, startStop, pause, main);
        actions.setAlignment(Pos.CENTER_LEFT);

        last.setStyle("-fx-text-fill: #a1a1aa; -fx-font-size: 11px;");
        last.setMaxWidth(420);
        Tooltip.install(state, new Tooltip("Sürükleyerek taşıyın · panele tıklamak oyundaki odağı bozmaz"));

        VBox box = new VBox(8, top, features, actions, last);
        box.setPadding(new Insets(10, 12, 10, 12));
        box.setStyle("-fx-background-color: rgba(18,18,20,0.92); -fx-background-radius: 10;"
                + " -fx-border-color: rgba(255,255,255,0.18); -fx-border-radius: 10;");
        box.setOnMousePressed(e -> {
            dragX = e.getScreenX() - stage.getX();
            dragY = e.getScreenY() - stage.getY();
        });
        box.setOnMouseDragged(e -> {
            stage.setX(e.getScreenX() - dragX);
            stage.setY(e.getScreenY() - dragY);
        });
        box.setOnMouseReleased(e -> {
            prefs.putDouble("x", stage.getX());
            prefs.putDouble("y", stage.getY());
        });

        Scene scene = new Scene(box);
        scene.setFill(Color.TRANSPARENT);
        stage = new Stage(StageStyle.TRANSPARENT);
        stage.setTitle(TITLE);
        stage.setAlwaysOnTop(true);
        stage.setScene(scene);
        stage.setX(prefs.getDouble("x", 20));
        stage.setY(prefs.getDouble("y", 120));
    }

    private static Label small(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-text-fill: #a1a1aa; -fx-font-size: 11px;");
        return l;
    }

    private static void run(Runnable r) {
        if (r != null) r.run();
    }
}
