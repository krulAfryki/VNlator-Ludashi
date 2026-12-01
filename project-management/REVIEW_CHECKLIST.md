# Review Checklist (spot check)

**Privacy is a standing PM duty.** On every review, look for: analytics/telemetry, device identifiers, data sent to third parties (including game library names), credentials in code or logs, and network calls made without user action. If found, the PM fixes it (or reports it first if the fix is large).

Focus on risk, not volume:

- **Native / C++ and Wine patches**: memory safety, threading, lifetime of handles, patch applies cleanly in CI.
- **CI / workflows**: no secrets leaked, pinned actions, no unintended triggers.
- **Signing / keys / network**: committed keys are intentional; any new network call (e.g. VNDB API) has timeouts, error handling and no hard-coded tokens.
- **Android lifecycle**: main-thread I/O, leaks, null handling, config changes.
- **Data**: DB / prefs migrations, file paths, backwards compatibility with existing containers.
- **Build**: `./gradlew` build passes, no new warnings-as-errors, no large binaries added without reason.
- **Docs**: agent file updated; `CLAUDE.md` still accurate.
