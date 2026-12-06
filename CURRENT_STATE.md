# CURRENT_STATE.md — Kotomate Verified Baseline

- **Repository:** `ozandurmus/Kotomate`
- **Branch / HEAD:** `main` (Wave 1 merged on top of `3d10ed1`)
- **Design Review:** [docs/DESIGN_REVIEW_2026_12_05.md](docs/DESIGN_REVIEW_2026_12_05.md)
- **Build & Test Baseline:** `mvn -B -Djava.awt.headless=true test` PASS (171/171 JUnit 5 tests across 22 test classes including `PreLiveHardeningTest`, `ProfileWithersTest`, `RepairVipTest`, `LiveHardeningTest`, `SafetyToolsTest` and `Wave12Test`)
- **Toolchain Verified:** Temurin OpenJDK `25.0.5.1` (LTS), JavaFX `27.0.1`, Maven, `claude` CLI, `gh` CLI

## PO-Approved Architectural Decisions (2026-12-05)

1. **Wave Ordering:** Wave 1 runs 4 parallel disjoint lanes (`p0-runtime-wiring`, `p0-vision-stability`, `p0-calibration-ui-fix`, `p2-cross-platform-ci`), followed by Wave 1.5 (`p0-unit-tests-baseline`), Wave 2a (`p1-multi-bar-hsv`), Wave 2b (`p1-input-timing-hotkey`), and Wave 3 (`p2-ui-controls-and-roi`).
2. **Frozen Wave 1 Contracts:** `VisionResult.bars` uses `Map<String, Double>` from Wave 1; `TemplateRef(String name, CapturedFrame frame)` replaces index-based template mapping; `Snapshot.barFillRatio()` stays preserved for backwards compatibility.
3. **Config & Template Storage:** `modules.conf` migrates to `key=value` format (`bar ...`, `module ...`); calibration templates are stored in `~/.kotomate/templates` (overridable via `-Dkotomate.templates.dir`).
4. **Wave 2 Input & Emergency Stop:** `Robot` sends key events, `JNativeHook` listens only; Emergency Stop is `F12` (Pause + `ActionQueue.clear()` + `releaseAll()`); humanization uses `HumanizedInputProvider` decorator (`40–90 ms`).

## Wave 1 Resolved Items (2026-12-05)

1. **`p0-runtime-wiring` (merged):** Fixed `ModuleConfig` `key=value` parser (`BarDef` + `ModuleDef`), `modules.conf`, `modules()` infinite recursion, `Debouncer` `Long.MIN_VALUE` overflow, `SnapshotBuilder` locale-independent `double` storage, `FSM` `PAUSED` gating on `ActionQueued`, `TemplateLoader` path/dir loading, and `AppContext` `file://` + `jar://` + `~/.kotomate/templates` loading + `CopyOnWriteArrayList`.
2. **`p0-vision-stability` (merged):** Fixed `TemplateMatcher` native JavaCPP `try-with-resources` cleanup + reusable `Mat src`, added `TemplateRef` and `VisionResult`, fixed `VisionEngine` mutable lists and `AnchorMatcher.matches` filtering, and updated `MainWorker` to single-pass `VisionResult` + FSM gating + `volatile` fields.
3. **`p0-calibration-ui-fix` (merged):** Fixed `CalibrationDialog` duplicate child crash, attached overlay to `MainWindow` `StackPane`, offloaded capture & `FrameSaver.save` to virtual threads, fixed double-offset crop, replaced double-click with `Kaydet`/`İptal` (`Enter`/`Escape`), updated `FrameSaver` to `~/.kotomate/templates` (`Locale.ROOT`), added `Platform.runLater` coalescing in `MainWindow`, and untracked `kotomate-app/dependency-reduced-pom.xml`.
4. **`p2-cross-platform-ci` (merged):** Added OS-activated `javacpp.platform` Maven profiles (`macosx-arm64`, `windows-x86_64`, `linux-x86_64`) and `.github/workflows/ci.yml`.

## Wave 1.5 Resolved Items (2026-12-05)

1. **`p0-unit-tests-baseline` (merged):** Added 33 new JUnit 5 tests (total 47 passing) covering `FSM` (`PAUSED` invariant), `ActionQueue`, `ModuleConfig`, `Debouncer`, `SnapshotBuilder` (`tr-TR` locale), `HsvAnalyzer`, `VisionEngine`, `PotionModule`, and `MageFarmModule`.

## Wave 2a Resolved Items (2026-12-05)

1. **`p1-multi-bar-hsv` (merged):** Added `BarSpec` with HSV hue wrap-around (`340..20`), column-based `BarReader.read(frame, BarSpec)`, `VisionEngine.analyzeBars(...)`, multi-bar `Snapshot` + `SnapshotBuilder` (preserving `barFillRatio()` compatibility), `PotionModule` bound to named bar (`hp`/`mp`), `modules.conf` `hp`+`mp` config, `kotomate-core` dependency in `kotomate-vision/pom.xml`, and `MultiBarTest` (61/61 tests passing).

## Wave 2b Resolved Items (2026-12-05)

1. **`p1-input-timing-hotkey` (merged):** Added `KeyTiming` (`40–90 ms`), `Sleeper`, `HumanizedInputProvider` decorator, `RobotInputProvider` held-key tracking + `releaseAll()`, listen-only `HotkeyListener` + `NativeHotkeyListener`, `ActionQueue.clear()`, `ActionWorker` `PAUSED`/`IDLE` gating, `AppContext` `F12` `emergencyStop()` / `resume()` / `shutdown()`, `kotomate-app` dependency in `kotomate-test/pom.xml`, and `InputTimingAndHotkeyTest` (69/69 tests passing).

## Wave 3 Resolved Items (2026-12-05)

1. **`p2-ui-controls-and-roi` (merged):** Added thread-safe `CopyOnWriteArraySet<AutomationModule>` module toggling in `AppContext` & `MainWorker`, per-module `CheckBox` toggles + `Duraklat`/`Devam` buttons + multi-bar live status (`HP`/`MP`, `Kuyruk`, `Acil Durdurma: F12`) in `MainWindow` wired in `Main`, and `MainWorkerTest` (70/70 tests passing).

## Wave 4 Resolved Items (2026-12-05)

1. **`p1-profile-barlearn-and-farm-engine` (merged):** Added `ProfileConfig` persistence (`~/.kotomate/profile.properties`), `BarColorLearner` circular-mean HSV learning, `VisionEngine.analyzeFull` ROI nameplate matching, `PotionModule` `F1–F8` skill-bar switching, `MageFarmComboModule` (Z speed, skill speed, priority combo, multi-mob nameplate whitelist), and `Wave4EngineTest` (91/91 tests).
2. **`p1-material-ui-and-calibration-flow` (merged):** Added `Launcher`, `CalibrationDialog` one-click HP/MP bar & multi-mob nameplate screen picker, `AppContext` & `MainWorker` live profile + `BarColorLearner` + `analyzeFull` (`ScreenCaptureSource` default), Material Light `MainWindow` + `kotomate-material.css` with collapsible sidebar, `F1–F8`/`1–0` pickers, multi-mob thumbnails, draggable Mini HUD, and `Wave4AppIntegrationTest` (93/93 tests).
3. **`p1-windows-portable-exe-ci` (merged):** Updated `maven-shade-plugin` `Launcher` + `ServicesResourceTransformer` and added `.github/workflows/release-windows.yml` (`jpackage --type app-image` -> `Kotomate-Windows-x64.zip`).

## Wave 5 Resolved Items (2026-12-05)

1. **`p2-region-visualizer-overlay` (merged):** Added click-through transparent `RegionOverlay` framing HP (`#EF4444`), MP (`#3B82F6`), and `HEDEF` (`#22C55E`) regions on screen, wired `[ ] Bölgeleri Göster` in `MainWindow` + `Main`, and `RegionOverlayTest` (96/96 tests).

## Wave 6 Resolved Items (2026-12-05)

1. **`p1-mouse-click-and-mage-nova-aoe` (merged):** Added `InputProvider.moveMouse`/`leftClick` (`Robot` + `HumanizedInputProvider`), `ProfileConfig` `Point2D` + `SkillSlot.areaSkill` + `FarmConfig.novaPoints`/`novaSwCancel`, `MageFarmComboModule` AoE click + optional `S`/`W` cancel, `CalibrationDialog.showForPoint`, Farm Nova UI controls, and `Wave6NovaTest` (102/102 tests).
2. **`p1-mage-tp-suite` (merged):** Added `ProfileConfig.TpConfig` + `PartyMember`, `ChatTextReader` + `TesseractCliChatReader` (safe no-op if `tesseract` absent), `MageTpModule` (`matchChatTrigger` fuzzy Levenshtein nick + trigger words, `evaluateChat`, `pullParty`), async OCR hook in `AppContext` + `MainWorker`, `CHAT` box in `RegionOverlay`, `Mage TP` UI tab in `MainWindow` + `Main`, and `MageTpTest` (109/109 tests).

## Wave 7 Resolved Items (2026-12-05)

1. **`pre-live-test-hardening`:** JavaFX pinned to `21.0.7` LTS (JavaFX `24.0.1` is class-file 66 and failed to start on the Java 21 runtime used locally and by the Windows `jpackage` image), fixed `run_kotomate.command`, start pre-flight check + farm off by default, `AppContext.stop()` returns FSM to `IDLE`, faster screen capture, tesseract path resolution, farm cooldown fix, UI top bar / vitals / state chip / setup banner / crit threshold field, live HP/MP bar preview, Windows EXE with console window, removed broken placeholder template PNGs, `docs/USER_GUIDE.md`, and `PreLiveHardeningTest` (116/116 tests).

## Remaining Open Gaps / Calibration Notes

2. **Live game verification:** First real calibration + pot / farm / TP run against the game is still pending (see `docs/USER_GUIDE.md` test plan).
3. **Repair / VIP live check:** `Rpr & Değiştir` and `VIP Kasa` are implemented and unit-tested but not yet verified against the game (red-tint threshold, VIP window shift, stack-count dialog).

## Wave 8 Resolved Items (2026-12-05)

1. **`java25-refactor`:** PO-approved toolchain move to Java 25 LTS + JavaFX 27.0.1 (`maven.compiler.release=25`, CI and Windows EXE on Temurin 25, `Enable-Native-Access: ALL-UNNAMED` in the fat JAR manifest, `--enable-native-access` in the jpackage launcher, `AGENTS.md` / `docs/ARCHITECTURE.md` / `README.md` updated). Refactors: `withX(...)` copy methods on `Profile`, `PotConfig`, `FarmConfig`, `TpConfig`; `MainWorker.builder(...)` replaces five public constructors; `MainWindow` (1011 lines) split into a shell plus `com.kotomate.app.ui` (`ProfileView`, `FarmView`, `AutopotView`, `MageTpView`, `MiniHud`, `UiKit`). `ProfileWithersTest` (119/119 tests).

## Wave 9 Resolved Items (2026-12-05)

1. **`repair-vip`:** `Rpr & Değiştir` and `VIP Kasa`, logic adapted from SEGE-MACRO (MIT) `otorpr.py`, `itemchange.py` and `vip_storage.py`, with its bugs fixed. `ProfileConfig.RepairConfig` / `VipConfig` (withers, persistence, 7x4 grid from slot 1 + slot 28, VIP-open offset, protected slots); `SlotProbe` (red-tint ratio, empty-slot similarity, pure Java); `RepairSwapModule` (hammer first, then rotate backup items, manual equip-all) and `VipStorageModule` (auto / timer mode, skips protected and empty slots, single queued action per dump); `InputProvider.rightClick`; `MainWorker.Builder.liveProbes`; `CalibrationDialog.showForPointPick`; `RepairView` / `VipView` with live previews; pre-flight checks. `RepairVipTest` + probe test in `MainWorkerTest` (134/134 tests).

## Wave 10 Resolved Items (2026-12-05)

1. **`live-hardening`:** fixes from a full-project review against SEGE-MACRO, before the first live session.
   - Inventory gate: `Profile.inventoryAnchor` + learned `inv_anchor.png`; repair / VIP probes are only published while the inventory is open; `InventoryGate` opens it with `I` when allowed, restores it, and aborts a VIP dump when it stays closed. Start is refused without an anchor while repair or VIP is on.
   - Abortable, yielding actions: `ActionSteps` safe points abort on interrupt (`ActionWorker.abortCurrent`, called by F12 / stop / crit) and run higher-priority actions (potions) between steps; `ActionQueue` is FIFO for equal priorities and gains `pollAbove` / `retainIf`.
   - Crit guard: 3 consecutive frames; potions keep running (other modules held, queue purged to potions); full pause only after 10 s.
   - `BarReader` bridges gaps up to ~12 % of the bar (white HP/MP digits).
   - Restart after stop no longer leaves `ActionWorker` / `MainWorker` without a loop (generation counter).
   - Pot / farm / hammer always select their bar first; pot cooldown starts only when queued; nova waits 150 ms before the click and 600 ms before S/W; humanized 20–60 ms gaps after taps and 30–50 ms settle before clicks; `releaseAll` also releases mouse buttons.
   - Repair skips broken backups; TP ignores chat lines handled in the last 120 s.
   - Open (need a live session): input delivery on Windows (SendInput vs. Interception), foreground-window check, empty-slot metric (normalised correlation), death / disconnect detection, region-only capture.

## Wave 12 Resolved Items (2026-12-06)

1. **`live-tools` (continued):** review fixes, hotkeys, supply / town, recovery weapon swap and session tools.
   - Fixes: `HumanizedInputProvider` finishes a tap / click with real timing when interrupted; `ActionWorker` re-checks the FSM after marking itself acting and exposes `abortCurrentUnless` (crit hold never cuts a running potion); the farm combo aborts between nova steps; `BarReader` tolerates a leading gap; atomic profile save with `.bak`; `Notifier` retries (15 s → 2 min).
   - Hotkeys: `F11` resume, `F10` start / stop; pause reason in the status line; alarm beeps.
   - Supply (`supply.*`): Minör potion (min MP), `SupplyWatch` pot-out detection with warn / town / stop-attack actions, auto town at HP %.
   - `WeaponSwapModule` (`swap.*`): recovery weapon by HP / MP with hysteresis, right-click or drag, sample check.
   - Session (`session.*`): `SessionStats` (via `ActionWorker.setOnActionDone`), max minutes / stop time (town or pause), periodic summary, alert screenshots (multipart `sendPhoto` / Discord files), `TelegramRemote` (`/durum /duraklat /devam /ekran`, configured chat only, backlog skipped), `NoTargetWatch`, nova click jitter, named profiles under `profiles/`.

## Wave 11 Resolved Items (2026-12-06)

1. **`live-tools`:** safety tools for live sessions, on a new `Güvenlik` page; `Profile.safety` (`SafetyConfig`) persisted as `safety.*`.
   - Dry run: `DryRunInputProvider` wraps the app's input provider; when on, inputs are described (UI feed + log) instead of sent; `releaseAll` always goes through. Top-bar chip, HUD prefix and a preflight warning while on.
   - Black box: `BlackBoxRecorder` keeps 10 half-size frames (one per 500 ms) and 300 log lines (root-logger handler); dumps to `~/.kotomate/blackbox/` (next to a relocated profile) on crit hold, any pause (F12, crit, alarm) and a failed inventory open; async, 30 s rate limit, newest 20 kept.
   - Death / disconnect: `GameWatch` raises once per run: HP empty for 3 s, learned death / disconnect window samples (3 frames), or a frozen picture (96×54 grey grid) for N s; the bot pauses. Closes the death / disconnect gap above.
   - Alerts: `Notifier` (JDK `HttpClient`, no new dependency) to a Telegram bot and / or Discord webhook, one per kind per minute; test button and Telegram chat-ID lookup. `InventoryGate` gained an `onFailed` hook.

## Handoff: live test on Windows (2026-12-06)

- **Branch:** `feature/session-log` (not merged to main yet; main = `19fc332`). Windows EXE: GitHub Actions run `47692940493`.
- **On this branch:** session log file `~/.kotomate/logs/session-<time>.log` (`SessionLog`; tags `GÖRDÜ` / `EYLEM` / `GİRDİ` / `LOG` / `UYARI`), and a start-up crash fix: a quoted PATH entry (`"C:\Program Files\Calibre2"`) made `TesseractCliChatReader.resolveBinary` throw `InvalidPathException`.
- **Tests:** 180/180 (`TesseractPathTest`, `SessionLogTest` new).
- **Next:** run the EXE in the game, read the session log and black-box dumps, fix what the live test shows. Open items: foreground-window check (needs JNA approval), mob match score not logged, no screenshots in the session log.
- **Rules:** reply to the user in Turkish; never merge or push to main without an explicit yes.
