# Release Candidate Process

Workflows live in `.github/workflows/`:

- `build.yml` – "Ludashi 5.0 APK artifact": runs native tests, builds APKs. Triggered on push and `workflow_dispatch`.
- `native-x11-test.yml` – native X11 tests.
- `steam-port.yml` – Steam port build.

## Cutting an RC

1. All planned merges are in `5.0` and CI is green.
2. Trigger `build.yml` via `workflow_dispatch` on `5.0`.
3. Download the APK artifacts; smoke-test install + launch of a container.
4. Tag `v5.0-rcN` and record the run URL, commit SHA and known issues in `PM_LOG.md`.
5. Promote to final only after the owner confirms.

## Notes / TODO

- The compat branch added a fixed **debug signing key** and a debug-APK workflow so builds need no secrets. Decide whether RCs use that or release signing secrets.
- Confirm the exact trigger branches in `build.yml` before the first RC.
