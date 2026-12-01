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

## Signing decision (owner, 2026-12-01)

- **Release candidates and releases are signed with a real release key.** Never with the debug key.
- Debug builds (day-to-day testing) keep using the fixed debug key so they can update over each other.
- The release key and its password live only in GitHub Actions secrets; never committed.

## Updating without reinstalling (owner requirement)

Android only updates an app in place when the new APK has the **same package name and same signing key**.

- debug -> debug: works as long as the fixed debug key is never changed.
- release -> release: works as long as the release key is never lost or changed.
- debug <-> release: not possible; switching once needs an uninstall (export containers first).
- An in-app "update from debug build" feature is wanted. **Not started** - needs the compat branch's debug workflow in `5.0` first, so it waits until the branches are merged.

## TODO

- [ ] Owner creates the release key and stores it as repo secrets (PM to walk through it).
- [ ] Confirm trigger branches in `build.yml` before the first RC.
- [ ] Plan the in-app debug updater (after merge).
