package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.CapturedSelection;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.LootConfig;
import com.kotomate.vision.CapturedFrame;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * "Oto Loot" card on the Farm page: on/off, chest pictures (several angles), the empty loot-window slot, an
 * optional search area, thresholds and timings, a one-shot test and the counters. Settings live in loot.properties.
 */
final class LootCard {
    private final AppContext ctx;
    private final CheckBox enabled = new CheckBox("Oto Loot Aktif");
    private final CheckBox learn = new CheckBox("Öğrenme modu");
    private final TextField learnThr = new TextField();
    private final CheckBox escClose = new CheckBox("Bitince pencere açık kalırsa Esc ile kapat");
    private final TextField chestThr = new TextField();
    private final TextField slotThr = new TextField();
    private final TextField checkMs = new TextField();
    private final TextField openWait = new TextField();
    private final TextField clickDelay = new TextField();
    private final FlowPane chestThumbs = new FlowPane(6, 6);
    private final ImageView slotThumb = new ImageView();
    private final Label chestNote = muted("");
    private final Label slotNote = muted("");
    private final Label areaNote = muted("");
    private final Label testNote = muted("");
    private final Label counters = muted("");
    private final Node node;
    private boolean refreshing;

    LootCard(AppContext ctx, BiConsumer<String, Consumer<CapturedSelection>> pickRegion,
             BiConsumer<String, Consumer<PointPick>> pickPoint) {
        this.ctx = ctx;
        for (TextField f : new TextField[]{chestThr, slotThr}) f.setPrefColumnCount(4);
        for (TextField f : new TextField[]{checkMs, openWait, clickDelay}) f.setPrefColumnCount(5);
        enabled.setOnAction(e -> commit());
        escClose.setOnAction(e -> commit());
        learn.setOnAction(e -> commit());
        learnThr.setPrefColumnCount(4);
        onCommit(learnThr, this::commit);
        for (TextField f : new TextField[]{chestThr, slotThr, checkMs, openWait, clickDelay}) onCommit(f, this::commit);
        slotThumb.setPreserveRatio(true);
        slotThumb.setSmooth(false);
        slotThumb.setFitHeight(36);

        Button addChest = tonal("+ Sandık Örneği Ekle (Ekrandan)", () -> pickRegion.accept("sandık",
                sel -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onLootChestPicked(sel);
                    Platform.runLater(() -> chestNote.setText(msg));
                })));
        Button clearChests = danger("Örnekleri Sil", () -> Thread.ofVirtual().start(ctx::clearLootChests));
        Button pickSlot = tonal("Boş Loot Kutusunu Seç", () -> pickPoint.accept(
                "Açık loot penceresinde BOŞ (siyah) bir kutunun ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onLootSlotPicked(pick.local(), pick.frame());
                    Platform.runLater(() -> slotNote.setText(msg));
                })));
        Button pickArea = tonal("Arama Alanı Seç", () -> pickRegion.accept("loot alanı",
                sel -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onLootAreaPicked(sel);
                    Platform.runLater(() -> areaNote.setText(msg));
                })));
        Button resetArea = danger("Varsayılan", () -> Thread.ofVirtual().start(
                () -> ctx.setLootConfig(ctx.lootConfig().withSearchArea(null))));
        Button openLearnDir = danger("Kayıt klasörünü aç", () -> Thread.ofVirtual().start(() -> {
            try {
                java.awt.Desktop.getDesktop().open(AppContext.lootLearnDir().toFile());
            } catch (Exception ex) {
                Platform.runLater(() -> testNote.setText("Klasör açılamadı: " + ex.getMessage()));
            }
        }));
        Button test = new Button("Test Et");
        test.getStyleClass().add("km-pill");
        test.setOnAction(e -> GameFocus.yieldThen(test, () -> {
            String msg = ctx.testLoot();
            Platform.runLater(() -> testNote.setText(msg));
            return true;
        }, ok -> { }));

        node = card(title("Oto Loot"), enabled,
                muted("Yaratık ölünce yere düşen sandığı ekranda arar, tıklar; açılan loot penceresindeki dolu"
                        + " kutulara sol tıklayıp itemleri alır (3, 4 ya da 6 kutu fark etmez). Açılmayan ya da"
                        + " boş çıkan sandığa o noktada bir süre tekrar tıklamaz. Kontrol panelinde \"Loot\" olarak"
                        + " görünür (Alt+9)."),
                sectionLabel("1) SANDIK ÖRNEKLERİ"),
                muted("Yerdeki sandığın etrafına sıkı bir kutu çiz. Sandık her açıdan farklı göründüğü için"
                        + " birkaç farklı açıdan (önden, yandan) örnek ekle."),
                row(10, addChest, clearChests, chestNote), chestThumbs,
                sectionLabel("2) LOOT KUTUSU"),
                muted("Bir sandığı açık bırak, sonra bu butona basıp BOŞ (siyah) bir kutunun ortasına tıkla."
                        + " Kutunun kenarı kendiliğinden bulunur."),
                row(10, pickSlot, slotThumb, slotNote),
                sectionLabel("3) ARAMA ALANI (isteğe bağlı)"),
                muted("Seçilmezse oyun ekranının ortası aranır (kenarlardan %15 boşluk)."),
                row(10, pickArea, resetArea, areaNote),
                row(10, new Label("Sandık benzerliği (%)"), chestThr, new Label("Kutu benzerliği (%)"), slotThr),
                row(10, new Label("Arama aralığı (ms)"), checkMs, new Label("Açılma bekleme (ms)"), openWait,
                        new Label("Tıklama arası (ms)"), clickDelay),
                escClose,
                sectionLabel("ÖĞRENME MODU"),
                muted("Açıkken her ölümden (hedefin kırmızı can barı bitince) sonraki 4 sn içinde daha az benzeyen"
                        + " yerleri de dener; tıkladığı yerde loot penceresi açılırsa oradaki sandık görüntüsünü yeni"
                        + " örnek olarak kaydeder. Ayrıca her ölümden sonra ekranı loot-learn klasörüne kaydeder."
                        + " En az bir sandık örneği ve Farm'daki hedef alanı gerekir. Az benzeyen yere tıklayınca"
                        + " karakter oraya yürüyebilir; öğrenme bitince kapat."),
                row(10, learn, new Label("Öğrenirken en düşük benzerlik (%)"), learnThr, openLearnDir),
                row(10, test, testNote), counters);
    }

    Node node() {
        return node;
    }

    void show(LootConfig c) {
        refreshing = true;
        try {
            enabled.setSelected(c.enabled());
            escClose.setSelected(c.closeWithEsc());
            learn.setSelected(c.learn());
            learnThr.setText(Long.toString(Math.round(c.learnThreshold() * 100)));
            chestThr.setText(Long.toString(Math.round(c.chestThreshold() * 100)));
            slotThr.setText(Long.toString(Math.round(c.slotThreshold() * 100)));
            checkMs.setText(Long.toString(c.checkMs()));
            openWait.setText(Long.toString(c.openWaitMs()));
            clickDelay.setText(Long.toString(c.clickDelayMs()));
            areaNote.setText(c.searchArea() == null ? "(varsayılan)" : "(" + c.searchArea().x() + ", "
                    + c.searchArea().y() + ", " + c.searchArea().width() + "×" + c.searchArea().height() + ")");
            chestThumbs.getChildren().clear();
            for (CapturedFrame f : ctx.lootChestSamples()) {
                ImageView iv = new ImageView(toImage(f));
                iv.setPreserveRatio(true);
                iv.setFitHeight(40);
                chestThumbs.getChildren().add(iv);
            }
            if (ctx.lootChestSamples().isEmpty()) chestThumbs.getChildren().add(muted("(sandık örneği yok)"));
            CapturedFrame slot = ctx.lootSlotSample();
            slotThumb.setImage(slot == null ? null : toImage(slot));
            if (slot == null && slotNote.getText().isEmpty()) slotNote.setText("(seçilmedi)");
            var m = ctx.lootModule();
            if (m != null) {
                counters.setText("Ölüm: " + m.killCount() + ", açılan sandık: " + m.openedCount()
                        + ", alınan item: " + m.pickedCount() + ", açılmayan: " + m.missedCount()
                        + ", öğrenilen görüntü: " + m.learnedCount());
            }
        } finally {
            refreshing = false;
        }
    }

    private void commit() {
        if (refreshing) return;
        LootConfig c = ctx.lootConfig();
        LootConfig n = c.withEnabled(enabled.isSelected())
                .withCloseWithEsc(escClose.isSelected())
                .withLearn(learn.isSelected())
                .withLearnThreshold(parseD(learnThr.getText(), c.learnThreshold() * 100) / 100.0)
                .withChestThreshold(parseD(chestThr.getText(), c.chestThreshold() * 100) / 100.0)
                .withSlotThreshold(parseD(slotThr.getText(), c.slotThreshold() * 100) / 100.0)
                .withCheckMs((long) parseD(checkMs.getText(), c.checkMs()))
                .withOpenWaitMs((long) parseD(openWait.getText(), c.openWaitMs()))
                .withClickDelayMs((long) parseD(clickDelay.getText(), c.clickDelayMs()));
        Thread.ofVirtual().start(() -> ctx.setLootConfig(n));
    }
}
