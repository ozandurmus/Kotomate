# project/QUEUE.md — Kotomate Parallel Development Queue

Tasks are grouped into waves where parallel lanes own **disjoint file sets** so Claude Code workers can run concurrently without merge conflicts. See [docs/DESIGN_REVIEW_2026_12_05.md](../docs/DESIGN_REVIEW_2026_12_05.md) for frozen contracts.

## Wave 1 — P0 Stabilization & CI (Parallel Safe — 4 Disjoint Lanes)

- [x] **`p0-runtime-wiring`**
  - **Scope:** Fix startup crash & silent zero-action bugs: `ModuleConfig` `key=value` parser (`bar` / `module` lines) + `modules.conf` + fix `modules()` recursion; fix `SnapshotBuilder` `double` storage (no `String.format`); fix `FSM` `PAUSED` gating on `ActionQueued`; fix `Debouncer` `Long.MIN_VALUE` overflow; fix `TemplateLoader` & `AppContext` `file://` / `jar://` + `~/.kotomate/templates` loading, mutable `VisionEngine` lists, `CopyOnWriteArrayList` `referenceFrames`, and clean `ModuleConfig` wiring.
  - **Files:** `kotomate-core/.../ModuleConfig.java`, `kotomate-core/.../SnapshotBuilder.java`, `kotomate-core/.../FSM.java`, `kotomate-vision/.../Debouncer.java`, `kotomate-vision/.../TemplateLoader.java`, `kotomate-app/.../AppContext.java`, `kotomate-app/src/main/resources/modules.conf`

- [x] **`p0-vision-stability`**
  - **Scope:** Fix `TemplateMatcher` native OpenCV memory leak (`try-with-resources` for `DoublePointer`, `Point`, `Mat mask` + single `Mat src` conversion per frame). Introduce `TemplateRef(name, frame)` and `VisionResult(frameTimestampMs, bars, templateMatches, anchorHits)` returned by `VisionEngine.analyze(...)` (using `Map<String, Double>` for `bars`, `"hp"` key). Fix `VisionEngine` mutable lists, side-effect-free `analyze`, and `AnchorMatcher.matches` filtering. Update `MainWorker` to single-pass `VisionResult` + FSM state gating + `volatile` fields.
  - **Files:** `kotomate-vision/.../VisionResult.java`, `kotomate-vision/.../TemplateRef.java`, `kotomate-vision/.../TemplateMatcher.java`, `kotomate-vision/.../VisionEngine.java`, `kotomate-vision/.../AnchorMatcher.java`, `kotomate-app/.../MainWorker.java`

- [x] **`p0-calibration-ui-fix`**
  - **Scope:** Fix `CalibrationDialog` duplicate `canvas` child crash, attach overlay to `MainWindow` `StackPane` root, capture preview frame on virtual thread while overlay is hidden, fix double-offset crop coordinates, replace fragile double-click with `Enter`/buttons (`Kaydet`/`İptal`), fix `FrameSaver` to `~/.kotomate/templates` (`-Dkotomate.templates.dir`, `Locale.ROOT`, closed `Files.list`), guard `MainWindow` `updateStatus`/`onCalibrated` on JavaFX thread (`Platform.runLater`), untrack `kotomate-app/dependency-reduced-pom.xml`.
  - **Files:** `kotomate-app/.../CalibrationDialog.java`, `kotomate-app/.../FrameSaver.java`, `kotomate-app/.../MainWindow.java`, `kotomate-app/.../Main.java`, `kotomate-app/dependency-reduced-pom.xml` (`git rm --cached`)

- [x] **`p2-cross-platform-ci`** (promoted to Wave 1)
  - **Scope:** Add OS-activated Maven profiles (`macosx-arm64`, `windows-x86_64`, `linux-x86_64`) in root `pom.xml` for JavaCPP OpenCV/OpenBLAS and add `.github/workflows/ci.yml` running `mvn -B test` on `ubuntu-latest` with Temurin JDK 21.
  - **Files:** `pom.xml`, `.github/workflows/ci.yml`

## Wave 1.5 — P0 Unit & Replay Tests (After Wave 1 Merge)

- [x] **`p0-unit-tests-baseline`**
  - **Scope:** Add deterministic JUnit 5 unit and replay tests for `ActionQueue`, `ModuleConfig`, `Debouncer`, `SnapshotBuilder`, `FSM` (`PAUSED` invariant), `HsvAnalyzer`, `BarReader`, `PotionModule`, and `MageFarmModule`.
  - **Files:** `kotomate-test/src/test/java/com/kotomate/test/**`

## Wave 2 — P1 Core Vision & Input (Sequential: W2a → W2b)

- [x] **`p1-multi-bar-hsv`** (W2a — after W1.5)
  - **Scope:** Add `BarSpec` in `kotomate-core` with HSV hue/saturation/value ranges (including hue wrap-around for red HP), column-based `BarReader.read(frame, spec)`, multi-bar `Snapshot` (`Map<String, Double>` + backwards-compatible `barFillRatio()`), `PotionModule` bound to named bar, and `MainWorker` wiring.
  - **Files:** `kotomate-core/**`, `kotomate-vision/**`, `kotomate-modules/**`, `kotomate-app/.../MainWorker.java`, `kotomate-test/**`

- [x] **`p1-input-timing-hotkey`** (W2b — serial after W2a)
  - **Scope:** `Robot` sends keys only (`HumanizedInputProvider` decorator with 40–90 ms hold jitter), `JNativeHook` listens only (`HotkeyListener` / `NativeHotkeyListener`), `F12` global Emergency Stop (`PauseRequested` + `ActionQueue.clear()` + `input.releaseAll()`), and `ActionWorker` FSM gating.
  - **Files:** `kotomate-input/**`, `kotomate-core/.../ActionQueue.java`, `kotomate-app/.../ActionWorker.java`, `kotomate-app/.../AppContext.java`, `kotomate-app/.../Main.java`, `kotomate-test/**`

## Wave 3 — P2 Usability & Controls

- [x] **`p2-ui-controls-and-roi`**
  - **Scope:** Add per-module enable/disable toggles, threshold/key configuration controls, and live ROI preview overlay to `MainWindow`.
  - **Files:** `kotomate-app/src/main/java/com/kotomate/app/MainWindow.java`, `kotomate-app/src/main/java/com/kotomate/app/AppContext.java`

## Wave 4 — P1 Bar Learning, Multi-Mob Combo Engine, Material UI & Windows Portable EXE

- [x] **`p1-profile-barlearn-and-farm-engine`** (W4a)
  - **Scope:** `ProfileConfig` persistence (`~/.kotomate/profile.properties`, 0 external deps), `BarColorLearner` circular-mean HSV learning from cropped bar image, `VisionEngine.analyzeFull` ROI target nameplate matching, `PotionModule` `F1–F8` skill-bar switching + return, `MageFarmComboModule` (Z speed, skill speed, priority rotation, multi-mob nameplate whitelist), and `Wave4EngineTest`.
  - **Files:** `kotomate-core/.../ProfileConfig.java`, `kotomate-vision/.../BarColorLearner.java`, `VisionEngine.java`, `kotomate-modules/.../PotionModule.java`, `MageFarmComboModule.java`, `kotomate-test/**`

- [x] **`p1-material-ui-and-calibration-flow`** (W4b — serial after W4a)
  - **Scope:** `Launcher` entrypoint, `CalibrationDialog` one-click HP/MP bar & multi-mob nameplate screen picker with thumbnails, `AppContext` & `MainWorker` live profile + `BarColorLearner` + `analyzeFull` wiring (`ScreenCaptureSource` in prod), Material Light JavaFX `MainWindow` with collapsible sidebar (`Farm`, `Autopot`, `Rpr & Değiştir`, `VIP Kasa`), `F1–F8` / `1–0` pickers, multi-mob list, combo editor, and draggable Mini HUD.
  - **Files:** `kotomate-app/**`, `kotomate-app/src/main/resources/kotomate-material.css`, `kotomate-test/**`

- [x] **`p1-windows-portable-exe-ci`** (W4c — serial after W4b)
  - **Scope:** Update `maven-shade-plugin` to `com.kotomate.app.Launcher`, add `windows-x86_64` JavaFX classifier profile if needed, and add `.github/workflows/release-windows.yml` running `jpackage --type app-image` on `windows-latest` to produce zero-install `Kotomate-Windows-x64.zip` (`Kotomate.exe`).
  - **Files:** `pom.xml`, `kotomate-app/pom.xml`, `.github/workflows/release-windows.yml`

## Wave 5 — SEGE-MACRO Region Visualizer Overlay

- [x] **`p2-region-visualizer-overlay`**
  - **Scope:** Click-through hollow JavaFX `RegionOverlay` framing calibrated HP, MP, and target nameplate ROIs, toggled via `[ ] Bölgeleri Göster` in `MainWindow`.
  - **Files:** `kotomate-app/.../RegionOverlay.java`, `MainWindow.java`, `Main.java`, `kotomate-test/.../RegionOverlayTest.java`

## Wave 6 — Mage Nova AoE & Mage TP Suite

- [x] **`p1-mouse-click-and-mage-nova-aoe`** (W6a)
  - **Scope:** Add `InputProvider.moveMouse`/`leftClick` (`Robot` + `HumanizedInputProvider`), `ProfileConfig` `Point2D` + `SkillSlot.areaSkill` + `FarmConfig.novaPoints`/`novaSwCancel`, `MageFarmComboModule` AoE click + optional `S`/`W` cancel, `CalibrationDialog.showForPoint`, and `MainWindow` Farm Nova UI + `Wave6NovaTest`.

- [x] **`p1-mage-tp-suite`** (W6b — serial after W6a)
  - **Scope:** `ProfileConfig.TpConfig` + `PartyMember`, `ChatTextReader` + `TesseractCliChatReader`, `MageTpModule` (`mage_text_tp` fuzzy nick + `tp`/`tptp`/`4444` trigger, `mage_pt_cekme` sequential party pull), `Mage TP` UI tab + `MainWorker` wiring, and `MageTpTest`.

## Wave 7 — Pre-Live-Test Hardening

- [x] **`pre-live-test-hardening`**
  - **Scope:** JavaFX 21.0.7 LTS (JavaFX 24 needs a Java 22+ runtime and crashed on the Java 21 toolchain/jpackage image), fixed `run_kotomate.command`, start pre-flight check (uncalibrated HP/MP, TP without chat region / tesseract), farm disabled by default, `stop()` clears queue + releases keys + returns FSM to `IDLE`, faster `ScreenCaptureSource` pixel copy, tesseract binary resolution (Homebrew / Program Files), farm skill cooldown only consumed when the action is queued, redesigned top bar + vitals strip + state chip + setup banner, editable crit threshold, live HP/MP bar preview in Autopot, Windows EXE with console + UTF-8, `PreLiveHardeningTest`.
  - **Files:** `pom.xml`, `run_kotomate.command`, `.github/workflows/release-windows.yml`, `kotomate-core/.../ProfileConfig.java`, `kotomate-vision/.../ScreenCaptureSource.java`, `kotomate-vision/.../TesseractCliChatReader.java`, `kotomate-modules/.../MageFarmComboModule.java`, `kotomate-app/.../{AppContext,Main,MainWindow}.java`, `kotomate-material.css`, `docs/USER_GUIDE.md`, `kotomate-test/.../PreLiveHardeningTest.java`

## Wave 8 — Java 25 Toolchain & Refactors

- [x] **`java25-refactor`**
  - **Scope:** Java 25 LTS + JavaFX 27.0.1 toolchain (Maven, CI, Windows EXE, launcher, docs, `AGENTS.md` with PO approval), `withX` copy methods on profile records, `MainWorker.Builder`, `MainWindow` split into `com.kotomate.app.ui` views, `ProfileWithersTest`.
  - **Files:** `pom.xml`, `.github/workflows/*.yml`, `run_kotomate.command`, `AGENTS.md`, `README.md`, `docs/ARCHITECTURE.md`, `kotomate-core/.../ProfileConfig.java`, `kotomate-app/.../{AppContext,MainWindow,MainWorker}.java`, `kotomate-app/.../ui/*.java`, `kotomate-test/.../{MainWorkerTest,PreLiveHardeningTest,ProfileWithersTest}.java`

## Wave 9 — Repair & VIP Storage

- [x] **`repair-vip`**
  - **Scope:** `Rpr & Değiştir` (broken-weapon red-tint probe, hammer repair, backup item swap, manual item change) and `VIP Kasa` (inventory grid calibration, bag-full check against a learned empty-slot sample, protected slots, auto / timer dump), right-click input, per-frame probes in `MainWorker`, live previews, `RepairVipTest`.
  - **Files:** `kotomate-core/.../ProfileConfig.java`, `kotomate-input/.../{InputProvider,RobotInputProvider,HumanizedInputProvider}.java`, `kotomate-vision/.../SlotProbe.java`, `kotomate-modules/.../{RepairSwapModule,VipStorageModule}.java`, `kotomate-app/.../{AppContext,CalibrationDialog,Main,MainWindow,MainWorker}.java`, `kotomate-app/.../ui/{RepairView,VipView}.java`, `kotomate-material.css`, `docs/USER_GUIDE.md`, `kotomate-test/.../{RepairVipTest,MainWorkerTest}.java`

## Wave 10 — Live Hardening

- [x] **`live-hardening`**
  - **Scope:** inventory-open gate for repair / VIP, abortable and potion-yielding long actions, crit guard that keeps potions, gap-tolerant bar reader, worker restart fix, bar re-selection, pot cooldown on queue, nova timing, input gaps, backup health check, TP line de-duplication, `LiveHardeningTest`.
  - **Files:** `kotomate-core/.../{ActionQueue,ActionSteps,ProfileConfig}.java`, `kotomate-input/.../{HumanizedInputProvider,RobotInputProvider}.java`, `kotomate-vision/.../BarReader.java`, `kotomate-modules/.../{InventoryGate,RepairSwapModule,VipStorageModule,PotionModule,MageFarmComboModule,MageTpModule}.java`, `kotomate-app/.../{ActionWorker,AppContext,MainWindow,MainWorker}.java`, `kotomate-app/.../ui/{InventoryAnchorCard,RepairView,VipView}.java`, `docs/USER_GUIDE.md`, tests.

## Wave 11 — Live Tools

- [x] **`live-tools`**
  - **Scope:** dry-run input mode, black-box recorder, death / disconnect / frozen-screen watch, Telegram / Discord alerts, `Güvenlik` page, `SafetyToolsTest`.
  - **Files:** `kotomate-core/.../ProfileConfig.java`, `kotomate-input/.../DryRunInputProvider.java`, `kotomate-modules/.../InventoryGate.java`, `kotomate-app/.../{AppContext,BlackBoxRecorder,GameWatch,Notifier,MainWindow}.java`, `kotomate-app/.../ui/SafetyView.java`, `docs/USER_GUIDE.md`, tests.

## Wave 12 — Live Tools II

- [x] **`live-tools` (continued)**
  - **Scope:** review fixes, F10 / F11 hotkeys, Minör, pot-out / auto town, recovery weapon swap, session limits and stats, alert screenshots, Telegram commands, no-target watchdog, nova jitter, named profiles, `Wave12Test`.
  - **Files:** `ProfileConfig.java`, `HumanizedInputProvider.java`, `MageFarmComboModule.java`, `PotionModule.java`, `WeaponSwapModule.java`, `BarReader.java`, `kotomate-app/.../{AppContext,ActionWorker,Main,MainWindow,Notifier,SessionStats,SupplyWatch,NoTargetWatch,TelegramRemote}.java`, `ui/{AutopotView,RepairView,SafetyView}.java`, docs, tests.

## Backlog — Warrior live test findings (2026-12-18)

- [ ] **`auto-calibration`** ("Kalibre et" — one button sets everything up)
  - **Scope:** One calibration run finds and saves every screen region, then Oto Pot and Farm work at once:
    - HP / MP: the red / blue strip under the character (centre of the screen).
    - Buff area: right of the white, round-middle vertical pill under the pet (Kirpet) panel.
    - Skill bars on the left: the narrow PET bar (Alt1-10, slot 1 = L loot), then skill bars 1, 2, 3 (Ozan keeps 3 bars open side by side); read each bar's page number and slots.
    - Skills: recognise each slot's icon by picture (no names / OCR needed) and sort it on its own — attack skills to the combo list, buffs to the buff list (with their buff-area icon), potions to the Pot page. The user must not pick or set skills, buffs or pots by hand.
    - Inventory: press I (or the bag icon at the bottom right), find the window, derive weapon / swap slots and the bag grid for Rpr; open VIP Storage with the small box next to the character's feet, derive the VIP grid (middle, 6x8) and the bag grid (right, 7x4) for Kasa; close with the X.
    - Also: coordinate text, party panel / chat (TP), Info box (Kombo Ölçümü), target name plate.
    - Check that the Kotomate panel does not cover the game window (it hid the bag's last column and the Info box edge) and move it if it does.
- [ ] **`skill-icon-db`**
  - **Scope:** Bundled icon set of every Knight Online Warrior and Assassin skill (skill-bar icon and buff-area icon, name, attack / buff type, cooldown) from public sources, used by `auto-calibration` (matched by picture). Note: a buff's icon in the buff area is a different picture from its skill-bar icon (Sprint: blue running man vs. blue swirl), so both are needed.
- [x] **`buff-icon-picker-zoom`**
  - **Scope:** The point picker's zoomed view saves the wrong place: picking the Sprint icon in the zoomed buff area saved a piece of the MP bar. Fix the zoom-to-screen mapping; Escape must cancel without saving.
  - Done 2026-12-18: the icon is cut from the picture the point was picked on (a fresh capture after the picker closed still showed its zoomed view).
- [x] **`combat-log-fail-count`**
  - **Scope:** "başarısız" is inflated: the same Info box line is counted again on each read when OCR spells it differently ("Sprint failed" / "Spnnt failed"), and buff failures with OCR typos are counted as attack failures. De-duplicate lines across reads and match skill names fuzzily.
  - Done 2026-12-18: lines read with other OCR noise ("NY Spnnt failed") are matched as the same line, "Spnint" counts as Sprint.
- [x] **`held-clicks`**
  - **Scope:** KO ignores instant clicks. Every mouse click Kotomate sends (Rpr, Kasa, loot, calibration) must move onto the target, wait ~200-300 ms, press, hold ~120 ms, release. Done 2026-12-18: Araçlar → Tıklama (input.properties, 250 / 120 ms by default); still to check live. Verified by hand 2026-12-18: held right-click moves a bag item to the VIP vault and back.
- [ ] **`panel-off-game`** (part done 2026-12-18: the panel's inner edge can be dragged to narrow it, 260-560 px, kept between runs)
  - **Scope:** The Kotomate panel sits on top of the game's right edge (~40 px): it hid the bag's last column in VIP Storage and the Info box edge. Keep the panel beside the game window (or fold it to the thin rail on its own while a Kasa / Rpr / calibration step needs that part of the screen).
- [ ] **`attack-timers-no-sekme`**
  - **Scope:** Tune the Warrior attack timers (skill gap, R after skill, cooldowns) from the combat log so skills do not skip.
