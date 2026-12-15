package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.CapturedSelection;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.LootConfig;
import com.kotomate.core.config.ProfileConfig.Profile;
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
 * "Loot" page: on/off, chest pictures (several angles), the empty loot-window slot, an optional search area,
 * thresholds and timings, a one-shot test and the counters. Settings live in loot.properties.
 */
public final class LootView extends ProfileView {
    private final CheckBox enabled = new CheckBox("Oto Loot");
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
    private boolean loading;
    private final UiKit.Section setup;

    public LootView(AppContext ctx, Consumer<Profile> sink,
                    BiConsumer<String, Consumer<CapturedSelection>> pickRegion,
                    BiConsumer<String, Consumer<PointPick>> pickPoint, String hotkey) {
        super(ctx, sink);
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

        Button addChest = mini("+ Örnek ekle", () -> pickRegion.accept("sandık",
                sel -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onLootChestPicked(sel);
                    Platform.runLater(() -> chestNote.setText(msg));
                })));
        Button clearChests = danger("Sil", () -> Thread.ofVirtual().start(ctx::clearLootChests));
        Button pickSlot = mini("Seç", () -> pickPoint.accept(
                "Açık loot penceresinde BOŞ (siyah) bir kutunun ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onLootSlotPicked(pick.local(), pick.frame());
                    Platform.runLater(() -> slotNote.setText(msg));
                })));
        Button pickArea = mini("Seç", () -> pickRegion.accept("loot alanı",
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
        Button test = new Button("Şimdi test et");
        test.setMaxWidth(Double.MAX_VALUE);
        test.getStyleClass().add("km-pill");
        test.setOnAction(e -> GameFocus.yieldThen(test, () -> {
            String msg = ctx.testLoot();
            Platform.runLater(() -> testNote.setText(msg));
            return true;
        }, ok -> { }));

        chestNote.setWrapText(true);
        testNote.setWrapText(true);
        counters.setWrapText(true);
        setup = section("loot.setup", "Kurulum", true,
                step("1. Sandık örnekleri (birkaç açıdan)", chestNote, addChest, clearChests), chestThumbs,
                step("2. Boş loot kutusu", slotNote, pickSlot), slotThumb,
                step("3. Arama alanı (isteğe bağlı)", areaNote, pickArea, resetArea),
                help("Sandık örneği: yerdeki sandığın etrafına sıkı bir kutu çiz. Sandık her açıdan farklı "
                        + "göründüğü için önden ve yandan birkaç örnek ekle. Loot kutusu: bir sandığı açık bırak, "
                        + "\"Seç\"e basıp BOŞ (siyah) bir kutunun ortasına tıkla; kutunun kenarı kendiliğinden "
                        + "bulunur. Arama alanı seçilmezse oyun ekranının ortası aranır (kenarlardan %15 boşluk)."));
        UiKit.Section tune = section("loot.tune", "Eşikler ve zamanlama", false,
                field("Sandık benzerliği (%)", chestThr), field("Kutu benzerliği (%)", slotThr),
                field("Arama aralığı (ms)", checkMs), field("Açılma bekleme (ms)", openWait),
                field("Tıklama arası (ms)", clickDelay), sw(escClose));
        UiKit.Section learning = section("loot.learn", "Öğrenme modu", false,
                sw(learn), field("Öğrenirken en düşük benzerlik (%)", learnThr), row(6, openLearnDir),
                help("Açıkken her ölümden (hedefin kırmızı can barı bitince) sonraki 4 sn içinde daha az benzeyen "
                        + "yerleri de dener; tıkladığı yerde loot penceresi açılırsa oradaki sandık görüntüsünü "
                        + "yeni örnek olarak kaydeder. Ayrıca her ölümden sonra ekranı loot-learn klasörüne "
                        + "kaydeder. En az bir sandık örneği ve Farm'daki hedef alanı gerekir. Az benzeyen yere "
                        + "tıklayınca karakter oraya yürüyebilir; öğrenme bitince kapat."));
        node = page("Loot", hotkey, enabled,
                note("Yaratık ölünce yere düşen sandığı bulur, tıklar ve açılan penceredeki itemleri alır."),
                setup.node(), card(test, testNote, counters), tune.node(), learning.node());
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        show(ctx.lootConfig());
    }

    private void show(LootConfig c) {
        loading = true;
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
            CapturedFrame slot = ctx.lootSlotSample();
            slotThumb.setImage(slot == null ? null : toImage(slot));
            if (slot == null && slotNote.getText().isEmpty()) slotNote.setText("(seçilmedi)");
            int chests = ctx.lootChestSamples().size();
            if (chestNote.getText().isEmpty() || chestNote.getText().endsWith("örnek")
                    || chestNote.getText().startsWith("(")) {
                chestNote.setText(chests == 0 ? "(yok)" : chests + " örnek");
            }
            if (slot != null && (slotNote.getText().isEmpty() || slotNote.getText().startsWith("("))) {
                slotNote.setText("Tamam");
            }
            setup.summary((chests == 0 ? "Sandık örneği yok" : chests + " sandık örneği") + " · loot kutusu "
                    + (slot == null ? "seçilmedi" : "tamam"));
            var m = ctx.lootModule();
            if (m != null) {
                counters.setText("Ölüm: " + m.killCount() + ", açılan sandık: " + m.openedCount()
                        + ", alınan item: " + m.pickedCount() + ", açılmayan: " + m.missedCount()
                        + ", öğrenilen görüntü: " + m.learnedCount());
            }
        } finally {
            loading = false;
        }
    }

    private void commit() {
        if (loading) return;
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
