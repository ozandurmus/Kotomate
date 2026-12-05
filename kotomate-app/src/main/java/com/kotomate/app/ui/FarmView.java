package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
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
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/** Farm page: Z targeting, multi-mob nameplates, ordered skill combo and Nova points. */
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
    private final Node node;

    public FarmView(AppContext ctx, Consumer<Profile> sink, Runnable onPickMob, Runnable onPickNovaPoint) {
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

        VBox general = card(title("Farm"),
                row(10, farmEnabled, zEnabled, new Label("Z Hızı (ms)"), zSpeed),
                row(10, new Label("Skill Hızı (ms)"), skillSpeed, new Label("Ana Skill Bar"), mainBar));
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
        VBox combo = card(title("Skill Kombo Sırası"), skillRows, addSkill, novaSwBox, addNova, novaChips);
        node = scroll(new VBox(12, general, mobs, combo));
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
                        .withNovaSwCancel(novaSwBox.isSelected())));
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
