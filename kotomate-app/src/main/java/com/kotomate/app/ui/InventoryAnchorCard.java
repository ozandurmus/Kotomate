package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.Point2D;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Shared "inventory open?" calibration card (used by the repair and VIP pages): pick a fixed spot of the open
 * inventory window, then a live line shows whether it is visible right now.
 */
final class InventoryAnchorCard {
    private final AppContext ctx;
    private final Label coords = new Label("(seçilmedi)");
    private final ImageView thumb = new ImageView();
    private final Label live = new Label("Envanter: --");
    private final Label buttonCoords = new Label("I tuşu");
    private final javafx.scene.Node node;
    private final UiKit.Section section;

    InventoryAnchorCard(AppContext ctx, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        this.ctx = ctx;
        thumb.setPreserveRatio(true);
        thumb.setSmooth(false);
        thumb.setFitHeight(32);
        live.getStyleClass().add("km-vital-value");
        Button pick = mini("Seç", () -> pickPoint.accept(
                "Envanter AÇIKKEN pencerenin sabit bir yeri (başlık / köşe)",
                p -> Thread.ofVirtual().start(() -> {
                    boolean ok = ctx.onInventoryAnchorPicked(p.screen(), p.local(), p.frame());
                    if (!ok) Platform.runLater(() -> live.setText("Seçim ekran dışında, tekrar deneyin."));
                })));
        Button pickButton = mini("Seç", () -> pickPoint.accept(
                "Oyunun alt barındaki envanter butonu (çanta)",
                p -> Thread.ofVirtual().start(() -> ctx.onInventoryButtonPicked(p.screen()))));
        Button clearButton = mini("I tuşu", () -> Thread.ofVirtual().start(
                () -> ctx.onInventoryButtonPicked(null)));
        live.setWrapText(true);
        section = section("inv.anchor", "Kurulum: envanter", false,
                step("Envanter referansı", coords, pick), thumb, live,
                step("Envanter butonu (isteğe bağlı)", buttonCoords, pickButton, clearButton),
                help("Silah ve slotlar yalnızca envanter açıkken görünür. Envanteri açın, penceresinde değişmeyen "
                        + "bir yeri (başlık / köşe) seçin; kapalıyken okuma yapılmaz. Envanter kapalıysa açmak için "
                        + "seçilen envanter butonuna tıklanır, seçilmediyse I basılır."));
        node = section.node();
    }

    Node node() {
        return node;
    }

    void refresh() {
        Point2D a = ctx.profile().inventoryAnchor();
        coords.setText(a == null ? "seçilmedi" : "Tamam");
        section.summary(a == null ? "Envanter referansı seçilmedi" : "Envanter referansı tamam");
        thumb.setImage(ctx.inventoryAnchorSample() == null ? null : toImage(ctx.inventoryAnchorSample()));
        Point2D b = ctx.profile().repair().inventoryButton();
        buttonCoords.setText(b == null ? "I tuşu" : "Buton seçili");
    }

    void showLive(AppContext.ProbePreview p) {
        if (!p.calibrated()) {
            live.setText("Envanter: referans seçilmedi");
            return;
        }
        boolean open = p.value() >= AppContext.INVENTORY_ANCHOR_MATCH;
        live.setText("Envanter: " + (open ? "AÇIK" : "KAPALI") + " (benzerlik %" + Math.round(p.value() * 100) + ")");
    }
}
