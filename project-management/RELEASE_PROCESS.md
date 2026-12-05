# Release Process

## Workflows (all manual unless noted)
| Workflow | What | Trigger |
|---|---|---|
| `build-apk.yml` | Debug APK (`VNlator-debug-N`); bundles the latest published patch set, compiles nothing else | manual |
| `vn-patches.yml` | Builds Wine patches + VNprobe, publishes release `vn-patches-latest` | manual + pushes touching `wine-patches/`, `tools/vnprobe/` |
| `x11-host-tests.yml` | Native X server tests | manual + pushes touching `ludashix11/` |
| `build.yml` | **Signed release APK** (RC / release) | manual |

Order for a build that needs new patches: run `vn-patches.yml`, then `build-apk.yml`.

## Release signing key (one-time)
1. On any machine with Java:
   ```
   keytool -genkeypair -storetype PKCS12 -keystore vnlator-release.p12 -alias upstream \
     -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=VNlator"
   ```
   Use one password for both prompts (store and key). Alias must stay `upstream`.
2. `base64 -w0 vnlator-release.p12` -> copy the output.
3. GitHub repo -> Settings -> Secrets and variables -> Actions:
   - Secret `LUDASHI_KEYSTORE_B64` = the base64 text
   - Secret `LUDASHI_STORE_PASSWORD` = the password
4. Back up `vnlator-release.p12` + password somewhere safe. **If lost, users must reinstall.** Never commit it.
5. Run `build.yml`; the log prints the certificate SHA-256. Save it as repo *variable* `LUDASHI_CERT_SHA256` to pin it.

## RC
1. Merges done, then `vn-patches.yml` (if patches changed), then `build.yml`.
2. Smoke test, tag `v5.0-rcN`, log run URL + SHA in `PM_LOG.md`.

## Signing / updating
- Debug builds: fixed committed debug key. Release: real key above. Same key = in-place update; debug <-> release needs a reinstall (export containers first), unless debug CI is later switched to the release key.
