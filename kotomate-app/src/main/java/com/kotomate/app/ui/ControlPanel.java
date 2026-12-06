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
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.EnumMap;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * Small always-on-top panel shown over the game while Kotomate runs: state, HP / MP, one switch per feature, the last
 * action, and pause / start-stop / main-window buttons. On Windows it is made a "no activate" window, so clicking it
 * never takes the keyboard focus from the game. Its position is remembered.
 */
public final class ControlPanel {
    /** Window title; also how the native window is found to make it non-activating. */
    static final String TITLE = "Kotomate Panel";
    private static final String ON = "-fx-background-color: #16a34a; -fx-text-fill: white;";
    private static final String OFF = "-fx-background-color: #3f3f46; -fx-text-fill: #a1a1aa;";
    private static final String BTN = "-fx-background-radius: 6; -fx-padding: 2 8 2 8; -fx-font-size: 11px;"
            + " -fx-cursor: hand;";

    private final AppContext ctx;
    private final Runnable onPauseResume;
    private final Runnable onStartStop;
    private final Runnable onMainWindow;
    private final Map<Feature, Button> switches = new EnumMap<>(Feature.class);
    private final Label state = new Label("HAZIR");
    private final Label vitals = new Label("HP --  MP --");
    private final Label last = new Label("");
    private final Button pause = new Button("⏸");
    private final Button startStop = new Button("■");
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
    }

    /** Status line from the main window's snapshot rendering (FX thread). */
    public void update(String stateText, boolean paused, boolean running, String hp, String mp, String dryRun) {
        state.setText(dryRun + stateText);
        vitals.setText("HP " + hp + "  MP " + mp);
        pause.setText(paused ? "▶" : "⏸");
        pause.setDisable(!running);
        startStop.setText(running ? "■" : "▶");
        startStop.setTooltip(new Tooltip(running ? "Durdur (F10)" : "Başlat (F10)"));
        String l = ctx.lastAction();
        last.setText(l == null || l.isEmpty() ? "" : "Son: " + l);
    }

    private void refreshSwitches() {
        for (var e : switches.entrySet()) {
            boolean on = ctx.featureOn(e.getKey());
            e.getValue().setStyle(BTN + (on ? ON : OFF));
        }
    }

    private void create() {
        state.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        vitals.setStyle("-fx-text-fill: #e4e4e7; -fx-font-size: 12px;");
        last.setStyle("-fx-text-fill: #a1a1aa; -fx-font-size: 10px;");
        last.setMaxWidth(380);

        for (Button b : new Button[]{pause, startStop}) b.setStyle(BTN + OFF);
        pause.setTooltip(new Tooltip("Duraklat / Devam (F12 / F11)"));
        pause.setOnAction(e -> run(onPauseResume));
        startStop.setOnAction(e -> run(onStartStop));
        Button main = new Button("⤢");
        main.setStyle(BTN + OFF);
        main.setTooltip(new Tooltip("Ana pencereyi aç"));
        main.setOnAction(e -> run(onMainWindow));

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(8, state, vitals, spacer, pause, startStop, main);
        top.setAlignment(Pos.CENTER_LEFT);

        HBox row = new HBox(4);
        Map<Feature, AppContext.Hotkey> keys = ctx.featureHotkeys();
        for (Feature f : Feature.values()) {
            Button b = new Button(f.label());
            AppContext.Hotkey hk = keys.get(f);
            b.setTooltip(new Tooltip(f.label() + " aç / kapat" + (hk == null ? "" : " (" + hk + ")")));
            b.setOnAction(e -> Thread.ofVirtual().start(() -> ctx.toggleFeature(f)));
            switches.put(f, b);
            row.getChildren().add(b);
        }

        VBox box = new VBox(4, top, row, last);
        box.setPadding(new Insets(6, 8, 6, 8));
        box.setStyle("-fx-background-color: rgba(24,24,27,0.82); -fx-background-radius: 8;"
                + " -fx-border-color: rgba(255,255,255,0.12); -fx-border-radius: 8;");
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

    private static void run(Runnable r) {
        if (r != null) r.run();
    }
}
