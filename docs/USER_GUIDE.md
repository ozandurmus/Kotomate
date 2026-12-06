# Kotomate — User Guide

How to install, calibrate and run Kotomate, plus a step-by-step plan for the first live test.
UI labels are quoted in Turkish exactly as they appear in the app.

## 1. How it works (30 seconds)

```
Screen capture (every 100 ms) → read HP/MP bars + match mob nameplate → modules decide → key/mouse actions
```

- **Capture:** the whole screen is captured ~10 times per second.
- **Vision:** the HP and MP bars are read as a fill ratio (0–100 %) inside the regions you calibrated,
  using the bar colour learned during calibration. Mob nameplates are matched with OpenCV inside a
  search region around the nameplate you picked.
- **Modules:** `HP Pot`, `MP Pot`, `Farm` (Z + skill combo + Nova clicks), `Mage TP` (chat OCR),
  `Rpr & Değiştir` (broken weapon) and `VIP Kasa` (inventory dump) add actions to a priority queue. One worker presses the keys with human-like 40–90 ms hold times.
- **Safety:** `F12` pauses everything instantly: the queue is cleared, held keys and mouse buttons are
  released, and a running multi-step action (VIP dump, item swap) stops at its next step. Long actions let
  a pending HP/MP potion run between their steps. When HP stays at or under the crit threshold for 3
  frames, only the potion modules keep running; if it is still critical after 10 s everything pauses.
  Start is refused while setup is incomplete.

Settings are saved automatically to `~/.kotomate/profile.properties`; calibration images go to
`~/.kotomate/templates/`. Delete that folder to start from scratch.

## 2. Install / start

### Windows (portable EXE)
1. Download `Kotomate-Windows-x64.zip` from the GitHub Actions run (`Windows Portable EXE`) and unzip it.
2. Run `Kotomate\Kotomate.exe`. Java is bundled; nothing to install. A console window opens next to the
   app and shows the log — keep it open during the test.
3. **If the game runs as administrator, start `Kotomate.exe` as administrator too** (right-click →
   *Run as administrator*). Otherwise Windows silently drops the key presses sent to the game.
4. Optional, for `Mage TP`: install Tesseract OCR to `C:\Program Files\Tesseract-OCR\`.

### macOS
1. Open `dist/Kotomate.app` (or run `./run_kotomate.command` from the repo).
2. Grant permissions in *System Settings → Privacy & Security*:
   - **Screen Recording** — without it, captures do not contain other apps' windows and every bar reads 0 %.
   - **Accessibility** — needed to send keys/mouse and for the global `F12` hotkey.
   Restart Kotomate after granting.
3. Optional, for `Mage TP`: `brew install tesseract`.

## 3. The window

| Area | What it shows |
|---|---|
| Top bar | `Kotomate`, amber `KURU ÇALIŞTIRMA` chip while dry run is on, state chip (`HAZIR` / `İZLİYOR` / `EYLEMDE` / `DURAKLATILDI`), `▶ BAŞLAT` / `■ DURDUR`, `Duraklat (F12)` / `Devam` |
| Vitals strip | Live HP / MP bars and %, queue size, frame counter (`Önizleme` while stopped) |
| Red / amber banner | Red = blocks start, amber = warning. Disappears once fixed. |
| Sidebar | `Farm`, `Autopot`, `Mage TP`, `Rpr & Değiştir`, `VIP Kasa`, `Güvenlik`. Green dot = module running. |
| `GÖRÜNÜM` | `Mini HUD` (always-on-top draggable status) and `Bölgeleri Göster` (frames the calibrated regions on screen) |

## 4. Calibration (do this once per resolution / UI layout)

Put the game in the window mode and resolution you will play with. If you change resolution or move the
game window, calibrate again.

### HP and MP bars — `Autopot`
1. Fill HP and MP first: the bar colour is learned from the selected pixels, so a full bar gives the best result.
2. Click `Ekrandan HP Barı Seç`. A screenshot opens: drag a tight rectangle **over the coloured part of the
   HP bar only** (no frame, no text). `Enter` / `Kaydet` saves, `Esc` / `İptal` cancels.
3. Repeat with `Ekrandan MP Barı Seç`.
4. Check the **`CANLI ÖNİZLEME`** box in each card: it shows the live screen crop of the region and the
   value being read (`Canlı okuma: %…`). Drink a potion / take damage in game and watch the value follow.
   If the crop is not the bar, or the value does not move, calibrate again.

### Mobs — `Farm`
1. Target a mob in game so its nameplate is visible.
2. `+ Canavar İsmi Seç (Ekrandan)` → drag around the nameplate text → give it a name → save.
3. Repeat for every mob you want to farm. Each mob row can be toggled `Aktif` or deleted.
4. Turn on `Sadece Seçili Canavarlara Saldır` to attack only these mobs.

### Nova points (optional, area skills)
`+ Nova Noktası Seç (Ekrandan)` → click where the AoE should land. Add several points to rotate.
Mark a skill as `Alan` so it clicks the next point after the key press.

### Mage TP (optional)
1. `Chat Bölgesi Seç (Ekrandan)` → drag around the chat text area.
2. Type a nick, `Parti Slotu Seç & Ekle` → click that member's party slot. Repeat per member.
3. Trigger words default to `tp, tptp, 4444`.

### Inventory check (needed by Rpr & Değiştir and VIP Kasa)
The weapon icon and the bag slots are only visible while the inventory is open. Both modules therefore
need to know whether it is open:
1. Open the inventory. In the `Envanter Kontrolü` card (on both pages) press `Envanter Referansı Seç`
   and click a spot of the inventory window that never changes (title text, a frame corner) — not a slot.
2. The live line shows `Envanter: AÇIK / KAPALI`. Close and reopen the inventory and check it follows.
While the inventory is closed nothing is measured. With `Envanter kapalıysa I ile aç` on, the modules
open it with `I` for a short check now and then (repair every 30 s, VIP auto mode every 60 s) and close
it again; a VIP dump always opens it first and is skipped if it does not open.

### Minör, pot bitince and town — `Autopot`
- **Minör** card: Minor Healing (mage) as a third potion: bar, slot, HP %, cooldown and `Min MP %`
  (no Minör while MP is below that, so the MP is kept for the farm skills).
- **Pot Bitince / Town** card:
  - `Pot bitti kontrolü`: when HP (or MP) stays under its pot threshold for a while (at least 8 s, or 4 pot
    cooldowns) without ever rising, the pots are taken as finished. Then, per `Pot bitince`:
    `Uyar (sesli + bildirim)` beeps and alerts; `Town at ve duraklat` presses the town slot and pauses;
    `Saldırıyı kes (pot devam)` stops the farm skills but keeps drinking, until `Devam` / `F11`.
  - `Otomatik town`: HP at or below the % for two readings → town and pause (like MRX's "Otomatik Town Aç").
  - Town = `Town barı` + `Town slotu` (empty slot = bar key only), then the optional `Town Noktası` click
    (e.g. the town button of a dialog). Without a town setup the bot only pauses.

### Rpr & Değiştir (optional)
A broken item gets a red tint on its icon. The module measures the share of red pixels in a small square
around the equipped weapon.
1. `Silah Slotunu Seç (Ekrandan)` → click the **centre** of the equipped weapon icon (character window
   or wherever the weapon is visible while you farm).
2. Watch `CANLI ÖNİZLEME`: `Kırmızı %… → SAĞLAM / KIRIK`. Note the value with a healthy and with a broken
   weapon and put `Kırık eşiği (%)` between the two (default 70 %).
3. `Tamir`: the bar / slot of the repair hammer. On a break it is pressed once.
4. `Yedek İtemler` (optional): open the inventory, `+ Yedek İtem Seç (Ekrandan)` → click each backup item.
   If the weapon is still broken after `Bekleme (ms)`, the next backup that is **not** broken itself is
   equipped (right-click), in turn. `Envanter kapalıysa I ile aç, işten sonra kapat` opens the inventory
   only when it is closed and restores it afterwards. `Listeyi Şimdi Giy` equips the whole list once
   (classic "item change"; only while running).

**Recovery Silahı (HP / MP'ye göre)** (on the same page): wear a recovery weapon (e.g. an MP staff) while
the bar is low and the main weapon again once it is high (`Düşükse` / `Yüksekse`, with a gap between, so it does
not flip back and forth). `Yedek Silah Slotu` = where the recovery weapon sits in the inventory; it is
equipped by right-click, or with `Sürükleyerek` by drag to the worn slot. `Ana Silah Örneği` / `Recovery Silah
Örneği` (optional, picked on the worn slot while each is worn) let the bot see which weapon is worn and fix a
change you made by hand. Needs the inventory reference (it opens the inventory with `I` when closed).

### VIP Kasa (optional)
1. Open the inventory. `1. Slotu Seç` → centre of the top-left slot; `28. Slotu Seç` → centre of the
   bottom-right slot. The 7×4 grid and the sample size are computed (`Slot aralığı: …`).
2. `VIP Butonunu Seç` → the button that opens VIP storage.
3. If the inventory moves when the VIP window opens: open it and use `VIP Açıkken 1. Slotu Seç`.
4. `Boş Slot Örneği Al` → click an **empty** inventory slot. This sample is how "empty" is recognised.
5. `Korumalı Slotlar`: click the slots that must never be deposited (pots, hammer, TP…) → they turn orange.
6. Mode: `Otomatik` dumps when the `Kontrol slotu` (default 28) is no longer empty — the inventory must be
   visible for this; `Süreli` dumps every `Süre (dk)` minutes.
7. A dump: open the inventory if needed → click VIP button → right-click every non-protected, non-empty
   slot → `Esc`.
   `Her slottan sonra Enter` is only for stack-count dialogs: without a dialog `Enter` opens the chat.

### Güvenlik (safety tools)
- **Kuru Çalıştırma** — the bot watches and decides as usual but sends nothing to the game; every key and
  click it would send is listed on this page (and in the log). Use it for the first live session. Note: in dry
  run the inventory is never really opened, so repair / VIP report "Envanter açılamadı".
- **Kara Kutu** — keeps the last ~5 s of screen (half size, 2 frames/s) and the last 300 log lines in memory.
  On crit HP, `F12`, death, disconnect, a frozen screen or a failed inventory open it writes them to
  `~/.kotomate/blackbox/<time>-<reason>/` (`frame-NN.png`, `events.txt`). At most one automatic dump per 30 s;
  the newest 20 are kept. `Şimdi Kaydet` writes one by hand, `Klasörü Aç` opens the folder.
- **Session log** — every run (Start → Stop) writes `~/.kotomate/logs/session-<time>.log`
  (Windows: `C:\Users\<name>\.kotomate\logs`), always on, newest 30 kept. One line per event:
  `GÖRDÜ` (bars in 5% steps and the recognised mob, only when they change), `EYLEM` (action started /
  finished / cut short, with ms), `GİRDİ` (every key and click really sent to the game, with coordinates),
  `LOG` / `UYARI` (pauses, alarms, TP chat triggers, errors). Dry-run inputs appear as `KuruCalistirma` lines.
- **Ölüm ve Kopma** — the bot pauses when
  - HP stays empty for 3 s (`HP 3 sn boyunca boşsa ölüm say`, needs a calibrated HP bar),
  - the picture does not change for `N` seconds (`Ekran donarsa durdur`, default 30): game hung, minimised,
    covered or closed,
  - optional: a learned death or disconnect window is on screen for 3 frames. Pick a fixed part of that window
    (`Ölüm Penceresini Seç` / `Kopma Penceresini Seç`) the first time you see it.
  After an alarm the bot stays paused; `Devam` resets the watch.
- **Telefona Bildirim** — with `Bildirim gönder` on, death, disconnect, frozen screen, crit HP longer than 10 s
  and a failed inventory open send a message (each kind at most once a minute).
  - Telegram: create a bot with @BotFather, paste its token, write any message to your bot, then press
    `Chat ID Bul`.
  - Discord: channel settings → Integrations → Webhooks → copy the URL.
  - `Test Gönder` sends a test message and shows the result per channel. The token / webhook is stored in plain
    text in `~/.kotomate/profile.properties`.

- **Oturum** — `En çok … dk çalış` and / or `saat SS:dd olunca dur` end the run: town if set up, else
  pause, and a summary goes to the phone. `Her … dk telefona özet gönder` sends the stats regularly.
  `Hedef mob … sn görülmezse duraklat` (only with `Sadece Seçili Canavarlara Saldır` on the Farm page): no mob recognised for that long
  → pause and alert. `Nova tıkı rastgele ± … piksel` moves every nova click a little (0-60). `Bildirimlere
  ekran görüntüsü ekle` attaches the current screen to alerts. The line under the card shows the live stats
  (pots per hour, skills, TP, repairs, alarms).
- **Telegram komutları** — write to your bot: `/durum` (state, stats and a screenshot), `/duraklat` (like
  F12), `/devam` (like F11, only while the bot runs), `/ekran` (screenshot). Only the configured Chat ID is
  obeyed; messages written while the option was off are ignored.
- **Profiller** — save the whole setup under a name (e.g. per farm spot or character) and load it later;
  `Yükle` makes it the active profile. Saved under `profiles/` next to `profile.properties`; samples (PNG) are
  shared.

## 5. Settings reference

| Setting | Meaning |
|---|---|
| `Aktif` | Module on/off (saved immediately) |
| `Skill Bar` / `Slot` | Which `F1–F8` bar and `1–0` slot the potion/skill sits on |
| `Ana bara dön` | After pressing a slot on another bar, switch back to `Ana Skill Bar` |
| `Eşik (%)` | Drink when the bar is **below** this percentage |
| `Bekleme (ms)` | Minimum time between two uses |
| `Kritik eşik (%)` | With `Kritik Can Güvenliği` on, HP at or below this (3 frames) stops everything but potions; after 10 s it pauses |
| `Z Hızı (ms)` | How often `Z` (next target) is pressed |
| `Skill Hızı (ms)` | Minimum gap between two combo skills |
| Combo order | Top = highest priority; the first enabled skill that is off cooldown is used |
| `Nova Sonrası S+W İptal` | Presses `S` then `W` after an area-skill click |
| `Kırık eşiği (%)` | Red share around the weapon at or above which it counts as broken |
| `Kutu (px)` | Side of the square sampled around the weapon centre |
| `Boş benzerliği (%)` | A slot at or above this similarity to the empty sample counts as empty |
| `Adım arası (ms)` | Wait between VIP clicks; raise it on a slow PC or connection |

Press `Enter` or leave a number field to apply it.

## 6. Running

1. `▶ BAŞLAT`. If a red banner/dialog appears, fix what it lists (usually: calibrate HP/MP, or turn the
   related module off). Amber warnings ask for confirmation.
2. Click into the game window so it has keyboard focus.
3. `F12` = emergency pause (works while the game has focus). `F11` or `Devam` resumes. `F10` starts / stops.
   Why the bot paused is shown in red in the status line.
4. `■ DURDUR` stops completely (queue cleared, keys released).

## 7. First live test plan

Do the steps in order; only go on when the current one behaves.

1. **Permissions / launch** — app opens, log console visible (Windows), no red errors.
   Turn on `Güvenlik → Kuru çalıştırma` for steps 4–12 first: watch the listed keys / clicks, then repeat the
   step with dry run off.
2. **Bar reading** — calibrate HP/MP, watch `CANLI ÖNİZLEME` follow the in-game bars.
3. **Regions** — `Bölgeleri Göster`: the red/blue frames must sit exactly on the bars.
4. **F12** — turn every module off, `▶ BAŞLAT`, click into the game, press `F12` → state chip `DURAKLATILDI`.
5. **HP pot only** — enable `HP Pot` with a high threshold (e.g. 90 %), take damage, confirm one potion
   per `Bekleme` period, then set the real threshold.
6. **MP pot** — same for MP.
7. **Crit guard** — set `Kritik eşik` just under current HP in a safe place: farm keys stop, potions go
   on, and after 10 s the state chip shows `DURAKLATILDI`.
8. **Farm, Z only** — farm on, all skills off, `Z Aktif`: targeting cycles.
9. **Farm combo** — enable one skill at a time; then `Sadece Seçili Canavarlara Saldır` with your mobs.
10. **Nova / TP** — only after everything above is stable.
11. **Inventory check** — pick the reference, then open / close the inventory and watch `AÇIK / KAPALI`.
    **Rpr & Değiştir** — read the live red % with a healthy and a broken weapon, set the threshold, then test
    with the hammer only before adding backup items.
12. **VIP Kasa** — protect pots / hammer first, then `Şimdi Boşalt` once while watching; only then `Aktif`.
13. **Hotkeys** — `F12` pauses, `F11` resumes, `F10` starts / stops while the game has focus.
14. **Minör** — with Minör on and HP under its %, Minör is pressed only while MP is above `Min MP %`.
15. **Pot bitti / town** — empty the HP pot slot in a safe place with `Pot bitince = Uyar`: after ~8 s a beep
    and the message. Then try `Town at ve duraklat` once with the town slot set; then `Otomatik town` with a
    high % in a safe place.
16. **Recovery silahı** — with dry run first (check the listed right-click / drag point), then for real:
    MP under `Düşükse` → recovery weapon worn, above `Yüksekse` → main weapon back.
17. **Telefon** — `Test Gönder`, then a summary (`Özet Gönder`), then `/durum` and `/duraklat` from Telegram.
18. **Oturum** — `En çok 2 dk çalış`: after 2 minutes the bot ends the run by itself.

Write down for each step: works / does not work + what the log console says.

## 8. Troubleshooting

- **Windows display scaling:** use 100 % scaling (Settings → Display → Scale) and run the game on the primary
  monitor; with 125 % / 150 % the picked points and the captured screen do not line up.

| Symptom | Fix |
|---|---|
| Start refused, red banner | Do what the banner says (calibrate, or disable the module) |
| HP/MP always 0 % (macOS) | Screen Recording permission missing → grant and restart |
| Live preview shows the wrong spot | Game window moved / resolution changed → calibrate again |
| Bars read but no keys reach the game (Windows) | Run `Kotomate.exe` as administrator |
| `F12` does nothing | macOS: Accessibility permission. Use the `Duraklat` button meanwhile |
| Mob never matched | Re-pick the nameplate tighter; make sure the mob row is `Aktif` |
| `Mage TP` never triggers | Install tesseract; re-pick a chat region that contains only chat text |
| Repair never triggers | Re-pick the weapon centre; compare the live red % healthy vs broken; check `Envanter: AÇIK` |
| `Envanter` always `KAPALI` | Re-pick the reference on a fixed part of the open inventory window, not a slot |
| VIP clicks miss the slots | Pick `VIP Açıkken 1. Slotu Seç`; raise `Adım arası (ms)` |
| VIP dumps although bag is not full | Retake `Boş Slot Örneği Al`; lower `Boş benzerliği (%)` slightly |
| Bot paused by itself | `Güvenlik` shows the last alarm; the black-box folder has the frames and log of that moment |
| Paused with "Ekran donmuş" while standing still | Raise the seconds or turn `Ekran donarsa durdur` off |
| No phone message | `Test Gönder`; Telegram needs a message to the bot before `Chat ID Bul` works |
| Want a clean start | Close the app and delete `~/.kotomate/` |
