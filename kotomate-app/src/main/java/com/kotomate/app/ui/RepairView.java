package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.WeaponSwapConfig;
import javafx.application.Platform;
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
    private final CheckBox toggleInv = new CheckBox("Rpr açıkken envanteri hep açık tut (kapalıysa I ile aç)");
    private final VBox swapList = new VBox(8);
    private final Label manualHint = muted("");
    private final InventoryAnchorCard inventory;
    // recovery weapon swap
    private final CheckBox swapOn = new CheckBox("Aktif");
    private final ComboBox<String> swapBar = combo(List.of("MP", "HP"));
    private final TextField swapLow = new TextField();
    private final TextField swapHigh = new TextField();
    private final CheckBox swapDrag = new CheckBox("Sağ tık yerine sürükle-bırak");
    private final Label swapSlot = new Label("(seçilmedi)");
    private final Label wornSlot = new Label("(seçilmedi)");
    private final ImageView mainThumb = new ImageView();
    private final ImageView recoveryThumb = new ImageView();
    private final Label swapInfo = muted("");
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
        // Kotomate minimises itself first so the keys reach the game, not this window.
        equipNow.setOnAction(e -> GameFocus.yieldThen(equipNow, ctx::equipSwapItemsNow, ok -> manualHint.setText(ok
                ? "Sıraya alındı." : "Önce ▶ BAŞLAT ve en az bir yedek item ekleyin.")));
        VBox swap = card(title("Yedek İtemler"), swapEnabled, toggleInv,
                muted("Sağ tık ile giyilir; kırık görünen yedek atlanır. Kalibrasyonda envanter açık olmalı."),
                addItem, swapList, row(10, equipNow, manualHint));
        for (ImageView v : List.of(mainThumb, recoveryThumb)) {
            v.setPreserveRatio(true);
            v.setSmooth(false);
            v.setFitHeight(28);
        }
        swapLow.setPrefColumnCount(4);
        swapHigh.setPrefColumnCount(4);
        swapOn.setOnAction(e -> commitSwap());
        swapDrag.setOnAction(e -> commitSwap());
        swapBar.setOnAction(e -> commitSwap());
        onCommit(swapLow, this::commitSwap);
        onCommit(swapHigh, this::commitSwap);
        Button pickSwapSlot = tonal("Yedek Silah Slotu", () -> pickPoint.accept(
                "Envanterde bekleyen diğer silah (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onWeaponSwapSlotPicked(pick.screen()))));
        Button pickMain = tonal("Ana Silah Örneği", () -> pickPoint.accept(
                "Ana silah TAKILIYKEN takılı silah slotu", pick -> learnWeapon(false, pick)));
        Button pickRecovery = tonal("Recovery Silah Örneği", () -> pickPoint.accept(
                "Recovery silah TAKILIYKEN takılı silah slotu", pick -> learnWeapon(true, pick)));
        VBox recovery = card(title("Recovery Silahı (HP / MP'ye göre)"),
                row(10, swapOn, swapBar, new Label("şunun altına düşünce tak (%)"), swapLow,
                        new Label("şunun üstüne çıkınca ana silaha dön (%)"), swapHigh),
                muted("Örn. Mage: MP %30 altında MP recovery asası, %90 üstünde ana asa. Takılı olmayan silah hep"),
                muted("aynı envanter slotunda durur; sağ tık iki silahı yer değiştirir."),
                row(10, pickSwapSlot, swapSlot, swapDrag),
                row(10, pickMain, mainThumb, pickRecovery, recoveryThumb, wornSlot),
                muted("Örnekler isteğe bağlı: takılı silahı tanıyıp yanlışsa düzeltir, doğruysa hiç tıklamaz."),
                swapInfo);
        node = scroll(new VBox(12, watch, inventory.node(), hammer, swap, recovery));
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
        WeaponSwapConfig ws = p.weaponSwap();
        swapOn.setSelected(ws.enabled());
        swapBar.setValue("hp".equals(ws.bar()) ? "HP" : "MP");
        swapLow.setText(Long.toString(Math.round(ws.low() * 100)));
        swapHigh.setText(Long.toString(Math.round(ws.high() * 100)));
        swapDrag.setSelected(ws.drag());
        Point2D ss = ws.swapSlot();
        swapSlot.setText(ss == null ? "(seçilmedi)" : "(" + ss.x() + ", " + ss.y() + ")");
        wornSlot.setText(ws.equippedSlot() == null ? "takılı slot: (seçilmedi)"
                : "takılı slot: (" + ws.equippedSlot().x() + ", " + ws.equippedSlot().y() + ")");
        mainThumb.setImage(ctx.weaponSample(false) == null ? null : toImage(ctx.weaponSample(false)));
        recoveryThumb.setImage(ctx.weaponSample(true) == null ? null : toImage(ctx.weaponSample(true)));
    }

    private void learnWeapon(boolean recovery, PointPick pick) {
        Thread.ofVirtual().start(() -> {
            boolean ok = ctx.onWeaponSamplePicked(recovery, pick.screen(), pick.local(), pick.frame());
            if (!ok) Platform.runLater(() -> swapInfo.setText("Seçim ekran dışında, tekrar deneyin."));
        });
    }

    private void commitSwap() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        WeaponSwapConfig w = p.weaponSwap();
        String bar = "HP".equals(swapBar.getValue()) ? "hp" : "mp";
        push(p.withWeaponSwap(w.withEnabled(swapOn.isSelected())
                .withRule(bar, clamp01(parseD(swapLow.getText(), w.low() * 100) / 100.0),
                        clamp01(parseD(swapHigh.getText(), w.high() * 100) / 100.0))
                .withDrag(swapDrag.isSelected())));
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
