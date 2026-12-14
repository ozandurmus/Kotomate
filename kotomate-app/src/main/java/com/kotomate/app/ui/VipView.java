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

    public VipView(AppContext ctx, Consumer<Profile> sink, BiConsumer<String, Consumer<PointPick>> pickPoint) {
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
        liveBar.setPrefWidth(220);
        liveLabel.getStyleClass().add("km-vital-value");

        VBox general = card(title("VIP Kasa"), enabled,
                muted("İşaretli slotların hepsi dolunca VIP'e aktarır (en az 30 sn arayla). Envanter kapalıysa"
                        + " dakikada bir açıp bakar, dolu değilse geri kapatır."));

        Button pick1 = tonal("1. Slotu Seç", () -> pickPoint.accept("Envanter 1. Slotun Ortası (sol üst)",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("slot1", pick.screen()))));
        Button pickLast = tonal("28. Slotu Seç", () -> pickPoint.accept("Envanter 28. Slotun Ortası (sağ alt)",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("slotLast", pick.screen()))));
        Button pickButton = tonal("VIP Butonunu Seç", () -> pickPoint.accept("VIP Kasa Butonu",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("button", pick.screen()))));
        Button pickVip1 = tonal("VIP Açıkken 1. Slotu Seç", () -> pickPoint.accept(
                "VIP Penceresi Açıkken Envanter 1. Slot",
                pick -> Thread.ofVirtual().start(() -> ctx.onVipPointPicked("vipSlot1", pick.screen()))));
        Button pickEmpty = tonal("Boş Slot Örneği Al", () -> pickPoint.accept("Boş Bir Envanter Slotunun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    boolean ok = ctx.onVipEmptySlotPicked(pick.local(), pick.frame());
                    if (!ok) javafx.application.Platform.runLater(
                            () -> emptyHint.setText("Önce 1. ve 28. slotu seçin (kutu boyutu oradan gelir)."));
                })));
        VBox calib = card(title("Kalibrasyon"),
                muted("Envanter açıkken seçin. 1. ve 28. slottan tüm ızgara (7×4) hesaplanır."),
                row(10, pick1, slot1Label), row(10, pickLast, slotLastLabel), gridLabel,
                row(10, pickButton, buttonLabel),
                row(10, pickVip1, vipSlot1Label,
                        muted("İsteğe bağlı: VIP açılınca envanter kayıyorsa.")),
                row(10, pickEmpty, emptyThumb, emptyHint));

        VBox live = new VBox(6, sectionLabel("CANLI ÖNİZLEME (envanter ızgarası)"), liveView,
                row(10, liveBar, liveLabel));
        live.getStyleClass().add("km-live");
        VBox check = card(title("Çanta Dolu Kontrolü"),
                muted("İşaretli slotların hepsi boş örneğe benzemiyorsa çanta dolu sayılır."),
                row(10, new Label("Boş benzerliği (%)"), similarity), live);

        GridPane grid = new GridPane();
        grid.setHgap(6);
        grid.setVgap(6);
        for (int n = 1; n <= VipConfig.SLOTS; n++) {
            ToggleButton b = new ToggleButton("s" + n);
            b.setPrefSize(44, 36);
            b.getStyleClass().add("km-slot");
            b.setOnAction(e -> commit());
            slotButtons.add(b);
            grid.add(b, (n - 1) % VipConfig.COLS, (n - 1) / VipConfig.COLS);
        }
        VBox protect = card(title("Aktarılacak slotlar (işaretle)"),
                muted("İşaretli slotlar izlenir ve VIP'e atılır. İşaretsizlere (pot, tamir kağıdı, TP vb.)"
                        + " hiç dokunulmaz."), grid);

        Button dumpNow = new Button("Şimdi Boşalt");
        dumpNow.getStyleClass().add("km-pill");
        // Kotomate minimises itself first so the keys reach the game, not this window.
        dumpNow.setOnAction(e -> GameFocus.yieldThen(dumpNow, ctx::dumpVipNow, ok -> manualHint.setText(ok
                ? "Sıraya alındı." : "Önce ▶ BAŞLAT ve kalibrasyonu tamamlayın.")));
        VBox dump = card(title("Boşaltma"), doubleClick, enterEach, escClose,
                row(10, new Label("Adım arası (ms)"), stepDelay), row(10, dumpNow, manualHint),
                muted("Her sağ tıktan sonra slotun boşaldığı ekrandan teyit edilir; boşalmazsa 2 kez daha denenir."),
                counters);
        node = scroll(new VBox(12, general, inventory.node(), calib, check, protect, dump));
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
