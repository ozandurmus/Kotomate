package com.kotomate.app;

import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.logging.Log;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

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
            mainWorker = context.start();
            Log.info(Main.class, "Kotomate başlatıldı — MainWorker frameIndex: " + mainWorker.frameIndex());
        });

        window.setOnStop(() -> {
            context.stop();
            Log.info(Main.class, "Kotomate durdu");
        });

        regionOverlay = new RegionOverlay();
        regionOverlay.update(context.profile());
        window.setOnToggleRegions(regionOverlay::setVisible);
        context.addProfileListener(regionOverlay::update);

        window.setOnPause(context::emergencyStop);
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
        window.setOnPickPartySlot(nick -> calibDialog.showForPoint("Parti Slotu Seç: " + nick,
                pt -> Thread.ofVirtual().start(() -> context.onPartyMemberAdded(nick, pt))));

        stage.setTitle(context.productConfig().name() + " — " + context.productConfig().tagline());
        Scene scene = new Scene(window.getRoot(), 920, 640);
        var css = Main.class.getResource("/kotomate-material.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        if (regionOverlay != null) regionOverlay.close();
        if (context != null) context.shutdown();
    }

    public static void main(String[] args) { launch(args); }
}
