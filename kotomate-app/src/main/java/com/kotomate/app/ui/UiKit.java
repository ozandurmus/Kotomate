package com.kotomate.app.ui;

import com.kotomate.app.FrameSaver;
import com.kotomate.vision.CapturedFrame;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;

import java.util.prefs.Preferences;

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

    /** A row that wraps onto the next line when the narrow panel has no room for it. */
    public static FlowPane row(double gap, Node... children) {
        FlowPane f = new FlowPane(gap, 6, children);
        f.setPrefWrapLength(240);
        f.setRowValignment(javafx.geometry.VPos.CENTER);
        f.setAlignment(Pos.CENTER_LEFT);
        return f;
    }

    /** One setting: its name on the left (wrapping), its controls on the right. */
    public static HBox field(String label, Node... controls) {
        Label l = new Label(label);
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setMinWidth(40);
        l.getStyleClass().add("km-field-label");
        HBox.setHgrow(l, Priority.ALWAYS);
        HBox h = new HBox(8, l);
        for (Node c : controls) {
            if (c instanceof TextField t && t.getPrefColumnCount() <= 8) {
                t.setPrefWidth(76);
                t.setMinWidth(56);
                t.setAlignment(Pos.CENTER_RIGHT);
            }
            if (c instanceof Region r && !(c instanceof TextField) && !(c instanceof Label)) noShrink(r);
            h.getChildren().add(c);
        }
        h.setAlignment(Pos.CENTER_LEFT);
        h.setMinHeight(30);
        return h;
    }

    /** A setting whose control takes the whole width, under its name (long text, lists). */
    public static VBox fieldWide(String label, Node control) {
        Label l = new Label(label);
        l.getStyleClass().add("km-field-label");
        if (control instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
        return new VBox(4, l, control);
    }

    /** Shows the check box as an on / off switch on the right, with its text as the setting's name. */
    public static HBox sw(CheckBox cb) {
        String text = cb.getText();
        cb.setText("");
        cb.getStyleClass().add("km-switch");
        HBox h = field(text, cb);
        h.getChildren().get(0).setOnMouseClicked(e -> cb.fire());
        return h;
    }

    /** Long explanation, folded behind a "how does it work" link so the settings stay readable. */
    public static VBox help(String text) {
        Label body = muted(text);
        body.setWrapText(true);
        body.setVisible(false);
        body.setManaged(false);
        Button b = new Button("Nasıl çalışır?  \u25B8");
        b.getStyleClass().add("km-help");
        b.setOnAction(e -> {
            boolean show = !body.isVisible();
            body.setVisible(show);
            body.setManaged(show);
            b.setText(show ? "Nasıl çalışır?  \u25BE" : "Nasıl çalışır?  \u25B8");
        });
        return new VBox(4, b, body);
    }

    /** Short wrapped note under a setting. */
    public static Label note(String text) {
        Label l = muted(text);
        l.setWrapText(true);
        return l;
    }

    /**
     * A calibration step: what to pick, its state and the buttons. The state label turns amber while its text says
     * that nothing is picked yet, green otherwise.
     */
    public static VBox step(String label, Label state, Node... actions) {
        if (state != null) {
            state.setWrapText(true);
            Runnable paint = () -> {
                String t = state.getText() == null ? "" : state.getText();
                boolean miss = t.contains("seçilmedi") || t.contains("(yok)") || t.contains("(-)")
                        || t.contains("örnek yok") || t.contains("yok)");
                state.getStyleClass().removeAll("km-ok", "km-miss", "km-muted");
                state.getStyleClass().add(miss ? "km-miss" : "km-ok");
            };
            state.textProperty().addListener((o, a, b) -> paint.run());
            paint.run();
        }
        HBox top = state == null ? field(label) : field(label, state);
        if (actions.length == 1 && actions[0] instanceof Button b && b.getText().length() <= 8) {
            top.getChildren().add(b);
            return new VBox(4, top);
        }
        return new VBox(4, top, row(6, actions));
    }

    /** Dashed full-width "add" button. */
    public static Button add(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("km-add");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setOnAction(e -> action.run());
        return b;
    }

    public static Button mini(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().add("km-mini");
        b.setOnAction(e -> action.run());
        return b;
    }

    /** A page of the panel: its title, an optional hot key and main switch, then the sections. */
    public static ScrollPane page(String name, String hotkey, CheckBox mainSwitch, Node... content) {
        Label t = new Label(name);
        t.getStyleClass().add("km-page-title");
        Label k = muted(hotkey == null ? "" : hotkey);
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox head = new HBox(8, t, k, grow);
        head.setAlignment(Pos.CENTER_LEFT);
        if (mainSwitch != null) {
            mainSwitch.setText("");
            mainSwitch.getStyleClass().add("km-switch");
            head.getChildren().add(mainSwitch);
        }
        VBox v = new VBox(8, head);
        v.getChildren().addAll(content);
        v.getStyleClass().add("km-page");
        return scroll(v);
    }

    /** Stroke icon from a 24 x 24 SVG path, drawn in a {@code size} box. */
    public static StackPane svg(String path, double size) {
        SVGPath p = new SVGPath();
        p.setContent(path);
        p.getStyleClass().add("km-ico");
        p.setScaleX(size / 24);
        p.setScaleY(size / 24);
        StackPane box = new StackPane(new javafx.scene.Group(p));
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        return box;
    }

    private static final String[] BADGE = {"#8a5a2b", "#7a2f3a", "#2f5a7a", "#6b4a8a", "#2f6b52", "#6b6b2a"};

    /** A square skill / item picture; without one, the name's first letter on a colour picked from the name. */
    public static StackPane icon(Image img, String name, double size) {
        StackPane box = new StackPane();
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        if (img != null && !img.isError()) {
            ImageView v = new ImageView(img);
            v.setFitWidth(size);
            v.setFitHeight(size);
            v.setSmooth(true);
            Rectangle clip = new Rectangle(size, size);
            clip.setArcWidth(12);
            clip.setArcHeight(12);
            v.setClip(clip);
            box.getChildren().add(v);
        } else {
            String n = name == null || name.isBlank() ? "?" : name.strip();
            box.getStyleClass().add("km-badge");
            box.setStyle("-fx-background-color: " + BADGE[Math.floorMod(n.hashCode(), BADGE.length)] + ";");
            Label l = new Label(n.substring(0, 1).toUpperCase(java.util.Locale.ROOT));
            l.getStyleClass().add("km-badge-letter");
            box.getChildren().add(l);
        }
        return box;
    }

    /** The learned picture of a template, preferring the full-size "icon_" capture over the matching sample. */
    public static Image skillImage(String template) {
        if (template == null) return null;
        Image full = loadThumb("icon_" + template);
        return full != null ? full : loadThumb(template);
    }

    /**
     * A collapsible block of settings. Closed, it shows a one-line summary; whether it is open is remembered.
     */
    public static final class Section {
        private static final Preferences PREFS = Preferences.userNodeForPackage(UiKit.class);
        private final VBox root = new VBox();
        private final VBox body;
        private final Label sum = new Label("");
        private final Label chev = new Label();
        private final String key;

        public Section(String key, String name, boolean openByDefault, Node... content) {
            this.key = "sec." + key;
            Label title = new Label(name);
            title.getStyleClass().add("km-section-name");
            sum.getStyleClass().add("km-section-sum");
            // One line, cut with "...": a wrapping label inside the head button makes the closed section tall.
            sum.setMinWidth(0);
            title.setMinWidth(0);
            chev.getStyleClass().add("km-section-chev");
            VBox text = new VBox(1, title, sum);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox line = new HBox(8, text, chev);
            line.setAlignment(Pos.CENTER_LEFT);
            Button head = new Button();
            head.setGraphic(line);
            head.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
            head.getStyleClass().add("km-section-head");
            head.setMaxWidth(Double.MAX_VALUE);
            line.prefWidthProperty().bind(head.widthProperty().subtract(26));
            body = new VBox(8, content);
            body.getStyleClass().add("km-section-body");
            root.getChildren().addAll(head, body);
            root.getStyleClass().add("km-section");
            head.setOnAction(e -> setOpen(!body.isVisible(), true));
            setOpen(PREFS.getBoolean(this.key, openByDefault), false);
        }

        private void setOpen(boolean open, boolean save) {
            body.setVisible(open);
            body.setManaged(open);
            chev.setText(open ? "\u25BE" : "\u25B8");
            paintSum();
            if (save) PREFS.putBoolean(key, open);
        }

        private void paintSum() {
            boolean show = !body.isVisible() && !sum.getText().isEmpty();
            sum.setVisible(show);
            sum.setManaged(show);
        }

        /** One line shown while the section is closed. */
        public Section summary(String text) {
            sum.setText(text == null ? "" : text);
            paintSum();
            return this;
        }

        public VBox body() {
            return body;
        }

        public Node node() {
            return root;
        }
    }

    public static Section section(String key, String name, boolean open, Node... content) {
        return new Section(key, name, open, content);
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
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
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
