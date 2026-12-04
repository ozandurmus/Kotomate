package com.kotomate.app;

import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.modules.AutomationModule;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class MainWindow {
    private final StackPane root;
    private final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();
    private final Label statusLabel;
    private final Button startButton;
    private final Button stopButton;
    private final Button calibrateButton;
    private final ListView<String> moduleView;
    private Runnable onStart;
    private Runnable onStop;
    private Runnable onCalibrate;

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

        moduleView = new ListView<>(FXCollections.observableArrayList(
                modules.stream().map(AutomationModule::name)
                        .collect(java.util.stream.Collectors.toList())));
        ScrollPane moduleScroll = new ScrollPane(moduleView);
        moduleScroll.setMaxSize(400, 150);
        moduleScroll.setPrefSize(400, 150);

        VBox infoBox = new VBox(5, title, statusLabel);

        VBox content = new VBox(10, infoBox, moduleScroll, calibrateButton, startButton, stopButton);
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
        // Mevcut modül listesine yeni template'i ekle
        java.util.List<String> current = moduleView.getItems();
        java.util.ArrayList<String> updated = new java.util.ArrayList<>(current);
        if (!updated.contains("cal:" + name)) {
            updated.add("cal:" + name);
            moduleView.setItems(FXCollections.observableArrayList(updated));
        }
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
        statusLabel.setText(
                "Durum: " + snapshot.state()
                        + " | Bar: " + String.format("%.0f%%", snapshot.barFillRatio() * 100)
                        + " | Çerçeve: " + snapshot.frameIndex());
    }

    public void setOnStart(Runnable onStart) {
        this.onStart = onStart;
    }

    public void setOnStop(Runnable onStop) {
        this.onStop = onStop;
    }

    public void setOnCalibrate(Runnable onCalibrate) {
        this.onCalibrate = onCalibrate;
    }

    public StackPane getRoot() {
        return root;
    }
}
