package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig;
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

import com.kotomate.app.ui.UiKit.Section;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Farm page, split by class. Mage: Z targeting, ordered skill combo and Nova points. Asas: Z+R+skill+R turns that
 * always press the first skill (in priority order) whose own cooldown is over. Warrior: skill+R turns on the same
 * engine ({@link MeleeComboCard}); Archer: Z, skill, W+S animation cancel on it too. All share "Farm Aktif" and the target nameplates.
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
    private final ComboBox<String> charClass = combo(List.of(MAGE, ASAS, WARRIOR, ARCHER));
    private static final String WARRIOR = "Warrior";
    private static final String ARCHER = "Okçu";
    private final MeleeComboCard asasCard;
    private final MeleeComboCard warriorCard;
    private final MeleeComboCard archerCard;
    private final CombatLogSection combatLog;
    private final Node mageTiming;
    private final Node mageCombo;
    private final Section mobSection;
    private final Section mageSection;
    private int openSkill = -1;
    private final Node node;

    /** Result of a coordinate-region pick, shown under the centre buttons (FX thread). */
    public void showCoordNote(String msg) {
        asasCard.showCoordNote(msg);
        warriorCard.showCoordNote(msg);
        archerCard.showCoordNote(msg);
    }

    /** Live similarity of each skill bar slot to its learned ready icon, on the card shown (FX thread). */
    public void showAsasSlots(Map<String, Double> values) {
        Profile p = ctx.profile();
        if (warriorSelected()) warriorCard.showSlots(values, p.warrior().combo().readyThreshold());
        else if (archerSelected()) archerCard.showSlots(values, p.archer().combo().readyThreshold());
        else asasCard.showSlots(values, p.asas().readyThreshold());
    }

    /** True while a melee card (Asas, Warrior, Okçu) is on screen (the live icon preview runs only then). */
    public boolean asasShown() {
        return asasSelected() || warriorSelected() || archerSelected();
    }

    public FarmView(AppContext ctx, Consumer<Profile> sink, Runnable onPickMob, Runnable onPickNovaPoint,
                    Runnable onPickCoordRegion, BiConsumer<String, Consumer<PointPick>> pickPoint, String hotkey) {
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
        VBox general = card(field("Sınıf", charClass), field("Ana skill barı", mainBar));
        mageTiming = new VBox(6, sw(zEnabled), field("Z hızı (ms)", zSpeed), field("Skill hızı (ms)", skillSpeed));
        Button addMob = add("+ Canavar ismi seç (ekrandan)", () -> {
            if (onPickMob != null) onPickMob.run();
        });
        mobSection = section("farm.mobs", "Hedef canavarlar", false, sw(requireMatch), mobList, addMob);
        Button addSkill = add("+ Skill ekle", () -> {
            skillModel.add(new SkillSlot("Yeni Skill", valueOr(mainBar, "F1"), "DIGIT_1", 1000, true));
            openSkill = skillModel.size() - 1;
            rebuildSkillRows();
            commit();
        });
        Button addNova = add("+ Nova noktası seç (ekrandan)", () -> {
            if (onPickNovaPoint != null) onPickNovaPoint.run();
        });
        mageSection = section("farm.mage", "Mage kombo sırası", true, skillRows, addSkill, mageTiming,
                sw(novaSwBox), novaChips, addNova);
        mageCombo = mageSection.node();
        asasCard = new MeleeComboCard(ctx, "Asas Kombo (CD Öncelikli)",
                "Her tur: Z, R, cooldown'u bitmiş ilk skill (listedeki sırayla), R. Kullanılan skill "
                        + "kendi CD'si dolana kadar atlanır, sıradaki hazır olan basılır; hiçbiri hazır değilse sadece Z+R. "
                        + "CD ms: skillin oyundaki bekleme süresi. Güçlü / uzun CD'li skilleri üste koy.",
                AppContext.Melee.ASAS, Profile::asas, Profile::withAsas, this::push, this::commit, this::refreshing,
                () -> valueOr(mainBar, "F1"), () -> ProfileConfig.defaultAsasConfig().skills(),
                ProfileConfig::defaultAsasBuffs, List::of,
                onPickCoordRegion, pickPoint);
        warriorCard = new MeleeComboCard(ctx, "Warrior Kombo",
                "Öncelik listesi modunda her tur: (Z), cooldown'u bitmiş ilk skill (listedeki sırayla), "
                        + "sonra R (\"2rr\" gibi: R skill animasyonunu keser). Hiçbir skill hazır değilse R vurmaya devam eder. CD ms: skillin "
                        + "oyundaki bekleme süresi (ikon okunamazsa bu kullanılır). 3,1 sn'lik güçlü skilleri üste, "
                        + "0,5 sn'likleri alta koy. Çok hızlı basmak \"skill failed\" verir.",
                AppContext.Melee.WARRIOR, p -> p.warrior().combo(), (p, c) -> p.withWarrior(p.warrior().withCombo(c)), this::push,
                this::commit, this::refreshing, () -> valueOr(mainBar, "F1"),
                () -> ProfileConfig.defaultWarriorConfig().combo().skills(),
                () -> ProfileConfig.defaultWarriorConfig().buffConfig(),
                () -> ProfileConfig.defaultWarriorConfig().yereVur(), onPickCoordRegion, pickPoint);
        archerCard = new MeleeComboCard(ctx, "Okçu Kombo",
                "Her tur: Z, cooldown'u bitmiş ilk skill (listedeki sırayla), sonra W+S ile animasyon iptali. "
                        + "Hiçbir skill hazır değilse beklenir. CD ms: skillin oyundaki bekleme süresi (ikon "
                        + "okunamazsa bu kullanılır); 0 = her tur basılır, ritmi \"Atak hızı\" belirler.",
                AppContext.Melee.ARCHER, p -> p.archer().combo(), (p, c) -> p.withArcher(p.archer().withCombo(c)),
                this::push, this::commit, this::refreshing, () -> valueOr(mainBar, "F1"),
                () -> ProfileConfig.defaultArcherConfig().combo().skills(),
                () -> ProfileConfig.defaultArcherConfig().buffs(), List::of, onPickCoordRegion, pickPoint);
        combatLog = new CombatLogSection(ctx);
        node = page("Farm", hotkey, farmEnabled, general, mageCombo, asasCard.node(), warriorCard.node(),
                archerCard.node(), combatLog.node(), mobSection.node());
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
        charClass.setValue(p.asas().active() ? ASAS : p.warrior().active() ? WARRIOR
                : p.archer().active() ? ARCHER : MAGE);
        asasCard.show(p.asas());
        asasCard.showBuffs(p.asasBuffs());
        warriorCard.showWarrior(p.warrior());
        archerCard.showArcher(p.archer());
        asasCard.showMinorLink(p.supply().minorWithFarm());
        warriorCard.showMinorLink(p.supply().minorWithFarm());
        archerCard.showMinorLink(p.supply().minorWithFarm());
        int learned = ctx.asasSlotsLearned();
        AppContext.Melee cls = ctx.meleeSelected();
        asasCard.showBarState(p.asas(), cls == AppContext.Melee.ASAS || cls == null ? learned : 0);
        warriorCard.showBarState(p.warrior().combo(), cls == AppContext.Melee.WARRIOR ? learned : 0);
        archerCard.showBarState(p.archer().combo(), cls == AppContext.Melee.ARCHER ? learned : 0);
        applyClassVisibility();
    }

    private boolean asasSelected() {
        return ASAS.equals(charClass.getValue());
    }

    private boolean warriorSelected() {
        return WARRIOR.equals(charClass.getValue());
    }

    private boolean archerSelected() {
        return ARCHER.equals(charClass.getValue());
    }

    private void applyClassVisibility() {
        boolean melee = asasSelected() || warriorSelected() || archerSelected();
        mageCombo.setVisible(!melee);
        mageCombo.setManaged(!melee);
        asasCard.setVisible(asasSelected());
        warriorCard.setVisible(warriorSelected());
        archerCard.setVisible(archerSelected());
        combatLog.setVisible(asasSelected() || warriorSelected());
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
                .withAsas(asasCard.read(p.asas(), asasSelected()))
                .withAsasBuffs(asasCard.readBuffs(p.asasBuffs()))
                .withWarrior(warriorCard.readWarrior(p.warrior(), warriorSelected()))
                .withArcher(archerCard.readArcher(p.archer(), archerSelected())));
    }

    private void rebuildSkillRows() {
        skillRows.getChildren().clear();
        for (int i = 0; i < skillModel.size(); i++) {
            final int idx = i;
            SkillSlot s = skillModel.get(i);
            boolean open = openSkill == idx;
            TextField name = new TextField(s.name());
            name.setPrefColumnCount(12);
            ComboBox<String> bar = combo(BAR_KEYS);
            bar.setValue(s.barKey());
            ComboBox<String> slot = combo(SLOTS);
            slot.setValue(slotLabel(s.slotKey()));
            TextField cd = new TextField(Long.toString(s.cooldownMs()));
            cd.setPrefColumnCount(6);
            CheckBox on = new CheckBox();
            on.setSelected(s.enabled());
            CheckBox area = new CheckBox("Alan skili (Nova noktasına atılır)");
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
            VBox editor = null;
            if (open) {
                Button up = mini("↑ Yukarı", () -> move(idx, idx - 1));
                Button down = mini("↓ Aşağı", () -> move(idx, idx + 1));
                up.setDisable(i == 0);
                down.setDisable(i == skillModel.size() - 1);
                Button del = danger("Sil", () -> {
                    skillModel.remove(idx);
                    openSkill = -1;
                    rebuildSkillRows();
                    commit();
                });
                editor = new VBox(6, fieldWide("Ad", name), field("Bar ve slot", bar, slot),
                        field("Bekleme (ms)", cd), sw(area), row(6, up, down, del));
            }
            String meta = s.barKey() + " · " + slotLabel(s.slotKey()) + " · " + s.cooldownMs() + " ms"
                    + (s.areaSkill() ? " · alan" : "");
            skillRows.getChildren().add(new SkillTile((i + 1) + ".", null, s.name(), meta, on, open, () -> {
                openSkill = openSkill == idx ? -1 : idx;
                rebuildSkillRows();
            }, editor).node());
        }
        mageSection.summary(skillModel.stream().filter(SkillSlot::enabled).count() + " skill açık");
    }

    private void move(int from, int to) {
        Collections.swap(skillModel, from, to);
        if (openSkill == from) openSkill = to;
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
            iv.setFitHeight(20);
            iv.setPreserveRatio(true);
            Label name = new Label(m.name());
            name.setMaxWidth(Double.MAX_VALUE);
            name.setMinWidth(30);
            javafx.scene.layout.HBox.setHgrow(name, javafx.scene.layout.Priority.ALWAYS);
            CheckBox on = new CheckBox();
            on.getStyleClass().add("km-switch");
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
            javafx.scene.layout.HBox line = new javafx.scene.layout.HBox(8, iv, name, on,
                    danger("Sil", () -> ctx.removeMob(m.templateName())));
            line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            line.getStyleClass().add("km-tile");
            mobList.getChildren().add(line);
        }
        long on = mobs.stream().filter(MobTarget::enabled).count();
        mobSection.summary(mobs.isEmpty() ? "Seçili canavar yok: her hedefe saldırır" : on + " canavar açık");
    }
}
