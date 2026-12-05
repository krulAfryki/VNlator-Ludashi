# PM Log

Short entries, newest last. Only meaningful actions: merges, fixes, builds, RCs, decisions.

## 2026-12-01
- Created `project-management/` (logs, merge plan, release process, review checklist, agent briefings).
- Release signing: RCs use a real release key (secrets); debug builds keep the fixed debug key.
- Debug build of compat `b0e0530`: run #12 passed (artifact `VNnlator-debug-12`).
- Issue #1 (movie CPU ~60%) assigned to compat; HW decoding (`b0e0530`) dropped.
- Debug build of compat `cbe93a3`: run #13 passed (artifact `VNnlator-debug-13`).

## 2026-12-05
- App renamed to VNlator (`app_name`, manifest label). New VN launcher icon (adaptive + monochrome vectors, `branding/vnlator-icon.svg`).
- CI split: `build-apk.yml` builds only the APK (manual); Wine patches + VNprobe moved to `vn-patches.yml`; X server tests to `x11-host-tests.yml`; `build.yml` manual only with optional cert pin. Patch-set run numbers offset by 200 so they stay above earlier bundled sets.
- Release signing steps documented in `RELEASE_PROCESS.md`.
