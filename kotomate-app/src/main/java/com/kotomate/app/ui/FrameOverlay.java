package com.kotomate.app.ui;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.function.Consumer;

/**
 * A ready-made, see-through frame that floats over the game: the user drags it onto the real skill bar (or the HP /
 * MP bar), stretches it from its corner until it fits, and confirms. The frame then reports where it sits on the
 * screen, so nothing has to be clicked point by point on a screenshot. With {@code cells > 1} it is drawn as a strip
 * of numbered slots whose length stays a multiple of the cell count, so every slot has the same whole-pixel pitch.
 */
public final class FrameOverlay {
    /** Where the frame was left: its top-left corner, size, and whether the slots run downwards. */
    public record Placement(int x, int y, int width, int height, boolean vertical) {
    }

    private static final double PAD = 10;
    private static final double BAR_H = 34;
    private static final Color EDGE = Color.web("#3ecf8e");

    private final Stage stage = new Stage(StageStyle.TRANSPARENT);
    private final Pane pane = new Pane();
    private final Pane drawing = new Pane();
    private final HBox toolbar = new HBox(6);
    private final Label hint = new Label();
    private final int cells;
    private final Consumer<Placement> onDone;
    private double w;
    private double h;
    private boolean vertical;
    private double pressX;
    private double pressY;
    private double startW;
    private double startH;

    private FrameOverlay(String title, int cells, Placement start, Consumer<Placement> onDone) {
        this.cells = Math.max(1, cells);
        this.onDone = onDone;
        this.w = start.width();
        this.h = start.height();
        this.vertical = start.vertical();

        Label name = new Label(title);
        name.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        hint.setStyle("-fx-text-fill: #c9ced8; -fx-font-size: 11px;");
        Button ok = button("Tamam", "#2f9e6b");
        ok.setOnAction(e -> finish(true));
        Button cancel = button("İptal", "#4a4e58");
        cancel.setOnAction(e -> finish(false));
        toolbar.getChildren().addAll(name, ok, cancel);
        if (this.cells > 1) {
            Button turn = button("Yatay / Dikey", "#3a3e47");
            turn.setOnAction(e -> {
                vertical = !vertical;
                double t = w;
                w = h;
                h = t;
                layout();
            });
            toolbar.getChildren().add(turn);
        }
        toolbar.getChildren().add(hint);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(4, 8, 4, 8));
        toolbar.setStyle("-fx-background-color: rgba(23,24,28,0.94); -fx-background-radius: 8;"
                + " -fx-border-color: #3a3e47; -fx-border-radius: 8;");
        toolbar.setPrefHeight(BAR_H - 4);
        toolbar.setCursor(Cursor.MOVE);

        pane.setStyle("-fx-background-color: transparent;");
        pane.getChildren().addAll(drawing, toolbar);
        makeMovable(drawing);
        makeMovable(toolbar);

        Scene scene = new Scene(pane, Color.TRANSPARENT);
        scene.setOnKeyPressed(e -> {
            int step = e.isControlDown() ? 10 : 1;
            boolean size = e.isShiftDown();
            if (e.getCode() == KeyCode.ENTER) finish(true);
            else if (e.getCode() == KeyCode.ESCAPE) finish(false);
            else if (e.getCode() == KeyCode.LEFT) nudge(-step, 0, size);
            else if (e.getCode() == KeyCode.RIGHT) nudge(step, 0, size);
            else if (e.getCode() == KeyCode.UP) nudge(0, -step, size);
            else if (e.getCode() == KeyCode.DOWN) nudge(0, step, size);
        });
        stage.setScene(scene);
        stage.setAlwaysOnTop(true);
        stage.setTitle("Kotomate Çerçeve");
        stage.setX(start.x() - PAD);
        stage.setY(start.y() - PAD - BAR_H);
        layout();
    }

    /** Slot strip for a skill bar; {@code start} is the last saved placement or a sensible first guess. */
    public static void showSlots(String title, int cells, Placement start, Consumer<Placement> onDone) {
        new FrameOverlay(title, cells, start, onDone).stage.show();
    }

    /** Plain rectangle for an HP / MP bar. */
    public static void showBar(String title, Placement start, Consumer<Placement> onDone) {
        new FrameOverlay(title, 1, start, onDone).stage.show();
    }

    /** A first placement in the lower middle of the main screen for a frame of this size. */
    public static Placement guess(int width, int height) {
        var b = Screen.getPrimary().getBounds();
        return new Placement((int) (b.getMinX() + (b.getWidth() - width) / 2), (int) (b.getMinY() + b.getHeight() * 0.7),
                width, height, false);
    }

    private static Button button(String text, String color) {
        Button b = new Button(text);
        b.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white; -fx-font-weight: bold;"
                + " -fx-font-size: 11px; -fx-background-radius: 6; -fx-padding: 3 9 3 9; -fx-cursor: hand;");
        b.setFocusTraversable(false);
        return b;
    }

    private void nudge(int dx, int dy, boolean size) {
        if (size) {
            resize(w + dx, h + dy);
        } else {
            stage.setX(stage.getX() + dx);
            stage.setY(stage.getY() + dy);
        }
    }

    /** New size; the long side of a slot strip snaps to a whole number of pixels per slot. */
    private void resize(double nw, double nh) {
        if (cells > 1) {
            if (vertical) {
                nh = Math.max(cells * 12, Math.round(nh / cells) * cells);
                nw = Math.max(12, nw);
            } else {
                nw = Math.max(cells * 12, Math.round(nw / cells) * cells);
                nh = Math.max(12, nh);
            }
        } else {
            nw = Math.max(20, nw);
            nh = Math.max(4, nh);
        }
        w = nw;
        h = nh;
        layout();
    }

    private void makeMovable(javafx.scene.Node n) {
        n.setOnMousePressed(e -> {
            pressX = e.getScreenX() - stage.getX();
            pressY = e.getScreenY() - stage.getY();
        });
        n.setOnMouseDragged(e -> {
            stage.setX(e.getScreenX() - pressX);
            stage.setY(e.getScreenY() - pressY);
        });
    }

    private void layout() {
        drawing.getChildren().clear();
        drawing.setLayoutX(PAD);
        drawing.setLayoutY(PAD + BAR_H);
        // Almost invisible fill: the game shows through, but the frame can still be grabbed anywhere.
        Rectangle body = new Rectangle(w, h, Color.rgb(62, 207, 142, 0.06));
        body.setStroke(EDGE);
        body.setStrokeWidth(2);
        body.setCursor(Cursor.MOVE);
        drawing.getChildren().add(body);
        if (cells > 1) {
            double pitch = (vertical ? h : w) / cells;
            for (int i = 1; i < cells; i++) {
                Line l = vertical ? new Line(0, i * pitch, w, i * pitch) : new Line(i * pitch, 0, i * pitch, h);
                l.setStroke(EDGE);
                l.setStrokeWidth(1);
                l.setMouseTransparent(true);
                drawing.getChildren().add(l);
            }
            for (int i = 0; i < cells; i++) {
                Text t = new Text(Integer.toString((i + 1) % 10));
                t.setFont(Font.font("Segoe UI", FontWeight.BOLD, 10));
                t.setFill(Color.WHITE);
                t.setStroke(Color.BLACK);
                t.setStrokeWidth(0.4);
                t.setMouseTransparent(true);
                t.setX(vertical ? 3 : i * pitch + 3);
                t.setY(vertical ? i * pitch + 11 : 11);
                drawing.getChildren().add(t);
            }
        }
        Rectangle grip = new Rectangle(w - 5, h - 5, 12, 12);
        grip.setFill(Color.WHITE);
        grip.setStroke(Color.BLACK);
        grip.setCursor(Cursor.SE_RESIZE);
        grip.setOnMousePressed(e -> {
            pressX = e.getScreenX();
            pressY = e.getScreenY();
            startW = w;
            startH = h;
            e.consume();
        });
        grip.setOnMouseDragged(e -> {
            resize(startW + e.getScreenX() - pressX, startH + e.getScreenY() - pressY);
            e.consume();
        });
        drawing.getChildren().add(grip);
        hint.setText((int) w + " × " + (int) h + "  ·  köşeden boyutla, ok tuşları 1 px");
        toolbar.setLayoutX(PAD);
        toolbar.setLayoutY(0);
        double paneW = Math.max(w + 2 * PAD + 8, 470);
        pane.setPrefSize(paneW, h + 2 * PAD + BAR_H + 8);
        stage.setWidth(paneW);
        stage.setHeight(h + 2 * PAD + BAR_H + 8);
    }

    private void finish(boolean ok) {
        Placement p = new Placement((int) Math.round(stage.getX() + PAD), (int) Math.round(stage.getY() + PAD + BAR_H),
                (int) Math.round(w), (int) Math.round(h), vertical);
        stage.hide();
        if (!ok || onDone == null) return;
        // Let the frame disappear from the screen before the caller grabs the picture under it.
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            Platform.runLater(() -> onDone.accept(p));
        });
    }
}
