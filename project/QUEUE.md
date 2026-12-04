# project/QUEUE.md — Kotomate Parallel Development Queue

Tasks are grouped into waves where parallel lanes own **disjoint file sets** so Claude Code workers can run concurrently without merge conflicts.

## Wave 1 — P0 Stabilization & Baseline Tests (Parallel Safe)

- [ ] **`p0-vision-stability`**
  - **Scope:** Fix native OpenCV memory leak in `TemplateMatcher.match(...)` (close all `DoublePointer`, `Point`, `Mat` via `try-with-resources`). Introduce structured `VisionResult` returned by `VisionEngine.analyze(...)` so `MainWorker` runs vision once per frame instead of twice.
  - **Files:** `kotomate-vision/src/main/java/com/kotomate/vision/TemplateMatcher.java`, `kotomate-vision/src/main/java/com/kotomate/vision/VisionEngine.java`, `kotomate-app/src/main/java/com/kotomate/app/MainWorker.java`

- [ ] **`p0-calibration-ui-fix`**
  - **Scope:** Fix duplicate `canvas` child crash in `CalibrationDialog` (remove duplicate `overlay.getChildren().add(canvas)` and wire actual scale/crop bounds cleanly), ensure `MainWindow.updateStatus(...)` and `onCalibrated(...)` dispatch on `Platform.runLater(...)` when not on FX thread, ignore `dependency-reduced-pom.xml` in `.gitignore`.
  - **Files:** `kotomate-app/src/main/java/com/kotomate/app/CalibrationDialog.java`, `kotomate-app/src/main/java/com/kotomate/app/FrameSaver.java`, `kotomate-app/src/main/java/com/kotomate/app/MainWindow.java`, `.gitignore`

- [ ] **`p0-unit-tests-baseline`**
  - **Scope:** Add deterministic JUnit 5 unit and replay tests for `ActionQueue`, `ModuleConfig`, `Debouncer`, `BarReader`, `PotionModule`, `MageFarmModule` (using `MockCaptureSource` and synthetic `CapturedFrame` fixtures).
  - **Files:** `kotomate-test/src/test/java/com/kotomate/test/**`

## Wave 2 — P1 Core Vision & Input

- [ ] **`p1-multi-bar-hsv`** (depends on Wave 1)
  - **Scope:** Add configurable HSV hue/saturation/value ranges to `BarReader` and `ModuleConfig` so HP (red) and MP (blue) bars are measured independently without false positives from UI backgrounds; extend `Snapshot` and `VisionEngine` for multiple named bars.
  - **Files:** `kotomate-core/**`, `kotomate-vision/**`, `kotomate-modules/**`, `kotomate-test/**`

- [ ] **`p1-input-timing-hotkey`**
  - **Scope:** Add configurable key-hold duration / randomized humanization jitter to `InputProvider.tap(...)` and add a global emergency-stop hotkey listener via `NativeHookProvider` wired to `MainWorker` / `FSM`.
  - **Files:** `kotomate-input/**`, `kotomate-app/src/main/java/com/kotomate/app/AppContext.java`, `kotomate-app/src/main/java/com/kotomate/app/Main.java`

## Wave 3 — P2 Usability & Cross-Platform CI

- [ ] **`p2-ui-controls-and-roi`**
  - **Scope:** Add per-module enable/disable toggles, threshold/key configuration controls, and live ROI preview overlay to `MainWindow`.
  - **Files:** `kotomate-app/src/main/java/com/kotomate/app/MainWindow.java`, `kotomate-app/src/main/java/com/kotomate/app/AppContext.java`

- [ ] **`p2-cross-platform-ci`**
  - **Scope:** Add Maven OS profiles (`macosx-arm64`, `windows-x86_64`, `linux-x86_64`) in root `pom.xml` and add `.github/workflows/ci.yml` to run `mvn test` automatically on PRs and `main`.
  - **Files:** `pom.xml`, `.github/workflows/ci.yml`
