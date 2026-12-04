package com.kotomate.app;

import com.kotomate.core.config.ProductConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.input.RobotInputProvider;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class Main extends Application {
    private AppContext context;
    private Thread mainWorker;

    @Override
    public void start(Stage stage) {
        context = new AppContext(new RobotInputProvider());

        Log.info(Main.class, context.productConfig().name() + " " + context.productConfig().version());
        Log.info(Main.class, "Starting: " + context.productConfig().tagline());

        MainWindow window = new MainWindow(
                context.modules(),
                context.snapshotPublisher());

        window.setOnStart(() -> {
            context.setRunning(true);
            startMainWorker();
        });

        window.setOnStop(() -> context.setRunning(false));

        context.snapshotPublisher().subscribe(window::updateStatus);

        stage.setTitle(context.productConfig().name() + " — " + context.productConfig().tagline());
        Scene scene = new Scene(window.getRoot(), 700, 500);
        stage.setScene(scene);
        stage.show();
    }

    private void startMainWorker() {
        mainWorker = Thread.ofVirtual().start(() -> {
            while (context.isRunning()) {
                try {
                    Thread.sleep(context.appConfig().pollIntervalMs());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        });
    }

    @Override
    public void stop() {
        context.setRunning(false);
        if (mainWorker != null) {
            try { mainWorker.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    public static void main(String[] args) { launch(args); }
}
