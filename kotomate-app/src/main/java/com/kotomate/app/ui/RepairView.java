package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/** "Rpr & Değiştir" page: broken-weapon probe with live preview, hammer repair and backup item list. */
public final class RepairView extends ProfileView {
    private final CheckBox enabled = new CheckBox("Aktif");
    private final Label weaponCoords = new Label("(seçilmedi)");
    private final TextField threshold = new TextField();
    private final TextField probeSize = new TextField();
    private final TextField cooldown = new TextField();
    private final ImageView liveView = new ImageView();
    private final ProgressBar liveBar = new ProgressBar(0);
    private final Label liveLabel = new Label("Canlı okuma: --");
    private final CheckBox useHammer = new CheckBox("Kırılınca tamir kağıdına (hammer) bas");
    private final ComboBox<String> hammerBar = combo(BAR_KEYS);
    private final ComboBox<String> hammerSlot = combo(SLOTS);
    private final CheckBox returnMain = new CheckBox("Ana bara dön");
    private final CheckBox swapEnabled = new CheckBox("Hâlâ kırıksa sıradaki yedek iteme geç");
    private final CheckBox toggleInv = new CheckBox("Envanter kapalıysa I ile aç, işten sonra kapat");
    private final VBox swapList = new VBox(8);
    private final Label manualHint = muted("");
    private final InventoryAnchorCard inventory;
    private final Node node;

    public RepairView(AppContext ctx, Consumer<Profile> sink, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        super(ctx, sink);
        inventory = new InventoryAnchorCard(ctx, pickPoint);
        threshold.setPrefColumnCount(4);
        probeSize.setPrefColumnCount(4);
        cooldown.setPrefColumnCount(6);
        liveView.setPreserveRatio(true);
        liveView.setSmooth(false);
        liveView.setFitHeight(64);
        liveBar.getStyleClass().add("km-hp");
        liveBar.setPrefWidth(220);
        liveLabel.getStyleClass().add("km-vital-value");
        for (CheckBox c : List.of(enabled, useHammer, returnMain, swapEnabled, toggleInv)) c.setOnAction(e -> commit());
        hammerBar.setOnAction(e -> commit());
        hammerSlot.setOnAction(e -> commit());
        onCommit(threshold, this::commit);
        onCommit(probeSize, this::commit);
        onCommit(cooldown, this::commit);

        Button pickWeapon = tonal("Silah Slotunu Seç (Ekrandan)", () -> pickPoint.accept(
                "Takılı Silahın Ortasını Seç", pick -> Thread.ofVirtual().start(
                        () -> ctx.onRepairWeaponPicked(pick.screen()))));
        VBox live = new VBox(6, sectionLabel("CANLI ÖNİZLEME"), liveView, row(10, liveBar, liveLabel));
        live.getStyleClass().add("km-live");
        VBox watch = card(title("Rpr & Değiştir"), enabled,
                muted("Silah kırılınca ikonunda kırmızı ton oluşur. Silah slotunun ortasını seçin; kırmızı oranı "
                        + "eşiği geçince tamir / değiştirme yapılır."),
                row(10, pickWeapon, weaponCoords),
                row(10, new Label("Kırık eşiği (%)"), threshold, new Label("Kutu (px)"), probeSize,
                        new Label("Bekleme (ms)"), cooldown),
                live);

        VBox hammer = card(title("Tamir"), useHammer,
                row(10, new Label("Skill Bar"), hammerBar, new Label("Slot"), hammerSlot, returnMain));

        Button addItem = tonal("+ Yedek İtem Seç (Ekrandan)", () -> pickPoint.accept(
                "Envanterdeki Yedek İtemi Seç (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onSwapItemPicked(pick.screen()))));
        Button equipNow = new Button("Listeyi Şimdi Giy (İtem Değiştir)");
        equipNow.getStyleClass().add("km-pill");
        equipNow.setOnAction(e -> manualHint.setText(ctx.equipSwapItemsNow()
                ? "Sıraya alındı." : "Önce ▶ BAŞLAT ve en az bir yedek item ekleyin."));
        VBox swap = card(title("Yedek İtemler"), swapEnabled, toggleInv,
                muted("Sağ tık ile giyilir; kırık görünen yedek atlanır. Kalibrasyonda envanter açık olmalı."),
                addItem, swapList, row(10, equipNow, manualHint));
        node = scroll(new VBox(12, watch, inventory.node(), hammer, swap));
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        inventory.refresh();
        RepairConfig r = p.repair();
        enabled.setSelected(r.enabled());
        Point2D w = r.weaponSlot();
        weaponCoords.setText(w == null ? "(seçilmedi)" : "(" + w.x() + ", " + w.y() + ")");
        threshold.setText(Long.toString(Math.round(r.brokenThreshold() * 100)));
        probeSize.setText(Integer.toString(r.probeSize()));
        cooldown.setText(Long.toString(r.cooldownMs()));
        useHammer.setSelected(r.useHammer());
        hammerBar.setValue(r.hammerBarKey());
        hammerSlot.setValue(slotLabel(r.hammerSlotKey()));
        returnMain.setSelected(r.returnToMainBar());
        swapEnabled.setSelected(r.swapEnabled());
        toggleInv.setSelected(r.toggleInventory());
        rebuildSwapList(r.swapItems());
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        RepairConfig r = p.repair();
        push(p.withRepair(r.withEnabled(enabled.isSelected())
                .withBrokenThreshold(clamp01(parseD(threshold.getText(), r.brokenThreshold() * 100) / 100.0))
                .withProbeSize((int) parseD(probeSize.getText(), r.probeSize()))
                .withCooldownMs((long) parseD(cooldown.getText(), r.cooldownMs()))
                .withUseHammer(useHammer.isSelected())
                .withHammerSlot(valueOr(hammerBar, r.hammerBarKey()), slotKey(hammerSlot, r.hammerSlotKey()))
                .withReturnToMainBar(returnMain.isSelected())
                .withSwapEnabled(swapEnabled.isSelected())
                .withToggleInventory(toggleInv.isSelected())));
    }

    private void rebuildSwapList(List<Point2D> items) {
        swapList.getChildren().clear();
        if (items.isEmpty()) swapList.getChildren().add(muted("Henüz yedek item eklenmedi"));
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Point2D pt = items.get(i);
            Label name = new Label((i + 1) + ". item");
            name.setMinWidth(80);
            swapList.getChildren().add(row(10, name, new Label("(" + pt.x() + ", " + pt.y() + ")"),
                    danger("Sil", () -> Thread.ofVirtual().start(() -> ctx.removeSwapItem(idx)))));
        }
    }

    /** Shows the latest live crop and red ratio around the weapon slot. */
    public void showLive(AppContext.ProbePreview p) {
        if (!p.calibrated()) {
            liveView.setImage(null);
            liveBar.setProgress(0);
            liveLabel.setText("Önce silah slotunu seçin");
            return;
        }
        if (p.crop() != null) liveView.setImage(toImage(p.crop()));
        liveBar.setProgress(p.value());
        boolean broken = p.value() >= ctx.profile().repair().brokenThreshold();
        liveLabel.setText("Kırmızı %" + Math.round(p.value() * 100) + " → " + (broken ? "KIRIK" : "SAĞLAM"));
    }

    /** Live "inventory open?" line. */
    public void showInventory(AppContext.ProbePreview p) {
        inventory.showLive(p);
    }
}
