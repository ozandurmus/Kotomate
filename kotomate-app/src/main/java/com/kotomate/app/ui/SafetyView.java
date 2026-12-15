package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.PointPick;
import com.kotomate.app.GameWatch;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.core.config.ProfileConfig.SessionConfig;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import java.awt.Desktop;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/**
 * "Güvenlik" page: dry run with a feed of the swallowed inputs, black-box recording, death / disconnect /
 * frozen-screen detection, phone alerts (Telegram / Discord) with remote commands, session limits / stats and
 * named profiles.
 */
public final class SafetyView extends ProfileView {
    private final CheckBox dryRun = new CheckBox("Kuru çalıştırma: oyuna tuş / tık gönderme");
    private final VBox dryFeed = new VBox(2);
    private final Label dryCount = muted("");
    private final CheckBox blackBox = new CheckBox("Kara kutu kaydı açık");
    private final Label blackBoxInfo = muted("");
    private final CheckBox deathByHp = new CheckBox("HP 3 sn boyunca boşsa ölüm say");
    private final CheckBox freeze = new CheckBox("Ekran donarsa durdur");
    private final TextField freezeSeconds = new TextField();
    private final Label deathCoords = new Label("(seçilmedi)");
    private final Label dcCoords = new Label("(seçilmedi)");
    private final ImageView deathThumb = thumb();
    private final ImageView dcThumb = thumb();
    private final Label watchLine = new Label("İzleme: --");
    private final CheckBox alerts = new CheckBox("Bildirim gönder");
    private final PasswordField tgToken = new PasswordField();
    private final TextField tgChat = new TextField();
    private final PasswordField discord = new PasswordField();
    private final Label alertResult = muted("");
    private final TextField maxMinutes = new TextField();
    private final TextField stopAt = new TextField();
    private final TextField summaryMinutes = new TextField();
    private final TextField noTarget = new TextField();
    private final TextField novaJitter = new TextField();
    private final CheckBox photos = new CheckBox("Bildirimlere ekran görüntüsü ekle");
    private final CheckBox commands = new CheckBox("Telegram komutları (/durum /duraklat /devam /ekran)");
    private final Label statsLine = new Label("Oturum: --");
    private final ComboBox<String> profileList = new ComboBox<>();
    private final TextField profileName = new TextField();
    private final Label profileResult = muted("");
    private final Node node;

    public SafetyView(AppContext ctx, Consumer<Profile> sink, BiConsumer<String, Consumer<PointPick>> pickPoint) {
        super(ctx, sink);
        for (CheckBox c : List.of(dryRun, blackBox, deathByHp, freeze, alerts, photos, commands)) {
            c.setOnAction(e -> commit());
        }
        for (TextField f : List.of(maxMinutes, summaryMinutes, noTarget, novaJitter)) {
            f.setPrefColumnCount(4);
            onCommit(f, this::commit);
        }
        stopAt.setPrefColumnCount(5);
        stopAt.setPromptText("SS:dd");
        onCommit(stopAt, this::commit);
        statsLine.getStyleClass().add("km-vital-value");
        freezeSeconds.setPrefColumnCount(4);
        onCommit(freezeSeconds, this::commit);
        tgToken.setPromptText("Bot token (BotFather)");
        tgToken.setPrefColumnCount(20);
        tgChat.setPromptText("Chat ID");
        tgChat.setPrefColumnCount(12);
        discord.setPromptText("Discord webhook adresi");
        discord.setPrefColumnCount(20);
        for (TextField f : List.of(tgToken, tgChat, discord)) onCommit(f, this::commit);
        watchLine.getStyleClass().add("km-vital-value");

        dryCount.setWrapText(true);
        UiKit.Section dry = section("safe.dry", "Kuru çalıştırma", true, sw(dryRun), dryCount, dryFeed,
                help("Bot her şeyi normal izler ve karar verir ama oyuna hiçbir şey göndermez; basacağı tuşlar ve "
                        + "tıklar buraya yazılır. İlk canlı testte eşiklerin doğru tetiklendiğini risksiz görün."));
        dryFeed.getStyleClass().add("km-live");

        Button openDir = mini("Klasörü aç", this::openBlackBoxDir);
        Button saveNow = mini("Şimdi kaydet", () -> Thread.ofVirtual().start(() -> {
            Path p = ctx.blackBox().dumpNow("elle kayit");
            Platform.runLater(() -> blackBoxInfo.setText(p == null ? "Kaydedilemedi." : "Kaydedildi: " + p));
        }));
        blackBoxInfo.setWrapText(true);
        UiKit.Section box = section("safe.box", "Kara kutu", false, sw(blackBox), row(6, saveNow, openDir),
                blackBoxInfo,
                help("Son 5 saniyenin ekranı ve olay kaydı bellekte tutulur. Kritik can, F12, ölüm, kopma ya da "
                        + "envanter açılamazsa klasöre yazılır. Sorun olunca o klasörü gönderin."));

        Button pickDeath = mini("Seç", () -> pickPoint.accept(
                "Ölüm penceresinin sabit bir yeri (yazı / buton)", p -> learn("death", p)));
        Button pickDc = mini("Seç", () -> pickPoint.accept(
                "Bağlantı koptu penceresinin sabit bir yeri", p -> learn("disconnect", p)));
        watchLine.setWrapText(true);
        UiKit.Section watch = section("safe.watch", "Ölüm, kopma ve donma", false,
                sw(deathByHp), sw(freeze), field("Donma süresi (sn değişmezse)", freezeSeconds),
                step("Ölüm penceresi (isteğe bağlı)", deathCoords, pickDeath, danger("Sil", () -> clear("death"))),
                deathThumb,
                step("Kopma penceresi (isteğe bağlı)", dcCoords, pickDc,
                        danger("Sil", () -> clear("disconnect"))),
                dcThumb, watchLine,
                note("Ekrana çıkan pencereyi bir kez seçin; görülünce bot duraklar."));

        Button test = mini("Test gönder", () -> {
            commit();
            alertResult.setText("Gönderiliyor...");
            Thread.ofVirtual().start(() -> {
                String r = String.join("  ·  ", ctx.notifier().test());
                Platform.runLater(() -> alertResult.setText(r));
            });
        });
        Button findChat = mini("Chat ID bul", () -> {
            String token = tgToken.getText();
            alertResult.setText("Aranıyor...");
            Thread.ofVirtual().start(() -> {
                String id = ctx.notifier().findTelegramChatId(token);
                Platform.runLater(() -> {
                    if (id == null) {
                        alertResult.setText("Bulunamadı: önce botunuza Telegram'dan bir mesaj yazın.");
                    } else {
                        tgChat.setText(id);
                        commit();
                        alertResult.setText("Chat ID bulundu.");
                    }
                });
            });
        });
        alertResult.setWrapText(true);
        UiKit.Section notify = section("safe.notify", "Telefona bildirim", false,
                sw(alerts), fieldWide("Telegram bot token", tgToken), fieldWide("Telegram chat ID", tgChat),
                row(6, findChat), fieldWide("Discord webhook", discord), sw(photos), sw(commands),
                row(6, test), alertResult,
                help("Ölüm, kopma, donma, uzun kritik can ya da envanter hatasında mesaj gelir. Telegram: BotFather "
                        + "ile bot açın, token'ı girin, bota bir mesaj yazıp \"Chat ID bul\"a basın. Komutlar "
                        + "yalnız ayarlı Chat ID'den kabul edilir; bot açılmadan önce yazılanlar yok sayılır."));
        Button summaryNow = mini("Özet gönder", () -> {
            commit();
            ctx.sendSummaryNow();
        });
        statsLine.setWrapText(true);
        UiKit.Section session = section("safe.session", "Oturum sınırları", false,
                statsLine,
                field("En çok çalışma (dk, 0 = sınırsız)", maxMinutes),
                field("Şu saatte dur (SS:dd, boş = yok)", stopAt),
                field("Telefona özet aralığı (dk, 0 = kapalı)", summaryMinutes),
                field("Hedef mob görülmezse duraklat (sn, 0 = kapalı)", noTarget),
                field("Nova tıkını rastgele kaydır (± px, 0-60)", novaJitter),
                row(6, summaryNow),
                help("Süre dolunca town ayarlıysa town atar, yoksa duraklar; telefona özet gelir. Hedef mob "
                        + "kuralı Farm'da \"Sadece Seçili Canavarlara Saldır\" açıkken çalışır."));

        profileList.setMaxWidth(Double.MAX_VALUE);
        profileList.setOnShowing(e -> refreshProfiles());
        profileList.setOnAction(e -> {
            if (profileList.getValue() != null) profileName.setText(profileList.getValue());
        });
        profileName.setPromptText("Profil adı");
        profileName.setPrefColumnCount(14);
        Button saveProfile = mini("Kaydet", () -> profileOp("kaydedildi", () -> ctx.saveNamedProfile(
                profileName.getText())));
        Button loadProfile = mini("Yükle", () -> profileOp("yüklendi", () -> ctx.loadNamedProfile(
                profileList.getValue() != null ? profileList.getValue() : profileName.getText())));
        Button deleteProfile = danger("Sil", () -> profileOp("silindi", () -> ctx.deleteNamedProfile(
                profileList.getValue() != null ? profileList.getValue() : profileName.getText())));
        profileResult.setWrapText(true);
        UiKit.Section profiles = section("safe.profiles", "Profiller", false,
                fieldWide("Kayıtlı profiller", profileList), fieldWide("Profil adı", profileName),
                row(6, saveProfile, loadProfile, deleteProfile), profileResult,
                help("Tüm ayarların (bar, pot, farm, TP, tamir, VIP, güvenlik) kopyasını adıyla saklayın; örneğin "
                        + "farm yeri ya da karakter başına bir profil. Örnek resimler ortak kalır."));
        refreshProfiles();
        node = page("Güvenlik", "", null, dry.node(), session.node(), watch.node(), notify.node(), box.node(),
                profiles.node());
    }

    private interface IoAction {
        void run() throws Exception;
    }

    private void profileOp(String done, IoAction op) {
        try {
            op.run();
            profileResult.setText("Profil " + done + ".");
        } catch (Exception e) {
            profileResult.setText("Olmadı: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
        refreshProfiles();
    }

    private void refreshProfiles() {
        String keep = profileList.getValue();
        profileList.getItems().setAll(ctx.profileNames());
        if (keep != null && profileList.getItems().contains(keep)) profileList.setValue(keep);
    }

    private static ImageView thumb() {
        ImageView v = new ImageView();
        v.setPreserveRatio(true);
        v.setSmooth(false);
        v.setFitHeight(28);
        return v;
    }

    private void learn(String kind, PointPick p) {
        Thread.ofVirtual().start(() -> {
            boolean ok = ctx.onAlarmAnchorPicked(kind, p.screen(), p.local(), p.frame());
            if (!ok) Platform.runLater(() -> watchLine.setText("Seçim ekran dışında, tekrar deneyin."));
        });
    }

    private void clear(String kind) {
        Thread.ofVirtual().start(() -> ctx.clearAlarmAnchor(kind));
    }

    private void openBlackBoxDir() {
        Path dir = ctx.blackBox().dir();
        Thread.ofVirtual().start(() -> {
            try {
                Files.createDirectories(dir);
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(dir.toFile());
                else Platform.runLater(() -> blackBoxInfo.setText("Klasör: " + dir));
            } catch (Exception e) {
                Platform.runLater(() -> blackBoxInfo.setText("Klasör: " + dir));
            }
        });
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        SafetyConfig s = p.safety();
        dryRun.setSelected(s.dryRun());
        blackBox.setSelected(s.blackBox());
        deathByHp.setSelected(s.deathByHp());
        freeze.setSelected(s.freezeCheck());
        freezeSeconds.setText(Integer.toString(s.freezeSeconds()));
        alerts.setSelected(s.alerts());
        tgToken.setText(s.telegramToken());
        tgChat.setText(s.telegramChatId());
        discord.setText(s.discordWebhook());
        deathCoords.setText(coords(s.deathAnchor()));
        dcCoords.setText(coords(s.disconnectAnchor()));
        deathThumb.setImage(ctx.alarmSample("death") == null ? null : toImage(ctx.alarmSample("death")));
        dcThumb.setImage(ctx.alarmSample("disconnect") == null ? null : toImage(ctx.alarmSample("disconnect")));
        SessionConfig ss = p.session();
        maxMinutes.setText(Integer.toString(ss.maxMinutes()));
        stopAt.setText(ss.stopAt());
        summaryMinutes.setText(Integer.toString(ss.summaryMinutes()));
        noTarget.setText(Integer.toString(ss.noTargetSeconds()));
        novaJitter.setText(Integer.toString(ss.novaJitterPx()));
        photos.setSelected(ss.alertPhotos());
        commands.setSelected(ss.telegramCommands());
        if (blackBoxInfo.getText().isEmpty()) blackBoxInfo.setText("Klasör: " + ctx.blackBox().dir());
    }

    private static String coords(Point2D p) {
        return p == null ? "(seçilmedi)" : "(" + p.x() + ", " + p.y() + ")";
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        SafetyConfig s = p.safety();
        SessionConfig ss = p.session();
        p = p.withSession(ss.withLimits((int) parseD(maxMinutes.getText(), ss.maxMinutes()), stopAt.getText())
                .withSummaryMinutes((int) parseD(summaryMinutes.getText(), ss.summaryMinutes()))
                .withNoTargetSeconds((int) parseD(noTarget.getText(), ss.noTargetSeconds()))
                .withNovaJitterPx((int) parseD(novaJitter.getText(), ss.novaJitterPx()))
                .withAlertPhotos(photos.isSelected())
                .withTelegramCommands(commands.isSelected()));
        push(p.withSafety(s.withDryRun(dryRun.isSelected())
                .withBlackBox(blackBox.isSelected())
                .withDeathByHp(deathByHp.isSelected())
                .withFreezeCheck(freeze.isSelected(), (int) parseD(freezeSeconds.getText(), s.freezeSeconds()))
                .withAlerts(alerts.isSelected())
                .withTelegram(tgToken.getText(), tgChat.getText())
                .withDiscordWebhook(discord.getText())));
    }

    /** Live refresh: dry-run feed and the watch readings. */
    public void showLive(List<String> dryLines, long dryTotal, AppContext.WatchPreview w) {
        dryFeed.getChildren().clear();
        if (dryLines.isEmpty()) dryFeed.getChildren().add(muted("Henüz yakalanan girdi yok."));
        for (String l : dryLines) dryFeed.getChildren().add(new Label(l));
        dryCount.setText(dryRun.isSelected() ? "Yutulan girdi: " + dryTotal : "Kapalı: girdiler oyuna gidiyor.");
        StringBuilder b = new StringBuilder();
        b.append("HP ").append(w.hp().isPresent() ? "%" + Math.round(w.hp().getAsDouble() * 100) : "kalibre değil");
        if (ctx.profile().safety().deathAnchor() != null) b.append("  ·  ölüm %").append(Math.round(w.death() * 100));
        if (ctx.profile().safety().disconnectAnchor() != null) {
            b.append("  ·  kopma %").append(Math.round(w.disconnect() * 100));
        }
        if (w.stillSeconds() > 0) b.append("  ·  değişmeyen ").append(w.stillSeconds()).append(" sn");
        GameWatch.Alarm a = w.raised();
        if (a != null) b.append("  ·  SON ALARM: ").append(a.text());
        watchLine.setText(b.toString());
        String st = ctx.profile().session().stopAt();
        boolean badTime = !st.isEmpty() && ctx.profile().session().stopAtMinutes() < 0;
        statsLine.setText("Oturum: " + ctx.statusLine() + (badTime ? "  ·  saat biçimi SS:dd olmalı" : ""));
    }
}
