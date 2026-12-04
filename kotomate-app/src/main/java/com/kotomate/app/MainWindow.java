package com.kotomate.app;

import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.modules.AutomationModule;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

public class MainWindow {
    private final StackPane root;
    private final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();
    private final Label statusLabel;
    private final Button startButton;
    private final Button stopButton;
    private final Button calibrateButton;
    private final Button pauseButton;
    private final Button resumeButton;
    private final VBox calibratedBox = new VBox(2);
    private Runnable onStart;
    private Runnable onStop;
    private Runnable onCalibrate;
    private Runnable onPause;
    private Runnable onResume;
    private BiConsumer<AutomationModule, Boolean> onModuleToggle;

    public MainWindow(List<AutomationModule> modules, SnapshotPublisher publisher) {
        Text title = new Text("Kotomate");
        title.setFont(Font.font(null, FontWeight.BOLD, 18));

        statusLabel = new Label("Durum: Bekleniyor");
        statusLabel.setStyle("-fx-font-size: 12;");

        startButton = new Button("Başlat");
        startButton.setOnAction(e -> {
            if (onStart != null) onStart.run();
        });

        stopButton = new Button("Durdur");
        stopButton.setOnAction(e -> {
            if (onStop != null) onStop.run();
        });

        calibrateButton = new Button("Kalibrasyon");
        calibrateButton.setOnAction(e -> {
            if (onCalibrate != null) onCalibrate.run();
        });
        calibrateButton.setStyle("-fx-text-fill: #ff9800; -fx-border-color: #ff9800;");

        pauseButton = new Button("Duraklat");
        pauseButton.setOnAction(e -> {
            if (onPause != null) onPause.run();
        });

        resumeButton = new Button("Devam");
        resumeButton.setOnAction(e -> {
            if (onResume != null) onResume.run();
        });

        Label hintLabel = new Label("Acil Durdurma: F12");
        hintLabel.setStyle("-fx-text-fill: #888888; -fx-font-size: 11;");

        VBox moduleBox = new VBox(4);
        for (AutomationModule mod : modules) {
            CheckBox box = new CheckBox(label(mod));
            box.setSelected(true);
            box.selectedProperty().addListener((obs, was, now) -> {
                if (onModuleToggle != null) onModuleToggle.accept(mod, now);
            });
            moduleBox.getChildren().add(box);
        }
        moduleBox.getChildren().add(calibratedBox);
        ScrollPane moduleScroll = new ScrollPane(moduleBox);
        moduleScroll.setMaxSize(400, 150);
        moduleScroll.setPrefSize(400, 150);

        VBox infoBox = new VBox(5, title, statusLabel, hintLabel);
        HBox buttonBar = new HBox(8, startButton, pauseButton, resumeButton, stopButton, calibrateButton);

        VBox content = new VBox(10, infoBox, moduleScroll, buttonBar);
        content.setSpacing(10);
        content.setStyle("-fx-padding: 15;");
        root = new StackPane(content);
    }

    /** Son frame yakalandı — UI güncelle. */
    public void onCalibrated(String name) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> onCalibrated(name));
            return;
        }
        Log.info("MainWindow", "Yeni template eklendi: " + name);
        String entry = "cal:" + name;
        boolean exists = calibratedBox.getChildren().stream()
                .anyMatch(n -> n instanceof Label l && entry.equals(l.getText()));
        if (!exists) calibratedBox.getChildren().add(new Label(entry));
    }

    private static String label(AutomationModule mod) {
        return mod.name();
    }

    public void updateStatus(Snapshot snapshot) {
        // Coalesce rapid updates: only the latest snapshot is rendered.
        if (pendingSnapshot.getAndSet(snapshot) == null) {
            Platform.runLater(this::renderStatus);
        }
    }

    private void renderStatus() {
        Snapshot snapshot = pendingSnapshot.getAndSet(null);
        if (snapshot == null) return;
        String bars = snapshot.bars().isEmpty() ? "-"
                : snapshot.bars().entrySet().stream()
                        .sorted(java.util.Map.Entry.comparingByKey())
                        .map(e -> e.getKey().toUpperCase() + ": " + String.format("%.0f%%", e.getValue() * 100))
                        .collect(Collectors.joining(" | "));
        statusLabel.setText(
                "Durum: " + snapshot.state()
                        + " | " + bars
                        + " | Çerçeve: " + snapshot.frameIndex()
                        + " | Kuyruk: " + snapshot.queuedActions());
    }

    public void setOnStart(Runnable onStart) {
        this.onStart = onStart;
    }

    public void setOnStop(Runnable onStop) {
        this.onStop = onStop;
    }

    public void setOnPause(Runnable onPause) {
        this.onPause = onPause;
    }

    public void setOnResume(Runnable onResume) {
        this.onResume = onResume;
    }

    public void setOnModuleToggle(BiConsumer<AutomationModule, Boolean> onModuleToggle) {
        this.onModuleToggle = onModuleToggle;
    }

    public void setOnCalibrate(Runnable onCalibrate) {
        this.onCalibrate = onCalibrate;
    }

    public StackPane getRoot() {
        return root;
    }
}
