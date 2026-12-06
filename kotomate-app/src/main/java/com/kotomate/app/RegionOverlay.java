package com.kotomate.app;

import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * Click-through screen region visualizer: draws hollow coloured borders around the calibrated
 * HP bar, MP bar and target nameplate regions. All public methods are FX-thread safe.
 */
public final class RegionOverlay {

    public record OverlayBox(String label, int x, int y, int width, int height, String colorHex) {
    }

    private static final int PAD = 2;
    private static final double LABEL_H = 14;

    private final List<Stage> stages = new ArrayList<>();
    private ProfileConfig.Profile profile;
    private boolean visible;

    /** Pure helper (no JavaFX toolkit needed): boxes for every calibrated region of the profile. */
    public static List<OverlayBox> computeBoxes(ProfileConfig.Profile profile) {
        if (profile == null) return List.of();
        List<OverlayBox> boxes = new ArrayList<>();
        BarSpec hp = profile.hpBar();
        if (hp != null) boxes.add(new OverlayBox("HP", hp.x(), hp.y(), hp.width(), hp.height(), "#EF4444"));
        BarSpec mp = profile.mpBar();
        if (mp != null) boxes.add(new OverlayBox("MP", mp.x(), mp.y(), mp.width(), mp.height(), "#3B82F6"));
        if (profile.farm() != null && profile.farm().targetRegion() != null) {
            ProfileConfig.Rect r = profile.farm().targetRegion();
            boxes.add(new OverlayBox("HEDEF", r.x(), r.y(), r.width(), r.height(), "#22C55E"));
        }
        if (profile.tp() != null && profile.tp().chatRegion() != null) {
            ProfileConfig.Rect r = profile.tp().chatRegion();
            boxes.add(new OverlayBox("CHAT", r.x(), r.y(), r.width(), r.height(), "#A855F7"));
        }
        return List.copyOf(boxes);
    }

    public void setVisible(boolean visible) {
        runFx(() -> {
            this.visible = visible;
            rebuild();
        });
    }

    public boolean isVisible() {
        return visible;
    }

    public void update(ProfileConfig.Profile profile) {
        runFx(() -> {
            this.profile = profile;
            if (visible) rebuild();
        });
    }

    public void close() {
        runFx(() -> {
            visible = false;
            closeStages();
        });
    }

    private void rebuild() {
        closeStages();
        if (!visible) return;
        for (OverlayBox box : computeBoxes(profile)) stages.add(Renderer.buildStage(box));
    }

    private void closeStages() {
        for (Stage s : stages) s.close();
        stages.clear();
    }

    private static void runFx(Runnable r) {
        if (Platform.isFxApplicationThread()) r.run();
        else Platform.runLater(r);
    }

    /**
     * JavaFX scene-graph construction lives in its own class so that the pure
     * {@link #computeBoxes} helper can be used (and tested) without loading JavaFX graphics classes.
     */
    private static final class Renderer {
        private Renderer() {
        }

        static Stage buildStage(OverlayBox box) {
            Color color = Color.web(box.colorHex());
            double w = Math.max(box.width() + 2.0 * PAD, 60);
            double boxH = box.height() + 2.0 * PAD;
            double h = boxH + LABEL_H;

            // The label sits under the frame so it never covers the pixels being read.
            Rectangle rect = new Rectangle(1, 1, box.width() + 2.0 * PAD - 2, boxH - 2);
            rect.setFill(Color.TRANSPARENT);
            rect.setStroke(color);
            rect.setStrokeWidth(2);
            rect.setMouseTransparent(true);

            Label tag = new Label(box.label());
            tag.setLayoutX(0);
            tag.setLayoutY(boxH + 1);
            tag.setMouseTransparent(true);
            tag.setStyle("-fx-font-size: 9px; -fx-text-fill: white; -fx-padding: 0 3 0 3;"
                    + " -fx-background-radius: 6; -fx-background-color: rgba(0,0,0,0.55);");

            Pane root = new Pane(rect, tag);
            root.setMouseTransparent(true);
            root.setPickOnBounds(false);
            root.setStyle("-fx-background-color: transparent;");

            Scene scene = new Scene(root, w, h);
            scene.setFill(Color.TRANSPARENT);

            Stage stage = new Stage(StageStyle.TRANSPARENT);
            stage.setAlwaysOnTop(true);
            stage.setScene(scene);
            stage.setX(box.x() - PAD);
            stage.setY(box.y() - PAD);
            stage.setWidth(w);
            stage.setHeight(h);
            stage.show();
            return stage;
        }
    }
}
