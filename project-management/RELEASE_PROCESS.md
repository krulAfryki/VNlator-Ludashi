# Release process

## Current phase (offline)

- Nothing is pushed or released; builds are only requested from the owner. The debug APK
  workflow (`build-apk.yml`) produces artifacts; patch/probe/WoWBox64 workflows publish the
  rolling `vn-patches-latest` release when work is online.
- `build.yml` is upstream's release workflow (signed release APK, needs upstream signing
  secrets); this fork's agent loop does not use it and it is not expected to work unchanged.

## RC / release (when the owner re-enables online work)

1. Planned merges are integrated on `experimental` (the future main line), CI green and
   reviewed.
2. A release build/signing run is started only by the owner / on explicit order; record run
   URL, commit and APK SHA in `PM_LOG.md`.
3. Smoke test and tag as agreed with the owner; log the result.

## Signing

- Release/RC: real release key, stored only in GitHub secrets.
- Debug: fixed committed debug key (`app/vnnlator-debug.keystore`). Never change it or
  `applicationId`, or users must uninstall to update.
- Android updates in place only with the same key. Debug <-> release needs a reinstall unless:
  1. **Same key for all builds** (recommended): debug CI also signs with the release key; one
     last reinstall, then both directions work.
  2. **Key rotation lineage**: debug -> release only, no reinstall; updater signer check must
     be adjusted.
- Open TODOs (owner decision): set up release key secrets; in-app update for debug builds after
  merges. New branch/workflow behavior for `experimental`/`agent/**` is documented in
  `docs/VERIFICATION.md` and `docs/GIT_WORKFLOW.md`.
