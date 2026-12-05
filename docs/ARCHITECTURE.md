# Kotomate Architecture

## 1. System Overview & Dataflow

Kotomate is a non-invasive desktop automation system for Knight Online built on **Java 25 (LTS)**, **JavaFX 27**, **OpenCV (JavaCPP 4.10.0)**, and **JNativeHook 2.2.2**.

```
CaptureSource
     │  CapturedFrame (RGB byte[])
     ▼
VisionEngine (TemplateMatcher, BarReader, AnchorMatcher, HsvAnalyzer)
     │  barFillRatio, TemplateMatch, AnchorHits
     ▼
SnapshotBuilder ──▶ Snapshot (immutable record)
     │                    │
     ▼                    ▼
SnapshotPublisher     FSM + AutomationModule[] (PotionModule, MageFarmModule)
     │                    │  Action (priority, Runnable)
     ▼                    ▼
MainWindow (JavaFX)   ActionQueue (PriorityBlockingQueue + dedup)
                          │
                          ▼
                      ActionWorker (Virtual Thread)
                          │
                          ▼
                      InputProvider (RobotInputProvider / NativeHookProvider)
```

## 2. Multi-Module Structure

| Module | Dependencies | Key Classes | Responsibility |
|---|---|---|---|
| `kotomate-core` | None (JDK 25 only) | `FSM`, `FSMState`, `Event`, `Snapshot`, `SnapshotBuilder`, `SnapshotPublisher`, `Action`, `ActionQueue`, `AppConfig`, `ModuleConfig`, `ProductConfig`, `Log` | State machine, immutable frame snapshots, prioritized action queue, config parsing, logging |
| `kotomate-vision` | `kotomate-core`, OpenCV (`org.bytedeco:opencv`) | `CaptureSource`, `CapturedFrame`, `ScreenCaptureSource`, `RegionCaptureSource`, `VisionEngine`, `TemplateMatcher`, `TemplateLoader`, `AnchorMatcher`, `BarReader`, `HsvAnalyzer`, `SlotProbe`, `Debouncer` | Screen/ROI capture, OpenCV `TM_CCOEFF_NORMED` template matching, HSV bar reading, cooldown debouncing |
| `kotomate-input` | `kotomate-core`, JNativeHook, AWT `Robot` | `InputProvider`, `KeyCode`, `RobotInputProvider`, `NativeHookProvider` | OS-level keyboard press/release/tap abstraction |
| `kotomate-modules` | `core`, `vision`, `input` | `AutomationModule`, `PotionModule`, `MageFarmComboModule`, `MageTpModule`, `RepairSwapModule`, `VipStorageModule` | Rule evaluation over `Snapshot` to enqueue prioritized `Action`s |
| `kotomate-app` | `core`, `vision`, `input`, `modules`, JavaFX 27 | `Main`, `AppContext`, `MainWindow`, `ui.*View` (`FarmView`, `AutopotView`, `MageTpView`, `RepairView`, `VipView`), `MainWorker` (builder), `ActionWorker`, `CalibrationDialog`, `FrameSaver` | Application wiring, virtual thread worker loops, JavaFX UI, interactive region calibration |
| `kotomate-test` | All modules, JUnit 5.12.2 | `FSMTest`, `FrameReplayer`, `MockCaptureSource` | Offline deterministic unit and frame-replay testing |

## 3. Threading & Concurrency Model

- **`MainWorker` (Virtual Thread):** Runs the capture-analyze-evaluate-publish loop every `pollIntervalMs` (default 100ms in `config.properties`).
- **`ActionWorker` (Virtual Thread):** Single consumer polling `ActionQueue` (100ms poll timeout), transitioning `FSM` (`ActionQueued` → `ACTING` → `ActionCompleted` → `MONITORING`) and executing `InputProvider` actions sequentially.
- **JavaFX Application Thread:** Owns `MainWindow` and `CalibrationDialog`. Any snapshot/status updates emitted from `MainWorker` via `SnapshotPublisher` MUST marshal to the JavaFX thread via `Platform.runLater(...)`.

## 4. Packaging & Resource Loading

- **Fat JAR (`maven-shade-plugin`):** Produces a shaded JAR in `kotomate-app/target/` with `com.kotomate.app.Main` as entrypoint.
- **Dual-mode Template Loading:** `AppContext.loadTemplates()` supports both IDE `file://` classpath scanning and packaged `jar://` scanning (`JarFile`), delegating PNG decoding to `TemplateLoader.loadAll(...)`.
- **Native Libraries:** Currently pinned to `macosx-arm64` in root `pom.xml` (`opencv` + `openblas`), with `run_kotomate.command` as the macOS launcher.

## 5. Known Architectural Debts & Target State

1. **Eliminate double vision pass:** `MainWorker` currently calls `visionEngine.analyze(...)` (which runs `checkAnchors` + `matchTemplates` and discards hits) and then re-runs `visionEngine.match(...)` and `visionEngine.checkAnchors(...)`. Target: `VisionEngine.analyze(...)` returns a structured `VisionResult` record in a single pass.
2. **Deterministic OpenCV cleanup:** `TemplateMatcher.match(...)` allocates `DoublePointer`, `Point`, and `Mat mask` outside `try-with-resources`. Target: close every JavaCPP pointer/Mat inside `try-with-resources`.
3. **JavaFX UI thread safety & Calibration bugfix:** `CalibrationDialog` currently adds `canvas` twice to `overlay` (`new Pane(canvas)` + `overlay.getChildren().add(canvas)`), and `MainWindow.updateStatus` needs guaranteed `Platform.runLater(...)` dispatch.
4. **HSV hue filtering & multi-bar support:** `BarReader` currently relies solely on `saturation >= 0.15` and `Snapshot` holds a single `barFillRatio`. Target: configurable HSV hue bands (HP red, MP blue) and multi-bar metrics.
5. **Cross-platform builds & CI:** Separate Maven profiles for `macosx-arm64` and `windows-x86_64`, plus GitHub Actions CI running `mvn test`.
