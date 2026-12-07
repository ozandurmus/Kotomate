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
        partyCheck.setWrapText(true);
        Button pull = new Button("Tüm Partiyi Çek (PT Çek)");
        pull.getStyleClass().add("km-pill");
        pull.setOnAction(e -> ctx.pullParty());
        VBox members = card(title("Parti Üyeleri"),
                muted("1) Parti listesi bölgesini bir kez seçin (tüm isimleri kapsayacak şekilde). 2) Nick yazıp"
                        + " \"İsmi Ekrandan Seç\" ile listedeki ismin yazısını çevreleyin. TP anında isim listede"
                        + " aranır ve hangi sıradaysa o satıra tıklanır; bulunamazsa TP atlanır."),
                row(10, pickParty, partyCoords, readParty), partyCheck,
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
