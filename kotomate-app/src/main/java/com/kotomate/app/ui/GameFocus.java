package com.kotomate.app.ui;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.stage.Stage;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Manual "do it now" buttons press keys in the game, but right after the click Kotomate's own window has the keyboard
 * focus, so a key such as I (open inventory) reached Kotomate instead of the game. These helpers minimise the Kotomate
 * window first, so Windows hands the focus back to the window behind it (the game), and only then queue the action.
 */
public final class GameFocus {

    /** Time for Windows to activate the game window after Kotomate is minimised. */
    static final long FOCUS_SETTLE_MS = 400;

    private GameFocus() {
    }

    /**
     * Minimises the window that holds {@code source}, waits briefly, runs {@code action} off the FX thread and hands
     * its result to {@code onResult} on the FX thread.
     */
    public static void yieldThen(Node source, BooleanSupplier action, Consumer<Boolean> onResult) {
        // Bring the game to the front directly (Windows); minimise Kotomate only if that is not possible.
        if (!com.kotomate.input.WindowControl.activateGame()
                && source.getScene() != null && source.getScene().getWindow() instanceof Stage stage) {
            stage.setIconified(true);
        }
        Thread.ofVirtual().name("GameFocus").start(() -> {
            try {
                Thread.sleep(FOCUS_SETTLE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            boolean ok = action.getAsBoolean();
            Platform.runLater(() -> onResult.accept(ok));
        });
    }
}
