# Test-run ledger

Append one entry per **device/emulator/phone batch** (and important lab/CI verification runs
when they prove a fix). Keep it short; never paste logs, screenshots, tokens or personal data.
Detailed artifacts stay on the owner's phone/private storage. Format:

```
## <YYYY-MM-DD> — <batch title / id>
- Device: <model / SOC / GPU / Android>
- Build: app build=<...> commit=<...> patches=<...>; suite api=<...> commit/run=<...>
- Check: check-local (<pass/fail/skip>) ; lab/probe: <command -> result> ; CI run: <link/id>
- Games: <game> — <outcome/status/movies> — <what it proves / next action>
- Artifacts: <local private report zip filename + sha256 if recorded>
- Follow-ups: <fixes/issues/owner decisions>
```

## 2027-01-01 — repo rework verification (no device run)
- Check: `bash tools/agent/check-local.sh` — host gate only (see commit message for results);
  no VN launched; no APK/CI requested.
- Result: agent/docs rework verified locally; app Gradle/suite/lab/device checks not run.
- Follow-ups: when online, update suite CI contract-fetch branch to `experimental`; consider
  cleaning compatibility-list `build: "local"` / device-model notes as an owner-approved batch.

## 2027-01-02 — batch tooling, Termux CLI API, test-suite upgrades (local integration, no device run)
- Device: motorola edge 40 pro (Termux host only); no VN launched.
- Build: local `experimental` only (not pushed; no APK/CI built). Suite repo local `main` ahead of remote (not pushed/packaged).
- Check:
  - `bash tools/agent/check-local.sh` on local `experimental` — PASS (locale resources, devicetest, FEX/reg tests incl. javac, `test_vnlog.py`, `test_vncli.py`, `test_test_queue.py`, suite contract identical, list `56 games, 0 problems`).
  - App host: `bash tools/agent/ui-shots.sh --label cli-postfix com.winlator.cmod.cli.TermuxCliCoreTest` — PASS (app debug Kotlin compiled; 11/11 tests).
  - Review-fix rerun: `python3 tests/test_vncli.py` 18/18 PASS; app `TermuxCliCoreTest` 11/11 PASS (`ui-shots.sh --label cli-reviewfix2`); suite test subset re-run unchanged (190 pass / 5 skipped / 45 known Robolectric-host failures).
  - Suite host (proot Debian Gradle, cached): `./gradlew :suite:testDebugUnitTest` — 240 tests: 190 pass, 5 skipped, 45 fail. All failures are Robolectric setup under this ARM proot (`UnsatisfiedLinkError: conscrypt_openjdk_jni-linux-aarch_64`): 32 pre-existing baseline failures (`RunControllerTest`, `SessionHudTest`, `TestRunTest`, `TestScreensTest`, `TestSessionTest`) + 13 new `CliRunTest`; every pure-JVM suite passes (`AutoPlayerTest`, `AutoPlayerSkipTest`, `SkipPolicyTest`, `ChoiceTest`, `ChoiceImageTest`, `ChoiceLayoutTest`, `HoverProbeChoiceTest`, `MovieJudgeTest`, `MovieJudgeExtraTest`, `MovieDetectionTest`, `MovieOpeningTest`, `MoviePictureTest`, `MovieSourcesTest`, `MenuPictureTest`, `MenuRuleTest`, `FrozenGameTest`, etc.).
- Games: none on device. Queue delivered: 125 new VNs in 5 batches (`docs/TEST_QUEUE.md`, `docs/test-queue.json`), checked against `tested.json` (0 overlaps) and `STATUS.md` working list.
- Artifacts: `artifacts/ui-shots/cli-postfix/` (ignored); private logs not committed.
- Follow-ups (needs owner build/device batch): build APK with Termux CLI switch; build/publish suite package from local suite `main`; then one phone batch to verify CLI switch/ping/settings/games/suite start-wait-pull/logs pull/toggle-off, plus a small suite run for movie detection + opening-movie 60 s rule + Ctrl-less skip + image choices + no stray save/load-grid clicks. Then start the 125-game queue (~20–25/day). Suites' `SuiteApi` unchanged (`VERSION=1`).
