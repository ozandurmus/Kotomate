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

        window.setOnPickChatRegion(() -> calibDialog.showForBar("chat",
                sel -> Thread.ofVirtual().start(() -> context.onChatRegionCalibrated(sel))));
        window.setOnPickPartyRegion(() -> calibDialog.showForBar("party",
                sel -> Thread.ofVirtual().start(() -> context.onPartyRegionCalibrated(sel))));
        // A member is added by drawing a box around its name in the party list: the name image finds it later.
        window.setOnPickPartySlot(nick -> calibDialog.showForBar("isim",
                sel -> Thread.ofVirtual().start(() -> context.onPartyNamePicked(nick, sel))));

        window.setPointPicker(calibDialog::showForPointPick);

        stage.setTitle(context.productConfig().name() + " — " + context.productConfig().tagline());
        Scene scene = new Scene(window.getRoot(), 920, 640);
        var css = Main.class.getResource("/kotomate-material.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(860);
        stage.setMinHeight(560);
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
        if (regionOverlay != null) regionOverlay.close();
        if (context != null) context.shutdown();
    }

    public static void main(String[] args) { launch(args); }
}
