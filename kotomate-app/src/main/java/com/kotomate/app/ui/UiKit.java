package com.kotomate.app.ui;

import com.kotomate.app.FrameSaver;
import com.kotomate.vision.CapturedFrame;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Small shared JavaFX helpers for the Kotomate views. */
public final class UiKit {
    public static final List<String> BAR_KEYS = List.of("F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8");
    public static final List<String> SLOTS = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "0");

    private UiKit() {
    }

    public static ComboBox<String> combo(List<String> items) {
        ComboBox<String> c = new ComboBox<>();
        c.getItems().setAll(items);
        return c;
    }

    public static double parseD(String s, double fallback) {
        try {
            return Double.parseDouble(s.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** Runs {@code then} on Enter and when the field loses focus. */
    public static void onCommit(TextField f, Runnable then) {
        f.setOnAction(e -> then.run());
        f.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) then.run();
        });
    }

    /** "DIGIT_4" → "4" for the slot combo boxes. */
    public static String slotLabel(String slotKey) {
        return slotKey.startsWith("DIGIT_") ? slotKey.substring(6) : slotKey;
    }

    /** Selected slot combo value back to a key name, or {@code fallback} when nothing is selected. */
    public static String slotKey(ComboBox<String> slot, String fallback) {
        return slot.getValue() != null ? "DIGIT_" + slot.getValue() : fallback;
    }

    public static String valueOr(ComboBox<String> c, String fallback) {
        return c.getValue() != null ? c.getValue() : fallback;
    }

    public static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    public static void noShrink(Region r) {
        r.setMinWidth(Region.USE_PREF_SIZE);
    }

    public static Label title(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("km-card-title");
        return l;
    }

    public static Label sectionLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("km-section-label");
        return l;
    }

    public static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("km-muted");
        return l;
    }

    public static VBox card(Node... children) {
        VBox v = new VBox(10, children);
        v.getStyleClass().add("km-card");
        return v;
    }

    public static HBox row(double gap, Node... children) {
        HBox h = new HBox(gap, children);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    public static Button tonal(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().addAll("km-pill", "km-pill-tonal");
        b.setOnAction(e -> action.run());
        return b;
    }

    public static Button danger(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("km-danger-text");
        b.setOnAction(e -> action.run());
        return b;
    }

    public static ScrollPane scroll(Node n) {
        ScrollPane sp = new ScrollPane(n);
        sp.setFitToWidth(true);
        return sp;
    }

    public static Image loadThumb(String templateName) {
        try {
            Path png = FrameSaver.pathFor(templateName);
            if (Files.exists(png)) return new Image(png.toUri().toString());
        } catch (Exception ignored) {
            // no thumbnail
        }
        return null;
    }

    public static Image toImage(CapturedFrame f) {
        WritableImage img = new WritableImage(f.width(), f.height());
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < f.height(); y++) {
            for (int x = 0; x < f.width(); x++) {
                w.setArgb(x, y, 0xFF000000 | (f.red(x, y) << 16) | (f.green(x, y) << 8) | f.blue(x, y));
            }
        }
        return img;
    }
}
