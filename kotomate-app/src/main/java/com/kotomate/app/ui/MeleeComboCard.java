package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.core.config.ProfileConfig.ArcherConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.BuffConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.WarriorConfig;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.kotomate.app.ui.UiKit.*;

/**
 * Farm page card of one melee class on the shared engine (Asas, Warrior, Archer): Z / R / timing, target search,
 * defence, farm centre, skill bar icon reading and the cooldown priority skill list. The Warrior card adds R count /
 * R gap / R while idle and the timed buff list, and hides the Asas "R after skill" box. The Archer card has Z, Atak
 * hızı, Tuş arası and the W+S animation cancel instead of the R settings.
 */
final class MeleeComboCard {
    private final AppContext ctx;
    private final AppContext.Melee cls;
    private final boolean warrior;
    private final boolean asas;
    private final Function<Profile, AsasConfig> get;
    private final BiFunction<Profile, AsasConfig, Profile> set;
    private final Consumer<Profile> push;
    private final Runnable commit;
    private final BooleanSupplier refreshing;
    private final Supplier<String> mainBar;
    private final Supplier<List<SkillSlot>> defaultSkills;

    private final VBox rows = new VBox(6);
    private final List<SkillSlot> model = new ArrayList<>();
    private final CheckBox z = new CheckBox("Skillden önce Z");
    private final CheckBox r = new CheckBox("Skillden sonra R");
    private final TextField gap = new TextField();
    private final TextField wait = new TextField();
    private final TextField search = new TextField();
    private final CheckBox defend = new CheckBox("Canım azalırken saldırana karşılık ver");
    private final TextField defendMs = new TextField();
    private final TextField leash = new TextField();
    private final Label center = new Label();
    private final CheckBox read = new CheckBox("Cooldown'u skill barından oku");
    private final ComboBox<String> readBar = combo(BAR_KEYS);
    private final TextField threshold = new TextField();
    private final CheckBox barOnChange = new CheckBox("F tuşuna sadece bar değişince bas");
    private final Label barState = new Label();
    private final Label live = muted("");
    // Asas only: MRX rhythm
    private final CheckBox mrx = new CheckBox("Ritim: MRX");
    private final TextField attackMs = new TextField();
    private final TextField mrxGap = new TextField();
    private final CheckBox rSpam = new CheckBox("Arada R spam");
    private final TextField rRepeat = new TextField();
    private final List<Node> mrxOnly = new ArrayList<>();
    // Archer only: W+S animation cancel
    private final CheckBox wsCancel = new CheckBox("Animasyon iptali (W+S)");
    private final TextField wsDelay = new TextField();
    private final TextField wsHold = new TextField();
    private final TextField wsGap = new TextField();
    private final List<Node> oldTurnOnly = new ArrayList<>();
    // Warrior only
    private final TextField rCount = new TextField();
    private final TextField rGap = new TextField();
    private final CheckBox rIdle = new CheckBox("Hazır skill yokken R vur");
    private final CheckBox minorLink = new CheckBox("Minör ile birlikte başlat/durdur");
    private final VBox buffRows = new VBox(6);
    private final List<SkillSlot> buffModel = new ArrayList<>();
    private final List<String> groupModel = new ArrayList<>();
    private final TextField buffThreshold = new TextField();
    private final Label buffState = muted("");
    private final TextField toggleKey = new TextField();
    private final BiConsumer<String, Consumer<PointPick>> pickPoint;
    private static final String MODE_SPAM = "Tek skill spam (ADSE tarzı)";
    private static final String MODE_LIST = "Öncelik listesi";
    private static final String MODE_CANCEL = "Animasyon iptal (3R)";
    private static final String MODE_ORDER = "Sıralı kombo (1-2-3)";
    private final ComboBox<String> mode = combo(List.of(MODE_ORDER, MODE_SPAM, MODE_CANCEL, MODE_LIST));
    private final VBox orderRows = new VBox(6);
    private final List<SkillSlot> orderModel = new ArrayList<>();
    private final CheckBox orderSkip = new CheckBox("Hazır değilse atla");
    private final CheckBox orderRWait = new CheckBox("Beklerken R vur");
    private final TextField orderRMs = new TextField();
    private final List<Node> orderOnly = new ArrayList<>();
    /** Shown in the order and the animation-cancel mode (R right after the skill). */
    private final List<Node> rAfterModes = new ArrayList<>();
    private final TextField cancelDelay = new TextField();
    private final TextField cancelR = new TextField();
    private final TextField cancelRGap = new TextField();
    private final TextField cancelCycle = new TextField();
    private final CheckBox cancelRWait = new CheckBox("Beklerken R vur");
    private final List<Node> cancelOnly = new ArrayList<>();
    /** Shown in the spam and the animation-cancel mode (one attack skill). */
    private final List<Node> attackModes = new ArrayList<>();
    /** Shown in the list and the animation-cancel mode (skill bar icon reading). */
    private final List<Node> readModes = new ArrayList<>();
    private final ComboBox<String> attackBar = combo(BAR_KEYS);
    private final ComboBox<String> attackSlot = combo(SLOTS);
    private final TextField spamSkill = new TextField();
    private final TextField spamR = new TextField();
    private final TextField spamZ = new TextField();
    private final VBox seqRows = new VBox(6);
    private final List<SkillSlot> seqModel = new ArrayList<>();
    private final TextField seqGap = new TextField();
    private final TextField seqKey = new TextField();
    private final TextField seqEvery = new TextField();
    private final Label seqState = muted("");
    private final List<Node> spamOnly = new ArrayList<>();
    private final List<Node> listOnly = new ArrayList<>();
    private final Node node;

    MeleeComboCard(AppContext ctx, String titleText, String helpText, AppContext.Melee cls,
                   Function<Profile, AsasConfig> get, BiFunction<Profile, AsasConfig, Profile> set,
                   Consumer<Profile> push, Runnable commit, BooleanSupplier refreshing, Supplier<String> mainBar,
                   Supplier<List<SkillSlot>> defaultSkills, Supplier<BuffConfig> defaultBuffs,
                   Supplier<List<SkillSlot>> defaultSequence,
                   Runnable onPickCoordRegion, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        this.ctx = ctx;
        this.cls = cls;
        this.warrior = cls == AppContext.Melee.WARRIOR;
        this.asas = cls == AppContext.Melee.ASAS;
        this.get = get;
        this.set = set;
        this.push = push;
        this.commit = commit;
        this.refreshing = refreshing;
        this.mainBar = mainBar;
        this.defaultSkills = defaultSkills;
        this.pickPoint = pickPoint;

        z.setOnAction(e -> commit.run());
        r.setOnAction(e -> commit.run());
        onCommit(gap, commit);
        onCommit(wait, commit);
        onCommit(search, commit);
        defend.setOnAction(e -> commit.run());
        onCommit(defendMs, commit);
        defendMs.setPrefColumnCount(5);
        onCommit(leash, commit);
        leash.setPrefColumnCount(4);
        Button setCenter = tonal("Merkez Belirle (şu anki yer)", () -> {
            var here = ctx.readPlayerCoord();
            if (here.isEmpty()) {
                String why = ctx.coordProblem();
                center.setText(why != null ? why : "Koordinat okunamadı, tekrar dene");
                return;
            }
            Profile p = ctx.profile();
            push.accept(set.apply(p, get.apply(p).withCenter(new Point2D(here.get().x(), here.get().y()))));
        });
        Button clearCenter = danger("Merkezi Sil", () -> {
            Profile p = ctx.profile();
            push.accept(set.apply(p, get.apply(p).withCenter(null)));
        });
        search.setPrefColumnCount(5);
        gap.setPrefColumnCount(5);
        wait.setPrefColumnCount(5);
        Button addSkill = tonal("+ Skill Ekle", () -> {
            model.add(new SkillSlot("Yeni Skill", mainBar.get(), "DIGIT_1", warrior ? 3_100 : 5000, true));
            rebuildRows();
            commit.run();
        });
        Button reset = tonal("Varsayılan Skiller", () -> {
            model.clear();
            model.addAll(defaultSkills.get());
            rebuildRows();
            commit.run();
        });
        read.setOnAction(e -> commit.run());
        readBar.setOnAction(e -> commit.run());
        barOnChange.setOnAction(e -> commit.run());
        onCommit(threshold, commit);
        threshold.setPrefColumnCount(4);
        Button pickSlot1 = tonal("Bar 1. Slotu Seç", () -> pickPoint.accept("Skill Barında 1. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(1, pick.screen());
                    javafx.application.Platform.runLater(() -> barState.setText(msg));
                })));
        Button pickSlot2 = tonal("Bar 2. Slotu Seç", () -> pickPoint.accept("Skill Barında 2. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(2, pick.screen());
                    javafx.application.Platform.runLater(() -> barState.setText(msg));
                })));
        Button learnIcons = tonal("Hazır İkonları Öğren", () -> {
            barState.setText("Öğreniliyor...");
            Thread.ofVirtual().start(() -> {
                int n = ctx.learnAsasSlots();
                String page = warrior ? "" : " (" + valueOr(readBar, "F1") + ")";
                String msg = n == -1 ? "Önce 1. ve 2. slotu seç"
                        : n == -2 ? "Ekran yakalanamadı"
                        : n == 0 ? "Hiç slot öğrenilemedi (slotlar ekranın dışında mı?)"
                        : n + " slot öğrenildi" + page;
                javafx.application.Platform.runLater(() -> barState.setText(msg));
            });
        });
        Label readHelp = muted("Bekleme süresini saatle tahmin etmek yerine skill ikonuna bakar. 1) Skill barında "
                + "1. ve 2. slotun ortasını seç (yatay ya da dikey bar olur). 2) Bütün skiller hazırken (ikonlar "
                + "parlak) \"Hazır İkonları Öğren\"e bas. Basılan ama ikonu kararmayan skill tekrar basılır, kararmış "
                + "olan beklenir. Canlı değerlerde hazır skiller eşiğin üstünde, beklemedekiler altında olmalı. "
                + (warrior ? "Sadece \"Okunacak bar\"daki skiller okunur, diğerleri süreyle devam eder."
                : "Her F sayfası ayrı öğrenilir: oyunda o sayfayı aç, \"Okunacak bar\"da aynı sayfayı seç, "
                + "\"Hazır İkonları Öğren\"e bas (F1, F2, F3 için ayrı ayrı). Ekranda hangi sayfa açıksa onun "
                + "skilleri okunur, diğerleri süreyle devam eder."));
        readHelp.setWrapText(true);
        live.setWrapText(true);
        VBox readBox = new VBox(6, row(10, read, new Label("Okunacak bar"), readBar, new Label("Eşik"),
                threshold, barOnChange),
                row(10, pickSlot1, pickSlot2, learnIcons), barState, live, readHelp);
        Label help = muted(helpText);
        help.setWrapText(true);

        List<Node> parts = new ArrayList<>();
        parts.add(title(titleText));
        parts.add(help);
        minorLink.setOnAction(e -> {
            if (refreshing.getAsBoolean()) return;
            Profile p = ctx.profile();
            push.accept(p.withSupply(p.supply().withMinorWithFarm(minorLink.isSelected())));
        });
        parts.add(row(10, minorLink, muted("(Farm Aktif açılınca Minör pot da açılır, kapanınca kapanır)")));
        if (warrior) {
            onCommit(rCount, commit);
            onCommit(rGap, commit);
            rIdle.setOnAction(e -> commit.run());
            rCount.setPrefColumnCount(3);
            rGap.setPrefColumnCount(5);
            mode.setOnAction(e -> {
                applyMode();
                commit.run();
            });
            attackBar.setOnAction(e -> commit.run());
            attackSlot.setOnAction(e -> commit.run());
            for (TextField t : List.of(spamSkill, spamR, spamZ)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            onCommit(toggleKey, commit);
            toggleKey.setPrefColumnCount(6);
            parts.add(row(10, new Label("Mod"), mode, new Label("Başlat/Durdur kısayolu"), toggleKey,
                    muted("(ör. X1 / X2 = mouse yan tuşları, F9, Alt+9; boş: sadece Alt+2)")));
            Label spamHelp = muted("Tek skill spam: seçilen atak skilline ve R'ye kendi hızlarında sürekli basar "
                    + "(ADSE: skill 1-10 ms, R 10-30 ms). Bar değişirse (pot vb.) atak barına geri döner.");
            spamHelp.setWrapText(true);
            Node attackRow = row(10, new Label("Atak skili"), attackBar, attackSlot);
            Node spamRow = row(10, new Label("Skill basma ms"), spamSkill, new Label("R basma ms"), spamR);
            Node zRow = row(10, z, new Label("Z basma ms"), spamZ, muted("(\"Skillden önce Z\" açıkken)"));
            for (TextField t : List.of(cancelDelay, cancelR, cancelRGap, cancelCycle)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            cancelRWait.setOnAction(e -> commit.run());
            Label cancelHelp = muted("Animasyon iptal: skill basılır, \"Skill→R gecikmesi\" sonra R basılır ve "
                    + "skill animasyonu kesilir (R sayısı 1 = 3R, 2 = 3RR). Sonra skill tekrar hazır olana kadar "
                    + "beklenir: skill barı okunuyorsa (aşağıda bar seçili, ikonlar öğrenilmiş, atak skili okunan "
                    + "barda) ikon parlayınca, değilse \"Tur süresi\" dolunca.");
            cancelHelp.setWrapText(true);
            Node cancelRow = row(10, new Label("Skill→R gecikmesi ms"), cancelDelay, muted("(0-500)"),
                    new Label("R sayısı"), cancelR, new Label("R arası ms"), cancelRGap);
            Node cancelRow2 = row(10, new Label("Tur süresi ms"), cancelCycle,
                    muted("(ikon okunmazsa; en az 200)"), cancelRWait);
            orderSkip.setOnAction(e -> commit.run());
            orderRWait.setOnAction(e -> commit.run());
            onCommit(orderRMs, commit);
            orderRMs.setPrefColumnCount(5);
            Label orderHelp = muted("Sıralı kombo: listedeki aktif skiller sırayla basılır (1, 2, 3, sonra yine 1). "
                    + "Her skill cooldown'u bitince basılır: skill barı okunuyorsa (aşağıda \"Cooldown'u skill "
                    + "barından oku\" açık, slotlar seçili, ikonlar öğrenilmiş, skiller okunan barda) ikon parlayınca, "
                    + "değilse kendi \"CD ms\" süresi dolunca. Skillden sonra \"Skill→R gecikmesi\" kadar beklenip R "
                    + "basılır. Sıradaki skill hazır değilse beklenir (beklerken R vurur); \"Hazır değilse atla\" "
                    + "açıksa sıradaki hazır skile geçilir. Basılıp ikonu kararmayan skill bir kez daha basılır.");
            orderHelp.setWrapText(true);
            Button addOrder = tonal("+ Skill Ekle", () -> {
                orderModel.add(new SkillSlot((orderModel.size() + 1) + ". skill", mainBar.get(), "DIGIT_1",
                        com.kotomate.core.config.ProfileConfig.OrderCombo.DEFAULT_CD_MS, true));
                rebuildOrderRows();
                commit.run();
            });
            Button resetOrder = tonal("Varsayılan (F1 1-2-3)", () -> {
                orderModel.clear();
                orderModel.addAll(com.kotomate.core.config.ProfileConfig.OrderCombo.DEFAULT.skills());
                rebuildOrderRows();
                commit.run();
            });
            Node orderRow = row(10, orderSkip, orderRWait, new Label("R aralığı ms"), orderRMs,
                    muted("(beklerken)"));
            Node orderButtons = row(8, addOrder, resetOrder);
            spamOnly.addAll(List.of(spamHelp, spamRow));
            cancelOnly.addAll(List.of(cancelHelp, cancelRow2));
            orderOnly.addAll(List.of(orderHelp, orderRows, orderButtons, orderRow));
            rAfterModes.add(cancelRow);
            attackModes.add(attackRow);
            parts.addAll(List.of(orderHelp, spamHelp, cancelHelp, orderRows, orderButtons, attackRow, spamRow,
                    cancelRow, orderRow, cancelRow2, zRow));
            Node timing = row(10, new Label("Tuş arası ms"), gap, new Label("Skiller arası ms"), wait,
                    muted("(en az " + WarriorConfig.MIN_SKILL_WAIT_MS + ")"));
            Node rRow = row(10, new Label("Skill sonrası R sayısı"), rCount, muted("(0-" + WarriorConfig.MAX_R + ")"),
                    new Label("R arası ms"), rGap, rIdle);
            listOnly.addAll(List.of(timing, rRow));
            parts.addAll(List.of(timing, rRow));
        } else if (cls == AppContext.Melee.ARCHER) {
            z.setText("Z bas");
            wsCancel.setOnAction(e -> commit.run());
            for (TextField t : List.of(attackMs, mrxGap, wsDelay, wsHold, wsGap)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            Label archerHelp = muted("Okçu turu: Z, skill (aralarında \"Tuş arası\"), sonra \"Skill→W+S gecikmesi\" "
                    + "kadar beklenip W ve S aynı süre basılı tutulur: karakter ileri-geri gidip yerinde kalır, "
                    + "animasyon kesilir, ok yine gider. Bir sonraki tur skillden \"Atak hızı\" sonra. Ok çıkmıyorsa "
                    + "gecikmeyi artır; karakter kayıyorsa W/S süresini kısalt.");
            archerHelp.setWrapText(true);
            parts.add(archerHelp);
            parts.add(row(10, z, new Label("Atak hızı ms"), attackMs, new Label("Tuş arası ms"), mrxGap));
            parts.add(row(10, wsCancel, new Label("Skill→W+S gecikmesi ms"), wsDelay,
                    new Label("W/S basılı tutma ms"), wsHold, new Label("W ile S arası ms"), wsGap));
        } else {
            mrx.setOnAction(e -> {
                applyMrx();
                commit.run();
            });
            rSpam.setOnAction(e -> commit.run());
            for (TextField t : List.of(attackMs, mrxGap, rRepeat)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            Label mrxHelp = muted("MRX ritmi: her tur Z, R, skill (aralarında \"Tuş arası\" kadar), sonra bir "
                    + "sonraki tura kadar \"Atak hızı\" beklenir. Asıl gecikme budur: skill sekiyorsa Atak hızını "
                    + "artır (ör. 680 → 720), sekmiyorsa 20-30 ms azaltarak en hızlı sekmeyen değeri bul. "
                    + "\"Sadece Seçili Canavarlara Saldır\" açıkken Z turda basılmaz.");
            mrxHelp.setWrapText(true);
            Node mrxRow = row(10, mrx, z, new Label("Atak hızı ms"), attackMs, new Label("Tuş arası ms"), mrxGap);
            Node mrxRow2 = row(10, rSpam, new Label("R aralığı ms"), rRepeat, muted("(beklerken R basar)"));
            Node oldRow = row(10, r, new Label("Tuş arası ms"), gap, new Label("Skill sonrası ms"), wait);
            mrxOnly.addAll(List.of(mrxHelp, mrxRow2));
            oldTurnOnly.add(oldRow);
            parts.addAll(List.of(mrxHelp, mrxRow, mrxRow2, oldRow));
        }
        parts.add(row(10, new Label("Hedef arama Z aralığı ms"), search,
                muted("(isim tutmazken Z ne sıklıkla basılsın; her Z karakteri o moba çevirir)")));
        parts.add(row(10, defend, new Label("Darbe sonrası ms"), defendMs,
                muted("(listede olmayan mob vuruyorsa Z ile seçer, ismi kaybolana / değişene kadar ona vurur; "
                        + "hedef alanı seçili değilse can bu süre düşmeyince bırakır)")));
        parts.add(row(10, tonal("Koordinat Alanı Seç", onPickCoordRegion), setCenter, clearCenter));
        parts.add(center);
        parts.add(row(10, new Label("Merkezden en fazla (birim)"), leash,
                muted("(savaş yokken bundan uzaktaysa merkeze yürüyerek döner; koşarken ~4 birim/sn)")));
        Node skillButtons = row(8, addSkill, reset);
        parts.add(readBox);
        parts.add(rows);
        parts.add(skillButtons);
        if (warrior) {
            listOnly.addAll(List.of(rows, skillButtons));
            readModes.add(readBox);
        }
        {
            Label detectHelp = muted("Buff algılama (ADSE gibi): \"Buff Alanı Seç\" ile ekranın buff ikonlarının "
                    + "çıktığı yeri seç (sol üst, sonra sağ alt köşe). Buff açıkken satırındaki \"İkonu Öğren\" ile "
                    + "ikonun ortasına tıkla. İkonu öğrenilmiş buff süreye bakılmadan, ikonu alanda yoksa basılır "
                    + "(1,5 sn'de bir en fazla). Aynı \"Grup\" yazılı bufflar (Frenzy / Outrage) tek sayılır: "
                    + "biri açıkken hiçbiri basılmaz. İkonu öğrenilmemiş buff süreyle devam eder. Örn. Wolf bitince Wolf basılır.");
            detectHelp.setWrapText(true);
            onCommit(buffThreshold, commit);
            buffThreshold.setPrefColumnCount(4);
            Button pickArea = tonal("Buff Alanı Seç", () -> pickPoint.accept("Buff alanının SOL ÜST köşesi",
                    a -> pickPoint.accept("Buff alanının SAĞ ALT köşesi", b -> Thread.ofVirtual().start(() -> {
                        String msg = ctx.setBuffArea(cls, a.screen(), b.screen());
                        javafx.application.Platform.runLater(() -> buffState.setText(msg));
                    }))));
            Button check = tonal("Kontrol Et", () -> Thread.ofVirtual().start(() -> {
                Map<String, Double> v = ctx.checkBuffs(cls);
                double th = parseD(buffThreshold.getText().replace(',', '.'), 0.8);
                StringBuilder sb = new StringBuilder(v.isEmpty() ? "Alan seçilmedi ya da ikon öğrenilmedi" : "Şimdi:");
                v.forEach((k, x) -> sb.append(' ').append(k).append('=')
                        .append(String.format(java.util.Locale.ROOT, "%.2f", x)).append(x >= th ? " açık" : " yok"));
                javafx.application.Platform.runLater(() -> buffState.setText(sb.toString()));
            }));
            buffState.setWrapText(true);
            Label buffHelp = muted("Buff: süre (sn) dolmadan ~0,5 sn önce tekrar basılır. Oyundaki buff süresini "
                    + "yaz (Berserker 20 sn, Wolf ...). Sadece \"Aktif\" olanlar basılır.");
            buffHelp.setWrapText(true);
            Button addBuff = tonal("+ Buff Ekle", () -> {
                buffModel.add(new SkillSlot("Yeni Buff", mainBar.get(), "DIGIT_1", 20_000, true));
                groupModel.add("");
                rebuildBuffRows();
                commit.run();
            });
            Button resetBuffs = tonal("Varsayılan Bufflar", () -> {
                buffModel.clear();
                BuffConfig d = defaultBuffs.get();
                buffModel.addAll(d.buffs());
                groupModel.clear();
                groupModel.addAll(d.detect().groups());
                rebuildBuffRows();
                commit.run();
            });
            parts.add(sectionLabel("Buff (ikon algılama / süreli tekrar)"));
            parts.add(buffHelp);
            parts.add(detectHelp);
            parts.add(row(10, pickArea, new Label("Eşik"), buffThreshold, check));
            parts.add(buffState);
            parts.add(buffRows);
            parts.add(row(8, addBuff, resetBuffs));
        }
        if (warrior) {
            for (TextField t : List.of(seqGap, seqKey, seqEvery)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            Label seqHelp = muted("Yere Vur: kısayola (ya da butona) basınca aşağıdaki tuşlar sırayla basılır, "
                    + "sonra atağa kendiliğinden devam edilir. Kısayol oyun açıkken de çalışır (ör. Alt+8). "
                    + "\"Her ... sn\" 0 değilse atak sırasında kendiliğinden de yapılır.");
            seqHelp.setWrapText(true);
            Button addSeq = tonal("+ Tuş Ekle", () -> {
                seqModel.add(new SkillSlot("Tuş", "F2", "DIGIT_0", 0, true));
                rebuildSeqRows();
                commit.run();
            });
            Button resetSeq = tonal("Varsayılan Dizi", () -> {
                seqModel.clear();
                seqModel.addAll(defaultSequence.get());
                rebuildSeqRows();
                commit.run();
            });
            Button fire = tonal("Yere Vur (şimdi)", () -> seqState.setText(ctx.requestYereVur()
                    ? "Sıradaki turda basılacak (oyun öne gelince)" : "Önce Farm Aktif + Warrior seçili olmalı"));
            parts.add(sectionLabel("Yere Vur dizisi"));
            parts.add(seqHelp);
            parts.add(row(10, new Label("Tuşlar arası ms"), seqGap, new Label("Kısayol"), seqKey,
                    new Label("Her ... sn"), seqEvery, muted("(0: kapalı)")));
            parts.add(seqRows);
            parts.add(row(8, addSeq, resetSeq, fire, seqState));
        }
        node = card(parts.toArray(Node[]::new));
    }

    Node node() {
        return node;
    }

    void showCoordNote(String msg) {
        center.setText(msg);
    }

    /** Live similarity of each skill bar slot to its learned ready icon (FX thread). */
    void showSlots(Map<String, Double> values, double th) {
        if (values == null || values.isEmpty()) {
            live.setText("");
            return;
        }
        StringBuilder sb = new StringBuilder("Canlı:");
        values.forEach((k, v) -> sb.append(' ').append(slotLabel(k)).append('=')
                .append(String.format(java.util.Locale.ROOT, "%.2f", v)).append(v >= th ? "✓" : ""));
        live.setText(sb.toString());
    }

    void setVisible(boolean v) {
        node.setVisible(v);
        node.setManaged(v);
    }

    /** The shared "start / stop the minor potion with the farm" option (inside the page's refresh). */
    void showMinorLink(boolean on) {
        minorLink.setSelected(on);
    }

    /** Copies the class' settings into the controls (inside the page's refresh). */
    void show(AsasConfig a) {
        model.clear();
        model.addAll(a.skills());
        z.setSelected(a.zBeforeSkill());
        r.setSelected(a.rAfterSkill());
        gap.setText(Long.toString(a.keyGapMs()));
        wait.setText(Long.toString(a.skillWaitMs()));
        search.setText(Long.toString(a.searchZMs()));
        defend.setSelected(a.defendWhenHit());
        defendMs.setText(Long.toString(a.defendMs()));
        leash.setText(Integer.toString(a.leashRadius()));
        Point2D c = a.center();
        center.setText(c == null ? "Merkez yok (geri dönme kapalı)" : "Merkez: " + c.x() + ", " + c.y());
        read.setSelected(a.readCooldown());
        readBar.setValue(a.readBar());
        threshold.setText(String.format(java.util.Locale.ROOT, "%.2f", a.readyThreshold()));
        barOnChange.setSelected(a.barKeyOnChange());
        mrx.setSelected(a.mrx());
        attackMs.setText(Long.toString(a.attackMs()));
        mrxGap.setText(Long.toString(a.mrxGapMs()));
        rSpam.setSelected(a.rSpam());
        rRepeat.setText(Long.toString(a.rRepeatMs()));
        applyMrx();
        rebuildRows();
    }

    /** Asas: the MRX fields while MRX is on, the old turn's R / key gap / skill wait while it is off. */
    private void applyMrx() {
        boolean on = mrx.isSelected();
        show(mrxOnly, on);
        show(oldTurnOnly, !on);
    }

    /** Bar calibration line; {@code learned} only counts when this card's class is the picked one. */
    void showBarState(AsasConfig a, int learned) {
        barState.setText(!a.barCalibrated() ? "Skill barı seçilmedi"
                : "Bar: 1. slot " + a.barSlot1().x() + ", " + a.barSlot1().y() + " · aralık "
                + (a.slotStep().x() != 0 ? a.slotStep().x() + " px yatay" : a.slotStep().y() + " px dikey")
                + " · " + (warrior ? (learned == 0 ? "ikonlar öğrenilmedi" : learned + " ikon öğrenildi")
                : (ctx.learnedPages().isEmpty() ? "ikonlar öğrenilmedi" : "öğrenilen: " + ctx.learnedPages())));
    }

    private void applyMode() {
        boolean spam = MODE_SPAM.equals(mode.getValue());
        boolean cancel = MODE_CANCEL.equals(mode.getValue());
        boolean order = MODE_ORDER.equals(mode.getValue());
        boolean list = !spam && !cancel && !order;
        show(spamOnly, spam);
        show(cancelOnly, cancel);
        show(orderOnly, order);
        show(rAfterModes, cancel || order);
        show(listOnly, list);
        show(attackModes, spam || cancel);
        show(readModes, list || cancel || order);
    }

    private void rebuildOrderRows() {
        orderRows.getChildren().clear();
        for (int i = 0; i < orderModel.size(); i++) {
            final int idx = i;
            Label no = new Label((i + 1) + ".");
            no.setMinWidth(22);
            Button up = new Button("↑");
            Button down = new Button("↓");
            up.setDisable(i == 0);
            down.setDisable(i == orderModel.size() - 1);
            up.setOnAction(e -> move(orderModel, idx, idx - 1, this::rebuildOrderRows));
            down.setOnAction(e -> move(orderModel, idx, idx + 1, this::rebuildOrderRows));
            orderRows.getChildren().add(slotRow(orderModel, idx, no, up, down, "CD ms",
                    orderModel.get(i).cooldownMs(), 1, this::rebuildOrderRows));
        }
    }

    private static void show(List<Node> nodes, boolean v) {
        for (Node n : nodes) {
            n.setVisible(v);
            n.setManaged(v);
        }
    }

    private void rebuildSeqRows() {
        seqRows.getChildren().clear();
        for (int i = 0; i < seqModel.size(); i++) {
            final int idx = i;
            Label no = new Label((i + 1) + ".");
            no.setMinWidth(22);
            Button up = new Button("↑");
            Button down = new Button("↓");
            up.setDisable(i == 0);
            down.setDisable(i == seqModel.size() - 1);
            up.setOnAction(e -> move(seqModel, idx, idx - 1, this::rebuildSeqRows));
            down.setOnAction(e -> move(seqModel, idx, idx + 1, this::rebuildSeqRows));
            seqRows.getChildren().add(slotRow(seqModel, idx, no, up, down, null, 0, 1, this::rebuildSeqRows));
        }
    }

    void showWarrior(WarriorConfig w) {
        show(w.combo());
        mode.setValue(w.order().on() ? MODE_ORDER : w.cancel().on() ? MODE_CANCEL
                : w.spamMode() ? MODE_SPAM : MODE_LIST);
        orderModel.clear();
        orderModel.addAll(w.order().skills());
        orderSkip.setSelected(w.order().skipNotReady());
        orderRWait.setSelected(w.order().rWhileWaiting());
        orderRMs.setText(Long.toString(w.order().rMs()));
        rebuildOrderRows();
        cancelDelay.setText(Long.toString(w.cancel().skillToRMs()));
        cancelR.setText(Integer.toString(w.cancel().rCount()));
        cancelRGap.setText(Long.toString(w.cancel().rGapMs()));
        cancelCycle.setText(Long.toString(w.cancel().cycleMs()));
        cancelRWait.setSelected(w.cancel().rWhileWaiting());
        attackBar.setValue(w.attackBar());
        attackSlot.setValue(slotLabel(w.attackSlot()));
        spamSkill.setText(Long.toString(w.spamSkillMs()));
        spamR.setText(Long.toString(w.spamRMs()));
        spamZ.setText(Long.toString(w.spamZMs()));
        seqGap.setText(Long.toString(w.yereVurGapMs()));
        seqKey.setText(w.yereVurKey());
        seqEvery.setText(Integer.toString(w.yereVurEveryS()));
        seqModel.clear();
        seqModel.addAll(w.yereVur());
        rebuildSeqRows();
        applyMode();
        rCount.setText(Integer.toString(w.rCount()));
        rGap.setText(Long.toString(w.rGapMs()));
        rIdle.setSelected(w.rSpamIdle());
        toggleKey.setText(w.toggleKey());
        showBuffs(w.buffConfig());
    }

    /** Copies the class' buffs and their detection into the buff section. */
    void showBuffs(BuffConfig bc) {
        buffModel.clear();
        buffModel.addAll(bc.buffs());
        groupModel.clear();
        groupModel.addAll(bc.detect().groups());
        buffThreshold.setText(String.format(java.util.Locale.ROOT, "%.2f", bc.detect().threshold()));
        var area = bc.detect().area();
        if (buffState.getText().isEmpty() || buffState.getText().startsWith("Buff alanı")) {
            buffState.setText(area == null ? "Buff alanı seçilmedi (bufflar süreyle)"
                    : "Buff alanı: " + area.x() + ", " + area.y() + " " + area.width() + "x" + area.height());
        }
        rebuildBuffRows();
    }

    /** The controls as the class' settings; {@code cur} gives what the card does not edit. */
    AsasConfig read(AsasConfig cur, boolean active) {
        int rc = warrior ? (int) parseD(rCount.getText(), 1) : -1;
        boolean rAfter = warrior ? rc > 0 : r.isSelected();
        return new AsasConfig(active, new ArrayList<>(model), z.isSelected(), rAfter,
                (long) parseD(gap.getText(), cur.keyGapMs()),
                (long) parseD(wait.getText(), cur.skillWaitMs()),
                (long) parseD(search.getText(), cur.searchZMs()), defend.isSelected(),
                (long) parseD(defendMs.getText(), cur.defendMs()), cur.center(),
                (int) parseD(leash.getText(), cur.leashRadius()), read.isSelected(),
                cur.barSlot1(), cur.slotStep(), valueOr(readBar, cur.readBar()),
                parseD(threshold.getText().replace(',', '.'), cur.readyThreshold()),
                barOnChange.isSelected(), asas ? mrx.isSelected() : cur.mrx(),
                warrior ? cur.attackMs() : (long) parseD(attackMs.getText(), cur.attackMs()),
                asas ? (long) parseD(rRepeat.getText(), cur.rRepeatMs()) : cur.rRepeatMs(),
                asas ? rSpam.isSelected() : cur.rSpam(),
                warrior ? cur.mrxGapMs() : (long) parseD(mrxGap.getText(), cur.mrxGapMs()));
    }

    void showArcher(ArcherConfig a) {
        show(a.combo());
        wsCancel.setSelected(a.cancel());
        wsDelay.setText(Long.toString(a.wsDelayMs()));
        wsHold.setText(Long.toString(a.holdMs()));
        wsGap.setText(Long.toString(a.wsGapMs()));
        showBuffs(a.buffs());
    }

    ArcherConfig readArcher(ArcherConfig cur, boolean active) {
        return new ArcherConfig(read(cur.combo(), active), readBuffs(cur.buffs()), wsCancel.isSelected(),
                (long) parseD(wsDelay.getText(), cur.wsDelayMs()), (long) parseD(wsHold.getText(), cur.holdMs()),
                (long) parseD(wsGap.getText(), cur.wsGapMs()));
    }

    WarriorConfig readWarrior(WarriorConfig cur, boolean active) {
        return new WarriorConfig(read(cur.combo(), active), (int) parseD(rCount.getText(), cur.rCount()),
                (long) parseD(rGap.getText(), cur.rGapMs()), rIdle.isSelected(), new ArrayList<>(buffModel),
                MODE_SPAM.equals(mode.getValue()), valueOr(attackBar, cur.attackBar()),
                slotKey(attackSlot, cur.attackSlot()), (long) parseD(spamSkill.getText(), cur.spamSkillMs()),
                (long) parseD(spamR.getText(), cur.spamRMs()), (long) parseD(spamZ.getText(), cur.spamZMs()),
                new ArrayList<>(seqModel), (long) parseD(seqGap.getText(), cur.yereVurGapMs()),
                seqKey.getText() == null ? cur.yereVurKey() : seqKey.getText().strip(),
                (int) parseD(seqEvery.getText(), cur.yereVurEveryS()),
                readBuffs(cur.buffConfig()).detect(),
                toggleKey.getText() == null ? cur.toggleKey() : toggleKey.getText().strip(),
                new com.kotomate.core.config.ProfileConfig.AnimCancel(MODE_CANCEL.equals(mode.getValue()),
                        (long) parseD(cancelDelay.getText(), cur.cancel().skillToRMs()),
                        (int) parseD(cancelR.getText(), cur.cancel().rCount()),
                        (long) parseD(cancelRGap.getText(), cur.cancel().rGapMs()),
                        (long) parseD(cancelCycle.getText(), cur.cancel().cycleMs()), cancelRWait.isSelected()),
                new com.kotomate.core.config.ProfileConfig.OrderCombo(MODE_ORDER.equals(mode.getValue()),
                        new ArrayList<>(orderModel), orderSkip.isSelected(), orderRWait.isSelected(),
                        (long) parseD(orderRMs.getText(), cur.order().rMs())));
    }

    /** The buff section as the class' buffs; {@code cur} gives the buff area (set by its own button). */
    BuffConfig readBuffs(BuffConfig cur) {
        return new BuffConfig(new ArrayList<>(buffModel),
                new com.kotomate.core.config.ProfileConfig.BuffDetect(cur.detect().area(),
                        parseD(buffThreshold.getText().replace(',', '.'), cur.detect().threshold()),
                        new ArrayList<>(groupModel)));
    }

    private void rebuildRows() {
        rows.getChildren().clear();
        for (int i = 0; i < model.size(); i++) {
            final int idx = i;
            SkillSlot s = model.get(i);
            Label no = new Label((i + 1) + ".");
            no.setMinWidth(22);
            Button up = new Button("↑");
            Button down = new Button("↓");
            up.setDisable(i == 0);
            down.setDisable(i == model.size() - 1);
            up.setOnAction(e -> move(model, idx, idx - 1, this::rebuildRows));
            down.setOnAction(e -> move(model, idx, idx + 1, this::rebuildRows));
            rows.getChildren().add(slotRow(model, idx, no, up, down, "CD ms", s.cooldownMs(), 1,
                    this::rebuildRows));
        }
    }

    private void rebuildBuffRows() {
        buffRows.getChildren().clear();
        for (int i = 0; i < buffModel.size(); i++) {
            addBuffRow(buffModel, i);
        }
    }

    private void addBuffRow(List<SkillSlot> list, int idx) {
        SkillSlot s = list.get(idx);
        javafx.scene.layout.HBox r = slotRow(list, idx, new Label("•"), null, null, "Süre sn",
                s.cooldownMs() / 1000.0, 1000, this::rebuildBuffRows);
        while (groupModel.size() < list.size()) groupModel.add("");
        TextField group = new TextField(groupModel.get(idx));
        group.setPrefColumnCount(3);
        onCommit(group, () -> {
            if (refreshing.getAsBoolean()) return;
            groupModel.set(idx, group.getText() == null ? "" : group.getText().strip());
            commit.run();
        });
        Button learn = tonal(ctx.buffLearned(cls, s.name()) ? "İkon ✓ (yeniden öğren)" : "İkonu Öğren",
                () -> pickPoint.accept("\"" + s.name() + "\" buff ikonunun ortası (buff açıkken)",
                        pick -> Thread.ofVirtual().start(() -> {
                            String msg = ctx.learnBuff(cls, s.name(), pick.screen());
                            javafx.application.Platform.runLater(() -> buffState.setText(msg));
                        })));
        int at = r.getChildren().size() - 2; // before Aktif, Sil
        r.getChildren().addAll(at, List.of(new Label("Grup"), group, learn));
        buffRows.getChildren().add(r);
    }

    /**
     * One editable row: name, bar, slot, a time field ({@code unit} ms per typed unit), Aktif, Sil. {@code up} and
     * {@code down} may be null.
     */
    private javafx.scene.layout.HBox slotRow(List<SkillSlot> list, int idx, Label no, Button up, Button down,
                                             String timeLabel, double timeValue, long unit, Runnable rebuild) {
        SkillSlot s = list.get(idx);
        TextField name = new TextField(s.name());
        name.setPrefColumnCount(10);
        ComboBox<String> bar = combo(BAR_KEYS);
        bar.setValue(s.barKey());
        ComboBox<String> slot = combo(SLOTS);
        slot.setValue(slotLabel(s.slotKey()));
        TextField time = new TextField(timeLabel == null ? "0" : unit == 1 ? Long.toString((long) timeValue)
                : String.format(java.util.Locale.ROOT, "%.1f", timeValue));
        time.setPrefColumnCount(6);
        CheckBox on = new CheckBox("Aktif");
        on.setSelected(s.enabled());
        Runnable update = () -> {
            if (refreshing.getAsBoolean()) return;
            SkillSlot cur = list.get(idx);
            long ms = timeLabel == null ? cur.cooldownMs()
                    : Math.round(parseD(time.getText().replace(',', '.'), (double) cur.cooldownMs() / unit) * unit);
            list.set(idx, new SkillSlot(name.getText().isBlank() ? cur.name() : name.getText().trim(),
                    valueOr(bar, cur.barKey()), slotKey(slot, cur.slotKey()), ms, on.isSelected()));
            commit.run();
        };
        onCommit(name, update);
        onCommit(time, update);
        bar.setOnAction(e -> update.run());
        slot.setOnAction(e -> update.run());
        on.setOnAction(e -> update.run());
        Button del = danger("Sil", () -> {
            list.remove(idx);
            if (list == buffModel && idx < groupModel.size()) groupModel.remove(idx);
            rebuild.run();
            commit.run();
        });
        List<Node> parts = new ArrayList<>(List.of(no));
        if (up != null) parts.add(up);
        if (down != null) parts.add(down);
        parts.addAll(List.of(name, bar, slot));
        if (timeLabel != null) parts.addAll(List.of(new Label(timeLabel), time));
        parts.addAll(List.of(on, del));
        return row(8, parts.toArray(Node[]::new));
    }

    private void move(List<SkillSlot> list, int from, int to, Runnable rebuild) {
        Collections.swap(list, from, to);
        rebuild.run();
        commit.run();
    }
}
