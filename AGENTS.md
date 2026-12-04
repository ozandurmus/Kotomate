# AGENTS.md — Kotomate Project Constitution

This file is the single constitutional authority for all AI sessions (Product Owner Assistant and Claude Code workers) working on **Kotomate**.

## 1. Project Overview

Kotomate is a non-invasive desktop automation system built on **Java 21**, **JavaFX 24**, **OpenCV (JavaCPP 4.10.0)**, and **JNativeHook 2.2.2**.
It observes the screen (`CaptureSource` → `VisionEngine`), makes state-driven decisions (`FSM` + `AutomationModule`), and dispatches OS-level inputs (`ActionQueue` → `ActionWorker` → `InputProvider`) without memory reading or DLL injection.

## 2. Module Dependency Architecture

Strict unidirectional module boundaries MUST be preserved:

1. `kotomate-core` — **Zero external runtime dependencies.** Holds `FSM`, `FSMState`, `Event`, `Snapshot`, `SnapshotBuilder`, `SnapshotPublisher`, `Action`, `ActionQueue`, `AppConfig`, `ModuleConfig`, `ProductConfig`, `Log`.
2. `kotomate-vision` — Depends **only** on `kotomate-core` (+ JavaCPP OpenCV). Holds capture sources, `VisionEngine`, `TemplateMatcher`, `TemplateLoader`, `AnchorMatcher`, `BarReader`, `HsvAnalyzer`, `Debouncer`.
3. `kotomate-input` — Depends **only** on `kotomate-core` (+ JNativeHook / AWT `Robot`). Holds `InputProvider`, `KeyCode`, `RobotInputProvider`, `NativeHookProvider`.
4. `kotomate-modules` — Depends on `kotomate-core`, `kotomate-vision`, `kotomate-input`. Holds `AutomationModule` implementations (`PotionModule`, `MageFarmModule`, etc.).
5. `kotomate-app` — Depends on `core`, `vision`, `input`, `modules` (+ JavaFX). Holds `Main`, `AppContext`, `MainWindow`, `MainWorker`, `ActionWorker`, `CalibrationDialog`, `FrameSaver`.
6. `kotomate-test` — JUnit 5 test module (`FrameReplayer`, `MockCaptureSource`, unit & replay tests).

**Rule:** Never introduce circular dependencies or pull JavaFX / OpenCV / JNativeHook into `kotomate-core`.

## 3. Git Authority & Branch Lane Law

- **Isolated worktrees only:** Every worker operates exclusively inside its assigned git worktree (`../kotomate-worktrees/<slug>`) on branch `feature/<slug>`.
- **Main checkout protection:** Workers MUST NEVER modify `/Users/OzanDur/Codo/KO-MAC` (the primary `main` checkout) or any sibling worktree.
- **Commit vs. Push/Merge:**
  - Dispatching a task brief authorizes the worker to make **local commits** on `feature/<slug>` only.
  - Workers MUST NEVER run `git push`, open/merge pull requests, or merge into `main`.
  - Integration, review, verification, and merges into `main` belong exclusively to the Product Owner Assistant / human Product Owner.

## 4. Technical Invariants

1. **Java 21 idioms:** Prefer immutable `record` types, `sealed interface` hierarchies, and Java 21 virtual threads (`Thread.ofVirtual()`) where appropriate.
2. **Deterministic native resource cleanup:** Every JavaCPP/OpenCV native object (`Mat`, `BytePointer`, `DoublePointer`, `Point`, etc.) MUST be managed inside `try-with-resources` so native memory cannot leak during long-running capture loops.
3. **JavaFX thread safety:** Background workers (`MainWorker`, `ActionWorker`) MUST NEVER mutate JavaFX scene-graph nodes directly; every UI update MUST be dispatched via `Platform.runLater(...)`.
4. **No unapproved dependencies:** Do not add new Maven artifacts to any `pom.xml` unless explicitly specified in the task brief.
5. **Smallest diff & strict ownership:** Modify only files required by the task brief. Do not refactor unrelated code or touch `AGENTS.md`, `roles/*`, `CURRENT_STATE.md`, or `project/QUEUE.md` from a worker lane.
6. **ASCII/UTF-8 cleanliness:** Keep trailing whitespace clean (`git diff --check origin/main` must pass with zero warnings).

## 5. Verification Gate

Before any worker finishes or any lane is merged into `main`, ALL of the following MUST pass inside the lane worktree:

1. `mvn test` (foreground, non-skipped, exit code `0`).
2. `git diff --check origin/main` (zero whitespace/conflict errors).
3. Clean working tree (`git status --porcelain` empty aside from ignored `.kotomate/`).

## 6. Governance Protection

Changes to `AGENTS.md` or anything under `roles/` require explicit human Product Owner review and approval before being committed or merged to `main`.
