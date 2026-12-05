package com.kotomate.app.ui;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.List;

/** Small undecorated always-on-top status window that can be dragged anywhere. */
public final class MiniHud {
    private final Label label = new Label("--");
    private Stage stage;
    private double dragX;
    private double dragY;

    public void setVisible(boolean on, List<String> stylesheets) {
        if (on) {
            if (stage == null) create(stylesheets);
            stage.show();
        } else if (stage != null) {
            stage.hide();
        }
    }

    public void setText(String text) {
        label.setText(text);
    }

    private void create(List<String> stylesheets) {
        label.getStyleClass().add("km-hud-label");
        HBox box = new HBox(label);
        box.getStyleClass().add("km-hud");
        Scene scene = new Scene(box);
        scene.getStylesheets().addAll(stylesheets);
        stage = new Stage(StageStyle.UNDECORATED);
        stage.setAlwaysOnTop(true);
        stage.setScene(scene);
        box.setOnMousePressed(e -> {
            dragX = e.getScreenX() - stage.getX();
            dragY = e.getScreenY() - stage.getY();
        });
        box.setOnMouseDragged(e -> {
            stage.setX(e.getScreenX() - dragX);
            stage.setY(e.getScreenY() - dragY);
        });
    }
}
