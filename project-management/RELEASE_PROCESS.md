# Release Process

## RC
1. Planned merges in `5.0`, CI green.
2. Run `build.yml` on `5.0` (signed release APK).
3. Smoke test, tag `v5.0-rcN`, log run URL + SHA.

## Signing
- Release/RC: real release key, stored only in GitHub secrets.
- Debug: fixed committed debug key. Never change it.
- Android updates in place only with the same key. Debug <-> release needs a reinstall unless:
  1. **Same key for all builds** (recommended): debug CI also signs with the release key; one last reinstall, then both directions work.
  2. **Key rotation lineage**: debug -> release only, no reinstall; updater signer check must be adjusted.

## TODO
- [ ] Set up release key secrets.
- [ ] In-app update for debug builds (after merges).
