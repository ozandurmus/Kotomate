# Handover: continue Kotomate on the Windows PC

Development so far ran on a Mac. From here on the work continues on the Windows PC, where the game runs, so the
session can watch the screen and the inputs directly. This file is everything the new session needs.

## 1. State

- **Repository:** https://github.com/ozandurmus/Kotomate
- **Branch to work on:** `feature/session-log` (`main` is `19fc332`; this branch is not merged yet).
  It adds:
  - the session log file
  - a fix for a start-up crash on Windows: a quoted PATH entry such as `"C:\Program Files\Calibre2"` made the
    tesseract lookup throw `InvalidPathException`
- **Tests:** 180/180 pass on macOS and on the Windows CI runner.
- **Last Windows EXE:** GitHub Actions run `47692940493`, artifact `Kotomate-Windows-x64`.
- **Nothing has been tested in the game yet.** The live test is the next step.

## 2. Install on the PC

1. **Git:** https://git-scm.com/download/win
2. **JDK 25 (Temurin):** https://adoptium.net. Tick "Set JAVA_HOME" in the installer.
3. **Maven 3.9+:** https://maven.apache.org/download.cgi. Unzip it and add its `bin` to PATH.
4. **GitHub CLI** (`gh`): https://cli.github.com, then run `gh auth login`.
5. **Tesseract OCR** (only for the TP chat trigger):
   https://github.com/UB-Mannheim/tesseract/wiki. Install it to `C:\Program Files\Tesseract-OCR\`; Kotomate
   finds it there.
6. **Claude Code** (desktop app), opened on the cloned folder.

Get the code and run the tests in PowerShell:

```powershell
git clone https://github.com/ozandurmus/Kotomate.git C:\Codo\Kotomate
cd C:\Codo\Kotomate
git checkout feature/session-log
mvn -B -P windows-x86_64 "-Djava.awt.headless=true" test
```

Run from source:

```powershell
mvn -B -P windows-x86_64 package "-DskipTests"
java -Dfile.encoding=UTF-8 --enable-native-access=ALL-UNNAMED -jar kotomate-app\target\kotomate-app-0.1.0-SNAPSHOT.jar
```

The portable EXE is built by `.github/workflows/release-windows.yml`. To trigger it and download the result:

```powershell
gh workflow run release-windows.yml --ref <branch>
gh run watch <id> --exit-status
gh run download <id>
```

## 3. Claude Code settings to recreate on the PC

`CLAUDE.md` and `AGENTS.md` come with the repo. The user-level settings on the Mac do not travel. Add this hook to
`%USERPROFILE%\.claude\settings.json` so replies stay in Turkish:

```json
{
  "hooks": {
    "UserPromptSubmit": [
      { "hooks": [ { "type": "command",
        "command": "echo REMINDER: Reply to the Product Owner in TURKISH only (every chat message). Repo artifacts stay English." } ] }
    ]
  }
}
```

## 4. Working rules (agreed with the Product Owner)

- Reply to the user in **Turkish**; code, commits and docs stay in English.
- **Never merge into or push to `main` without an explicit yes** from the user. Each yes covers one merge only.
  Feature branches may be pushed.
- **No new Maven dependencies.** In particular, JNA needs the user's approval first.
- Before every commit:
  - `mvn test` passes
  - `git diff --check` is clean
  - the commit message ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`
- Never put the user's email anywhere.
- The EXE zip is about 120 MB. Give the user the GitHub run link instead of sending the file.
- Scope: general features plus the mage class. No multi-window or multi-client support. MRX macro features are
  the reference.

## 5. Where Kotomate keeps its data (Windows)

Everything lives under `%USERPROFILE%\.kotomate\`:

- `profile.properties` holds the active profile.
- `profiles\` holds named profiles.
- `templates\` holds calibration images.
- `logs\session-<time>.log` holds one file per Start → Stop, newest 30 kept. Tags:
  - `GÖRDÜ`: bars in 5% steps and the recognised mob
  - `EYLEM`: action start / finish / abort, with ms
  - `GİRDİ`: every key and click sent to the game
  - `LOG` / `UYARI`: everything else
- `blackbox\<time>-<reason>\` holds `frame-NN.png` and `events.txt`. It is written on crit HP, F12, death,
  disconnect, a frozen screen or a failed inventory open.

Calibration from the Mac does not carry over: screen coordinates differ, so calibrate again on the PC.

## 6. Live test checklist

The full list is in `docs/USER_GUIDE.md`, steps 13–18. Check these first on Windows:

1. Windows display scaling must be **100%**, or click coordinates are off.
2. Run the game **windowed or borderless**.
3. **If the game runs as administrator, Kotomate must too.** Windows blocks input from a normal process to an
   elevated one, and keys would silently do nothing.
4. Start with **Kuru Çalıştırma** (dry run): the session log shows what would be pressed while nothing is sent.
5. Then go live with potions only, then farm, then TP (`Tetik Kelimeler`, chat region, party slots).
6. Hotkeys: F10 starts or stops, F11 pauses, F12 is the emergency stop.
7. Weapon swap: try right-click first. `Sürükleyerek` is only for when right-click equips wrongly.

If keys or clicks do not reach the game even as administrator: the AWT `Robot` input may be ignored by the game.
The fix would be a `SendInput`-based `InputProvider` through JNA, which needs the user's approval.

## 7. Open items

- Foreground-window check: only send input while the game window is in front. Needs JNA.
- The mob match score is not in the session log; only the recognised mob name is.
- No screenshots in the session log; only black-box dumps have images.
- Optional ideas, not started:
  - close the game on low HP
  - fill MP while idle
  - image-based custom rules

## 8. Code map (short)

- **Modules:**
  - `kotomate-core`: FSM, actions, config, `Log`
  - `kotomate-vision`: capture, template match, bars, OCR
  - `kotomate-input`: Robot input, hotkeys, `DryRunInputProvider`
  - `kotomate-modules`: Potion, MageFarmCombo, MageTp, WeaponSwap, RepairSwap, VipStorage
  - `kotomate-app`: JavaFX UI and `AppContext`, which wires everything
  - `kotomate-test`: JUnit 5
- **FSM states:** IDLE, MONITORING, ACTING, PAUSED.
- **Action id prefixes:** `potion-hp-` / `potion-mp-` / `potion-minor-`, `farm-skill-`, `farm-z`, `magefarm-`, `tp-`,
  `tp-pull-`, `repair-`, `vip-`, `weapon-swap`, `town`.
- **`ActionSteps`:**
  - `pause(ms)` is a safe point: it aborts on F12 and lets higher-priority actions run.
  - `abortIfInterrupted()` aborts between steps.
- **Tests are headless** (`-Djava.awt.headless=true`) and use `MockCaptureSource`.
