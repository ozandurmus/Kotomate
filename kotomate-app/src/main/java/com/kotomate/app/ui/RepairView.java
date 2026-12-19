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
    private final Label leftCoords = new Label("(seçilmedi)");
    private final ComboBox<String> weaponType = combo(List.of(TWO_HANDED, DUAL));
    private final Label rightCoords = new Label("(seçilmedi)");
    private final VBox rightList = new VBox(8);
    private final Label swapNote = muted("");
    // Durability tracking and the Genie hammer
    static final String BY_COLOUR = "Kırmızılık (ikon rengi)";
    static final String BY_DURABILITY = "Durability (tooltip)";
    private final ComboBox<String> trackBy = combo(List.of(BY_COLOUR, BY_DURABILITY));
    private final TextField durabilityMin = new TextField();
    private final Label tooltipArea = new Label("(seçilmedi)");
    private final Label durabilityLive = muted("Son okuma: -");
    private final VBox durabilityBox = new VBox(8);
    private final CheckBox genieOn = new CheckBox("Sağlam silah kalmayınca Genie hammer'ı aç");
    private final Label genieButton = new Label("(seçilmedi)");
    private final Label genieOther = new Label("(seçilmedi)");
    private final Label genieCheckbox = new Label("(seçilmedi)");
    private final Label genieClose = new Label("(seçilmedi)");
    private final VBox genieBox = new VBox(8);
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
    private final CheckBox swapOn = new CheckBox("Recovery silahı aktif");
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
    private Node rightStep;
    private Node weaponStep;
    private Node leftStep;
    private UiKit.Section watchSection;
    private UiKit.Section swapSection;
    private UiKit.Section recoverySection;
    private Button addItem;
    private Button addRight;
    /** "İki elde iki silah": everything of the left hand is blue, of the right hand green. */
    static final String LEFT_COLOR = "#4a90e2";
    static final String RIGHT_COLOR = "#3fb950";
    static final String TWO_HANDED = "Çift elli (tek silah)";
    static final String DUAL = "İki elde iki silah";

    public RepairView(AppContext ctx, Consumer<Profile> sink, BiConsumer<String, Consumer<PointPick>> pickPoint,
                      String hotkey) {
        super(ctx, sink);
        inventory = new InventoryAnchorCard(ctx, pickPoint);
        threshold.setPrefColumnCount(4);
        probeSize.setPrefColumnCount(4);
        cooldown.setPrefColumnCount(6);
        liveView.setPreserveRatio(true);
        liveView.setSmooth(false);
        liveView.setFitHeight(64);
        liveBar.getStyleClass().add("km-hp");
        liveBar.setMaxWidth(Double.MAX_VALUE);
        javafx.scene.layout.HBox.setHgrow(liveBar, javafx.scene.layout.Priority.ALWAYS);
        noShrink(liveLabel);
        liveLabel.getStyleClass().add("km-vital-value");
        for (CheckBox c : List.of(enabled, useHammer, returnMain, swapEnabled, toggleInv)) c.setOnAction(e -> commit());
        hammerBar.setOnAction(e -> commit());
        trackBy.setOnAction(e -> {
            if (refreshing()) return;
            boolean dura = BY_DURABILITY.equals(trackBy.getValue());
            Thread.ofVirtual().start(() -> ctx.setDurabilityMode(dura));
        });
        durabilityMin.setPrefColumnCount(6);
        onCommit(durabilityMin, () -> {
            if (refreshing()) return;
            int v = (int) parseD(durabilityMin.getText(), ctx.profile().repair().extras().durabilityMin());
            Thread.ofVirtual().start(() -> ctx.setDurabilityMin(v));
        });
        genieOn.setOnAction(e -> {
            if (refreshing()) return;
            boolean on = genieOn.isSelected();
            Thread.ofVirtual().start(() -> ctx.setGenieOnNoWeapon(on));
        });
        weaponType.setOnAction(e -> {
            if (refreshing()) return;
            boolean dual = DUAL.equals(weaponType.getValue());
            Thread.ofVirtual().start(() -> ctx.setDualWield(dual));
        });
        hammerSlot.setOnAction(e -> commit());
        onCommit(threshold, this::commit);
        onCommit(probeSize, this::commit);
        onCommit(cooldown, this::commit);

        Button pickWeapon = mini("Seç", () -> pickPoint.accept(
                "Takılı Silahın Ortasını Seç", pick -> Thread.ofVirtual().start(
                        () -> ctx.onRepairWeaponPicked(pick.screen()))));
        javafx.scene.layout.HBox reading = new javafx.scene.layout.HBox(8, liveBar, liveLabel);
        reading.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox live = new VBox(6, liveView, reading);
        live.getStyleClass().add("km-live");
        Button pickRight = mini("Seç", () -> pickPoint.accept(
                "Sağ eldeki silahın ortasını seç (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onRightWeaponPicked(pick.screen()))));
        rightStep = step("Sağ el silah slotu", rightCoords, pickRight);
        weaponStep = step("Takılı silah slotu", weaponCoords, pickWeapon);
        Button pickLeft = mini("Seç", () -> pickPoint.accept(
                "Sol eldeki silahın ortasını seç (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onRepairWeaponPicked(pick.screen()))));
        leftStep = stripe(step("Sol el silah slotu", leftCoords, pickLeft), LEFT_COLOR);
        tint(pickLeft, LEFT_COLOR);
        tint(pickRight, RIGHT_COLOR);
        rightStep = stripe(rightStep, RIGHT_COLOR);
        addItem = add("+ Yedek item seç (ekrandan)", () -> pickPoint.accept(
                "Envanterdeki Yedek İtemi Seç (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onSwapItemPicked(pick.screen()))));
        addRight = add("+ Sağ el yedeği seç (ekrandan)", () -> pickPoint.accept(
                "Envanterdeki sağ el yedeğini seç (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onRightSwapItemPicked(pick.screen()))));
        Button pickTooltip = mini("Seç", () -> {
            var a = ctx.profile().repair().extras().tooltipArea();
            FrameOverlay.Placement start = a == null ? FrameOverlay.guess(300, 340)
                    : new FrameOverlay.Placement(a.x(), a.y(), a.width(), a.height(), false);
            FrameOverlay.showBar("Silah tooltip'inin çıktığı alan", start, pl -> Thread.ofVirtual().start(
                    () -> ctx.setTooltipArea(pl.x(), pl.y(), pl.width(), pl.height())));
        });
        durabilityLive.setWrapText(true);
        durabilityBox.getChildren().addAll(field("En az durability", durabilityMin),
                step("Tooltip alanı", tooltipArea, pickTooltip), durabilityLive,
                note("Fare takılı silahın üstünde durur, tooltip'teki \"Durability : 1645 / 11000\" okunur. Soldaki "
                        + "sayı bu değerin altına inince, durability'si bu değer ve üstünde olan ilk yedek giyilir. "
                        + "Böyle yedek kalmayınca bir şey yapılmaz: Genie hammer'ı oyunda açık tut, o tamir eder. "
                        + "Sadece çift elli silahta çalışır."));
        watchSection = section("rpr.watch", "Silah kırılma takibi", true,
                field("Silah tipi", weaponType), field("Takip yöntemi", trackBy), durabilityBox,
                weaponStep, leftStep, swapList, addItem, rightStep, rightList, addRight, live,
                field("Kırık eşiği (%)", threshold), field("Kutu (px)", probeSize), field("Bekleme (ms)", cooldown),
                help("Silah kırılınca ikonunda kırmızı ton oluşur. Takılı silah slotunun ortasını seçin, altına "
                        + "yedeklerini ekleyin; kırmızı oranı eşiği geçince tamir / değiştirme yapılır."));
        UiKit.Section hammer = section("rpr.hammer", "Tamir kağıdı", false,
                sw(useHammer), field("Bar ve slot", hammerBar, hammerSlot), sw(returnMain));

        Button equipNow = new Button("Listeyi şimdi giy");
        equipNow.setMaxWidth(Double.MAX_VALUE);
        manualHint.setWrapText(true);
        equipNow.getStyleClass().add("km-pill");
        // Kotomate minimises itself first so the keys reach the game, not this window.
        equipNow.setOnAction(e -> GameFocus.yieldThen(equipNow, ctx::equipSwapItemsNow, ok -> manualHint.setText(ok
                ? "Sıraya alındı." : "Önce ▶ BAŞLAT ve en az bir yedek item ekleyin.")));
        swapNote.setWrapText(true);
        genieBox.getChildren().addAll(
                step("Genie ↓ düğmesi (Genie çubuğunda)", genieButton, geniePick("button",
                        "Knight Genie çubuğundaki ↓ düğmesi", pickPoint)),
                step("Other sekmesi", genieOther, geniePick("other",
                        "Genie penceresinde Other sekmesi (pencere açıkken)", pickPoint)),
                step("Genie hammer kutucuğu", genieCheckbox, geniePick("checkbox",
                        "Other'da \"With the genie hammer ... repair weapons\" kutucuğu (pencere açıkken)", pickPoint)),
                step("Pencereyi kapat (X)", genieClose, geniePick("close",
                        "Genie penceresinin X düğmesi (pencere açıkken)", pickPoint)),
                note("Silah kırık, tamir kağıdı denendi ve sağlam yedek kalmadıysa: Genie açılır, Other'a geçilir, "
                        + "hammer kutucuğu işaretli değilse işaretlenir, pencere kapatılır. Son üç noktayı Genie "
                        + "penceresi açıkken seç."));
        swapSection = section("rpr.swap", "Yedeğe geçiş", false,
                sw(swapEnabled), sw(toggleInv), equipNow, manualHint, swapNote, sw(genieOn), genieBox);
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
        Button pickSwapSlot = mini("Seç", () -> pickPoint.accept(
                "Envanterde bekleyen diğer silah (envanter açıkken)", pick -> Thread.ofVirtual().start(
                        () -> ctx.onWeaponSwapSlotPicked(pick.screen()))));
        Button pickMain = mini("Ana silah", () -> pickPoint.accept(
                "Ana silah TAKILIYKEN takılı silah slotu", pick -> learnWeapon(false, pick)));
        Button pickRecovery = mini("Recovery silah", () -> pickPoint.accept(
                "Recovery silah TAKILIYKEN takılı silah slotu", pick -> learnWeapon(true, pick)));
        swapInfo.setWrapText(true);
        recoverySection = section("rpr.recovery", "Recovery silahı (HP / MP'ye göre)", false,
                sw(swapOn), field("İzlenen bar", swapBar),
                field("Şunun altına düşünce tak (%)", swapLow),
                field("Şunun üstüne çıkınca ana silaha dön (%)", swapHigh),
                step("Envanterde bekleyen silah slotu", swapSlot, pickSwapSlot), sw(swapDrag),
                step("Silah örnekleri (isteğe bağlı)", wornSlot, pickMain, pickRecovery),
                row(8, mainThumb, recoveryThumb), swapInfo,
                help("Örn. Mage: MP %30 altında MP recovery asası, %90 üstünde ana asa. Takılı olmayan silah hep "
                        + "aynı envanter slotunda durur; sağ tık iki silahı yer değiştirir. Örnekler isteğe bağlı: "
                        + "takılı silahı tanıyıp yanlışsa düzeltir, doğruysa hiç tıklamaz."));
        node = page("Tamir", hotkey, enabled, watchSection.node(), hammer.node(), swapSection.node(),
                recoverySection.node(), inventory.node());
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
        boolean dual = r.dual().on();
        var x = r.extras();
        boolean dura = x.durabilityMode();
        trackBy.setValue(dura ? BY_DURABILITY : BY_COLOUR);
        durabilityMin.setText(Integer.toString(x.durabilityMin()));
        var ta = x.tooltipArea();
        tooltipArea.setText(ta == null ? "seçilmedi" : ta.width() + "x" + ta.height());
        durabilityBox.setVisible(dura);
        durabilityBox.setManaged(dura);
        genieOn.setSelected(x.genieOnNoWeapon());
        genieButton.setText(picked(x.genieButton()));
        genieOther.setText(picked(x.genieOtherTab()));
        genieCheckbox.setText(picked(x.genieCheckbox()));
        genieClose.setText(picked(x.genieClose()));
        // The Genie option sits on the icon-colour watch; with durability tracking the user keeps it on.
        for (Node n : List.of(genieBox, genieOn.getParent() == null ? genieOn : genieOn.getParent())) {
            n.setVisible(!dura);
            n.setManaged(!dura);
        }
        genieBox.setDisable(!x.genieOnNoWeapon());
        weaponType.setValue(dual ? DUAL : TWO_HANDED);
        weaponCoords.setText(w == null ? "seçilmedi" : "Tamam");
        leftCoords.setText(w == null ? "seçilmedi" : "Tamam");
        weaponStep.setVisible(!dual);
        weaponStep.setManaged(!dual);
        leftStep.setVisible(dual);
        leftStep.setManaged(dual);
        rightCoords.setText(r.dual().rightSlot() == null ? "seçilmedi" : "Tamam");
        rightStep.setVisible(dual);
        rightStep.setManaged(dual);
        for (Node n : List.of(rightList, addRight)) {
            n.setVisible(dual);
            n.setManaged(dual);
        }
        addItem.setText(dual ? "+ Sol el yedeği seç (ekrandan)" : "+ Yedek item seç (ekrandan)");
        tint(addItem, dual ? LEFT_COLOR : null);
        tint(addRight, RIGHT_COLOR);
        swapNote.setText(dual ? "Mavi: sol el, kırılınca yedeği sağ tıkla giyilir. Yeşil: sağ el, kırılınca yedeği "
                + "sağ el slotuna sürüklenir (sağ tık sol ele gider). Kırık görünen yedek atlanır."
                : "Sağ tık ile giyilir; kırık görünen yedek atlanır. Kalibrasyonda envanter açık olmalı.");
        boolean ready = dual ? w != null && r.dual().rightSlot() != null : w != null;
        watchSection.summary((dual ? "İki el · " : "Çift elli · ") + (ready ? "slotlar tamam · eşik %"
                + Math.round(r.brokenThreshold() * 100) : "slot seçilmedi"));
        threshold.setText(Long.toString(Math.round(r.brokenThreshold() * 100)));
        probeSize.setText(Integer.toString(r.probeSize()));
        cooldown.setText(Long.toString(r.cooldownMs()));
        useHammer.setSelected(r.useHammer());
        hammerBar.setValue(r.hammerBarKey());
        hammerSlot.setValue(slotLabel(r.hammerSlotKey()));
        returnMain.setSelected(r.returnToMainBar());
        swapEnabled.setSelected(r.swapEnabled());
        toggleInv.setSelected(r.toggleInventory());
        rebuildSwapList(r.swapItems(), dual);
        rebuildRightList(r.dual().rightItems());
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

    private Button geniePick(String kind, String title, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        return mini("Seç", () -> pickPoint.accept(title, pick -> Thread.ofVirtual().start(
                () -> ctx.onGeniePointPicked(kind, pick.screen(), pick.local(), pick.frame()))));
    }

    private static String picked(Point2D p) {
        return p == null ? "seçilmedi" : "Tamam";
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

    private void rebuildSwapList(List<Point2D> items, boolean dual) {
        swapList.getChildren().clear();
        if (items.isEmpty()) {
            swapList.getChildren().add(dual ? stripe(muted("Henüz sol el yedeği eklenmedi"), LEFT_COLOR)
                    : muted("Henüz yedek item eklenmedi"));
        }
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Point2D pt = items.get(i);
            Label name = new Label((i + 1) + ". item");
            name.setMinWidth(80);
            Node r = row(10, name, new Label("(" + pt.x() + ", " + pt.y() + ")"),
                    danger("Sil", () -> Thread.ofVirtual().start(() -> ctx.removeSwapItem(idx))));
            swapList.getChildren().add(dual ? stripe(row(8, badge("SOL", LEFT_COLOR), r), LEFT_COLOR) : r);
        }
    }

    /** A small coloured tag: "SOL" blue, "SAĞ" green. */
    static Label badge(String text, String color) {
        Label l = new Label(text);
        l.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        l.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white; -fx-font-weight: bold;"
                + " -fx-background-radius: 4; -fx-padding: 1 6 1 6;");
        return l;
    }

    /** A coloured bar on the left of {@code n}, so a hand's rows read as one group. */
    static Node stripe(Node n, String color) {
        VBox box = n instanceof VBox v ? v : new VBox(n);
        box.setStyle(color == null ? "" : "-fx-border-color: transparent transparent transparent " + color
                + "; -fx-border-width: 0 0 0 3; -fx-padding: 2 0 2 8;");
        return box;
    }

    /** Colours a button's text and outline ({@code color} null: back to normal). */
    static void tint(Button b, String color) {
        b.setStyle(color == null ? "" : "-fx-text-fill: " + color + "; -fx-border-color: " + color
                + "; -fx-border-radius: 8; -fx-background-radius: 8;");
    }

    private void rebuildRightList(List<Point2D> items) {
        rightList.getChildren().clear();
        if (items.isEmpty()) rightList.getChildren().add(stripe(muted("Henüz sağ el yedeği eklenmedi"), RIGHT_COLOR));
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Point2D pt = items.get(i);
            Label name = new Label((i + 1) + ". item");
            name.setMinWidth(80);
            rightList.getChildren().add(stripe(row(8, badge("SAĞ", RIGHT_COLOR), row(10, name,
                    new Label("(" + pt.x() + ", " + pt.y() + ")"),
                    danger("Sil", () -> Thread.ofVirtual().start(() -> ctx.removeRightSwapItem(idx))))),
                    RIGHT_COLOR));
        }
    }

    /** Shows the latest live crop and red ratio around the weapon slot. */
    public void showLive(AppContext.ProbePreview p) {
        var r = ctx.profile().repair();
        if (r.extras().durabilityMode()) {
            String d = ctx.lastDurabilityText();
            durabilityLive.setText(r.dual().on() ? "Durability takibi sadece çift elli silahta çalışır."
                    : r.extras().tooltipArea() == null ? "Önce tooltip alanını seç"
                    : d.isEmpty() ? "Son okuma: - (Rpr açıkken okunur)"
                    : "Son okuma: " + d + "  ·  en az " + r.extras().durabilityMin());
        }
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
