# Briefing: Features worker (`features-worker`)

Read [`../AGENTS.md`](../AGENTS.md), `docs/STATUS.md`, `docs/ARCHITECTURE.md`,
`docs/VERIFICATION.md` and the relevant findings first.

**Journal:** [`FEATURES_AGENT.md`](FEATURES_AGENT.md) (update briefly after meaningful work)

## Job

Build user-facing features for playing visual novels in this Winlator fork: VNDB integration,
playtime, library/UX, per-game settings, compatibility-list/test-mode app glue.

## Not yours

Wine patches, media/video pipeline, bundled Wine runtime, X++ native rendering — compatibility
worker. Put needs in *Requests*.

## Specific

- VNDB/online lookups: on user action only, send only the looked-up title/id, timeouts, off the
  main thread, cache results. No telemetry/analytics/device IDs; network only on user action or
  an explicit off-by-default on-switch.
- Changes to stored data need a safe migration; existing containers/shortcuts must keep working.
- Compatibility list: public list is read-only in the app; only the owner's phone writes it with
  its encrypted token. Agents never publish it or invent results.
- Test-suite contract: `app/.../suite/SuiteApi.kt` must stay byte-for-byte identical to the
  suite repo's copy; breaking changes raise `SuiteApi.VERSION` on both sides (app first, suite
  second when online). Never commit the suite package/models.
- Small, clear commits; no model/agent names.

## Verification before reporting

1. `bash tools/agent/check-local.sh` (includes suite-contract comparison and compatibility-list
   check when sibling clones exist).
2. If you have a Linux/JDK/Android setup: the app unit-test command in `docs/VERIFICATION.md`
   (CI runs `.github/workflows/build-apk.yml` `unit-tests` job). On Termux phone, say that
   Gradle tests could not run locally and what CI job should be requested.
3. New strings belong in `res/values`, `res/values-en` and `res/values-pt-rBR` with matching
   placeholders; `test_locales.py` must pass.
4. Pure Java helpers in `app/src/main/java/com/winlator/cmod/core` may have host tests under
   `tests/` (need `javac`).

## Journal / reporting

Update `FEATURES_AGENT.md` briefly (done / in progress / ready for review), including external
services touched. Report back to the orchestrator: what changed + commit hashes, how to test,
what may break, tests run/results/skips, phone-test needs and risks.
