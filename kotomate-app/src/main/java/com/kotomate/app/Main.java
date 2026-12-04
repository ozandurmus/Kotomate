package com.kotomate.app;

import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.input.RobotInputProvider;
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

    @Override
    public void start(Stage stage) {
        context = new AppContext(new RobotInputProvider());

        Log.info(Main.class, context.productConfig().name() + " " + context.productConfig().version());
        Log.info(Main.class, "Starting: " + context.productConfig().tagline());

        window = new MainWindow(
                context.modules(),
                context.snapshotPublisher());

        window.setOnStart(() -> {
            mainWorker = context.start();
            Log.info(Main.class, "Kotomate başlatıldı — MainWorker frameIndex: " + mainWorker.frameIndex());
        });

        window.setOnStop(() -> {
            context.stop();
            Log.info(Main.class, "Kotomate durdu");
        });

        // Kalibrasyon callback
        window.setOnCalibrate(() -> {
            if (calibDialog == null) {
                calibDialog = new CalibrationDialog(
                        window.getRoot(),
                        context.captureSource(),
                        context.referenceFrames(),
                        window::onCalibrated);
            }
            calibDialog.show();
        });

        context.snapshotPublisher().subscribe(window::updateStatus);

        stage.setTitle(context.productConfig().name() + " — " + context.productConfig().tagline());
        Scene scene = new Scene(window.getRoot(), 700, 500);
        stage.setScene(scene);
        stage.show();
    }

    @Override
    public void stop() {
        context.stop();
    }

    public static void main(String[] args) { launch(args); }
}
