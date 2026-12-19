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

import com.kotomate.app.ui.UiKit.Section;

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
    private Section secKombo;
    /** The saved buff area, where the frame opens next time. */
    private com.kotomate.core.config.ProfileConfig.Rect buffArea;
    private Section secBuff;
    private Section secCenter;
    private Section secSetup;
    /** The row whose editor is open: its list and index. */
    private Object openList;
    private int openIdx = -1;
    /** Tiles of the skills on the bar that is read, by slot key, for the live ready / cooldown state. */
    private final Map<String, List<SkillTile>> liveTiles = new java.util.HashMap<>();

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
        onCommit(leash, commit);
        for (TextField t : List.of(defendMs, leash, search, gap, wait, threshold)) t.setPrefColumnCount(5);
        center.setWrapText(true);
        Button setCenter = tonal("Merkez: şu anki yer", () -> {
            var here = ctx.readPlayerCoord();
            if (here.isEmpty()) {
                String why = ctx.coordProblem();
                center.setText(why != null ? why : "Koordinat okunamadı, tekrar dene");
                return;
            }
            Profile p = ctx.profile();
            push.accept(set.apply(p, get.apply(p).withCenter(new Point2D(here.get().x(), here.get().y()))));
        });
        Button clearCenter = danger("Merkezi sil", () -> {
            Profile p = ctx.profile();
            push.accept(set.apply(p, get.apply(p).withCenter(null)));
        });
        Button addSkill = add("+ Skill ekle", () -> {
            model.add(new SkillSlot("Yeni Skill", mainBar.get(), "DIGIT_1", warrior ? 3_100 : 5000, true));
            openList = model;
            openIdx = model.size() - 1;
            rebuildRows();
            commit.run();
        });
        Button reset = mini("Varsayılan skiller", () -> {
            model.clear();
            model.addAll(defaultSkills.get());
            rebuildRows();
            commit.run();
        });
        read.setOnAction(e -> commit.run());
        readBar.setOnAction(e -> commit.run());
        barOnChange.setOnAction(e -> commit.run());
        onCommit(threshold, commit);
        barState.setWrapText(true);
        Button placeFrame = new Button("Çerçeveyi skill barına yerleştir");
        placeFrame.getStyleClass().add("km-pill");
        placeFrame.setMaxWidth(Double.MAX_VALUE);
        placeFrame.setOnAction(e -> {
            int n = com.kotomate.core.config.ProfileConfig.AsasConfig.SLOT_KEYS.size();
            int[] f = ctx.skillBarFrame();
            FrameOverlay.Placement start = f == null ? FrameOverlay.guess(n * 40, 40)
                    : new FrameOverlay.Placement(f[0], f[1], f[2], f[3], f[4] == 1);
            FrameOverlay.showSlots("Skill barı", n, start, pl -> {
                barState.setText("Skill barı okunuyor...");
                Thread.ofVirtual().start(() -> {
                    String msg = ctx.onSkillBarFramePlaced(pl.x(), pl.y(), pl.width(), pl.height(), pl.vertical());
                    javafx.application.Platform.runLater(() -> barState.setText(msg));
                });
            });
        });
        Button pickSlot1 = mini("1. slot", () -> pickPoint.accept("Skill Barında 1. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(1, pick.screen());
                    javafx.application.Platform.runLater(() -> barState.setText(msg));
                })));
        Button pickSlot2 = mini("2. slot", () -> pickPoint.accept("Skill Barında 2. Slotun Ortası",
                pick -> Thread.ofVirtual().start(() -> {
                    String msg = ctx.onAsasSlotPicked(2, pick.screen());
                    javafx.application.Platform.runLater(() -> barState.setText(msg));
                })));
        Button learnIcons = mini("İkonları yeniden oku", () -> {
            barState.setText("Okunuyor...");
            Thread.ofVirtual().start(() -> {
                int n = ctx.learnAsasSlots();
                String page = warrior ? "" : " (" + valueOr(readBar, "F1") + ")";
                String msg = n == -1 ? "Önce çerçeveyi skill barına yerleştir"
                        : n == -2 ? "Ekran yakalanamadı"
                        : n == 0 ? "Hiç slot okunamadı (slotlar ekranın dışında mı?)"
                        : n + " skill ikonu okundu" + page;
                javafx.application.Platform.runLater(() -> barState.setText(msg));
            });
        });
        live.setWrapText(true);
        Node readHelp = help("Bekleme süresini saatle tahmin etmek yerine skill ikonuna bakar. Oyunda bütün "
                + "skiller hazırken (ikonlar parlak) \"Çerçeveyi skill barına yerleştir\"e bas: ekrana numaralı bir "
                + "çerçeve gelir. Onu sürükleyip oyundaki skill barının üstüne oturt, köşesinden çekerek kutuları "
                + "slotlarla hizala (dikey bar için Yatay / Dikey), Tamam de. Slotlar ve ikonlar oradan okunur, "
                + "skillerin yanında kendi ikonları görünür. Basılan ama ikonu kararmayan skill tekrar basılır, "
                + "kararmış olan beklenir. "
                + (warrior ? "Sadece \"Okunacak bar\"daki skiller okunur, diğerleri süreyle devam eder."
                : "Her F sayfası ayrı okunur: oyunda o sayfayı aç, \"Okunacak bar\"da aynı sayfayı seç, "
                + "\"İkonları yeniden oku\"ya bas. Ekranda hangi sayfa açıksa onun skilleri okunur, diğerleri "
                + "süreyle devam eder."));
        Section setup = section(cls + ".setup", "Kurulum: skill barı okuma", false,
                sw(read), placeFrame, barState,
                field("Okunacak bar", readBar), field("Hazır eşiği", threshold), sw(barOnChange),
                field("Elle ayar", pickSlot1, pickSlot2), learnIcons, live, readHelp);
        secSetup = setup;

        List<Node> kombo = new ArrayList<>();
        List<Node> timing = new ArrayList<>();
        kombo.add(help(helpText));
        minorLink.setText("Minör pot farm ile birlikte açılsın / kapansın");
        minorLink.setOnAction(e -> {
            if (refreshing.getAsBoolean()) return;
            Profile p = ctx.profile();
            push.accept(p.withSupply(p.supply().withMinorWithFarm(minorLink.isSelected())));
        });
        Node skillButtons = row(8, reset);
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
            mode.setMaxWidth(Double.MAX_VALUE);
            attackBar.setOnAction(e -> commit.run());
            attackSlot.setOnAction(e -> commit.run());
            for (TextField t : List.of(spamSkill, spamR, spamZ)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            onCommit(toggleKey, commit);
            toggleKey.setPrefColumnCount(6);
            Node spamHelp = help("Tek skill spam: seçilen atak skilline ve R'ye kendi hızlarında sürekli basar "
                    + "(ADSE: skill 1-10 ms, R 10-30 ms). Bar değişirse (pot vb.) atak barına geri döner.");
            Node attackRow = field("Atak skili (bar, slot)", attackBar, attackSlot);
            Node spamRow = new VBox(6, field("Skill basma ms", spamSkill), field("R basma ms", spamR));
            Node zRow = new VBox(6, sw(z), field("Z basma ms (Z açıkken)", spamZ));
            for (TextField t : List.of(cancelDelay, cancelR, cancelRGap, cancelCycle)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            cancelRWait.setOnAction(e -> commit.run());
            Node cancelHelp = help("Animasyon iptal: skill basılır, \"Skill→R gecikmesi\" sonra R basılır ve "
                    + "skill animasyonu kesilir (R sayısı 1 = 3R, 2 = 3RR). Sonra skill tekrar hazır olana kadar "
                    + "beklenir: skill barı okunuyorsa ikon parlayınca, değilse \"Tur süresi\" dolunca.");
            Node cancelRow = new VBox(6, field("Skill→R gecikmesi ms (0-500)", cancelDelay),
                    field("R sayısı", cancelR), field("R arası ms", cancelRGap));
            Node cancelRow2 = new VBox(6, field("Tur süresi ms (ikon okunmazsa, en az 200)", cancelCycle),
                    sw(cancelRWait));
            orderSkip.setOnAction(e -> commit.run());
            orderRWait.setOnAction(e -> commit.run());
            onCommit(orderRMs, commit);
            orderRMs.setPrefColumnCount(5);
            Node orderHelp = help("Sıralı kombo: listedeki açık skiller sırayla basılır (1, 2, 3, sonra yine 1). "
                    + "Her skill cooldown'u bitince basılır: skill barı okunuyorsa ikon parlayınca, değilse kendi "
                    + "CD süresi dolunca. Skillden sonra \"Skill→R gecikmesi\" kadar beklenip R basılır. Sıradaki "
                    + "skill hazır değilse beklenir; \"Hazır değilse atla\" açıksa sıradaki hazır skile geçilir. "
                    + "Basılıp ikonu kararmayan skill bir kez daha basılır.");
            Button addOrder = add("+ Skill ekle", () -> {
                orderModel.add(new SkillSlot((orderModel.size() + 1) + ". skill", mainBar.get(), "DIGIT_1",
                        com.kotomate.core.config.ProfileConfig.OrderCombo.DEFAULT_CD_MS, true));
                openList = orderModel;
                openIdx = orderModel.size() - 1;
                rebuildOrderRows();
                commit.run();
            });
            Button resetOrder = mini("Varsayılan (F1 1-2-3)", () -> {
                orderModel.clear();
                orderModel.addAll(com.kotomate.core.config.ProfileConfig.OrderCombo.DEFAULT.skills());
                rebuildOrderRows();
                commit.run();
            });
            Node orderRow = new VBox(6, sw(orderSkip), sw(orderRWait), field("Beklerken R aralığı ms", orderRMs));
            Node orderButtons = new VBox(6, addOrder, row(8, resetOrder));
            spamOnly.addAll(List.of(spamHelp, spamRow));
            cancelOnly.addAll(List.of(cancelHelp, cancelRow2));
            orderOnly.addAll(List.of(orderHelp, orderRows, orderButtons, orderRow));
            rAfterModes.add(cancelRow);
            attackModes.add(attackRow);
            kombo.addAll(List.of(fieldWide("Mod", mode), orderHelp, spamHelp, cancelHelp, orderRows, orderButtons,
                    attackRow));
            Node listTiming = new VBox(6, field("Tuş arası ms", gap),
                    field("Skiller arası ms (en az " + WarriorConfig.MIN_SKILL_WAIT_MS + ")", wait));
            Node rRow = new VBox(6, field("Skill sonrası R sayısı (0-" + WarriorConfig.MAX_R + ")", rCount),
                    field("R arası ms", rGap), sw(rIdle));
            listOnly.addAll(List.of(listTiming, rRow, rows, addSkill, skillButtons));
            readModes.add(setup.node());
            timing.addAll(List.of(spamRow, cancelRow, orderRow, cancelRow2, zRow, listTiming, rRow,
                    field("Başlat / Durdur kısayolu", toggleKey),
                    note("Örn. X1 / X2 = mouse yan tuşları, F9, Alt+9. Boşsa sadece Farm kısayolu.")));
        } else if (cls == AppContext.Melee.ARCHER) {
            z.setText("Z bas");
            wsCancel.setOnAction(e -> commit.run());
            for (TextField t : List.of(attackMs, mrxGap, wsDelay, wsHold, wsGap)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            timing.addAll(List.of(help("Okçu turu: Z, skill (aralarında \"Tuş arası\"), sonra \"Skill→W+S "
                            + "gecikmesi\" kadar beklenip W ve S aynı süre basılı tutulur: karakter ileri-geri gidip "
                            + "yerinde kalır, animasyon kesilir, ok yine gider. Bir sonraki tur skillden \"Atak "
                            + "hızı\" sonra. Ok çıkmıyorsa gecikmeyi artır; karakter kayıyorsa W/S süresini kısalt."),
                    sw(z), field("Atak hızı ms", attackMs), field("Tuş arası ms", mrxGap), sw(wsCancel),
                    field("Skill→W+S gecikmesi ms", wsDelay), field("W/S basılı tutma ms", wsHold),
                    field("W ile S arası ms", wsGap)));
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
            Node mrxHelp = help("MRX ritmi: her tur Z, R, skill (aralarında \"Tuş arası\" kadar), sonra bir "
                    + "sonraki tura kadar \"Atak hızı\" beklenir. Asıl gecikme budur: skill sekiyorsa Atak hızını "
                    + "artır (ör. 680 → 720), sekmiyorsa 20-30 ms azaltarak en hızlı sekmeyen değeri bul. "
                    + "\"Sadece Seçili Canavarlara Saldır\" açıkken Z turda basılmaz.");
            Node mrxRow2 = new VBox(6, sw(rSpam), field("Beklerken R aralığı ms", rRepeat));
            Node oldRow = new VBox(6, sw(r), field("Tuş arası ms", gap), field("Skill sonrası ms", wait));
            mrxOnly.addAll(List.of(mrxHelp, mrxRow2));
            oldTurnOnly.add(oldRow);
            timing.addAll(List.of(mrxHelp, sw(mrx), sw(z), field("Atak hızı ms", attackMs),
                    field("Tuş arası ms", mrxGap), mrxRow2, oldRow));
        }
        kombo.add(rows);
        kombo.add(addSkill);
        kombo.add(skillButtons);
        timing.add(sw(minorLink));
        secKombo = section(cls + ".kombo", "Kombo ve skiller", true, kombo.toArray(Node[]::new));
        Section secTiming = section(cls + ".timing", "Zamanlama", false, timing.toArray(Node[]::new));
        Section target = section(cls + ".target", "Hedef arama ve savunma", false,
                field("Hedef arama Z aralığı ms", search),
                note("İsim tutmazken Z ne sıklıkla basılsın; her Z karakteri o moba çevirir."),
                sw(defend), field("Darbe sonrası ms", defendMs),
                help("Listede olmayan mob vuruyorsa Z ile seçer, ismi kaybolana ya da değişene kadar ona vurur; "
                        + "hedef alanı seçili değilse can bu süre düşmeyince bırakır."));
        secCenter = section(cls + ".center", "Merkez ve geri dönüş", false,
                center, row(8, setCenter, clearCenter),
                field("Merkezden en fazla (birim)", leash),
                step("Koordinat alanı (ekrandaki yazı)", null, mini("Seç", onPickCoordRegion)),
                note("Savaş yokken bundan uzaktaysa merkeze yürüyerek döner; koşarken yaklaşık 4 birim/sn."));

        onCommit(buffThreshold, commit);
        buffThreshold.setPrefColumnCount(4);
        // A ready-made frame is dragged over the buff icons, like the skill bar and HP / MP frames.
        Button pickArea = new Button("Çerçeveyi buff alanına yerleştir");
        pickArea.getStyleClass().add("km-pill");
        pickArea.setMaxWidth(Double.MAX_VALUE);
        pickArea.setOnAction(e -> {
            FrameOverlay.Placement start = buffArea == null ? FrameOverlay.guess(260, 60)
                    : new FrameOverlay.Placement(buffArea.x(), buffArea.y(), buffArea.width(), buffArea.height(),
                    false);
            FrameOverlay.showBar("Buff alanı", start, pl -> Thread.ofVirtual().start(() -> {
                String msg = ctx.setBuffArea(cls, new Point2D(pl.x(), pl.y()),
                        new Point2D(pl.x() + pl.width(), pl.y() + pl.height()));
                javafx.application.Platform.runLater(() -> buffState.setText(msg));
            }));
        });
        Button check = mini("Kontrol et", () -> Thread.ofVirtual().start(() -> {
            Map<String, Double> v = ctx.checkBuffs(cls);
            double th = parseD(buffThreshold.getText().replace(',', '.'), 0.8);
            StringBuilder sb = new StringBuilder(v.isEmpty() ? "Alan seçilmedi ya da ikon öğrenilmedi" : "Şimdi:");
            v.forEach((k, x) -> sb.append(' ').append(k).append('=')
                    .append(String.format(java.util.Locale.ROOT, "%.2f", x)).append(x >= th ? " açık" : " yok"));
            javafx.application.Platform.runLater(() -> buffState.setText(sb.toString()));
        }));
        buffState.setWrapText(true);
        Button addBuff = add("+ Buff ekle", () -> {
            buffModel.add(new SkillSlot("Yeni Buff", mainBar.get(), "DIGIT_1", 20_000, true));
            groupModel.add("");
            openList = buffModel;
            openIdx = buffModel.size() - 1;
            rebuildBuffRows();
            commit.run();
        });
        Button resetBuffs = mini("Varsayılan bufflar", () -> {
            buffModel.clear();
            BuffConfig d = defaultBuffs.get();
            buffModel.addAll(d.buffs());
            groupModel.clear();
            groupModel.addAll(d.detect().groups());
            rebuildBuffRows();
            commit.run();
        });
        secBuff = section(cls + ".buff", "Bufflar", false,
                buffRows, addBuff, row(8, resetBuffs),
                pickArea, buffState, row(8, check), field("Buff eşiği", buffThreshold),
                help("Buff: süre (sn) dolmadan yaklaşık 0,5 sn önce tekrar basılır. Oyundaki buff süresini yaz "
                        + "(Berserker 20 sn, Wolf ...). Sadece açık olanlar basılır. Buff algılama (ADSE gibi): "
                        + "\"Çerçeveyi buff alanına yerleştir\"e bas, gelen çerçeveyi ekranda buff ikonlarının "
                        + "çıktığı yerin üstüne sürükle, kenarlarından çekip bütün ikonları kaplat, Tamam de. Buff açıkken satırını açıp \"İkonu öğren\" ile ikonun ortasına tıkla. İkonu "
                        + "öğrenilmiş buff süreye bakılmadan, ikonu alanda yoksa basılır (1,5 sn'de bir en fazla). "
                        + "Aynı \"Grup\" yazılı bufflar (Frenzy / Outrage) tek sayılır: biri açıkken hiçbiri "
                        + "basılmaz. İkonu öğrenilmemiş buff süreyle devam eder."));
        List<Node> all = new ArrayList<>(List.of(secKombo.node(), secTiming.node(), target.node(), secCenter.node(),
                secBuff.node()));
        if (warrior) {
            for (TextField t : List.of(seqGap, seqKey, seqEvery)) {
                onCommit(t, commit);
                t.setPrefColumnCount(5);
            }
            Button addSeq = add("+ Tuş ekle", () -> {
                seqModel.add(new SkillSlot("Tuş", "F2", "DIGIT_0", 0, true));
                openList = seqModel;
                openIdx = seqModel.size() - 1;
                rebuildSeqRows();
                commit.run();
            });
            Button resetSeq = mini("Varsayılan dizi", () -> {
                seqModel.clear();
                seqModel.addAll(defaultSequence.get());
                rebuildSeqRows();
                commit.run();
            });
            seqState.setWrapText(true);
            Button fire = tonal("Yere Vur (şimdi)", () -> seqState.setText(ctx.requestYereVur()
                    ? "Sıradaki turda basılacak (oyun öne gelince)" : "Önce Farm açık ve Warrior seçili olmalı"));
            all.add(section(cls + ".seq", "Yere Vur dizisi", false,
                    seqRows, addSeq, row(8, resetSeq, fire), seqState,
                    field("Tuşlar arası ms", seqGap), field("Kısayol", seqKey),
                    field("Her ... sn'de bir (0: kapalı)", seqEvery),
                    help("Yere Vur: kısayola (ya da butona) basınca tuşlar sırayla basılır, sonra atağa "
                            + "kendiliğinden devam edilir. Kısayol oyun açıkken de çalışır (ör. Alt+8). \"Her ... sn\" "
                            + "0 değilse atak sırasında kendiliğinden de yapılır.")).node());
        }
        all.add(setup.node());
        node = new VBox(8, all.toArray(Node[]::new));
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
        StringBuilder sb = new StringBuilder("Canlı benzerlik:");
        values.forEach((k, v) -> {
            sb.append(' ').append(slotLabel(k)).append('=')
                    .append(String.format(java.util.Locale.ROOT, "%.2f", v)).append(v >= th ? "✓" : "");
            for (SkillTile t : liveTiles.getOrDefault(k, List.of())) t.showReady(v >= th);
        });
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
            orderRows.getChildren().add(slotRow(orderModel, i, (i + 1) + ".", true, "CD",
                    orderModel.get(i).cooldownMs(), 1, this::rebuildOrderRows, true));
        }
        summaries();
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
            seqRows.getChildren().add(slotRow(seqModel, i, (i + 1) + ".", true, null, 0, 1, this::rebuildSeqRows,
                    false));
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
        buffArea = area;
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
            rows.getChildren().add(slotRow(model, i, (i + 1) + ".", true, "CD", model.get(i).cooldownMs(), 1,
                    this::rebuildRows, true));
        }
        summaries();
    }

    private void rebuildBuffRows() {
        buffRows.getChildren().clear();
        for (int i = 0; i < buffModel.size(); i++) addBuffRow(i);
        summaries();
    }

    /** One-line summaries of the closed sections. */
    private void summaries() {
        if (secKombo == null) return;
        boolean order = warrior && MODE_ORDER.equals(mode.getValue());
        List<SkillSlot> shown = order ? orderModel : model;
        long on = shown.stream().filter(SkillSlot::enabled).count();
        secKombo.summary((warrior && mode.getValue() != null ? mode.getValue() + " · " : "") + on + " skill açık");
        if (secBuff != null) {
            secBuff.summary(buffModel.stream().filter(SkillSlot::enabled).count() + " buff açık");
        }
        if (secCenter != null) secCenter.summary(center.getText());
        if (secSetup != null) secSetup.summary(barState.getText());
    }

    private void addBuffRow(int idx) {
        SkillSlot s = buffModel.get(idx);
        while (groupModel.size() < buffModel.size()) groupModel.add("");
        TextField group = new TextField(groupModel.get(idx));
        group.setPrefColumnCount(3);
        onCommit(group, () -> {
            if (refreshing.getAsBoolean()) return;
            groupModel.set(idx, group.getText() == null ? "" : group.getText().strip());
            commit.run();
        });
        Button learn = mini(ctx.buffLearned(cls, s.name()) ? "İkon ✓ (yeniden öğren)" : "İkonu öğren",
                () -> pickPoint.accept("\"" + s.name() + "\" buff ikonunun ortası (buff açıkken)",
                        pick -> Thread.ofVirtual().start(() -> {
                            String msg = ctx.learnBuff(cls, s.name(), pick.frame(), pick.local());
                            javafx.application.Platform.runLater(() -> buffState.setText(msg));
                        })));
        buffRows.getChildren().add(slotRow(buffModel, idx, "•", false, "Süre", s.cooldownMs() / 1000.0, 1000,
                this::rebuildBuffRows, false, field("Grup", group), learn));
    }

    private static String duration(long ms) {
        if (ms >= 1000) {
            String sec = String.format(java.util.Locale.ROOT, "%.1f", ms / 1000.0).replace('.', ',');
            return (sec.endsWith(",0") ? sec.substring(0, sec.length() - 2) : sec) + " sn";
        }
        return ms + " ms";
    }

    /**
     * One row as a tile: picture, name, "bar · slot · time" and its switch; clicking it opens the editor (name, bar,
     * slot, time, move, delete and {@code extra}). {@code unit} is ms per typed unit of the time field; a null
     * {@code timeLabel} hides the time. {@code liveReady} registers the tile for the live skill bar reading.
     */
    private Node slotRow(List<SkillSlot> list, int idx, String no, boolean movable, String timeLabel,
                         double timeValue, long unit, Runnable rebuild, boolean liveReady, Node... extra) {
        SkillSlot s = list.get(idx);
        boolean open = openList == list && openIdx == idx;
        TextField name = new TextField(s.name());
        name.setPrefColumnCount(12);
        ComboBox<String> bar = combo(BAR_KEYS);
        bar.setValue(s.barKey());
        ComboBox<String> slot = combo(SLOTS);
        slot.setValue(slotLabel(s.slotKey()));
        TextField time = new TextField(timeLabel == null ? "0" : unit == 1 ? Long.toString((long) timeValue)
                : String.format(java.util.Locale.ROOT, "%.1f", timeValue));
        time.setPrefColumnCount(6);
        CheckBox on = new CheckBox();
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

        VBox editor = null;
        if (open) {
            editor = new VBox(6, fieldWide("Ad", name), field("Bar ve slot", bar, slot));
            if (timeLabel != null) {
                editor.getChildren().add(field(unit == 1 ? "Cooldown (ms)" : "Süre (sn)", time));
            }
            editor.getChildren().addAll(extra);
            Button del = danger("Sil", () -> {
                list.remove(idx);
                if (list == buffModel && idx < groupModel.size()) groupModel.remove(idx);
                openIdx = -1;
                rebuild.run();
                commit.run();
            });
            javafx.scene.layout.FlowPane tools = row(6);
            if (movable) {
                Button up = mini("↑ Yukarı", () -> move(list, idx, idx - 1, rebuild));
                Button down = mini("↓ Aşağı", () -> move(list, idx, idx + 1, rebuild));
                up.setDisable(idx == 0);
                down.setDisable(idx == list.size() - 1);
                tools.getChildren().addAll(up, down);
            }
            tools.getChildren().add(del);
            editor.getChildren().add(tools);
        }
        String template = list == buffModel ? AppContext.buffIconName(cls, s.name())
                : list == seqModel ? null : ctx.skillIconName(cls, s.barKey(), s.slotKey());
        String meta = s.barKey() + " · " + slotLabel(s.slotKey())
                + (timeLabel == null ? "" : " · " + timeLabel + " " + duration(s.cooldownMs()));
        SkillTile tile = new SkillTile(no, UiKit.skillImage(template), s.name(), meta, on, open, () -> {
            boolean same = openList == list && openIdx == idx;
            openList = list;
            openIdx = same ? -1 : idx;
            rebuild.run();
        }, editor);
        if (liveReady) {
            if (idx == 0) liveTiles.values().forEach(l -> l.removeIf(t -> t.owner == list));
            if (s.barKey().equals(valueOr(readBar, ""))) {
                tile.owner = list;
                liveTiles.computeIfAbsent(s.slotKey(), k -> new ArrayList<>()).add(tile);
            }
        }
        return tile.node();
    }

    private void move(List<SkillSlot> list, int from, int to, Runnable rebuild) {
        Collections.swap(list, from, to);
        if (list == buffModel && Math.max(from, to) < groupModel.size()) Collections.swap(groupModel, from, to);
        if (openList == list && openIdx == from) openIdx = to;
        rebuild.run();
        commit.run();
    }
}
