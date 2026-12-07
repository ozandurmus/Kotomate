package com.kotomate.app.ui;

import com.kotomate.app.AppContext;
import com.kotomate.core.config.ProfileConfig.PartyMember;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.kotomate.app.ui.UiKit.*;

/** Mage TP page: chat-triggered teleport settings and the party slot list. */
public final class MageTpView extends ProfileView {
    private final CheckBox tpEnabled = new CheckBox("Chat TP (Oto Çekme) Aktif");
    private final ComboBox<String> tpBar = combo(BAR_KEYS);
    private final ComboBox<String> tpSlot = combo(SLOTS);
    private final TextField tpCooldown = new TextField();
    private final TextField tpCast = new TextField();
    private final CheckBox tpReturn = new CheckBox("TP sonrası ana bara dön");
    private final TextField tpWords = new TextField();
    private final Label chatCoords = new Label("(seçilmedi)");
    private final Label partyCoords = new Label("(seçilmedi)");
    private final Label partyCheck = new Label();
    private final TextField memberNick = new TextField();
    private final VBox memberList = new VBox(8);
    private final Node node;

    public MageTpView(AppContext ctx, Consumer<Profile> sink, Runnable onPickChatRegion,
                      Consumer<String> onPickPartySlot) {
        this(ctx, sink, onPickChatRegion, onPickPartySlot, null);
    }

    public MageTpView(AppContext ctx, Consumer<Profile> sink, Runnable onPickChatRegion,
                      Consumer<String> onPickPartySlot, Runnable onPickPartyRegion) {
        super(ctx, sink);
        tpCooldown.setPrefColumnCount(6);
        tpCast.setPrefColumnCount(6);
        tpWords.setPrefColumnCount(24);
        memberNick.setPromptText("Nick");
        memberNick.setPrefColumnCount(12);
        tpEnabled.setOnAction(e -> commit());
        tpReturn.setOnAction(e -> commit());
        tpBar.setOnAction(e -> commit());
        tpSlot.setOnAction(e -> commit());
        onCommit(tpCooldown, this::commit);
        onCommit(tpCast, this::commit);
        onCommit(tpWords, this::commit);

        Button pickChat = tonal("Chat Bölgesi Seç (Ekrandan)", () -> {
            if (onPickChatRegion != null) onPickChatRegion.run();
        });
        VBox general = card(title("Mage TP"), tpEnabled,
                row(10, new Label("TP Bar"), tpBar, new Label("Slot"), tpSlot,
                        new Label("Üye kilidi (ms, en az 15000)"), tpCooldown,
                        new Label("Büyü süresi (ms)"), tpCast, tpReturn),
                row(10, new Label("Tetik Kelimeler"), tpWords),
                row(10, pickChat, chatCoords));

        Button addByName = tonal("Sadece Nick ile Ekle (OCR)", () -> {
            String nick = memberNick.getText() == null ? "" : memberNick.getText().strip();
            if (nick.isEmpty()) return;
            memberNick.clear();
            Thread.ofVirtual().start(() -> ctx.addPartyMemberByName(nick));
        });
        Button addMember = tonal("İsmi Ekrandan Seç & Ekle", () -> {
            String nick = memberNick.getText() == null ? "" : memberNick.getText().strip();
            if (nick.isEmpty() || onPickPartySlot == null) return;
            onPickPartySlot.accept(nick);
            memberNick.clear();
        });
        Button pickParty = tonal("Parti Listesi Bölgesi Seç", () -> {
            if (onPickPartyRegion != null) onPickPartyRegion.run();
        });
        Button readParty = tonal("İsimleri Oku (Test)", () -> {
            partyCheck.setText("Okunuyor…");
            Thread.ofVirtual().start(() -> {
                AppContext.PartyPreview pp = ctx.previewParty();
                javafx.application.Platform.runLater(() -> partyCheck.setText(describe(pp)));
            });
        });
        Button findNames = tonal("Listeden İsimleri Bul (Tek Tıkla Ekle)", () -> {
            partyCheck.setText("İsimler aranıyor…");
            Thread.ofVirtual().start(() -> {
                List<AppContext.DetectedName> found = ctx.detectPartyNames();
                javafx.application.Platform.runLater(() -> {
                    partyCheck.setText(found.isEmpty()
                            ? "Listede isim bulunamadı (önce parti listesi bölgesini seçin, liste açık olsun)."
                            : found.size() + " isim bulundu.");
                    if (!found.isEmpty()) showDetected(found);
                });
            });
        });
        partyCheck.setWrapText(true);
        Button pull = new Button("Tüm Partiyi Çek (PT Çek)");
        pull.getStyleClass().add("km-pill");
        pull.setOnAction(e -> ctx.pullParty());
        VBox members = card(title("Parti Üyeleri"),
                muted("1) Parti listesi bölgesini bir kez seçin. 2) \"Listeden İsimleri Bul\" ile bütün isimleri"
                        + " tek seferde ekleyin (nick'leri kontrol edin). TP anında isim listede aranır ve hangi"
                        + " sıradaysa o satıra tıklanır; emin olunamazsa TP atlanır."),
                row(10, pickParty, partyCoords, findNames, readParty), partyCheck,
                row(10, new Label("Nick"), memberNick, addMember, addByName),
                memberList, pull);
        node = scroll(new VBox(12, general, members));
    }

    @Override
    public Node node() {
        return node;
    }

    @Override
    protected void show(Profile p) {
        TpConfig t = p.tp();
        tpEnabled.setSelected(t.enabled());
        tpBar.setValue(t.tpBarKey());
        tpSlot.setValue(slotLabel(t.tpSlotKey()));
        tpCooldown.setText(Long.toString(t.cooldownMs()));
        tpCast.setText(Long.toString(t.castMs()));
        tpReturn.setSelected(t.returnToMainBar());
        tpWords.setText(String.join(", ", t.triggerWords()));
        Rect cr = t.chatRegion();
        chatCoords.setText(cr == null ? "(seçilmedi)"
                : "(" + cr.x() + "," + cr.y() + " " + cr.width() + "×" + cr.height() + ")");
        Rect pr = t.partyRegion();
        partyCoords.setText(pr == null ? "(seçilmedi)"
                : "(" + pr.x() + "," + pr.y() + " " + pr.width() + "×" + pr.height() + ")");
        rebuildMemberList(t.members());
    }

    /** Lists the names found in the party list; the user checks the nicks and adds them all with one click. */
    private void showDetected(List<AppContext.DetectedName> found) {
        javafx.stage.Stage dlg = new javafx.stage.Stage();
        dlg.setTitle("Parti listesinde bulunan isimler");
        VBox rows = new VBox(8);
        List<TextField> fields = new ArrayList<>();
        List<CheckBox> picks = new ArrayList<>();
        for (AppContext.DetectedName d : found) {
            javafx.scene.image.ImageView img = new javafx.scene.image.ImageView(toImage(d.crop()));
            img.setFitHeight(d.height() * 2.0);
            img.setPreserveRatio(true);
            img.setSmooth(false);
            TextField nick = new TextField(d.guess());
            nick.setPromptText("Nick (boşsa eklenmez)");
            nick.setPrefColumnCount(16);
            CheckBox add = new CheckBox("Ekle");
            add.setSelected(!d.guess().isBlank());
            nick.textProperty().addListener((o, a, b) -> add.setSelected(!b.isBlank()));
            fields.add(nick);
            picks.add(add);
            rows.getChildren().add(row(10, img, nick, add));
        }
        Label help = new Label("Nick'ler OCR tahminidir; sohbette yazılan nick ile aynı olmalı. Gerekirse düzeltin.");
        help.setWrapText(true);
        Button ok = new Button("Seçilenleri Ekle");
        ok.setDefaultButton(true);
        ok.setOnAction(e -> {
            List<String> nicks = new ArrayList<>();
            for (int i = 0; i < fields.size(); i++) nicks.add(picks.get(i).isSelected() ? fields.get(i).getText() : "");
            Thread.ofVirtual().start(() -> ctx.addDetectedNames(found, nicks));
            dlg.close();
        });
        Button cancel = new Button("İptal");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> dlg.close());
        VBox box = new VBox(12, help, rows, row(10, ok, cancel));
        box.setPadding(new javafx.geometry.Insets(14));
        dlg.setScene(new javafx.scene.Scene(new javafx.scene.control.ScrollPane(box), 520, Math.min(640, 140 + 44 * found.size())));
        if (node.getScene() != null) dlg.initOwner(node.getScene().getWindow());
        dlg.show();
    }

    private static javafx.scene.image.Image toImage(com.kotomate.vision.CapturedFrame f) {
        javafx.scene.image.WritableImage img = new javafx.scene.image.WritableImage(f.width(), f.height());
        var w = img.getPixelWriter();
        for (int y = 0; y < f.height(); y++) {
            for (int x = 0; x < f.width(); x++) {
                w.setArgb(x, y, 0xFF000000 | (f.red(x, y) << 16) | (f.green(x, y) << 8) | f.blue(x, y));
            }
        }
        return img;
    }

    private static String describe(AppContext.PartyPreview pp) {
        String found = "Listede bulunan üyeler: "
                + (pp.foundNicks().isEmpty() ? "yok (bölge seçili mi, parti listesi açık mı?)"
                : String.join(", ", pp.foundNicks()));
        String ocr = !pp.ocrAvailable() ? "OCR (Tesseract) yok; sadece nick ile eklenen üyeler bulunamaz."
                : pp.lines().isEmpty() ? "OCR bölgede yazı okuyamadı."
                : "OCR'ın okuduğu: " + String.join(" | ", pp.lines());
        return found + "\n" + ocr;
    }

    private void commit() {
        if (refreshing()) return;
        Profile p = ctx.profile();
        TpConfig t = p.tp();
        List<String> words = new ArrayList<>();
        for (String w : tpWords.getText().split(",")) {
            if (!w.isBlank()) words.add(w.trim());
        }
        push(p.withTp(t.withEnabled(tpEnabled.isSelected())
                .withSlot(valueOr(tpBar, t.tpBarKey()), slotKey(tpSlot, t.tpSlotKey()))
                .withReturnToMainBar(tpReturn.isSelected())
                .withCooldownMs((long) parseD(tpCooldown.getText(), t.cooldownMs()))
                .withCastMs((long) parseD(tpCast.getText(), t.castMs()))
                .withTriggerWords(words)));
    }

    private void rebuildMemberList(List<PartyMember> members) {
        memberList.getChildren().clear();
        if (members.isEmpty()) memberList.getChildren().add(muted("Henüz parti üyesi eklenmedi"));
        for (int i = 0; i < members.size(); i++) {
            final int idx = i;
            PartyMember m = members.get(i);
            Label nick = new Label(m.nick());
            nick.setMinWidth(120);
            CheckBox on = new CheckBox("Aktif");
            on.setSelected(m.enabled());
            on.setOnAction(e -> {
                if (refreshing()) return;
                Profile p = ctx.profile();
                List<PartyMember> list = new ArrayList<>(p.tp().members());
                if (idx >= list.size()) return;
                PartyMember cur = list.get(idx);
                list.set(idx, new PartyMember(cur.nick(), cur.slotX(), cur.slotY(), on.isSelected()));
                push(p.withTp(p.tp().withMembers(list)));
            });
            String where = ctx.hasPartyNameSample(m.nick()) ? "✓ isim örneği var"
                    : "⚠ ismi yeniden seçin (sadece yazı)";
            memberList.getChildren().add(row(10, nick, new Label(where), on,
                    danger("Sil", () -> ctx.removePartyMember(idx))));
        }
    }
}
