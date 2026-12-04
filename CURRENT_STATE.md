# CURRENT_STATE.md — Kotomate Verified Baseline

- **Repository:** `ozandurmus/Kotomate`
- **Branch / HEAD:** `main` @ `8aa9c6a` (baseline code `ea37d7f` + governance/orchestrator docs `8aa9c6a`)
- **Design Review:** [docs/DESIGN_REVIEW_2026_12_05.md](docs/DESIGN_REVIEW_2026_12_05.md)
- **Build & Test Baseline:** `mvn test` PASS (14/14 JUnit 5 tests in `kotomate-test/src/test/java/com/kotomate/test/FSMTest.java`)
- **Toolchain Verified:** OpenJDK `21.0.12.1`, Maven, `claude` CLI, `gh` CLI

## PO-Approved Architectural Decisions (2026-12-05)

1. **Wave Ordering:** Wave 1 runs 4 parallel disjoint lanes (`p0-runtime-wiring`, `p0-vision-stability`, `p0-calibration-ui-fix`, `p2-cross-platform-ci`), followed by Wave 1.5 (`p0-unit-tests-baseline`), Wave 2a (`p1-multi-bar-hsv`), Wave 2b (`p1-input-timing-hotkey`), and Wave 3 (`p2-ui-controls-and-roi`).
2. **Frozen Wave 1 Contracts:** `VisionResult.bars` uses `Map<String, Double>` from Wave 1; `TemplateRef(String name, CapturedFrame frame)` replaces index-based template mapping; `Snapshot.barFillRatio()` stays preserved for backwards compatibility.
3. **Config & Template Storage:** `modules.conf` migrates to `key=value` format (`bar ...`, `module ...`); calibration templates are stored in `~/.kotomate/templates` (overridable via `-Dkotomate.templates.dir`).
4. **Wave 2 Input & Emergency Stop:** `Robot` sends key events, `JNativeHook` listens only; Emergency Stop is `F12` (Pause + `ActionQueue.clear()` + `releaseAll()`); humanization uses `HumanizedInputProvider` decorator (`40–90 ms`).

## Verified Issues & Gaps from Design Review (`docs/DESIGN_REVIEW_2026_12_05.md`)

1. **`ModuleConfig` & `AppContext` startup crash:** `ModuleConfig` consumes `parts[2]` as module name (missing in `modules.conf`), shifting all columns and crashing `KeyCode.valueOf("8")` in `AppContext`; `ModuleConfig.modules()` also infinitely recurses (`StackOverflowError`).
2. **`Debouncer` overflow:** Initial `Long.MIN_VALUE` sentinel causes `nowMs - Long.MIN_VALUE` signed overflow (negative), so `Debouncer` never returns `true`.
3. **`SnapshotBuilder` locale bug:** `String.format("%.2f")` produces `"0,30"` on `tr_TR` locale, throwing `NumberFormatException` and forcing bar ratio to `1.0`.
4. **`AppContext` template loading & `VisionEngine` immutable lists:** `URI.create(url.getPath())` (missing scheme), absolute path passed to `getResourceAsStream`, `new JarFile("jar:file:...")` failing to strip `jar:file:`, and `List.of()` passed to `VisionEngine` causing `UnsupportedOperationException` on `addTemplate`.
5. **`CalibrationDialog` & `MainWindow` FX/wiring bugs:** Duplicate `canvas` child crash, overlay never added to scene (`MainWindow.getRoot()`), double-offset crop coordinates, double-click resetting selection to `0×0`, immutable `referenceFrames` crash, and non-FX-thread `updateStatus` mutations.
6. **`FSM` pause & `MainWorker` gating:** `Event.ActionQueued` transitions out of `PAUSED` into `ACTING` → `MONITORING`, and `MainWorker` evaluates modules regardless of `FSMState`.
7. **`TemplateMatcher` native memory leak & `MainWorker` double vision pass:** `DoublePointer`, `Point`, and `Mat mask` outside `try-with-resources`; `visionEngine.analyze` + redundant `match`/`checkAnchors` calls.
8. **Repo hygiene & test coverage:** `kotomate-app/dependency-reduced-pom.xml` tracked in git; only `FSMTest` (14 tests) exists.
