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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A ready-made, see-through frame that floats over the game: the user drags it onto the real skill bar (or the HP /
 * MP bar), pulls any edge or corner until it fits, and confirms. The frame then reports where it sits on the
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
    private double startX;
    private double startY;
    /** Kept for the whole life of the frame: rebuilding a node while it is dragged ends the drag. */
    private final Rectangle body = new Rectangle();
    private final List<Line> dividers = new ArrayList<>();
    private final List<Text> numbers = new ArrayList<>();
    private final List<Rectangle> edges = new ArrayList<>();
    private final List<Rectangle> knobs = new ArrayList<>();
    /** Handles as {left, right, top, bottom} pulls: four edges, then four corners. */
    private static final int[][] PULLS = {{1, 0, 0, 0}, {0, 1, 0, 0}, {0, 0, 1, 0}, {0, 0, 0, 1},
            {1, 0, 1, 0}, {0, 1, 1, 0}, {1, 0, 0, 1}, {0, 1, 0, 1}};
    private static final Cursor[] CURSORS = {Cursor.W_RESIZE, Cursor.E_RESIZE, Cursor.N_RESIZE, Cursor.S_RESIZE,
            Cursor.NW_RESIZE, Cursor.NE_RESIZE, Cursor.SW_RESIZE, Cursor.SE_RESIZE};
    private static final double GRAB = 10;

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
        buildFrame();
        makeMovable(body);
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

    /** Creates the frame's shapes once; {@link #layout()} only moves and sizes them. */
    private void buildFrame() {
        // Almost invisible fill: the game shows through, but the frame can still be grabbed anywhere.
        body.setFill(Color.rgb(62, 207, 142, 0.06));
        body.setStroke(EDGE);
        body.setStrokeWidth(2);
        body.setCursor(Cursor.MOVE);
        drawing.getChildren().add(body);
        for (int i = 1; i < cells; i++) {
            Line l = new Line();
            l.setStroke(EDGE);
            l.setStrokeWidth(1);
            l.setMouseTransparent(true);
            dividers.add(l);
        }
        for (int i = 0; cells > 1 && i < cells; i++) {
            Text t = new Text(Integer.toString((i + 1) % 10));
            t.setFont(Font.font("Segoe UI", FontWeight.BOLD, 10));
            t.setFill(Color.WHITE);
            t.setStroke(Color.BLACK);
            t.setStrokeWidth(0.4);
            t.setMouseTransparent(true);
            numbers.add(t);
        }
        drawing.getChildren().addAll(dividers);
        drawing.getChildren().addAll(numbers);
        for (int i = 0; i < PULLS.length; i++) {
            int[] pull = PULLS[i];
            // A wide, barely visible strip along the edge to grab, and a white knob that shows where to pull.
            Rectangle edge = new Rectangle();
            edge.setFill(Color.rgb(255, 255, 255, 0.01));
            Rectangle knob = new Rectangle(9, 9, Color.WHITE);
            knob.setStroke(Color.BLACK);
            for (Rectangle r : List.of(edge, knob)) {
                r.setCursor(CURSORS[i]);
                r.setOnMousePressed(e -> {
                    pressX = e.getScreenX();
                    pressY = e.getScreenY();
                    startW = w;
                    startH = h;
                    startX = stage.getX();
                    startY = stage.getY();
                    e.consume();
                });
                r.setOnMouseDragged(e -> {
                    double dx = e.getScreenX() - pressX;
                    double dy = e.getScreenY() - pressY;
                    resize(startW + (pull[1] - pull[0]) * dx, startH + (pull[3] - pull[2]) * dy);
                    // Pulling the left or top edge keeps the opposite edge where it was.
                    if (pull[0] == 1) stage.setX(startX + startW - w);
                    if (pull[2] == 1) stage.setY(startY + startH - h);
                    e.consume();
                });
            }
            edges.add(edge);
            knobs.add(knob);
        }
        // Corners above edges, so a corner wins where they overlap.
        drawing.getChildren().addAll(edges.subList(0, 4));
        drawing.getChildren().addAll(edges.subList(4, 8));
        drawing.getChildren().addAll(knobs);
    }

    private void layout() {
        drawing.setLayoutX(PAD);
        drawing.setLayoutY(PAD + BAR_H);
        body.setWidth(w);
        body.setHeight(h);
        double pitch = (vertical ? h : w) / cells;
        for (int i = 0; i < dividers.size(); i++) {
            Line l = dividers.get(i);
            double at = (i + 1) * pitch;
            l.setStartX(vertical ? 0 : at);
            l.setEndX(vertical ? w : at);
            l.setStartY(vertical ? at : 0);
            l.setEndY(vertical ? at : h);
        }
        for (int i = 0; i < numbers.size(); i++) {
            numbers.get(i).setX(vertical ? 3 : i * pitch + 3);
            numbers.get(i).setY(vertical ? i * pitch + 11 : 11);
        }
        double g = GRAB / 2;
        for (int i = 0; i < PULLS.length; i++) {
            int[] p = PULLS[i];
            boolean corner = i >= 4;
            boolean horizontalEdge = p[2] + p[3] == 1 && !corner;
            Rectangle edge = edges.get(i);
            double cx = p[0] == 1 ? 0 : p[1] == 1 ? w : w / 2;
            double cy = p[2] == 1 ? 0 : p[3] == 1 ? h : h / 2;
            if (corner) {
                edge.setX(cx - g);
                edge.setY(cy - g);
                edge.setWidth(GRAB);
                edge.setHeight(GRAB);
            } else if (horizontalEdge) {
                edge.setX(0);
                edge.setY(cy - g);
                edge.setWidth(w);
                edge.setHeight(GRAB);
            } else {
                edge.setX(cx - g);
                edge.setY(0);
                edge.setWidth(GRAB);
                edge.setHeight(h);
            }
            Rectangle knob = knobs.get(i);
            knob.setX(cx - 4.5);
            knob.setY(cy - 4.5);
            // On a thin bar the middle knobs of the short sides would cover it: keep the corners only.
            knob.setVisible(corner || (horizontalEdge ? w >= 60 : h >= 40));
        }
        hint.setText((int) w + " × " + (int) h + "  ·  kenar ya da köşeden çek, ok tuşları 1 px");
        toolbar.setLayoutX(PAD);
        toolbar.setLayoutY(0);
        double paneW = Math.max(w + 2 * PAD + 8, 520);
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
