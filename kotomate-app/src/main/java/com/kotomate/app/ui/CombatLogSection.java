package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.core.config.CombatLogConfig;
import com.kotomate.modules.combatlog.CombatLogReader;
import com.kotomate.modules.combatlog.ComboStats;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Farm page section "Kombo Ölçümü" (Asas and Warrior): reads the game's Info box while the farm runs and shows the
 * measured skill rate, damage and "sekme" rate, the last lines read (to check the OCR by eye) and the settings.
 * Settings live in combatlog.properties. The numbers are refreshed once a second on the FX thread; the reading
 * itself runs on the app's own worker.
 */
final class CombatLogSection {
    private final AppContext ctx;
    private final CheckBox on = new CheckBox("Ölçüm açık");
    private final Label area = new Label();
    private final TextField percent = new TextField();
    private final TextField floor = new TextField();
    private final TextField window = new TextField();
    private final Label state = muted("");
    private final Label live = new Label();
    private final Label perSkill = muted("");
    private final Label session = muted("");
    private final VBox lines = new VBox(2);
    private final TextField tuneLimit = new TextField("5");
    private final TextField tuneTrial = new TextField("45");
    private final Label tuneState = muted("");
    private final VBox tuneRows = new VBox(2);
    private final Section section;
    private boolean showing;

    CombatLogSection(AppContext ctx) {
        this.ctx = ctx;
        on.setOnAction(e -> save());
        for (TextField t : List.of(percent, floor, window)) {
            t.setPrefColumnCount(5);
            onCommit(t, this::save);
        }
        Button pick = tonal("Log Alanı Seç", () -> {
            CombatLogConfig c = ctx.combatLogConfig();
            FrameOverlay.Placement start = c.area() == null ? FrameOverlay.guess(320, 180)
                    : new FrameOverlay.Placement(c.area().x(), c.area().y(), c.area().width(), c.area().height(),
                    false);
            FrameOverlay.showBar("Info kutusu (savaş logu)", start, pl -> {
                String msg = ctx.setCombatLogArea(pl.x(), pl.y(), pl.width(), pl.height());
                area.setText(msg);
            });
        });
        Button reset = mini("Sıfırla", () -> {
            ctx.resetCombatStats();
            refresh();
        });
        tuneLimit.setPrefColumnCount(4);
        tuneTrial.setPrefColumnCount(4);
        tuneState.setWrapText(true);
        Button tuneStart = tonal("Oto-ayar Başlat", () -> {
            tuneState.setText(ctx.startTune(parseD(tuneLimit.getText().replace(',', '.'), 5),
                    (int) parseD(tuneTrial.getText(), 45)));
            refreshTune();
        });
        Button tuneApply = mini("Uygula", () -> {
            tuneState.setText(ctx.applyTune());
            refreshTune();
        });
        Button tuneStop = mini("Durdur", () -> {
            tuneState.setText(ctx.stopTune());
            refreshTune();
        });
        live.setWrapText(true);
        live.getStyleClass().add("km-field-label");
        perSkill.setWrapText(true);
        session.setWrapText(true);
        state.setWrapText(true);
        section = section("farm.combatlog", "Kombo Ölçümü", false,
                help("Oyunun sağdaki Info kutusunu okur: hangi skill basıldı, ne kadar MP/SP gitti, kaç hasar vurdu. "
                        + "Bir skillin vuruşu her zamankinin (son vuruşların ortancası) \"Sekme %\" kadarından (varsayılan 15) az ya da "
                        + "\"Alt sınır\"ın altındaysa skill sekmiştir (sadece düz vuruş gitmiş); \"Skill failed\" da "
                        + "sekme sayılır. Skill satırından sonra gelen ilk hasar o skillin, diğerleri R vuruşudur. "
                        + "\"Log Alanı Seç\" ile çıkan yeşil çerçeveyi Info kutusunun yazılarının üstüne sürükle, "
                        + "köşesinden boyutla, Tamam'a bas. Ölçüm Asas ya da Warrior farmı çalışırken yapılır. "
                        + "\"Son satırlar\"da okunan yazıyı ve neye benzetildiğini görürsün: yanlış okunuyorsa alanı "
                        + "biraz büyüt ya da kaydır."),
                sw(on), step("Info kutusu", area, pick),
                field("Sekme: ortalamanın %'si altı", percent), field("Alt sınır (hasar)", floor),
                field("Pencere (sn)", window),
                sectionLabel("Canlı"), state, live, perSkill, session, row(6, reset),
                sectionLabel("Son satırlar"), lines,
                sectionLabel("Oto-ayar"),
                help("Farm çalışırken süreleri kendisi dener: her deneme \"Deneme (sn)\" kadar sürer, hasar/sn ve "
                        + "sekme+başarısız oranını ölçer. Önce skill bekleme (Sıralı kombo), Skill→R gecikmesi ve "
                        + "R arası adım adım kısaltılır; sekme \"Sekme sınırı\"nı geçince bir adım geri alınır. Sonra "
                        + "R sayısı 1 ve 2 denenir. İlk deneme şimdiki ayarı ölçer; o zaten sınırın üstündeyse (mob ölürken vurulan skiller vb.) sınır "
                        + "\"başlangıç + sekme sınırı\" olur. Mob yoksa ya da hasar çok düşükse (loot, koşu) deneme "
                        + "tekrarlanır. Sprint, iksir ve \"Too far\" hataları sekme sayılmaz. Deneme ne kadar uzunsa ölçüm o kadar güvenilir. Bitince en iyi değerler (sınır "
                        + "altında en çok hasar/sn) kullanılır: kalıcı yapmak için \"Uygula\", eski değerlere "
                        + "dönmek için \"Durdur\"."),
                field("Sekme sınırı %", tuneLimit), field("Deneme (sn)", tuneTrial),
                row(6, tuneStart, tuneApply, tuneStop), tuneState, tuneRows);
        Timeline tick = new Timeline(new KeyFrame(Duration.seconds(1), e -> {
            if (showing) {
                refresh();
                refreshTune();
            }
        }));
        tick.setCycleCount(Timeline.INDEFINITE);
        tick.play();
        show(ctx.combatLogConfig());
    }

    Node node() {
        return section.node();
    }

    /** Shown only on the Asas and Warrior farm. */
    void setVisible(boolean v) {
        showing = v;
        section.node().setVisible(v);
        section.node().setManaged(v);
        if (v) refresh();
    }

    void show(CombatLogConfig c) {
        on.setSelected(c.enabled());
        area.setText(c.area() == null ? "Log alanı seçilmedi"
                : "Log alanı: " + c.area().x() + ", " + c.area().y() + " " + c.area().width() + "x"
                + c.area().height());
        percent.setText(fmt(c.sekmePercent()));
        floor.setText(Integer.toString(c.sekmeFloor()));
        window.setText(Integer.toString(c.windowS()));
        section.summary(c.enabled() ? (c.area() == null ? "açık, alan seçilmedi" : "açık") : "kapalı");
    }

    private void save() {
        CombatLogConfig c = ctx.combatLogConfig();
        CombatLogConfig n = new CombatLogConfig(on.isSelected(), c.area(), c.intervalMs(),
                parseD(percent.getText().replace(',', '.'), c.sekmePercent()),
                (int) parseD(floor.getText(), c.sekmeFloor()), (int) parseD(window.getText(), c.windowS()));
        ctx.setCombatLogConfig(n);
        show(n);
    }

    private void refresh() {
        CombatLogConfig c = ctx.combatLogConfig();
        state.setText(!c.enabled() ? "Ölçüm kapalı" : c.area() == null ? "Önce log alanını seç"
                : ctx.combatLogRunning() ? "Okunuyor" : "Farm (Asas / Warrior) çalışınca okunur");
        ComboStats.Snapshot s = ctx.combatStats();
        if (s.spanMs() <= 0) {
            live.setText("Henüz ölçüm yok");
            perSkill.setText("");
            session.setText("");
        } else {
            live.setText(String.format(Locale.ROOT,
                    "Son %d sn: %.2f skill/sn · %.0f hasar/sn%nOrt. skill hasarı %.0f · ort. R hasarı %.0f (%d R)%n"
                            + "Sekme %d + başarısız %d = %%%.0f",
                    s.spanMs() / 1000, s.skillsPerSec(), s.dps(), s.avgSkillDamage(), s.avgRDamage(), s.rHits(),
                    s.sekme(), s.failed(), s.sekmeRate() * 100));
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Double> e : s.perSkillPerSec().entrySet()) {
                if (!sb.isEmpty()) sb.append(" · ");
                sb.append(e.getKey()).append(' ').append(Math.round(e.getValue() * s.spanMs() / 1000.0)).append('x');
            }
            perSkill.setText(sb.toString());
            session.setText(String.format(Locale.ROOT, "Oturum: %d skill, sekme %d + başarısız %d (%%%.0f), "
                            + "toplam hasar %d", s.sessionSkillUses(), s.sessionSekme(), s.sessionFailed(),
                    s.sessionSekmeRate() * 100, s.sessionDamage()));
        }
        lines.getChildren().clear();
        List<CombatLogReader.Line> recent = ctx.combatRecentLines();
        if (recent.isEmpty()) lines.getChildren().add(muted("Henüz satır okunmadı"));
        for (CombatLogReader.Line l : recent) {
            Label t = muted(l.text() + "  →  " + l.meaning());
            t.setWrapText(true);
            lines.getChildren().add(t);
        }
    }

    private void refreshTune() {
        AppContext.TuneStatus t = ctx.tuneStatus();
        tuneRows.getChildren().clear();
        if (t.trials().isEmpty() && !t.active()) {
            if (!t.message().isEmpty()) tuneState.setText(t.message());
            return;
        }
        String head = t.active()
                ? String.format(Locale.ROOT, "Deneniyor: %s · kalan %d sn%nŞimdiki: %s", t.phase(),
                t.trialLeftMs() / 1000, t.currentValues())
                : t.message();
        if (!t.bestValues().isEmpty()) head += System.lineSeparator() + "En iyi: " + t.bestValues();
        if (t.active() && !t.message().isEmpty()) head += System.lineSeparator() + t.message();
        tuneState.setText(head);
        for (var r : t.trials()) {
            StringBuilder sb = new StringBuilder();
            for (var k : t.knobs()) {
                Long v = r.values().get(k.key());
                if (v == null) continue;
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(k.label()).append(' ').append(v);
            }
            Label l = muted(String.format(Locale.ROOT, "%d) %.0f hasar/sn · %.2f skill/sn · sekme %%%.0f %s — %s",
                    r.no(), r.dps(), r.skillsPerSec(), r.sekmeRate() * 100, r.ok() ? "✓" : "✗", sb));
            l.setWrapText(true);
            tuneRows.getChildren().add(l);
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
    }
}
