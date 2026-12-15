package com.kotomate.app;

import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.logging.Log;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.stage.Stage;

import java.util.List;

/**
 * Kotomate JavaFX uygulama giriş noktası.
 * UI thread'i boş kalır — tüm iş sanal iş parçacıklarında (MainWorker, ActionWorker) yapılır.
 */
public class Main extends Application {
    private AppContext context;
    private MainWorker mainWorker;
    private MainWindow window;
    private CalibrationDialog calibDialog;
    private RegionOverlay regionOverlay;

    @Override
    public void start(Stage stage) {
        context = new AppContext();

        Log.info(Main.class, context.productConfig().name() + " " + context.productConfig().version());
        Log.info(Main.class, "Starting: " + context.productConfig().tagline());

        window = new MainWindow(context, context.snapshotPublisher());

        window.setOnStart(() -> {
            if (!preflight(stage)) return false;
            mainWorker = context.start();
            Log.info(Main.class, "Kotomate başlatıldı — MainWorker frameIndex: " + mainWorker.frameIndex());
            return true;
        });

        // Stopping joins both workers (up to a few seconds): never on the FX thread.
        window.setOnStop(() -> Thread.ofVirtual().name("Stop").start(() -> {
            context.stop();
            Log.info(Main.class, "Kotomate durdu");
        }));

        regionOverlay = new RegionOverlay();
        regionOverlay.update(context.profile());
        window.setOnToggleRegions(regionOverlay::setVisible);
        context.addProfileListener(regionOverlay::update);

        window.setOnPause(context::emergencyStop);
        context.registerHotkey(com.kotomate.input.KeyCode.F10,
                () -> Platform.runLater(window::toggleStartStop));
        window.setOnResume(context::resume);

        calibDialog = new CalibrationDialog(context.captureSource());
        window.setOnPickBar(bar -> calibDialog.showForBar(bar,
                sel -> Thread.ofVirtual().start(() -> context.onBarCalibrated(bar, sel))));
        window.setOnPickMob(() -> calibDialog.showForMob(
                sel -> Thread.ofVirtual().start(() -> context.onMobCalibrated(sel))));

        window.setOnPickNovaPoint(() -> calibDialog.showForPoint("Nova Düşme Noktası Seç",
                pt -> Thread.ofVirtual().start(() -> context.onNovaPointPicked(pt))));

        window.setOnPickCoordRegion(() -> calibDialog.showForBar("koordinat",
                sel -> Thread.ofVirtual().start(() -> {
                    String msg = context.onCoordRegionPicked(sel);
                    Platform.runLater(() -> window.showCoordNote(msg));
                })));
        window.setOnPickChatRegion(() -> calibDialog.showForBar("chat",
                sel -> Thread.ofVirtual().start(() -> context.onChatRegionCalibrated(sel))));
        window.setOnPickPartyRegion(() -> calibDialog.showForBar("party",
                sel -> Thread.ofVirtual().start(() -> context.onPartyRegionCalibrated(sel))));
        // A member is added by drawing a box around its name in the party list: the name image finds it later.
        window.setOnPickPartySlot(nick -> calibDialog.showForBar("isim",
                sel -> Thread.ofVirtual().start(() -> context.onPartyNamePicked(nick, sel))));

        window.setPointPicker(calibDialog::showForPointPick);
        window.setRegionPicker(calibDialog::showForBar);

        stage.setTitle(context.productConfig().name() + " — " + context.productConfig().tagline());
        // A slim, full-height panel docked to a screen edge, so the game stays visible beside it.
        stage.initStyle(javafx.stage.StageStyle.UNDECORATED);
        Scene scene = new Scene(window.getRoot(), MainWindow.PANEL_WIDTH, 720);
        var css = Main.class.getResource("/kotomate-material.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        stage.setScene(scene);
        window.attach(stage);
        // Closing the main window ends the app, even while the control panel or region boxes are still shown
        // (other open stages would otherwise keep JavaFX, and the process, alive in the background).
        stage.setOnCloseRequest(e -> Platform.exit());
        stage.show();
    }

    /** Blocks start on setup errors; asks for confirmation on warnings. */
    private boolean preflight(Stage owner) {
        List<String> issues = context.preflightIssues();
        if (!issues.isEmpty()) {
            Alert a = new Alert(Alert.AlertType.ERROR);
            a.initOwner(owner);
            a.setTitle("Başlatılamıyor");
            a.setHeaderText("Başlatmadan önce şunları düzeltin:");
            a.setContentText("• " + String.join("\n• ", issues));
            a.showAndWait();
            return false;
        }
        List<String> warnings = context.preflightWarnings();
        if (warnings.isEmpty()) return true;
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, "• " + String.join("\n• ", warnings),
                ButtonType.OK, ButtonType.CANCEL);
        a.initOwner(owner);
        a.setTitle("Uyarı");
        a.setHeaderText("Yine de başlatılsın mı?");
        return a.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    @Override
    public void stop() {
        // Safety net: whatever still runs after a clean shutdown (a stuck native hook, a worker) must not keep the
        // process alive. The timer is a daemon thread, so a process that ends on its own is not held up by it.
        Thread.ofPlatform().daemon().name("ExitWatchdog").start(() -> {
            try {
                Thread.sleep(EXIT_GRACE_MS);
                System.exit(0);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            if (regionOverlay != null) regionOverlay.close();
            if (context != null) context.shutdown();
        } catch (RuntimeException e) {
            Log.error(Main.class, "kapanış hatası: " + e.getMessage(), e);
        }
    }

    /** How long a closing app may take before the process is ended anyway. */
    static final long EXIT_GRACE_MS = 6000;

    public static void main(String[] args) { launch(args); }
}
