package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.VipConfig;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * "VIP Kasa" page: inventory grid calibration, the ticked slots (watched and deposited), bag-full check with a live
 * count, dump options and the deposited / failed counters.
 */
public final class VipView extends ProfileView {
    private final CheckBox enabled = new CheckBox("Aktif");
    private final Label slot1Label = new Label("(seçilmedi)");
    private final Label slotLastLabel = new Label("(seçilmedi)");
    private final Label buttonLabel = new Label("(seçilmedi)");
    private final Label vipSlot1Label = new Label("(seçilmedi)");
    private final Label gridLabel = muted("");
    private final Label emptyHint = muted("");
    private final ImageView emptyThumb = new ImageView();
    private final TextField similarity = new TextField();
    private final ImageView liveView = new ImageView();
    private final ProgressBar liveBar = new ProgressBar(0);
    private final Label liveLabel = new Label("Dolu: --");
    private final Label counters = new Label("Aktarılan: 0, Başarısız: 0");
    private final List<ToggleButton> slotButtons = new ArrayList<>();
    private final CheckBox doubleClick = new CheckBox("VIP butonuna çift tıkla");
    private final CheckBox enterEach = new CheckBox("Her slottan sonra Enter (yığın onayı)");
    private final CheckBox escClose = new CheckBox("Bitince Esc ile kapat");
    private final TextField stepDelay = new TextField();
    private final Label manualHint = muted("");
    private final InventoryAnchorCard inventory;
    private final Node node;
    private UiKit.Section calibSection;

    public VipView(AppContext ctx, Consumer<Profile> sink, BiConsumer<String, Consumer<PointPick>> pickPoint,
                   String hotkey) {
        super(ctx, sink);
        inventory = new InventoryAnchorCard(ctx, pickPoint);
        similarity.setPrefColumnCount(4);
        stepDelay.setPrefColumnCount(5);
        for (var c : List.of(enabled, doubleClick, enterEach, escClose)) c.setOnAction(e -> commit());
        onCommit(similarity, this::commit);
        onCommit(stepDelay, this::commit);
        liveView.setPreserveRatio(true);
        liveView.setSmooth(false);
        liveView.setFitHeight(110);
        emptyThumb.setPreserveRatio(true);
        emptyThumb.setSmooth(false);
        emptyThumb.setFitHeight(32);
        liveBar.getStyleClass().add("km-mp");
        liveBar.setMaxWidth(Double.MAX_VALUE);
        javafx.scene.layout.HBox.setHgrow(liveBar, javafx.scene.layout.Priority.ALWAYS);
        noShrink(liveLabel);
        liveView.setFitWidth(280);
        liveLabel.getStyleClass().add("km-vital-value");

        Button pick1 = mini("Seç", () -> pickPoint.accept("Envanter 1. Slotun Ortası (sol üst)",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("slot1", pick.screen()))));
        Button pickLast = mini("Seç", () -> pickPoint.accept("Envanter 28. Slotun Ortası (sağ alt)",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("slotLast", pick.screen()))));
        Button pickButton = mini("Seç", () -> pickPoint.accept("VIP Kasa Butonu",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("button", pick.screen()))));
        Button pickVip1 = mini("Seç", () -> pickPoint.accept(
                "VIP Penceresi Açıkken Envanter 1. Slot",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("vipSlot1", pick.screen()))));
        Button pickEmpty = mini("Seç", () -> pickPoint.accept("Boş Bir Envanter Slotunun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    boolean ok = ctx.onVipEmptySlotPicked(pick.local(), pick.frame());
                    if (!ok) javafx.application.Platform.runLater(
                            () -> emptyHint.setText("Önce 1. ve 28. slotu seçin (kutu boyutu oradan gelir)."));
                })));
        gridLabel.setWrapText(true);
        emptyHint.setWrapText(true);
        calibSection = section("vip.setup", "Kurulum", true,
                step("1. Envanter 1. slot (sol üst)", slot1Label, pick1),
                step("2. Envanter 28. slot (sağ alt)", slotLastLabel, pickLast), gridLabel,
                step("3. VIP kasa butonu", buttonLabel, pickButton),
                step("4. Boş slot örneği", emptyHint, pickEmpty), emptyThumb,
                step("VIP açıkken 1. slot (isteğe bağlı)", vipSlot1Label, pickVip1),
                help("Envanter açıkken seçin. 1. ve 28. slottan tüm ızgara (7×4) hesaplanır. Son adım yalnızca "
                        + "VIP açılınca envanter kayıyorsa gerekir."));

        javafx.scene.layout.HBox reading = new javafx.scene.layout.HBox(8, liveBar, liveLabel);
        reading.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox live = new VBox(6, liveView, reading);
        live.getStyleClass().add("km-live");
        UiKit.Section check = section("vip.check", "Çanta dolu kontrolü", false,
                live, field("Boş benzerliği (%)", similarity),
                note("İşaretli slotların hepsi boş örneğe benzemiyorsa çanta dolu sayılır."));

        GridPane grid = new GridPane();
        grid.setHgap(4);
        grid.setVgap(4);
        for (int n = 1; n <= VipConfig.SLOTS; n++) {
            ToggleButton b = new ToggleButton(Integer.toString(n));
            b.setPrefSize(40, 32);
            b.setMinSize(30, 28);
            b.getStyleClass().add("km-slot");
            b.setOnAction(e -> commit());
            slotButtons.add(b);
            grid.add(b, (n - 1) % VipConfig.COLS, (n - 1) / VipConfig.COLS);
        }
        UiKit.Section protect = section("vip.slots", "Aktarılacak slotlar", false, grid,
                note("İşaretli slotlar izlenir ve VIP'e atılır. İşaretsizlere (pot, tamir kağıdı, TP vb.) hiç "
                        + "dokunulmaz."));

        Button dumpNow = new Button("Şimdi boşalt");
        dumpNow.setMaxWidth(Double.MAX_VALUE);
        manualHint.setWrapText(true);
        counters.getStyleClass().add("km-muted");
        dumpNow.getStyleClass().add("km-pill");
        // Kotomate minimises itself first so the keys reach the game, not this window.
        dumpNow.setOnAction(e -> GameFocus.yieldThen(dumpNow, ctx::dumpVipNow, ok -> manualHint.setText(ok
                ? "Sıraya alındı." : "Önce ▶ BAŞLAT ve kalibrasyonu tamamlayın.")));
        UiKit.Section dump = section("vip.dump", "Boşaltma", true,
                dumpNow, manualHint, counters, sw(doubleClick), sw(enterEach), sw(escClose),
                field("Adım arası (ms)", stepDelay),
                note("Her sağ tıktan sonra slotun boşaldığı ekrandan teyit edilir; boşalmazsa 2 kez daha denenir."));
        node = page("Kasa", hotkey, enabled,
                note("İşaretli slotların hepsi dolunca VIP'e aktarır (en az 30 sn arayla). Envanter kapalıysa "
                        + "dakikada bir açıp bakar, dolu değilse geri kapatır."),
                calibSection.node(), dump.node(), protect.node(), check.node(), inventory.node());
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        inventory.refresh();
        VipConfig v = p.vip();
        enabled.setSelected(v.enabled());
        slot1Label.setText(fmt(v.slot1()));
        slotLastLabel.setText(fmt(v.slotLast()));
        buttonLabel.setText(fmt(v.vipButton()));
        vipSlot1Label.setText(fmt(v.vipSlot1()));
        gridLabel.setText(v.gridCalibrated()
                ? String.format("Slot aralığı: %.1f × %.1f px, örnek kutusu %d px", v.spacingX(), v.spacingY(),
                v.probeSize())
                : (v.slot1() != null && v.slotLast() != null ? "28. slot, 1. slotun sağ altında olmalı." : ""));
        emptyThumb.setImage(ctx.vipEmptySample() == null ? null : toImage(ctx.vipEmptySample()));
        if (ctx.vipEmptySample() != null) emptyHint.setText("Tamam");
        else if (emptyHint.getText().isEmpty() || "Tamam".equals(emptyHint.getText())) emptyHint.setText("seçilmedi");
        int done = (v.slot1() != null ? 1 : 0) + (v.slotLast() != null ? 1 : 0) + (v.vipButton() != null ? 1 : 0)
                + (ctx.vipEmptySample() != null ? 1 : 0);
        calibSection.summary(done == 4 ? "4 adım tamam" : done + " / 4 adım tamam");
        emptyHint.setText(ctx.vipEmptySample() == null ? "(örnek yok)" : "");
        similarity.setText(Long.toString(Math.round(v.emptySimilarity() * 100)));
        for (int i = 0; i < slotButtons.size(); i++) slotButtons.get(i).setSelected(v.isTransfer(i + 1));
        doubleClick.setSelected(v.doubleClickButton());
        enterEach.setSelected(v.enterAfterEach());
        escClose.setSelected(v.closeWithEsc());
        stepDelay.setText(Long.toString(v.stepDelayMs()));
    }

    private static String fmt(Point2D pt) {
        return pt == null ? "(seçilmedi)" : "(" + pt.x() + ", " + pt.y() + ")";
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        VipConfig v = p.vip();
        List<Integer> ticked = new ArrayList<>();
        for (int i = 0; i < slotButtons.size(); i++) if (slotButtons.get(i).isSelected()) ticked.add(i + 1);
        push(p.withVip(v.withEnabled(enabled.isSelected())
                .withEmptySimilarity(clamp01(parseD(similarity.getText(), v.emptySimilarity() * 100) / 100.0))
                .withTransferSlots(ticked)
                .withDoubleClickButton(doubleClick.isSelected())
                .withEnterAfterEach(enterEach.isSelected())
                .withCloseWithEsc(escClose.isSelected())
                .withStepDelayMs(Math.max(100, (long) parseD(stepDelay.getText(), v.stepDelayMs())))));
    }

    /** Shows the live crop of the grid, how many ticked slots look full, and the dump counters. */
    public void showLive(AppContext.ProbePreview p) {
        var m = ctx.vipModule();
        if (m != null) counters.setText("Aktarılan: " + m.depositedCount() + ", Başarısız: " + m.failedCount());
        if (p.crop() != null) liveView.setImage(toImage(p.crop()));
        else liveView.setImage(null);
        VipConfig v = ctx.profile().vip();
        if (!p.calibrated()) {
            liveBar.setProgress(0);
            liveLabel.setText(v.gridCalibrated() ? "Boş slot örneği alın" : "Önce ızgarayı seçin");
            return;
        }
        int ticked = v.transferSlots().size();
        if (ticked == 0) {
            liveBar.setProgress(0);
            liveLabel.setText("Aktarılacak slot işaretleyin");
            return;
        }
        int full = (int) Math.round(p.value());
        liveBar.setProgress(full / (double) ticked);
        liveLabel.setText("Dolu: " + full + " / " + ticked + " işaretli slot" + (full >= ticked ? " → DOLU" : ""));
    }

    /** Live "inventory open?" line. */
    public void showInventory(AppContext.ProbePreview p) {
        inventory.showLive(p);
    }
}
