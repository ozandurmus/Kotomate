package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.PotOutAction;
import com.kotomate.core.config.ProfileConfig.SupplyConfig;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig.PotConfig;
import com.kotomate.core.config.ProfileConfig.Profile;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Autopot page: HP / MP potion cards with a live bar preview, Minör, the crit guard, and what to do when the
 * potions run out or HP gets too low (warn, town, stop attacking).
 */
public final class AutopotView extends ProfileView {
    private final PotCard hpCard;
    private final PotCard mpCard;
    private final CheckBox critBox =
            new CheckBox("Kritik can güvenliği: can eşiğin altına düşerse her şeyi duraklat");
    private final TextField critThreshold = new TextField();
    // Minör
    private final CheckBox minorOn = new CheckBox("Minör aktif");
    private final ComboBox<String> minorBar = combo(BAR_KEYS);
    private final ComboBox<String> minorSlot = combo(SLOTS);
    private final CheckBox minorReturn = new CheckBox("Ana bara dön");
    private final TextField minorHp = new TextField();
    private final TextField minorMinMp = new TextField();
    private final TextField minorCooldown = new TextField();
    // pot out / town
    private final CheckBox potOut = new CheckBox("Pot bitince algıla");
    private final ComboBox<String> potOutAction = combo(List.of(ACT_WARN, ACT_TOWN, ACT_STOP));
    private final CheckBox autoTown = new CheckBox("Can şu yüzdenin altına düşerse town at");
    private final TextField autoTownHp = new TextField();
    private final ComboBox<String> townBar = combo(BAR_KEYS);
    private final ComboBox<String> townSlot = combo(withNone(SLOTS));
    private final Label townClick = new Label("(yok)");
    private final Node node;
    private UiKit.Section minorSection;
    private UiKit.Section supplySection;
    private static final String ACT_WARN = "Uyar (sesli + bildirim)";
    private static final String ACT_TOWN = "Town at ve duraklat";
    private static final String ACT_STOP = "Saldırıyı kes (pot devam)";
    private static final String NONE = "-";

    private static List<String> withNone(List<String> items) {
        List<String> out = new java.util.ArrayList<>();
        out.add(NONE);
        out.addAll(items);
        return out;
    }

    public AutopotView(AppContext ctx, Consumer<Profile> sink, Consumer<String> onPickBar,
                       BiConsumer<String, Consumer<PointPick>> pickPoint, String hotkey) {
        super(ctx, sink);
        hpCard = new PotCard("hp", onPickBar);
        mpCard = new PotCard("mp", onPickBar);
        critBox.setOnAction(e -> commit());
        critThreshold.setPrefColumnCount(4);
        onCommit(critThreshold, this::commit);

        for (TextField f : List.of(minorHp, minorMinMp, autoTownHp)) f.setPrefColumnCount(4);
        minorCooldown.setPrefColumnCount(6);
        for (CheckBox c : List.of(minorOn, minorReturn, potOut, autoTown)) c.setOnAction(e -> commit());
        for (ComboBox<String> c : List.of(minorBar, minorSlot, potOutAction, townBar, townSlot)) {
            c.setOnAction(e -> commit());
        }
        for (TextField f : List.of(minorHp, minorMinMp, minorCooldown, autoTownHp)) onCommit(f, this::commit);
        minorSection = section("pot.minor", "Minör", false,
                sw(minorOn), field("Bar ve slot", minorBar, minorSlot),
                field("Can eşiği (%)", minorHp), field("En az MP (%)", minorMinMp),
                field("Bekleme (ms)", minorCooldown), sw(minorReturn),
                note("Can eşiğin altındayken ve mana yeterliyse basılır; HP potundan önce devreye girer."));

        Button pickTown = mini("Seç", () -> pickPoint.accept(
                "Town butonu (tuştan sonra tıklanacak yer)", p -> Thread.ofVirtual().start(
                        () -> ctx.onTownClickPicked(p.screen()))));
        Button clearTown = danger("Sil", () -> Thread.ofVirtual().start(() -> ctx.onTownClickPicked(null)));
        potOutAction.setMaxWidth(Double.MAX_VALUE);
        supplySection = section("pot.supply", "Pot bitince ve town", false,
                sw(critBox), field("Kritik eşik (%)", critThreshold),
                sw(potOut), fieldWide("Pot bitince ne yapsın", potOutAction),
                sw(autoTown), field("Town eşiği (%)", autoTownHp),
                field("Town parşömeni (bar, slot)", townBar, townSlot),
                step("Town butonu (isteğe bağlı)", townClick, pickTown, clearTown),
                help("Pota basıldığı halde bar birkaç bekleme süresi boyunca hiç yükselmezse pot bitti sayılır. "
                        + "Town: parşömen slotu ve / veya tuştan sonra tıklanacak town butonu. Town sonrası bot "
                        + "duraklar."));
        node = page("Pot", hotkey, null, hpCard.node, mpCard.node, minorSection.node(), supplySection.node());
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        hpCard.show(p.hpPot(), p.hpBar());
        mpCard.show(p.mpPot(), p.mpBar());
        critThreshold.setText(Long.toString(Math.round(p.critThreshold() * 100)));
        critBox.setSelected(p.critGuardEnabled());
        SupplyConfig s = p.supply();
        PotConfig m = s.minor();
        minorOn.setSelected(m.enabled());
        minorBar.setValue(m.barKey());
        minorSlot.setValue(slotLabel(m.slotKey()));
        minorReturn.setSelected(m.returnToMainBar());
        minorHp.setText(Long.toString(Math.round(m.threshold() * 100)));
        minorMinMp.setText(Long.toString(Math.round(s.minorMinMp() * 100)));
        minorCooldown.setText(Long.toString(m.cooldownMs()));
        potOut.setSelected(s.potOutCheck());
        potOutAction.setValue(switch (s.potOutAction()) {
            case WARN -> ACT_WARN;
            case TOWN -> ACT_TOWN;
            case STOP_ATTACK -> ACT_STOP;
        });
        autoTown.setSelected(s.autoTown());
        autoTownHp.setText(Long.toString(Math.round(s.autoTownHp() * 100)));
        townBar.setValue(s.townBarKey());
        townSlot.setValue(s.townSlotKey().isBlank() ? NONE : slotLabel(s.townSlotKey()));
        Point2D c = s.townClick();
        townClick.setText(c == null ? "(yok)" : "(" + c.x() + ", " + c.y() + ")");
        minorSection.summary(m.enabled() ? "Açık · can %" + Math.round(m.threshold() * 100) + " altında"
                : "Kapalı");
        supplySection.summary((p.critGuardEnabled() ? "Kritik can %" + Math.round(p.critThreshold() * 100)
                : "Kritik can kapalı") + " · pot bitince " + (s.potOutCheck() ? "algıla" : "algılama"));
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        push(p.withHpPot(hpCard.read(p.hpPot()))
                .withMpPot(mpCard.read(p.mpPot()))
                .withCritGuardEnabled(critBox.isSelected())
                .withCritThreshold(clamp01(parseD(critThreshold.getText(), p.critThreshold() * 100) / 100.0))
                .withSupply(readSupply(p.supply())));
    }

    private SupplyConfig readSupply(SupplyConfig s) {
        PotConfig m = s.minor();
        PotConfig minor = new PotConfig(minorOn.isSelected(), valueOr(minorBar, m.barKey()),
                slotKey(minorSlot, m.slotKey()), clamp01(parseD(minorHp.getText(), m.threshold() * 100) / 100.0),
                Math.max(1, (long) parseD(minorCooldown.getText(), m.cooldownMs())), minorReturn.isSelected());
        String action = valueOr(potOutAction, ACT_WARN);
        PotOutAction a = ACT_TOWN.equals(action) ? PotOutAction.TOWN
                : ACT_STOP.equals(action) ? PotOutAction.STOP_ATTACK : PotOutAction.WARN;
        String slot = townSlot.getValue() == null || NONE.equals(townSlot.getValue()) ? ""
                : "DIGIT_" + townSlot.getValue();
        return s.withMinor(minor, clamp01(parseD(minorMinMp.getText(), s.minorMinMp() * 100) / 100.0))
                .withPotOut(potOut.isSelected(), a)
                .withAutoTown(autoTown.isSelected(), clamp01(parseD(autoTownHp.getText(), s.autoTownHp() * 100) / 100.0))
                .withTownKeys(valueOr(townBar, s.townBarKey()), slot);
    }

    /** Shows the latest live crop / reading for one bar. */
    public void showLive(AppContext.BarPreview p) {
        ("hp".equals(p.name()) ? hpCard : mpCard).showLive(p);
    }

    private final class PotCard {
        final String bar;
        final CheckBox enabled = new CheckBox();
        final ComboBox<String> skillBar = combo(BAR_KEYS);
        final ComboBox<String> slot = combo(SLOTS);
        final TextField threshold = new TextField();
        final TextField cooldown = new TextField();
        final CheckBox returnMain = new CheckBox("Ana bara dön");
        final Label coords = new Label("(-)");
        final ImageView thumb = new ImageView();
        final ImageView liveView = new ImageView();
        final ProgressBar liveBar = new ProgressBar(0);
        final Label liveLabel = new Label("--");
        final Label frameNote = muted("");
        final HBox saved = new HBox(10);
        final UiKit.Section setup;
        final VBox node;
        BarSpec spec;
        boolean calibrated;

        PotCard(String bar, Consumer<String> onPickBar) {
            this.bar = bar;
            String up = bar.toUpperCase(java.util.Locale.ROOT);
            // ADSE style: a ready-made frame is dragged onto the bar instead of drawing a box on a screenshot.
            Button place = new Button("Çerçeveyi " + up + " barına yerleştir");
            place.getStyleClass().add("km-pill");
            place.setMaxWidth(Double.MAX_VALUE);
            place.setOnAction(e -> {
                FrameOverlay.Placement start = calibrated && spec != null
                        ? new FrameOverlay.Placement(spec.x(), spec.y(), spec.width(), spec.height(), false)
                        : FrameOverlay.guess(220, 14);
                FrameOverlay.showBar(up + " barı", start, pl -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onBarFramePlaced(bar, pl.x(), pl.y(), pl.width(), pl.height());
                    javafx.application.Platform.runLater(() -> frameNote.setText(msg));
                }));
            });
            Button pick = mini("Ekran görüntüsünden seç", () -> {
                if (onPickBar != null) onPickBar.accept(bar);
            });
            threshold.setPrefColumnCount(4);
            cooldown.setPrefColumnCount(6);
            thumb.setPreserveRatio(true);
            thumb.setFitHeight(18);
            liveView.setPreserveRatio(true);
            liveView.setSmooth(false);
            liveBar.getStyleClass().add("hp".equals(bar) ? "km-hp" : "km-mp");
            liveBar.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(liveBar, javafx.scene.layout.Priority.ALWAYS);
            liveLabel.getStyleClass().add("km-vital-value");
            noShrink(liveLabel);
            HBox reading = new HBox(8, liveBar, liveLabel);
            reading.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            VBox live = new VBox(6, reading);
            live.getStyleClass().add("km-live");
            saved.getChildren().setAll(muted("Kaydedilen örnek"), thumb);
            saved.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            frameNote.setWrapText(true);
            setup = section("pot." + bar + ".setup", "Kurulum: " + up + " barı", false,
                    place, frameNote, step("Bar alanı", coords), liveView, saved, row(6, pick),
                    help("Butona basınca ekrana bir çerçeve gelir. Onu sürükleyip oyundaki " + up + " barının "
                            + "üstüne oturt, köşesinden çekerek barın dolu kısmını tam kaplayacak şekilde boyutla "
                            + "(ok tuşları 1 px kaydırır, Shift + ok boyutlar) ve Tamam de. Bar doluyken yap: rengi "
                            + "oradan öğrenilir. Üstteki canlı okuma oyundaki yüzdeyle aynıysa kurulum doğrudur."));
            Label name = new Label(up + " Pot");
            name.getStyleClass().add("km-card-title");
            javafx.scene.layout.Region grow = new javafx.scene.layout.Region();
            HBox.setHgrow(grow, javafx.scene.layout.Priority.ALWAYS);
            enabled.getStyleClass().add("km-switch");
            HBox head = new HBox(8, name, grow, enabled);
            head.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            node = card(head, live, field("Eşik (%)", threshold), field("Bar ve slot", skillBar, slot),
                    field("Bekleme (ms)", cooldown), sw(returnMain), setup.node());
            enabled.setOnAction(e -> commit());
            returnMain.setOnAction(e -> commit());
            skillBar.setOnAction(e -> commit());
            slot.setOnAction(e -> commit());
            onCommit(threshold, AutopotView.this::commit);
            onCommit(cooldown, AutopotView.this::commit);
        }

        PotConfig read(PotConfig base) {
            double th = parseD(threshold.getText(), base.threshold() * 100) / 100.0;
            return new PotConfig(enabled.isSelected(), valueOr(skillBar, base.barKey()),
                    slotKey(slot, base.slotKey()), clamp01(th),
                    (long) parseD(cooldown.getText(), base.cooldownMs()), returnMain.isSelected());
        }

        void show(PotConfig c, BarSpec spec) {
            this.spec = spec;
            enabled.setSelected(c.enabled());
            skillBar.setValue(c.barKey());
            slot.setValue(slotLabel(c.slotKey()));
            threshold.setText(Long.toString(Math.round(c.threshold() * 100)));
            cooldown.setText(Long.toString(c.cooldownMs()));
            returnMain.setSelected(c.returnToMainBar());
            coords.setText(spec.x() + ", " + spec.y() + " · " + spec.width() + "×" + spec.height());
            thumb.setImage(loadThumb("bar_" + bar));
            saved.setVisible(thumb.getImage() != null);
            saved.setManaged(thumb.getImage() != null);
        }

        void showLive(AppContext.BarPreview p) {
            calibrated = p.calibrated();
            if (!p.calibrated()) {
                liveView.setImage(null);
                liveBar.setProgress(0);
                liveLabel.setText("--");
                coords.setText("seçilmedi");
                setup.summary("Bar seçilmedi: çerçeveyi yerleştir");
                return;
            }
            if (p.crop() != null) {
                liveView.setImage(toImage(p.crop()));
                liveView.setFitWidth(Math.min(280, Math.max(120, p.crop().width())));
            }
            liveBar.setProgress(p.ratio());
            liveLabel.setText("%" + Math.round(p.ratio() * 100));
            setup.summary("Tamam · canlı okuma %" + Math.round(p.ratio() * 100));
        }
    }
}
