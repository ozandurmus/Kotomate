# project/QUEUE.md — Kotomate Parallel Development Queue

Tasks are grouped into waves where parallel lanes own **disjoint file sets** so Claude Code workers can run concurrently without merge conflicts. See [docs/DESIGN_REVIEW_2026_12_05.md](../docs/DESIGN_REVIEW_2026_12_05.md) for frozen contracts.

## Wave 1 — P0 Stabilization & CI (Parallel Safe — 4 Disjoint Lanes)

- [ ] **`p0-runtime-wiring`**
  - **Scope:** Fix startup crash & silent zero-action bugs: `ModuleConfig` `key=value` parser (`bar` / `module` lines) + `modules.conf` + fix `modules()` recursion; fix `SnapshotBuilder` `double` storage (no `String.format`); fix `FSM` `PAUSED` gating on `ActionQueued`; fix `Debouncer` `Long.MIN_VALUE` overflow; fix `TemplateLoader` & `AppContext` `file://` / `jar://` + `~/.kotomate/templates` loading, mutable `VisionEngine` lists, `CopyOnWriteArrayList` `referenceFrames`, and clean `ModuleConfig` wiring.
  - **Files:** `kotomate-core/.../ModuleConfig.java`, `kotomate-core/.../SnapshotBuilder.java`, `kotomate-core/.../FSM.java`, `kotomate-vision/.../Debouncer.java`, `kotomate-vision/.../TemplateLoader.java`, `kotomate-app/.../AppContext.java`, `kotomate-app/src/main/resources/modules.conf`

- [ ] **`p0-vision-stability`**
  - **Scope:** Fix `TemplateMatcher` native OpenCV memory leak (`try-with-resources` for `DoublePointer`, `Point`, `Mat mask` + single `Mat src` conversion per frame). Introduce `TemplateRef(name, frame)` and `VisionResult(frameTimestampMs, bars, templateMatches, anchorHits)` returned by `VisionEngine.analyze(...)` (using `Map<String, Double>` for `bars`, `"hp"` key). Fix `VisionEngine` mutable lists, side-effect-free `analyze`, and `AnchorMatcher.matches` filtering. Update `MainWorker` to single-pass `VisionResult` + FSM state gating + `volatile` fields.
  - **Files:** `kotomate-vision/.../VisionResult.java`, `kotomate-vision/.../TemplateRef.java`, `kotomate-vision/.../TemplateMatcher.java`, `kotomate-vision/.../VisionEngine.java`, `kotomate-vision/.../AnchorMatcher.java`, `kotomate-app/.../MainWorker.java`

- [ ] **`p0-calibration-ui-fix`**
  - **Scope:** Fix `CalibrationDialog` duplicate `canvas` child crash, attach overlay to `MainWindow` `StackPane` root, capture preview frame on virtual thread while overlay is hidden, fix double-offset crop coordinates, replace fragile double-click with `Enter`/buttons (`Kaydet`/`İptal`), fix `FrameSaver` to `~/.kotomate/templates` (`-Dkotomate.templates.dir`, `Locale.ROOT`, closed `Files.list`), guard `MainWindow` `updateStatus`/`onCalibrated` on JavaFX thread (`Platform.runLater`), untrack `kotomate-app/dependency-reduced-pom.xml`.
  - **Files:** `kotomate-app/.../CalibrationDialog.java`, `kotomate-app/.../FrameSaver.java`, `kotomate-app/.../MainWindow.java`, `kotomate-app/.../Main.java`, `kotomate-app/dependency-reduced-pom.xml` (`git rm --cached`)

- [ ] **`p2-cross-platform-ci`** (promoted to Wave 1)
  - **Scope:** Add OS-activated Maven profiles (`macosx-arm64`, `windows-x86_64`, `linux-x86_64`) in root `pom.xml` for JavaCPP OpenCV/OpenBLAS and add `.github/workflows/ci.yml` running `mvn -B test` on `ubuntu-latest` with Temurin JDK 21.
  - **Files:** `pom.xml`, `.github/workflows/ci.yml`

## Wave 1.5 — P0 Unit & Replay Tests (After Wave 1 Merge)

- [ ] **`p0-unit-tests-baseline`**
  - **Scope:** Add deterministic JUnit 5 unit and replay tests for `ActionQueue`, `ModuleConfig`, `Debouncer`, `SnapshotBuilder`, `FSM` (`PAUSED` invariant), `HsvAnalyzer`, `BarReader`, `PotionModule`, and `MageFarmModule`.
  - **Files:** `kotomate-test/src/test/java/com/kotomate/test/**`

## Wave 2 — P1 Core Vision & Input (Sequential: W2a → W2b)

- [ ] **`p1-multi-bar-hsv`** (W2a — after W1.5)
  - **Scope:** Add `BarSpec` in `kotomate-core` with HSV hue/saturation/value ranges (including hue wrap-around for red HP), column-based `BarReader.read(frame, spec)`, multi-bar `Snapshot` (`Map<String, Double>` + backwards-compatible `barFillRatio()`), `PotionModule` bound to named bar, and `MainWorker` wiring.
  - **Files:** `kotomate-core/**`, `kotomate-vision/**`, `kotomate-modules/**`, `kotomate-app/.../MainWorker.java`, `kotomate-test/**`

- [ ] **`p1-input-timing-hotkey`** (W2b — serial after W2a)
  - **Scope:** `Robot` sends keys only (`HumanizedInputProvider` decorator with 40–90 ms hold jitter), `JNativeHook` listens only (`HotkeyListener` / `NativeHotkeyListener`), `F12` global Emergency Stop (`PauseRequested` + `ActionQueue.clear()` + `input.releaseAll()`), and `ActionWorker` FSM gating.
  - **Files:** `kotomate-input/**`, `kotomate-core/.../ActionQueue.java`, `kotomate-app/.../ActionWorker.java`, `kotomate-app/.../AppContext.java`, `kotomate-app/.../Main.java`, `kotomate-test/**`

## Wave 3 — P2 Usability & Controls

- [ ] **`p2-ui-controls-and-roi`**
  - **Scope:** Add per-module enable/disable toggles, threshold/key configuration controls, and live ROI preview overlay to `MainWindow`.
  - **Files:** `kotomate-app/src/main/java/com/kotomate/app/MainWindow.java`, `kotomate-app/src/main/java/com/kotomate/app/AppContext.java`
