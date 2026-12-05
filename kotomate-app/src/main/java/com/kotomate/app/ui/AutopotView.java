package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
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

import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/** Autopot page: HP / MP potion cards with a live bar preview, plus the crit guard. */
public final class AutopotView extends ProfileView {
    private final PotCard hpCard;
    private final PotCard mpCard;
    private final CheckBox critBox =
            new CheckBox("Kritik Can Güvenliği (can eşiğin altına düşerse her şeyi duraklat)");
    private final TextField critThreshold = new TextField();
    private final Node node;

    public AutopotView(AppContext ctx, Consumer<Profile> sink, Consumer<String> onPickBar) {
        super(ctx, sink);
        hpCard = new PotCard("hp", onPickBar);
        mpCard = new PotCard("mp", onPickBar);
        critBox.setOnAction(e -> commit());
        critThreshold.setPrefColumnCount(4);
        onCommit(critThreshold, this::commit);
        VBox crit = card(title("Güvenlik"), critBox, row(10, new Label("Kritik eşik (%)"), critThreshold));
        node = scroll(new VBox(12, hpCard.node, mpCard.node, crit));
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
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        push(p.withHpPot(hpCard.read(p.hpPot()))
                .withMpPot(mpCard.read(p.mpPot()))
                .withCritGuardEnabled(critBox.isSelected())
                .withCritThreshold(clamp01(parseD(critThreshold.getText(), p.critThreshold() * 100) / 100.0)));
    }

    /** Shows the latest live crop / reading for one bar. */
    public void showLive(AppContext.BarPreview p) {
        ("hp".equals(p.name()) ? hpCard : mpCard).showLive(p);
    }

    private final class PotCard {
        final String bar;
        final CheckBox enabled = new CheckBox("Aktif");
        final ComboBox<String> skillBar = combo(BAR_KEYS);
        final ComboBox<String> slot = combo(SLOTS);
        final TextField threshold = new TextField();
        final TextField cooldown = new TextField();
        final CheckBox returnMain = new CheckBox("Ana bara dön");
        final Label coords = new Label("(-)");
        final ImageView thumb = new ImageView();
        final ImageView liveView = new ImageView();
        final ProgressBar liveBar = new ProgressBar(0);
        final Label liveLabel = new Label("Canlı okuma: --");
        final HBox saved = new HBox(10);
        final VBox node;

        PotCard(String bar, Consumer<String> onPickBar) {
            this.bar = bar;
            String up = bar.toUpperCase();
            Button pick = tonal("Ekrandan " + up + " Barı Seç", () -> {
                if (onPickBar != null) onPickBar.accept(bar);
            });
            threshold.setPrefColumnCount(4);
            cooldown.setPrefColumnCount(6);
            thumb.setPreserveRatio(true);
            thumb.setFitHeight(24);
            liveView.setPreserveRatio(true);
            liveView.setSmooth(false);
            liveBar.getStyleClass().add("hp".equals(bar) ? "km-hp" : "km-mp");
            liveBar.setPrefWidth(220);
            liveLabel.getStyleClass().add("km-vital-value");
            VBox live = new VBox(6, sectionLabel("CANLI ÖNİZLEME"), liveView, row(10, liveBar, liveLabel));
            live.getStyleClass().add("km-live");
            saved.getChildren().setAll(sectionLabel("Kaydedilen örnek"), thumb);
            saved.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            node = card(title(up + " Pot"),
                    row(10, enabled, new Label("Skill Bar"), skillBar, new Label("Slot"), slot, returnMain),
                    row(10, new Label("Eşik (%)"), threshold, new Label("Bekleme (ms)"), cooldown),
                    row(10, pick, coords), live, saved);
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
            enabled.setSelected(c.enabled());
            skillBar.setValue(c.barKey());
            slot.setValue(slotLabel(c.slotKey()));
            threshold.setText(Long.toString(Math.round(c.threshold() * 100)));
            cooldown.setText(Long.toString(c.cooldownMs()));
            returnMain.setSelected(c.returnToMainBar());
            coords.setText("(" + spec.x() + "," + spec.y() + " " + spec.width() + "×" + spec.height() + ")");
            thumb.setImage(loadThumb("bar_" + bar));
            saved.setVisible(thumb.getImage() != null);
            saved.setManaged(thumb.getImage() != null);
        }

        void showLive(AppContext.BarPreview p) {
            if (!p.calibrated()) {
                liveView.setImage(null);
                liveBar.setProgress(0);
                liveLabel.setText("Önce barı ekrandan seçin");
                return;
            }
            if (p.crop() != null) {
                liveView.setImage(toImage(p.crop()));
                liveView.setFitWidth(Math.min(360, Math.max(120, p.crop().width() * 2)));
            }
            liveBar.setProgress(p.ratio());
            liveLabel.setText("Canlı okuma: %" + Math.round(p.ratio() * 100));
        }
    }
}
