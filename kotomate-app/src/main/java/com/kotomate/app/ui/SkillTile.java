package com.kotomate.app.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * One skill, buff or key of a list as a compact tile: number, picture, name, a one-line summary, an optional live
 * state and its on / off switch. Clicking the name opens the editor underneath, so the list stays short and readable
 * in the narrow panel.
 */
final class SkillTile {
    private final VBox root = new VBox(8);
    private final StackPane picture;
    private final Label state = new Label("");
    /** The list this tile belongs to (set by the owner that tracks live tiles). */
    Object owner;

    /**
     * @param no       position in the list ("1", or a bullet)
     * @param image    learned picture, or null for a letter badge
     * @param name     skill name
     * @param meta     one-line summary ("F1 · 3 · CD 3,1 sn")
     * @param on       the row's own on / off check box (shown as a switch); may be null
     * @param open     whether the editor is shown
     * @param onToggle called when the name is clicked
     * @param editor   the editing controls shown while open
     */
    SkillTile(String no, Image image, String name, String meta, CheckBox on, boolean open, Runnable onToggle,
              Node editor) {
        Label num = new Label(no);
        num.getStyleClass().add("km-tile-no");
        picture = UiKit.icon(image, name, 34);
        Label title = new Label(name);
        title.getStyleClass().add("km-tile-name");
        Label sub = UiKit.muted(meta);
        VBox text = new VBox(1, title, sub);
        Button head = new Button();
        head.setGraphic(text);
        head.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        head.getStyleClass().add("km-tile-head");
        head.setMaxWidth(Double.MAX_VALUE);
        head.setMinWidth(40);
        head.setOnAction(e -> onToggle.run());
        HBox.setHgrow(head, Priority.ALWAYS);
        UiKit.noShrink(state);
        HBox line = new HBox(8, num, picture, head, state);
        line.setAlignment(Pos.CENTER_LEFT);
        if (on != null) {
            on.setText("");
            on.getStyleClass().add("km-switch");
            line.getChildren().add(on);
        }
        root.getChildren().add(line);
        if (open && editor != null) root.getChildren().add(editor);
        root.getStyleClass().add("km-tile");
    }

    Node node() {
        return root;
    }

    /** Live skill bar reading: ready (bright picture) or on cooldown (dimmed). */
    void showReady(boolean ready) {
        state.setText(ready ? "HAZIR" : "BEKLİYOR");
        state.getStyleClass().removeAll("km-ready", "km-wait");
        state.getStyleClass().add(ready ? "km-ready" : "km-wait");
        picture.setOpacity(ready ? 1 : 0.45);
    }
}
