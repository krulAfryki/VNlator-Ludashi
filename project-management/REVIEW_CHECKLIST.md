# Review checklist (spot check, risky areas only)

- **Privacy:** no telemetry/IDs; network only on user action or an explicit off-by-default
  switch; minimal data sent; no secrets/tokens/personal data in code, docs or logs. Fix what
  is found.
- **Native code / Wine patches:** threading, memory, patch applies in CI, README row exists,
  Wine conformance tests checked (`winetest.sh` baseline), ARM64EC reference updated when
  `MODULES` changes.
- **CI/workflows:** no secret leaks, no signing changes, branch/publish conditions match the
  canonical workflow (`docs/VERIFICATION.md`), no accidental publish from a topic branch.
- **Android:** no main-thread I/O, safe data migrations, resources localized in all three
  locales, no new AlertDialog (use `ThemedAlertHost`/`ThemedAlertDialog`).
- **Tests/evidence:** claims backed by real test/lab output; skipped checks named; no
  unverifiable "fixed" claims.
- **Git/docs:** small commits; no generated/downloaded assets/logs/screenshots; no
  model/agent names; `docs/STATUS.md`/journal updated when state changed.
