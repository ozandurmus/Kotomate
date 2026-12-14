package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Farm page, split by class. Mage: Z targeting, ordered skill combo and Nova points. Asas: Z+R+skill+R turns that
 * always press the first skill (in priority order) whose own cooldown is over. Both share "Farm Aktif" and the target nameplates.
 */
public final class FarmView extends ProfileView {
    private final CheckBox farmEnabled = new CheckBox("Farm Aktif");
    private final CheckBox zEnabled = new CheckBox("Z Aktif");
    private final TextField zSpeed = new TextField();
    private final TextField skillSpeed = new TextField();
    private final ComboBox<String> mainBar = combo(BAR_KEYS);
    private final CheckBox requireMatch = new CheckBox("Sadece Seçili Canavarlara Saldır");
    private final VBox mobList = new VBox(8);
    private final VBox skillRows = new VBox(6);
    private final CheckBox novaSwBox = new CheckBox("Nova Sonrası S+W İptal");
    private final FlowPane novaChips = new FlowPane(8, 6);
    private final List<SkillSlot> skillModel = new ArrayList<>();
    private static final String MAGE = "Mage";
    private static final String ASAS = "Asas";
    private final ComboBox<String> charClass = combo(List.of(MAGE, ASAS));
    private final VBox asasRows = new VBox(6);
    private final List<SkillSlot> asasModel = new ArrayList<>();
    private final CheckBox asasZ = new CheckBox("Skillden önce Z");
    private final CheckBox asasR = new CheckBox("Skillden sonra R");
    private final TextField asasGap = new TextField();
    private final TextField asasWait = new TextField();
    private final TextField asasSearch = new TextField();
    private final CheckBox asasDefend = new CheckBox("Canım azalırken saldırana karşılık ver");
    private final TextField asasDefendMs = new TextField();
    private final TextField asasLeash = new TextField();
    private final Label asasCenter = new Label();
    private final CheckBox asasRead = new CheckBox("Cooldown'u skill barından oku");
    private final ComboBox<String> asasReadBar = combo(BAR_KEYS);
    private final TextField asasThreshold = new TextField();
    private final CheckBox asasBarOnChange = new CheckBox("F tuşuna sadece bar değişince bas");
    private final Label asasBarState = new Label();
    private final Label asasLive = muted("");
    private final Node mageRow1;
    private final Node mageRow2;
    private final Node mageCombo;
    private final Node asasCombo;
    private final Node node;

    /** Result of a coordinate-region pick, shown under the centre buttons (FX thread). */
    public void showCoordNote(String msg) {
        asasCenter.setText(msg);
    }

    /** Live similarity of each skill bar slot to its learned ready icon (FX thread). */
    public void showAsasSlots(Map<String, Double> values) {
        if (values == null || values.isEmpty()) {
            asasLive.setText("");
            return;
        }
        double th = ctx.profile().asas().readyThreshold();
        StringBuilder sb = new StringBuilder("Canlı:");
        values.forEach((k, v) -> sb.append(' ').append(slotLabel(k)).append('=')
                .append(String.format(java.util.Locale.ROOT, "%.2f", v)).append(v >= th ? "✓" : ""));
        asasLive.setText(sb.toString());
    }

    /** True while the Asas card is on screen (the live icon preview runs only then). */
    public boolean asasShown() {
        return asasSelected();
    }

    public FarmView(AppContext ctx, Consumer<Profile> sink, Runnable onPickMob, Runnable onPickNovaPoint,
                    Runnable onPickCoordRegion, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        super(ctx, sink);
        mainBar.setOnAction(e -> commit());
        farmEnabled.setOnAction(e -> commit());
        zEnabled.setOnAction(e -> commit());
        requireMatch.setOnAction(e -> commit());
        novaSwBox.setOnAction(e -> commit());
        onCommit(zSpeed, this::commit);
        onCommit(skillSpeed, this::commit);
        zSpeed.setPrefColumnCount(6);
        skillSpeed.setPrefColumnCount(6);

        charClass.setOnAction(e -> {
            applyClassVisibility();
            commit();
        });
        mageRow1 = row(10, zEnabled, new Label("Z Hızı (ms)"), zSpeed);
        mageRow2 = row(10, new Label("Skill Hızı (ms)"), skillSpeed);
        VBox general = card(title("Farm"),
                row(10, farmEnabled, new Label("Sınıf"), charClass, new Label("Ana Skill Bar"), mainBar),
                mageRow1, mageRow2);
        Button addMob = tonal("+ Canavar İsmi Seç (Ekrandan)", () -> {
            if (onPickMob != null) onPickMob.run();
        });
        VBox mobs = card(title("Hedef Canavarlar (Multi-Mob)"), requireMatch, addMob, mobList);
        Button addSkill = tonal("+ Skill Ekle", () -> {
            skillModel.add(new SkillSlot("Yeni Skill", valueOr(mainBar, "F1"), "DIGIT_1", 1000, true));
            rebuildSkillRows();
            commit();
        });
        Button addNova = tonal("+ Nova Noktası Seç (Ekrandan)", () -> {
            if (onPickNovaPoint != null) onPickNovaPoint.run();
        });
        VBox combo = card(title("Mage Skill Kombo Sırası"), skillRows, addSkill, novaSwBox, addNova, novaChips);
        mageCombo = combo;
        asasZ.setOnAction(e -> commit());
        asasR.setOnAction(e -> commit());
        onCommit(asasGap, this::commit);
        onCommit(asasWait, this::commit);
        onCommit(asasSearch, this::commit);
        asasDefend.setOnAction(e -> commit());
        onCommit(asasDefendMs, this::commit);
        asasDefendMs.setPrefColumnCount(5);
        onCommit(asasLeash, this::commit);
        asasLeash.setPrefColumnCount(4);
        Button setCenter = tonal("Merkez Belirle (şu anki yer)", () -> {
            var here = ctx.readPlayerCoord();
            if (here.isEmpty()) {
                String why = ctx.coordProblem();
                asasCenter.setText(why != null ? why : "Koordinat okunamadı, tekrar dene");
                return;
            }
            Profile p = ctx.profile();
            push(p.withAsas(p.asas().withCenter(new Point2D(here.get().x(), here.get().y()))));
        });
        Button clearCenter = danger("Merkezi Sil", () -> {
            Profile p = ctx.profile();
            push(p.withAsas(p.asas().withCenter(null)));
        });
        asasSearch.setPrefColumnCount(5);
        asasGap.setPrefColumnCount(5);
        asasWait.setPrefColumnCount(5);
        Button addAsasSkill = tonal("+ Skill Ekle", () -> {
            asasModel.add(new SkillSlot("Yeni Skill", valueOr(mainBar, "F1"), "DIGIT_1", 5000, true));
            rebuildAsasRows();
            commit();
        });
        Button reset = tonal("Varsayılan Skiller", () -> {
            asasModel.clear();
            asasModel.addAll(ProfileConfig.defaultAsasConfig().skills());
            rebuildAsasRows();
            commit();
        });
        asasRead.setOnAction(e -> commit());
        asasReadBar.setOnAction(e -> commit());
        asasBarOnChange.setOnAction(e -> commit());
        onCommit(asasThreshold, this::commit);
        asasThreshold.setPrefColumnCount(4);
        Button pickSlot1 = tonal("Bar 1. Slotu Seç", () -> pickPoint.accept("Skill Barında 1. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(1, pick.screen());
                    javafx.application.Platform.runLater(() -> asasBarState.setText(msg));
                })));
        Button pickSlot2 = tonal("Bar 2. Slotu Seç", () -> pickPoint.accept("Skill Barında 2. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(2, pick.screen());
                    javafx.application.Platform.runLater(() -> asasBarState.setText(msg));
                })));
        Button learnIcons = tonal("Hazır İkonları Öğren", () -> {
            asasBarState.setText("Öğreniliyor...");
            Thread.ofVirtual().start(() -> {
                int n = ctx.learnAsasSlots();
                String msg = n == -1 ? "Önce 1. ve 2. slotu seç"
                        : n == -2 ? "Ekran yakalanamadı"
                        : n == 0 ? "Hiç slot öğrenilemedi (slotlar ekranın dışında mı?)"
                        : n + " slot öğrenildi";
                javafx.application.Platform.runLater(() -> asasBarState.setText(msg));
            });
        });
        Label readHelp = muted("Bekleme süresini saatle tahmin etmek yerine skill ikonuna bakar. 1) Skill barında "
                + "1. ve 2. slotun ortasını seç (yatay ya da dikey bar olur). 2) Bütün skiller hazırken (ikonlar "
                + "parlak) \"Hazır İkonları Öğren\"e bas. Basılan ama ikonu kararmayan skill tekrar basılır, kararmış "
                + "olan beklenir. Canlı değerlerde hazır skiller eşiğin üstünde, beklemedekiler altında olmalı. "
                + "Sadece \"Okunacak bar\"daki skiller okunur, diğerleri süreyle devam eder.");
        readHelp.setWrapText(true);
        asasLive.setWrapText(true);
        VBox readBox = new VBox(6, row(10, asasRead, new Label("Okunacak bar"), asasReadBar, new Label("Eşik"),
                asasThreshold, asasBarOnChange),
                row(10, pickSlot1, pickSlot2, learnIcons), asasBarState, asasLive, readHelp);
        Label help = muted("Her tur: Z, R, cooldown'u bitmiş ilk skill (listedeki sırayla), R. Kullanılan skill "
                + "kendi CD'si dolana kadar atlanır, sıradaki hazır olan basılır; hiçbiri hazır değilse sadece Z+R. "
                + "CD ms: skillin oyundaki bekleme süresi. Güçlü / uzun CD'li skilleri üste koy.");
        help.setWrapText(true);
        asasCombo = card(title("Asas Kombo (CD Öncelikli)"), help,
                row(10, asasZ, asasR, new Label("Tuş arası ms"), asasGap, new Label("Skill sonrası ms"), asasWait),
                row(10, new Label("Hedef arama Z aralığı ms"), asasSearch,
                        muted("(isim tutmazken Z ne sıklıkla basılsın; her Z karakteri o moba çevirir)")),
                row(10, asasDefend, new Label("Darbe sonrası ms"), asasDefendMs,
                        muted("(listede olmayan mob vuruyorsa Z ile seçer, ismi kaybolana / değişene kadar ona vurur; "
                                + "hedef alanı seçili değilse can bu süre düşmeyince bırakır)")),
                row(10, tonal("Koordinat Alanı Seç", onPickCoordRegion), setCenter, clearCenter),
                asasCenter,
                row(10, new Label("Merkezden en fazla (birim)"), asasLeash,
                        muted("(savaş yokken bundan uzaktaysa merkeze yürüyerek döner; koşarken ~4 birim/sn)")),
                readBox, asasRows, row(8, addAsasSkill, reset));
        node = scroll(new VBox(12, general, mobs, combo, asasCombo));
        applyClassVisibility();
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        FarmConfig f = p.farm();
        farmEnabled.setSelected(f.enabled());
        zEnabled.setSelected(f.zEnabled());
        zSpeed.setText(Long.toString(f.zSpeedMs()));
        skillSpeed.setText(Long.toString(f.skillSpeedMs()));
        mainBar.setValue(p.mainSkillBar());
        requireMatch.setSelected(f.requireTargetMatch());
        skillModel.clear();
        skillModel.addAll(f.skills());
        rebuildSkillRows();
        rebuildMobList(f.mobs());
        novaSwBox.setSelected(f.novaSwCancel());
        rebuildNovaChips(f.novaPoints());
        charClass.setValue(p.asas().active() ? ASAS : MAGE);
        asasModel.clear();
        asasModel.addAll(p.asas().skills());
        asasZ.setSelected(p.asas().zBeforeSkill());
        asasR.setSelected(p.asas().rAfterSkill());
        asasGap.setText(Long.toString(p.asas().keyGapMs()));
        asasWait.setText(Long.toString(p.asas().skillWaitMs()));
        asasSearch.setText(Long.toString(p.asas().searchZMs()));
        asasDefend.setSelected(p.asas().defendWhenHit());
        asasDefendMs.setText(Long.toString(p.asas().defendMs()));
        asasLeash.setText(Integer.toString(p.asas().leashRadius()));
        Point2D c = p.asas().center();
        asasCenter.setText(c == null ? "Merkez yok (geri dönme kapalı)" : "Merkez: " + c.x() + ", " + c.y());
        AsasConfig a = p.asas();
        asasRead.setSelected(a.readCooldown());
        asasReadBar.setValue(a.readBar());
        asasThreshold.setText(String.format(java.util.Locale.ROOT, "%.2f", a.readyThreshold()));
        asasBarOnChange.setSelected(a.barKeyOnChange());
        int learned = ctx.asasSlotsLearned();
        asasBarState.setText(!a.barCalibrated() ? "Skill barı seçilmedi"
                : "Bar: 1. slot " + a.barSlot1().x() + ", " + a.barSlot1().y() + " · aralık "
                + (a.slotStep().x() != 0 ? a.slotStep().x() + " px yatay" : a.slotStep().y() + " px dikey")
                + " · " + (learned == 0 ? "ikonlar öğrenilmedi" : learned + " ikon öğrenildi"));
        rebuildAsasRows();
        applyClassVisibility();
    }

    private boolean asasSelected() {
        return ASAS.equals(charClass.getValue());
    }

    private void applyClassVisibility() {
        boolean asas = asasSelected();
        for (Node n : List.of(mageRow1, mageRow2, mageCombo)) {
            n.setVisible(!asas);
            n.setManaged(!asas);
        }
        asasCombo.setVisible(asas);
        asasCombo.setManaged(asas);
    }

    private void rebuildAsasRows() {
        asasRows.getChildren().clear();
        for (int i = 0; i < asasModel.size(); i++) {
            final int idx = i;
            SkillSlot s = asasModel.get(i);
            Label no = new Label((i + 1) + ".");
            no.setMinWidth(22);
            Button up = new Button("↑");
            Button down = new Button("↓");
            up.setDisable(i == 0);
            down.setDisable(i == asasModel.size() - 1);
            up.setOnAction(e -> moveAsas(idx, idx - 1));
            down.setOnAction(e -> moveAsas(idx, idx + 1));
            TextField name = new TextField(s.name());
            name.setPrefColumnCount(10);
            ComboBox<String> bar = combo(BAR_KEYS);
            bar.setValue(s.barKey());
            ComboBox<String> slot = combo(SLOTS);
            slot.setValue(slotLabel(s.slotKey()));
            TextField cd = new TextField(Long.toString(s.cooldownMs()));
            cd.setPrefColumnCount(6);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(s.enabled());
            Runnable update = () -> {
                if (refreshing()) return;
                SkillSlot cur = asasModel.get(idx);
                asasModel.set(idx, new SkillSlot(name.getText().isBlank() ? cur.name() : name.getText().trim(),
                        valueOr(bar, cur.barKey()), slotKey(slot, cur.slotKey()),
                        (long) parseD(cd.getText(), cur.cooldownMs()), on.isSelected()));
                commit();
            };
            onCommit(name, update);
            onCommit(cd, update);
            bar.setOnAction(e -> update.run());
            slot.setOnAction(e -> update.run());
            on.setOnAction(e -> update.run());
            Button del = danger("Sil", () -> {
                asasModel.remove(idx);
                rebuildAsasRows();
                commit();
            });
            asasRows.getChildren().add(row(8, no, up, down, name, bar, slot, new Label("CD ms"), cd, on, del));
        }
    }

    private void moveAsas(int from, int to) {
        Collections.swap(asasModel, from, to);
        rebuildAsasRows();
        commit();
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        FarmConfig f = p.farm();
        push(p.withMainSkillBar(valueOr(mainBar, p.mainSkillBar()))
                .withFarm(f.withEnabled(farmEnabled.isSelected())
                        .withZEnabled(zEnabled.isSelected())
                        .withZSpeedMs((long) parseD(zSpeed.getText(), f.zSpeedMs()))
                        .withSkillSpeedMs((long) parseD(skillSpeed.getText(), f.skillSpeedMs()))
                        .withRequireTargetMatch(requireMatch.isSelected())
                        .withSkills(new ArrayList<>(skillModel))
                        .withNovaSwCancel(novaSwBox.isSelected()))
                .withAsas(new AsasConfig(asasSelected(), new ArrayList<>(asasModel), asasZ.isSelected(),
                        asasR.isSelected(), (long) parseD(asasGap.getText(), p.asas().keyGapMs()),
                        (long) parseD(asasWait.getText(), p.asas().skillWaitMs()),
                        (long) parseD(asasSearch.getText(), p.asas().searchZMs()), asasDefend.isSelected(),
                        (long) parseD(asasDefendMs.getText(), p.asas().defendMs()), p.asas().center(),
                        (int) parseD(asasLeash.getText(), p.asas().leashRadius()), asasRead.isSelected(),
                        p.asas().barSlot1(), p.asas().slotStep(), valueOr(asasReadBar, p.asas().readBar()),
                        parseD(asasThreshold.getText().replace(',', '.'), p.asas().readyThreshold()),
                        asasBarOnChange.isSelected())));
    }

    private void rebuildSkillRows() {
        skillRows.getChildren().clear();
        for (int i = 0; i < skillModel.size(); i++) {
            final int idx = i;
            SkillSlot s = skillModel.get(i);
            Button up = new Button("↑");
            Button down = new Button("↓");
            up.setDisable(i == 0);
            down.setDisable(i == skillModel.size() - 1);
            up.setOnAction(e -> move(idx, idx - 1));
            down.setOnAction(e -> move(idx, idx + 1));
            TextField name = new TextField(s.name());
            name.setPrefColumnCount(10);
            ComboBox<String> bar = combo(BAR_KEYS);
            bar.setValue(s.barKey());
            ComboBox<String> slot = combo(SLOTS);
            slot.setValue(slotLabel(s.slotKey()));
            TextField cd = new TextField(Long.toString(s.cooldownMs()));
            cd.setPrefColumnCount(6);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(s.enabled());
            CheckBox area = new CheckBox("Alan");
            area.setSelected(s.areaSkill());
            Runnable update = () -> {
                if (refreshing()) return;
                SkillSlot cur = skillModel.get(idx);
                skillModel.set(idx, new SkillSlot(name.getText().isBlank() ? cur.name() : name.getText().trim(),
                        valueOr(bar, cur.barKey()), slotKey(slot, cur.slotKey()),
                        (long) parseD(cd.getText(), cur.cooldownMs()), on.isSelected(), area.isSelected()));
                commit();
            };
            onCommit(name, update);
            onCommit(cd, update);
            bar.setOnAction(e -> update.run());
            slot.setOnAction(e -> update.run());
            on.setOnAction(e -> update.run());
            area.setOnAction(e -> update.run());
            Button del = danger("Sil", () -> {
                skillModel.remove(idx);
                rebuildSkillRows();
                commit();
            });
            skillRows.getChildren().add(row(8, up, down, name, bar, slot, new Label("Bekleme ms"), cd, on, area,
                    del));
        }
    }

    private void move(int from, int to) {
        Collections.swap(skillModel, from, to);
        rebuildSkillRows();
        commit();
    }

    private void rebuildNovaChips(List<Point2D> points) {
        novaChips.getChildren().clear();
        for (int i = 0; i < points.size(); i++) {
            final int idx = i;
            Point2D pt = points.get(i);
            novaChips.getChildren().add(row(4, new Label("(" + pt.x() + ", " + pt.y() + ")"),
                    danger("×", () -> ctx.removeNovaPoint(idx))));
        }
    }

    private void rebuildMobList(List<MobTarget> mobs) {
        mobList.getChildren().clear();
        if (mobs.isEmpty()) mobList.getChildren().add(muted("Henüz canavar seçilmedi"));
        for (MobTarget m : mobs) {
            ImageView iv = new ImageView(loadThumb(m.templateName()));
            iv.setFitHeight(28);
            iv.setPreserveRatio(true);
            Label name = new Label(m.name());
            name.setMinWidth(120);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(m.enabled());
            on.setOnAction(e -> {
                if (refreshing()) return;
                Profile p = ctx.profile();
                List<MobTarget> list = new ArrayList<>();
                for (MobTarget x : p.farm().mobs()) {
                    list.add(x.templateName().equals(m.templateName())
                            ? new MobTarget(x.name(), x.templateName(), on.isSelected()) : x);
                }
                push(p.withFarm(p.farm().withMobs(list)));
            });
            mobList.getChildren().add(row(10, iv, name, on, danger("Sil", () -> ctx.removeMob(m.templateName()))));
        }
    }
}
