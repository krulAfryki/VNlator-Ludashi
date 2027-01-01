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
