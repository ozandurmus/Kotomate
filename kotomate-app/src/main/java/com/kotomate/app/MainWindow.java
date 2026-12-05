package com.kotomate.app;

import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.PartyMember;
import com.kotomate.core.config.ProfileConfig.PotConfig;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Material Light ana pencere: üst bar, daralan yan menü, Autopot / Farm görünümleri ve Mini HUD.
 * Tüm UI güncellemeleri FX thread'inde (Platform.runLater) yapılır.
 */
public class MainWindow {
    private static final List<String> BAR_KEYS = List.of("F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8");
    private static final List<String> SLOTS = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "0");

    private final AppContext ctx;
    private final BorderPane root = new BorderPane();
    private final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();

    // top bar
    private final ProgressBar hpBar = new ProgressBar(0);
    private final ProgressBar mpBar = new ProgressBar(0);
    private final Label hpLabel = new Label("--%");
    private final Label mpLabel = new Label("--%");
    private final Button startButton = new Button("▶ BAŞLAT");
    private final Button pauseButton = new Button("Duraklat (F12)");
    private final Label statusLabel = new Label("Durduruldu");
    private final Label stateChip = new Label("HAZIR");
    private final Label queueLabel = new Label("Kuyruk: 0");
    private final VBox banner = new VBox(4);

    // sidebar
    private final VBox sidebar = new VBox();
    private final Label farmDot = dot();
    private final Label potDot = dot();
    private final Label tpDot = dot();
    private final List<Button> navButtons = new ArrayList<>();
    private final StackPane content = new StackPane();
    private final List<Node> views = new ArrayList<>();

    // mini HUD
    private Stage hudStage;
    private final Label hudLabel = new Label("--");
    private double dragX, dragY;

    // autopot controls
    private PotCard hpCard;
    private PotCard mpCard;
    private final CheckBox critBox = new CheckBox();
    private final TextField critThreshold = new TextField();

    // farm controls
    private final CheckBox farmEnabled = new CheckBox("Farm Aktif");
    private final CheckBox zEnabled = new CheckBox("Z Aktif");
    private final TextField zSpeed = new TextField();
    private final TextField skillSpeed = new TextField();
    private final ComboBox<String> mainBar = new ComboBox<>();
    private final CheckBox requireMatch = new CheckBox("Sadece Seçili Canavarlara Saldır");
    private final VBox mobList = new VBox(8);
    private final VBox skillRows = new VBox(6);
    private final CheckBox novaSwBox = new CheckBox("Nova Sonrası S+W İptal");
    private final FlowPane novaChips = new FlowPane(8, 6);
    private final List<SkillSlot> skillModel = new ArrayList<>();

    // mage tp controls
    private final CheckBox tpEnabled = new CheckBox("Chat TP (Oto Çekme) Aktif");
    private final ComboBox<String> tpBar = combo(BAR_KEYS);
    private final ComboBox<String> tpSlot = combo(SLOTS);
    private final TextField tpCooldown = new TextField();
    private final CheckBox tpReturn = new CheckBox("TP sonrası ana bara dön");
    private final TextField tpWords = new TextField();
    private final Label chatCoords = new Label("(seçilmedi)");
    private final TextField memberNick = new TextField();
    private final VBox memberList = new VBox(8);

    private boolean refreshing;
    private boolean committing;
    private boolean running;
    private boolean paused;

    private java.util.function.BooleanSupplier onStart;
    private Runnable onStop;
    private Runnable onPause;
    private Runnable onResume;
    private Consumer<Boolean> onToggleRegions;
    private Consumer<String> onPickBar;
    private Runnable onPickMob;
    private Runnable onPickNovaPoint;
    private Runnable onPickChatRegion;
    private Consumer<String> onPickPartySlot;

    public MainWindow(AppContext ctx, SnapshotPublisher publisher) {
        this.ctx = ctx;
        root.getStyleClass().add("km-root");
        root.setTop(new VBox(buildTopBar(), buildVitalsBar()));
        root.setLeft(buildSidebar());
        buildViews();
        banner.getStyleClass().add("km-banner");
        VBox center = new VBox(10, banner, content);
        VBox.setVgrow(content, Priority.ALWAYS);
        root.setCenter(center);
        BorderPane.setMargin(center, new Insets(14));
        refreshFromProfile(ctx.profile());
        ctx.addProfileListener(p -> {
            if (!committing) Platform.runLater(() -> refreshFromProfile(p));
        });
        select(0);
        if (publisher != null) publisher.subscribe(this::updateStatus);
        startLivePreview();
    }

    // ---- build --------------------------------------------------------------------------------

    private HBox buildTopBar() {
        Button toggle = new Button("☰");
        toggle.getStyleClass().addAll("km-icon-button");
        toggle.setOnAction(e -> {
            boolean show = !sidebar.isVisible();
            sidebar.setVisible(show);
            sidebar.setManaged(show);
        });
        Label title = new Label("Kotomate");
        title.getStyleClass().add("km-title");
        noShrink(title);

        stateChip.getStyleClass().addAll("km-chip", "km-chip-idle");
        noShrink(stateChip);

        startButton.getStyleClass().add("km-pill");
        noShrink(startButton);
        startButton.setOnAction(e -> {
            if (running) {
                if (onStop != null) onStop.run();
                setRunning(false);
            } else if (onStart == null || onStart.getAsBoolean()) {
                setRunning(true);
            }
        });
        pauseButton.getStyleClass().addAll("km-pill", "km-pill-tonal");
        noShrink(pauseButton);
        pauseButton.setDisable(true);
        pauseButton.setOnAction(e -> {
            Runnable r = paused ? onResume : onPause;
            if (r != null) r.run();
        });

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(12, toggle, title, spacer, stateChip, startButton, pauseButton);
        bar.getStyleClass().add("km-topbar");
        return bar;
    }

    private HBox buildVitalsBar() {
        hpBar.getStyleClass().add("km-hp");
        mpBar.getStyleClass().add("km-mp");
        Label hp = new Label("HP");
        Label mp = new Label("MP");
        hp.getStyleClass().add("km-vital-name");
        mp.getStyleClass().add("km-vital-name");
        for (Label l : List.of(hp, mp, hpLabel, mpLabel, queueLabel, statusLabel)) noShrink(l);
        hpLabel.getStyleClass().add("km-vital-value");
        mpLabel.getStyleClass().add("km-vital-value");
        queueLabel.getStyleClass().add("km-muted");
        statusLabel.getStyleClass().add("km-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(10, hp, hpBar, hpLabel, mp, mpBar, mpLabel, spacer, queueLabel, statusLabel);
        bar.getStyleClass().add("km-vitals");
        return bar;
    }

    private static void noShrink(Region r) {
        r.setMinWidth(Region.USE_PREF_SIZE);
    }

    private VBox buildSidebar() {
        sidebar.getStyleClass().add("km-sidebar");
        String[] names = {"Farm", "Autopot", "Mage TP", "Rpr & Değiştir", "VIP Kasa"};
        boolean[] soon = {false, false, false, true, true};
        Label[] dots = {farmDot, potDot, tpDot, null, null};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            Button b = new Button(names[i]);
            b.getStyleClass().add("km-nav");
            if (soon[i]) {
                b.getStyleClass().add("km-nav-soon");
                b.setTooltip(new javafx.scene.control.Tooltip("Yakında"));
            }
            b.setOnAction(e -> select(idx));
            navButtons.add(b);
            HBox row = new HBox(6, dots[i] != null ? dots[i] : dot(), b);
            if (dots[i] == null) row.getChildren().get(0).setVisible(false);
            row.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(b, Priority.ALWAYS);
            sidebar.getChildren().add(row);
        }
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        Label viewTitle = new Label("GÖRÜNÜM");
        viewTitle.getStyleClass().add("km-section-label");
        CheckBox hud = new CheckBox("Mini HUD");
        hud.selectedProperty().addListener((o, a, on) -> setHudVisible(on));
        CheckBox regionsBox = new CheckBox("Bölgeleri Göster");
        regionsBox.selectedProperty().addListener((o, a, on) -> {
            if (onToggleRegions != null) onToggleRegions.accept(on);
        });
        Label hint = new Label("F12 = Acil Durdur");
        hint.getStyleClass().add("km-hint");
        VBox viewBox = new VBox(8, viewTitle, hud, regionsBox, hint);
        viewBox.setPadding(new Insets(0, 6, 0, 10));
        sidebar.getChildren().addAll(grow, viewBox);
        return sidebar;
    }

    private static Label dot() {
        Label l = new Label("●");
        l.getStyleClass().add("km-dot");
        l.setVisible(false);
        return l;
    }

    private void select(int index) {
        selectedView = index;
        for (int i = 0; i < views.size(); i++) views.get(i).setVisible(i == index);
        for (int i = 0; i < navButtons.size(); i++) {
            navButtons.get(i).getStyleClass().remove("km-nav-selected");
            if (i == index) navButtons.get(i).getStyleClass().add("km-nav-selected");
        }
    }

    private void buildViews() {
        views.add(scroll(buildFarmView()));
        views.add(scroll(buildAutopotView()));
        views.add(scroll(buildTpView()));
        views.add(placeholder("Rpr & Değiştir", "Bu özellik henüz hazır değil (sonraki faz)."));
        views.add(placeholder("VIP Kasa", "Bu özellik henüz hazır değil (sonraki faz)."));
        content.getChildren().addAll(views);
    }

    private static ScrollPane scroll(Node n) {
        ScrollPane sp = new ScrollPane(n);
        sp.setFitToWidth(true);
        return sp;
    }

    private static Node placeholder(String title, String text) {
        Label t = new Label(title);
        t.getStyleClass().add("km-card-title");
        Label m = new Label(text);
        m.getStyleClass().add("km-muted");
        VBox card = new VBox(8, t, m);
        card.getStyleClass().add("km-card");
        return new VBox(card);
    }

    // ---- Autopot ------------------------------------------------------------------------------

    private final class PotCard {
        final String bar;
        final CheckBox enabled = new CheckBox("Aktif");
        final ComboBox<String> skillBar = combo(BAR_KEYS);
        final ComboBox<String> slot = combo(SLOTS);
        final TextField threshold = new TextField();
        final TextField cooldown = new TextField();
        final CheckBox returnMain = new CheckBox("Ana bara dön");
        final Button pick;
        final Label coords = new Label("(-)");
        final ImageView thumb = new ImageView();
        final ImageView liveView = new ImageView();
        final ProgressBar liveBar = new ProgressBar(0);
        final Label liveLabel = new Label("Canlı okuma: --");
        final VBox node = new VBox(10);
        final HBox saved = new HBox(10);

        PotCard(String bar) {
            this.bar = bar;
            String up = bar.toUpperCase();
            pick = new Button("Ekrandan " + up + " Barı Seç");
            pick.getStyleClass().addAll("km-pill", "km-pill-tonal");
            pick.setOnAction(e -> {
                if (onPickBar != null) onPickBar.accept(bar);
            });
            threshold.setPrefColumnCount(4);
            cooldown.setPrefColumnCount(6);
            thumb.setFitWidth(200);
            thumb.setPreserveRatio(true);
            Label title = new Label(up + " Pot");
            title.getStyleClass().add("km-card-title");
            HBox r1 = new HBox(10, enabled, new Label("Skill Bar"), skillBar, new Label("Slot"), slot,
                    returnMain);
            HBox r2 = new HBox(10, new Label("Eşik (%)"), threshold, new Label("Bekleme (ms)"), cooldown);
            r1.setAlignment(Pos.CENTER_LEFT);
            r2.setAlignment(Pos.CENTER_LEFT);
            HBox r3 = new HBox(10, pick, coords);
            r3.setAlignment(Pos.CENTER_LEFT);
            liveView.setPreserveRatio(true);
            liveView.setSmooth(false);
            liveBar.getStyleClass().add("hp".equals(bar) ? "km-hp" : "km-mp");
            liveBar.setPrefWidth(220);
            liveLabel.getStyleClass().add("km-vital-value");
            Label liveTitle = new Label("CANLI ÖNİZLEME");
            liveTitle.getStyleClass().add("km-section-label");
            HBox liveRow = new HBox(10, liveBar, liveLabel);
            liveRow.setAlignment(Pos.CENTER_LEFT);
            VBox live = new VBox(6, liveTitle, liveView, liveRow);
            live.getStyleClass().add("km-live");
            Label savedTitle = new Label("Kaydedilen örnek");
            savedTitle.getStyleClass().add("km-section-label");
            thumb.setFitHeight(24);
            saved.getChildren().setAll(savedTitle, thumb);
            saved.setAlignment(Pos.CENTER_LEFT);
            node.getStyleClass().add("km-card");
            node.getChildren().addAll(title, r1, r2, r3, live, saved);
            enabled.setOnAction(e -> commit());
            returnMain.setOnAction(e -> commit());
            skillBar.setOnAction(e -> commit());
            slot.setOnAction(e -> commit());
            numberCommit(threshold, v -> commit());
            numberCommit(cooldown, v -> commit());
        }

        PotConfig read(PotConfig base) {
            double th = parseD(threshold.getText(), base.threshold() * 100) / 100.0;
            return new PotConfig(enabled.isSelected(), skillBar.getValue() != null ? skillBar.getValue() : base.barKey(),
                    slot.getValue() != null ? "DIGIT_" + slot.getValue() : base.slotKey(),
                    Math.max(0, Math.min(1, th)), (long) parseD(cooldown.getText(), base.cooldownMs()),
                    returnMain.isSelected());
        }

        void show(PotConfig c, BarSpec spec) {
            enabled.setSelected(c.enabled());
            skillBar.setValue(c.barKey());
            slot.setValue(c.slotKey().startsWith("DIGIT_") ? c.slotKey().substring(6) : c.slotKey());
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

    private static Image toImage(com.kotomate.vision.CapturedFrame f) {
        javafx.scene.image.WritableImage img = new javafx.scene.image.WritableImage(f.width(), f.height());
        javafx.scene.image.PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < f.height(); y++) {
            for (int x = 0; x < f.width(); x++) {
                w.setArgb(x, y, 0xFF000000 | (f.red(x, y) << 16) | (f.green(x, y) << 8) | f.blue(x, y));
            }
        }
        return img;
    }

    // ---- live bar preview ---------------------------------------------------------------------

    private final java.util.concurrent.atomic.AtomicBoolean previewBusy = new java.util.concurrent.atomic.AtomicBoolean();
    private int selectedView;

    /** Polls the HP/MP regions ~3x per second while the Autopot view is open, so calibration can be verified live. */
    private void startLivePreview() {
        javafx.animation.Timeline tl = new javafx.animation.Timeline(new javafx.animation.KeyFrame(
                javafx.util.Duration.millis(350), e -> requestPreview()));
        tl.setCycleCount(javafx.animation.Animation.INDEFINITE);
        tl.play();
    }

    private void requestPreview() {
        if (selectedView != 1 || root.getScene() == null || root.getScene().getWindow() == null
                || !root.getScene().getWindow().isShowing()) return;
        if (!previewBusy.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("BarPreview").start(() -> {
            try {
                List<AppContext.BarPreview> previews = ctx.previewBars();
                Platform.runLater(() -> {
                    for (AppContext.BarPreview p : previews) {
                        ("hp".equals(p.name()) ? hpCard : mpCard).showLive(p);
                        if (!running && p.calibrated()) {
                            ProgressBar b = "hp".equals(p.name()) ? hpBar : mpBar;
                            Label l = "hp".equals(p.name()) ? hpLabel : mpLabel;
                            b.setProgress(p.ratio());
                            l.setText(Math.round(p.ratio() * 100) + "%");
                            statusLabel.setText("Önizleme");
                        }
                    }
                });
            } catch (RuntimeException ex) {
                // preview is best effort
            } finally {
                previewBusy.set(false);
            }
        });
    }

    private Node buildAutopotView() {
        hpCard = new PotCard("hp");
        mpCard = new PotCard("mp");
        critBox.setOnAction(e -> commit());
        critBox.setText("Kritik Can Güvenliği (can eşiğin altına düşerse her şeyi duraklat)");
        critThreshold.setPrefColumnCount(4);
        numberCommit(critThreshold, v -> commit());
        Label critTitle = new Label("Güvenlik");
        critTitle.getStyleClass().add("km-card-title");
        HBox critRow = new HBox(10, new Label("Kritik eşik (%)"), critThreshold);
        critRow.setAlignment(Pos.CENTER_LEFT);
        VBox crit = new VBox(10, critTitle, critBox, critRow);
        crit.getStyleClass().add("km-card");
        return new VBox(12, hpCard.node, mpCard.node, crit);
    }

    // ---- Mage TP ------------------------------------------------------------------------------

    private Node buildTpView() {
        tpCooldown.setPrefColumnCount(6);
        tpWords.setPrefColumnCount(24);
        memberNick.setPromptText("Nick");
        memberNick.setPrefColumnCount(12);
        tpEnabled.setOnAction(e -> commitTp());
        tpReturn.setOnAction(e -> commitTp());
        tpBar.setOnAction(e -> commitTp());
        tpSlot.setOnAction(e -> commitTp());
        numberCommit(tpCooldown, v -> commitTp());
        tpWords.setOnAction(e -> commitTp());
        tpWords.focusedProperty().addListener((o, a, f) -> {
            if (!f) commitTp();
        });

        Label t1 = new Label("Mage TP");
        t1.getStyleClass().add("km-card-title");
        HBox r1 = new HBox(10, new Label("TP Bar"), tpBar, new Label("Slot"), tpSlot,
                new Label("Bekleme (ms)"), tpCooldown, tpReturn);
        r1.setAlignment(Pos.CENTER_LEFT);
        HBox r2 = new HBox(10, new Label("Tetik Kelimeler"), tpWords);
        r2.setAlignment(Pos.CENTER_LEFT);
        Button pickChat = new Button("Chat Bölgesi Seç (Ekrandan)");
        pickChat.getStyleClass().addAll("km-pill", "km-pill-tonal");
        pickChat.setOnAction(e -> {
            if (onPickChatRegion != null) onPickChatRegion.run();
        });
        HBox r3 = new HBox(10, pickChat, chatCoords);
        r3.setAlignment(Pos.CENTER_LEFT);
        VBox general = new VBox(10, t1, tpEnabled, r1, r2, r3);
        general.getStyleClass().add("km-card");

        Label t2 = new Label("Parti Üyeleri");
        t2.getStyleClass().add("km-card-title");
        Button addMember = new Button("Parti Slotu Seç & Ekle");
        addMember.getStyleClass().addAll("km-pill", "km-pill-tonal");
        addMember.setOnAction(e -> {
            String nick = memberNick.getText() == null ? "" : memberNick.getText().strip();
            if (nick.isEmpty() || onPickPartySlot == null) return;
            onPickPartySlot.accept(nick);
            memberNick.clear();
        });
        HBox adder = new HBox(10, new Label("Nick"), memberNick, addMember);
        adder.setAlignment(Pos.CENTER_LEFT);
        Button pull = new Button("Tüm Partiyi Çek (PT Çek)");
        pull.getStyleClass().add("km-pill");
        pull.setOnAction(e -> ctx.pullParty());
        VBox members = new VBox(10, t2, adder, memberList, pull);
        members.getStyleClass().add("km-card");
        return new VBox(12, general, members);
    }

    private void rebuildMemberList(List<PartyMember> members) {
        memberList.getChildren().clear();
        if (members.isEmpty()) {
            Label none = new Label("Henüz parti üyesi eklenmedi");
            none.getStyleClass().add("km-muted");
            memberList.getChildren().add(none);
        }
        for (int i = 0; i < members.size(); i++) {
            final int idx = i;
            PartyMember m = members.get(i);
            Label nick = new Label(m.nick());
            nick.setMinWidth(120);
            Label xy = new Label("(" + m.slotX() + ", " + m.slotY() + ")");
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(m.enabled());
            on.setOnAction(e -> {
                if (refreshing) return;
                Profile p = ctx.profile();
                List<PartyMember> list = new ArrayList<>(p.tp().members());
                if (idx >= list.size()) return;
                PartyMember cur = list.get(idx);
                list.set(idx, new PartyMember(cur.nick(), cur.slotX(), cur.slotY(), on.isSelected()));
                push(withTp(p, tpWith(p.tp(), list)));
            });
            Button del = new Button("Sil");
            del.getStyleClass().add("km-danger-text");
            del.setOnAction(e -> ctx.removePartyMember(idx));
            HBox row = new HBox(10, nick, xy, on, del);
            row.setAlignment(Pos.CENTER_LEFT);
            memberList.getChildren().add(row);
        }
    }

    private static TpConfig tpWith(TpConfig t, List<PartyMember> members) {
        return new TpConfig(t.enabled(), t.tpBarKey(), t.tpSlotKey(), t.returnToMainBar(), t.cooldownMs(),
                t.triggerWords(), t.chatRegion(), members);
    }

    private static Profile withTp(Profile p, TpConfig tp) {
        return new Profile(p.mainSkillBar(), p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(), p.critGuardEnabled(),
                p.critThreshold(), p.critAction(), p.farm(), tp);
    }

    private void commitTp() {
        if (refreshing) return;
        Profile p = ctx.profile();
        TpConfig t = p.tp();
        List<String> words = new ArrayList<>();
        for (String w : tpWords.getText().split(",")) {
            if (!w.isBlank()) words.add(w.trim());
        }
        push(withTp(p, new TpConfig(tpEnabled.isSelected(),
                tpBar.getValue() != null ? tpBar.getValue() : t.tpBarKey(),
                tpSlot.getValue() != null ? "DIGIT_" + tpSlot.getValue() : t.tpSlotKey(),
                tpReturn.isSelected(), (long) parseD(tpCooldown.getText(), t.cooldownMs()),
                words, t.chatRegion(), t.members())));
    }

    // ---- Farm ---------------------------------------------------------------------------------

    private Node buildFarmView() {
        mainBar.getItems().setAll(BAR_KEYS);
        mainBar.setOnAction(e -> commit());
        farmEnabled.setOnAction(e -> commit());
        zEnabled.setOnAction(e -> commit());
        requireMatch.setOnAction(e -> commit());
        novaSwBox.setOnAction(e -> commit());
        numberCommit(zSpeed, v -> commit());
        numberCommit(skillSpeed, v -> commit());
        zSpeed.setPrefColumnCount(6);
        skillSpeed.setPrefColumnCount(6);

        Label t1 = new Label("Farm");
        t1.getStyleClass().add("km-card-title");
        HBox r1 = new HBox(10, farmEnabled, zEnabled, new Label("Z Hızı (ms)"), zSpeed);
        HBox r2 = new HBox(10, new Label("Skill Hızı (ms)"), skillSpeed, new Label("Ana Skill Bar"), mainBar);
        r1.setAlignment(Pos.CENTER_LEFT);
        r2.setAlignment(Pos.CENTER_LEFT);
        VBox general = new VBox(10, t1, r1, r2);
        general.getStyleClass().add("km-card");

        Label t2 = new Label("Hedef Canavarlar (Multi-Mob)");
        t2.getStyleClass().add("km-card-title");
        Button addMob = new Button("+ Canavar İsmi Seç (Ekrandan)");
        addMob.getStyleClass().addAll("km-pill", "km-pill-tonal");
        addMob.setOnAction(e -> {
            if (onPickMob != null) onPickMob.run();
        });
        VBox mobs = new VBox(10, t2, requireMatch, addMob, mobList);
        mobs.getStyleClass().add("km-card");

        Label t3 = new Label("Skill Kombo Sırası");
        t3.getStyleClass().add("km-card-title");
        Button addSkill = new Button("+ Skill Ekle");
        addSkill.getStyleClass().addAll("km-pill", "km-pill-tonal");
        addSkill.setOnAction(e -> {
            skillModel.add(new SkillSlot("Yeni Skill", mainBar.getValue() != null ? mainBar.getValue() : "F1",
                    "DIGIT_1", 1000, true));
            rebuildSkillRows();
            commit();
        });
        Button addNova = new Button("+ Nova Noktası Seç (Ekrandan)");
        addNova.getStyleClass().addAll("km-pill", "km-pill-tonal");
        addNova.setOnAction(e -> {
            if (onPickNovaPoint != null) onPickNovaPoint.run();
        });
        VBox combo = new VBox(10, t3, skillRows, addSkill, novaSwBox, addNova, novaChips);
        combo.getStyleClass().add("km-card");
        return new VBox(12, general, mobs, combo);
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
            up.setOnAction(e -> {
                java.util.Collections.swap(skillModel, idx, idx - 1);
                rebuildSkillRows();
                commit();
            });
            down.setOnAction(e -> {
                java.util.Collections.swap(skillModel, idx, idx + 1);
                rebuildSkillRows();
                commit();
            });
            TextField name = new TextField(s.name());
            name.setPrefColumnCount(10);
            ComboBox<String> bar = combo(BAR_KEYS);
            bar.setValue(s.barKey());
            ComboBox<String> slot = combo(SLOTS);
            slot.setValue(s.slotKey().startsWith("DIGIT_") ? s.slotKey().substring(6) : s.slotKey());
            TextField cd = new TextField(Long.toString(s.cooldownMs()));
            cd.setPrefColumnCount(6);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(s.enabled());
            CheckBox area = new CheckBox("Alan");
            area.setSelected(s.areaSkill());
            Button del = new Button("Sil");
            del.getStyleClass().add("km-danger-text");
            Runnable update = () -> {
                if (refreshing) return;
                SkillSlot cur = skillModel.get(idx);
                skillModel.set(idx, new SkillSlot(name.getText().isBlank() ? cur.name() : name.getText().trim(),
                        bar.getValue() != null ? bar.getValue() : cur.barKey(),
                        slot.getValue() != null ? "DIGIT_" + slot.getValue() : cur.slotKey(),
                        (long) parseD(cd.getText(), cur.cooldownMs()), on.isSelected(),
                        area.isSelected()));
                commit();
            };
            name.setOnAction(e -> update.run());
            name.focusedProperty().addListener((o, a, f) -> {
                if (!f) update.run();
            });
            bar.setOnAction(e -> update.run());
            slot.setOnAction(e -> update.run());
            numberCommit(cd, v -> update.run());
            on.setOnAction(e -> update.run());
            area.setOnAction(e -> update.run());
            del.setOnAction(e -> {
                skillModel.remove(idx);
                rebuildSkillRows();
                commit();
            });
            HBox row = new HBox(8, up, down, name, bar, slot, new Label("Bekleme ms"), cd, on, area, del);
            row.setAlignment(Pos.CENTER_LEFT);
            skillRows.getChildren().add(row);
        }
    }

    private void rebuildNovaChips(List<ProfileConfig.Point2D> points) {
        novaChips.getChildren().clear();
        for (int i = 0; i < points.size(); i++) {
            final int idx = i;
            ProfileConfig.Point2D pt = points.get(i);
            Label lbl = new Label("(" + pt.x() + ", " + pt.y() + ")");
            Button del = new Button("×");
            del.getStyleClass().add("km-danger-text");
            del.setOnAction(e -> ctx.removeNovaPoint(idx));
            HBox chip = new HBox(4, lbl, del);
            chip.setAlignment(Pos.CENTER_LEFT);
            novaChips.getChildren().add(chip);
        }
    }

    private void rebuildMobList(List<MobTarget> mobs) {
        mobList.getChildren().clear();
        if (mobs.isEmpty()) {
            Label none = new Label("Henüz canavar seçilmedi");
            none.getStyleClass().add("km-muted");
            mobList.getChildren().add(none);
        }
        for (MobTarget m : mobs) {
            ImageView iv = new ImageView(loadThumb(m.templateName()));
            iv.setFitHeight(28);
            iv.setPreserveRatio(true);
            Label name = new Label(m.name());
            name.setMinWidth(120);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(m.enabled());
            on.setOnAction(e -> {
                if (refreshing) return;
                Profile p = ctx.profile();
                FarmConfig f = p.farm();
                List<MobTarget> list = new ArrayList<>();
                for (MobTarget x : f.mobs()) {
                    list.add(x.templateName().equals(m.templateName())
                            ? new MobTarget(x.name(), x.templateName(), on.isSelected()) : x);
                }
                push(new Profile(p.mainSkillBar(), p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(),
                        p.critGuardEnabled(), p.critThreshold(), p.critAction(),
                        new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                                f.requireTargetMatch(), f.targetRegion(), f.skills(), list,
                                f.novaPoints(), f.novaSwCancel()), p.tp()));
            });
            Button del = new Button("Sil");
            del.getStyleClass().add("km-danger-text");
            del.setOnAction(e -> ctx.removeMob(m.templateName()));
            HBox row = new HBox(10, iv, name, on, del);
            row.setAlignment(Pos.CENTER_LEFT);
            mobList.getChildren().add(row);
        }
    }

    // ---- profile <-> controls -----------------------------------------------------------------

    private void refreshFromProfile(Profile p) {
        refreshing = true;
        try {
            hpCard.show(p.hpPot(), p.hpBar());
            mpCard.show(p.mpPot(), p.mpBar());
            critThreshold.setText(Long.toString(Math.round(p.critThreshold() * 100)));
            critBox.setSelected(p.critGuardEnabled());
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
            TpConfig t = p.tp();
            tpEnabled.setSelected(t.enabled());
            tpBar.setValue(t.tpBarKey());
            tpSlot.setValue(t.tpSlotKey().startsWith("DIGIT_") ? t.tpSlotKey().substring(6) : t.tpSlotKey());
            tpCooldown.setText(Long.toString(t.cooldownMs()));
            tpReturn.setSelected(t.returnToMainBar());
            tpWords.setText(String.join(", ", t.triggerWords()));
            ProfileConfig.Rect cr = t.chatRegion();
            chatCoords.setText(cr == null ? "(seçilmedi)"
                    : "(" + cr.x() + "," + cr.y() + " " + cr.width() + "×" + cr.height() + ")");
            rebuildMemberList(t.members());
            updateDots();
        } finally {
            refreshing = false;
        }
    }

    /** Kontrollerden profil oluştur ve kaydet. */
    private void commit() {
        if (refreshing) return;
        Profile p = ctx.profile();
        FarmConfig f = p.farm();
        FarmConfig nf = new FarmConfig(farmEnabled.isSelected(), zEnabled.isSelected(),
                (long) parseD(zSpeed.getText(), f.zSpeedMs()), (long) parseD(skillSpeed.getText(), f.skillSpeedMs()),
                requireMatch.isSelected(), f.targetRegion(), new ArrayList<>(skillModel), f.mobs(),
                f.novaPoints(), novaSwBox.isSelected());
        push(new Profile(mainBar.getValue() != null ? mainBar.getValue() : p.mainSkillBar(), p.hpBar(), p.mpBar(),
                hpCard.read(p.hpPot()), mpCard.read(p.mpPot()), critBox.isSelected(),
                Math.max(0, Math.min(1, parseD(critThreshold.getText(), p.critThreshold() * 100) / 100.0)),
                p.critAction(), nf, p.tp()));
    }

    private void push(Profile updated) {
        committing = true;
        try {
            ctx.updateProfile(updated);
        } finally {
            committing = false;
        }
        updateDots();
    }

    private void updateDots() {
        updateBanner();
        Profile p = ctx.profile();
        farmDot.setVisible(running && p.farm().enabled());
        potDot.setVisible(running && (p.hpPot().enabled() || p.mpPot().enabled()));
        tpDot.setVisible(running && p.tp() != null && p.tp().enabled());
    }

    /** Shows blocking setup problems (red) and hints (amber) while the bot is stopped. */
    private void updateBanner() {
        banner.getChildren().clear();
        if (!running) {
            for (String issue : ctx.preflightIssues()) banner.getChildren().add(bannerLine("✕  " + issue, "km-banner-error"));
            for (String w : ctx.preflightWarnings()) banner.getChildren().add(bannerLine("!  " + w, "km-banner-warn"));
        }
        boolean show = !banner.getChildren().isEmpty();
        banner.setVisible(show);
        banner.setManaged(show);
    }

    private static Label bannerLine(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().add(style);
        return l;
    }

    // ---- helpers ------------------------------------------------------------------------------

    private static ComboBox<String> combo(List<String> items) {
        ComboBox<String> c = new ComboBox<>();
        c.getItems().setAll(items);
        return c;
    }

    private static double parseD(String s, double fallback) {
        try {
            return Double.parseDouble(s.trim());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static void numberCommit(TextField f, LongConsumer then) {
        f.setOnAction(e -> then.accept(0));
        f.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) then.accept(0);
        });
    }

    private static Image loadThumb(String templateName) {
        try {
            Path png = FrameSaver.pathFor(templateName);
            if (Files.exists(png)) return new Image(png.toUri().toString());
        } catch (Exception ignored) {
            // no thumbnail
        }
        return null;
    }

    // ---- status -------------------------------------------------------------------------------

    private void setRunning(boolean on) {
        running = on;
        startButton.setText(on ? "■ DURDUR" : "▶ BAŞLAT");
        startButton.getStyleClass().remove("km-pill-stop");
        if (on) startButton.getStyleClass().add("km-pill-stop");
        pauseButton.setDisable(!on);
        if (!on) {
            pendingSnapshot.set(null);
            paused = false;
            pauseButton.setText("Duraklat (F12)");
            hpBar.setProgress(0);
            mpBar.setProgress(0);
            hpLabel.setText("--%");
            mpLabel.setText("--%");
            queueLabel.setText("Kuyruk: 0");
            statusLabel.setText("Durduruldu");
            setStateChip(null);
        }
        updateDots();
    }

    private void setHudVisible(boolean on) {
        if (on) {
            if (hudStage == null) {
                hudLabel.getStyleClass().add("km-hud-label");
                HBox box = new HBox(hudLabel);
                box.getStyleClass().add("km-hud");
                Scene scene = new Scene(box);
                scene.getStylesheets().addAll(root.getStylesheets());
                if (root.getScene() != null) scene.getStylesheets().addAll(root.getScene().getStylesheets());
                hudStage = new Stage(StageStyle.UNDECORATED);
                hudStage.setAlwaysOnTop(true);
                hudStage.setScene(scene);
                box.setOnMousePressed(e -> {
                    dragX = e.getScreenX() - hudStage.getX();
                    dragY = e.getScreenY() - hudStage.getY();
                });
                box.setOnMouseDragged(e -> {
                    hudStage.setX(e.getScreenX() - dragX);
                    hudStage.setY(e.getScreenY() - dragY);
                });
            }
            hudStage.show();
        } else if (hudStage != null) {
            hudStage.hide();
        }
    }

    public void updateStatus(Snapshot snapshot) {
        // Coalesce rapid updates: only the latest snapshot is rendered.
        if (pendingSnapshot.getAndSet(snapshot) == null) {
            Platform.runLater(this::renderStatus);
        }
    }

    private void renderStatus() {
        Snapshot s = pendingSnapshot.getAndSet(null);
        if (s == null || !running) return;
        double hp = s.bar("hp").orElse(0), mp = s.bar("mp").orElse(0);
        String hpText = s.bar("hp").isPresent() ? Math.round(hp * 100) + "%" : "--%";
        String mpText = s.bar("mp").isPresent() ? Math.round(mp * 100) + "%" : "--%";
        hpBar.setProgress(hp);
        mpBar.setProgress(mp);
        hpLabel.setText(hpText);
        mpLabel.setText(mpText);
        paused = s.state() == FSMState.PAUSED;
        pauseButton.setText(paused ? "Devam" : "Duraklat (F12)");
        queueLabel.setText("Kuyruk: " + s.queuedActions());
        statusLabel.setText("Çerçeve " + s.frameIndex());
        setStateChip(s.state());
        hudLabel.setText(stateText(s.state()) + " | HP " + hpText + " | MP " + mpText + " | F12");
    }

    private void setStateChip(FSMState state) {
        stateChip.getStyleClass().removeAll("km-chip-idle", "km-chip-run", "km-chip-act", "km-chip-pause");
        stateChip.setText(stateText(state));
        stateChip.getStyleClass().add(state == null || state == FSMState.IDLE ? "km-chip-idle"
                : state == FSMState.PAUSED ? "km-chip-pause"
                : state == FSMState.ACTING ? "km-chip-act" : "km-chip-run");
    }

    private static String stateText(FSMState state) {
        if (state == null) return "HAZIR";
        return switch (state) {
            case IDLE -> "HAZIR";
            case MONITORING -> "İZLİYOR";
            case ACTING -> "EYLEMDE";
            case PAUSED -> "DURAKLATILDI";
        };
    }

    // ---- wiring -------------------------------------------------------------------------------

    /** Start hook; return {@code false} to keep the bot stopped (e.g. failed pre-flight check). */
    public void setOnStart(java.util.function.BooleanSupplier onStart) {
        this.onStart = onStart;
    }

    public void setOnStop(Runnable onStop) {
        this.onStop = onStop;
    }

    public void setOnToggleRegions(Consumer<Boolean> onToggleRegions) {
        this.onToggleRegions = onToggleRegions;
    }

    public void setOnPause(Runnable onPause) {
        this.onPause = onPause;
    }

    public void setOnResume(Runnable onResume) {
        this.onResume = onResume;
    }

    public void setOnPickBar(Consumer<String> onPickBar) {
        this.onPickBar = onPickBar;
    }

    public void setOnPickMob(Runnable onPickMob) {
        this.onPickMob = onPickMob;
    }

    public void setOnPickNovaPoint(Runnable onPickNovaPoint) {
        this.onPickNovaPoint = onPickNovaPoint;
    }

    public void setOnPickChatRegion(Runnable onPickChatRegion) {
        this.onPickChatRegion = onPickChatRegion;
    }

    public void setOnPickPartySlot(Consumer<String> onPickPartySlot) {
        this.onPickPartySlot = onPickPartySlot;
    }

    public BorderPane getRoot() {
        return root;
    }
}
