# Review Checklist (spot check, risky areas only)

- **Privacy:** no telemetry/IDs, no silent network calls, minimal data sent, no secrets in code/logs. Fix what is found.
- Native code / Wine patches: threading, memory, applies in CI.
- CI/workflows: no secret leaks, no signing changes.
- Android: no main-thread I/O, safe data migrations.
