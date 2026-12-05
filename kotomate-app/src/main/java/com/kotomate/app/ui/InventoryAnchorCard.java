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
    private final VBox node;

    InventoryAnchorCard(AppContext ctx, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        this.ctx = ctx;
        thumb.setPreserveRatio(true);
        thumb.setSmooth(false);
        thumb.setFitHeight(32);
        live.getStyleClass().add("km-vital-value");
        Button pick = tonal("Envanter Referansı Seç", () -> pickPoint.accept(
                "Envanter AÇIKKEN pencerenin sabit bir yeri (başlık / köşe)",
                p -> Thread.ofVirtual().start(() -> {
                    boolean ok = ctx.onInventoryAnchorPicked(p.screen(), p.local(), p.frame());
                    if (!ok) Platform.runLater(() -> live.setText("Seçim ekran dışında, tekrar deneyin."));
                })));
        node = card(title("Envanter Kontrolü"),
                muted("Silah ve slotlar yalnızca envanter açıkken görünür."),
                muted("Envanteri açın, penceresinde değişmeyen bir yeri seçin. Kapalıyken okuma yapılmaz."),
                row(10, pick, coords, thumb), live);
    }

    Node node() {
        return node;
    }

    void refresh() {
        Point2D a = ctx.profile().inventoryAnchor();
        coords.setText(a == null ? "(seçilmedi)" : "(" + a.x() + ", " + a.y() + ")");
        thumb.setImage(ctx.inventoryAnchorSample() == null ? null : toImage(ctx.inventoryAnchorSample()));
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
