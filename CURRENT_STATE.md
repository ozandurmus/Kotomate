# CURRENT_STATE.md — Kotomate Verified Baseline

- **Repository:** `ozandurmus/Kotomate`
- **Branch / HEAD:** `main` @ `ea37d7f` (`feat: step 12 — Calibration mode (P2.1)`)
- **Build & Test Baseline:** `mvn test` PASS (14/14 JUnit 5 tests in `kotomate-test/src/test/java/com/kotomate/test/FSMTest.java`)
- **Toolchain Verified:** OpenJDK `21.0.12.1`, Maven, `claude` CLI, `gh` CLI

## Verified Issues & Gaps from Baseline Audit

1. **`CalibrationDialog.java` duplicate child bug:** Line 57 instantiates `new Pane(canvas)` and line 88 calls `overlay.getChildren().add(canvas)`, which throws `IllegalArgumentException: Children: duplicate children added` in JavaFX at runtime.
2. **`TemplateMatcher.java` native memory leak:** `DoublePointer`, `Point`, and `Mat mask` allocated in `match(...)` are not inside `try-with-resources`.
3. **`MainWorker.java` double vision pass:** `visionEngine.analyze(frame, barRegion, referenceFrames)` executes `checkAnchors` and `matchTemplates` and discards results, then `MainWorker` re-runs `visionEngine.match(...)` and `visionEngine.checkAnchors(...)` on the same frame.
4. **`MainWindow.java` thread safety check:** `updateStatus(Snapshot)` sets JavaFX `statusLabel` directly without wrapping in `Platform.runLater(...)` (verify `AppContext`/`SnapshotPublisher` wiring or guard directly inside `MainWindow`).
5. **`BarReader.java` & `Snapshot` single-metric limitation:** `BarReader` checks only `saturation >= 0.15` without HSV hue filtering, and `Snapshot` / `MainWorker` support only a single `barFillRatio`.
6. **Test coverage gap:** Only `FSMTest` (14 tests) exists; `ActionQueue`, `ModuleConfig`, `Debouncer`, `BarReader`, `TemplateMatcher`, `PotionModule`, and `MageFarmModule` lack unit tests.
7. **Repo hygiene:** `kotomate-app/dependency-reduced-pom.xml` is currently tracked in git instead of ignored.
